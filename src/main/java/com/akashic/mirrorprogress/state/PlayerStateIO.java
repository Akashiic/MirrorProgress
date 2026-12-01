package com.akashic.mirrorprogress.state;

import com.akashic.mirrorprogress.mods.ModDataProvider;
import com.akashic.mirrorprogress.nms.Nms;
import com.akashic.mirrorprogress.nms.NmsException;
import com.akashic.mirrorprogress.profile.Part;
import com.akashic.mirrorprogress.profile.Profile;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Reads a player into a {@link Profile} and writes a profile back onto a player. Every item is encoded or decoded
 * <em>before</em> anything on the player changes, so a failure never leaves a half-swapped inventory.
 */
public final class PlayerStateIO {

    private final Nms nms;

    public PlayerStateIO(Nms nms) {
        this.nms = nms;
    }

    /**
     * Takes the items that would otherwise be dropped on the floor when the inventory closes (the cursor and the
     * crafting grids), so they cannot fall into the world the player just arrived in.
     */
    public List<ItemStack> takeLooseItems(Player player) {
        List<ItemStack> loose = new ArrayList<>();
        ItemStack cursor = player.getItemOnCursor();
        if (isItem(cursor)) {
            loose.add(cursor.clone());
            player.setItemOnCursor(null);
        }
        InventoryView view = player.getOpenInventory();
        if (view != null) {
            Inventory top = view.getTopInventory();
            InventoryType type = top == null ? null : top.getType();
            if (type == InventoryType.CRAFTING || type == InventoryType.WORKBENCH) {
                // Slot 0 is the result (it is computed from the grid, never real).
                for (int slot = 1; slot < top.getSize(); slot++) {
                    ItemStack item = top.getItem(slot);
                    if (isItem(item)) {
                        loose.add(item.clone());
                        top.setItem(slot, null);
                    }
                }
            }
        }
        player.closeInventory();
        return loose;
    }

    public Profile capture(Player player, String group, Set<Part> parts, List<ItemStack> loose,
                           Collection<ModDataProvider> mods) throws Exception {
        Profile p = new Profile(player.getUniqueId(), group);
        p.playerName = player.getName();
        p.savedAt = System.currentTimeMillis();
        p.parts.addAll(parts);

        if (parts.contains(Part.INVENTORY)) {
            PlayerInventory inv = player.getInventory();
            encodeSlots(inv.getContents(), p.inventory);
            encodeSlots(inv.getArmorContents(), p.armor);
            p.heldSlot = inv.getHeldItemSlot();
            for (ItemStack item : loose) {
                String encoded = nms.encodeItem(item);
                if (encoded != null) {
                    p.overflow.add(encoded);
                }
            }
        }
        if (parts.contains(Part.ENDER_CHEST)) {
            encodeSlots(player.getEnderChest().getContents(), p.enderChest);
        }
        if (parts.contains(Part.EXPERIENCE)) {
            p.level = player.getLevel();
            p.exp = player.getExp();
            p.totalExperience = player.getTotalExperience();
        }
        if (parts.contains(Part.HEALTH_FOOD)) {
            p.health = player.getHealth();
            p.food = player.getFoodLevel();
            p.saturation = player.getSaturation();
            p.exhaustion = player.getExhaustion();
            p.fireTicks = player.getFireTicks();
            p.remainingAir = player.getRemainingAir();
        }
        if (parts.contains(Part.EFFECTS)) {
            for (PotionEffect effect : player.getActivePotionEffects()) {
                p.effects.add(effect.getType().getName() + ";" + effect.getAmplifier() + ";" + effect.getDuration()
                    + ";" + effect.isAmbient());
            }
        }
        if (parts.contains(Part.BED)) {
            p.bedSpawn = formatLocation(player.getBedSpawnLocation());
        }
        if (parts.contains(Part.GAME_MODE)) {
            p.gameMode = player.getGameMode().name();
        }
        if (parts.contains(Part.FLIGHT)) {
            p.allowFlight = player.getAllowFlight();
            p.flying = player.isFlying();
        }
        if (parts.contains(Part.MODS)) {
            for (ModDataProvider mod : mods) {
                Map<String, String> data = mod.capture(player);
                if (data != null) {
                    p.mods.put(mod.id(), data);
                }
            }
        }
        return p;
    }

    /**
     * Puts the profile on the player; {@code source == null} gives the starting state of a group the player never
     * visited (empty inventory, full life, level 0, the mods' defaults). Mods are applied last; if one of them
     * fails, the exception propagates and the caller restores the previous profile.
     *
     * @return what had to be done with items that could not go where they were
     */
    public ApplyResult apply(Player player, Profile source, Set<Part> parts, Collection<ModDataProvider> mods,
                     boolean verifyMods) throws Exception {
        Profile p = source != null ? source : new Profile(player.getUniqueId(), "");
        boolean fresh = source == null;

        // 1. Decode everything first: nothing on the player changes if any item is broken.
        Map<Integer, ItemStack> inventory = new HashMap<>();
        Map<Integer, ItemStack> armor = new HashMap<>();
        Map<Integer, ItemStack> ender = new HashMap<>();
        List<ItemStack> extra = new ArrayList<>();
        List<String> orphans = new ArrayList<>();
        if (parts.contains(Part.INVENTORY)) {
            decodeSlots(p.inventory, inventory, orphans);
            decodeSlots(p.armor, armor, orphans);
            for (String encoded : p.overflow) {
                ItemStack item = nms.decodeItem(encoded);
                if (item == null) {
                    orphans.add(encoded);
                } else {
                    extra.add(item);
                }
            }
        }
        if (parts.contains(Part.ENDER_CHEST)) {
            decodeSlots(p.enderChest, ender, orphans);
        }
        if (!orphans.isEmpty() && source != null) {
            // Items of a removed mod: they stay in the profile file (ProfileStore keeps orphans), never applied.
            source.orphans.addAll(orphans);
        }

        // 2. Vanilla parts.
        int dropped = 0;
        if (parts.contains(Part.INVENTORY)) {
            PlayerInventory inv = player.getInventory();
            int size = inv.getContents().length;
            ItemStack[] contents = new ItemStack[size];
            for (Map.Entry<Integer, ItemStack> e : inventory.entrySet()) {
                if (e.getKey() >= 0 && e.getKey() < size) {
                    contents[e.getKey()] = e.getValue();
                } else {
                    extra.add(e.getValue());
                }
            }
            ItemStack[] armorContents = new ItemStack[inv.getArmorContents().length];
            for (Map.Entry<Integer, ItemStack> e : armor.entrySet()) {
                if (e.getKey() >= 0 && e.getKey() < armorContents.length) {
                    armorContents[e.getKey()] = e.getValue();
                } else {
                    extra.add(e.getValue());
                }
            }
            inv.clear();
            inv.setContents(contents);
            inv.setArmorContents(armorContents);
            if (p.heldSlot >= 0 && p.heldSlot <= 8) {
                inv.setHeldItemSlot(p.heldSlot);
            }
            if (!extra.isEmpty()) {
                Map<Integer, ItemStack> leftovers = inv.addItem(extra.toArray(new ItemStack[0]));
                for (ItemStack item : leftovers.values()) {
                    player.getWorld().dropItem(player.getLocation(), item);
                    dropped++;
                }
            }
        }
        if (parts.contains(Part.ENDER_CHEST)) {
            Inventory chest = player.getEnderChest();
            chest.clear();
            for (Map.Entry<Integer, ItemStack> e : ender.entrySet()) {
                if (e.getKey() >= 0 && e.getKey() < chest.getSize()) {
                    chest.setItem(e.getKey(), e.getValue());
                }
            }
        }
        if (parts.contains(Part.EXPERIENCE)) {
            player.setLevel(0);
            player.setExp(0);
            player.setTotalExperience(Math.max(0, p.totalExperience));
            player.setLevel(Math.max(0, p.level));
            player.setExp(Math.max(0f, Math.min(p.exp, 0.9999f)));
        }
        if (parts.contains(Part.HEALTH_FOOD)) {
            double max = player.getMaxHealth();
            player.setHealth(fresh || p.health <= 0 ? max : Math.min(p.health, max));
            player.setFoodLevel(Math.max(0, Math.min(p.food, 20)));
            player.setSaturation(Math.max(0f, p.saturation));
            player.setExhaustion(Math.max(0f, p.exhaustion));
            player.setFireTicks(fresh ? 0 : p.fireTicks);
            player.setRemainingAir(fresh ? player.getMaximumAir() : Math.min(p.remainingAir, player.getMaximumAir()));
        }
        if (parts.contains(Part.EFFECTS)) {
            for (PotionEffect effect : player.getActivePotionEffects()) {
                player.removePotionEffect(effect.getType());
            }
            for (String line : p.effects) {
                PotionEffect effect = parseEffect(line);
                if (effect != null) {
                    player.addPotionEffect(effect, true);
                }
            }
        }
        if (parts.contains(Part.BED)) {
            player.setBedSpawnLocation(parseLocation(p.bedSpawn), true);
        }
        if (parts.contains(Part.GAME_MODE) && p.gameMode != null) {
            try {
                player.setGameMode(GameMode.valueOf(p.gameMode));
            } catch (IllegalArgumentException ignored) {
                // unknown name: keep the current mode
            }
        }
        if (parts.contains(Part.FLIGHT) && !fresh) {
            player.setAllowFlight(p.allowFlight);
            player.setFlying(p.allowFlight && p.flying);
        }

        // 3. Mods last: the only step that can refuse the data.
        if (parts.contains(Part.MODS)) {
            for (ModDataProvider mod : mods) {
                mod.apply(player, fresh ? null : p.mods.get(mod.id()), verifyMods);
            }
        }
        resendInventory(player);
        return new ApplyResult(dropped, orphans.size());
    }

    /** Items dropped at the player's feet for lack of room, and items of missing mods kept in the file. */
    public static final class ApplyResult {
        public final int dropped;
        public final int orphans;

        ApplyResult(int dropped, int orphans) {
            this.dropped = dropped;
            this.orphans = orphans;
        }
    }

    /** Deprecated in Bukkit as "not meant for plugins", but it is the only way to resync the client in 1.7.10. */
    @SuppressWarnings("deprecation")
    private static void resendInventory(Player player) {
        player.updateInventory();
    }

    private void encodeSlots(ItemStack[] items, Map<Integer, String> into) throws NmsException {
        for (int i = 0; i < items.length; i++) {
            String encoded = nms.encodeItem(items[i]);
            if (encoded != null) {
                into.put(i, encoded);
            }
        }
    }

    private void decodeSlots(Map<Integer, String> slots, Map<Integer, ItemStack> into, List<String> orphans)
        throws NmsException {
        for (Map.Entry<Integer, String> slot : slots.entrySet()) {
            ItemStack item = nms.decodeItem(slot.getValue());
            if (item == null) {
                orphans.add(slot.getValue());
            } else {
                into.put(slot.getKey(), item);
            }
        }
    }

    private static boolean isItem(ItemStack item) {
        return item != null && item.getType() != Material.AIR && item.getAmount() > 0;
    }

    static PotionEffect parseEffect(String line) {
        String[] parts = line.split(";");
        if (parts.length < 3) {
            return null;
        }
        PotionEffectType type = PotionEffectType.getByName(parts[0]);
        if (type == null) {
            return null;
        }
        try {
            boolean ambient = parts.length > 3 && Boolean.parseBoolean(parts[3]);
            return new PotionEffect(type, Integer.parseInt(parts[2]), Integer.parseInt(parts[1]), ambient);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String formatLocation(Location location) {
        if (location == null || location.getWorld() == null) {
            return null;
        }
        return location.getWorld().getName() + ";" + location.getX() + ";" + location.getY() + ";" + location.getZ();
    }

    static Location parseLocation(String text) {
        if (text == null) {
            return null;
        }
        String[] parts = text.split(";");
        if (parts.length != 4) {
            return null;
        }
        World world = Bukkit.getWorld(parts[0]);
        if (world == null) {
            return null;
        }
        try {
            return new Location(world, Double.parseDouble(parts[1]), Double.parseDouble(parts[2]),
                Double.parseDouble(parts[3]));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
