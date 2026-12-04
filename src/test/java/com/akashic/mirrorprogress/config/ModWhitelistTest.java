package com.akashic.mirrorprogress.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class ModWhitelistTest {

    @Test
    void bundledDefaultLeavesAllWorldsUnrestricted() throws Exception {
        try (var input = ModWhitelistTest.class.getResourceAsStream("/" + ModWhitelist.FILE_NAME)) {
            ModWhitelist config = ModWhitelist.read(yaml(new String(input.readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(Set.of(), config.allowedByGroup().keySet());
            assertNull(config.groups().groupOf("akashic/plotworld"));
        }
    }

    @Test
    void groupsShareModIdsAcrossWorldsAndMatchExactNamesBeforeGlobs() throws Exception {
        ModWhitelist config = ModWhitelist.read(yaml("""
            grupos:
              principal:
                mundos: ["*"]
                mods-permitidos: ['BuildCraft|Builders']
              decoracao:
                mundos: ["akashic/*", "akashic/plots_?"]
                mods-permitidos: [Minecraft, Chisel, CHISEL]
              mini:
                mundos: ["akashic/plots_X?"]
                mods-permitidos: []
              plots:
                nome: "Plots"
                mundos: [akashic/plotworld, akashic/plot.v2]
            """));

        assertEquals("plots", config.groups().groupOf("Akashic/PlotWorld").id());
        assertEquals("plots", config.groups().groupOf("akashic/plot.v2").id());
        assertEquals("Plots", config.groups().byId("plots").displayName());
        assertEquals("decoracao", config.groups().groupOf("akashic/plotAv2").id());
        assertEquals("decoracao", config.groups().groupOf("akashic/plots_1").id());
        assertEquals("mini", config.groups().groupOf("akashic/plots_x1").id());
        assertEquals("decoracao", config.groups().groupOf("akashic/plots_x12").id());
        assertEquals("principal", config.groups().groupOf("DIM-1").id());
        assertEquals(Set.of("minecraft"), config.allowedByGroup().get("plots"));
        assertEquals(Set.of("minecraft"), config.allowedByGroup().get("mini"));
        assertEquals(Set.of("minecraft", "chisel"), config.allowedByGroup().get("decoracao"));
        assertEquals(List.of("minecraft", "buildcraft|builders"), List.copyOf(config.allowedByGroup().get("principal")));
    }

    @Test
    void migrationPersistsExactWorldNamesAndAllowLists() throws Exception {
        var legacy = yaml("""
            mundos:
              Akashic/Plot.World: []
              Decoracao: [Chisel, 'BuildCraft|Builders']
            """);
        var migrated = ModWhitelist.migrateLegacy(legacy);
        ModWhitelist config = ModWhitelist.read(yaml(migrated.saveToString()));

        var plots = config.groups().groupOf("akashic/plot.world");
        var decoracao = config.groups().groupOf("DECORACAO");
        assertEquals("Akashic/Plot.World", plots.displayName());
        assertEquals(Set.of("minecraft"), config.allowedByGroup().get(plots.id()));
        assertEquals(Set.of("minecraft", "chisel", "buildcraft|builders"), config.allowedByGroup().get(decoracao.id()));
        assertNull(config.groups().groupOf("akashic/other"));
        assertThrows(IllegalArgumentException.class,
            () -> ModWhitelist.migrateLegacy(yaml("mundos: {PlotWorld: [], plotworld: [chisel]}")));
    }

    @Test
    void legacyPacketSelectorsCanRemainInExistingConfigs() throws Exception {
        ModWhitelist config = ModWhitelist.read(yaml("""
            grupos: {plots: {mundos: [akashic/plotworld]}}
            canais-de-acoes:
              Canal.De.Magias: [0, 23, 255, 23]
              OutroCanal: []
            """));
        assertEquals(Set.of("minecraft"), config.allowedByGroup().get("plots"));
        assertEquals("plots", config.groups().groupOf("akashic/plotworld").id());
        assertThrows(IllegalArgumentException.class,
            () -> ModWhitelist.read(yaml("grupos: {}\ncanais-de-acoes: []")));
    }

    @Test
    void malformedPoliciesAreRejectedRatherThanSilentlyDiscarded() {
        for (String invalid : new String[]{
            "",
            "mundo: {}",
            "mundos: {plotworld: []}",
            "grupos: []",
            "grupos: {plots: [world]}",
            "grupos: {plots: {modz-permitidos: [chisel], mundos: [world]}}",
            "grupos: {plots: {nome: [Plots], mundos: [world]}}",
            "grupos: {plots: {mundos: world}}",
            "grupos: {plots: {mundos: [123]}}",
            "grupos: {plots: {mundos: [world], mods-permitidos: chisel}}",
            "grupos: {plots: {mundos: [world], mods-permitidos: ['chisel:block']}}",
            "grupos: {'plots.with.dot': {mundos: [world]}}"
        }) {
            assertThrows(IllegalArgumentException.class, () -> ModWhitelist.read(yaml(invalid)), invalid);
        }
    }

    @Test
    void duplicateYamlKeysCannotSilentlyReplaceACoveredWorld() throws Exception {
        for (String duplicate : List.of("""
            grupos:
              plots: {mundos: [world]}
              'plots': {mundos: [livre]}
            """, "grupos: {}\ngrupos: {}", "grupos: {01: {mundos: [world]}, '1': {mundos: [livre]}}", """
            grupos:
              plots:
                mundos: [world]
                mods-permitidos: []
                mods-permitidos: [chisel]
            """)) {
            var error = assertThrows(InvalidConfigurationException.class, () -> yaml(duplicate));
            assertTrue(error.getMessage().contains("chave duplicada"));
        }
    }

    @Test
    void nullKeysAndRecursiveAliasesAreInvalidConfiguration() {
        assertThrows(InvalidConfigurationException.class, () -> yaml("grupos: {null: {mundos: [world]}}"));
        assertThrows(InvalidConfigurationException.class, () -> yaml("grupos: &self {plots: *self}"));
    }

    @Test
    void emergencyPolicyAppliesVanillaOnlyToEveryWorld() {
        ModWhitelist fallback = ModWhitelist.emergencyVanillaOnly();
        for (String world : List.of("world", "akashic/plots_3", "DIM-1")) {
            assertEquals(Set.of("minecraft"), fallback.allowedByGroup().get(fallback.groups().groupOf(world).id()));
        }
    }

    private static YamlConfiguration yaml(String source) throws InvalidConfigurationException {
        return ModWhitelist.readYaml(source);
    }
}
