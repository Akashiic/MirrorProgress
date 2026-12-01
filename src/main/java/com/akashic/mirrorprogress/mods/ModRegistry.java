package com.akashic.mirrorprogress.mods;

import com.akashic.mirrorprogress.config.Settings;
import com.akashic.mirrorprogress.nms.Nms;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The mod providers in use, rebuilt on every reload from the config and what is installed. */
public final class ModRegistry {

    private List<ModDataProvider> active = Collections.emptyList();
    private ExtendedPropertiesProvider extended;

    public void rebuild(Nms nms, Settings settings, java.nio.file.Path dataFolder) {
        List<ModDataProvider> list = new ArrayList<>();
        extended = null;
        if (nms != null) {
            if (settings.baubles) {
                InventoryModProvider baubles = InventoryModProvider.baubles(nms);
                if (baubles != null) {
                    list.add(baubles);
                }
            }
            if (settings.cosmeticArmor) {
                InventoryModProvider cosmetic = InventoryModProvider.cosmeticArmor(nms);
                if (cosmetic != null) {
                    list.add(cosmetic);
                }
            }
            if (settings.thaumcraft) {
                ThaumcraftProvider thaumcraft = ThaumcraftProvider.detect(nms, dataFolder);
                if (thaumcraft != null) {
                    list.add(thaumcraft);
                }
            }
            extended = ExtendedPropertiesProvider.detect(nms, settings.extendedProperties);
            if (extended != null && !settings.extendedProperties.isEmpty()) {
                list.add(extended);
            }
        }
        active = Collections.unmodifiableList(list);
    }

    public List<ModDataProvider> active() {
        return active;
    }

    /** Even with no id configured, for /mp diagnostico; null without Forge. */
    public ExtendedPropertiesProvider extended() {
        return extended;
    }
}
