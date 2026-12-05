package com.akashic.mirrorprogress.nms;

import java.io.ByteArrayOutputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;
import java.util.function.Predicate;
import org.bukkit.inventory.ItemStack;

/** Identifies the effective spell, including modifiers and metadata, independently of the scroll's name. */
public final class ArsMagicaSpells {
    public static final String SCROLL = "arsmagica2:spellBase";
    public static final String BOOK = "arsmagica2:spellBook";
    public static final String ARCANE_BOOK = "arsmagica2:arcane_spellbook";
    private static final Set<String> COSMETIC_AND_CACHED = Set.of("display", "BMC_", "BB_", "BRR", "spell_mod_version");
    private static final StackWalker CALL_STACK = StackWalker.getInstance();

    private final Nms nms;
    private final Class<?> scroll;
    private final Class<?> book;
    private final Object spellUtils;
    private final Method asNmsCopy;
    private final Method getItem;
    private final Method getTagCompound;
    private final Method activeSpell;
    private final Method constructSpell;
    private final Method popStage;
    private final Method stages;
    private final Method keys;
    private final Method tag;
    private final Method write;

    public ArsMagicaSpells(Nms nms) throws ReflectiveOperationException, NmsException {
        this.nms = nms;
        ClassLoader loader = nms.serverLoader();
        scroll = loader.loadClass("am2.items.SpellBase");
        book = loader.loadClass("am2.items.ItemSpellBook");
        Class<?> utils = loader.loadClass("am2.spell.SpellUtils");
        spellUtils = utils.getField("instance").get(null);
        Class<?> stack = loader.loadClass("net.minecraft.item.ItemStack");
        Class<?> item = loader.loadClass("net.minecraft.item.Item");
        Class<?> craftStack = loader.loadClass(nms.craftPackage() + ".inventory.CraftItemStack");
        asNmsCopy = craftStack.getMethod("asNMSCopy", ItemStack.class);
        getItem = Reflect.method(stack, false, item, new Class<?>[0], "func_77973_b", "getItem");
        getTagCompound = Reflect.method(stack, false, nms.compoundClass(), new Class<?>[0],
            "func_77978_p", "getTagCompound");
        activeSpell = book.getMethod("GetActiveItemStack", stack);
        constructSpell = utils.getMethod("constructSpellStack", stack);
        popStage = utils.getMethod("popStackStage", stack);
        stages = utils.getMethod("numStages", stack);
        keys = Reflect.method(nms.compoundClass(), false, Set.class, new Class<?>[0], "func_150296_c", "getKeySet");
        tag = Reflect.method(nms.compoundClass(), false, loader.loadClass("net.minecraft.nbt.NBTBase"),
            new Class<?>[]{String.class}, "func_74781_a", "getTag");
        write = Reflect.method(loader.loadClass("net.minecraft.nbt.CompressedStreamTools"), true, void.class,
            new Class<?>[]{nms.compoundClass(), DataOutput.class}, "func_74800_a", "write");
    }

    public String heldKey(ItemStack item) throws ReflectiveOperationException, NmsException {
        return castKey(heldSpell(item));
    }

    private Object heldSpell(ItemStack item) throws ReflectiveOperationException {
        Object stack = asNmsCopy.invoke(null, item);
        if (stack == null) {
            return null;
        }
        Object nativeItem = getItem.invoke(stack);
        if (book.isInstance(nativeItem)) {
            stack = activeSpell.invoke(nativeItem, stack);
        }
        return stack != null && scroll.isInstance(getItem.invoke(stack)) ? constructSpell.invoke(spellUtils, stack) : null;
    }

    public boolean allowsCast(Object stack, ItemStack held, Predicate<String> allowed)
        throws ReflectiveOperationException, NmsException {
        String key = castKey(stack);
        if (key == null || allowed.test(key)) {
            return key != null;
        }
        // AM2 posts a new Pre event for synchronous follow-up stages, with only the remaining stages in its stack.
        boolean continuation = CALL_STACK.walk(frames -> frames.filter(frame ->
            frame.getClassName().equals("am2.spell.SpellHelper") && frame.getMethodName().equals("applyStackStage"))
            .limit(2).count() == 2);
        if (!continuation) {
            return false;
        }
        Object original = heldSpell(held);
        String originalKey = castKey(original);
        if (originalKey == null || !allowed.test(originalKey)) {
            return false;
        }
        int remaining = (int) stages.invoke(spellUtils, stack);
        int total = (int) stages.invoke(spellUtils, original);
        if (remaining >= total) {
            return false;
        }
        for (int stage = total; stage > remaining; --stage) {
            original = popStage.invoke(spellUtils, original);
        }
        return key.equals(castKey(original));
    }

    private String castKey(Object stack) throws ReflectiveOperationException, NmsException {
        if (stack == null || !scroll.isInstance(getItem.invoke(stack)) || (int) stages.invoke(spellUtils, stack) <= 0) {
            return null;
        }
        Object data = getTagCompound.invoke(stack);
        if (data == null) {
            return null;
        }
        Object prepared = sortedCompound(data, true);
        var bytes = new ByteArrayOutputStream();
        write.invoke(null, prepared, new DataOutputStream(bytes));
        return "arsmagica2:spell/" + HexFormat.of().formatHex(sha256().digest(bytes.toByteArray()));
    }

    @SuppressWarnings("unchecked")
    private Object sortedCompound(Object data, boolean root) throws ReflectiveOperationException, NmsException {
        Object result = nms.newCompound();
        for (String key : ((Set<String>) keys.invoke(data)).stream().sorted().toList()) {
            if (root && COSMETIC_AND_CACHED.contains(key)) {
                continue;
            }
            Object child = tag.invoke(data, key);
            nms.setTag(result, key, nms.compoundClass().isInstance(child) ? sortedCompound(child, false) : child);
        }
        return result;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
