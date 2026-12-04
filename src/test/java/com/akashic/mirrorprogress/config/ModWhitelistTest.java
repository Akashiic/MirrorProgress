package com.akashic.mirrorprogress.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
    void additionalActionsKeepExactChannelNamesAndOnlyAcceptPacketBytes() throws Exception {
        ModWhitelist config = ModWhitelist.read(yaml("""
            grupos: {}
            canais-de-acoes:
              Canal.De.Magias: [0, 23, 255, 23]
              OutroCanal: []
            """));
        assertEquals(Set.of("Canal.De.Magias"), config.actionPackets().keySet());
        assertEquals(Set.of(0, 23, 255), config.actionPackets().get("Canal.De.Magias"));
        for (String invalid : List.of("[]", "{'FML|HS': [1]}", "{'MC|Brand': [1]}",
            "{REGISTER: [1]}", "{Canal: [256]}", "{Canal: [-1]}", "{Canal: ['23']}", "{Canal: 23}")) {
            assertThrows(IllegalArgumentException.class,
                () -> ModWhitelist.read(yaml("grupos: {}\ncanais-de-acoes: " + invalid)), invalid);
        }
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

    private static YamlConfiguration yaml(String source) throws InvalidConfigurationException {
        var yaml = new YamlConfiguration();
        yaml.options().pathSeparator('\0');
        yaml.loadFromString(source);
        return yaml;
    }
}
