package com.akashic.mirrorprogress.group;

import java.util.List;
import java.util.regex.Pattern;

/**
 * A set of worlds that share one progress (inventory, experience, life...). The id names the folder the profiles
 * live in, so it is restricted to {@code [a-z0-9_-]}; the display name is what players read. Patterns are world
 * names or globs ({@code *} and {@code ?}), compared ignoring case.
 */
public record WorldGroup(String id, String displayName, List<String> patterns) {

    private static final Pattern VALID_ID = Pattern.compile("[a-z0-9_-]{1,32}");

    public WorldGroup {
        if (!isValidId(id)) {
            throw new IllegalArgumentException("id de grupo inválido: '" + id + "' (use letras minúsculas, números, _ ou -)");
        }
        displayName = displayName == null || displayName.isEmpty() ? id : displayName;
        patterns = List.copyOf(patterns);
    }

    public static boolean isValidId(String id) {
        return id != null && VALID_ID.matcher(id).matches();
    }

    @Override
    public String toString() {
        return id;
    }
}
