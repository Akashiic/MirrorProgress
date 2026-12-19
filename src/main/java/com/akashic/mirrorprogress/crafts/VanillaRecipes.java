package com.akashic.mirrorprogress.crafts;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

/**
 * The server's own crafting and smelting registries ({@code CraftingManager}, {@code FurnaceRecipes}), reached by
 * reflection. Their list and maps can be pointed at another group's copies for a moment and pointed back.
 */
final class VanillaRecipes {

    /** The registries' contents at one moment: what a group's scripts start from or leave behind. */
    record Tables(List<Object> crafting, Map<Object, Object> smelting, Map<Object, Object> experience) {
    }

    private final ClassLoader loader;
    private final Object craftingManager;
    private final MethodHandle getCrafting;
    private final MethodHandle setCrafting;
    private final Method findMatching;
    private final Class<?> inventoryCrafting;
    /** CraftBukkit's {@code InventoryCrafting.currentRecipe}: the recipe the server's last lookup matched. */
    private final Field currentRecipe;
    private final Object furnace;
    private final MethodHandle getSmelting;
    private final MethodHandle setSmelting;
    private final MethodHandle getExperience;
    private final MethodHandle setExperience;
    private final Method asBukkit;
    private final Method worldHandle;
    private final String furnaceProblem;

    VanillaRecipes() throws ReflectiveOperationException {
        loader = Bukkit.getServer().getClass().getClassLoader();
        var lookup = MethodHandles.lookup();
        Class<?> manager = load("net.minecraft.item.crafting.CraftingManager");
        craftingManager = method(manager, true, "func_77594_a", "getInstance").invoke(null);
        Field crafting = field(manager, List.class, "field_77597_b", "recipes");
        getCrafting = lookup.unreflectGetter(crafting);
        setCrafting = lookup.unreflectSetter(crafting);
        inventoryCrafting = load("net.minecraft.inventory.InventoryCrafting");
        Class<?> world = load("net.minecraft.world.World");
        findMatching = method(manager, false, new Class<?>[]{inventoryCrafting, world}, "func_82787_a", "findMatchingRecipe");
        currentRecipe = optionalField(inventoryCrafting, load("net.minecraft.item.crafting.IRecipe"), "currentRecipe");

        Object furnaceInstance = null;
        MethodHandle[] furnaceHandles = null;
        String problem = null;
        try {
            Class<?> furnaceType = load("net.minecraft.item.crafting.FurnaceRecipes");
            furnaceInstance = method(furnaceType, true, "func_77602_a", "smelting").invoke(null);
            furnaceHandles = furnaceHandles(lookup, furnaceType, furnaceInstance);
        } catch (ReflectiveOperationException | RuntimeException e) {
            problem = e.getMessage();
        }
        furnace = furnaceInstance;
        furnaceProblem = problem;
        getSmelting = furnaceHandles == null ? null : furnaceHandles[0];
        setSmelting = furnaceHandles == null ? null : furnaceHandles[1];
        getExperience = furnaceHandles == null ? null : furnaceHandles[2];
        setExperience = furnaceHandles == null ? null : furnaceHandles[3];

        String craft = Bukkit.getServer().getClass().getPackageName();
        asBukkit = load(craft + ".inventory.CraftItemStack").getMethod("asBukkitCopy", load("net.minecraft.item.ItemStack"));
        worldHandle = load(craft + ".CraftWorld").getMethod("getHandle");
    }

    /**
     * The furnace's two maps, found by what {@code getSmeltingList()} returns. A mod that replaces that map with
     * one of its own (some optimisation mods do) leaves no field to point elsewhere: then only crafting is per group.
     */
    private static MethodHandle[] furnaceHandles(MethodHandles.Lookup lookup, Class<?> furnaceType, Object furnace)
        throws ReflectiveOperationException {
        Object smeltingMap = method(furnaceType, false, "func_77599_b", "getSmeltingList").invoke(furnace);
        Field smelting = null;
        List<Field> maps = new ArrayList<>();
        for (Field candidate : furnaceType.getDeclaredFields()) {
            if (Map.class.isAssignableFrom(candidate.getType()) && !Modifier.isStatic(candidate.getModifiers())) {
                candidate.setAccessible(true);
                if (candidate.get(furnace) == smeltingMap) {
                    smelting = candidate;
                } else {
                    maps.add(candidate);
                }
            }
        }
        if (smelting == null) {
            throw new NoSuchFieldException("a lista da fornalha (" + (smeltingMap == null ? "null"
                : smeltingMap.getClass().getName()) + ") não está em nenhum campo de FurnaceRecipes ("
                + maps.stream().map(f -> f.getName() + ":" + f.getType().getSimpleName()).toList()
                + "); algum mod a substituiu");
        }
        Field experience = experienceField(furnaceType, maps);
        return new MethodHandle[]{lookup.unreflectGetter(smelting), lookup.unreflectSetter(smelting),
            lookup.unreflectGetter(experience), lookup.unreflectSetter(experience)};
    }

    /** Why furnace recipes cannot be per group on this server, or null when they can. */
    String furnaceProblem() {
        return furnaceProblem;
    }

    // ----------------------------------------------------------------------------------------------------------

    /** The current tables; smelting and experience are null when the furnace cannot be per group. */
    @SuppressWarnings("unchecked")
    Tables current() throws Throwable {
        if (getSmelting == null) {
            return new Tables((List<Object>) (Object) getCrafting.invoke(craftingManager), null, null);
        }
        return new Tables((List<Object>) (Object) getCrafting.invoke(craftingManager),
            (Map<Object, Object>) (Object) getSmelting.invoke(furnace),
            (Map<Object, Object>) (Object) getExperience.invoke(furnace));
    }

    /** Points the registries at these tables (the server's own, or a group's). */
    void use(Tables tables) throws Throwable {
        setCrafting.invoke(craftingManager, tables.crafting());
        if (setSmelting != null && tables.smelting() != null) {
            setSmelting.invoke(furnace, tables.smelting());
            setExperience.invoke(furnace, tables.experience());
        }
    }

    /** Whether this server keeps the recipe its last lookup matched on the crafting grid. */
    boolean knowsMatchedRecipe() {
        return currentRecipe != null;
    }

    /** The recipe the server's last lookup matched on this grid, or null when none matched. */
    Object matchedRecipe(Object matrix) throws IllegalAccessException {
        if (!inventoryCrafting.isInstance(matrix)) {
            throw new IllegalArgumentException("grade de craft desconhecida: " + matrix.getClass().getName());
        }
        return currentRecipe.get(matrix);
    }

    /** What the crafting grid makes with {@code tables}, as the server itself would compute it. */
    ItemStack craft(Tables tables, Object matrix, World world) throws Throwable {
        if (!inventoryCrafting.isInstance(matrix)) {
            throw new IllegalArgumentException("grade de craft desconhecida: " + matrix.getClass().getName());
        }
        Object previous = (Object) getCrafting.invoke(craftingManager);
        Object result;
        setCrafting.invoke(craftingManager, tables.crafting());
        try {
            result = findMatching.invoke(craftingManager, matrix, worldHandle.invoke(world));
        } finally {
            setCrafting.invoke(craftingManager, previous);
        }
        return result == null ? null : (ItemStack) asBukkit.invoke(null, result);
    }

    // ----------------------------------------------------------------------------------------------------------

    private Class<?> load(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Method method(Class<?> owner, boolean isStatic, String... names) throws NoSuchMethodException {
        return method(owner, isStatic, new Class<?>[0], names);
    }

    private static Method method(Class<?> owner, boolean isStatic, Class<?>[] params, String... names)
        throws NoSuchMethodException {
        for (String name : names) {
            try {
                Method m = owner.getDeclaredMethod(name, params);
                if (Modifier.isStatic(m.getModifiers()) == isStatic) {
                    m.setAccessible(true);
                    return m;
                }
            } catch (NoSuchMethodException ignored) {
                // next name
            }
        }
        throw new NoSuchMethodException(owner.getName() + "#" + String.join("/", names));
    }

    /** By name; otherwise the one other map that is not one of CraftBukkit's custom ones. */
    private static Field experienceField(Class<?> furnaceType, List<Field> others) throws NoSuchFieldException {
        for (String name : new String[]{"field_77605_c", "experienceList"}) {
            for (Field candidate : others) {
                if (candidate.getName().equals(name)) {
                    return candidate;
                }
            }
        }
        List<Field> plain = others.stream().filter(f -> !f.getName().toLowerCase(java.util.Locale.ROOT).contains("custom"))
            .toList();
        if (plain.size() != 1) {
            throw new NoSuchFieldException(furnaceType.getName() + ": mapa de experiência");
        }
        return plain.getFirst();
    }

    /** An instance field with this name and type, or null when the server has none. */
    private static Field optionalField(Class<?> owner, Class<?> type, String name) {
        try {
            Field f = owner.getDeclaredField(name);
            if (Modifier.isStatic(f.getModifiers()) || !type.isAssignableFrom(f.getType())) {
                return null;
            }
            f.setAccessible(true);
            return f;
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    /** By name, or the one instance field of that type when the names are unknown. */
    private static Field field(Class<?> owner, Class<?> type, String... names) throws NoSuchFieldException {
        for (String name : names) {
            try {
                Field f = owner.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                // next name
            }
        }
        Field only = null;
        for (Field candidate : owner.getDeclaredFields()) {
            if (candidate.getType() == type && !Modifier.isStatic(candidate.getModifiers())) {
                if (only != null) {
                    throw new NoSuchFieldException(owner.getName() + "#" + String.join("/", names) + " (ambíguo)");
                }
                only = candidate;
            }
        }
        if (only == null) {
            throw new NoSuchFieldException(owner.getName() + "#" + String.join("/", names));
        }
        only.setAccessible(true);
        return only;
    }
}
