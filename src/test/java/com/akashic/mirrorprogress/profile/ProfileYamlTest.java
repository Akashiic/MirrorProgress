package com.akashic.mirrorprogress.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.InvalidConfigurationException;
import org.junit.jupiter.api.Test;

class ProfileYamlTest {

    static Profile sample(UUID id, String group) {
        Profile p = new Profile(id, group);
        p.playerName = "Hoshi";
        p.savedAt = 1234567890L;
        p.parts.add(Part.INVENTORY);
        p.parts.add(Part.EXPERIENCE);
        p.parts.add(Part.MODS);
        p.inventory.put(0, "n1:AAAA");
        p.inventory.put(35, "n1:BBBB");
        p.armor.put(3, "n1:CCCC");
        p.enderChest.put(26, "n1:DDDD");
        p.overflow.add("n1:EEEE");
        p.orphans.add("n1:FFFF");
        p.heldSlot = 4;
        p.level = 30;
        p.exp = 0.5f;
        p.totalExperience = 1395;
        p.health = 13.5;
        p.food = 17;
        p.saturation = 2.25f;
        p.effects.add("SPEED;1;600;false");
        p.bedSpawn = "world;10.5;64.0;-3.5";
        Map<String, String> tinkers = new LinkedHashMap<>();
        tinkers.put("TConstruct", "H4sI");
        tinkers.put("key.with.dots", "H4sJ");
        p.mods.put("propriedades", tinkers);
        p.mods.put("baubles", new LinkedHashMap<String, String>());
        return p;
    }

    @Test
    void roundTrip() throws Exception {
        UUID id = UUID.randomUUID();
        Profile back = ProfileYaml.read(ProfileYaml.write(sample(id, "skyblock")));
        assertEquals(id, back.player);
        assertEquals("skyblock", back.group);
        assertEquals("Hoshi", back.playerName);
        assertEquals(1234567890L, back.savedAt);
        assertEquals(sample(id, "skyblock").parts, back.parts);
        assertEquals(sample(id, "skyblock").inventory, back.inventory);
        assertEquals(sample(id, "skyblock").armor, back.armor);
        assertEquals(sample(id, "skyblock").enderChest, back.enderChest);
        assertEquals(sample(id, "skyblock").overflow, back.overflow);
        assertEquals(sample(id, "skyblock").orphans, back.orphans);
        assertEquals(4, back.heldSlot);
        assertEquals(30, back.level);
        assertEquals(0.5f, back.exp);
        assertEquals(1395, back.totalExperience);
        assertEquals(13.5, back.health);
        assertEquals(17, back.food);
        assertEquals(2.25f, back.saturation);
        assertEquals(sample(id, "skyblock").effects, back.effects);
        assertEquals("world;10.5;64.0;-3.5", back.bedSpawn);
        assertEquals(sample(id, "skyblock").mods, back.mods);
    }

    @Test
    void emptyProfileRoundTrip() throws Exception {
        UUID id = UUID.randomUUID();
        Profile back = ProfileYaml.read(ProfileYaml.write(new Profile(id, "padrao")));
        assertEquals(0, back.itemCount());
        assertNull(back.bedSpawn);
        assertEquals(20.0, back.health);
    }

    @Test
    void rejectsGarbage() {
        assertThrows(InvalidConfigurationException.class, () -> ProfileYaml.read("formato: 99\njogador: x\ngrupo: y"));
        assertThrows(InvalidConfigurationException.class, () -> ProfileYaml.read("formato: 1\ngrupo: y"));
        assertThrows(InvalidConfigurationException.class, () -> ProfileYaml.read("formato: 1\njogador: nao-uuid\ngrupo: y"));
        assertThrows(InvalidConfigurationException.class, () -> ProfileYaml.read(": : :\n\t- ["));
    }

    @Test
    void escapeIsReversible() {
        for (String key : new String[]{"a.b", "%2E", "a%b.c", "plain"}) {
            assertEquals(key, ProfileYaml.unescape(ProfileYaml.escape(key)));
        }
    }
}
