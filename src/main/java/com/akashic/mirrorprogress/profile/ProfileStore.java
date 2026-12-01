package com.akashic.mirrorprogress.profile;

import com.akashic.mirrorprogress.util.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.bukkit.configuration.InvalidConfigurationException;

/**
 * The profiles on disk: {@code perfis/<grupo>/<uuid>.yml}, and every replaced version kept in
 * {@code backups/<grupo>/<uuid>/<data>.yml} (the newest N). Writes are atomic ({@link AtomicFiles}); a profile that
 * cannot be read falls back to its newest readable backup instead of being treated as empty.
 *
 * <p>Thread-safety: called from the main thread only (swaps are synchronous on purpose, see SwapEngine).
 */
public final class ProfileStore {

    private static final String LIVE_SUFFIX = "-atual";

    private final Path profilesDir;
    private final Path backupsDir;
    private volatile int backupsPerProfile;

    public ProfileStore(Path dataFolder, int backupsPerProfile) {
        this.profilesDir = dataFolder.resolve("perfis");
        this.backupsDir = dataFolder.resolve("backups");
        this.backupsPerProfile = backupsPerProfile;
    }

    public void setBackupsPerProfile(int backupsPerProfile) {
        this.backupsPerProfile = backupsPerProfile;
    }

    public Path file(String group, UUID player) {
        return profilesDir.resolve(group).resolve(player + ".yml");
    }

    public Path backupFolder(String group, UUID player) {
        return backupsDir.resolve(group).resolve(player.toString());
    }

    public boolean exists(String group, UUID player) {
        return Files.isRegularFile(file(group, player));
    }

    /** The profile, or null when the player never had one in this group. */
    public Profile load(String group, UUID player) throws ProfileException {
        Path file = file(group, player);
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            return readFile(file, group, player);
        } catch (ProfileException primary) {
            for (Path backup : backups(group, player)) {
                try {
                    primary.recovered = readFile(backup, group, player);
                    primary.recoveredFrom = backup;
                    break;
                } catch (ProfileException ignored) {
                    // try the next, older backup
                }
            }
            throw primary;
        }
    }

    /**
     * Writes the profile. The version it replaces goes to the backups first, and its orphan items (whose mod is
     * missing) are carried over so they are never lost.
     */
    public void save(Profile profile) throws IOException {
        Path file = file(profile.group, profile.player);
        if (Files.isRegularFile(file)) {
            carryOrphans(file, profile);
            Path folder = backupFolder(profile.group, profile.player);
            Files.createDirectories(folder);
            Files.copy(file, uniqueBackupName(folder, ""), StandardCopyOption.REPLACE_EXISTING);
            prune(folder);
        }
        AtomicFiles.write(file, ProfileYaml.write(profile).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * A backup of the progress the player is using right now (the live group), so that group is protected by
     * backups too, not only the groups the player left. It goes only to the backups folder: the profile file keeps
     * its meaning (written when the player leaves the group). Skipped when the newest backup already holds the same
     * progress, so the list keeps meaningful versions instead of copies.
     *
     * @return whether a backup was written
     */
    public boolean backupLive(Profile profile) throws IOException {
        List<Path> existing = backups(profile.group, profile.player);
        if (!existing.isEmpty()) {
            try {
                if (sameProgress(readFile(existing.getFirst(), profile.group, profile.player), profile)) {
                    return false;
                }
            } catch (ProfileException ignored) {
                // an unreadable newest backup is one more reason to write a fresh one
            }
        }
        Path folder = backupFolder(profile.group, profile.player);
        Files.createDirectories(folder);
        AtomicFiles.write(uniqueBackupName(folder, LIVE_SUFFIX), ProfileYaml.write(profile).getBytes(StandardCharsets.UTF_8));
        prune(folder);
        return true;
    }

    /**
     * Same progress for backup purposes: items, experience, bed, mod data and which effects are active. What
     * changes by itself every tick (effect time left, exhaustion, saturation, fire, air, life) is ignored, or every
     * snapshot would look new.
     */
    static boolean sameProgress(Profile a, Profile b) {
        return a.inventory.equals(b.inventory) && a.armor.equals(b.armor) && a.enderChest.equals(b.enderChest)
            && a.overflow.equals(b.overflow) && a.level == b.level && a.totalExperience == b.totalExperience
            && Float.compare(a.exp, b.exp) == 0 && Objects.equals(a.bedSpawn, b.bedSpawn)
            && a.mods.equals(b.mods) && effectKinds(a).equals(effectKinds(b))
            && Objects.equals(a.gameMode, b.gameMode) && a.food == b.food;
    }

    private static Set<String> effectKinds(Profile p) {
        Set<String> kinds = new TreeSet<>();
        for (String effect : p.effects) {
            String[] parts = effect.split(";");
            kinds.add(parts[0] + (parts.length > 1 ? ";" + parts[1] : ""));
        }
        return kinds;
    }

    /** Whether this backup is a snapshot of the progress in use (see {@link #backupLive}). */
    public static boolean isLiveBackup(Path backup) {
        return backup.getFileName().toString().endsWith(LIVE_SUFFIX + ".yml");
    }

    /** Backups newest first. */
    public List<Path> backups(String group, UUID player) {
        Path folder = backupFolder(group, player);
        List<Path> list = new ArrayList<>();
        if (!Files.isDirectory(folder)) {
            return list;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*.yml")) {
            for (Path path : stream) {
                list.add(path);
            }
        } catch (IOException e) {
            return list;
        }
        // Names are timestamps (yyyyMMdd-HHmmss-SSS[-n]), so the name order is the time order.
        Collections.sort(list, Collections.reverseOrder());
        return list;
    }

    public Profile readBackup(Path backup, String group, UUID player) throws ProfileException {
        return readFile(backup, group, player);
    }

    /** Groups (folder names) where this player has a profile. */
    public List<String> groupsWithProfile(UUID player) {
        List<String> groups = new ArrayList<>();
        if (!Files.isDirectory(profilesDir)) {
            return groups;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(profilesDir)) {
            for (Path dir : stream) {
                if (Files.isRegularFile(dir.resolve(player + ".yml"))) {
                    groups.add(dir.getFileName().toString());
                }
            }
        } catch (IOException ignored) {
            // an empty answer is fine for a listing
        }
        Collections.sort(groups);
        return groups;
    }

    private Profile readFile(Path file, String group, UUID player) throws ProfileException {
        try {
            Profile profile = ProfileYaml.read(Files.readString(file, StandardCharsets.UTF_8));
            if (!player.equals(profile.player) || !group.equals(profile.group)) {
                throw new ProfileException(file, "o arquivo é de " + profile.player + "/" + profile.group
                    + ", não de " + player + "/" + group);
            }
            return profile;
        } catch (IOException | InvalidConfigurationException e) {
            throw new ProfileException(file, e.getMessage());
        }
    }

    private void carryOrphans(Path file, Profile profile) {
        try {
            Profile previous = readFile(file, profile.group, profile.player);
            Set<String> merged = new LinkedHashSet<>(previous.orphans);
            merged.addAll(profile.orphans);
            profile.orphans.clear();
            profile.orphans.addAll(merged);
        } catch (ProfileException ignored) {
            // An unreadable previous file still goes to the backups untouched; nothing to merge.
        }
    }

    private static Path uniqueBackupName(Path folder, String suffix) {
        String base = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS").format(new Date());
        Path candidate = folder.resolve(base + suffix + ".yml");
        for (int n = 1; Files.exists(candidate); n++) {
            candidate = folder.resolve(base + "-" + n + suffix + ".yml");
        }
        return candidate;
    }

    private void prune(Path folder) throws IOException {
        List<Path> all = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*.yml")) {
            for (Path path : stream) {
                all.add(path);
            }
        }
        Collections.sort(all, Collections.reverseOrder());
        for (int i = Math.max(1, backupsPerProfile); i < all.size(); i++) {
            Files.deleteIfExists(all.get(i));
        }
    }

    /** A profile file that could not be read. {@link #recovered} holds the newest backup that could. */
    public static final class ProfileException extends Exception {
        private static final long serialVersionUID = 1L;
        public final transient Path file;
        public transient Profile recovered;
        public transient Path recoveredFrom;

        public ProfileException(Path file, String message) {
            super(file.getFileName() + ": " + message);
            this.file = file;
        }
    }
}
