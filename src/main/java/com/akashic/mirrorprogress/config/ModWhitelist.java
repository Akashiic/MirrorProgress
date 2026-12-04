package com.akashic.mirrorprogress.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;

/** Whitelists keyed by Bukkit world name, independently of progress groups. */
public final class ModWhitelist {

    public static final String FILE_NAME = "mods-por-mundo.yml";
    private static final Pattern MOD_ID = Pattern.compile("[a-z0-9_][a-z0-9_.|\\-]*");

    private ModWhitelist() {
    }

    public static Map<String, Set<String>> read(ConfigurationSection yaml) {
        if (!yaml.getKeys(false).equals(Set.of("mundos")) || !yaml.isConfigurationSection("mundos")) {
            throw new IllegalArgumentException("use 'mundos: {}' ou um mapa de mundos com listas de modids");
        }
        Map<String, Set<String>> worlds = new LinkedHashMap<>();
        for (var entry : yaml.getConfigurationSection("mundos").getValues(false).entrySet()) {
            String name = entry.getKey();
            if (name.isBlank() || !name.equals(name.trim()) || name.indexOf('*') >= 0 || name.indexOf('?') >= 0) {
                throw new IllegalArgumentException("nome de mundo inválido: " + name);
            }
            if (!(entry.getValue() instanceof List<?> ids)) {
                throw new IllegalArgumentException("o mundo '" + name + "' precisa de uma lista de modids");
            }
            var allowed = new LinkedHashSet<String>();
            allowed.add("minecraft");
            for (Object id : ids) {
                if (!(id instanceof String text) || !MOD_ID.matcher(normalize(text)).matches()) {
                    throw new IllegalArgumentException("modid inválido em '" + name + "': " + id);
                }
                allowed.add(normalize(text));
            }
            if (worlds.putIfAbsent(normalize(name), Collections.unmodifiableSet(allowed)) != null) {
                throw new IllegalArgumentException("mundo repetido: " + name);
            }
        }
        return Collections.unmodifiableMap(worlds);
    }

    public static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
