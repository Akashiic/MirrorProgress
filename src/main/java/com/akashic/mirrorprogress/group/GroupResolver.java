package com.akashic.mirrorprogress.group;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Says which group a world belongs to. Exact names win over globs; among globs the first group listed wins. A
 * world that matches nothing belongs to the default group, so a new world never escapes the system.
 * Pure Java (no Bukkit), cached per world name.
 */
public final class GroupResolver {

    private record Glob(Pattern pattern, WorldGroup group) {
    }

    private final Map<String, WorldGroup> groups;
    private final WorldGroup defaultGroup;
    private final Map<String, WorldGroup> exact = new LinkedHashMap<>();
    private final List<Glob> globs = new ArrayList<>();
    private final Map<String, WorldGroup> cache = new ConcurrentHashMap<>();
    private final List<String> warnings = new ArrayList<>();

    public GroupResolver(Collection<WorldGroup> groups, String defaultGroupId) {
        var byId = new LinkedHashMap<String, WorldGroup>();
        for (WorldGroup group : groups) {
            if (byId.put(group.id(), group) != null) {
                throw new IllegalArgumentException("grupo repetido: " + group.id());
            }
        }
        WorldGroup fallback = byId.get(defaultGroupId);
        if (fallback == null) {
            throw new IllegalArgumentException("o grupo-padrao '" + defaultGroupId + "' não está em 'grupos'");
        }
        this.groups = java.util.Collections.unmodifiableMap(byId);
        this.defaultGroup = fallback;
        for (WorldGroup group : byId.values()) {
            for (String pattern : group.patterns()) {
                String key = pattern.toLowerCase(Locale.ROOT);
                if (isGlob(key)) {
                    globs.add(new Glob(toRegex(key), group));
                    continue;
                }
                WorldGroup previous = exact.putIfAbsent(key, group);
                if (previous != null && previous != group) {
                    warnings.add("o mundo '%s' está em '%s' e em '%s'; vale '%s'"
                        .formatted(pattern, previous.id(), group.id(), previous.id()));
                }
            }
        }
    }

    public WorldGroup groupOf(String worldName) {
        return cache.computeIfAbsent(worldName.toLowerCase(Locale.ROOT), this::resolve);
    }

    private WorldGroup resolve(String world) {
        WorldGroup group = exact.get(world);
        if (group != null) {
            return group;
        }
        return globs.stream()
            .filter(glob -> glob.pattern().matcher(world).matches())
            .map(Glob::group)
            .findFirst()
            .orElse(defaultGroup);
    }

    /** The group with this id, or null. */
    public WorldGroup byId(String id) {
        return groups.get(id);
    }

    public Collection<WorldGroup> groups() {
        return groups.values();
    }

    public WorldGroup defaultGroup() {
        return defaultGroup;
    }

    /** Problems found in the configuration that did not stop it from loading. */
    public List<String> warnings() {
        return List.copyOf(warnings);
    }

    static boolean isGlob(String pattern) {
        return pattern.indexOf('*') >= 0 || pattern.indexOf('?') >= 0;
    }

    static Pattern toRegex(String glob) {
        var regex = new StringBuilder();
        for (char c : glob.toCharArray()) {
            switch (c) {
                case '*' -> regex.append(".*");
                case '?' -> regex.append('.');
                default -> regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return Pattern.compile(regex.toString());
    }
}
