package com.akashic.mirrorprogress.config;

import com.akashic.mirrorprogress.group.GroupResolver;
import com.akashic.mirrorprogress.group.WorldGroup;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

/** Mod allowlists for named groups of worlds, independently of the progress groups. */
public record ModWhitelist(GroupResolver groups, Map<String, Allowances> allowedByGroup) {

    public record Allowances(Set<String> mods, Set<String> tools, Set<String> spells, Map<String, Set<String>> recipes) {
    }

    public static final String FILE_NAME = "world-whitelist-mods.yml";
    public static final String LEGACY_FILE_NAME = "mods-por-mundo.yml";
    public static final String LAST_GOOD_FILE_NAME = "world-whitelist-mods.last-good.yml";
    private static final Pattern MOD_ID = Pattern.compile("[a-z0-9_][a-z0-9_.|\\-]*");
    private static final Pattern ITEM_ID = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.|\\-]*:[A-Za-z0-9_./|\\-]+");
    private static final Pattern ARS_SPELL = Pattern.compile("arsmagica2:spell/[0-9a-f]{64}");
    private static final Set<String> ARS_SPELL_ITEMS = Set.of("arsmagica2:spellBase", "arsmagica2:spellBook",
        "arsmagica2:arcane_spellbook",
        "arsmagica2:spellStaffNovice", "arsmagica2:spellStaffJourneyman", "arsmagica2:spellStaffMaster",
        "arsmagica2:magitechStaff");
    private static final Set<String> GROUP_KEYS = Set.of("nome", "mundos", "mods-permitidos",
        "ferramentas-permitidas", "magias-permitidas", "receitas-das-ferramentas");
    private static final Set<String> FILE_KEYS = Set.of("grupos", "canais-de-acoes");

    public static YamlConfiguration readYaml(String content) throws InvalidConfigurationException {
        // Bukkit's SnakeYAML accepts duplicate keys and silently discards the earlier rule.
        try {
            Node root = new Yaml().compose(new StringReader(content));
            if (root != null) {
                checkUniqueKeys(root);
            }
        } catch (YAMLException e) {
            throw new InvalidConfigurationException(e);
        }
        var yaml = new YamlConfiguration();
        yaml.options().pathSeparator('\0');
        yaml.loadFromString(content);
        return yaml;
    }

    private static void checkUniqueKeys(Node root) throws InvalidConfigurationException {
        var scalars = new ScalarKeys();
        Set<Node> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        var pending = new ArrayDeque<Node>();
        pending.push(root);
        while (!pending.isEmpty()) {
            Node node = pending.pop();
            if (!visited.add(node)) {
                continue;
            }
            if (node.isTwoStepsConstruction()) {
                throw new InvalidConfigurationException("referência YAML circular");
            }
            if (node instanceof MappingNode mapping) {
                Set<String> keys = new HashSet<>();
                for (var entry : mapping.getValue()) {
                    if (!(entry.getKeyNode() instanceof ScalarNode key) || Tag.NULL.equals(key.getTag())) {
                        throw new InvalidConfigurationException("chave YAML inválida na linha "
                            + (entry.getKeyNode().getStartMark().getLine() + 1));
                    }
                    if (!keys.add(scalars.name(key))) {
                        throw new InvalidConfigurationException("chave duplicada '" + key.getValue()
                            + "' na linha " + (key.getStartMark().getLine() + 1));
                    }
                    pending.push(entry.getValueNode());
                }
            } else if (node instanceof SequenceNode sequence) {
                pending.addAll(sequence.getValue());
            }
        }
    }

    private static final class ScalarKeys extends SafeConstructor {
        String name(ScalarNode key) {
            // Bukkit converts parsed map keys to strings.
            return Tag.MERGE.equals(key.getTag()) ? key.getValue() : String.valueOf(constructObject(key));
        }
    }

    public static ModWhitelist emergencyVanillaOnly() {
        var fallback = new WorldGroup("contingencia", "Contingência", List.of("*"));
        return new ModWhitelist(new GroupResolver(List.of(fallback)),
            Map.of(fallback.id(), new Allowances(Set.of("minecraft"), Set.of(), Set.of(), Map.of())));
    }

    public static ModWhitelist read(ConfigurationSection yaml) {
        if (!FILE_KEYS.containsAll(yaml.getKeys(false)) || !yaml.isConfigurationSection("grupos")) {
            throw new IllegalArgumentException("use 'grupos: {}' ou defina os grupos com 'mundos' e 'mods-permitidos'");
        }
        var groups = new ArrayList<WorldGroup>();
        Map<String, Allowances> allowedByGroup = new LinkedHashMap<>();
        for (var entry : yaml.getConfigurationSection("grupos").getValues(false).entrySet()) {
            String id = entry.getKey();
            if (!(entry.getValue() instanceof ConfigurationSection group)
                || !GROUP_KEYS.containsAll(group.getKeys(false))) {
                throw new IllegalArgumentException("grupo inválido ou opção desconhecida em '" + id + "'");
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
            var tools = readItems(group, id, "ferramentas-permitidas");
            allowedByGroup.put(id, new Allowances(Collections.unmodifiableSet(allowed), tools,
                readItems(group, id, "magias-permitidas"), readRecipes(group, id, tools)));
        }
        // A 1.2.0 file may still contain selectors. The whole channel is now covered automatically.
        if (yaml.contains("canais-de-acoes") && !yaml.isConfigurationSection("canais-de-acoes")) {
            throw new IllegalArgumentException("'canais-de-acoes' era um mapa de canais na versão 1.2.0");
        }
        return new ModWhitelist(new GroupResolver(groups), Collections.unmodifiableMap(allowedByGroup));
    }

    private static Map<String, Set<String>> readRecipes(ConfigurationSection group, String id, Set<String> tools) {
        String key = "receitas-das-ferramentas";
        if (!(group.get(key, List.of()) instanceof List<?> entries)) {
            throw new IllegalArgumentException("'" + key + "' precisa ser uma lista no grupo '" + id + "'");
        }
        var recipes = new LinkedHashMap<String, Set<String>>();
        for (Object entry : entries) {
            if (!(entry instanceof Map<?, ?> recipe) || !recipe.keySet().equals(Set.of("ferramenta", "resultados"))
                || !(recipe.get("ferramenta") instanceof String tool) || !tools.contains(tool)
                || !(recipe.get("resultados") instanceof List<?> results) || recipes.containsKey(tool)) {
                throw new IllegalArgumentException("em '" + key + "', liste cada ferramenta permitida e seus resultados uma vez"
                    + " no grupo '" + id + "': " + entry);
            }
            var names = new LinkedHashSet<String>();
            for (Object result : results) {
                if (!(result instanceof String name) || !ITEM_ID.matcher(name).matches() || isArsSpell(name)) {
                    throw new IllegalArgumentException("resultado de receita inválido no grupo '" + id + "': " + result);
                }
                names.add(name);
            }
            recipes.put(tool, Collections.unmodifiableSet(names));
        }
        return Collections.unmodifiableMap(recipes);
    }

    private static Set<String> readItems(ConfigurationSection group, String id, String key) {
        if (!(group.get(key, List.of()) instanceof List<?> entries)) {
            throw new IllegalArgumentException("'" + key + "' precisa ser uma lista no grupo '" + id + "'");
        }
        var result = new LinkedHashSet<String>();
        for (Object entry : entries) {
            if (!(entry instanceof String name) || !ITEM_ID.matcher(name).matches()
                || (name.startsWith("arsmagica2:spell/") && (!key.equals("magias-permitidas") || !isArsSpell(name)))) {
                throw new IllegalArgumentException("ID inválido em '" + key + "' no grupo '" + id + "': " + entry);
            }
            if (ARS_SPELL_ITEMS.contains(name)) {
                throw new IllegalArgumentException("no grupo '" + id + "', use /mp item para copiar a chave da magia de " + name);
            }
            result.add(name);
        }
        return Collections.unmodifiableSet(result);
    }

    public static boolean isArsSpell(String name) {
        return ARS_SPELL.matcher(name).matches();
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
