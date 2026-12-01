package com.akashic.mirrorprogress.nms;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Finds server-internal members without depending on one naming scheme. A hybrid server (Crucible, Thermos,
 * KCauldron) runs Minecraft with SRG names ({@code func_77955_b}), a development environment with MCP names
 * ({@code writeToNBT}); both are tried, and when neither exists the member is found by its exact signature, as long
 * as only one member has it. Anything ambiguous fails loudly instead of guessing.
 */
final class Reflect {

    private Reflect() {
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
        List<Method> matches = new ArrayList<>();
        for (Class<?> c = owner; c != null && matches.isEmpty(); c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers()) == isStatic && !m.isSynthetic() && !m.isBridge()
                    && Arrays.equals(m.getParameterTypes(), params)
                    && (returns == null || m.getReturnType() == returns)) {
                    matches.add(m);
                }
            }
        }
        if (matches.size() == 1) {
            Method m = matches.get(0);
            m.setAccessible(true);
            return m;
        }
        throw new NmsException(owner.getName() + "#" + String.join("/", names) + Arrays.toString(params)
            + (matches.isEmpty() ? " não existe" : " é ambíguo (" + matches.size() + " candidatos)"));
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

    static Class<?> optionalClass(ClassLoader loader, String name) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }
}
