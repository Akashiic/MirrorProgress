package com.akashic.mirrorprogress.command.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * A page of chat laid out to the pixel for the default 320px chat of Minecraft 1.7.10: a framed title, centered
 * section titles, label/value rows whose values wrap under themselves, and a framed footer. The same page reaches
 * the console as plain text.
 */
public final class ChatPanel {

    /** Lines never go past this width, leaving room for any glyph measured one pixel short. */
    static final int LIMIT = ChatFont.CHAT_WIDTH - 2;
    /** Where the rows of a section start; content keeps the same margin on the right, like a centered card. */
    static final int MARGIN = 8;
    static final int RIGHT = ChatFont.CHAT_WIDTH - MARGIN;
    private static final int GAP = 8;
    private static final int MAX_LABEL = 96;

    private static volatile boolean componentsFailed;

    private final List<ChatLine> lines = new ArrayList<>();
    private final List<Row> pendingRows = new ArrayList<>();

    private record Row(String label, ChatLine value) {
    }

    // ----------------------------------------------------------------------------------------------------------
    // Building blocks

    /** {@code ━━━━  ✦ Title ✦  ━━━━} across the whole chat. */
    public ChatPanel title(String title) {
        flushRows();
        ChatLine center = ChatLine.of("&3✦ ").add(title).add(" &3✦");
        int side = (LIMIT - center.width() - 2 * 8) / 2;
        lines.add(new ChatLine().add(rule(side, '3')).add("  ").append(center).add("  ").add(rule(side, '3')));
        return this;
    }

    /** A centered line. */
    public ChatPanel center(ChatLine line) {
        flushRows();
        for (ChatLine wrapped : wrap(line, 0, 0, LIMIT)) {
            lines.add(centered(wrapped));
        }
        return this;
    }

    public ChatPanel center(String text) {
        return center(ChatLine.of(text));
    }

    /** {@code ── Section ──}, centered; the rows that follow share one label column. */
    public ChatPanel section(String name) {
        flushRows();
        ChatLine label = ChatLine.of("&b&l" + name);
        int side = Math.min(36, (LIMIT - label.width() - 2 * 8) / 2);
        lines.add(centered(new ChatLine().add(rule(side, '8')).add("  ").append(label).add("  ").add(rule(side, '8'))));
        return this;
    }

    /** {@code Label   value}: values start in one column per section and wrap under themselves. */
    public ChatPanel row(String label, String value) {
        return row(label, ChatLine.of(value));
    }

    public ChatPanel row(String label, ChatLine value) {
        pendingRows.add(new Row(label, value));
        return this;
    }

    /** A line that starts at the margin; continuation lines are indented under it by {@code hanging} pixels. */
    public ChatPanel text(ChatLine line, int hanging) {
        flushRows();
        lines.addAll(wrap(line, MARGIN, MARGIN + hanging, RIGHT));
        return this;
    }

    public ChatPanel text(String text) {
        return text(ChatLine.of(text), 0);
    }

    /** {@code left} at the margin and {@code right} aligned to the right edge (or on the next line if needed). */
    public ChatPanel spread(ChatLine left, ChatLine right) {
        flushRows();
        int free = RIGHT - MARGIN - left.width() - right.width();
        if (free >= GAP) {
            lines.add(new ChatLine().add(space(MARGIN)).append(left).add(space(free)).append(right));
        } else {
            lines.addAll(wrap(left, MARGIN, MARGIN + 8, RIGHT));
            lines.add(new ChatLine().add(space(Math.max(MARGIN, RIGHT - right.width()))).append(right));
        }
        return this;
    }

    public ChatPanel blank() {
        flushRows();
        lines.add(ChatLine.of(" "));
        return this;
    }

    /** A full-width rule, then the given actions centered under it. */
    public ChatPanel footer(ChatLine actions) {
        flushRows();
        lines.add(new ChatLine().add(rule(LIMIT, '8')));
        if (actions != null) {
            lines.add(centered(actions));
        }
        return this;
    }

    public List<ChatLine> lines() {
        flushRows();
        return List.copyOf(lines);
    }

    /** Players get the interactive page; the console and players of servers without components get plain text. */
    public void send(CommandSender to, Logger logger) {
        for (ChatLine line : lines()) {
            if (to instanceof Player player && line.interactive() && !componentsFailed) {
                try {
                    player.spigot().sendMessage(line.components());
                    continue;
                } catch (LinkageError | RuntimeException e) {
                    componentsFailed = true;
                    logger.log(Level.WARNING, "Este servidor não envia texto interativo no chat; usando texto simples.", e);
                }
            }
            to.sendMessage(line.legacy());
        }
    }

    // ----------------------------------------------------------------------------------------------------------
    // Layout

    private void flushRows() {
        if (pendingRows.isEmpty()) {
            return;
        }
        int column = 0;
        for (Row row : pendingRows) {
            column = Math.max(column, ChatFont.width(ChatLine.color("&7" + row.label())));
        }
        column = MARGIN + Math.min(column, MAX_LABEL) + GAP;
        for (Row row : pendingRows) {
            ChatLine label = ChatLine.of("&7" + row.label());
            int labelWidth = label.width();
            ChatLine line = new ChatLine().add(space(MARGIN)).append(label);
            if (labelWidth > MAX_LABEL) {
                lines.addAll(wrap(line, 0, MARGIN, RIGHT));
                line = new ChatLine().add(space(column));
            } else {
                line.add(space(column - MARGIN - labelWidth));
            }
            lines.addAll(wrap(line.append(row.value()), 0, column, RIGHT));
        }
        pendingRows.clear();
    }

    static ChatLine centered(ChatLine line) {
        int pad = (ChatFont.CHAT_WIDTH - line.width()) / 2;
        return new ChatLine().add(space(Math.max(0, pad))).append(line);
    }

    /** Exactly {@code px} pixels of blank, from 4px spaces and 5px bold spaces (any width from 12px up). */
    static String space(int px) {
        for (int bold = 0; bold <= 3; bold++) {
            int rest = px - 5 * bold;
            if (rest >= 0 && rest % 4 == 0) {
                return bold == 0 ? " ".repeat(rest / 4)
                    : ChatColor.BOLD + " ".repeat(bold) + ChatColor.RESET + " ".repeat(rest / 4);
            }
        }
        return " ".repeat(Math.max(0, px / 4));
    }

    /** A struck-through line of exactly {@code px} pixels when possible. */
    static String rule(int px, char color) {
        String strike = "§" + color + ChatColor.STRIKETHROUGH;
        for (int bold = 0; bold <= 3; bold++) {
            int rest = px - 5 * bold;
            if (rest >= 0 && rest % 4 == 0) {
                return (bold == 0 ? "" : strike + ChatColor.BOLD + " ".repeat(bold)) + strike + " ".repeat(rest / 4);
            }
        }
        return strike + " ".repeat(Math.max(0, px / 4));
    }

    /**
     * Breaks a line at spaces so that no line is wider than {@code limit}. The first line is used as given (its own
     * leading blank included); later lines start {@code indent} pixels in, with the style that was active.
     */
    static List<ChatLine> wrap(ChatLine line, int firstIndent, int indent, int limit) {
        List<ChatLine> result = new ArrayList<>();
        ChatLine current = new ChatLine().add(space(firstIndent));
        int width = firstIndent;
        boolean continuation = false;
        boolean hasWord = false;
        for (ChatLine.Part part : line.parts()) {
            for (Token token : tokens(part)) {
                String text = token.text();
                int tokenWidth = token.width();
                if (token.blank()) {
                    // Spaces never start a continuation line nor push a line past the limit.
                    if ((continuation && !hasWord) || width + tokenWidth > limit) {
                        continue;
                    }
                } else {
                    if (width + tokenWidth > limit && hasWord) {
                        result.add(current);
                        current = new ChatLine().add(space(indent));
                        width = indent;
                        continuation = true;
                        hasWord = false;
                    }
                    while (width + tokenWidth > limit && visible(text, token.prefix().length()) > 1) {
                        // A single word wider than the line: cut it where it stops fitting.
                        int cut = fitting(text, token.prefix().length(), limit - width);
                        current.add(new ChatLine.Part(text.substring(0, cut), part.hover(), part.command(), part.run()));
                        result.add(current);
                        current = new ChatLine().add(space(indent));
                        width = indent;
                        continuation = true;
                        text = token.prefix() + text.substring(cut);
                        tokenWidth = ChatFont.width(text);
                    }
                    hasWord = true;
                }
                current.add(new ChatLine.Part(text, part.hover(), part.command(), part.run()));
                width += tokenWidth;
            }
        }
        result.add(current);
        return result;
    }

    private static int visible(String text, int from) {
        int count = 0;
        for (int i = from; i < text.length(); i++) {
            if (text.charAt(i) == '\u00a7') {
                i++;
            } else {
                count++;
            }
        }
        return count;
    }

    /** Index after the longest prefix that fits in {@code room} pixels; always takes at least one character. */
    private static int fitting(String text, int from, int room) {
        int cut = from;
        while (cut < text.length()) {
            int next = text.charAt(cut) == '\u00a7' && cut + 1 < text.length() ? cut + 2 : cut + 1;
            if (cut > from && ChatFont.width(text.substring(0, next)) > room) {
                break;
            }
            cut = next;
        }
        return cut;
    }

    /** A word or a run of spaces, carrying the colour and styles active where it starts. */
    private record Token(String prefix, String text, int width, boolean blank) {
    }

    private static List<Token> tokens(ChatLine.Part part) {
        List<Token> tokens = new ArrayList<>();
        String legacy = part.legacy();
        if (!part.plain() && !legacy.isBlank()) {
            // A name with a tooltip or a button stays whole; only a part wider than a line is cut.
            tokens.add(new Token("", legacy, ChatFont.width(legacy), false));
            return tokens;
        }
        String style = "";
        var current = new StringBuilder();
        String currentPrefix = "";
        Boolean blank = null;
        for (int i = 0; i < legacy.length(); i++) {
            char c = legacy.charAt(i);
            if (c == '§' && i + 1 < legacy.length()) {
                char code = Character.toLowerCase(legacy.charAt(i + 1));
                boolean color = (code >= '0' && code <= '9') || (code >= 'a' && code <= 'f') || code == 'r';
                style = color ? "§" + code : style + "§" + code;
                current.append(c).append(legacy.charAt(++i));
                continue;
            }
            boolean isBlank = c == ' ';
            if (blank != null && blank != isBlank) {
                String text = current.toString();
                tokens.add(new Token(currentPrefix, text, ChatFont.width(text), blank));
                current.setLength(0);
                current.append(style);
                currentPrefix = style;
            } else if (blank == null) {
                currentPrefix = style;
            }
            blank = isBlank;
            current.append(c);
        }
        if (!current.isEmpty()) {
            String text = current.toString();
            tokens.add(new Token(currentPrefix, text, ChatFont.width(text), blank != null && blank));
        }
        return tokens;
    }
}
