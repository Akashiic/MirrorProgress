package com.akashic.mirrorprogress.crafts;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Consumer;

/** Listens to a Forge event on one of Forge's buses without compiling against Forge. */
final class ForgeBus {

    private ForgeBus() {
    }

    /**
     * Registers {@code listener} for exactly {@code type} on {@code bus} (an {@code EventBus}) and returns what
     * unregisters it.
     */
    static AutoCloseable listen(ClassLoader loader, Object bus, Class<?> type, Consumer<Object> listener)
        throws ReflectiveOperationException {
        Class<?> listenerType = Class.forName("cpw.mods.fml.common.eventhandler.IEventListener", false, loader);
        Class<?> priorityType = Class.forName("cpw.mods.fml.common.eventhandler.EventPriority", false, loader);
        Object priority = priorityType.getField("HIGHEST").get(null);
        Field id = bus.getClass().getDeclaredField("busID");
        id.setAccessible(true);
        int busId = id.getInt(bus);
        // Forge's transformer gives every event a public no-argument constructor and its own listener list.
        Object listeners = type.getDeclaredMethod("getListenerList").invoke(type.getConstructor().newInstance());
        Object proxy = Proxy.newProxyInstance(loader, new Class<?>[]{listenerType}, (self, method, args) ->
            switch (method.getName()) {
                case "invoke" -> {
                    if (type.isInstance(args[0])) {
                        listener.accept(args[0]);
                    }
                    yield null;
                }
                case "hashCode" -> System.identityHashCode(self);
                case "equals" -> self == args[0];
                case "toString" -> "MirrorProgress: " + type.getName();
                default -> throw new UnsupportedOperationException(method.getName());
            });
        Method register = listeners.getClass().getMethod("register", int.class, priorityType, listenerType);
        Method unregister = listeners.getClass().getMethod("unregister", int.class, listenerType);
        register.invoke(listeners, busId, priority, proxy);
        return () -> unregister.invoke(listeners, busId, proxy);
    }
}
