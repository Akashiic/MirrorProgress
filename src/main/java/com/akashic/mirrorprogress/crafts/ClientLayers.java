package com.akashic.mirrorprogress.crafts;

import com.akashic.mirrorprogress.MirrorProgressPlugin;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

/**
 * Keeps each player's own CraftTweaker in step with the group of their world, so NEI shows that group's recipes.
 * Only the group's scripts travel, as a layer on top of the server's scripts the client already runs
 * ({@code MineTweakerOverlayPacket} of the owner's CraftTweaker fork); leaving the group sends an empty layer, which
 * undoes just those scripts. Nothing is sent to players whose group has no crafts and never had.
 */
final class ClientLayers implements Listener {

    /** CraftTweaker sends the server's scripts at login; the layer must arrive after them. */
    private static final long JOIN_DELAY_TICKS = 40L;

    private final MirrorProgressPlugin plugin;
    private final Function<Player, String> layerOf;
    private final Function<String, Map<String, String>> sourcesOf;
    private final Constructor<?> packet;
    private final Object network;
    private final Method sendTo;
    private final Method handle;
    private final Map<UUID, String> sent = new HashMap<>();
    private boolean reportedFailure;

    /**
     * @param layerOf   the group whose crafts apply to the player, or "" for none
     * @param sourcesOf a group's scripts, file name → source
     */
    ClientLayers(MirrorProgressPlugin plugin, ClassLoader loader, Function<Player, String> layerOf,
                 Function<String, Map<String, String>> sourcesOf) throws ReflectiveOperationException {
        this.plugin = plugin;
        this.layerOf = layerOf;
        this.sourcesOf = sourcesOf;
        Class<?> packetType = Class.forName("minetweaker.mc1710.network.MineTweakerOverlayPacket", true, loader);
        packet = packetType.getConstructor(String.class, String[].class, String[].class);
        network = Class.forName("minetweaker.mc1710.MineTweakerMod", true, loader).getField("NETWORK").get(null);
        Class<?> message = Class.forName("cpw.mods.fml.common.network.simpleimpl.IMessage", false, loader);
        Class<?> playerType = Class.forName("net.minecraft.entity.player.EntityPlayerMP", false, loader);
        sendTo = network.getClass().getMethod("sendTo", message, playerType);
        handle = Class.forName(Bukkit.getServer().getClass().getPackageName() + ".entity.CraftPlayer", false, loader)
            .getMethod("getHandle");
    }

    /** After the group crafts were rebuilt: every client had its layer undone by CraftTweaker's own reload. */
    void resendAll() {
        sent.clear();
        Bukkit.getScheduler().runTask(plugin, () -> Bukkit.getOnlinePlayers().forEach(this::refresh));
    }

    /** Sends the player's layer if it is not the one their client already has. */
    void refresh(Player player) {
        if (!player.isOnline()) {
            return;
        }
        String layer = layerOf.apply(player);
        String previous = sent.getOrDefault(player.getUniqueId(), "");
        if (layer.equals(previous)) {
            return;
        }
        Map<String, String> sources = layer.isEmpty() ? Map.of() : sourcesOf.apply(layer);
        try {
            Object message = packet.newInstance(layer, sources.keySet().toArray(new String[0]),
                sources.values().toArray(new String[0]));
            sendTo.invoke(network, message, handle.invoke(player));
            sent.put(player.getUniqueId(), layer);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!reportedFailure) {
                reportedFailure = true;
                plugin.getLogger().log(Level.WARNING, "Não foi possível mandar os crafts do grupo para o NEI de "
                    + player.getName() + ".", e);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        sent.remove(player.getUniqueId());
        Bukkit.getScheduler().runTaskLater(plugin, () -> refresh(player), JOIN_DELAY_TICKS);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        refresh(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> refresh(player));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sent.remove(event.getPlayer().getUniqueId());
    }
}
