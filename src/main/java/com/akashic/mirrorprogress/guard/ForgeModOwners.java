package com.akashic.mirrorprogress.guard;

import com.akashic.mirrorprogress.config.ModWhitelist;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandMap;
import org.bukkit.entity.Entity;

/** Resolves ownership from Forge's registrations and the classes it loaded, without guessing package prefixes. */
final class ForgeModOwners {
    static final Set<String> SYSTEM_MODS = Set.of("minecraft", "forge", "fml", "mcp", "crucible");

    private final Method getModId;
    private final Method getCommandName;
    private final CommandMap commands;
    private final Class<?> modCommand;
    private final Method entityHandle;
    private final Object entityRegistry;
    private final Method lookupEntity;
    private final Method entityContainer;
    private final Map<Path, Set<String>> sources;
    private final Set<String> loaded;
    private final ClassValue<Set<String>> classOwners = new ClassValue<>() {
        @Override
        protected Set<String> computeValue(Class<?> type) {
            var domain = type.getProtectionDomain();
            var source = domain == null ? null : domain.getCodeSource();
            Path file = source == null ? null : fileOf(source.getLocation());
            return file == null ? Set.of() : sources.getOrDefault(file, Set.of());
        }
    };

    ForgeModOwners(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> container = Class.forName("cpw.mods.fml.common.ModContainer", false, loader);
        getModId = container.getMethod("getModId");
        Method getSource = container.getMethod("getSource");
        Class<?> forgeLoader = Class.forName("cpw.mods.fml.common.Loader", false, loader);
        Object instance = forgeLoader.getMethod("instance").invoke(null);
        Map<Path, Set<String>> files = new HashMap<>();
        Set<String> modIds = new HashSet<>(SYSTEM_MODS);
        for (Object mod : (Iterable<?>) forgeLoader.getMethod("getActiveModList").invoke(instance)) {
            String id = modId(mod);
            if (id == null) {
                continue;
            }
            modIds.add(id);
            if (!SYSTEM_MODS.contains(id) && getSource.invoke(mod) instanceof File source) {
                files.computeIfAbsent(canonical(source.toPath()), ignored -> new TreeSet<>()).add(id);
            }
        }
        files.replaceAll((path, ids) -> Set.copyOf(ids));
        sources = Map.copyOf(files);
        loaded = Set.copyOf(modIds);

        Class<?> server = Bukkit.getServer().getClass();
        String craft = server.getPackageName();
        commands = (CommandMap) server.getMethod("getCraftCommandMap").invoke(Bukkit.getServer());
        modCommand = Class.forName(craft + ".command.ModCustomCommand", false, loader);
        Class<?> command = Class.forName("net.minecraft.command.ICommand", false, loader);
        getCommandName = commandName(command);

        entityHandle = Class.forName(craft + ".entity.CraftEntity", false, loader).getMethod("getHandle");
        Class<?> registry = Class.forName("cpw.mods.fml.common.registry.EntityRegistry", false, loader);
        entityRegistry = registry.getMethod("instance").invoke(null);
        lookupEntity = registry.getMethod("lookupModSpawn", Class.class, boolean.class);
        entityContainer = lookupEntity.getReturnType().getMethod("getContainer");
    }

    String modId(Object container) throws ReflectiveOperationException {
        if (container == null || !(getModId.invoke(container) instanceof String id)) {
            return null;
        }
        String normalized = ModWhitelist.normalize(id);
        return ModWhitelist.isModId(normalized) ? normalized : null;
    }

    Set<String> loaded() {
        return loaded;
    }

    /** The mods whose jar holds this class (empty when unknown). */
    Set<String> ofClass(Class<?> type) {
        return classOwners.get(type);
    }

    Set<String> command(Object command) throws ReflectiveOperationException {
        Set<String> owners = classOwners.get(command.getClass());
        if (owners.size() < 2) {
            return owners;
        }
        // Several Forge mod IDs can share one jar, for example the BuildCraft modules.
        String name = (String) getCommandName.invoke(command);
        Set<String> registered = new TreeSet<>();
        for (String id : owners) {
            if (modCommand.isInstance(commands.getCommand(id + ":" + name))) {
                registered.add(id);
            }
        }
        return registered.isEmpty() ? owners : registered;
    }

    Set<String> entity(Entity bukkit) throws ReflectiveOperationException {
        Object entity = entityHandle.invoke(bukkit);
        Object registration = lookupEntity.invoke(entityRegistry, entity.getClass(), true);
        if (registration != null) {
            String id = modId(entityContainer.invoke(registration));
            if (id != null && !SYSTEM_MODS.contains(id)) {
                return Set.of(id);
            }
        }
        return classOwners.get(entity.getClass());
    }

    private static Method commandName(Class<?> command) throws NoSuchMethodException {
        try {
            return command.getMethod("func_71517_b");
        } catch (NoSuchMethodException ignored) {
            return command.getMethod("getCommandName");
        }
    }

    private static Path fileOf(URL url) {
        try {
            URL file = "jar".equals(url.getProtocol())
                ? ((JarURLConnection) url.openConnection()).getJarFileURL() : url;
            return "file".equals(file.getProtocol()) ? canonical(Path.of(file.toURI())) : null;
        } catch (IOException | URISyntaxException | IllegalArgumentException e) {
            return null;
        }
    }

    private static Path canonical(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path.toAbsolutePath().normalize();
        }
    }
}
