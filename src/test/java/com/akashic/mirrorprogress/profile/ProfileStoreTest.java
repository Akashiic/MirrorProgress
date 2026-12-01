package com.akashic.mirrorprogress.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProfileStoreTest {

    @TempDir
    Path dir;

    private final UUID id = UUID.randomUUID();

    private Profile withLevel(int level) {
        Profile p = new Profile(id, "skyblock");
        p.level = level;
        return p;
    }

    @Test
    void missingProfileIsNull() throws Exception {
        assertNull(new ProfileStore(dir, 5).load("skyblock", id));
    }

    @Test
    void saveLoadAndBackups() throws Exception {
        ProfileStore store = new ProfileStore(dir, 3);
        for (int level = 1; level <= 6; level++) {
            store.save(withLevel(level));
        }
        assertEquals(6, store.load("skyblock", id).level);
        assertEquals(3, store.backups("skyblock", id).size(), "only the newest N backups are kept");
        assertEquals(5, store.readBackup(store.backups("skyblock", id).get(0), "skyblock", id).level, "newest first");
        assertEquals(Arrays.asList("skyblock"), store.groupsWithProfile(id));
        assertFalse(Files.exists(store.file("skyblock", id).resolveSibling(id + ".yml.tmp")), "no temp file left");
    }

    @Test
    void corruptFileFallsBackToNewestReadableBackup() throws Exception {
        ProfileStore store = new ProfileStore(dir, 5);
        store.save(withLevel(10));
        store.save(withLevel(20));
        Files.write(store.file("skyblock", id), "formato: 1\n\0\0 lixo [".getBytes(StandardCharsets.UTF_8));
        ProfileStore.ProfileException e = assertThrows(ProfileStore.ProfileException.class,
            () -> store.load("skyblock", id));
        assertNotNull(e.recovered);
        assertEquals(10, e.recovered.level);
    }

    @Test
    void corruptWithoutBackupHasNoRecovery() throws Exception {
        ProfileStore store = new ProfileStore(dir, 5);
        Files.createDirectories(store.file("skyblock", id).getParent());
        Files.write(store.file("skyblock", id), "nada".getBytes(StandardCharsets.UTF_8));
        ProfileStore.ProfileException e = assertThrows(ProfileStore.ProfileException.class,
            () -> store.load("skyblock", id));
        assertNull(e.recovered);
    }

    @Test
    void fileOfAnotherPlayerIsRejected() throws Exception {
        ProfileStore store = new ProfileStore(dir, 5);
        Profile other = new Profile(UUID.randomUUID(), "skyblock");
        store.save(other);
        Files.createDirectories(store.file("skyblock", id).getParent());
        Files.copy(store.file("skyblock", other.player), store.file("skyblock", id));
        assertThrows(ProfileStore.ProfileException.class, () -> store.load("skyblock", id));
    }

    @Test
    void liveBackupsGoOnlyToTheBackupsAndShareTheLimit() throws Exception {
        ProfileStore store = new ProfileStore(dir, 4);
        store.save(withLevel(1));
        for (int level = 2; level <= 6; level++) {
            store.backupLive(withLevel(level));
        }
        assertEquals(1, store.load("skyblock", id).level, "the profile file is untouched");
        assertEquals(4, store.backups("skyblock", id).size());
        assertTrue(ProfileStore.isLiveBackup(store.backups("skyblock", id).get(0)));
        assertEquals(6, store.readBackup(store.backups("skyblock", id).get(0), "skyblock", id).level);
        store.save(withLevel(7));
        assertFalse(ProfileStore.isLiveBackup(store.backups("skyblock", id).get(0)), "a departure backup is not live");
    }

    @Test
    void identicalLiveBackupIsSkipped() throws Exception {
        ProfileStore store = new ProfileStore(dir, 10);
        Profile p = withLevel(5);
        p.savedAt = 1;
        assertTrue(store.backupLive(p));
        Profile same = withLevel(5);
        same.savedAt = 2;
        assertFalse(store.backupLive(same), "only the time differs");
        assertTrue(store.backupLive(withLevel(6)));
        assertEquals(2, store.backups("skyblock", id).size());
    }

    @Test
    void orphansAreNeverDropped() throws Exception {
        ProfileStore store = new ProfileStore(dir, 5);
        Profile first = withLevel(1);
        first.orphans.add("n1:MOD_REMOVIDO");
        store.save(first);
        Profile second = withLevel(2); // a capture never contains orphans
        store.save(second);
        Profile loaded = store.load("skyblock", id);
        assertTrue(loaded.orphans.contains("n1:MOD_REMOVIDO"));
        store.save(withLevel(3));
        assertEquals(1, store.load("skyblock", id).orphans.size(), "merged, not repeated");
    }
}
