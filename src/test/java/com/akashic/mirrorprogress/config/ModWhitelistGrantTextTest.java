package com.akashic.mirrorprogress.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.akashic.mirrorprogress.config.ModWhitelist.GrantKind;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** /mp liberar writes into the operator's own text: the policy must equal a full rewrite, and no comment is lost. */
class ModWhitelistGrantTextTest {

    private static final String HAMMER = "allthemodiumlegacy:processing_hammer";
    private static final String SPELL = "arsmagica2:spell/" + "b".repeat(64);

    private static final String BLOCK = """
        # Whitelist do servidor
        restricao-absoluta: false # leve

        grupos:
          # Plots dos jogadores
          plots:
            nome: "Plots"
            mundos:
              - akashic/plotworld   # mundo principal dos plots
            ferramentas-permitidas:
              - "Mekanism:AtomicDisassembler" # aprovado pela staff
            receitas-das-ferramentas:
              - ferramenta: "Mekanism:AtomicDisassembler"
                resultados:
                  - "mod:preserved" # receita antiga
            # fim dos plots
          # Mundo de eventos
          eventos:
            mundos: [eventos]
        """;

    private static final String FLOW = """
        # Formato compacto
        grupos:
          plots:
            mundos: [akashic/plotworld] # só um mundo
            ferramentas-permitidas: ["Mekanism:AtomicDisassembler"] # lista em linha
            magias-permitidas: []
            receitas-das-ferramentas: [{ferramenta: "Mekanism:AtomicDisassembler", resultados: ["mod:preserved"]}]
          eventos: {mundos: [eventos]}
        """;

    @Test
    void blockListsReceiveNewItemsAsNewLines() throws Exception {
        String edited = grant(BLOCK, GrantKind.ITEM, "Chisel:chisel", null);
        assertTrue(edited.contains("      - \"Mekanism:AtomicDisassembler\" # aprovado pela staff\n      - \"Chisel:chisel\"\n"),
            edited);
    }

    @Test
    void missingListsAreCreatedAtTheEndOfTheirGroup() throws Exception {
        String edited = grant(BLOCK, GrantKind.SPELL, SPELL, null);
        assertTrue(edited.contains("          - \"mod:preserved\" # receita antiga\n    magias-permitidas: [\"" + SPELL
            + "\"]\n    # fim dos plots\n"), edited);
    }

    @Test
    void recipesExtendTheirToolOrStartANewEntry() throws Exception {
        String extended = grant(BLOCK, GrantKind.RECIPE, "Mekanism:AtomicDisassembler", "mod:result");
        assertTrue(extended.contains("          - \"mod:preserved\" # receita antiga\n          - \"mod:result\"\n"), extended);

        String created = grant(BLOCK, GrantKind.RECIPE, HAMMER, "mod:result");
        assertTrue(created.contains("      - ferramenta: \"" + HAMMER + "\"\n        resultados: [\"mod:result\"]\n"), created);
        assertTrue(created.contains("      - \"" + HAMMER + "\"\n"), created);

        String fresh = grant(BLOCK.replace("""
                receitas-das-ferramentas:
                  - ferramenta: "Mekanism:AtomicDisassembler"
                    resultados:
                      - "mod:preserved" # receita antiga
            """, ""), GrantKind.RECIPE, HAMMER, "mod:result");
        assertTrue(fresh.contains("    receitas-das-ferramentas:\n      - ferramenta: \"" + HAMMER
            + "\"\n        resultados: [\"mod:result\"]\n"), fresh);
    }

    @Test
    void flowListsReceiveItemsInsideTheirBrackets() throws Exception {
        String item = grant(FLOW, GrantKind.ITEM, "Chisel:chisel", null);
        assertTrue(item.contains("ferramentas-permitidas: [\"Mekanism:AtomicDisassembler\", \"Chisel:chisel\"] # lista em linha"),
            item);
        String spell = grant(FLOW, GrantKind.SPELL, SPELL, null);
        assertTrue(spell.contains("magias-permitidas: [\"" + SPELL + "\"]"), spell);
        String recipe = grant(FLOW, GrantKind.RECIPE, "Mekanism:AtomicDisassembler", "mod:result");
        assertTrue(recipe.contains("resultados: [\"mod:preserved\", \"mod:result\"]"), recipe);
        String newRecipe = grant(FLOW, GrantKind.RECIPE, HAMMER, "mod:result");
        assertTrue(newRecipe.contains(", {ferramenta: \"" + HAMMER + "\", resultados: [\"mod:result\"]}]"), newRecipe);
    }

    @Test
    void emptyValuesBecomeLists() throws Exception {
        String text = "grupos:\n  plots:\n    mundos: [plots]\n    ferramentas-permitidas:\n";
        String edited = grant(text, GrantKind.ITEM, "Chisel:chisel", null);
        assertEquals("grupos:\n  plots:\n    mundos: [plots]\n    ferramentas-permitidas: [\"Chisel:chisel\"]\n", edited);
    }

    @Test
    void flowGroupsAreNotEditedInPlace() throws Exception {
        var config = ModWhitelist.read(ModWhitelist.readYaml(FLOW));
        var events = config.groups().groupOf("eventos");
        assertTrue(config.appendGrantText(FLOW, events, GrantKind.ITEM, "Chisel:chisel", null).isEmpty());
    }

    /** Applies the grant both ways and checks that the text edit means exactly what the full rewrite means. */
    private static String grant(String text, GrantKind kind, String item, String result) throws Exception {
        var yaml = ModWhitelist.readYaml(text);
        var config = ModWhitelist.read(yaml);
        var group = config.groups().groups().stream().filter(g -> g.id().equals("plots")).findFirst().orElseThrow();
        assertTrue(config.appendGrant(yaml, group, kind, item, result));
        var expected = ModWhitelist.read(ModWhitelist.readYaml(yaml.saveToString()));

        String edited = config.appendGrantText(text, group, kind, item, result).orElseThrow();
        assertTrue(ModWhitelist.read(ModWhitelist.readYaml(edited)).samePolicy(expected), edited);
        List<String> remaining = new ArrayList<>(edited.lines().toList());
        for (String line : text.lines().toList()) {
            int comment = line.indexOf('#');
            if (comment >= 0) {
                String note = line.substring(comment);
                assertTrue(remaining.removeIf(candidate -> candidate.endsWith(note)), "comentário perdido: " + line);
            }
        }
        return edited;
    }
}
