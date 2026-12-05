package com.akashic.mirrorprogress.guard;

import com.akashic.mirrorprogress.config.ModWhitelist;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;

/**
 * Registry name → numeric id, through FML's own registries ({@code GameData}), so modded blocks and items can be
 * named in the config the way modpacks and NEI show them ({@code EnderStorage:enderChest}). A plain number is also
 * accepted.
 */
final class RegistryIds {

    /** Forge serializes blocks and items in separate numeric registries, each with its own discriminator. */
    record Namespaces(Map<Integer, String> blocks, Map<Integer, String> items, Map<Integer, String> itemNames,
                      Set<String> registered) {
        static final Namespaces EMPTY = new Namespaces(Map.of(), Map.of(), Map.of(), Set.of());

        static Namespaces fromSnapshot(Map<?, ?> ids) {
            Map<Integer, String> blocks = new HashMap<>();
            Map<Integer, String> items = new HashMap<>();
            Map<Integer, String> itemNames = new HashMap<>();
            Set<Integer> ambiguousItems = new HashSet<>();
            Set<String> registered = new HashSet<>();
            for (var entry : ids.entrySet()) {
                if (!(entry.getKey() instanceof String name) || !(entry.getValue() instanceof Integer id)
                    || id < 0 || name.indexOf(':') < 2 || name.endsWith(":")) {
                    throw new IllegalArgumentException("entrada inesperada no registro Forge: " + entry);
                }
                Map<Integer, String> registry = switch (name.charAt(0)) {
                    case '\u0001' -> blocks;
                    case '\u0002' -> items;
                    default -> throw new IllegalArgumentException("tipo de registro Forge desconhecido");
                };
                String namespace = ModWhitelist.normalize(name.substring(1, name.indexOf(':')));
                String existing = registry.put(id, namespace);
                if (existing != null && !existing.equals(namespace)) {
                    throw new IllegalArgumentException("id Forge ambíguo: " + id);
                }
                if (registry == items && itemNames.put(id, name.substring(1)) != null) {
                    ambiguousItems.add(id);
                }
                registered.add(namespace);
            }
            if (!"minecraft".equals(blocks.get(1)) || !"minecraft".equals(items.get(280))) {
                throw new IllegalArgumentException("registro Forge sem as entradas esperadas de pedra e graveto");
            }
            ambiguousItems.forEach(itemNames::remove);
            return new Namespaces(Map.copyOf(blocks), Map.copyOf(items), Map.copyOf(itemNames), Set.copyOf(registered));
        }
    }

    private RegistryIds() {
    }

    /** Read after world loading, when Forge has applied the save's ID remapping. */
    static Namespaces namespaces() throws ReflectiveOperationException {
        ClassLoader loader = Bukkit.getServer().getClass().getClassLoader();
        Class<?> gameData = Class.forName("cpw.mods.fml.common.registry.GameData", true, loader);
        Object snapshot = gameData.getMethod("buildItemDataList").invoke(null);
        return Namespaces.fromSnapshot((Map<?, ?>) snapshot.getClass().getField("idMap").get(snapshot));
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
