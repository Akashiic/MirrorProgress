package com.akashic.mirrorprogress.mods;

import com.akashic.mirrorprogress.nms.Nms;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
    private final Method getExtendedProperties;
    private final Method saveNbt;
    private final Method loadNbt;
    private final Field propertiesMap;
    private final Map<String, String> templates = new HashMap<>();

    private ExtendedPropertiesProvider(Nms nms, List<String> ids, Method get, Method save, Method load, Field map) {
        this.nms = nms;
        this.ids = Collections.unmodifiableList(new ArrayList<>(ids));
        this.getExtendedProperties = get;
        this.saveNbt = save;
        this.loadNbt = load;
        this.propertiesMap = map;
    }

    /** The provider, or null when the server has no Forge. {@code ids} may be empty (diagnostics only). */
    public static ExtendedPropertiesProvider detect(Nms nms, List<String> ids) {
        try {
            ClassLoader loader = nms.serverLoader();
            Class<?> props = Class.forName("net.minecraftforge.common.IExtendedEntityProperties", false, loader);
            Class<?> compound = nms.newCompound().getClass();
            Method get = nms.entityClass().getMethod("getExtendedProperties", String.class);
            Method save = props.getMethod("saveNBTData", compound);
            Method load = props.getMethod("loadNBTData", compound);
            Field map = null;
            for (Class<?> c = nms.entityClass(); c != null && map == null; c = c.getSuperclass()) {
                try {
                    map = c.getDeclaredField("extendedProperties");
                    map.setAccessible(true);
                } catch (NoSuchFieldException ignored) {
                    // not on this class
                }
            }
            return new ExtendedPropertiesProvider(nms, ids, get, save, load, map);
        } catch (Exception | LinkageError e) {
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
    @SuppressWarnings("unchecked")
    public List<String> listIds(Player player) throws Exception {
        if (propertiesMap == null) {
            return Collections.emptyList();
        }
        Map<String, ?> map = (Map<String, ?>) propertiesMap.get(nms.handle(player));
        List<String> list = new ArrayList<>(map == null ? Collections.<String>emptySet() : map.keySet());
        Collections.sort(list);
        return list;
    }

    @Override
    public Map<String, String> capture(Player player) throws Exception {
        if (ids.isEmpty()) {
            return null;
        }
        Object handle = nms.handle(player);
        Map<String, String> data = new LinkedHashMap<>();
        for (String id : ids) {
            Object props = getExtendedProperties.invoke(handle, id);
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
            Object props = getExtendedProperties.invoke(handle, id);
            if (props == null) {
                continue;
            }
            String encoded = data != null && data.containsKey(id) ? data.get(id) : template(player.getWorld(), id);
            if (encoded == null) {
                throw new VerificationException("não há como zerar '" + id + "' para um grupo novo (o mod não cria"
                    + " esses dados num jogador novo); tire-o de mods.propriedades-estendidas");
            }
            load(props, id, encoded, verify);
        }
    }

    private String save(Object props) throws Exception {
        Object tag = nms.newCompound();
        saveNbt.invoke(props, tag);
        return nms.toBase64(tag);
    }

    private void load(Object props, String id, String encoded, boolean verify) throws Exception {
        Object tag = nms.fromBase64(encoded);
        loadNbt.invoke(props, tag);
        if (verify) {
            Object check = nms.newCompound();
            saveNbt.invoke(props, check);
            if (!check.equals(nms.fromBase64(encoded))) {
                throw new VerificationException("o mod de '" + id + "' não aceitou os dados por inteiro (salvou algo"
                    + " diferente do que recebeu); tire-o de mods.propriedades-estendidas");
            }
        }
    }

    /** The data a brand-new player has for this id, built once per id from a Forge FakePlayer. */
    private String template(World world, String id) throws Exception {
        if (templates.containsKey(id)) {
            return templates.get(id);
        }
        String result = null;
        try {
            Object worldServer = world.getClass().getMethod("getHandle").invoke(world);
            Class<?> profileClass = Class.forName("com.mojang.authlib.GameProfile", false, nms.serverLoader());
            Constructor<?> newProfile = profileClass.getConstructor(UUID.class, String.class);
            Object profile = newProfile.newInstance(TEMPLATE_UUID, "[MirrorProgress]");
            Class<?> factory = Class.forName("net.minecraftforge.common.util.FakePlayerFactory", true,
                nms.serverLoader());
            Method get = null;
            for (Method m : factory.getMethods()) {
                if (m.getName().equals("get") && m.getParameterTypes().length == 2
                    && m.getParameterTypes()[1] == profileClass) {
                    get = m;
                }
            }
            if (get != null) {
                Object fake = get.invoke(null, worldServer, profile);
                Object props = fake == null ? null : getExtendedProperties.invoke(fake, id);
                result = props == null ? null : save(props);
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            result = null;
        }
        templates.put(id, result);
        return result;
    }

    /**
     * Checks, on a real player, that the id can be swapped safely: loads the new-player defaults (verified) and puts
     * the player's own data back (verified). The player ends exactly as they started.
     *
     * @return null when safe, otherwise why not
     */
    public String dryRun(Player player, String id) throws Exception {
        Object props = getExtendedProperties.invoke(nms.handle(player), id);
        if (props == null) {
            return "o jogador não tem esse id";
        }
        String original = save(props);
        String template = template(player.getWorld(), id);
        if (template == null) {
            return "um jogador novo não tem esses dados (não há como zerar)";
        }
        String problem = null;
        try {
            load(props, id, template, true);
        } catch (VerificationException e) {
            problem = "não aceita os dados de um jogador novo por inteiro";
        } finally {
            try {
                load(props, id, original, true);
            } catch (VerificationException e) {
                problem = "não volta ao estado original por inteiro";
            }
        }
        return problem;
    }
}
