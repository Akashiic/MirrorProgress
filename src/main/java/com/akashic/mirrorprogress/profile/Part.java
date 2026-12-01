package com.akashic.mirrorprogress.profile;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The pieces of a player's state that a group can keep to itself. The key is the name used in config.yml.
 *
 * <p>A class with constants rather than an enum on purpose: javac 21 writes a MethodParameters attribute into every
 * enum (for {@code valueOf}), and the plugin remapper of older hybrids (KCauldron, Thermos) cannot read it, so the
 * whole plugin would fail to load there. {@code BytecodeCompatibilityTest} keeps it that way.
 */
public final class Part {

    public static final Part INVENTORY = new Part("inventario", true);
    public static final Part ENDER_CHEST = new Part("bau-do-fim", true);
    public static final Part EXPERIENCE = new Part("experiencia", true);
    public static final Part HEALTH_FOOD = new Part("vida-e-fome", true);
    public static final Part EFFECTS = new Part("efeitos", true);
    public static final Part BED = new Part("cama", true);
    public static final Part GAME_MODE = new Part("modo-de-jogo", false);
    public static final Part FLIGHT = new Part("voo", false);
    public static final Part MODS = new Part("mods", true);

    private static final List<Part> VALUES = Collections.unmodifiableList(Arrays.asList(
        INVENTORY, ENDER_CHEST, EXPERIENCE, HEALTH_FOOD, EFFECTS, BED, GAME_MODE, FLIGHT, MODS));

    private final String key;
    private final boolean defaultOn;

    private Part(String key, boolean defaultOn) {
        this.key = key;
        this.defaultOn = defaultOn;
    }

    public static List<Part> values() {
        return VALUES;
    }

    public String key() {
        return key;
    }

    public boolean defaultOn() {
        return defaultOn;
    }

    public static Part byKey(String key) {
        for (Part part : VALUES) {
            if (part.key.equals(key)) {
                return part;
            }
        }
        return null;
    }

    @Override
    public String toString() {
        return key;
    }
}
