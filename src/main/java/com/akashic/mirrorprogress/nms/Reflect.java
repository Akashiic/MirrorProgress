package com.akashic.mirrorprogress.nms;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * Finds server-internal members without depending on one naming scheme. A hybrid server (Crucible, Thermos) runs
 * Minecraft with SRG names ({@code func_77955_b}), a development environment with MCP names ({@code writeToNBT});
 * both are tried, and when neither exists the member is found by its exact signature, as long as only one member
 * has it. Anything ambiguous fails loudly instead of guessing.
 *
 * <p>Members are returned as {@link MethodHandle}s adapted to an all-{@code Object} signature, so callers use
 * {@code invokeExact} (the JIT inlines it like a direct call) without knowing the server's classes at compile time.
 */
final class Reflect {

    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    private Reflect() {
    }

    static MethodHandle handle(Class<?> owner, boolean isStatic, Class<?> returns, Class<?>[] params, String... names)
        throws NmsException {
        return generic(method(owner, isStatic, returns, params, names));
    }

    static Method method(Class<?> owner, boolean isStatic, Class<?> returns, Class<?>[] params, String... names)
        throws NmsException {
        for (String name : names) {
            for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
                try {
                    Method m = c.getDeclaredMethod(name, params);
                    if (Modifier.isStatic(m.getModifiers()) == isStatic
                        && (returns == null || returns.isAssignableFrom(m.getReturnType()))) {
                        m.setAccessible(true);
                        return m;
                    }
                } catch (NoSuchMethodException ignored) {
                    // next class up / next name
                }
            }
        }
        List<Method> matches = List.of();
        for (Class<?> c = owner; c != null && matches.isEmpty(); c = c.getSuperclass()) {
            matches = Stream.of(c.getDeclaredMethods())
                .filter(m -> Modifier.isStatic(m.getModifiers()) == isStatic && !m.isSynthetic() && !m.isBridge())
                .filter(m -> Arrays.equals(m.getParameterTypes(), params))
                .filter(m -> returns == null || m.getReturnType() == returns)
                .toList();
        }
        if (matches.size() == 1) {
            Method m = matches.getFirst();
            m.setAccessible(true);
            return m;
        }
        throw new NmsException("%s#%s%s %s".formatted(owner.getName(), String.join("/", names), Arrays.toString(params),
            matches.isEmpty() ? "não existe" : "é ambíguo (" + matches.size() + " candidatos)"));
    }

    /** The method as a handle taking and returning {@code Object} (void methods return null). */
    static MethodHandle generic(Method method) throws NmsException {
        try {
            MethodHandle handle = LOOKUP.unreflect(method);
            return handle.asType(handle.type().generic());
        } catch (IllegalAccessException e) {
            throw new NmsException("sem acesso a " + method, e);
        }
    }

    static Method optionalMethod(Class<?> owner, String name, Class<?>... params) {
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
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

    static Field optionalField(Class<?> owner, String name) {
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                // next class up
            }
        }
        return null;
    }
}
