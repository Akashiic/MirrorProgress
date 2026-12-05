package com.akashic.mirrorprogress.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.NodeTuple;

class YamlDefaultsTest {

    private static final Set<String> CONFIG_OWNED = Set.of("grupos", "bloqueios", "grupo-padrao", "grupo-inicial");

    @TempDir Path data;

    @Test
    void addsWhitelistOptionsWithTheirCommentsAfterTheOperatorsText() throws Exception {
        var file = data.resolve(ModWhitelist.FILE_NAME);
        String original = "# Anotações\ngrupos:\n  plots: # comentário de grupo\n    mundos: [plotworld]\n";
        Files.writeString(file, original);

        var update = YamlDefaults.update(file, bundled(ModWhitelist.FILE_NAME), Set.of("grupos"), ModWhitelist::read);
        var result = ModWhitelist.read(update.config());
        assertTrue(update.written());
        assertEquals(List.of(ModWhitelist.ABSOLUTE, "mods-de-habilidades", "avisos-de-bloqueio"), update.added());
        assertFalse(result.absolute());
        assertTrue(result.blockNotices());
        assertEquals("plots", result.groups().groupOf("plotworld").id());
        String migrated = Files.readString(file);
        assertTrue(migrated.startsWith(original));
        assertTrue(migrated.contains("# true (absoluta): também filtra"), migrated);
        assertTrue(migrated.contains("\nrestricao-absoluta: false\n"), migrated);
        assertEquals(original, Files.readString(data.resolve("backups/configuracao").resolve(file.getFileName() + ".pre-atualizacao")));

        var again = YamlDefaults.update(file, bundled(ModWhitelist.FILE_NAME), Set.of("grupos"), ModWhitelist::read);
        assertFalse(again.written());
        assertEquals(List.of(), again.added());
        assertEquals(migrated, Files.readString(file));
    }

    @Test
    void nestedOptionsArriveNextToTheirSiblingsWithEveryCommentKept() throws Exception {
        String bundled = bundled("config.yml");
        String stripped = bundled.replace("  # Registrar cada troca em logs/trocas-AAAA-MM.log.\n  registro-de-trocas: true\n", "");
        stripped = stripped.substring(0, stripped.indexOf("\navisos:")) + "\n";
        assertFalse(stripped.contains("registro-de-trocas"));
        var file = data.resolve("config.yml");
        Files.writeString(file, stripped);

        var update = YamlDefaults.update(file, bundled, CONFIG_OWNED, yaml -> { });
        assertTrue(update.written());
        assertEquals(List.of("seguranca.registro-de-trocas", "avisos"), update.added());
        String result = Files.readString(file);
        assertCommentsKept(stripped, result);
        assertTrue(result.contains("  # Registrar cada troca em logs/trocas-AAAA-MM.log.\n  registro-de-trocas: true\n"), result);
        assertTrue(result.contains("  # Avisar o jogador quando o progresso dele é trocado.\n"), result);
        assertEquals(semantic(bundled), semantic(result));
    }

    @Test
    void everyBundledEntryCanBeRestoredWithoutLosingAComment() throws Exception {
        for (String name : List.of("config.yml", "mensagens.yml", ModWhitelist.FILE_NAME)) {
            String bundled = bundled(name);
            Set<String> owned = name.equals("config.yml") ? CONFIG_OWNED : name.equals(ModWhitelist.FILE_NAME)
                ? Set.of("grupos") : Set.of();
            YamlText doc = YamlText.parse(bundled).orElseThrow();
            List<String> checked = new ArrayList<>();
            forEachEntry(doc, doc.root(), "", owned, true, (path, entry) -> {
                int[] range = doc.entryLineRange(entry);
                List<String> lines = new ArrayList<>(Arrays.asList(doc.lines()));
                lines.subList(range[0], range[1] + 1).clear();
                String stripped = String.join("\n", lines);
                Path file = data.resolve(name);
                Files.writeString(file, stripped);
                var update = YamlDefaults.update(file, bundled, owned, yaml -> { });
                assertTrue(update.written(), name + " " + path);
                assertEquals(List.of(path), update.added(), name);
                String result = Files.readString(file);
                assertCommentsKept(stripped, result);
                assertEquals(semantic(bundled), semantic(result), name + " " + path);
                checked.add(path);
            });
            assertFalse(checked.isEmpty(), name);
        }
    }

    @Test
    void sectionsEndingInANestedSectionKeepBothInsertionsInPlace() throws Exception {
        var file = data.resolve("config.yml");
        String original = "# topo\nraiz:\n  a: 1\n  sub:\n    x: 1 # fim\nfinal: true\n";
        String bundled = "raiz:\n  a: 1\n  sub:\n    x: 1\n    # novo em sub\n    y: 2\n  # novo em raiz\n  b: 3\nfinal: true\n";
        Files.writeString(file, original);
        var update = YamlDefaults.update(file, bundled, Set.of(), yaml -> { });
        assertTrue(update.written());
        assertEquals("# topo\nraiz:\n  a: 1\n  sub:\n    x: 1 # fim\n    # novo em sub\n    y: 2\n  # novo em raiz\n  b: 3\n"
            + "final: true\n", Files.readString(file));
    }

    @Test
    void windowsLineEndingsAreKept() throws Exception {
        var file = data.resolve("config.yml");
        Files.writeString(file, "# topo\r\navisos:\r\n  onde: chat\r\n");
        var update = YamlDefaults.update(file, "avisos:\n  onde: actionbar\n  # novo\n  ao-trocar: true\n", Set.of(), yaml -> { });
        assertTrue(update.written());
        assertEquals("# topo\r\navisos:\r\n  onde: chat\r\n  # novo\r\n  ao-trocar: true\r\n", Files.readString(file));
    }

    @Test
    void layoutsThatCannotBeEditedInPlaceAreLeftUntouched() throws Exception {
        var file = data.resolve("config.yml");
        String flow = "{avisos: {onde: chat, ao-trocar: false, texto: '', itens: []}, grupos: {custom: [plots]}}\n";
        Files.writeString(file, flow);
        var update = YamlDefaults.update(file, """
            grupos: {padrao: [world]}
            avisos:
              onde: actionbar
              ao-trocar: true
              nova-opcao: 7
            """, Set.of("grupos"), options -> { });
        assertTrue(update.skipped());
        assertEquals(List.of("avisos.nova-opcao"), update.added());
        assertEquals(flow, Files.readString(file));
        assertEquals("chat", update.config().getConfigurationSection("avisos").getString("onde"));
        assertFalse(Files.exists(data.resolve("backups/configuracao/config.yml.pre-atualizacao")));
    }

    @Test
    void oldCopiesMoveIntoTheBackupFolderKeepingTheNewer() throws Exception {
        Files.writeString(data.resolve("config.yml.pre-atualizacao"), "velho");
        Files.writeString(data.resolve(ModWhitelist.LAST_GOOD_FILE_NAME), "grupos: {}\n");
        Files.writeString(data.resolve("world-whitelist-mods.yml.pre-edicao"), "antigo");
        Path backups = YamlDefaults.backupFolder(data);
        Files.createDirectories(backups);
        Files.writeString(backups.resolve("world-whitelist-mods.yml.pre-edicao"), "novo");
        Files.setLastModifiedTime(data.resolve("world-whitelist-mods.yml.pre-edicao"),
            java.nio.file.attribute.FileTime.fromMillis(1_000));
        Files.writeString(data.resolve("config.yml"), "fica: true\n");

        YamlDefaults.moveOldCopies(data, java.util.logging.Logger.getAnonymousLogger());
        assertEquals("velho", Files.readString(backups.resolve("config.yml.pre-atualizacao")));
        assertEquals("grupos: {}\n", Files.readString(backups.resolve(ModWhitelist.LAST_GOOD_FILE_NAME)));
        assertEquals("novo", Files.readString(backups.resolve("world-whitelist-mods.yml.pre-edicao")));
        try (var left = Files.list(data)) {
            assertEquals(List.of("backups", "config.yml"),
                left.map(path -> path.getFileName().toString()).sorted().toList());
        }
    }

    @Test
    void leavesInvalidWhitelistFilesUntouched() throws Exception {
        var file = data.resolve(ModWhitelist.FILE_NAME);
        String invalid = "grupos: {plots: {mundos: [plots], something-unrecognized: true}}\n";
        Files.writeString(file, invalid);
        assertThrows(IllegalArgumentException.class, () -> YamlDefaults.update(file,
            "restricao-absoluta: false\ngrupos: {}", Set.of("grupos"), ModWhitelist::read));
        assertEquals(invalid, Files.readString(file));
        assertFalse(Files.exists(data.resolve("backups/configuracao").resolve(file.getFileName() + ".pre-atualizacao")));
    }

    // ----------------------------------------------------------------------------------------------------------

    @FunctionalInterface
    private interface EntryCheck {
        void check(String path, NodeTuple entry) throws Exception;
    }

    private static void forEachEntry(YamlText doc, MappingNode mapping, String prefix, Set<String> owned, boolean root,
                                     EntryCheck check) throws Exception {
        for (NodeTuple entry : mapping.getValue()) {
            String key = YamlText.scalar(entry.getKeyNode());
            if (root && owned.contains(key)) {
                continue;
            }
            if (mapping.getValue().size() > 1) {
                check.check(prefix + key, entry);
            }
            if (entry.getValueNode() instanceof MappingNode child && !doc.isFlow(child)) {
                forEachEntry(doc, child, prefix + key + ".", owned, false, check);
            }
        }
    }

    private static void assertCommentsKept(String before, String after) {
        List<String> remaining = new ArrayList<>(after.lines().toList());
        for (String line : before.lines().toList()) {
            if (line.contains("#")) {
                assertTrue(remaining.remove(line), "comentário perdido: " + line);
            }
        }
    }

    /** Every value by its path, regardless of the order of the keys. */
    private static Map<String, Object> semantic(String text) throws Exception {
        YamlConfiguration yaml = ModWhitelist.readYaml(text);
        Map<String, Object> values = new TreeMap<>();
        yaml.getValues(true).forEach((path, value) -> {
            if (!(value instanceof ConfigurationSection)) {
                values.put(path, value);
            }
        });
        return values;
    }

    private static String bundled(String name) throws IOException {
        try (var input = YamlDefaultsTest.class.getResourceAsStream("/" + name)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
