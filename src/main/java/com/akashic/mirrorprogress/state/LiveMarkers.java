package com.akashic.mirrorprogress.state;

import com.akashic.mirrorprogress.nms.Nms;
import java.nio.file.Path;

/** Picks the live-marker implementation: inside the player's .dat when Forge is there, a file otherwise. */
public final class LiveMarkers {

    private LiveMarkers() {
    }

    public static LiveMarker create(Nms nms, Path dataFolder) {
        return nms.hasForgeEntityData() ? new LiveMarker.Forge(nms)
            : new LiveMarker.FileBased(dataFolder.resolve("marcadores"));
    }
}
