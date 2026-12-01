package com.akashic.mirrorprogress.nms;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.invoke.MethodHandle;
import java.util.Base64;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * The few server internals MirrorProgress touches, all resolved once at startup (see {@link Reflect}):
 * <ul>
 *   <li>item ↔ NBT, so a modded item is saved byte for byte as Minecraft itself saves it (the Bukkit YAML
 *       serialization of 1.7.10 drops mod NBT, which is exactly how items get "lost" by older plugins);</li>
 *   <li>NBT ↔ gzip bytes ({@code CompressedStreamTools}, the format of the player .dat files);</li>
 *   <li>the player entity and its Forge data compound, where the live-group marker lives.</li>
 * </ul>
 * If anything is missing, {@link #load()} throws and the plugin refuses to swap anything (fail closed).
 */
public final class Nms {

    private static final String PREFIX = "n1:";

    private final MethodHandle asNmsCopy;
    private final MethodHandle asCraftMirror;
    private final MethodHandle writeItem;
    private final MethodHandle loadItem;
    private final MethodHandle writeCompressed;
    private final MethodHandle readCompressed;
    private final MethodHandle newCompound;
    private final MethodHandle getCompound;
    private final MethodHandle setTag;
    private final MethodHandle hasKey;
    private final MethodHandle getString;
    private final MethodHandle setString;
    private final MethodHandle getLong;
    private final MethodHandle setLong;
    private final MethodHandle getEntityData;
    private final MethodHandle keySet;
    private final MethodHandle getTag;
    private final MethodHandle tagId;
    private final MethodHandle listSize;
    private final MethodHandle listElementType;
    private final MethodHandle listCompoundAt;
    private final Class<?> listClass;
    private final MethodHandle getTagList;
    private final MethodHandle getShort;
    private final Class<?> entityClass;
    private final Class<?> compoundClass;
    private final ClassLoader serverLoader;
    private final String craftPackage;

    private Nms() throws NmsException {
        try {
            craftPackage = Bukkit.getServer().getClass().getPackage().getName();
            Class<?> craftItemStack = Class.forName(craftPackage + ".inventory.CraftItemStack");
            var asNmsCopyMethod = craftItemStack.getMethod("asNMSCopy", ItemStack.class);
            Class<?> nmsItemStack = asNmsCopyMethod.getReturnType();
            serverLoader = nmsItemStack.getClassLoader();
            asNmsCopy = Reflect.generic(asNmsCopyMethod);
            asCraftMirror = Reflect.generic(craftItemStack.getMethod("asCraftMirror", nmsItemStack));

            compoundClass = Class.forName("net.minecraft.nbt.NBTTagCompound", false, serverLoader);
            Class<?> nbtBase = Class.forName("net.minecraft.nbt.NBTBase", false, serverLoader);
            Class<?> streamTools = Class.forName("net.minecraft.nbt.CompressedStreamTools", false, serverLoader);
            entityClass = Class.forName("net.minecraft.entity.Entity", false, serverLoader);
            var constructor = compoundClass.getConstructor();
            newCompound = java.lang.invoke.MethodHandles.lookup().unreflectConstructor(constructor)
                .asType(java.lang.invoke.MethodType.genericMethodType(0));

            Class<?>[] compound = {compoundClass};
            Class<?>[] key = {String.class};
            writeItem = Reflect.handle(nmsItemStack, false, compoundClass, compound, "func_77955_b", "writeToNBT");
            loadItem = Reflect.handle(nmsItemStack, true, nmsItemStack, compound, "func_77949_a", "loadItemStackFromNBT");
            writeCompressed = Reflect.handle(streamTools, true, void.class, new Class<?>[]{compoundClass, OutputStream.class},
                "func_74799_a", "writeCompressed");
            readCompressed = Reflect.handle(streamTools, true, compoundClass, new Class<?>[]{InputStream.class},
                "func_74796_a", "readCompressed");
            getCompound = Reflect.handle(compoundClass, false, compoundClass, key, "func_74775_l", "getCompoundTag");
            setTag = Reflect.handle(compoundClass, false, void.class, new Class<?>[]{String.class, nbtBase},
                "func_74782_a", "setTag");
            hasKey = Reflect.handle(compoundClass, false, boolean.class, key, "func_74764_b", "hasKey");
            getString = Reflect.handle(compoundClass, false, String.class, key, "func_74779_i", "getString");
            setString = Reflect.handle(compoundClass, false, void.class, new Class<?>[]{String.class, String.class},
                "func_74778_a", "setString");
            getLong = Reflect.handle(compoundClass, false, long.class, key, "func_74763_f", "getLong");
            setLong = Reflect.handle(compoundClass, false, void.class, new Class<?>[]{String.class, long.class},
                "func_74772_a", "setLong");
            listClass = Class.forName("net.minecraft.nbt.NBTTagList", false, serverLoader);
            getTagList = Reflect.handle(compoundClass, false, listClass, new Class<?>[]{String.class, int.class},
                "func_150295_c", "getTagList");
            getShort = Reflect.handle(compoundClass, false, short.class, key, "func_74765_d", "getShort");
            keySet = Reflect.handle(compoundClass, false, java.util.Set.class, new Class<?>[0], "func_150296_c", "getKeySet");
            getTag = Reflect.handle(compoundClass, false, nbtBase, key, "func_74781_a", "getTag");
            tagId = Reflect.handle(nbtBase, false, byte.class, new Class<?>[0], "func_74732_a", "getId");
            listSize = Reflect.handle(listClass, false, int.class, new Class<?>[0], "func_74745_c", "tagCount");
            listElementType = Reflect.handle(listClass, false, int.class, new Class<?>[0], "func_150303_d", "getTagType");
            listCompoundAt = Reflect.handle(listClass, false, compoundClass, new Class<?>[]{int.class},
                "func_150305_b", "getCompoundTagAt");
            // Added by Forge, so it keeps its readable name on every server; null on a plain CraftBukkit.
            var entityData = Reflect.optionalMethod(entityClass, "getEntityData");
            getEntityData = entityData == null ? null : Reflect.generic(entityData);
        } catch (ReflectiveOperationException e) {
            throw new NmsException("classe ou método do servidor não encontrado: " + e.getMessage(), e);
        }
    }

    public static Nms load() throws NmsException {
        var nms = new Nms();
        nms.selfTest();
        return nms;
    }

    /** Round-trips an item and an NBT compound through every handle, so a wrong resolution shows up at startup. */
    private void selfTest() throws NmsException {
        ItemStack back = decodeItem(encodeItem(new ItemStack(Material.STONE, 7)));
        if (back == null || back.getType() != Material.STONE || back.getAmount() != 7) {
            throw new NmsException("o teste de ida e volta de um item falhou (" + back + ")");
        }
        Object tag = newCompound();
        setString(tag, "a", "b");
        setLong(tag, "n", 42L);
        Object copy = fromBase64(toBase64(tag));
        if (!tag.equals(copy) || !"b".equals(getString(copy, "a")) || getLong(copy, "n") != 42L) {
            throw new NmsException("o teste de ida e volta de NBT falhou");
        }
    }

    // ---- items ----

    /** The item as {@code n1:<base64 gzip NBT>}, or null for an empty slot. */
    public String encodeItem(ItemStack item) throws NmsException {
        if (item == null || item.getType() == Material.AIR || item.getAmount() <= 0) {
            return null;
        }
        try {
            Object nms = (Object) asNmsCopy.invokeExact((Object) item);
            if (nms == null) {
                return null;
            }
            Object tag = (Object) writeItem.invokeExact(nms, newCompound());
            return PREFIX + toBase64(tag);
        } catch (NmsException e) {
            throw e;
        } catch (Throwable t) {
            throw failure("codificar item", t);
        }
    }

    /** The item, or null when the server does not know it any more (its mod was removed). */
    public ItemStack decodeItem(String encoded) throws NmsException {
        Object tag = fromBase64(encoded);
        try {
            Object nms = (Object) loadItem.invokeExact(tag);
            return nms == null ? null : (ItemStack) (Object) asCraftMirror.invokeExact(nms);
        } catch (Throwable t) {
            throw failure("decodificar item", t);
        }
    }

    // ---- NBT ----

    public Object newCompound() throws NmsException {
        try {
            return (Object) newCompound.invokeExact();
        } catch (Throwable t) {
            throw failure("criar NBTTagCompound", t);
        }
    }

    public Class<?> compoundClass() {
        return compoundClass;
    }

    public String toBase64(Object compound) throws NmsException {
        var out = new ByteArrayOutputStream(256);
        try {
            Object ignored = (Object) writeCompressed.invokeExact(compound, (Object) out);
        } catch (Throwable t) {
            throw failure("gravar NBT", t);
        }
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    public Object fromBase64(String encoded) throws NmsException {
        String base64 = encoded.startsWith(PREFIX) ? encoded.substring(PREFIX.length()) : encoded;
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new NmsException("Base64 inválido", e);
        }
        try {
            return (Object) readCompressed.invokeExact((Object) new ByteArrayInputStream(bytes));
        } catch (Throwable t) {
            throw failure("ler NBT", t);
        }
    }

    public Object getCompound(Object compound, String key) throws NmsException {
        try {
            return (Object) getCompound.invokeExact(compound, (Object) key);
        } catch (Throwable t) {
            throw failure("getCompoundTag", t);
        }
    }

    public void setTag(Object compound, String key, Object value) throws NmsException {
        try {
            Object ignored = (Object) setTag.invokeExact(compound, (Object) key, value);
        } catch (Throwable t) {
            throw failure("setTag", t);
        }
    }

    public boolean hasKey(Object compound, String key) throws NmsException {
        try {
            return (Boolean) (Object) hasKey.invokeExact(compound, (Object) key);
        } catch (Throwable t) {
            throw failure("hasKey", t);
        }
    }

    public String getString(Object compound, String key) throws NmsException {
        try {
            return (String) (Object) getString.invokeExact(compound, (Object) key);
        } catch (Throwable t) {
            throw failure("getString", t);
        }
    }

    public void setString(Object compound, String key, String value) throws NmsException {
        try {
            Object ignored = (Object) setString.invokeExact(compound, (Object) key, (Object) value);
        } catch (Throwable t) {
            throw failure("setString", t);
        }
    }

    public long getLong(Object compound, String key) throws NmsException {
        try {
            return (Long) (Object) getLong.invokeExact(compound, (Object) key);
        } catch (Throwable t) {
            throw failure("getLong", t);
        }
    }

    public void setLong(Object compound, String key, long value) throws NmsException {
        try {
            Object ignored = (Object) setLong.invokeExact(compound, (Object) key, (Object) value);
        } catch (Throwable t) {
            throw failure("setLong", t);
        }
    }

    /**
     * Every item stored anywhere inside the compound (any compound holding {@code id} and {@code Count}, at any
     * depth, inside lists too). Used to check that a mod really took the items it was given: what matters for
     * duplication is the items, not the mod's other fields.
     */
    public java.util.List<Object> itemsIn(Object compound) throws NmsException {
        var items = new java.util.ArrayList<Object>();
        collectItems(compound, items, 0);
        return items;
    }

    private void collectItems(Object compound, java.util.List<Object> items, int depth) throws NmsException {
        if (depth > 32) {
            return;
        }
        try {
            java.util.Set<?> keys = (java.util.Set<?>) (Object) keySet.invokeExact(compound);
            if (keys.contains("id") && keys.contains("Count")) {
                items.add(compound);
            }
            for (Object key : java.util.List.copyOf(keys)) {
                Object tag = (Object) getTag.invokeExact(compound, key);
                byte type = tag == null ? 0 : (Byte) (Object) tagId.invokeExact(tag);
                if (type == 10) {
                    collectItems(tag, items, depth + 1);
                } else if (type == 9 && (Integer) (Object) listElementType.invokeExact(tag) == 10) {
                    int size = (Integer) (Object) listSize.invokeExact(tag);
                    for (int i = 0; i < size; i++) {
                        collectItems((Object) listCompoundAt.invokeExact(tag, (Object) i), items, depth + 1);
                    }
                }
            }
        } catch (NmsException e) {
            throw e;
        } catch (Throwable t) {
            throw failure("percorrer NBT", t);
        }
    }

    /** The compounds of a list stored under {@code key} (empty when missing). */
    public java.util.List<Object> compoundList(Object compound, String key) throws NmsException {
        try {
            Object list = (Object) getTagList.invokeExact(compound, (Object) key, (Object) 10);
            int size = (Integer) (Object) listSize.invokeExact(list);
            var out = new java.util.ArrayList<Object>(size);
            for (int i = 0; i < size; i++) {
                out.add((Object) listCompoundAt.invokeExact(list, (Object) i));
            }
            return out;
        } catch (Throwable t) {
            throw failure("getTagList", t);
        }
    }

    public short getShort(Object compound, String key) throws NmsException {
        try {
            return (Short) (Object) getShort.invokeExact(compound, (Object) key);
        } catch (Throwable t) {
            throw failure("getShort", t);
        }
    }

    /** Whether both lists hold the same items, in any order. */
    public static boolean sameItems(java.util.List<Object> a, java.util.List<Object> b) {
        if (a.size() != b.size()) {
            return false;
        }
        var remaining = new java.util.ArrayList<>(b);
        for (Object item : a) {
            if (!remaining.remove(item)) {
                return false;
            }
        }
        return true;
    }

    // ---- entities ----

    public Object handle(Player player) throws NmsException {
        try {
            return player.getClass().getMethod("getHandle").invoke(player);
        } catch (ReflectiveOperationException e) {
            throw new NmsException("não foi possível obter a entidade de " + player.getName(), e);
        }
    }

    /** Whether Forge's per-entity data compound exists (it does on every Forge hybrid). */
    public boolean hasForgeEntityData() {
        return getEntityData != null;
    }

    /** Forge's {@code getEntityData()}: saved inside the player's .dat, together with the inventory. */
    public Object forgeEntityData(Player player) throws NmsException {
        if (getEntityData == null) {
            throw new NmsException("este servidor não tem Forge (getEntityData)");
        }
        Object entity = handle(player);
        try {
            return (Object) getEntityData.invokeExact(entity);
        } catch (Throwable t) {
            throw failure("getEntityData", t);
        }
    }

    public Class<?> entityClass() {
        return entityClass;
    }

    public ClassLoader serverLoader() {
        return serverLoader;
    }

    public String craftPackage() {
        return craftPackage;
    }

    private static NmsException failure(String what, Throwable cause) {
        if (cause instanceof Error error && !(cause instanceof LinkageError)) {
            throw error; // OutOfMemoryError and friends are not ours to swallow
        }
        return new NmsException(what + " falhou: " + cause, cause);
    }
}
