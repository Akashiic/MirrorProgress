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
 * Baubles (rings, amulets, belts). On 1.7.10 Baubles keeps its slots in its own file next to the player's .dat,
 * not in the player NBT, so it needs its own provider: {@code BaublesApi.getBaubles(player)} gives an
 * {@code IInventory}, which CraftBukkit wraps as a normal Bukkit inventory.
 */
public final class BaublesProvider implements ModDataProvider {

    private static final String SLOT = "slot.";

    private final Nms nms;
    private final MethodHandle getBaubles;
    private final MethodHandle wrap;

    private BaublesProvider(Nms nms, MethodHandle getBaubles, MethodHandle wrap) {
        this.nms = nms;
        this.getBaubles = getBaubles;
        this.wrap = wrap;
    }

    /** The provider, or null when Baubles is not installed. */
    public static BaublesProvider detect(Nms nms) {
        try {
            ClassLoader loader = nms.serverLoader();
            Class<?> api = Class.forName("baubles.api.BaublesApi", true, loader);
            Class<?> entityPlayer = Class.forName("net.minecraft.entity.player.EntityPlayer", false, loader);
            Class<?> iinventory = Class.forName("net.minecraft.inventory.IInventory", false, loader);
            Class<?> craft = Class.forName(nms.craftPackage() + ".inventory.CraftInventory");
            var lookup = MethodHandles.publicLookup();
            MethodHandle get = lookup.findStatic(api, "getBaubles", MethodType.methodType(iinventory, entityPlayer));
            MethodHandle ctor = lookup.findConstructor(craft, MethodType.methodType(void.class, iinventory));
            return new BaublesProvider(nms, get.asType(MethodType.genericMethodType(1)),
                ctor.asType(MethodType.genericMethodType(1)));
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
        Object entity = nms.handle(player);
        try {
            Object inv = (Object) getBaubles.invokeExact(entity);
            return inv == null ? null : (Inventory) (Object) wrap.invokeExact(inv);
        } catch (Exception e) {
            throw e;
        } catch (Throwable t) {
            if (t instanceof Error error && !(t instanceof LinkageError)) {
                throw error;
            }
            throw new IllegalStateException("Baubles falhou: " + t, t);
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
                throw new VerificationException("o item do slot " + slot + " do Baubles não pôde ser carregado");
            }
            items[slot] = item;
        }
        for (int slot = 0; slot < items.length; slot++) {
            inv.setItem(slot, items[slot]);
        }
        if (verify) {
            Map<String, String> after = capture(player);
            if (after == null || !after.keySet().equals(expected.keySet())) {
                throw new VerificationException("o Baubles não aceitou os itens (slots " + after + ")");
            }
        }
    }
}
