package com.akashic.mirrorprogress.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class ModWhitelistTest {

    @Test
    void legacyConfigurationsDefaultToLightModeAndModeParticipatesInPolicyComparison() throws Exception {
        var light = ModWhitelist.read(yaml("grupos: {plots: {mundos: [world]}}"));
        var strict = ModWhitelist.read(yaml("restricao-absoluta: true\ngrupos: {plots: {mundos: [world]}}"));
        var silent = ModWhitelist.read(yaml("avisos-de-bloqueio: false\ngrupos: {plots: {mundos: [world]}}"));
        assertFalse(light.absolute());
        assertTrue(light.blockNotices());
        assertTrue(strict.absolute());
        assertFalse(silent.blockNotices());
        assertFalse(light.samePolicy(strict));
        assertFalse(light.samePolicy(silent));
        assertTrue(ModWhitelist.emergencyVanillaOnly().absolute());
        assertThrows(IllegalArgumentException.class, () -> ModWhitelist.read(yaml("restricao-absoluta: 'true'\ngrupos: {}")));
    }

    @Test
    void abilityModsDefaultToChromatiCraftAndCanBeChanged() throws Exception {
        var defaults = ModWhitelist.read(yaml("grupos: {plots: {mundos: [plots]}}"));
        assertEquals(ModWhitelist.DEFAULT_ABILITY_MODS, defaults.abilityMods());
        var custom = ModWhitelist.read(yaml("mods-de-habilidades: [ChromatiCraft, botania]\ngrupos: {}"));
        assertEquals(Set.of("chromaticraft", "botania"), custom.abilityMods());
        var none = ModWhitelist.read(yaml("mods-de-habilidades: []\ngrupos: {}"));
        assertEquals(Set.of(), none.abilityMods());
        assertFalse(defaults.samePolicy(ModWhitelist.read(yaml("mods-de-habilidades: []\ngrupos: {plots: {mundos: [plots]}}"))));
        for (String bad : List.of("mods-de-habilidades: chromaticraft", "mods-de-habilidades: [minecraft]",
            "mods-de-habilidades: ['mod com espaço']")) {
            assertThrows(IllegalArgumentException.class, () -> ModWhitelist.read(yaml(bad + "\ngrupos: {}")), bad);
        }
    }

    @Test
    void breakingModBlocksIsAllowedByDefaultAndConfigurablePerGroup() throws Exception {
        var config = ModWhitelist.read(yaml("""
            grupos:
              plots: {mundos: [plots]}
              eventos: {mundos: [eventos], quebrar-blocos-de-mods: false}
            """));
        assertTrue(config.allowedByGroup().get("plots").breakModBlocks());
        assertFalse(config.allowedByGroup().get("eventos").breakModBlocks());
        assertFalse(ModWhitelist.emergencyVanillaOnly().allowedByGroup().values().iterator().next().breakModBlocks());
        assertThrows(IllegalArgumentException.class, () -> ModWhitelist.read(
            yaml("grupos: {plots: {mundos: [plots], quebrar-blocos-de-mods: 'sim'}}")));
        var same = ModWhitelist.read(yaml("grupos: {plots: {mundos: [plots]}, eventos: {mundos: [eventos]}}"));
        assertFalse(config.samePolicy(same));
    }

    @Test
    void commandsAppendInTheResolvedGroupAndInTheRequiredLists() throws Exception {
        var yaml = yaml("""
            grupos:
              principal:
                mundos: ["*"]
              plots:
                mundos: [akashic/plotworld]
                ferramentas-permitidas: ["Mekanism:AtomicDisassembler"]
                receitas-das-ferramentas:
                  - ferramenta: "Mekanism:AtomicDisassembler"
                    resultados: ["mod:preserved"]
            """);
        var initial = ModWhitelist.read(yaml);
        var group = initial.groups().groupOf("akashic/plotworld");
        String hammer = "allthemodiumlegacy:processing_hammer";
        String spell = "arsmagica2:spell/" + "a".repeat(64);
        assertTrue(initial.appendGrant(yaml, group, ModWhitelist.GrantKind.RECIPE, hammer, "mod:result"));
        var edited = ModWhitelist.read(yaml(yaml.saveToString()));
        assertTrue(edited.appendGrant(yaml, group, ModWhitelist.GrantKind.SPELL, spell, null));
        assertTrue(edited.appendGrant(yaml, group, ModWhitelist.GrantKind.ITEM, "Chisel:chisel", null));
        var persisted = ModWhitelist.read(yaml(yaml.saveToString()));
        var allowance = persisted.allowedByGroup().get(group.id());

        assertEquals(Set.of(hammer, "Mekanism:AtomicDisassembler", "Chisel:chisel"), allowance.tools());
        assertEquals(Set.of(spell), allowance.spells());
        assertEquals(Map.of(hammer, Set.of("mod:result"), "Mekanism:AtomicDisassembler", Set.of("mod:preserved")),
            allowance.recipes());
        assertEquals(initial.allowedByGroup().get("principal"), persisted.allowedByGroup().get("principal"));
        String beforeDuplicate = yaml.saveToString();
        assertTrue(!persisted.appendGrant(yaml, group, ModWhitelist.GrantKind.RECIPE, hammer, "mod:result"));
        assertEquals(beforeDuplicate, yaml.saveToString());
        assertTrue(!initial.samePolicy(persisted));
        assertTrue(persisted.samePolicy(ModWhitelist.read(yaml(beforeDuplicate))));
    }

    @Test
    void exactItemsAndArsSpellKeysBelongOnlyToTheirGroup() throws Exception {
        String key = "arsmagica2:spell/" + "a".repeat(64);
        var config = ModWhitelist.read(yaml("""
            grupos:
              plots:
                mundos: [akashic/plotworld]
                ferramentas-permitidas: ["Mekanism:AtomicDisassembler", "Mekanism:AtomicDisassembler"]
                magias-permitidas: ["Thaumcraft:FocusFire", "%s"]
                receitas-das-ferramentas:
                  - ferramenta: "Mekanism:AtomicDisassembler"
                    resultados: ["other:output"]
              other:
                mundos: [other]
            """.formatted(key)));
        var plots = config.allowedByGroup().get("plots");
        assertEquals(Set.of("minecraft"), plots.mods());
        assertEquals(Set.of("Mekanism:AtomicDisassembler"), plots.tools());
        assertEquals(Set.of("Thaumcraft:FocusFire", key), plots.spells());
        assertEquals(Map.of("Mekanism:AtomicDisassembler", Set.of("other:output")), plots.recipes());
        assertEquals(Set.of(), config.allowedByGroup().get("other").tools());
        assertEquals(Set.of(), config.allowedByGroup().get("other").spells());
    }

    @Test
    void rejectsBroadOrMalformedItemExceptions() throws Exception {
        for (String option : List.of("ferramentas-permitidas: 'Mekanism:AtomicDisassembler'",
            "ferramentas-permitidas: ['Mekanism:*']", "magias-permitidas: [280]",
            "magias-permitidas: ['arsmagica2:spell/typo']", "magias-permitidas: ['arsmagica2:spellBase']",
            "ferramentas-permitidas: ['arsmagica2:spellStaffNovice']",
            "receitas-das-ferramentas: [{ferramenta: 'Mekanism:AtomicDisassembler', resultados: ['other:output']}]")) {
            var input = yaml("grupos:\n  plots:\n    mundos: [plots]\n    " + option + "\n");
            assertThrows(IllegalArgumentException.class, () -> ModWhitelist.read(input), option);
        }
    }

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
        assertEquals(Set.of("minecraft"), config.allowedByGroup().get("plots").mods());
        assertEquals(Set.of("minecraft"), config.allowedByGroup().get("mini").mods());
        assertEquals(Set.of("minecraft", "chisel"), config.allowedByGroup().get("decoracao").mods());
        assertEquals(List.of("minecraft", "buildcraft|builders"), List.copyOf(config.allowedByGroup().get("principal").mods()));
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
        assertEquals(Set.of("minecraft"), config.allowedByGroup().get(plots.id()).mods());
        assertEquals(Set.of("minecraft", "chisel", "buildcraft|builders"), config.allowedByGroup().get(decoracao.id()).mods());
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
        assertEquals(Set.of("minecraft"), config.allowedByGroup().get("plots").mods());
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
            assertEquals(Set.of("minecraft"), fallback.allowedByGroup().get(fallback.groups().groupOf(world).id()).mods());
        }
    }

    private static YamlConfiguration yaml(String source) throws InvalidConfigurationException {
        return ModWhitelist.readYaml(source);
    }
}
