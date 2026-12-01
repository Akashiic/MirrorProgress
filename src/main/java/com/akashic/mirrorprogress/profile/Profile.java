package com.akashic.mirrorprogress.profile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Everything one player owns in one group while they are somewhere else. Items are kept as opaque strings (the
 * Base64 of the item's full NBT, see {@code nms.Nms#encodeItem}), so a modded item comes back exactly as it left, and an
 * item whose mod was removed is never thrown away: it waits in {@link #orphans}.
 *
 * <p>A plain data carrier: the capture/apply logic lives in {@code state.PlayerStateIO}.
 */
public final class Profile {

    public static final int FORMAT = 1;

    public UUID player;
    public String playerName = "";
    public String group;
    public long savedAt;

    /** Which parts were captured; a part missing here is left untouched when the profile is applied. */
    public final Set<Part> parts = new LinkedHashSet<>();

    public final Map<Integer, String> inventory = new LinkedHashMap<>();
    public final Map<Integer, String> armor = new LinkedHashMap<>();
    public final Map<Integer, String> enderChest = new LinkedHashMap<>();
    /** Items rescued from the cursor and the crafting grid, or that did not fit: given back when there is room. */
    public final List<String> overflow = new ArrayList<>();
    /** Items the server cannot load right now (their mod is missing): kept forever, never applied. */
    public final List<String> orphans = new ArrayList<>();
    public int heldSlot;

    public int level;
    public float exp;
    public int totalExperience;

    public double health = 20;
    public int food = 20;
    public float saturation = 5;
    public float exhaustion;
    public int fireTicks;
    public int remainingAir = 300;

    /** {@code TYPE;amplifier;duration;ambient}. */
    public final List<String> effects = new ArrayList<>();

    /** {@code world;x;y;z}, or null for no bed. */
    public String bedSpawn;
    public String gameMode;
    public boolean allowFlight;
    public boolean flying;

    /** provider id → (key → Base64 NBT). */
    public final Map<String, Map<String, String>> mods = new LinkedHashMap<>();

    public Profile() {
    }

    public Profile(UUID player, String group) {
        this.player = player;
        this.group = group;
    }

    /** Number of items held (inventory, armor, ender chest, overflow), for logs and the status command. */
    public int itemCount() {
        return inventory.size() + armor.size() + enderChest.size() + overflow.size();
    }
}
