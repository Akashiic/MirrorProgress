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
import java.util.Optional;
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
public record ModWhitelist(GroupResolver groups, Map<String, Allowances> allowedByGroup, boolean absolute,
                           boolean blockNotices, Set<String> abilityMods) {

    /**
     * Mods whose abilities are triggered only by their own network packets (no Forge event to cancel). In the light
     * mode their packets are dropped in the worlds of groups that do not allow them.
     */
    public static final Set<String> DEFAULT_ABILITY_MODS = Set.of("chromaticraft", "akashic_chromatic_expansion");

    /**
     * @param breakModBlocks whether blocks of mods outside the list can be broken; what they drop that the group
     *                       does not allow is removed instead of reaching the ground
     */
    public record Allowances(Set<String> mods, Set<String> tools, Set<String> spells, Map<String, Set<String>> recipes,
                             boolean breakModBlocks) {
    }

    public enum GrantKind { ITEM, SPELL, RECIPE }

    private static final String TOOLS = "ferramentas-permitidas";
    private static final String SPELLS = "magias-permitidas";
    private static final String RECIPES = "receitas-das-ferramentas";
    public static final String ABSOLUTE = "restricao-absoluta";
    private static final String NOTICES = "avisos-de-bloqueio";
    private static final String BREAK = "quebrar-blocos-de-mods";
    private static final String ABILITY_MODS = "mods-de-habilidades";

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
    private static final Set<String> GROUP_KEYS = Set.of("nome", "mundos", "mods-permitidos", TOOLS, SPELLS, RECIPES,
        BREAK);
    private static final Set<String> FILE_KEYS = Set.of("grupos", "canais-de-acoes", ABSOLUTE, NOTICES, ABILITY_MODS);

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
            Map.of(fallback.id(), new Allowances(Set.of("minecraft"), Set.of(), Set.of(), Map.of(), false)), true, true,
            DEFAULT_ABILITY_MODS);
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
            var tools = readItems(group, id, TOOLS);
            allowedByGroup.put(id, new Allowances(Collections.unmodifiableSet(allowed), tools,
                readItems(group, id, SPELLS), readRecipes(group, id, tools), readGroupFlag(group, id, BREAK, true)));
        }
        // A 1.2.0 file may still contain selectors. The whole channel is now covered automatically.
        if (yaml.contains("canais-de-acoes") && !yaml.isConfigurationSection("canais-de-acoes")) {
            throw new IllegalArgumentException("'canais-de-acoes' era um mapa de canais na versão 1.2.0");
        }
        return new ModWhitelist(new GroupResolver(groups), Collections.unmodifiableMap(allowedByGroup),
            readFlag(yaml, ABSOLUTE, false), readFlag(yaml, NOTICES, true), readAbilityMods(yaml));
    }

    private static Set<String> readAbilityMods(ConfigurationSection yaml) {
        if (!yaml.contains(ABILITY_MODS)) {
            return DEFAULT_ABILITY_MODS;
        }
        if (!(yaml.get(ABILITY_MODS) instanceof List<?> ids)) {
            throw new IllegalArgumentException("'" + ABILITY_MODS + "' precisa ser uma lista de modids");
        }
        var mods = new LinkedHashSet<String>();
        for (Object id : ids) {
            if (!(id instanceof String text) || !isModId(normalize(text)) || normalize(text).equals("minecraft")) {
                throw new IllegalArgumentException("modid inválido em '" + ABILITY_MODS + "': " + id);
            }
            mods.add(normalize(text));
        }
        return Collections.unmodifiableSet(mods);
    }

    private static boolean readGroupFlag(ConfigurationSection group, String id, String key, boolean fallback) {
        if (group.get(key, fallback) instanceof Boolean value) {
            return value;
        }
        throw new IllegalArgumentException("'" + key + "' precisa ser true ou false no grupo '" + id + "'");
    }

    private static boolean readFlag(ConfigurationSection yaml, String key, boolean fallback) {
        if (yaml.get(key, fallback) instanceof Boolean value) {
            return value;
        }
        throw new IllegalArgumentException("'" + key + "' precisa ser true ou false");
    }

    public boolean samePolicy(ModWhitelist other) {
        // Group order breaks ties among world patterns.
        return absolute == other.absolute && blockNotices == other.blockNotices && abilityMods.equals(other.abilityMods)
            && List.copyOf(groups.groups()).equals(List.copyOf(other.groups.groups()))
            && allowedByGroup.equals(other.allowedByGroup);
    }

    /** Edits only the selected group in a document already validated by read(). */
    public boolean appendGrant(ConfigurationSection yaml, WorldGroup target, GrantKind kind, String item, String result) {
        var group = yaml.getConfigurationSection("grupos").getConfigurationSection(target.id());
        var allowed = allowedByGroup.get(target.id());
        return switch (kind) {
            case ITEM -> appendItem(group, TOOLS, allowed.tools(), item);
            case SPELL -> appendItem(group, SPELLS, allowed.spells(), item);
            case RECIPE -> appendRecipe(group, allowed, item, result);
        };
    }

    /**
     * The same grant as {@link #appendGrant}, written into the operator's own text so that every comment and the
     * layout of the file survive. Empty when the layout is not one that can be edited in place; the caller then
     * falls back to {@link #appendGrant} and checks either result with {@link #samePolicy}.
     */
    public Optional<String> appendGrantText(String text, WorldGroup target, GrantKind kind, String item, String result) {
        var allowed = allowedByGroup.get(target.id());
        Optional<String> edited = Optional.of(text);
        if (kind == GrantKind.SPELL) {
            edited = appendTextItem(edited.get(), target, SPELLS, item);
        } else if (!allowed.tools().contains(item)) {
            edited = appendTextItem(edited.get(), target, TOOLS, item);
        }
        if (kind != GrantKind.RECIPE || edited.isEmpty()) {
            return edited;
        }
        Optional<YamlText> doc = YamlText.parse(edited.get());
        MappingNode group = doc.map(yaml -> yaml.mapping(List.of("grupos", target.id()))).orElse(null);
        if (group == null) {
            return Optional.empty();
        }
        if (YamlText.value(group, RECIPES) instanceof SequenceNode recipes) {
            for (Node entry : recipes.getValue()) {
                if (entry instanceof MappingNode recipe && item.equals(YamlText.scalar(YamlText.value(recipe, "ferramenta")))) {
                    return doc.get().appendToList(recipe, "resultados", YamlText.quote(result),
                        List.of(YamlText.quote(result)));
                }
            }
        }
        String tool = "ferramenta: " + YamlText.quote(item);
        String results = "resultados: [" + YamlText.quote(result) + "]";
        return doc.get().appendToList(group, RECIPES, "{" + tool + ", " + results + "}", List.of(tool, results));
    }

    private static Optional<String> appendTextItem(String text, WorldGroup target, String key, String item) {
        return YamlText.parse(text)
            .flatMap(doc -> Optional.ofNullable(doc.mapping(List.of("grupos", target.id())))
                .flatMap(group -> doc.appendToList(group, key, YamlText.quote(item), List.of(YamlText.quote(item)))));
    }

    private static boolean appendItem(ConfigurationSection group, String key, Set<String> items, String item) {
        if (items.contains(item)) {
            return false;
        }
        var entries = new ArrayList<>(items);
        entries.add(item);
        group.set(key, entries);
        return true;
    }

    private static boolean appendRecipe(ConfigurationSection group, Allowances allowed, String tool, String result) {
        var results = new LinkedHashSet<>(allowed.recipes().getOrDefault(tool, Set.of()));
        if (!results.add(result)) {
            return false;
        }
        var recipes = new LinkedHashMap<>(allowed.recipes());
        recipes.put(tool, results);
        var entries = new ArrayList<Map<String, Object>>();
        recipes.forEach((item, outputs) -> {
            var entry = new LinkedHashMap<String, Object>();
            entry.put("ferramenta", item);
            entry.put("resultados", List.copyOf(outputs));
            entries.add(entry);
        });
        appendItem(group, TOOLS, allowed.tools(), tool);
        group.set(RECIPES, entries);
        return true;
    }

    private static Map<String, Set<String>> readRecipes(ConfigurationSection group, String id, Set<String> tools) {
        String key = RECIPES;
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
                || (name.startsWith("arsmagica2:spell/") && (!key.equals(SPELLS) || !isArsSpell(name)))) {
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
