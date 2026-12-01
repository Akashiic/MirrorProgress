package com.akashic.mirrorprogress.command;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/**
 * Marks the chest opened by {@code /mp ver}: a copy of a stored profile, so nothing can be taken out of it (taking
 * an item would create one out of thin air).
 */
public final class ReadOnlyView implements InventoryHolder {

    @Override
    public Inventory getInventory() {
        return null;
    }

    public static final class Guard implements Listener {
        @EventHandler(priority = EventPriority.LOWEST)
        public void onClick(InventoryClickEvent event) {
            if (event.getView().getTopInventory().getHolder() instanceof ReadOnlyView) {
                event.setCancelled(true);
            }
        }

        @EventHandler(priority = EventPriority.LOWEST)
        public void onDrag(InventoryDragEvent event) {
            if (event.getView().getTopInventory().getHolder() instanceof ReadOnlyView) {
                event.setCancelled(true);
            }
        }
    }
}
