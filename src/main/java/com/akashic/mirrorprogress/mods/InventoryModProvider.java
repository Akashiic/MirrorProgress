package com.akashic.mirrorprogress.mods;

import com.akashic.mirrorprogress.nms.Nms;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * A mod that keeps extra slots in its own {@code IInventory}, saved in its own file next to the player's .dat
 * instead of the player NBT, so the player data never sees it. CraftBukkit wraps any {@code IInventory} as a
 * normal Bukkit inventory, and the items go through the same lossless NBT codec as the vanilla inventory.
 *
 * <ul>
 *   <li><b>Baubles</b> (and Baubles Expanded, same API): {@code BaublesApi.getBaubles(EntityPlayer)}.</li>
 *   <li><b>Cosmetic Armor Reworked</b>: {@code CosmeticArmorReworked.invMan.getCosArmorInventory(UUID)}.</li>
 * </ul>
 */
public final class InventoryModProvider implements ModDataProvider {

    private static final String SLOT = "slot.";

    /** Finds the mod's inventory of a player: (entity, uuid) → IInventory. */
    @FunctionalInterface
    private interface Locator {
        Object find(Object entity, java.util.UUID uuid) throws Throwable;
    }

    private final Nms nms;
    private final String id;
    private final String description;
    private final Locator locator;
    private final MethodHandle wrap;

    private InventoryModProvider(Nms nms, String id, String description, Locator locator, MethodHandle wrap) {
        this.nms = nms;
        this.id = id;
        this.description = description;
        this.locator = locator;
        this.wrap = wrap;
    }

    /** Baubles or Baubles Expanded, or null when neither is installed. */
    public static InventoryModProvider baubles(Nms nms) {
        try {
            ClassLoader loader = nms.serverLoader();
            Class<?> api = Class.forName("baubles.api.BaublesApi", true, loader);
            Class<?> entityPlayer = Class.forName("net.minecraft.entity.player.EntityPlayer", false, loader);
            MethodHandle get = MethodHandles.publicLookup()
                .findStatic(api, "getBaubles", MethodType.methodType(iinventory(nms), entityPlayer))
                .asType(MethodType.genericMethodType(1));
            return new InventoryModProvider(nms, "baubles", "Baubles (slots de acessórios)",
                (entity, uuid) -> (Object) get.invokeExact(entity), wrapper(nms));
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    /** Cosmetic Armor Reworked, or null when it is not installed. */
    public static InventoryModProvider cosmeticArmor(Nms nms) {
        try {
            ClassLoader loader = nms.serverLoader();
            Class<?> mod = Class.forName("lain.mods.cos.CosmeticArmorReworked", true, loader);
            Class<?> manager = Class.forName("lain.mods.cos.InventoryManager", false, loader);
            Class<?> inventory = Class.forName("lain.mods.cos.inventory.InventoryCosArmor", false, loader);
            var lookup = MethodHandles.publicLookup();
            MethodHandle invMan = lookup.findStaticGetter(mod, "invMan", manager)
                .asType(MethodType.genericMethodType(0));
            MethodHandle get = lookup.findVirtual(manager, "getCosArmorInventory",
                    MethodType.methodType(inventory, java.util.UUID.class))
                .asType(MethodType.genericMethodType(2));
            return new InventoryModProvider(nms, "cosmetic-armor", "Cosmetic Armor (armadura cosmética)",
                (entity, uuid) -> {
                    Object manager1 = (Object) invMan.invokeExact();
                    return manager1 == null ? null : (Object) get.invokeExact(manager1, (Object) uuid);
                }, wrapper(nms));
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    private static Class<?> iinventory(Nms nms) throws ClassNotFoundException {
        return Class.forName("net.minecraft.inventory.IInventory", false, nms.serverLoader());
    }

    /** {@code new CraftInventory(IInventory)}: any mod inventory as a Bukkit one. */
    private static MethodHandle wrapper(Nms nms) throws ReflectiveOperationException {
        Class<?> craft = Class.forName(nms.craftPackage() + ".inventory.CraftInventory");
        return MethodHandles.publicLookup()
            .findConstructor(craft, MethodType.methodType(void.class, iinventory(nms)))
            .asType(MethodType.genericMethodType(1));
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String describe() {
        return description;
    }

    private Inventory inventory(Player player) throws Exception {
        Object entity = nms.handle(player);
        try {
            Object inv = locator.find(entity, player.getUniqueId());
            return inv == null ? null : (Inventory) (Object) wrap.invokeExact(inv);
        } catch (Exception e) {
            throw e;
        } catch (Throwable t) {
            if (t instanceof Error error && !(t instanceof LinkageError)) {
                throw error;
            }
            throw new IllegalStateException(id + " falhou: " + t, t);
        }
    }

    @Override
    public Map<String, String> capture(Player player) throws Exception {
        Inventory inv = inventory(player);
        if (inv == null) {
            return null;
        }
        var data = new LinkedHashMap<String, String>();
        for (int slot = 0; slot < inv.getSize(); slot++) {
            String encoded = nms.encodeItem(inv.getItem(slot));
            if (encoded != null) {
                data.put(SLOT + slot, encoded);
            }
        }
        return data;
    }

    @Override
    public void apply(Player player, Map<String, String> data, boolean verify) throws Exception {
        Inventory inv = inventory(player);
        if (inv == null) {
            return;
        }
        var items = new ItemStack[inv.getSize()];
        Map<String, String> expected = data == null ? Map.of() : data;
        for (var entry : expected.entrySet()) {
            int slot = Integer.parseInt(entry.getKey().substring(SLOT.length()));
            ItemStack item = nms.decodeItem(entry.getValue());
            if (item == null || slot < 0 || slot >= items.length) {
                throw new VerificationException("o item do slot " + slot + " de " + id + " não pôde ser carregado");
            }
            items[slot] = item;
        }
        for (int slot = 0; slot < items.length; slot++) {
            inv.setItem(slot, items[slot]);
        }
        if (verify) {
            Map<String, String> after = capture(player);
            if (after == null || !after.keySet().equals(expected.keySet())) {
                throw new VerificationException(id + " não aceitou os itens (slots " + after + ")");
            }
        }
    }
}
