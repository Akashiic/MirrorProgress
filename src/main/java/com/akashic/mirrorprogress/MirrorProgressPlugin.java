package com.akashic.mirrorprogress;

import com.akashic.mirrorprogress.command.AdminCommand;
import com.akashic.mirrorprogress.command.ReadOnlyView;
import com.akashic.mirrorprogress.config.Messages;
import com.akashic.mirrorprogress.config.Settings;
import com.akashic.mirrorprogress.config.YamlDefaults;
import com.akashic.mirrorprogress.crafts.GroupCrafts;
import com.akashic.mirrorprogress.group.WorldGroup;
import com.akashic.mirrorprogress.guard.ModWhitelistGuard;
import com.akashic.mirrorprogress.listener.PlayerListener;
import com.akashic.mirrorprogress.mods.ModDataProvider;
import com.akashic.mirrorprogress.mods.ModRegistry;
import com.akashic.mirrorprogress.nms.Nms;
import com.akashic.mirrorprogress.nms.NmsException;
import com.akashic.mirrorprogress.profile.ProfileStore;
import com.akashic.mirrorprogress.state.LiveMarker;
import com.akashic.mirrorprogress.state.PlayerStateIO;
import com.akashic.mirrorprogress.swap.SwapEngine;
import com.akashic.mirrorprogress.swap.SwapJournal;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * MirrorProgress: each group of worlds keeps its own progress. Wires the pieces together:
 * {@link Settings} (groups) → {@link SwapEngine} (when and how to swap) → {@link PlayerStateIO} (player ↔ profile)
 * → {@link ProfileStore} (atomic files + backups), with {@link LiveMarker} saying which group the live items belong to.
 *
 * <p>Fail closed everywhere: if the config is broken at startup or the server's item format cannot be reached,
 * nobody can cross from one group to another until it is fixed.
 */
public final class MirrorProgressPlugin extends JavaPlugin {

    private Settings settings;
    private Messages messages;
    private Nms nms;
    private ProfileStore store;
    private SwapJournal journal;
    private SwapEngine engine;
    private final ModRegistry mods = new ModRegistry();
    private final com.akashic.mirrorprogress.guard.SharedStorageGuard guard =
        new com.akashic.mirrorprogress.guard.SharedStorageGuard(this);
    private final ModWhitelistGuard modWhitelist = new ModWhitelistGuard(this);
    private final GroupCrafts crafts = new GroupCrafts(this);
    private BukkitTask watchdog;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        YamlDefaults.moveOldCopies(getDataFolder().toPath(), getLogger());
        updateYamlDefaults();
        messages = new Messages(this);
        settings = loadSettings();

        try {
            nms = Nms.load();
        } catch (NmsException | RuntimeException | LinkageError e) {
            nms = null;
            getLogger().log(Level.SEVERE, "MODO SEGURO: não foi possível acessar o formato de itens do servidor ("
                + e.getMessage() + "). Ninguém poderá passar de um grupo de mundos para outro até isso ser"
                + " resolvido; nenhum item é tocado.", e);
        }

        store = new ProfileStore(getDataFolder().toPath(), settings == null ? 15 : settings.backupsPerProfile);
        journal = new SwapJournal(getDataFolder().toPath(), getLogger(), settings == null || settings.journal);

        if (settings != null && nms != null) {
            mods.rebuild(nms, settings, getDataFolder().toPath());
            LiveMarker marker = LiveMarker.create(nms, getDataFolder().toPath());
            engine = new SwapEngine(this, new PlayerStateIO(nms), store, marker, journal);
            if (!nms.hasForgeEntityData()) {
                getLogger().warning("Servidor sem Forge: o marcador de grupo fica num arquivo separado e a proteção"
                    + " contra crash é menor. No Crucible isso não acontece.");
            }
        }

        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);
        getServer().getPluginManager().registerEvents(new ReadOnlyView.Guard(), this);
        getServer().getPluginManager().registerEvents(guard, this);
        rebuildGuard();
        modWhitelist.start();
        getServer().getPluginManager().registerEvents(modWhitelist, this);
        crafts.start();
        PluginCommand command = getCommand("mirrorprogress");
        if (command != null) {
            AdminCommand admin = new AdminCommand(this);
            command.setExecutor(admin);
            command.setTabCompleter(admin);
        }

        startWatchdog();
        if (engine != null) {
            // A /reload or a plugin manager: players already online are taken over right away.
            for (Player player : Bukkit.getOnlinePlayers()) {
                engine.join(player);
            }
        }
        logSummary();
    }

    @Override
    public void onDisable() {
        crafts.stop();
        modWhitelist.stop();
        if (watchdog != null) {
            watchdog.cancel();
        }
        if (journal != null) {
            journal.close();
        }
        // Nothing to save: the live progress is in the player's .dat (saved by Minecraft), every other group's
        // progress was written to disk at the moment the player left it.
    }

    /** @return null if it worked, otherwise what is wrong (the old configuration stays in use) */
    public String reload() {
        updateYamlDefaults();
        reloadConfig();
        Settings fresh;
        try {
            fresh = new Settings(getConfig());
            modWhitelist.reload();
        } catch (RuntimeException e) {
            return e.getMessage();
        }
        boolean wasLocked = settings == null;
        settings = fresh;
        messages = new Messages(this);
        store.setBackupsPerProfile(fresh.backupsPerProfile);
        journal.setEnabled(fresh.journal);
        for (String warning : fresh.warnings) {
            getLogger().warning(warning);
        }
        if (nms != null) {
            mods.rebuild(nms, fresh, getDataFolder().toPath());
            if (engine == null) {
                engine = new SwapEngine(this, new PlayerStateIO(nms), store, LiveMarker.create(nms,
                    getDataFolder().toPath()), journal);
            }
        }
        rebuildGuard();
        crafts.reload();
        startWatchdog();
        if (engine != null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (wasLocked || engine.liveGroup(player.getUniqueId()) == null) {
                    engine.join(player);
                } else {
                    engine.reconcile(player, "recarregar");
                }
            }
        }
        logSummary();
        return null;
    }

    private void updateYamlDefaults() {
        try {
            reportDefaults("config.yml", YamlDefaults.update(this, "config.yml",
                Set.of("grupos", "bloqueios", "grupo-padrao", "grupo-inicial"), yaml -> {
                    yaml.options().pathSeparator('.');
                    try {
                        new Settings(yaml);
                    } finally {
                        yaml.options().pathSeparator('\0');
                    }
                }));
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            getLogger().warning("Não foi possível atualizar os padrões de config.yml: " + e.getMessage());
        }
        try {
            var islands = com.akashic.mirrorprogress.config.IslandDimensions.upgrade(
                getDataFolder().toPath().resolve("config.yml"));
            if (islands.written()) {
                getLogger().info("config.yml: o grupo '" + islands.group() + "' ganhou \"hoshieky_ilhas/*\" para o"
                    + " Nether e o End das ilhas do HoshiekyBlock. A versão anterior ficou em "
                    + YamlDefaults.BACKUP_FOLDER + "/config.yml.pre-ilhas.");
            } else if (islands.applies()) {
                getLogger().warning("config.yml: o Nether e o End das ilhas do HoshiekyBlock estão caindo no grupo"
                    + " padrão. Acrescente em grupos." + islands.group() + ".mundos a linha "
                    + com.akashic.mirrorprogress.config.IslandDimensions.manualLine() + " e use /mp recarregar.");
            }
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            getLogger().warning("Não foi possível conferir o Nether e o End das ilhas em config.yml: " + e.getMessage());
        }
        if (Files.exists(getDataFolder().toPath().resolve("mensagens.yml"))) {
            try {
                reportDefaults("mensagens.yml", YamlDefaults.update(this, "mensagens.yml", Set.of(), yaml -> { }));
            } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
                getLogger().warning("Não foi possível atualizar os padrões de mensagens.yml: " + e.getMessage());
            }
        }
    }

    /** Tells the operator which bundled options reached one of their files, or why they did not. */
    public void reportDefaults(String file, YamlDefaults.Update update) {
        if (update.written()) {
            getLogger().info(file + ": opções novas adicionadas com a explicação de cada uma (" + String.join(", ",
                update.added()) + "). A versão anterior ficou em " + YamlDefaults.BACKUP_FOLDER + "/" + file
                + ".pre-atualizacao.");
        } else if (update.skipped()) {
            getLogger().warning(file + ": opções novas disponíveis (" + String.join(", ", update.added()) + "). O"
                + " arquivo ficou como está para não perder comentários; até lá valem os padrões do plugin.");
        }
    }

    private Settings loadSettings() {
        try {
            Settings loaded = new Settings(getConfig());
            for (String warning : loaded.warnings) {
                getLogger().warning(warning);
            }
            return loaded;
        } catch (RuntimeException e) {
            getLogger().severe("config.yml com erro: " + e.getMessage() + ". Trocas entre mundos BLOQUEADAS até"
                + " corrigir e usar /mp recarregar.");
            return null;
        }
    }

    private void rebuildGuard() {
        if (settings == null) {
            return;
        }
        for (String unknown : guard.rebuild(settings.blocked, getLogger())) {
            getLogger().warning("bloqueios: '" + unknown + "' não existe neste servidor (mod ausente ou nome errado)");
        }
    }

    public com.akashic.mirrorprogress.guard.SharedStorageGuard guard() {
        return guard;
    }

    public ModWhitelistGuard modWhitelist() {
        return modWhitelist;
    }

    public GroupCrafts crafts() {
        return crafts;
    }

    private void startWatchdog() {
        if (watchdog != null) {
            watchdog.cancel();
            watchdog = null;
        }
        if (engine != null && settings != null) {
            watchdog = Bukkit.getScheduler().runTaskTimer(this, engine::tick, 1L, settings.watchdogTicks);
        }
    }

    private void logSummary() {
        if (settings == null) {
            return;
        }
        List<String> groups = new ArrayList<>();
        for (WorldGroup group : settings.groups.groups()) {
            groups.add(group.id() + " " + group.patterns());
        }
        List<String> modNames = new ArrayList<>();
        for (ModDataProvider mod : mods.active()) {
            modNames.add(mod.id());
        }
        getLogger().info("grupos: " + String.join(", ", groups) + " (padrão: " + settings.groups.defaultGroup().id()
            + "); itens: " + (nms != null ? "NBT completo" : "MODO SEGURO") + "; marcador: "
            + (engine != null ? engine.marker().describe() : "-") + "; mods: "
            + (modNames.isEmpty() ? "nenhum" : String.join(", ", modNames)));
    }

    public Settings settings() {
        return settings;
    }

    public Messages messages() {
        return messages;
    }

    /** Null in safe mode. */
    public Nms nms() {
        return nms;
    }

    public ProfileStore store() {
        return store;
    }

    /** Null while the plugin cannot swap (safe mode or broken config). */
    public SwapEngine engine() {
        return engine;
    }

    public ModRegistry mods() {
        return mods;
    }
}
