package com.akashic.mirrorprogress.profile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Profile ↔ YAML. Readable on purpose: an admin can open a file and see the level, the life and how many items
 * are there. Items stay as Base64 strings.
 */
public final class ProfileYaml {

    private ProfileYaml() {
    }

    public static String write(Profile p) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().header("MirrorProgress - perfil de " + p.playerName + " no grupo " + p.group + "\n"
            + "Não edite com o jogador neste grupo: o arquivo só é lido quando ele entra no grupo.");
        yaml.set("formato", Profile.FORMAT);
        yaml.set("jogador", p.player.toString());
        yaml.set("nome", p.playerName);
        yaml.set("grupo", p.group);
        yaml.set("salvo-em", p.savedAt);
        List<String> parts = new ArrayList<>();
        for (Part part : p.parts) {
            parts.add(part.key());
        }
        yaml.set("partes", parts);

        writeSlots(yaml, "inventario.itens", p.inventory);
        writeSlots(yaml, "inventario.armadura", p.armor);
        yaml.set("inventario.slot-na-mao", p.heldSlot);
        writeSlots(yaml, "bau-do-fim", p.enderChest);
        yaml.set("pendentes", p.overflow.isEmpty() ? null : new ArrayList<>(p.overflow));
        yaml.set("orfaos", p.orphans.isEmpty() ? null : new ArrayList<>(p.orphans));

        yaml.set("experiencia.nivel", p.level);
        yaml.set("experiencia.progresso", (double) p.exp);
        yaml.set("experiencia.total", p.totalExperience);

        yaml.set("vida.vida", p.health);
        yaml.set("vida.fome", p.food);
        yaml.set("vida.saturacao", (double) p.saturation);
        yaml.set("vida.exaustao", (double) p.exhaustion);
        yaml.set("vida.fogo", p.fireTicks);
        yaml.set("vida.ar", p.remainingAir);

        yaml.set("efeitos", p.effects.isEmpty() ? null : new ArrayList<>(p.effects));
        yaml.set("cama", p.bedSpawn);
        yaml.set("modo-de-jogo", p.gameMode);
        yaml.set("voo.permitido", p.allowFlight);
        yaml.set("voo.voando", p.flying);

        for (Map.Entry<String, Map<String, String>> mod : p.mods.entrySet()) {
            for (Map.Entry<String, String> entry : mod.getValue().entrySet()) {
                // Mod keys may contain dots; YAML paths use dots as separators, so they are escaped.
                yaml.set("mods." + mod.getKey() + "." + escape(entry.getKey()), entry.getValue());
            }
            if (mod.getValue().isEmpty()) {
                yaml.createSection("mods." + mod.getKey());
            }
        }
        return yaml.saveToString();
    }

    public static Profile read(String text) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        int format = yaml.getInt("formato", -1);
        if (format < 1 || format > Profile.FORMAT) {
            throw new InvalidConfigurationException("formato de perfil desconhecido: " + format);
        }
        String uuid = yaml.getString("jogador");
        String group = yaml.getString("grupo");
        if (uuid == null || group == null) {
            throw new InvalidConfigurationException("perfil sem 'jogador' ou 'grupo'");
        }
        Profile p = new Profile();
        try {
            p.player = UUID.fromString(uuid);
        } catch (IllegalArgumentException e) {
            throw new InvalidConfigurationException("UUID inválido: " + uuid);
        }
        p.group = group;
        p.playerName = yaml.getString("nome", "");
        p.savedAt = yaml.getLong("salvo-em");
        for (String key : yaml.getStringList("partes")) {
            Part part = Part.byKey(key);
            if (part != null) {
                p.parts.add(part);
            }
        }
        readSlots(yaml, "inventario.itens", p.inventory);
        readSlots(yaml, "inventario.armadura", p.armor);
        p.heldSlot = yaml.getInt("inventario.slot-na-mao");
        readSlots(yaml, "bau-do-fim", p.enderChest);
        p.overflow.addAll(yaml.getStringList("pendentes"));
        p.orphans.addAll(yaml.getStringList("orfaos"));

        p.level = yaml.getInt("experiencia.nivel");
        p.exp = (float) yaml.getDouble("experiencia.progresso");
        p.totalExperience = yaml.getInt("experiencia.total");

        p.health = yaml.getDouble("vida.vida", 20);
        p.food = yaml.getInt("vida.fome", 20);
        p.saturation = (float) yaml.getDouble("vida.saturacao", 5);
        p.exhaustion = (float) yaml.getDouble("vida.exaustao");
        p.fireTicks = yaml.getInt("vida.fogo");
        p.remainingAir = yaml.getInt("vida.ar", 300);

        p.effects.addAll(yaml.getStringList("efeitos"));
        p.bedSpawn = yaml.getString("cama");
        p.gameMode = yaml.getString("modo-de-jogo");
        p.allowFlight = yaml.getBoolean("voo.permitido");
        p.flying = yaml.getBoolean("voo.voando");

        ConfigurationSection mods = yaml.getConfigurationSection("mods");
        if (mods != null) {
            for (String provider : mods.getKeys(false)) {
                ConfigurationSection section = mods.getConfigurationSection(provider);
                Map<String, String> data = new LinkedHashMap<>();
                if (section != null) {
                    for (String key : section.getKeys(false)) {
                        data.put(unescape(key), section.getString(key));
                    }
                }
                p.mods.put(provider, data);
            }
        }
        return p;
    }

    private static void writeSlots(YamlConfiguration yaml, String path, Map<Integer, String> slots) {
        if (slots.isEmpty()) {
            yaml.createSection(path);
            return;
        }
        for (Map.Entry<Integer, String> slot : slots.entrySet()) {
            yaml.set(path + "." + slot.getKey(), slot.getValue());
        }
    }

    private static void readSlots(YamlConfiguration yaml, String path, Map<Integer, String> into)
        throws InvalidConfigurationException {
        ConfigurationSection section = yaml.getConfigurationSection(path);
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            try {
                into.put(Integer.parseInt(key), section.getString(key));
            } catch (NumberFormatException e) {
                throw new InvalidConfigurationException("slot inválido em " + path + ": " + key);
            }
        }
    }

    static String escape(String key) {
        return key.replace("%", "%25").replace(".", "%2E");
    }

    static String unescape(String key) {
        return key.replace("%2E", ".").replace("%25", "%");
    }
}
