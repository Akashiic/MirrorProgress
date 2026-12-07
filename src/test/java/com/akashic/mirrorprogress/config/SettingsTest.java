package com.akashic.mirrorprogress.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.akashic.mirrorprogress.profile.Part;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class SettingsTest {

    private static YamlConfiguration bundled() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(new InputStreamReader(SettingsTest.class.getResourceAsStream("/config.yml"), StandardCharsets.UTF_8));
        return yaml;
    }

    @Test
    void bundledConfigIsValid() throws Exception {
        Settings s = new Settings(bundled());
        assertEquals("skyblock", s.groups.groupOf("hoshieky_ilhas").id());
        assertEquals("skyblock", s.groups.groupOf("hoshieky_ilhas/dimensions/nether").id());
        assertEquals("skyblock", s.groups.groupOf("hoshieky_ilhas/dimensions/the_end").id());
        assertEquals("padrao", s.groups.groupOf("world_nether").id());
        assertEquals("padrao", s.initialGroup);
        assertTrue(s.parts.contains(Part.INVENTORY));
        assertTrue(s.parts.contains(Part.BED));
        assertFalse(s.parts.contains(Part.GAME_MODE));
        assertTrue(s.baubles);
        assertEquals(java.util.List.of("aether_legacy:player_aether", "abp.property", "GCPlayerStats", "TConstruct",
            "AndroidPlayer", "WitcheryExtendedPlayer", "ArsMagicaExProps", "SpellKnowledgeData", "AffinityData",
            "ArsMagicaVoidStorage", "ArsMagicaVoiceVault", "AM2PG.PlayerData", "AM2PG.WitcherySpellData"), s.extendedProperties);
        assertTrue(s.cosmeticArmor);
        assertTrue(s.thaumcraft);
        assertEquals(java.util.List.of("EnderStorage:enderChest", "EnderStorage:enderPouch", "ThermalExpansion:Tesseract"), s.blocked.get("skyblock"));
        assertEquals(10, s.liveBackupMinutes);
        assertTrue(s.warnings.isEmpty());
    }

    @Test
    void brokenConfigsThrow() throws Exception {
        YamlConfiguration noGroups = bundled();
        noGroups.set("grupos", null);
        assertThrows(IllegalArgumentException.class, () -> new Settings(noGroups));

        YamlConfiguration badDefault = bundled();
        badDefault.set("grupo-padrao", "inexistente");
        assertThrows(IllegalArgumentException.class, () -> new Settings(badDefault));

        YamlConfiguration badInitial = bundled();
        badInitial.set("grupo-inicial", "inexistente");
        assertThrows(IllegalArgumentException.class, () -> new Settings(badInitial));
    }
}
