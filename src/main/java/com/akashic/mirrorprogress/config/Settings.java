package com.akashic.mirrorprogress.config;

import com.akashic.mirrorprogress.group.GroupResolver;
import com.akashic.mirrorprogress.group.WorldGroup;
import com.akashic.mirrorprogress.profile.Part;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;

/** config.yml, validated. Built in one go so a broken file never replaces a working configuration. */
public final class Settings {

    public final GroupResolver groups;
    public final String initialGroup;
    public final Set<Part> parts;
    public final boolean baubles;
    public final boolean cosmeticArmor;
    public final boolean thaumcraft;
    public final List<String> extendedProperties;
    public final int backupsPerProfile;
    public final int watchdogTicks;
    public final int liveBackupMinutes;
    /** group id → registry names that cannot be used there (world-shared storage). */
    public final java.util.Map<String, List<String>> blocked;
    public final boolean journal;
    public final boolean notifyOnSwap;
    public final boolean notifyInActionBar;
    public final List<String> warnings = new ArrayList<>();

    public Settings(ConfigurationSection config) {
        String defaultGroup = config.getString("grupo-padrao", "padrao");
        ConfigurationSection section = config.getConfigurationSection("grupos");
        if (section == null || section.getKeys(false).isEmpty()) {
            throw new IllegalArgumentException("nenhum grupo em 'grupos'");
        }
        List<WorldGroup> list = new ArrayList<>();
        for (String id : section.getKeys(false)) {
            ConfigurationSection g = section.getConfigurationSection(id);
            if (g == null) {
                throw new IllegalArgumentException("o grupo '" + id + "' precisa de 'nome' e 'mundos'");
            }
            list.add(new WorldGroup(id, g.getString("nome", id), g.getStringList("mundos")));
        }
        groups = new GroupResolver(list, defaultGroup);
        warnings.addAll(groups.warnings());

        initialGroup = config.getString("grupo-inicial", defaultGroup);
        if (groups.byId(initialGroup) == null) {
            throw new IllegalArgumentException("o grupo-inicial '" + initialGroup + "' não está em 'grupos'");
        }

        Set<Part> enabled = EnumSet.noneOf(Part.class);
        for (Part part : Part.values()) {
            if (config.getBoolean("separar." + part.key(), part.defaultOn())) {
                enabled.add(part);
            }
        }
        parts = Collections.unmodifiableSet(enabled);
        if (!parts.contains(Part.INVENTORY)) {
            warnings.add("separar.inventario está false: o inventário será o mesmo em todos os grupos");
        }

        baubles = config.getBoolean("mods.baubles", true);
        cosmeticArmor = config.getBoolean("mods.armadura-cosmetica", true);
        thaumcraft = config.getBoolean("mods.thaumcraft", true);
        extendedProperties = List.copyOf(config.getStringList("mods.propriedades-estendidas"));
        backupsPerProfile = Math.max(1, config.getInt("seguranca.backups-por-perfil", 15));
        watchdogTicks = Math.max(1, config.getInt("seguranca.verificacao-ticks", 1));
        var bans = new java.util.LinkedHashMap<String, List<String>>();
        ConfigurationSection banSection = config.getConfigurationSection("bloqueios");
        if (banSection != null) {
            for (String group : banSection.getKeys(false)) {
                if (groups.byId(group) == null) {
                    warnings.add("bloqueios." + group + ": esse grupo não existe em 'grupos'");
                    continue;
                }
                bans.put(group, List.copyOf(banSection.getStringList(group)));
            }
        }
        blocked = java.util.Collections.unmodifiableMap(bans);
        liveBackupMinutes = Math.max(0, config.getInt("seguranca.backup-do-progresso-atual-minutos", 10));
        journal = config.getBoolean("seguranca.registro-de-trocas", true);
        notifyOnSwap = config.getBoolean("avisos.ao-trocar", true);
        notifyInActionBar = !"chat".equalsIgnoreCase(config.getString("avisos.onde", "actionbar"));
    }
}
