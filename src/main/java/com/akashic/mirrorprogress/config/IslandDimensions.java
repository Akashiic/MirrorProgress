package com.akashic.mirrorprogress.config;

import com.akashic.mirrorprogress.group.GroupResolver;
import com.akashic.mirrorprogress.group.WorldGroup;
import com.akashic.mirrorprogress.util.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.yaml.snakeyaml.nodes.MappingNode;

/**
 * One-time upgrade of config.yml files written before HoshiekyBlock's Nether and End were known: HoshiekyBlock names
 * them {@code hoshieky_ilhas/dimensions/nether} and {@code .../the_end}, so a group that lists only
 * {@code hoshieky_ilhas} left them to the default group and the island portal swapped the inventory. Such a group gets
 * {@code "hoshieky_ilhas/*"}, appended in place like {@code /mp liberar} does; {@code YamlDefaults} only adds missing
 * options, never list items.
 */
public final class IslandDimensions {

    static final String ISLANDS = "hoshieky_ilhas";
    static final String PATTERN = "hoshieky_ilhas/*";
    private static final String NETHER = "hoshieky_ilhas/dimensions/nether";

    /** What the upgrade did. {@code group} is null when nothing applies; {@code written} false means paste it by hand. */
    public record Result(String group, boolean written) {
        public boolean applies() {
            return group != null;
        }
    }

    private IslandDimensions() {
    }

    /** Upgrades the file when a group needs it; a copy of the previous text goes to {@code backups/configuracao}. */
    public static Result upgrade(Path file) throws IOException, InvalidConfigurationException {
        String original = Files.readString(file, StandardCharsets.UTF_8);
        String group = groupNeedingIt(ModWhitelist.readYaml(original));
        if (group == null) {
            return new Result(null, false);
        }
        Optional<String> edited = edit(original, group);
        if (edited.isEmpty()) {
            return new Result(group, false);
        }
        if (!original.equals(Files.readString(file, StandardCharsets.UTF_8))) {
            throw new IOException("o arquivo mudou durante a atualização automática");
        }
        AtomicFiles.write(YamlDefaults.backupFolder(file.getParent()).resolve(file.getFileName() + ".pre-ilhas"),
            original.getBytes(StandardCharsets.UTF_8));
        AtomicFiles.write(file, edited.get().getBytes(StandardCharsets.UTF_8));
        return new Result(group, true);
    }

    /** The line an operator pastes under the group's {@code mundos} when the file cannot be edited safely. */
    public static String manualLine() {
        return "- " + YamlText.quote(PATTERN);
    }

    /**
     * The group that lists exactly {@code hoshieky_ilhas} while none of its own patterns covers the islands' Nether,
     * or null. A group naming the Nether some other way, or another group claiming it more specifically, is left alone
     * (the edit is only written when it makes the Nether resolve to that group, see {@link #edit}).
     */
    static String groupNeedingIt(YamlConfiguration config) {
        ConfigurationSection groups = config.getConfigurationSection("grupos");
        if (groups == null) {
            return null;
        }
        for (String id : groups.getKeys(false)) {
            ConfigurationSection group = groups.getConfigurationSection(id);
            if (group == null) {
                continue;
            }
            List<String> worlds = group.getStringList("mundos");
            if (worlds.contains(ISLANDS)
                && new GroupResolver(List.of(new WorldGroup(id, id, worlds))).groupOf(NETHER) == null
                && !claimedElsewhere(groups, id)) {
                return id;
            }
        }
        return null;
    }

    /** Whether another group names the Nether itself, or with a glob at least as specific as the one we would add. */
    private static boolean claimedElsewhere(ConfigurationSection groups, String id) {
        for (String other : groups.getKeys(false)) {
            ConfigurationSection group = groups.getConfigurationSection(other);
            if (other.equals(id) || group == null) {
                continue;
            }
            for (String pattern : group.getStringList("mundos")) {
                if (specificity(pattern) >= specificity(PATTERN)
                    && new GroupResolver(List.of(new WorldGroup(other, other, List.of(pattern)))).groupOf(NETHER) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Same measure as GroupResolver's: fixed characters 2, {@code ?} 1, {@code *} 0 (an exact name is the maximum). */
    private static int specificity(String pattern) {
        int score = 0;
        for (char c : pattern.toCharArray()) {
            score += c == '*' ? 0 : c == '?' ? 1 : 2;
        }
        return score;
    }

    /**
     * The text with the pattern appended to the group's list, or empty when that cannot be done in place, when the
     * result is anything but that one list gaining that one item, or when the Nether would still not be in the group.
     */
    static Optional<String> edit(String original, String group) {
        try {
            YamlConfiguration expected = ModWhitelist.readYaml(original);
            ConfigurationSection section = expected.getConfigurationSection("grupos").getConfigurationSection(group);
            List<String> worlds = new ArrayList<>(section.getStringList("mundos"));
            worlds.add(PATTERN);
            section.set("mundos", worlds);

            Optional<String> edited = YamlText.parse(original).flatMap(doc -> {
                MappingNode node = doc.mapping(List.of("grupos", group));
                return node == null ? Optional.empty()
                    : doc.appendToList(node, "mundos", YamlText.quote(PATTERN), List.of(YamlText.quote(PATTERN)));
            });
            if (edited.isEmpty()) {
                return Optional.empty();
            }
            YamlConfiguration updated = ModWhitelist.readYaml(edited.get());
            if (!YamlDefaults.withoutHeader(updated).equals(YamlDefaults.withoutHeader(expected))) {
                return Optional.empty();
            }
            updated.options().pathSeparator('.');
            Settings settings = new Settings(updated);
            WorldGroup nether = settings.groups.groupOf(NETHER);
            return nether != null && nether.id().equals(group) ? edited : Optional.empty();
        } catch (InvalidConfigurationException | RuntimeException e) {
            return Optional.empty();
        }
    }
}
