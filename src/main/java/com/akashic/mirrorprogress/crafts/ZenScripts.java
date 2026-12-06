package com.akashic.mirrorprogress.crafts;

import java.io.Reader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * CraftTweaker (MineTweaker 3) reached by reflection: runs a group's {@code .zs} files with its own engine and
 * hands back the actions they applied, which are then taken out of CraftTweaker's own list so that its
 * {@code /mt reload} never touches a group's tables.
 */
final class ZenScripts {

    /** The actions a group's scripts may apply: crafting-table and furnace recipes, which have group copies. */
    private static final Set<String> SUPPORTED = Set.of("minetweaker.mc1710.furnace.MCFurnaceManager$AddRecipeAction",
        "minetweaker.mc1710.furnace.MCFurnaceManager$RemoveAction");
    private static final String CRAFTING_ACTIONS = "minetweaker.mc1710.recipes.MCRecipeManager$";

    /** What a group's run left: problems to report, in the operator's terms. */
    record Run(List<String> errors, List<String> undone) {
    }

    private final ClassLoader loader;
    private final Class<?> api;
    private final List<?> actions;
    private final Class<?> recipeManager;
    private final Field managerRecipes;
    private final List<?> transformerRecipes;
    private final Method applyQueued;
    private final List<List<?>> queues = new ArrayList<>();
    private final Object removeNoIngredients;
    private final Field removeNoIngredientsDone;
    private final Method makeEnvironment;
    private final Method compileScripts;
    private final Method extractClassName;
    private final Constructor<?> moduleConstructor;
    private final Method getMain;
    private final Method getEnvironment;
    private final Method canUndo;
    private final Method undo;
    private final Method describe;

    ZenScripts(ClassLoader loader) throws ReflectiveOperationException {
        this.loader = loader;
        api = load("minetweaker.MineTweakerAPI");
        Object tweaker = api.getField("tweaker").get(null);
        Field actionsField = tweaker.getClass().getDeclaredField("actions");
        actionsField.setAccessible(true);
        actions = (List<?>) actionsField.get(tweaker);
        recipeManager = load("minetweaker.mc1710.recipes.MCRecipeManager");
        managerRecipes = recipeManager.getField("recipes");
        transformerRecipes = (List<?>) recipeManager.getField("transformerRecipes").get(null);
        applyQueued = recipeManager.getMethod("applyAdditionsAndRemovals");
        for (String queue : new String[]{"recipesToAdd", "recipesToRemove", "recipesToUndo"}) {
            queues.add((List<?>) recipeManager.getField(queue).get(null));
        }
        removeNoIngredients = recipeManager.getField("actionRemoveRecipesNoIngredients").get(null);
        // One shared action holds what the server's "recipes.remove(output)" removed; /mt reload restores exactly that.
        removeNoIngredientsDone = removeNoIngredients.getClass().getDeclaredField("toRemove");
        removeNoIngredientsDone.setAccessible(true);
        makeEnvironment = load("minetweaker.runtime.GlobalRegistry").getMethod("makeGlobalEnvironment", Map.class);
        Class<?> module = load("stanhebben.zenscript.ZenModule");
        compileScripts = findStatic(module, "compileScripts", 4);
        extractClassName = module.getMethod("extractClassName", String.class);
        moduleConstructor = module.getConstructor(Map.class, ClassLoader.class);
        getMain = module.getMethod("getMain");
        getEnvironment = load("stanhebben.zenscript.compiler.IEnvironmentGlobal").getMethod("getEnvironment");
        Class<?> action = load("minetweaker.IUndoableAction");
        canUndo = action.getMethod("canUndo");
        undo = action.getMethod("undo");
        describe = action.getMethod("describe");
    }

    /** Whether CraftTweaker has finished loading the server's own scripts. */
    boolean serverLoaded() throws ReflectiveOperationException {
        return api.getField("server").get(null) != null;
    }

    /** Calls {@code run} after every CraftTweaker reload (the server's start included); returns what stops it. */
    AutoCloseable onPostReload(Runnable run) throws ReflectiveOperationException {
        Class<?> handler = load("minetweaker.util.IEventHandler");
        Object proxy = Proxy.newProxyInstance(loader, new Class<?>[]{handler}, (self, method, args) ->
            switch (method.getName()) {
                case "handle" -> {
                    run.run();
                    yield null;
                }
                case "hashCode" -> System.identityHashCode(self);
                case "equals" -> self == args[0];
                case "toString" -> "MirrorProgress: crafts por grupo";
                default -> throw new UnsupportedOperationException(method.getName());
            });
        Object handle = load("minetweaker.MineTweakerImplementationAPI").getMethod("onPostReload", handler)
            .invoke(null, proxy);
        Method close = java.io.Closeable.class.getMethod("close"); // the handle's class is private
        return () -> close.invoke(handle);
    }

    /**
     * Runs the scripts while the registries point at {@code tables} (see {@code use}); afterwards the registries
     * point back at the server's own tables, CraftTweaker's queues and lists are as they were, and every action
     * that has no group copy has been undone.
     */
    Run run(String group, List<Path> files, VanillaRecipes vanilla, VanillaRecipes.Tables tables,
            VanillaRecipes.Tables server) throws Throwable {
        for (List<?> queue : queues) {
            if (!queue.isEmpty()) {
                throw new IllegalStateException("o CraftTweaker ainda está aplicando receitas; tente após /mt reload");
            }
        }
        List<String> errors = new ArrayList<>();
        List<String> undone = new ArrayList<>();
        Object serverRecipes = managerRecipes.get(null);
        Object serverRemoved = removeNoIngredientsDone.get(removeNoIngredients);
        List<Object> transformers = new ArrayList<>(transformerRecipes);
        int mark = actions.size();
        try {
            managerRecipes.set(null, tables.crafting());
            vanilla.use(tables);
            execute(group, files, errors);
            applyQueued.invoke(null);
        } finally {
            managerRecipes.set(null, serverRecipes);
            vanilla.use(server);
            List<Object> applied = new ArrayList<>(actions.subList(mark, actions.size()));
            actions.subList(mark, actions.size()).clear();
            for (int i = applied.size() - 1; i >= 0; i--) {
                Object action = applied.get(i);
                String name = action.getClass().getName();
                if (name.startsWith(CRAFTING_ACTIONS) || (tables.smelting() != null && SUPPORTED.contains(name))) {
                    continue;
                }
                String what = String.valueOf(describe.invoke(action));
                if ((Boolean) canUndo.invoke(action)) {
                    undo.invoke(action);
                    undone.add(what);
                } else {
                    errors.add("não suportado e impossível de desfazer (reinicie sem este script): " + what);
                }
            }
            if (transformerRecipes.size() != transformers.size()) {
                errors.add("transformações de ingredientes (.reuse(), .giveBack()...) não valem nos crafts por grupo");
            }
            @SuppressWarnings("unchecked")
            List<Object> restore = (List<Object>) transformerRecipes;
            restore.clear();
            restore.addAll(transformers);
            for (List<?> queue : queues) {
                queue.clear();
            }
            removeNoIngredients.getClass().getMethod("clearOutputs").invoke(removeNoIngredients);
            removeNoIngredientsDone.set(removeNoIngredients, serverRemoved);
        }
        return new Run(errors, undone);
    }

    private void execute(String group, List<Path> files, List<String> errors) throws Throwable {
        Map<String, byte[]> classes = new HashMap<>();
        Object environment = makeEnvironment.invoke(null, classes);
        // The environment's own class is private: reach its methods through the public interface.
        Object compileEnvironment = getEnvironment.invoke(environment);
        Class<?> tokenerType = load("stanhebben.zenscript.ZenTokener");
        Class<?> parsedType = load("stanhebben.zenscript.ZenParsedFile");
        Constructor<?> tokener = constructor(tokenerType, Reader.class, 4);
        Constructor<?> parsed = constructor(parsedType, String.class, 4);
        List<Object> parsedFiles = new ArrayList<>();
        for (Path file : files) {
            // A name of its own per group keeps the generated classes apart from the server's scripts.
            String name = "mirrorprogress_" + group + "_" + file.getFileName();
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Object tokens = tokener.newInstance(reader, compileEnvironment, name, false);
                parsedFiles.add(parsed.newInstance(name, extractClassName.invoke(null, name), tokens, environment));
            } catch (InvocationTargetException e) {
                errors.add(file.getFileName() + ": " + explain(e.getCause()));
            }
        }
        if (parsedFiles.isEmpty()) {
            return;
        }
        try {
            compileScripts.invoke(null, "mirrorprogress_" + group, parsedFiles, environment, false);
            Object module = moduleConstructor.newInstance(classes, api.getClassLoader());
            ((Runnable) getMain.invoke(module)).run();
        } catch (InvocationTargetException e) {
            errors.add(explain(e.getCause()));
        } catch (RuntimeException | LinkageError e) {
            errors.add(explain(e));
        }
    }

    /** A ZenScript parse error as file:line + explanation, anything else as its message. */
    private static String explain(Throwable error) {
        try {
            Object line = error.getClass().getMethod("getLine").invoke(error);
            Object explanation = error.getClass().getMethod("getExplanation").invoke(error);
            return "linha " + line + ": " + explanation;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return error.getClass().getSimpleName() + (error.getMessage() == null ? "" : ": " + error.getMessage());
        }
    }

    private Class<?> load(String name) throws ClassNotFoundException {
        return Class.forName(name, true, loader);
    }

    private static Method findStatic(Class<?> owner, String name, int params) throws NoSuchMethodException {
        for (Method m : owner.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == params && java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                return m;
            }
        }
        throw new NoSuchMethodException(owner.getName() + "#" + name);
    }

    private static Constructor<?> constructor(Class<?> owner, Class<?> first, int params) throws NoSuchMethodException {
        for (Constructor<?> c : owner.getConstructors()) {
            if (c.getParameterCount() == params && c.getParameterTypes()[0] == first) {
                return c;
            }
        }
        throw new NoSuchMethodException(owner.getName() + "(" + first.getSimpleName() + ", ...)");
    }
}
