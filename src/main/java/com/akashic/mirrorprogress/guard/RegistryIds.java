package com.akashic.mirrorprogress.guard;

import java.lang.reflect.Method;
import org.bukkit.Bukkit;

/**
 * Registry name → numeric id, through FML's own registries ({@code GameData}), so modded blocks and items can be
 * named in the config the way modpacks and NEI show them ({@code EnderStorage:enderChest}). A plain number is also
 * accepted.
 */
final class RegistryIds {

    private RegistryIds() {
    }

    /** The id, or -1 when unknown. Blocks are tried first, then items. */
    static int idOf(String name) {
        try {
            return Integer.parseInt(name.trim());
        } catch (NumberFormatException ignored) {
            // a registry name
        }
        try {
            ClassLoader loader = Bukkit.getServer().getClass().getClassLoader();
            Class<?> gameData = Class.forName("cpw.mods.fml.common.registry.GameData", true, loader);
            for (String registry : new String[]{"getBlockRegistry", "getItemRegistry"}) {
                Object reg = gameData.getMethod(registry).invoke(null);
                // FML's own getId(String) keeps its readable name on every server and answers -1 when unknown.
                Method getId = findMethod(reg.getClass(), "getId", String.class);
                if (getId != null) {
                    int id = (Integer) getId.invoke(reg, name.trim());
                    if (id > 0) {
                        return id;
                    }
                }
            }
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            return -1;
        }
        return -1;
    }

    private static Method findMethod(Class<?> type, String name, Class<?>... params) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                // next class up
            }
        }
        return null;
    }
}
