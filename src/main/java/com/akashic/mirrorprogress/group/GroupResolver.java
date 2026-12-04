package com.akashic.mirrorprogress.group;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Says which group a world belongs to. An exact name always wins; among globs the most specific one wins (the one
 * with more fixed characters: {@code ilhas_*} beats {@code *}), so the default group can simply list {@code "*"} and
 * every other group names its worlds. A world that matches nothing belongs to the default group, so a new world never
 * escapes the system.
 * With no default configured, a world that matches nothing has no group. Pure Java (no Bukkit), cached per world name.
 */
public final class GroupResolver {

    private record Glob(Pattern pattern, WorldGroup group, int specificity) {
    }

    private final Map<String, WorldGroup> groups;
    private final WorldGroup defaultGroup;
    private final Map<String, WorldGroup> exact = new LinkedHashMap<>();
    private final List<Glob> globs = new ArrayList<>();
    private final Map<String, Optional<WorldGroup>> cache = new ConcurrentHashMap<>();
    private final List<String> warnings = new ArrayList<>();

    public GroupResolver(Collection<WorldGroup> groups) {
        this(groups, null);
    }

    public GroupResolver(Collection<WorldGroup> groups, String defaultGroupId) {
        var byId = new LinkedHashMap<String, WorldGroup>();
        for (WorldGroup group : groups) {
            if (byId.put(group.id(), group) != null) {
                throw new IllegalArgumentException("grupo repetido: " + group.id());
            }
        }
        WorldGroup fallback = byId.get(defaultGroupId);
        if (defaultGroupId != null && fallback == null) {
            throw new IllegalArgumentException("o grupo-padrao '" + defaultGroupId + "' não está em 'grupos'");
        }
        this.groups = java.util.Collections.unmodifiableMap(byId);
        this.defaultGroup = fallback;
        var globGroups = new java.util.HashMap<String, WorldGroup>();
        for (WorldGroup group : byId.values()) {
            for (String pattern : group.patterns()) {
                String key = pattern.toLowerCase(Locale.ROOT);
                if (isGlob(key)) {
                    WorldGroup previous = globGroups.putIfAbsent(key, group);
                    if (previous != null && previous != group) {
                        warnings.add("o padrão '%s' está em '%s' e em '%s'; vale '%s'"
                            .formatted(pattern, previous.id(), group.id(), previous.id()));
                        continue;
                    }
                    globs.add(new Glob(toRegex(key), group, specificity(key)));
                    continue;
                }
                WorldGroup previous = exact.putIfAbsent(key, group);
                if (previous != null && previous != group) {
                    warnings.add("o mundo '%s' está em '%s' e em '%s'; vale '%s'"
                        .formatted(pattern, previous.id(), group.id(), previous.id()));
                }
            }
        }
        // Most specific first; List.sort is stable, so equal ones keep the config order.
        globs.sort(java.util.Comparator.comparingInt(Glob::specificity).reversed());
    }

    /** Returns the matching group, the configured default, or null when there is no default. */
    public WorldGroup groupOf(String worldName) {
        return cache.computeIfAbsent(worldName.toLowerCase(Locale.ROOT), this::resolve).orElse(defaultGroup);
    }

    private Optional<WorldGroup> resolve(String world) {
        WorldGroup group = exact.get(world);
        if (group != null) {
            return Optional.of(group);
        }
        return globs.stream()
            .filter(glob -> glob.pattern().matcher(world).matches())
            .map(Glob::group)
            .findFirst();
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

    /**
     * How narrow a glob is: each fixed character counts 2, each {@code ?} counts 1, {@code *} counts 0. So
     * {@code *} = 0, {@code DIM*} = 6, {@code ilha_?} = 11.
     */
    static int specificity(String glob) {
        int score = 0;
        for (char c : glob.toCharArray()) {
            score += c == '*' ? 0 : c == '?' ? 1 : 2;
        }
        return score;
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
