package com.akashic.mirrorprogress.config;

import com.akashic.mirrorprogress.util.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;

/**
 * Adds the options a newer version bundles to the server's copy of a file, keeping the server's values, its
 * operator-owned sections and every comment. Each new option arrives with the comment lines that document it in
 * the bundled file, inserted next to its siblings. When the server's layout cannot be edited in place, the file is
 * left untouched: every option also has a built-in default, so nothing depends on the file being updated.
 */
public final class YamlDefaults {

    /**
     * @param config  the configuration to use from now on
     * @param added   the dotted paths of the options that were missing
     * @param written whether the file was updated; false with missing options means it was left as it was
     */
    public record Update(YamlConfiguration config, List<String> added, boolean written) {
        public boolean skipped() {
            return !added.isEmpty() && !written;
        }
    }

    /** Where copies of the configuration files go, relative to the plugin's folder. */
    public static final String BACKUP_FOLDER = "backups/configuracao";

    private YamlDefaults() {
    }

    /** The folder for copies of the configuration files that live in {@code dataFolder}. */
    public static Path backupFolder(Path dataFolder) {
        return dataFolder.resolve(BACKUP_FOLDER);
    }

    /**
     * Before 1.6.3 the copies sat next to the files; they move to {@link #BACKUP_FOLDER}. When both places have one,
     * the newer stays.
     */
    public static void moveOldCopies(Path dataFolder, java.util.logging.Logger logger) {
        List<Path> old = new ArrayList<>();
        try (var stream = Files.newDirectoryStream(dataFolder, entry -> {
            String name = entry.getFileName().toString();
            return Files.isRegularFile(entry) && (name.endsWith(".pre-atualizacao") || name.endsWith(".pre-edicao")
                || name.equals(ModWhitelist.LAST_GOOD_FILE_NAME));
        })) {
            stream.forEach(old::add);
        } catch (IOException e) {
            return;
        }
        Path target = backupFolder(dataFolder);
        for (Path file : old) {
            try {
                Files.createDirectories(target);
                Path destination = target.resolve(file.getFileName());
                if (Files.notExists(destination)
                    || Files.getLastModifiedTime(file).compareTo(Files.getLastModifiedTime(destination)) > 0) {
                    Files.move(file, destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } else {
                    Files.delete(file);
                }
            } catch (IOException e) {
                logger.warning("Não foi possível mover " + file.getFileName() + " para " + BACKUP_FOLDER + ": "
                    + e.getMessage());
            }
        }
        if (!old.isEmpty()) {
            logger.info(old.size() + " cópia(s) de configuração movida(s) para " + BACKUP_FOLDER + "/.");
        }
    }

    public static Update update(JavaPlugin plugin, String name, Set<String> excluded, Consumer<YamlConfiguration> validate)
        throws IOException, InvalidConfigurationException {
        try (var resource = plugin.getResource(name)) {
            if (resource == null) {
                throw new IOException("recurso ausente no JAR: " + name);
            }
            Path file = plugin.getDataFolder().toPath().resolve(name);
            return update(file, new String(resource.readAllBytes(), StandardCharsets.UTF_8), excluded, validate);
        }
    }

    static Update update(Path file, String bundled, Set<String> excluded, Consumer<YamlConfiguration> validate)
        throws IOException, InvalidConfigurationException {
        String original = Files.readString(file, StandardCharsets.UTF_8);
        YamlConfiguration current = ModWhitelist.readYaml(original);
        validate.accept(current);

        YamlConfiguration expected = ModWhitelist.readYaml(original);
        List<String> added = new ArrayList<>();
        mergeMissing(expected, ModWhitelist.readYaml(bundled), excluded, "", added);
        if (added.isEmpty()) {
            return new Update(current, List.of(), false);
        }

        Optional<String> edited = insertMissing(original, bundled, excluded);
        if (edited.isEmpty()) {
            return new Update(current, List.copyOf(added), false);
        }
        YamlConfiguration updated;
        try {
            updated = ModWhitelist.readYaml(edited.get());
            if (!withoutHeader(updated).equals(withoutHeader(expected))) {
                return new Update(current, List.copyOf(added), false);
            }
            validate.accept(updated);
        } catch (InvalidConfigurationException | IllegalArgumentException e) {
            return new Update(current, List.copyOf(added), false);
        }
        if (!original.equals(Files.readString(file, StandardCharsets.UTF_8))) {
            throw new IOException("o arquivo mudou durante a atualização automática");
        }
        AtomicFiles.write(backupFolder(file.getParent()).resolve(file.getFileName() + ".pre-atualizacao"),
            original.getBytes(StandardCharsets.UTF_8));
        AtomicFiles.write(file, edited.get().getBytes(StandardCharsets.UTF_8));
        return new Update(ModWhitelist.readYaml(edited.get()), List.copyOf(added), true);
    }

    /** The semantic result every textual edit must reproduce exactly. */
    private static void mergeMissing(ConfigurationSection current, ConfigurationSection bundled, Set<String> excluded,
                                     String prefix, List<String> added) {
        for (String key : bundled.getKeys(false)) {
            if (excluded.contains(key)) {
                continue;
            }
            Object defaults = bundled.get(key);
            Object existing = current.get(key);
            if (existing == null) {
                copyValue(current, key, defaults);
                added.add(prefix + key);
            } else if (existing instanceof ConfigurationSection section && defaults instanceof ConfigurationSection child) {
                mergeMissing(section, child, Set.of(), prefix + key + ".", added);
            }
        }
    }

    private static void copyValue(ConfigurationSection section, String key, Object value) {
        if (value instanceof ConfigurationSection child) {
            ConfigurationSection created = section.createSection(key);
            for (String childKey : child.getKeys(false)) {
                copyValue(created, childKey, child.get(childKey));
            }
        } else {
            section.set(key, value);
        }
    }

    /** The original text with each missing entry copied, comments included, from the bundled text. */
    private static Optional<String> insertMissing(String original, String bundled, Set<String> excluded) {
        Optional<YamlText> server = YamlText.parse(original);
        Optional<YamlText> defaults = YamlText.parse(bundled);
        if (server.isEmpty() || defaults.isEmpty()) {
            return Optional.empty();
        }
        // Insertion index → lines; applied from the end so earlier indexes stay valid.
        Map<Integer, List<String>> insertions = new TreeMap<>();
        List<String> rootLines = new ArrayList<>();
        if (!plan(server.get(), defaults.get(), server.get().root(), defaults.get().root(), excluded, true,
            insertions, rootLines)) {
            return Optional.empty();
        }
        String text = original;
        List<Integer> indexes = new ArrayList<>(insertions.keySet());
        String newline = original.contains("\r\n") ? "\r\n" : "\n";
        for (int i = indexes.size() - 1; i >= 0; i--) {
            int index = indexes.get(i);
            text = text.substring(0, index) + newline + String.join(newline, insertions.get(index)) + text.substring(index);
        }
        if (!rootLines.isEmpty()) {
            text = YamlText.parse(text).map(doc -> doc.appendToDocument(rootLines)).orElse(null);
        }
        return Optional.ofNullable(text);
    }

    private static boolean plan(YamlText server, YamlText defaults, MappingNode current, MappingNode bundled,
                                Set<String> excluded, boolean root, Map<Integer, List<String>> insertions,
                                List<String> rootLines) {
        List<String> lines = new ArrayList<>();
        int column = YamlText.keyColumn(current);
        for (NodeTuple entry : bundled.getValue()) {
            if (!(entry.getKeyNode() instanceof ScalarNode keyNode)) {
                return false;
            }
            String key = keyNode.getValue();
            if (root && excluded.contains(key)) {
                continue;
            }
            Node existing = YamlText.value(current, key);
            if (existing == null) {
                List<String> entryLines = defaults.entryLines(bundled, entry, column);
                if (root) {
                    if (!rootLines.isEmpty()) {
                        rootLines.add("");
                    }
                    rootLines.addAll(entryLines);
                } else {
                    lines.addAll(entryLines);
                }
            } else if (existing instanceof MappingNode section && entry.getValueNode() instanceof MappingNode child
                && !plan(server, defaults, section, child, Set.of(), false, insertions, rootLines)) {
                return false;
            }
        }
        if (!lines.isEmpty()) {
            if (server.isFlow(current) || current.getValue().isEmpty()) {
                return false;
            }
            // A nested section that ends this one was planned first: its lines stay above, inside it.
            insertions.computeIfAbsent(server.lineEnd(server.contentEnd(current)), index -> new ArrayList<>()).addAll(lines);
        }
        return true;
    }

    private static String withoutHeader(YamlConfiguration config) {
        config.options().header(null).copyHeader(false);
        return config.saveToString();
    }
}
