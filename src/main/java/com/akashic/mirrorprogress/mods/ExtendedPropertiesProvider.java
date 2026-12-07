package com.akashic.mirrorprogress.mods;

import com.akashic.mirrorprogress.nms.Nms;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Forge's {@code IExtendedEntityProperties}: where most 1.7.10 mods keep per-player data (Tinkers' knapsack and
 * accessories, Galacticraft's stats and extra slots, Aether, Matter Overdrive...). Only the ids listed in the
 * config are handled; {@link #listIds} and {@link #dryRun} help the admin choose.
 *
 * <p>Two dangers are handled explicitly:
 * <ul>
 *   <li><b>A group the player never visited.</b> Loading "nothing" into most mods changes nothing, so the old
 *       group's knapsack would follow the player. Instead the mod's own defaults are used: the data of a fresh
 *       Forge {@code FakePlayer}, built by the same mod code as any new player.</li>
 *   <li><b>A mod that ignores part of what it is given.</b> After every load the data is saved again and compared;
 *       any difference aborts the swap and the previous state is restored.</li>
 * </ul>
 */
public final class ExtendedPropertiesProvider implements ModDataProvider {

    private static final UUID TEMPLATE_UUID = UUID.fromString("6d697272-6f72-5072-6f67-726573730001");

    private final Nms nms;
    private final List<String> ids;
    private final MethodHandle getProperties;
    private final MethodHandle saveNbt;
    private final MethodHandle loadNbt;
    private final Field propertiesMap;
    /** id → defaults of a new player (empty when the mod gives a new player nothing). */
    private final Map<String, Optional<String>> templates = new HashMap<>();
    /** Set by the last verified load when the mod kept non-item fields; for /mp diagnostico. */
    private String lastNote;
    private String lastDryRunNote;

    private ExtendedPropertiesProvider(Nms nms, List<String> ids, MethodHandle get, MethodHandle save,
                                       MethodHandle load, Field map) {
        this.nms = nms;
        this.ids = List.copyOf(ids);
        this.getProperties = get;
        this.saveNbt = save;
        this.loadNbt = load;
        this.propertiesMap = map;
    }

    /** The provider, or null when the server has no Forge. {@code ids} may be empty (diagnostics only). */
    public static ExtendedPropertiesProvider detect(Nms nms, List<String> ids) {
        try {
            Class<?> props = Class.forName("net.minecraftforge.common.IExtendedEntityProperties", false,
                nms.serverLoader());
            Class<?> compound = nms.compoundClass();
            var lookup = MethodHandles.publicLookup();
            MethodHandle get = lookup.findVirtual(nms.entityClass(), "getExtendedProperties",
                MethodType.methodType(props, String.class));
            MethodHandle save = lookup.findVirtual(props, "saveNBTData", MethodType.methodType(void.class, compound));
            MethodHandle load = lookup.findVirtual(props, "loadNBTData", MethodType.methodType(void.class, compound));
            Field map = Stream.<Class<?>>iterate(nms.entityClass(), c -> c != null, Class::getSuperclass)
                .flatMap(c -> Stream.of(c.getDeclaredFields()))
                .filter(f -> f.getName().equals("extendedProperties"))
                .findFirst()
                .orElse(null);
            if (map != null) {
                map.setAccessible(true);
            }
            return new ExtendedPropertiesProvider(nms, ids, get.asType(MethodType.genericMethodType(2)),
                save.asType(MethodType.genericMethodType(2)), load.asType(MethodType.genericMethodType(2)), map);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    @Override
    public String id() {
        return "propriedades";
    }

    @Override
    public String describe() {
        return "dados de mods no jogador: " + (ids.isEmpty() ? "nenhum escolhido" : String.join(", ", ids));
    }

    public List<String> configuredIds() {
        return ids;
    }

    /** Every extended-property id present on this player (for /mp diagnostico). */
    public List<String> listIds(Player player) throws Exception {
        if (propertiesMap == null || !(propertiesMap.get(nms.handle(player)) instanceof Map<?, ?> map)) {
            return List.of();
        }
        return map.keySet().stream().map(String::valueOf).sorted().toList();
    }

    @Override
    public Map<String, String> capture(Player player) throws Exception {
        if (ids.isEmpty()) {
            return null;
        }
        Object handle = nms.handle(player);
        var data = new LinkedHashMap<String, String>();
        for (String id : ids) {
            Object props = properties(handle, id);
            if (props != null) {
                data.put(id, save(props));
            }
        }
        return data;
    }

    @Override
    public void apply(Player player, Map<String, String> data, boolean verify) throws Exception {
        Object handle = nms.handle(player);
        for (String id : ids) {
            Object props = properties(handle, id);
            if (props == null) {
                continue;
            }
            String encoded = data != null && data.containsKey(id) ? data.get(id)
                : template(player.getWorld(), id).orElseThrow(() -> new VerificationException(
                    "não há como zerar '" + id + "' para um grupo novo (o mod não cria esses dados num jogador"
                        + " novo); tire-o de mods.propriedades-estendidas"));
            load(handle, props, id, encoded, verify);
        }
    }

    /**
     * Checks, on a real player, that the id can be swapped safely: loads the new-player defaults (verified) and puts
     * the player's own data back (verified). The player ends exactly as they started.
     *
     * @return empty when safe (a note about non-item fields may still be logged), otherwise why not
     */
    public Optional<String> dryRun(Player player, String id) throws Exception {
        Object entity = nms.handle(player);
        Object props = properties(entity, id);
        if (props == null) {
            return Optional.of("o jogador não tem esse id");
        }
        String original = save(props);
        Optional<String> template = template(player.getWorld(), id);
        if (template.isEmpty()) {
            return Optional.of("um jogador novo não tem esses dados (não há como zerar)");
        }
        String problem = null;
        String note = null;
        try {
            load(entity, props, id, template.get(), true);
        } catch (VerificationException e) {
            problem = "não aceita os dados de um jogador novo: " + e.getMessage();
        } finally {
            note = lastNote;
            try {
                load(entity, props, id, original, true);
            } catch (VerificationException e) {
                problem = "não volta ao estado original: " + e.getMessage();
            }
        }
        if (problem == null && note != null) {
            lastDryRunNote = note;
        }
        return Optional.ofNullable(problem);
    }

    private Object properties(Object entity, String id) throws Exception {
        try {
            return (Object) getProperties.invokeExact(entity, (Object) id);
        } catch (Throwable t) {
            throw rethrow("getExtendedProperties(" + id + ")", t);
        }
    }

    private String save(Object props) throws Exception {
        Object tag = nms.newCompound();
        try {
            Object ignored = (Object) saveNbt.invokeExact(props, tag);
        } catch (Throwable t) {
            throw rethrow("saveNBTData", t);
        }
        return nms.toBase64(tag);
    }

    /**
     * Loads the data into the mod. Inventories the mod exposes (public no-argument methods returning an
     * {@code IInventory}, like Aether's accessories) are emptied first: many mods only fill the slots present in
     * the data and keep the rest, which would carry items over.
     *
     * <p>With {@code verify}, the items in the data saved back must be exactly the items given (any extra or missing
     * item aborts the swap). Other fields a mod does not reset (Aether's bed position, Adventure Backpacks' campfire)
     * are not items and are only reported by {@link #lastNote}.
     */
    private void load(Object entity, Object props, String id, String encoded, boolean verify) throws Exception {
        clearExposedInventories(props);
        try {
            Object ignored = (Object) loadNbt.invokeExact(props, nms.fromBase64(encoded));
        } catch (Throwable t) {
            throw rethrow("loadNBTData(" + id + ")", t);
        }
        markExposedInventoriesChanged(props);
        syncToClient(props, entity);
        lastNote = null;
        if (verify) {
            Object expected = nms.fromBase64(encoded);
            Object actual = nms.fromBase64(save(props));
            if (!Nms.sameItems(nms.itemsIn(expected), nms.itemsIn(actual))) {
                throw new VerificationException("o mod de '" + id + "' não aceitou os itens (esperado "
                    + shorten(expected) + ", ficou " + shorten(actual) + ")");
            }
            if (!actual.equals(expected)) {
                lastNote = "campos que não são itens não voltam ao padrão (ficou " + shorten(actual) + ")";
            }
        }
    }

    /** The non-item note of the last {@link #dryRun} that passed, then forgotten. */
    public Optional<String> takeDryRunNote() {
        String note = lastDryRunNote;
        lastDryRunNote = null;
        return Optional.ofNullable(note);
    }

    /**
     * Tells the client about the new data, the way the mod itself does, so the player does not keep seeing the old
     * state (still a vampire, still an android, old spells) until they log in again. Tried in order, first match
     * wins: {@code sync()} (Witchery), {@code sync(EnumSet)} with every value of the enum (Matter Overdrive),
     * {@code setFullSync()} / {@code forceSync()} (Ars Magica: the next tick sends everything) and
     * {@code syncToClient(EntityPlayerMP)} (Ars Magica's voice vault). Mods without any of them sync on their own or
     * on the next login.
     */
    private void syncToClient(Object props, Object entity) {
        Class<?> c = props.getClass();
        try {
            for (var method : c.getMethods()) {
                if (method.getName().equals("sync") && !java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
                    Class<?>[] params = method.getParameterTypes();
                    if (params.length == 0) {
                        method.invoke(props);
                        return;
                    }
                    if (params.length == 1 && params[0] == java.util.EnumSet.class
                        && method.getGenericParameterTypes()[0] instanceof java.lang.reflect.ParameterizedType type
                        && type.getActualTypeArguments()[0] instanceof Class<?> element && element.isEnum()) {
                        method.invoke(props, enumSetOfAll(element));
                        return;
                    }
                }
            }
            for (String name : new String[]{"setFullSync", "forceSync"}) {
                var method = noArg(c, name);
                if (method != null) {
                    method.invoke(props);
                    return;
                }
            }
            for (var method : c.getMethods()) {
                if (method.getName().equals("syncToClient") && method.getParameterCount() == 1
                    && method.getParameterTypes()[0].isInstance(entity)) {
                    method.invoke(props, entity);
                    return;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // a failed visual sync never fails the swap: the data itself is already in place
        }
    }

    private static java.lang.reflect.Method noArg(Class<?> c, String name) {
        try {
            var method = c.getMethod(name);
            return java.lang.reflect.Modifier.isStatic(method.getModifiers()) ? null : method;
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static java.util.EnumSet<?> enumSetOfAll(Class<?> element) {
        return java.util.EnumSet.allOf((Class) element);
    }

    /**
     * Empties every inventory the mod exposes publicly: no-argument methods (Aether's {@code getAccessoryInventory})
     * and fields (Galacticraft's {@code extendedInventory}, Tinkers' {@code knapsack} and {@code armor}).
     */
    private void clearExposedInventories(Object props) throws Exception {
        Class<?> iinventory = Class.forName("net.minecraft.inventory.IInventory", false, nms.serverLoader());
        var wrap = Class.forName(nms.craftPackage() + ".inventory.CraftInventory").getConstructor(iinventory);
        for (Object inventory : exposedInventories(props, iinventory)) {
            ((org.bukkit.inventory.Inventory) wrap.newInstance(inventory)).clear();
        }
    }

    /**
     * Tells every exposed inventory that its contents changed, as the mod's own slots do when a player moves an item.
     * {@code loadNBTData} fills the arrays directly, so without this whatever a mod derives from the items stays as
     * the clearing left it: Tinkers' heart canisters ({@code ArmorExtended.markDirty} → {@code recalculateHealth})
     * would add no hearts until the player touched that inventory.
     */
    private void markExposedInventoriesChanged(Object props) throws Exception {
        Class<?> iinventory = Class.forName("net.minecraft.inventory.IInventory", false, nms.serverLoader());
        java.lang.reflect.Method markDirty;
        try {
            markDirty = iinventory.getMethod("func_70296_d");
        } catch (NoSuchMethodException e) {
            markDirty = iinventory.getMethod("markDirty");
        }
        for (Object inventory : exposedInventories(props, iinventory)) {
            try {
                markDirty.invoke(inventory);
            } catch (java.lang.reflect.InvocationTargetException e) {
                // a mod that cannot recompute right now (no player yet) does it on the next change
            }
        }
    }

    private static java.util.Set<Object> exposedInventories(Object props, Class<?> iinventory) throws Exception {
        var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object, Boolean>());
        if (iinventory.isInstance(props)) {
            seen.add(props); // the data itself is an inventory (Ars Magica's rift and voice vault)
        }
        for (var method : props.getClass().getMethods()) {
            if (method.getParameterCount() == 0 && iinventory.isAssignableFrom(method.getReturnType())
                && !java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
                seen.add(method.invoke(props));
            }
        }
        for (var field : props.getClass().getFields()) {
            if (iinventory.isAssignableFrom(field.getType()) && !java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                seen.add(field.get(props));
            }
        }
        seen.remove(null);
        return seen;
    }

    /** The data a brand-new player has for this id, built once per id from a Forge FakePlayer. */
    private Optional<String> template(World world, String id) {
        return templates.computeIfAbsent(id, key -> {
            try {
                ClassLoader loader = nms.serverLoader();
                Object worldServer = world.getClass().getMethod("getHandle").invoke(world);
                Class<?> profileClass = Class.forName("com.mojang.authlib.GameProfile", false, loader);
                Object profile = profileClass.getConstructor(UUID.class, String.class)
                    .newInstance(TEMPLATE_UUID, "[MirrorProgress]");
                Class<?> factory = Class.forName("net.minecraftforge.common.util.FakePlayerFactory", true, loader);
                var get = Stream.of(factory.getMethods())
                    .filter(m -> m.getName().equals("get") && m.getParameterCount() == 2
                        && m.getParameterTypes()[1] == profileClass)
                    .findFirst();
                if (get.isEmpty()) {
                    return Optional.empty();
                }
                Object fake = get.get().invoke(null, worldServer, profile);
                Object props = fake == null ? null : properties(fake, key);
                return props == null ? Optional.empty() : Optional.of(save(props));
            } catch (Exception | LinkageError e) {
                return Optional.empty();
            }
        });
    }

    private static String shorten(Object tag) {
        String text = String.valueOf(tag);
        return text.length() > 400 ? text.substring(0, 400) + "..." : text;
    }

    private static Exception rethrow(String what, Throwable t) {
        if (t instanceof Exception e) {
            return e;
        }
        if (t instanceof Error error && !(t instanceof LinkageError)) {
            throw error;
        }
        return new IllegalStateException(what + " falhou: " + t, t);
    }
}
