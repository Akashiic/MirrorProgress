package com.akashic.mirrorprogress.mods;

import java.util.Map;
import org.bukkit.entity.Player;

/**
 * Data a mod keeps on the player outside the vanilla inventory (Baubles slots, a Tinkers knapsack, Galacticraft
 * stats...). Each provider turns it into {@code key → Base64 NBT} and back.
 */
public sealed interface ModDataProvider permits InventoryModProvider, ExtendedPropertiesProvider, ThaumcraftProvider {

    /** Folder-safe id, used in the profile file ({@code mods.<id>}). */
    String id();

    /** What this provider is, for the status command. */
    String describe();

    /** The player's current data, or null when the mod has nothing on this player. */
    Map<String, String> capture(Player player) throws Exception;

    /**
     * Replaces the player's data. {@code data == null} means the player never had this group: the mod's defaults
     * (an empty inventory, a fresh state) are applied. With {@code verify}, the data is read back afterwards and
     * any difference throws {@link VerificationException}: a mod that silently ignores part of what it is given
     * would otherwise let items cross between groups.
     */
    void apply(Player player, Map<String, String> data, boolean verify) throws Exception;

    /** Thrown when a mod did not take the data it was given. */
    final class VerificationException extends Exception {
        private static final long serialVersionUID = 1L;

        public VerificationException(String message) {
            super(message);
        }
    }
}
