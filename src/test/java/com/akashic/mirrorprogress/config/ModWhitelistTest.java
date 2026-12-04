package com.akashic.mirrorprogress.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;
import java.util.Set;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class ModWhitelistTest {

    @Test
    void bundledDefaultLeavesAllWorldsUnrestricted() throws Exception {
        try (var input = ModWhitelistTest.class.getResourceAsStream("/" + ModWhitelist.FILE_NAME)) {
            assertEquals(Map.of(), ModWhitelist.read(yaml(new String(input.readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8))));
        }
    }

    @Test
    void exactWorldNamesHaveIndependentListsAndVanillaIsImplicit() throws Exception {
        assertEquals(Map.of(
            "plot.world", Set.of("minecraft"),
            "decoracao", Set.of("minecraft", "chisel", "buildcraft|builders")
        ), ModWhitelist.read(yaml("""
            mundos:
              Plot.World: []
              Decoracao: [Minecraft, Chisel, 'BuildCraft|Builders', CHISEL]
            """)));
    }

    @Test
    void malformedPoliciesAreRejectedRatherThanSilentlyDiscarded() {
        for (String invalid : new String[]{
            "",
            "mundo: {}",
            "mundos: []",
            "mundos: {plotworld: chisel}",
            "mundos: {plotworld: [123]}",
            "mundos: {plotworld: ['chisel:block']}",
            "mundos: {'plot*': []}",
            "mundos: {PlotWorld: [], plotworld: [chisel]}"
        }) {
            assertThrows(IllegalArgumentException.class, () -> ModWhitelist.read(yaml(invalid)), invalid);
        }
    }

    private static YamlConfiguration yaml(String source) throws InvalidConfigurationException {
        var yaml = new YamlConfiguration();
        yaml.options().pathSeparator('\0');
        yaml.loadFromString(source);
        return yaml;
    }
}
