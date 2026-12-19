package com.akashic.mirrorprogress.crafts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GroupCraftsTest {

    @TempDir Path data;

    @Test
    void eachGroupFolderListsItsScriptsInOrderAndSkipsExamples() throws Exception {
        Path crafts = data.resolve(GroupCrafts.FOLDER);
        Files.createDirectories(crafts.resolve("skyblock"));
        Files.writeString(crafts.resolve("skyblock/b-fornalha.zs"), "");
        Files.writeString(crafts.resolve("skyblock/a-bancada.zs"), "");
        Files.writeString(crafts.resolve("skyblock/notas.txt"), "");
        Files.createDirectories(crafts.resolve("_exemplo"));
        Files.writeString(crafts.resolve("_exemplo/skyblock.zs"), "");
        Files.createDirectories(crafts.resolve("vazio"));
        Files.writeString(crafts.resolve("solto.zs"), "");

        var folders = GroupCrafts.groupFolders(crafts);
        assertEquals(List.of("skyblock"), List.copyOf(folders.keySet()));
        assertEquals(List.of("a-bancada.zs", "b-fornalha.zs"),
            folders.get("skyblock").stream().map(p -> p.getFileName().toString()).toList());
        assertTrue(GroupCrafts.groupFolders(data.resolve("nada")).isEmpty());
    }

    @Test
    void bundledExampleIsCommentedOut() throws Exception {
        try (var in = GroupCraftsTest.class.getResourceAsStream("/crafts/_exemplo/skyblock.zs")) {
            String example = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            for (String line : example.lines().toList()) {
                assertTrue(line.isBlank() || line.startsWith("//"), "o exemplo não pode ativar nada sozinho: " + line);
            }
        }
    }

    @Test
    void keepsTheServersResultOnlyForARecipeTheGroupStillHas() {
        Object kept = new Object();
        Object removed = new Object();
        Set<Object> group = Collections.newSetFromMap(new IdentityHashMap<>());
        group.add(kept);

        assertTrue(GroupCrafts.keepsServerResult(false, kept, group), "receita que o grupo tem: mantém o resultado");
        assertFalse(GroupCrafts.keepsServerResult(false, removed, group), "receita removida no grupo: recalcula");
        assertFalse(GroupCrafts.keepsServerResult(false, null, group), "nada achado: o grupo pode ter uma nova");
        assertFalse(GroupCrafts.keepsServerResult(true, kept, group), "conserto: recalcula como antes");
    }
}
