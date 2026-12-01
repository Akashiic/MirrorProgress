package com.akashic.mirrorprogress.group;

import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A set of worlds that share one progress (inventory, experience, life...). The id names the folder the profiles
 * live in, so it is restricted to {@code [a-z0-9_-]}; the display name is what players read.
 */
public final class WorldGroup {

    private static final Pattern VALID_ID = Pattern.compile("[a-z0-9_-]{1,32}");

    private final String id;
    private final String displayName;
    private final List<String> patterns;

    public WorldGroup(String id, String displayName, List<String> patterns) {
        if (!isValidId(id)) {
            throw new IllegalArgumentException("id de grupo inválido: '" + id + "' (use letras minúsculas, números, _ ou -)");
        }
        this.id = id;
        this.displayName = displayName == null || displayName.isEmpty() ? id : displayName;
        this.patterns = Collections.unmodifiableList(patterns);
    }

    public static boolean isValidId(String id) {
        return id != null && VALID_ID.matcher(id).matches();
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    /** World names or globs ({@code *} and {@code ?}), compared ignoring case. */
    public List<String> patterns() {
        return patterns;
    }

    @Override
    public String toString() {
        return id;
    }
}
