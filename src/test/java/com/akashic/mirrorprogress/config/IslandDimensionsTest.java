package com.akashic.mirrorprogress.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IslandDimensionsTest {

    @TempDir Path data;

    @Test
    void oldBundledConfigGainsTheIslandPatternWithItsTextKept() throws Exception {
        String old = resource("/config-antigo/config-1.8.1.yml");
        Path file = write(old);

        var result = IslandDimensions.upgrade(file);

        assertTrue(result.written());
        assertEquals("skyblock", result.group());
        String now = Files.readString(file);
        assertTrue(now.contains("      - hoshieky_ilhas   # o mundo do HoshiekyBlock\n      - \"hoshieky_ilhas/*\"\n"), now);
        assertEquals(old.lines().filter(l -> l.trim().startsWith("#")).count(),
            now.lines().filter(l -> l.trim().startsWith("#")).count(), "nenhum comentário perdido");
        Settings settings = settings(now);
        assertEquals("skyblock", settings.groups.groupOf("hoshieky_ilhas/dimensions/nether").id());
        assertEquals("skyblock", settings.groups.groupOf("hoshieky_ilhas/dimensions/the_end").id());
        assertEquals("skyblock", settings.groups.groupOf("hoshieky_ilhas").id());
        assertEquals("padrao", settings.groups.groupOf("DIM-1").id());
        assertEquals(old, Files.readString(data.resolve("backups/configuracao/config.yml.pre-ilhas")));

        assertFalse(IslandDimensions.upgrade(file).applies(), "só uma vez");
        assertEquals(now, Files.readString(file));
    }

    @Test
    void flowListIsExtendedInPlace() throws Exception {
        Path file = write(groups("    mundos: [hoshieky_ilhas, ilha_extra] # meu comentário\n"));

        assertTrue(IslandDimensions.upgrade(file).written());

        String now = Files.readString(file);
        assertTrue(now.contains("# meu comentário"), now);
        assertEquals(List.of("hoshieky_ilhas", "ilha_extra", "hoshieky_ilhas/*"),
            yaml(now).getStringList("grupos\0skyblock\0mundos"));
    }

    @Test
    void groupThatAlreadyCoversTheNetherIsLeftAlone() throws Exception {
        for (String worlds : List.of("    mundos: [hoshieky_ilhas, \"hoshieky_ilhas*\"]\n",
            "    mundos: [hoshieky_ilhas, hoshieky_ilhas/dimensions/nether]\n", "    mundos: [ilhas_novas]\n")) {
            String text = groups(worlds);
            Path file = write(text);
            assertFalse(IslandDimensions.upgrade(file).applies(), worlds);
            assertEquals(text, Files.readString(file));
        }
    }

    @Test
    void anotherGroupClaimingTheNetherOnPurposeIsRespected() throws Exception {
        String text = groups("    mundos: [hoshieky_ilhas]\n")
            + "  inferno:\n    nome: \"Inferno\"\n    mundos: [\"hoshieky_ilhas/dimensions/*\"]\n";
        Path file = write(text);

        assertFalse(IslandDimensions.upgrade(file).applies());
        assertEquals(text, Files.readString(file));
    }

    @Test
    void flowMappingIsExtendedInPlaceToo() throws Exception {
        Path file = write("grupo-padrao: padrao\ngrupo-inicial: padrao\n"
            + "grupos: {padrao: {nome: P, mundos: [\"*\"]}, skyblock: {nome: S, mundos: [hoshieky_ilhas]}}\n");

        assertTrue(IslandDimensions.upgrade(file).written());

        assertTrue(Files.readString(file).endsWith("skyblock: {nome: S, mundos: [hoshieky_ilhas, \"hoshieky_ilhas/*\"]}}\n"));
    }

    @Test
    void layoutThatCannotBeEditedSafelyOnlyAsksForTheLine() throws Exception {
        // The list is an alias of another key: appending to it would change that key too.
        String text = "ilhas: &ilhas [hoshieky_ilhas]\n" + groups("    mundos: *ilhas\n");
        Path file = write(text);

        var result = IslandDimensions.upgrade(file);

        assertEquals(text, Files.readString(file));
        assertTrue(result.applies());
        assertFalse(result.written());
        assertEquals("skyblock", result.group());
        assertEquals("- \"hoshieky_ilhas/*\"", IslandDimensions.manualLine());
    }

    private static String groups(String skyblockWorlds) {
        return "grupo-padrao: padrao\ngrupo-inicial: padrao\ngrupos:\n  padrao:\n    nome: \"Mundo Principal\"\n"
            + "    mundos:\n      - \"*\"\n  skyblock:\n    nome: \"SkyBlock\"\n" + skyblockWorlds;
    }

    private Path write(String text) throws Exception {
        Path file = data.resolve("config.yml");
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return file;
    }

    private static YamlConfiguration yaml(String text) throws Exception {
        return ModWhitelist.readYaml(text);
    }

    private static Settings settings(String text) throws Exception {
        YamlConfiguration config = yaml(text);
        config.options().pathSeparator('.');
        return new Settings(config);
    }

    private static String resource(String name) throws Exception {
        try (var in = IslandDimensionsTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
