package com.akashic.mirrorprogress.command.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ChatPanelTest {

    @Test
    void fontWidthsFollowTheClientRenderer() {
        assertEquals(6, ChatFont.width("A"));
        assertEquals(2, ChatFont.width("i"));
        assertEquals(3, ChatFont.width("l"));
        assertEquals(4, ChatFont.width(" "));
        assertEquals(6, ChatFont.width("ã"));
        assertEquals(7 + 3, ChatFont.width("§lAi"), "bold adds 1px per glyph");
        assertEquals(7 + 2, ChatFont.width("§lA§ci"), "a colour ends the bold");
        assertEquals(7 + 2, ChatFont.width("§lA§ri"));
        assertEquals(0, ChatFont.width("§b§l§m"));
        assertEquals(9, ChatFont.width("✦"));
    }

    @Test
    void blanksAndRulesHaveTheExactWidthAsked() {
        for (int px = 12; px <= 320; px++) {
            assertEquals(px, ChatFont.width(ChatPanel.space(px)), "space " + px);
            assertEquals(px, ChatFont.width(ChatPanel.rule(px, '8')), "rule " + px);
        }
        assertEquals(8, ChatFont.width(ChatPanel.space(8)));
        assertEquals(0, ChatFont.width(ChatPanel.space(0)));
    }

    @Test
    void centeredLinesSitInTheMiddleOfTheChat() {
        ChatLine line = ChatLine.of("&7v1.6.0 &8• &a✔ &7Tudo funcionando");
        ChatLine centered = ChatPanel.centered(line);
        int left = centered.width() - line.width();
        int right = ChatFont.CHAT_WIDTH - centered.width();
        assertTrue(Math.abs(left - right) <= 1, left + " vs " + right);
    }

    @Test
    void wrappingKeepsEveryLineInsideTheLimitAndIndentsContinuations() {
        ChatLine text = ChatLine.of("&7inventário, baú do fim, experiência, vida e fome, efeitos, cama, dados de mods, "
            + "uma_palavra_muito_longa_que_nao_cabe_em_linha_nenhuma_do_chat_padrao_de_trezentos_e_vinte_pixels");
        List<ChatLine> lines = ChatPanel.wrap(text, 8, 40, 312);
        assertTrue(lines.size() >= 3);
        for (ChatLine line : lines) {
            assertTrue(line.width() <= 312, line.width() + ": " + line.legacy());
        }
        for (ChatLine line : lines.subList(1, lines.size())) {
            assertTrue(line.legacy().startsWith(ChatPanel.space(40)), line.legacy());
            assertTrue(line.legacy().contains("§7"), "continuations keep the colour: " + line.legacy());
        }
    }

    @Test
    void namesWithTooltipsAreNotSplit() {
        ChatLine line = ChatLine.of("&7" + "x".repeat(40) + " ").hover("&fCosmetic Armor", "tooltip");
        List<ChatLine> lines = ChatPanel.wrap(line, 0, 12, 300);
        assertEquals(2, lines.size());
        assertTrue(lines.get(1).legacy().endsWith("§fCosmetic Armor"), lines.get(1).legacy());
    }

    @Test
    void sectionRowsShareOneValueColumn() {
        var panel = new ChatPanel().section("PROGRESSO").row("Itens", "&fA").row("Separado", "&fB");
        List<ChatLine> lines = panel.lines();
        int first = lines.get(1).legacy().indexOf("§fA");
        int second = lines.get(2).legacy().indexOf("§fB");
        int columnA = ChatFont.width(lines.get(1).legacy().substring(0, first));
        int columnB = ChatFont.width(lines.get(2).legacy().substring(0, second));
        assertEquals(columnA, columnB);
    }
}
