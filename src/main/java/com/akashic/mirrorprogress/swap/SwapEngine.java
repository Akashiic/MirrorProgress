package com.akashic.mirrorprogress.swap;

import com.akashic.mirrorprogress.MirrorProgressPlugin;
import com.akashic.mirrorprogress.config.Settings;
import com.akashic.mirrorprogress.group.WorldGroup;
import com.akashic.mirrorprogress.mods.ModDataProvider;
import com.akashic.mirrorprogress.profile.Part;
import com.akashic.mirrorprogress.profile.Profile;
import com.akashic.mirrorprogress.profile.ProfileStore;
import com.akashic.mirrorprogress.state.LiveMarker;
import com.akashic.mirrorprogress.state.PlayerStateIO;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Keeps every online player's live state in the group of the world they are in.
 *
 * <h2>The swap, step by step (all on the main thread, in one go)</h2>
 * <ol>
 *   <li>Take the cursor and crafting-grid items (so nothing falls on the floor of the new world).</li>
 *   <li>Capture the leaving group's profile; load the arriving group's profile (or its newest readable backup).</li>
 *   <li><b>Write the leaving profile to disk</b> (atomic, previous version to the backups). Nothing on the player has
 *       changed yet: if this fails, the swap is abandoned and the player is sent back.</li>
 *   <li>Apply the arriving profile; mods are verified. If anything refuses, the leaving profile is put back.</li>
 *   <li>Move the live marker (inside the player's own .dat) to the arriving group.</li>
 * </ol>
 * The arriving profile's file is left in place. It is only read when the player enters that group while carrying
 * another group's items (the marker says so), and leaving the group always rewrites it first, so the copy that
 * stays on disk while the player is in the group is never applied twice. {@link LiveMarker} explains why the marker
 * keeps this true across crashes.
 *
 * <p>Swaps are synchronous on purpose: profiles are a few KB, and doing the disk write before touching the player is
 * what makes "no item is ever lost or duplicated" true. Asynchronous saving would trade that for a millisecond.
 */
public final class SwapEngine {

    private final MirrorProgressPlugin plugin;
    private final PlayerStateIO io;
    private final ProfileStore store;
    private final LiveMarker marker;
    private final SwapJournal journal;

    private final Map<UUID, String> live = new HashMap<>();
    private final Map<UUID, Location> lastSafe = new HashMap<>();
    private final Set<UUID> busy = new HashSet<>();
    private final Set<UUID> quarantined = new HashSet<>();
    /** When each online player's progress in use gets its next backup. */
    private final Map<UUID, Long> nextLiveBackup = new HashMap<>();
    private long ticks;

    public SwapEngine(MirrorProgressPlugin plugin, PlayerStateIO io, ProfileStore store, LiveMarker marker,
                      SwapJournal journal) {
        this.plugin = plugin;
        this.io = io;
        this.store = store;
        this.marker = marker;
        this.journal = journal;
    }

    /** The group the player's live items belong to (null if not tracked yet). */
    public String liveGroup(UUID player) {
        return live.get(player);
    }

    public boolean isQuarantined(UUID player) {
        return quarantined.contains(player);
    }

    public LiveMarker marker() {
        return marker;
    }

    public void join(Player player) {
        UUID id = player.getUniqueId();
        quarantined.remove(id);
        String group;
        try {
            group = marker.read(player);
            if (group == null) {
                // First login since MirrorProgress was installed: the items are from before, i.e. the initial group.
                group = plugin.settings().initialGroup;
                marker.write(player, group);
                journal.log(describe(player) + " | marcado como " + group + " (primeira entrada com o plugin)");
            }
        } catch (Exception e) {
            // Without knowing whose items they carry, letting them play could move items between groups: kick.
            plugin.getLogger().log(Level.SEVERE, "Não foi possível ler o marcador de " + player.getName()
                + "; o jogador será desconectado", e);
            quarantined.add(id);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    player.kickPlayer(plugin.messages().get("troca.falhou"));
                }
            });
            return;
        }
        live.put(id, group);
        scheduleLiveBackup(id);
        reconcile(player, "entrada");
    }

    public void quit(Player player) {
        UUID id = player.getUniqueId();
        if (!busy.contains(id) && !quarantined.contains(id)) {
            backupLive(player);
        }
        nextLiveBackup.remove(id);
        live.remove(id);
        lastSafe.remove(id);
        busy.remove(id);
        quarantined.remove(id);
    }

    /** Called every {@code verificacao-ticks}: catches teleports that fire no Bukkit event (mod portals, rockets). */
    public void tick() {
        ticks++;
        boolean backedUp = false;
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            String group = live.get(id);
            if (group == null || busy.contains(id) || quarantined.contains(id) || player.isDead()) {
                continue;
            }
            WorldGroup here = plugin.settings().groups.groupOf(player.getWorld().getName());
            if (!here.id().equals(group)) {
                reconcile(player, "verificação");
            } else {
                if (ticks % 20 == 0) {
                    lastSafe.put(id, player.getLocation());
                }
                // At most one backup per tick, so a full server never gets all of them in the same tick.
                if (!backedUp && now >= nextLiveBackup.getOrDefault(id, Long.MAX_VALUE)) {
                    backupLive(player);
                    scheduleLiveBackup(id);
                    backedUp = true;
                }
            }
        }
    }

    private void scheduleLiveBackup(UUID id) {
        int minutes = plugin.settings().liveBackupMinutes;
        nextLiveBackup.put(id, minutes <= 0 ? Long.MAX_VALUE : System.currentTimeMillis() + minutes * 60_000L);
    }

    /**
     * Backs up the progress the player is using right now (every {@code backup-do-progresso-atual-minutos} and when
     * they leave), so the live group is protected by backups just like the stored ones. Nothing on the player
     * changes (no loose-item rescue); {@link ProfileStore#backupLive} skips a snapshot identical to the newest
     * backup.
     */
    public void backupLive(Player player) {
        UUID id = player.getUniqueId();
        String group = live.get(id);
        if (group == null || player.isDead() || plugin.settings().liveBackupMinutes <= 0) {
            return;
        }
        try {
            store.backupLive(io.capture(player, group, plugin.settings().parts, List.of(), plugin.mods().active()));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Não foi possível fazer o backup do progresso atual de "
                + player.getName(), e);
        }
    }

    /** Makes the player's live state match the group of the world they are in. Idempotent. */
    public void reconcile(Player player, String reason) {
        UUID id = player.getUniqueId();
        if (!player.isOnline() || player.isDead() || busy.contains(id) || quarantined.contains(id)) {
            return;
        }
        String current = live.get(id);
        if (current == null) {
            join(player);
            return;
        }
        WorldGroup target = plugin.settings().groups.groupOf(player.getWorld().getName());
        if (target.id().equals(current)) {
            lastSafe.put(id, player.getLocation());
            return;
        }
        busy.add(id);
        try {
            swap(player, current, target, reason);
        } finally {
            busy.remove(id);
        }
    }

    private void swap(Player player, String leavingGroup, WorldGroup target, String reason) {
        Settings settings = plugin.settings();
        Set<Part> parts = settings.parts;
        List<ModDataProvider> mods = plugin.mods().active();
        if (plugin.nms() == null) {
            fail(player, leavingGroup, "modo seguro (o acesso aos itens do servidor não funcionou ao ligar)", null);
            return;
        }

        List<ItemStack> loose = parts.contains(Part.INVENTORY) ? io.takeLooseItems(player) : List.of();

        Profile leaving;
        try {
            leaving = io.capture(player, leavingGroup, parts, loose, mods);
        } catch (Exception e) {
            giveBack(player, loose);
            fail(player, leavingGroup, "não foi possível ler o estado atual", e);
            return;
        }

        Profile arriving;
        try {
            arriving = store.load(target.id(), player.getUniqueId());
        } catch (ProfileStore.ProfileException e) {
            if (e.recovered == null) {
                giveBack(player, loose);
                fail(player, leavingGroup, "o perfil de " + target.id() + " está corrompido e não há backup legível", e);
                return;
            }
            plugin.getLogger().warning("Perfil corrompido de " + player.getName() + " em " + target.id() + " ("
                + e.getMessage() + "); usando o backup " + e.recoveredFrom.getFileName());
            arriving = e.recovered;
        }

        try {
            store.save(leaving);
        } catch (IOException e) {
            giveBack(player, loose);
            fail(player, leavingGroup, "não foi possível gravar o perfil de " + leavingGroup, e);
            return;
        }

        PlayerStateIO.ApplyResult result;
        try {
            result = io.apply(player, arriving, parts, mods, true);
        } catch (Exception e) {
            restore(player, leaving, parts, mods);
            fail(player, leavingGroup, "o perfil de " + target.id() + " não pôde ser aplicado", e);
            return;
        }

        try {
            marker.write(player, target.id());
        } catch (Exception e) {
            restore(player, leaving, parts, mods);
            fail(player, leavingGroup, "não foi possível mover o marcador", e);
            return;
        }
        live.put(player.getUniqueId(), target.id());
        lastSafe.put(player.getUniqueId(), player.getLocation());

        if (result.orphans() > 0) {
            try {
                store.save(arriving); // keeps the orphan items of missing mods in the file
            } catch (IOException e) {
                plugin.getLogger().log(Level.WARNING, "Não foi possível guardar os itens órfãos de "
                    + player.getName(), e);
            }
        }

        journal.log(describe(player) + " | " + leavingGroup + " -> " + target.id() + " | " + reason
            + " | guardou " + leaving.itemCount() + " itens, carregou "
            + (arriving == null ? "perfil novo" : arriving.itemCount() + " itens"));

        if (settings.notifyOnSwap) {
            plugin.messages().notify(player, settings.notifyInActionBar,
                arriving == null ? "troca.primeira-vez" : "troca.carregado", "grupo", target.displayName());
        }
        if (result.dropped() > 0) {
            plugin.messages().send(player, "troca.itens-no-chao", "quantidade", result.dropped());
        }
        if (result.orphans() > 0) {
            plugin.messages().send(player, "troca.orfaos", "quantidade", result.orphans());
            plugin.getLogger().warning(player.getName() + " tem " + result.orphans() + " item(ns) de mods ausentes em "
                + target.id() + "; ficaram guardados no perfil (orfaos)");
        }
    }

    /** Puts the leaving profile back after a failed apply. If even that fails, the player is kicked (fail closed). */
    private void restore(Player player, Profile leaving, Set<Part> parts, List<ModDataProvider> mods) {
        try {
            io.apply(player, leaving, parts, mods, false);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "FALHA AO RESTAURAR " + player.getName() + ": o perfil de "
                + leaving.group + " está salvo em disco; o jogador será desconectado", e);
            quarantined.add(player.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    player.kickPlayer(plugin.messages().get("troca.falhou"));
                }
            });
        }
    }

    private void giveBack(Player player, List<ItemStack> loose) {
        for (ItemStack item : player.getInventory().addItem(loose.toArray(new ItemStack[0])).values()) {
            player.getWorld().dropItem(player.getLocation(), item);
        }
    }

    /**
     * The swap did not happen: the player still carries {@code liveGroup}'s items, so they must not stay in another
     * group's world. They go back to the last place they were in that group; if there is none, or the teleport is
     * refused, they are disconnected (and reconciled again when they come back).
     */
    private void fail(Player player, String liveGroup, String why, Exception cause) {
        plugin.getLogger().log(Level.SEVERE, "Troca de " + player.getName() + " cancelada: " + why, cause);
        journal.log(describe(player) + " | FALHOU (" + why + "), continua em " + liveGroup);
        plugin.messages().send(player, plugin.nms() == null ? "troca.modo-seguro" : "troca.falhou");

        Location back = lastSafe.get(player.getUniqueId());
        if (back == null || back.getWorld() == null) {
            back = spawnOf(liveGroup);
        }
        boolean moved = back != null && player.teleport(back);
        if (!moved || !plugin.settings().groups.groupOf(player.getWorld().getName()).id().equals(liveGroup)) {
            quarantined.add(player.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    player.kickPlayer(plugin.messages().get("troca.falhou"));
                }
            });
        }
    }

    /** The spawn of the first loaded world of the group. */
    public Location spawnOf(String groupId) {
        for (World world : Bukkit.getWorlds()) {
            if (plugin.settings().groups.groupOf(world.getName()).id().equals(groupId)) {
                return world.getSpawnLocation();
            }
        }
        return null;
    }

    /**
     * Applies a profile directly to the player when it is the live group (used by /mp restaurar). The current state
     * is saved as a backup first.
     */
    public void replaceLive(Player player, Profile replacement) throws Exception {
        Settings settings = plugin.settings();
        List<ModDataProvider> mods = plugin.mods().active();
        busy.add(player.getUniqueId());
        try {
            List<ItemStack> loose = io.takeLooseItems(player);
            Profile current = io.capture(player, replacement.group, settings.parts, loose, mods);
            store.save(current);
            try {
                io.apply(player, replacement, settings.parts, mods, true);
            } catch (Exception e) {
                restore(player, current, settings.parts, mods);
                throw e;
            }
            // The file must not keep the replacement as if it were a departure snapshot.
            store.save(io.capture(player, replacement.group, settings.parts, List.of(), mods));
            journal.log(describe(player) + " | perfil de " + replacement.group + " restaurado por um admin");
        } finally {
            busy.remove(player.getUniqueId());
        }
    }

    private static String describe(Player player) {
        return player.getName() + " (" + player.getUniqueId() + ")";
    }
}
