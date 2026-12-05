package com.akashic.mirrorprogress.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class YamlDefaultsTest {

    @TempDir Path data;

    @Test
    void addsWhitelistOptionsWithoutReformattingGroupsAndComments() throws Exception {
        var file = data.resolve(ModWhitelist.FILE_NAME);
        String original = "# Anotações\ngrupos:\n  plots: # comentário de grupo\n    mundos: [plotworld]\n";
        String bundled = "restricao-absoluta: false\navisos-de-bloqueio: true\ngrupos: {}\n";
        Files.writeString(file, original);

        var result = ModWhitelist.read(YamlDefaults.update(file, bundled, Set.of("grupos"), ModWhitelist::read));
        assertFalse(result.absolute());
        assertTrue(result.blockNotices());
        assertEquals("plots", result.groups().groupOf("plotworld").id());
        String migrated = Files.readString(file);
        assertTrue(migrated.startsWith(original));
        assertTrue(migrated.contains("restricao-absoluta: false"));
        assertEquals(original, Files.readString(data.resolve(file.getFileName() + ".pre-atualizacao")));
        YamlDefaults.update(file, bundled, Set.of("grupos"), ModWhitelist::read);
        assertEquals(migrated, Files.readString(file));
        assertEquals(original, Files.readString(data.resolve(file.getFileName() + ".pre-atualizacao")));
    }

    @Test
    void mergesNestedDefaultsWithEmptyValuesAndCustomMapsIntact() throws Exception {
        var file = data.resolve("config.yml");
        Files.writeString(file, "{avisos: {onde: chat, ao-trocar: false, texto: '', itens: []}, grupos: {custom: [plots]}}\n");
        var yaml = YamlDefaults.update(file, """
            grupos: {padrao: [world]}
            avisos:
              onde: actionbar
              ao-trocar: true
              texto: default
              itens: [default]
              nova-opcao: 7
            """, Set.of("grupos"), options -> { });
        var notices = yaml.getConfigurationSection("avisos");
        assertEquals("chat", notices.getString("onde"));
        assertFalse(notices.getBoolean("ao-trocar"));
        assertEquals("", notices.getString("texto"));
        assertEquals(List.of(), notices.getStringList("itens"));
        assertEquals(7, notices.getInt("nova-opcao"));
        assertEquals(Set.of("custom"), yaml.getConfigurationSection("grupos").getKeys(false));
    }

    @Test
    void leavesInvalidWhitelistFilesUntouched() throws Exception {
        var file = data.resolve(ModWhitelist.FILE_NAME);
        String invalid = "grupos: {plots: {mundos: [plots], something-unrecognized: true}}\n";
        Files.writeString(file, invalid);
        assertThrows(IllegalArgumentException.class, () -> YamlDefaults.update(file,
            "restricao-absoluta: false\ngrupos: {}", Set.of("grupos"), ModWhitelist::read));
        assertEquals(invalid, Files.readString(file));
        assertFalse(Files.exists(data.resolve(file.getFileName() + ".pre-atualizacao")));
    }
}
