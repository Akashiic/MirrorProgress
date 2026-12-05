package com.akashic.mirrorprogress.command;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.akashic.mirrorprogress.command.chat.ChatLine;
import com.akashic.mirrorprogress.command.chat.ChatPanel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StatusPageTest {

    static StatusPage.Status sample(List<String> alerts) {
        return new StatusPage.Status("1.6.0", alerts, true, "dentro do .dat do jogador (Forge)",
            List.of("inventário", "baú do fim", "experiência", "vida e fome", "efeitos", "cama", "dados de mods"),
            List.of(new StatusPage.Mod("Baubles", "Baubles (slots de acessórios)"),
                new StatusPage.Mod("Cosmetic Armor", "Cosmetic Armor (armadura cosmética)"),
                new StatusPage.Mod("Thaumcraft", "Thaumcraft (pesquisas, aspectos, escaneados e warp)"),
                new StatusPage.Mod("13 dados de mods", "aether_legacy:player_aether, abp.property, GCPlayerStats")),
            List.of(new StatusPage.Group("padrao", "Mundo Principal", true,
                    List.of("world", "world_nether", "world_the_end", "DIM-1", "DIM1", "DIM7", "akashic/plotworld"), 3,
                    List.of()),
                new StatusPage.Group("skyblock", "SkyBlock", false, List.of("hoshieky_ilhas"), 0,
                    List.of("EnderStorage:enderChest", "EnderStorage:enderPouch", "ThermalExpansion:Tesseract"))),
            new StatusPage.Whitelist("leve", List.of(new StatusPage.Rule("plots", "Plots",
                List.of("akashic/plotworld", "akashic/plots_*"), new LinkedHashSet<>(List.of("minecraft", "chisel")),
                Set.of("Mekanism:AtomicDisassembler", "allthemodiumlegacy:processing_hammer"),
                Set.of("arsmagica2:spell/" + "3f9a12bc7d".repeat(6) + "ab12"),
                Map.of("allthemodiumlegacy:processing_hammer", Set.of("allthemodiumlegacy:stripped_ancient_log")), true)),
                Set.of("chromaticraft", "akashic_chromatic_expansion")),
            List.of(new StatusPage.Craft("SkyBlock", List.of("receitas.zs", "fornalha.zs"), 3, 1, 1, 0, List.of()),
                new StatusPage.Craft("Plots", List.of("plots.zs"), 0, 0, 0, 0,
                    List.of("só bancada e fornalha valem por grupo; desfeito: Adding macerator recipe"))));
    }

    @Test
    void everyLineFitsTheDefaultChat() throws Exception {
        for (var status : List.of(sample(List.of()), sample(List.of(
            "config.yml com erro: trocas entre mundos bloqueadas até corrigir e usar /mp recarregar",
            "world-whitelist-mods.yml: modid inválido no grupo 'plots': Chisel Mod. Última whitelist válida restaurada")))) {
            ChatPanel panel = StatusPage.render(status);
            assertFalse(panel.lines().isEmpty());
            for (ChatLine line : panel.lines()) {
                assertTrue(line.width() <= 320, line.width() + "px: " + line.legacy());
            }
            dump(panel, status.alerts().isEmpty() ? "status" : "status-alertas");
        }
    }

    @Test
    void helpFitsTheDefaultChat() throws Exception {
        ChatPanel panel = AdminCommand.helpPanel("/mp", true);
        for (ChatLine line : panel.lines()) {
            assertTrue(line.width() <= 320, line.width() + "px: " + line.legacy());
        }
        dump(panel, "ajuda");
    }

    /** The lines as legacy text, for a pixel preview of the page (build/chat-preview). */
    static void dump(ChatPanel panel, String name) throws Exception {
        Path folder = Path.of("build", "chat-preview");
        Files.createDirectories(folder);
        Files.write(folder.resolve(name + ".txt"), panel.lines().stream().map(ChatLine::legacy).toList(),
            StandardCharsets.UTF_8);
    }
}
