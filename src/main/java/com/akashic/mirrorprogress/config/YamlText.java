package com.akashic.mirrorprogress.config;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

/**
 * A YAML document as the operator wrote it, edited in place: new entries are inserted as text next to their
 * siblings, so every comment, blank line and quoting choice outside the insertion survives. Bukkit's 1.7.10
 * serializer keeps only the leading comment block, which is why the configuration files are never re-serialized
 * when an edit can be made here.
 *
 * <p>Every operation answers {@link Optional#empty()} when the layout is one it does not edit (flow-style parents,
 * multi-document streams, characters whose positions SnakeYAML versions count differently). Callers verify the
 * result semantically before writing it.
 */
final class YamlText {

    private final String text;
    private final MappingNode root;
    private final String newline;

    private YamlText(String text, MappingNode root) {
        this.text = text;
        this.root = root;
        this.newline = text.contains("\r\n") ? "\r\n" : "\n";
    }

    /** The document, or empty when it is not a single block mapping that positions can be trusted in. */
    static Optional<YamlText> parse(String text) {
        // SnakeYAML 1.9 counts UTF-16 units and later versions count code points: only agree without surrogates.
        if (text.isEmpty() || text.charAt(0) == '﻿' || text.codePoints().anyMatch(Character::isSupplementaryCodePoint)) {
            return Optional.empty();
        }
        try {
            Node node = new Yaml().compose(new StringReader(text));
            if (node instanceof MappingNode mapping && !isFlow(text, mapping)) {
                return Optional.of(new YamlText(text, mapping));
            }
        } catch (YAMLException e) {
            // Not ours to edit; the caller's validation reports the error.
        }
        return Optional.empty();
    }

    String text() {
        return text;
    }

    MappingNode root() {
        return root;
    }

    /** The mapping reached by following these keys from the root, or null. */
    MappingNode mapping(List<String> path) {
        MappingNode current = root;
        for (String key : path) {
            if (!(value(current, key) instanceof MappingNode child)) {
                return null;
            }
            current = child;
        }
        return current;
    }

    static Node value(MappingNode mapping, String key) {
        for (NodeTuple tuple : mapping.getValue()) {
            if (tuple.getKeyNode() instanceof ScalarNode name && name.getValue().equals(key)) {
                return tuple.getValueNode();
            }
        }
        return null;
    }

    static String scalar(Node node) {
        return node instanceof ScalarNode scalar && !Tag.NULL.equals(scalar.getTag()) ? scalar.getValue() : null;
    }

    boolean isFlow(Node node) {
        return isFlow(text, node);
    }

    private static boolean isFlow(String text, Node node) {
        int start = node.getStartMark().getIndex();
        if (node instanceof MappingNode) {
            return start < text.length() && text.charAt(start) == '{';
        }
        if (node instanceof SequenceNode) {
            return start < text.length() && text.charAt(start) == '[';
        }
        return false;
    }

    // ----------------------------------------------------------------------------------------------------------
    // Positions

    /** Column of the keys of a block mapping. */
    static int keyColumn(MappingNode mapping) {
        return mapping.getValue().isEmpty() ? 0 : mapping.getValue().get(0).getKeyNode().getStartMark().getColumn();
    }

    /** Index just past the last character that belongs to the node: its last scalar or closing bracket. */
    int contentEnd(Node node) {
        if (node instanceof ScalarNode || isFlow(node)) {
            return node.getEndMark().getIndex();
        }
        int end = node.getStartMark().getIndex();
        if (node instanceof MappingNode mapping) {
            for (NodeTuple tuple : mapping.getValue()) {
                end = Math.max(end, Math.max(tuple.getKeyNode().getEndMark().getIndex(), contentEnd(tuple.getValueNode())));
            }
        } else if (node instanceof SequenceNode sequence) {
            for (Node item : sequence.getValue()) {
                end = Math.max(end, contentEnd(item));
            }
        }
        return end;
    }

    /** Where text continuing the line that holds {@code index} would go: before that line's break. */
    int lineEnd(int index) {
        if (index > 0 && text.charAt(index - 1) == '\n') {
            index--; // Block scalars end at the start of the next line.
        } else {
            int next = text.indexOf('\n', index);
            index = next < 0 ? text.length() : next;
        }
        return index > 0 && text.charAt(index - 1) == '\r' ? index - 1 : index;
    }

    // ----------------------------------------------------------------------------------------------------------
    // Edits (each returns the whole new document text)

    String insert(int index, String inserted) {
        return text.substring(0, index) + inserted + text.substring(index);
    }

    String replace(Mark start, Mark end, String replacement) {
        return text.substring(0, start.getIndex()) + replacement + text.substring(end.getIndex());
    }

    /** Lines appended after the last entry of a block mapping, already indented. */
    Optional<String> appendToMapping(MappingNode mapping, List<String> lines) {
        if (isFlow(mapping) || mapping.getValue().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(insert(lineEnd(contentEnd(mapping)), newline + String.join(newline, lines)));
    }

    /** Lines added at the end of the document, after a blank line. */
    String appendToDocument(List<String> lines) {
        String body = text;
        while (body.endsWith("\n") || body.endsWith("\r")) {
            body = body.substring(0, body.length() - 1);
        }
        return body + newline + newline + String.join(newline, lines) + newline;
    }

    /**
     * Adds an item to the list that is the value of {@code key} in {@code owner}. The item is given both as flow
     * YAML (for {@code [a, b]} lists and new keys) and as block lines without indentation (for {@code - a} lists).
     */
    Optional<String> appendToList(MappingNode owner, String key, String flowItem, List<String> blockItem) {
        Node list = value(owner, key);
        if (list == null) {
            String indent = " ".repeat(keyColumn(owner));
            List<String> lines = new ArrayList<>();
            if (blockItem.size() == 1) {
                lines.add(indent + key + ": [" + flowItem + "]");
            } else {
                lines.add(indent + key + ":");
                for (int i = 0; i < blockItem.size(); i++) {
                    lines.add(indent + (i == 0 ? "  - " : "    ") + blockItem.get(i));
                }
            }
            return appendToMapping(owner, lines);
        }
        if (list instanceof ScalarNode scalar && Tag.NULL.equals(scalar.getTag())) {
            String gap = scalar.getStartMark().getIndex() == scalar.getEndMark().getIndex() ? " " : "";
            return Optional.of(replace(scalar.getStartMark(), scalar.getEndMark(), gap + "[" + flowItem + "]"));
        }
        if (!(list instanceof SequenceNode sequence)) {
            return Optional.empty();
        }
        if (isFlow(sequence)) {
            if (sequence.getValue().isEmpty()) {
                return Optional.of(replace(sequence.getStartMark(), sequence.getEndMark(), "[" + flowItem + "]"));
            }
            Node last = sequence.getValue().get(sequence.getValue().size() - 1);
            return Optional.of(insert(contentEnd(last), ", " + flowItem));
        }
        int dash = sequence.getStartMark().getIndex();
        if (text.charAt(dash) != '-') {
            return Optional.empty();
        }
        String indent = " ".repeat(sequence.getStartMark().getColumn());
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < blockItem.size(); i++) {
            lines.add(indent + (i == 0 ? "- " : "  ") + blockItem.get(i));
        }
        return Optional.of(insert(lineEnd(contentEnd(sequence)), newline + String.join(newline, lines)));
    }

    /** A double-quoted YAML scalar, valid in flow and block context alike. */
    static String quote(String value) {
        var out = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                default -> {
                    if (c < 0x20 || c == 0x7F || Character.isSurrogate(c)) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    // ----------------------------------------------------------------------------------------------------------
    // Copying documented entries from another document (the bundled defaults)

    /**
     * The lines of one entry of a block mapping: the comment lines directly above its key, its key and its whole
     * value, re-indented from the entry's own column to {@code column}.
     */
    List<String> entryLines(MappingNode mapping, NodeTuple entry, int column) {
        String[] lines = lines();
        int[] range = entryLineRange(entry);
        int own = keyColumn(mapping);
        List<String> result = new ArrayList<>();
        for (int line = range[0]; line <= range[1]; line++) {
            String raw = lines[line];
            if (raw.isBlank()) {
                result.add("");
                continue;
            }
            int spaces = 0;
            while (spaces < raw.length() && raw.charAt(spaces) == ' ') {
                spaces++;
            }
            result.add(" ".repeat(Math.max(0, spaces - own) + column) + raw.substring(spaces));
        }
        return result;
    }

    /** First and last line (0-based, inclusive) of an entry: its comment lines, its key and its whole value. */
    int[] entryLineRange(NodeTuple entry) {
        String[] lines = lines();
        int first = entry.getKeyNode().getStartMark().getLine();
        while (first > 0 && lines[first - 1].strip().startsWith("#")) {
            first--;
        }
        int lastIndex = Math.max(entry.getKeyNode().getEndMark().getIndex(), contentEnd(entry.getValueNode()));
        return new int[]{first, lineOf(lineEnd(lastIndex))};
    }

    String[] lines() {
        return text.split("\r?\n", -1);
    }

    private int lineOf(int index) {
        int line = 0;
        for (int i = 0; i < index && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}
