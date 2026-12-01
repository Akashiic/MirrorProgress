package com.akashic.mirrorprogress.state;

import com.akashic.mirrorprogress.nms.Nms;
import com.akashic.mirrorprogress.nms.NmsException;
import com.akashic.mirrorprogress.util.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.entity.Player;

/**
 * Which group the items the player is carrying <em>right now</em> belong to. This is the heart of the crash safety:
 *
 * <p>On a Forge server the marker is written into the player entity itself ({@code ForgeData.PlayerPersisted
 * .MirrorProgress}), so Minecraft saves it in the same .dat file, in the same write, as the inventory. Whatever the
 * server saved last, the marker and the items always agree; after a crash or a kill -9 the plugin never mistakes
 * one group's items for another's (the old plugins trusted "the world the player came from", which is wrong after a
 * crash, a login into another world, a mod portal...). {@code PlayerPersisted} is the part Forge copies over on
 * death and dimension changes.
 *
 * <p>Without Forge, a small file per player is used instead, which cannot be written in the same instant as the
 * .dat: the plugin warns about it at startup.
 *
 * <p>(No static methods on this interface: the remapper of older hybrids, KCauldron and Thermos, cannot load a
 * class that calls one. {@link LiveMarkers} builds the right implementation.)
 */
public interface LiveMarker {

    /** The group of the live items, or null if the player was never marked. */
    String read(Player player) throws Exception;

    void write(Player player, String group) throws Exception;

    String describe();

    final class Forge implements LiveMarker {
        private static final String PERSISTED = "PlayerPersisted";
        private static final String KEY = "MirrorProgress";
        private final Nms nms;

        Forge(Nms nms) {
            this.nms = nms;
        }

        @Override
        public String read(Player player) throws NmsException {
            Object persisted = nms.getCompound(nms.forgeEntityData(player), PERSISTED);
            if (!nms.hasKey(persisted, KEY)) {
                return null;
            }
            String group = nms.getString(nms.getCompound(persisted, KEY), "grupo");
            return group == null || group.isEmpty() ? null : group;
        }

        @Override
        public void write(Player player, String group) throws NmsException {
            Object data = nms.forgeEntityData(player);
            Object persisted = nms.getCompound(data, PERSISTED);
            Object marker = nms.getCompound(persisted, KEY);
            nms.setString(marker, "grupo", group);
            nms.setLong(marker, "geracao", nms.getLong(marker, "geracao") + 1);
            nms.setLong(marker, "em", System.currentTimeMillis());
            // getCompound returns a detached empty compound when the key is missing, so both are put back.
            nms.setTag(persisted, KEY, marker);
            nms.setTag(data, PERSISTED, persisted);
        }

        @Override
        public String describe() {
            return "dentro do .dat do jogador (Forge)";
        }
    }

    final class FileBased implements LiveMarker {
        private final Path folder;

        FileBased(Path folder) {
            this.folder = folder;
        }

        @Override
        public String read(Player player) throws IOException {
            Path file = folder.resolve(player.getUniqueId() + ".txt");
            if (!Files.isRegularFile(file)) {
                return null;
            }
            String group = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
            return group.isEmpty() ? null : group;
        }

        @Override
        public void write(Player player, String group) throws IOException {
            AtomicFiles.write(folder.resolve(player.getUniqueId() + ".txt"), group.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public String describe() {
            return "arquivo separado (sem Forge: proteção contra crash reduzida)";
        }
    }
}
