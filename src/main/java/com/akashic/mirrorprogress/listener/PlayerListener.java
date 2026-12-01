package com.akashic.mirrorprogress.listener;

import com.akashic.mirrorprogress.MirrorProgressPlugin;
import com.akashic.mirrorprogress.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/**
 * The moments a player can change group. Each one just asks the engine to reconcile: the engine decides from the
 * live marker, never from where the event says the player came from. The watchdog in SwapEngine#tick covers every
 * path that fires no event at all.
 *
 * <p>LOWEST priority on arrival: the swap happens before any other plugin reacts to the new world (a kit plugin
 * giving items, for example, gives them to the right inventory).
 */
public final class PlayerListener implements Listener {

    private final MirrorProgressPlugin plugin;

    public PlayerListener(MirrorProgressPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        if (plugin.engine() != null) {
            plugin.engine().join(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        if (plugin.engine() != null) {
            plugin.engine().quit(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        if (plugin.engine() != null) {
            plugin.engine().reconcile(event.getPlayer(), "mudou de mundo");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        // The respawn completes after the event; reconcile once the player stands in the new world.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (plugin.engine() != null && player.isOnline()) {
                plugin.engine().reconcile(player, "renasceu");
            }
        });
    }

    /**
     * Fail closed: while the plugin cannot swap (broken config at startup, or the item codec failed), nobody may
     * cross from one group into another.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || to.getWorld() == null || from.getWorld() == to.getWorld()) {
            return;
        }
        Settings settings = plugin.settings();
        boolean crossing = settings == null || !settings.groups.groupOf(from.getWorld().getName()).id()
            .equals(settings.groups.groupOf(to.getWorld().getName()).id());
        if (crossing && (settings == null || plugin.nms() == null)) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "troca.modo-seguro");
        }
    }
}
