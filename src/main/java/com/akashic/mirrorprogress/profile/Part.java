package com.akashic.mirrorprogress.profile;

/** The pieces of a player's state that a group can keep to itself. The key is the name used in config.yml. */
public enum Part {
    INVENTORY("inventario", true),
    ENDER_CHEST("bau-do-fim", true),
    EXPERIENCE("experiencia", true),
    HEALTH_FOOD("vida-e-fome", true),
    EFFECTS("efeitos", true),
    BED("cama", true),
    GAME_MODE("modo-de-jogo", false),
    FLIGHT("voo", false),
    MODS("mods", true);

    private final String key;
    private final boolean defaultOn;

    Part(String key, boolean defaultOn) {
        this.key = key;
        this.defaultOn = defaultOn;
    }

    public String key() {
        return key;
    }

    public boolean defaultOn() {
        return defaultOn;
    }

    public static Part byKey(String key) {
        for (Part part : values()) {
            if (part.key.equals(key)) {
                return part;
            }
        }
        return null;
    }
}
