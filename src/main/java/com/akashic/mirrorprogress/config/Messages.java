package com.akashic.mirrorprogress.config;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** mensagens.yml; a key missing on the server falls back to the jar's copy. */
public final class Messages {

    private final YamlConfiguration server;
    private final YamlConfiguration jar;

    public Messages(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "mensagens.yml");
        if (!file.exists()) {
            plugin.saveResource("mensagens.yml", false);
        }
        server = YamlConfiguration.loadConfiguration(file);
        YamlConfiguration bundled = new YamlConfiguration();
        try (InputStream in = plugin.getResource("mensagens.yml")) {
            if (in != null) {
                bundled.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
            // the jar always has it; an empty fallback just means raw keys
        }
        jar = bundled;
    }

    public String get(String key, Object... pairs) {
        String text = server.getString(key, jar.getString(key, key));
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            text = text.replace("{" + pairs[i] + "}", String.valueOf(pairs[i + 1]));
        }
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    public void send(CommandSender to, String key, Object... pairs) {
        String text = get(key, pairs);
        if (!text.isEmpty()) {
            to.sendMessage(get("prefixo") + text);
        }
    }

    /** Above the hotbar when the server can (Crucible + NecroTempus), in the chat otherwise. */
    public void notify(Player player, boolean actionBar, String key, Object... pairs) {
        String text = get(key, pairs);
        if (text.isEmpty()) {
            return;
        }
        if (actionBar) {
            try {
                player.spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                    net.md_5.bungee.api.chat.TextComponent.fromLegacyText(text));
                return;
            } catch (LinkageError | UnsupportedOperationException e) {
                // a server without the action bar backport: fall through to the chat
            }
        }
        player.sendMessage(text);
    }
}
