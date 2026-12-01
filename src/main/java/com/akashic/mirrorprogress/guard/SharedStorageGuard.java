package com.akashic.mirrorprogress.guard;

import com.akashic.mirrorprogress.MirrorProgressPlugin;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Blocks and items that keep their contents <em>in the world</em>, shared by everyone through a frequency (EnderStorage
 * chests, tanks and pouches; Thermal Expansion tesseracts...). They are not part of any player, so swapping
 * inventories cannot separate them: a red-red-red ender chest in the SkyBlock opens the same items as one in the main
 * world. Inside the groups listed in {@code bloqueios}, they cannot be placed, opened or used.
 *
 * <p>Ids are registry names ({@code EnderStorage:enderChest}), resolved once to the numeric ids the 1.7.10 Bukkit
 * API uses (a block and its item share one id). An id the server does not know is ignored, with a warning.
 */
public final class SharedStorageGuard implements Listener {

    private final MirrorProgressPlugin plugin;
    /** group id → blocked numeric ids. */
    private Map<String, Set<Integer>> blocked = Map.of();

    public SharedStorageGuard(MirrorProgressPlugin plugin) {
        this.plugin = plugin;
    }

    /** Resolves the configured names; returns the names the server does not know. */
    public List<String> rebuild(Map<String, List<String>> config, Logger logger) {
        var resolved = new HashMap<String, Set<Integer>>();
        var unknown = new java.util.ArrayList<String>();
        for (var entry : config.entrySet()) {
            var ids = new HashSet<Integer>();
            for (String name : entry.getValue()) {
                int id = RegistryIds.idOf(name);
                if (id > 0) {
                    ids.add(id);
                } else {
                    unknown.add(name);
                }
            }
            if (!ids.isEmpty()) {
                resolved.put(entry.getKey(), Set.copyOf(ids));
            }
        }
        blocked = Map.copyOf(resolved);
        return unknown;
    }

    public Map<String, Set<Integer>> blocked() {
        return blocked;
    }

    private boolean isBlocked(Player player, int id) {
        if (id <= 0 || blocked.isEmpty() || player.hasPermission("mirrorprogress.bloqueios.ignorar")
            || plugin.settings() == null) {
            return false;
        }
        Set<Integer> ids = blocked.get(plugin.settings().groups.groupOf(player.getWorld().getName()).id());
        return ids != null && ids.contains(id);
    }

    @SuppressWarnings("deprecation") // numeric ids are how 1.7.10 identifies modded blocks and items
    private static int idOf(ItemStack item) {
        return item == null ? 0 : item.getTypeId();
    }

    @SuppressWarnings("deprecation")
    private static int idOf(Block block) {
        return block == null ? 0 : block.getTypeId();
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (isBlocked(event.getPlayer(), idOf(event.getBlockPlaced()))) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "bloqueio.usar");
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        boolean block = isBlocked(player, idOf(event.getClickedBlock()));
        boolean item = isBlocked(player, idOf(event.getItem()));
        if (block || item) {
            event.setCancelled(true);
            event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
            event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
            plugin.messages().send(player, "bloqueio.usar");
        }
    }
}
