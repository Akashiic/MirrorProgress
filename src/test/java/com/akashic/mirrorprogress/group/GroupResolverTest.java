package com.akashic.mirrorprogress.group;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class GroupResolverTest {

    private final WorldGroup padrao = new WorldGroup("padrao", "Principal", Arrays.asList("world", "world_nether"));
    private final WorldGroup sky = new WorldGroup("skyblock", "SkyBlock", Arrays.asList("hoshieky_ilhas", "sky_*"));
    private final WorldGroup mods = new WorldGroup("mods", "Mods", Collections.singletonList("DIM?"));

    @Test
    void exactNamesIgnoreCase() {
        GroupResolver r = new GroupResolver(Arrays.asList(padrao, sky), "padrao");
        assertEquals("skyblock", r.groupOf("Hoshieky_Ilhas").id());
        assertEquals("padrao", r.groupOf("WORLD").id());
    }

    @Test
    void unknownWorldsFallToDefault() {
        GroupResolver r = new GroupResolver(Arrays.asList(padrao, sky), "padrao");
        assertEquals("padrao", r.groupOf("DIM-28").id());
        assertEquals("padrao", r.groupOf("mundo_novo").id());
    }

    @Test
    void globs() {
        GroupResolver r = new GroupResolver(Arrays.asList(padrao, sky, mods), "padrao");
        assertEquals("skyblock", r.groupOf("sky_2").id());
        assertEquals("mods", r.groupOf("DIM7").id());
        assertEquals("padrao", r.groupOf("DIM17").id(), "? is exactly one character");
        assertEquals("padrao", r.groupOf("sky").id());
    }

    @Test
    void exactBeatsGlob() {
        WorldGroup star = new WorldGroup("tudo", "Tudo", Collections.singletonList("*"));
        GroupResolver r = new GroupResolver(Arrays.asList(star, padrao), "padrao");
        assertEquals("padrao", r.groupOf("world").id());
        assertEquals("tudo", r.groupOf("qualquer").id());
    }

    @Test
    void starForTheDefaultAndNamesForTheRest() {
        WorldGroup all = new WorldGroup("padrao", "Principal", List.of("*"));
        WorldGroup skyblock = new WorldGroup("skyblock", "SkyBlock", List.of("hoshieky_ilhas", "ilhas_*"));
        WorldGroup event = new WorldGroup("evento", "Evento", List.of("evento_?"));
        GroupResolver r = new GroupResolver(List.of(all, skyblock, event), "padrao");
        assertEquals("skyblock", r.groupOf("hoshieky_ilhas").id());
        assertEquals("skyblock", r.groupOf("ilhas_2").id(), "a specific glob beats * even though * is listed first");
        assertEquals("evento", r.groupOf("evento_1").id());
        for (String world : List.of("world", "DIM-1", "DIM1", "DIM-28", "world_nether", "mundo_novo")) {
            assertEquals("padrao", r.groupOf(world).id(), world);
        }
        assertTrue(r.warnings().isEmpty());
    }

    @Test
    void sameGlobInTwoGroupsWarns() {
        WorldGroup a = new WorldGroup("a", "A", List.of("x_*"));
        WorldGroup b = new WorldGroup("b", "B", List.of("x_*"));
        GroupResolver r = new GroupResolver(List.of(a, b), "a");
        assertEquals("a", r.groupOf("x_1").id());
        assertFalse(r.warnings().isEmpty());
    }

    @Test
    void regexCharactersAreLiteral() {
        WorldGroup dotted = new WorldGroup("x", "X", Collections.singletonList("a.b*"));
        GroupResolver r = new GroupResolver(Arrays.asList(padrao, dotted), "padrao");
        assertEquals("x", r.groupOf("a.bc").id());
        assertEquals("padrao", r.groupOf("aXbc").id());
    }

    @Test
    void duplicateWorldWarnsAndFirstWins() {
        WorldGroup other = new WorldGroup("outro", "Outro", Collections.singletonList("world"));
        GroupResolver r = new GroupResolver(Arrays.asList(padrao, other), "padrao");
        assertEquals("padrao", r.groupOf("world").id());
        assertFalse(r.warnings().isEmpty());
    }

    @Test
    void invalidConfigurations() {
        assertThrows(IllegalArgumentException.class, () -> new GroupResolver(Arrays.asList(padrao), "nao_existe"));
        assertThrows(IllegalArgumentException.class, () -> new GroupResolver(Arrays.asList(padrao, padrao), "padrao"));
        assertThrows(IllegalArgumentException.class, () -> new WorldGroup("Sky Block", "x", Collections.<String>emptyList()));
        assertThrows(IllegalArgumentException.class, () -> new WorldGroup("../x", "x", Collections.<String>emptyList()));
    }
}
