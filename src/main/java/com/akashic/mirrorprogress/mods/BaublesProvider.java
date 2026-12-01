package com.akashic.mirrorprogress.mods;

import com.akashic.mirrorprogress.nms.Nms;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Baubles (rings, amulets, belts). On 1.7.10 Baubles keeps its slots in its own file next to the player's .dat,
 * not in the player NBT, so it needs its own provider: {@code BaublesApi.getBaubles(player)} gives an
 * {@code IInventory}, which CraftBukkit wraps as a normal Bukkit inventory.
 */
public final class BaublesProvider implements ModDataProvider {

    private final Nms nms;
    private final Method getBaubles;
    private final Constructor<?> craftInventory;

    private BaublesProvider(Nms nms, Method getBaubles, Constructor<?> craftInventory) {
        this.nms = nms;
        this.getBaubles = getBaubles;
        this.craftInventory = craftInventory;
    }

    /** The provider, or null when Baubles is not installed. */
    public static BaublesProvider detect(Nms nms) {
        try {
            Class<?> api = Class.forName("baubles.api.BaublesApi", true, nms.serverLoader());
            Class<?> entityPlayer = Class.forName("net.minecraft.entity.player.EntityPlayer", false, nms.serverLoader());
            Method getBaubles = api.getMethod("getBaubles", entityPlayer);
            Class<?> iinventory = Class.forName("net.minecraft.inventory.IInventory", false, nms.serverLoader());
            Class<?> craft = Class.forName(nms.craftPackage() + ".inventory.CraftInventory");
            return new BaublesProvider(nms, getBaubles, craft.getConstructor(iinventory));
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    @Override
    public String id() {
        return "baubles";
    }

    @Override
    public String describe() {
        return "Baubles (slots de acessórios)";
    }

    private Inventory inventory(Player player) throws Exception {
        Object inv = getBaubles.invoke(null, nms.handle(player));
        return inv == null ? null : (Inventory) craftInventory.newInstance(inv);
    }

    @Override
    public Map<String, String> capture(Player player) throws Exception {
        Inventory inv = inventory(player);
        if (inv == null) {
            return null;
        }
        Map<String, String> data = new LinkedHashMap<>();
        for (int slot = 0; slot < inv.getSize(); slot++) {
            String encoded = nms.encodeItem(inv.getItem(slot));
            if (encoded != null) {
                data.put("slot." + slot, encoded);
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
        ItemStack[] items = new ItemStack[inv.getSize()];
        if (data != null) {
            for (Map.Entry<String, String> e : data.entrySet()) {
                int slot = Integer.parseInt(e.getKey().substring("slot.".length()));
                ItemStack item = nms.decodeItem(e.getValue());
                if (item == null || slot < 0 || slot >= items.length) {
                    throw new VerificationException("o item do slot " + slot + " do Baubles não pôde ser carregado");
                }
                items[slot] = item;
            }
        }
        for (int slot = 0; slot < items.length; slot++) {
            inv.setItem(slot, items[slot]);
        }
        if (verify) {
            Map<String, String> after = capture(player);
            Map<String, String> expected = data == null ? new LinkedHashMap<String, String>() : data;
            if (after == null || !after.keySet().equals(expected.keySet())) {
                throw new VerificationException("o Baubles não aceitou os itens (slots " + after + ")");
            }
        }
    }
}
