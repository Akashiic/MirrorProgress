package com.akashic.mirrorprogress.config;

import com.akashic.mirrorprogress.util.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.function.Consumer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/** Adds missing bundled settings while preserving the server's values and operator-owned sections. */
public final class YamlDefaults {

    private YamlDefaults() {
    }

    public static YamlConfiguration update(JavaPlugin plugin, String name, Set<String> excluded,
                                           Consumer<YamlConfiguration> validate)
        throws IOException, InvalidConfigurationException {
        try (var resource = plugin.getResource(name)) {
            if (resource == null) {
                throw new IOException("recurso ausente no JAR: " + name);
            }
            Path file = plugin.getDataFolder().toPath().resolve(name);
            return update(file, new String(resource.readAllBytes(), StandardCharsets.UTF_8), excluded, validate);
        }
    }

    static YamlConfiguration update(Path file, String bundled, Set<String> excluded, Consumer<YamlConfiguration> validate)
        throws IOException, InvalidConfigurationException {
        String original = Files.readString(file, StandardCharsets.UTF_8);
        YamlConfiguration current = ModWhitelist.readYaml(original);
        validate.accept(current);
        YamlConfiguration additions = new YamlConfiguration();
        if (!mergeMissing(current, ModWhitelist.readYaml(bundled), excluded, additions)) {
            return current;
        }

        String serialized = current.saveToString();
        YamlConfiguration updated = ModWhitelist.readYaml(serialized);
        validate.accept(updated);
        String content = preserveOriginal(original, additions, serialized);
        if (!original.equals(Files.readString(file, StandardCharsets.UTF_8))) {
            throw new IOException("o arquivo mudou durante a atualização automática");
        }
        AtomicFiles.write(file.resolveSibling(file.getFileName() + ".pre-atualizacao"), original.getBytes(StandardCharsets.UTF_8));
        AtomicFiles.write(file, content.getBytes(StandardCharsets.UTF_8));
        return updated;
    }

    private static boolean mergeMissing(ConfigurationSection current, ConfigurationSection bundled, Set<String> excluded,
                                        ConfigurationSection rootAdditions) {
        boolean changed = false;
        for (String key : bundled.getKeys(false)) {
            if (excluded.contains(key)) {
                continue;
            }
            Object defaults = bundled.get(key);
            Object existing = current.get(key);
            if (existing == null) {
                copyValue(current, key, defaults);
                if (rootAdditions != null) {
                    copyValue(rootAdditions, key, defaults);
                }
                changed = true;
            } else if (existing instanceof ConfigurationSection section && defaults instanceof ConfigurationSection child) {
                changed |= mergeMissing(section, child, Set.of(), null);
            }
        }
        return changed;
    }

    private static void copyValue(ConfigurationSection section, String key, Object value) {
        if (value instanceof ConfigurationSection child) {
            mergeMissing(section.createSection(key), child, Set.of(), null);
        } else {
            section.set(key, value);
        }
    }

    private static String preserveOriginal(String original, YamlConfiguration additions, String serialized)
        throws InvalidConfigurationException {
        if (!additions.getKeys(false).isEmpty()) {
            String candidate = original + (original.endsWith("\n") ? "\n" : "\n\n") + additions.saveToString();
            try {
                if (withoutHeader(ModWhitelist.readYaml(candidate)).equals(withoutHeader(ModWhitelist.readYaml(serialized)))) {
                    return candidate;
                }
            } catch (InvalidConfigurationException ignored) {
                // A flow-style root or explicit document end must be serialized again.
            }
        }
        return serialized;
    }

    private static String withoutHeader(YamlConfiguration config) {
        config.options().header(null).copyHeader(false);
        return config.saveToString();
    }
}
