package com.akashic.mirrorprogress.config;

import com.akashic.mirrorprogress.group.GroupResolver;
import com.akashic.mirrorprogress.group.WorldGroup;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/** Mod allowlists for named groups of worlds, independently of the progress groups. */
public record ModWhitelist(GroupResolver groups, Map<String, Set<String>> allowedByGroup) {

    public static final String FILE_NAME = "world-whitelist-mods.yml";
    public static final String LEGACY_FILE_NAME = "mods-por-mundo.yml";
    private static final Pattern MOD_ID = Pattern.compile("[a-z0-9_][a-z0-9_.|\\-]*");
    private static final Set<String> GROUP_KEYS = Set.of("nome", "mundos", "mods-permitidos");
    private static final Set<String> FILE_KEYS = Set.of("grupos", "canais-de-acoes");

    public static ModWhitelist read(ConfigurationSection yaml) {
        if (!FILE_KEYS.containsAll(yaml.getKeys(false)) || !yaml.isConfigurationSection("grupos")) {
            throw new IllegalArgumentException("use 'grupos: {}' ou defina os grupos com 'mundos' e 'mods-permitidos'");
        }
        var groups = new ArrayList<WorldGroup>();
        Map<String, Set<String>> allowedByGroup = new LinkedHashMap<>();
        for (var entry : yaml.getConfigurationSection("grupos").getValues(false).entrySet()) {
            String id = entry.getKey();
            if (!(entry.getValue() instanceof ConfigurationSection group)
                || !GROUP_KEYS.containsAll(group.getKeys(false))) {
                throw new IllegalArgumentException("use 'nome', 'mundos' e 'mods-permitidos' no grupo '" + id + "'");
            }
            if (!(group.get("nome", id) instanceof String name)
                || !(group.get("mundos") instanceof List<?> worlds)
                || !(group.get("mods-permitidos", List.of()) instanceof List<?> modIds)) {
                throw new IllegalArgumentException("o grupo '" + id
                    + "' precisa de uma lista de mundos, com nome e lista de modids opcionais");
            }
            var patterns = new ArrayList<String>();
            for (Object world : worlds) {
                if (!(world instanceof String pattern) || pattern.isBlank() || !pattern.equals(pattern.trim())) {
                    throw new IllegalArgumentException("padrão de mundo inválido no grupo '" + id + "': " + world);
                }
                patterns.add(pattern);
            }
            groups.add(new WorldGroup(id, name, patterns));

            var allowed = new LinkedHashSet<String>();
            allowed.add("minecraft");
            for (Object modId : modIds) {
                if (!(modId instanceof String text) || !isModId(normalize(text))) {
                    throw new IllegalArgumentException("modid inválido no grupo '" + id + "': " + modId);
                }
                allowed.add(normalize(text));
            }
            allowedByGroup.put(id, Collections.unmodifiableSet(allowed));
        }
        // A 1.2.0 file may still contain selectors. The whole channel is now covered automatically.
        if (yaml.contains("canais-de-acoes") && !yaml.isConfigurationSection("canais-de-acoes")) {
            throw new IllegalArgumentException("'canais-de-acoes' era um mapa de canais na versão 1.2.0");
        }
        return new ModWhitelist(new GroupResolver(groups), Collections.unmodifiableMap(allowedByGroup));
    }

    /** Converts the previous exact-name format without widening any of its policies. */
    public static YamlConfiguration migrateLegacy(ConfigurationSection legacy) {
        if (!legacy.getKeys(false).equals(Set.of("mundos")) || !legacy.isConfigurationSection("mundos")) {
            throw new IllegalArgumentException(LEGACY_FILE_NAME + " precisa de um mapa 'mundos'");
        }
        var grouped = new YamlConfiguration();
        var groups = grouped.createSection("grupos");
        var seen = new LinkedHashSet<String>();
        for (var entry : legacy.getConfigurationSection("mundos").getValues(false).entrySet()) {
            String world = entry.getKey();
            if (world.isBlank() || !world.equals(world.trim()) || world.indexOf('*') >= 0 || world.indexOf('?') >= 0
                || !seen.add(normalize(world)) || !(entry.getValue() instanceof List<?> ids)) {
                throw new IllegalArgumentException("regra inválida para o mundo '" + world + "' em " + LEGACY_FILE_NAME);
            }
            var group = groups.createSection("mundo-" + seen.size());
            group.set("nome", world);
            group.set("mundos", List.of(world));
            group.set("mods-permitidos", ids);
        }
        return grouped;
    }

    public static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public static boolean isModId(String id) {
        return MOD_ID.matcher(id).matches();
    }
}
