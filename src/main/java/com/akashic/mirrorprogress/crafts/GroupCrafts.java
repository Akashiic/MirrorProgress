package com.akashic.mirrorprogress.crafts;

import com.akashic.mirrorprogress.MirrorProgressPlugin;
import com.akashic.mirrorprogress.group.WorldGroup;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareItemCraftEvent;

/**
 * Crafts per group of worlds: the CraftTweaker scripts in {@code crafts/<grupo>/} are run over a copy of the
 * server's crafting and furnace recipes after every CraftTweaker load, and that copy replaces the server's recipes
 * in the worlds of the group: while the server ticks those worlds (furnaces, auto-crafters) and in the crafting grid
 * of the players who are there. Worlds without a folder keep the recipes of the server's own {@code scripts/}.
 */
public final class GroupCrafts implements Listener {

    public static final String FOLDER = "crafts";

    /** One group's recipes and how they differ from the server's. */
    /** {@code craftingRecipes}: the recipes of {@code tables.crafting()}, by identity. */
    public record Overlay(String group, List<String> files, VanillaRecipes.Tables tables, int craftingAdded,
                          int craftingRemoved, int smeltingAdded, int smeltingRemoved, List<String> problems,
                          Map<String, String> sources, Set<Object> craftingRecipes) {
    }

    private final MirrorProgressPlugin plugin;
    private VanillaRecipes vanilla;
    private ZenScripts zen;
    private final List<AutoCloseable> hooks = new ArrayList<>();
    private Map<String, Overlay> overlays = Map.of();
    private final Map<Object, String> groupOfWorld = new java.util.WeakHashMap<>(); // Worlds use identity equality.
    private final Map<Class<?>, Method> bukkitWorld = new HashMap<>();
    private VanillaRecipes.Tables server;
    private boolean swapped;
    private String unavailable;
    private String furnaceUnavailable;
    private ClientLayers layers;
    private String layersUnavailable;
    private boolean reportedFailure;
    private boolean computing;

    public GroupCrafts(MirrorProgressPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        Path folder = folder();
        try {
            writeExampleOnce(folder);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Não foi possível criar a pasta " + FOLDER + "/.", e);
        }
        ClassLoader loader = plugin.getServer().getClass().getClassLoader();
        try {
            Class.forName("minetweaker.MineTweakerAPI", false, loader);
        } catch (ClassNotFoundException e) {
            unavailable = "o CraftTweaker não está no servidor";
            if (!groupFolders(folder).isEmpty()) {
                plugin.getLogger().warning(FOLDER + "/: há crafts por grupo, mas " + unavailable + ".");
            }
            return;
        }
        try {
            vanilla = new VanillaRecipes();
            if (vanilla.furnaceProblem() != null) {
                furnaceUnavailable = "fornalha por grupo desligada: " + vanilla.furnaceProblem();
                plugin.getLogger().warning("Crafts por grupo: " + furnaceUnavailable + ". A bancada continua por grupo.");
            }
            zen = new ZenScripts(loader);
            Object fml = Class.forName("cpw.mods.fml.common.FMLCommonHandler", true, loader).getMethod("instance").invoke(null);
            Object bus = fml.getClass().getMethod("bus").invoke(fml);
            Class<?> worldTick = Class.forName("cpw.mods.fml.common.gameevent.TickEvent$WorldTickEvent", true, loader);
            Class<?> serverTick = Class.forName("cpw.mods.fml.common.gameevent.TickEvent$ServerTickEvent", true, loader);
            Field phase = worldTick.getField("phase");
            Field world = worldTick.getField("world");
            hooks.add(ForgeBus.listen(loader, bus, worldTick, event -> onWorldTick(event, phase, world)));
            hooks.add(ForgeBus.listen(loader, bus, serverTick, event -> restoreServer()));
            hooks.add(zen.onPostReload(this::rebuild));
            plugin.getServer().getPluginManager().registerEvents(this, plugin);
            try {
                layers = new ClientLayers(plugin, loader, this::layerOf,
                    group -> overlays.containsKey(group) ? overlays.get(group).sources() : Map.of());
                plugin.getServer().getPluginManager().registerEvents(layers, plugin);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                layersUnavailable = "este CraftTweaker não recebe camadas de scripts (atualize o fork para o NEI"
                    + " mostrar os crafts dos grupos)";
                plugin.getLogger().info("Crafts por grupo: " + layersUnavailable + ".");
            }
            if (zen.serverLoaded()) {
                rebuild();
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            unavailable = "integração com o CraftTweaker indisponível (" + e + ")";
            plugin.getLogger().log(Level.WARNING, "Crafts por grupo desligados: " + unavailable, e);
            stop();
            vanilla = null;
            zen = null;
        }
    }

    public void stop() {
        for (int i = hooks.size() - 1; i >= 0; i--) {
            try {
                hooks.get(i).close();
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Não foi possível desconectar os crafts por grupo.", e);
            }
        }
        hooks.clear();
        restoreServer();
        overlays = Map.of();
    }

    /** /mp recarregar: reads every group's scripts again (the server's own are CraftTweaker's: /mt reload). */
    public void reload() {
        try {
            if (zen != null && zen.serverLoaded()) {
                rebuild();
            }
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().log(Level.WARNING, "Não foi possível recarregar os crafts por grupo.", e);
        }
    }

    public Map<String, Overlay> overlays() {
        return overlays;
    }

    /** The group whose crafts apply where the player is, or "" for none. */
    private String layerOf(org.bukkit.entity.Player player) {
        var settings = plugin.settings();
        WorldGroup group = settings == null ? null : settings.groups.groupOf(player.getWorld().getName());
        return group != null && overlays.containsKey(group.id()) ? group.id() : "";
    }

    /** Why the clients' NEI cannot follow the groups' crafts, or null. */
    public String layersUnavailable() {
        return layersUnavailable;
    }

    /** Why furnace recipes are not per group on this server, or null. */
    public String furnaceUnavailable() {
        return furnaceUnavailable;
    }

    /** Whether {@code crafts/} has scripts for any group. */
    public boolean hasGroupFolders() {
        return !groupFolders(folder()).isEmpty();
    }

    /** Why the feature is off, or null. */
    public String unavailable() {
        return unavailable;
    }

    // ----------------------------------------------------------------------------------------------------------
    // Building

    private void rebuild() {
        if (vanilla == null || zen == null) {
            return;
        }
        try {
            restoreServer();
            VanillaRecipes.Tables current = vanilla.current();
            Map<String, Overlay> built = new LinkedHashMap<>();
            var settings = plugin.settings();
            for (var entry : groupFolders(folder()).entrySet()) {
                WorldGroup group = settings == null ? null : settings.groups.byId(entry.getKey());
                if (group == null) {
                    plugin.getLogger().warning(FOLDER + "/" + entry.getKey() + ": não existe um grupo com esse nome no"
                        + " config.yml (renomeie a pasta ou crie o grupo).");
                    continue;
                }
                built.put(group.id(), build(group.id(), entry.getValue(), current));
            }
            overlays = Collections.unmodifiableMap(built);
            groupOfWorld.clear();
            if (layers != null) {
                layers.resendAll();
            }
        } catch (Throwable e) {
            overlays = Map.of();
            plugin.getLogger().log(Level.SEVERE, "Crafts por grupo: falha ao montar as receitas; os mundos usam as do"
                + " servidor.", e);
        }
    }

    private Overlay build(String group, List<Path> files, VanillaRecipes.Tables current) throws Throwable {
        boolean furnace = current.smelting() != null;
        var tables = new VanillaRecipes.Tables(new ArrayList<>(current.crafting()),
            furnace ? new HashMap<>(current.smelting()) : null, furnace ? new HashMap<>(current.experience()) : null);
        ZenScripts.Run run = zen.run(group, files, vanilla, tables, current);
        List<String> problems = new ArrayList<>(run.errors());
        String kept = furnace ? "só bancada e fornalha valem por grupo" : "só bancada vale por grupo neste servidor";
        run.undone().forEach(action -> problems.add(kept + "; desfeito: " + action));
        Set<Object> serverCrafting = identity(current.crafting());
        Set<Object> groupCrafting = identity(tables.crafting());
        int craftingAdded = (int) tables.crafting().stream().filter(r -> !serverCrafting.contains(r)).count();
        int craftingRemoved = (int) current.crafting().stream().filter(r -> !groupCrafting.contains(r)).count();
        int smeltingAdded = 0;
        int smeltingRemoved = 0;
        if (furnace) {
            for (var entry : tables.smelting().entrySet()) {
                if (current.smelting().get(entry.getKey()) != entry.getValue()) {
                    smeltingAdded++;
                }
            }
            for (Object key : current.smelting().keySet()) {
                if (!tables.smelting().containsKey(key)) {
                    smeltingRemoved++;
                }
            }
        }
        List<String> names = files.stream().map(file -> file.getFileName().toString()).toList();
        Map<String, String> sources = new LinkedHashMap<>();
        for (Path file : files) {
            sources.put(group + "_" + file.getFileName(), Files.readString(file, java.nio.charset.StandardCharsets.UTF_8));
        }
        var overlay = new Overlay(group, names, tables, craftingAdded, craftingRemoved, smeltingAdded, smeltingRemoved,
            List.copyOf(problems), Collections.unmodifiableMap(sources), Collections.unmodifiableSet(groupCrafting));
        plugin.getLogger().info("Crafts de " + group + ": " + String.join(", ", names) + " · bancada +" + craftingAdded
            + " −" + craftingRemoved + " · fornalha +" + smeltingAdded + " −" + smeltingRemoved);
        for (String problem : problems) {
            plugin.getLogger().warning("Crafts de " + group + ": " + problem);
        }
        return overlay;
    }

    private static Set<Object> identity(List<Object> items) {
        Set<Object> set = Collections.newSetFromMap(new IdentityHashMap<>());
        set.addAll(items);
        return set;
    }

    // ----------------------------------------------------------------------------------------------------------
    // Using

    /** Before a world ticks, its group's recipes take the server's place; after it, the server's come back. */
    private void onWorldTick(Object event, Field phase, Field world) {
        try {
            if (!"START".equals(String.valueOf(phase.get(event)))) {
                restoreServer();
                return;
            }
            Overlay overlay = overlayOf(world.get(event));
            if (overlay == null) {
                restoreServer();
                return;
            }
            if (!swapped) {
                server = vanilla.current();
            }
            vanilla.use(overlay.tables());
            swapped = true;
        } catch (Throwable e) {
            reportOnce(e);
            restoreServer();
        }
    }

    private void restoreServer() {
        if (swapped && server != null) {
            try {
                vanilla.use(server);
            } catch (Throwable e) {
                reportOnce(e);
            }
        }
        swapped = false;
    }

    private Overlay overlayOf(Object nmsWorld) throws ReflectiveOperationException {
        if (overlays.isEmpty()) {
            return null;
        }
        // Only the main thread ticks worlds; the cache is cleared whenever the groups or the crafts change.
        String group = groupOfWorld.get(nmsWorld);
        if (group == null) {
            World world = bukkitWorld(nmsWorld);
            var settings = plugin.settings();
            WorldGroup resolved = world == null || settings == null ? null : settings.groups.groupOf(world.getName());
            group = resolved == null ? "" : resolved.id();
            groupOfWorld.put(nmsWorld, group);
        }
        return overlays.get(group);
    }

    private World bukkitWorld(Object nmsWorld) throws ReflectiveOperationException {
        Method method = bukkitWorld.get(nmsWorld.getClass());
        if (method == null) {
            for (Class<?> c = nmsWorld.getClass(); c != null && method == null; c = c.getSuperclass()) {
                for (Method candidate : c.getDeclaredMethods()) {
                    if (candidate.getName().equals("getWorld") && candidate.getParameterCount() == 0
                        && World.class.isAssignableFrom(candidate.getReturnType())) {
                        candidate.setAccessible(true);
                        method = candidate;
                        break;
                    }
                }
            }
            if (method == null) {
                throw new NoSuchMethodException(nmsWorld.getClass().getName() + "#getWorld");
            }
            bukkitWorld.put(nmsWorld.getClass(), method);
        }
        return (World) method.invoke(nmsWorld);
    }

    /** The crafting grid of a player in a group with crafts shows that group's result, or nothing. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        var settings = plugin.settings();
        // The server fires this event from inside findMatchingRecipe, so the group's own lookup fires it again.
        if (computing || overlays.isEmpty() || settings == null) {
            return;
        }
        World world = event.getView().getPlayer().getWorld();
        WorldGroup group = settings.groups.groupOf(world.getName());
        Overlay overlay = group == null ? null : overlays.get(group.id());
        if (overlay == null) {
            return;
        }
        try {
            Object matrix = event.getInventory().getClass().getMethod("getInventory").invoke(event.getInventory());
            if (vanilla.knowsMatchedRecipe()
                && keepsServerResult(event.isRepair(), vanilla.matchedRecipe(matrix), overlay.craftingRecipes())) {
                return;
            }
            computing = true;
            event.getInventory().setResult(vanilla.craft(overlay.tables(), matrix, world));
        } catch (Throwable e) {
            // Never fall back to the server's recipe in a world whose crafts differ.
            event.getInventory().setResult(null);
            reportOnce(e);
        } finally {
            computing = false;
        }
    }

    /**
     * Whether the result the server already computed is the group's result too. The server's lookup ran from the
     * crafting table itself; when the recipe it matched is also in the group (same object, and a group's scripts
     * only remove recipes or append new ones), the group's lookup would pick that same recipe. Looking it up again
     * from here would break recipes that check who calls them: Extra Utilities' unstable ingot only comes out when
     * {@code ContainerWorkbench} is on the stack, so from a plugin it gives nothing. Only a recipe the group removed,
     * no match at all (the group may add one) or a repair is looked up again.
     */
    static boolean keepsServerResult(boolean repair, Object matchedRecipe, Set<Object> groupRecipes) {
        return !repair && matchedRecipe != null && groupRecipes.contains(matchedRecipe);
    }

    private void reportOnce(Throwable e) {
        if (!reportedFailure) {
            reportedFailure = true;
            plugin.getLogger().log(Level.WARNING, "Crafts por grupo: falha ao aplicar as receitas de um grupo.", e);
        }
    }

    // ----------------------------------------------------------------------------------------------------------
    // Files

    private Path folder() {
        return plugin.getDataFolder().toPath().resolve(FOLDER);
    }

    /** Group folder name → its .zs files, in name order. Folders starting with "_" or "." are ignored. */
    static Map<String, List<Path>> groupFolders(Path folder) {
        Map<String, List<Path>> result = new LinkedHashMap<>();
        if (!Files.isDirectory(folder)) {
            return result;
        }
        List<Path> groups = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, Files::isDirectory)) {
            stream.forEach(groups::add);
        } catch (IOException e) {
            return result;
        }
        groups.sort(null);
        for (Path group : groups) {
            String name = group.getFileName().toString();
            if (name.startsWith("_") || name.startsWith(".")) {
                continue;
            }
            List<Path> scripts = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(group, "*.zs")) {
                stream.forEach(scripts::add);
            } catch (IOException e) {
                continue;
            }
            scripts.sort(null);
            if (!scripts.isEmpty()) {
                result.put(name, List.copyOf(scripts));
            }
        }
        return result;
    }

    private void writeExampleOnce(Path folder) throws IOException {
        if (Files.exists(folder)) {
            return;
        }
        Path example = folder.resolve("_exemplo");
        Files.createDirectories(example);
        for (String name : List.of("LEIA-ME.txt", "_exemplo/skyblock.zs")) {
            try (var in = plugin.getResource(FOLDER + "/" + name)) {
                if (in != null) {
                    Files.write(folder.resolve(name), in.readAllBytes());
                }
            }
        }
    }
}
