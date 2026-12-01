package com.akashic.mirrorprogress.nms;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Base64;
import org.bukkit.Bukkit;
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

    private final Method asNmsCopy;
    private final Method asCraftMirror;
    private final Method writeItem;
    private final Method loadItem;
    private final Method writeCompressed;
    private final Method readCompressed;
    private final Constructor<?> newCompound;
    private final Method getCompound;
    private final Method setTag;
    private final Method hasKey;
    private final Method getString;
    private final Method setString;
    private final Method getLong;
    private final Method setLong;
    private final Method removeTag;
    private final Method getEntityData;
    private final Class<?> compoundClass;
    private final Class<?> entityClass;
    private final ClassLoader serverLoader;
    private final String craftPackage;

    private Nms() throws NmsException {
        try {
            craftPackage = Bukkit.getServer().getClass().getPackage().getName();
            Class<?> craftItemStack = Class.forName(craftPackage + ".inventory.CraftItemStack");
            asNmsCopy = craftItemStack.getMethod("asNMSCopy", ItemStack.class);
            Class<?> nmsItemStack = asNmsCopy.getReturnType();
            serverLoader = nmsItemStack.getClassLoader();
            asCraftMirror = craftItemStack.getMethod("asCraftMirror", nmsItemStack);

            compoundClass = Class.forName("net.minecraft.nbt.NBTTagCompound", false, serverLoader);
            Class<?> nbtBase = Class.forName("net.minecraft.nbt.NBTBase", false, serverLoader);
            Class<?> streamTools = Class.forName("net.minecraft.nbt.CompressedStreamTools", false, serverLoader);
            entityClass = Class.forName("net.minecraft.entity.Entity", false, serverLoader);
            newCompound = compoundClass.getConstructor();

            writeItem = Reflect.method(nmsItemStack, false, compoundClass, new Class<?>[]{compoundClass},
                "func_77955_b", "writeToNBT");
            loadItem = Reflect.method(nmsItemStack, true, nmsItemStack, new Class<?>[]{compoundClass},
                "func_77949_a", "loadItemStackFromNBT");
            writeCompressed = Reflect.method(streamTools, true, void.class,
                new Class<?>[]{compoundClass, OutputStream.class}, "func_74799_a", "writeCompressed");
            readCompressed = Reflect.method(streamTools, true, compoundClass, new Class<?>[]{InputStream.class},
                "func_74796_a", "readCompressed");

            getCompound = Reflect.method(compoundClass, false, compoundClass, new Class<?>[]{String.class},
                "func_74775_l", "getCompoundTag");
            setTag = Reflect.method(compoundClass, false, void.class, new Class<?>[]{String.class, nbtBase},
                "func_74782_a", "setTag");
            hasKey = Reflect.method(compoundClass, false, boolean.class, new Class<?>[]{String.class},
                "func_74764_b", "hasKey");
            getString = Reflect.method(compoundClass, false, String.class, new Class<?>[]{String.class},
                "func_74779_i", "getString");
            setString = Reflect.method(compoundClass, false, void.class, new Class<?>[]{String.class, String.class},
                "func_74778_a", "setString");
            getLong = Reflect.method(compoundClass, false, long.class, new Class<?>[]{String.class},
                "func_74763_f", "getLong");
            setLong = Reflect.method(compoundClass, false, void.class, new Class<?>[]{String.class, long.class},
                "func_74772_a", "setLong");
            removeTag = Reflect.method(compoundClass, false, void.class, new Class<?>[]{String.class},
                "func_82580_o", "removeTag");
            // Added by Forge, so it keeps its readable name on every server; null on a plain CraftBukkit.
            getEntityData = Reflect.optionalMethod(entityClass, "getEntityData");
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            throw new NmsException("classe ou método do servidor não encontrado: " + e.getMessage(), e);
        }
    }

    public static Nms load() throws NmsException {
        Nms nms = new Nms();
        nms.selfTest();
        return nms;
    }

    /** Round-trips a stone with a custom NBT through every method, so a wrong resolution shows up at startup. */
    private void selfTest() throws NmsException {
        ItemStack stone = new ItemStack(org.bukkit.Material.STONE, 7);
        String encoded = encodeItem(stone);
        ItemStack back = decodeItem(encoded);
        if (back == null || back.getType() != org.bukkit.Material.STONE || back.getAmount() != 7) {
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
        if (item == null || item.getType() == org.bukkit.Material.AIR || item.getAmount() <= 0) {
            return null;
        }
        Object nms = invoke(asNmsCopy, null, item);
        if (nms == null) {
            return null;
        }
        Object tag = invoke(writeItem, nms, newCompound());
        return PREFIX + toBase64(tag);
    }

    /** The item, or null when the server does not know it any more (its mod was removed). */
    public ItemStack decodeItem(String encoded) throws NmsException {
        Object tag = fromBase64(stripPrefix(encoded));
        Object nms = invoke(loadItem, null, tag);
        return nms == null ? null : (ItemStack) invoke(asCraftMirror, null, nms);
    }

    // ---- NBT ----

    public Object newCompound() throws NmsException {
        try {
            return newCompound.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new NmsException("não foi possível criar um NBTTagCompound", e);
        }
    }

    public boolean isCompound(Object o) {
        return compoundClass.isInstance(o);
    }

    public String toBase64(Object compound) throws NmsException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(256);
        invoke(writeCompressed, null, compound, out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    public Object fromBase64(String base64) throws NmsException {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(stripPrefix(base64));
        } catch (IllegalArgumentException e) {
            throw new NmsException("Base64 inválido", e);
        }
        return invoke(readCompressed, null, new ByteArrayInputStream(bytes));
    }

    public Object getCompound(Object compound, String key) throws NmsException {
        return invoke(getCompound, compound, key);
    }

    public void setTag(Object compound, String key, Object value) throws NmsException {
        invoke(setTag, compound, key, value);
    }

    public boolean hasKey(Object compound, String key) throws NmsException {
        return (Boolean) invoke(hasKey, compound, key);
    }

    public String getString(Object compound, String key) throws NmsException {
        return (String) invoke(getString, compound, key);
    }

    public void setString(Object compound, String key, String value) throws NmsException {
        invoke(setString, compound, key, value);
    }

    public long getLong(Object compound, String key) throws NmsException {
        return (Long) invoke(getLong, compound, key);
    }

    public void setLong(Object compound, String key, long value) throws NmsException {
        invoke(setLong, compound, key, value);
    }

    public void removeTag(Object compound, String key) throws NmsException {
        invoke(removeTag, compound, key);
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
        return invoke(getEntityData, handle(player));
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

    static Object invoke(Method method, Object target, Object... args) throws NmsException {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new NmsException(method.getName() + " falhou: " + cause, cause);
        } catch (IllegalAccessException | IllegalArgumentException e) {
            throw new NmsException(method.getName() + " não pôde ser chamado: " + e, e);
        }
    }

    private static String stripPrefix(String encoded) {
        return encoded.startsWith(PREFIX) ? encoded.substring(PREFIX.length()) : encoded;
    }
}
