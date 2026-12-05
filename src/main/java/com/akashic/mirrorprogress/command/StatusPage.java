package com.akashic.mirrorprogress.command;

import com.akashic.mirrorprogress.command.chat.ChatLine;
import com.akashic.mirrorprogress.command.chat.ChatPanel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The {@code /mp} dashboard, drawn from a plain snapshot of the plugin's state so it can be laid out and tested alone. */
final class StatusPage {

    record Status(String version, List<String> alerts, boolean fullNbt, String marker, List<String> parts,
                  List<Mod> mods, List<Group> groups, Whitelist whitelist, List<Craft> crafts) {
    }

    /** One group's crafts: its scripts and how many recipes differ from the server's. */
    record Craft(String name, List<String> files, int craftingAdded, int craftingRemoved, int smeltingAdded,
                 int smeltingRemoved, List<String> problems) {
    }

    record Mod(String name, String description) {
    }

    record Group(String id, String name, boolean isDefault, List<String> worlds, int online, List<String> blocked) {
    }

    record Whitelist(String mode, List<Rule> rules, Set<String> abilityMods) {
    }

    record Rule(String id, String name, List<String> worlds, Set<String> mods, Set<String> tools, Set<String> spells,
                Map<String, Set<String>> recipes, boolean breakModBlocks) {
    }

    private StatusPage() {
    }

    static ChatPanel render(Status status) {
        var panel = new ChatPanel().title("&b&lMirror&3&lProgress");
        panel.center(ChatLine.of("&7v" + status.version() + "  &8•  ").append(status.alerts().isEmpty()
            ? ChatLine.of("&a✔ &7Tudo funcionando")
            : ChatLine.of("&c✖ &7" + plural(status.alerts().size(), "alerta", "alertas"))));

        if (!status.alerts().isEmpty()) {
            panel.section("ALERTAS");
            for (String alert : status.alerts()) {
                panel.text(ChatLine.of("&c✖ &f" + alert), 13);
            }
        }

        panel.section("PROGRESSO");
        String marker = status.marker() == null ? "" : "\n&7Grupo atual de cada jogador: &f" + status.marker();
        panel.row("Itens", status.fullNbt()
            ? ChatLine.of("&a✔ ").hover("&fNBT completo", "&fNBT completo\n&7Itens de mods guardados por inteiro." + marker)
                .add(" &8(itens de mods intactos)")
            : ChatLine.of("&c✖ ").hover("&cModo seguro", "&cModo seguro\n&7O formato de itens do servidor não foi"
                + "\n&7acessado: ninguém troca de grupo até resolver." + marker).add(" &8• &7trocas bloqueadas"));
        if (status.parts() != null) {
            panel.row("Separado", "&f" + String.join("&8, &f", status.parts()));
            ChatLine mods = new ChatLine();
            if (status.mods().isEmpty()) {
                mods.add("&8nenhum");
            }
            for (int i = 0; i < status.mods().size(); i++) {
                Mod mod = status.mods().get(i);
                if (i > 0) {
                    mods.add("&8, ");
                }
                mods.hover("&f" + mod.name(), "&b" + mod.name() + "\n&7" + mod.description());
            }
            panel.row("Mods", mods);
        }

        if (!status.groups().isEmpty()) {
            panel.section("GRUPOS DE MUNDOS");
        }
        for (Group group : status.groups()) {
            ChatLine name = ChatLine.of("&3■ ").hover("&f&l" + group.name(),
                "&f" + group.name() + "\n&7Nome no config.yml: &b" + group.id());
            if (group.isDefault()) {
                name.hover("  &8padrão", "&7Mundos que não estão em outro grupo caem aqui.");
            }
            ChatLine online = group.online() > 0
                ? ChatLine.of("&a" + group.online() + " &7online")
                : ChatLine.of("&8ninguém online");
            panel.spread(name, online);
            ChatLine detail = ChatLine.of(group.worlds().isEmpty() ? "&8nenhum mundo carregado"
                : "&7" + String.join("&8, &7", group.worlds()));
            if (!group.blocked().isEmpty()) {
                detail.add("  &8•  ").hover("&e" + plural(group.blocked().size(), "bloqueio", "bloqueios"),
                    "&eArmazenamento compartilhado bloqueado aqui:\n&f" + String.join("\n&f", group.blocked()));
            }
            panel.text(new ChatLine().add("   ").append(detail), 12);
        }

        Whitelist whitelist = status.whitelist();
        panel.section("WHITELIST DE MODS");
        if (whitelist.rules().isEmpty()) {
            panel.center(ChatLine.of("&8Nenhum mundo restrito &7• ").hover("&bworld-whitelist-mods.yml",
                "&7Liste os mundos e os mods permitidos em cada grupo,\n&7depois use &b/mp recarregar&7."));
        } else {
            String abilities = whitelist.abilityMods().isEmpty() ? ""
                : "\n&7Habilidades por pacote barradas: &f" + String.join(", ", whitelist.abilityMods());
            panel.center(ChatLine.of("&7Modo ").hover("&f&l" + whitelist.mode(), modeHelp(whitelist.mode()) + abilities)
                .add("  &8•  &7" + plural(whitelist.rules().size(), "grupo", "grupos")));
        }
        for (Rule rule : whitelist.rules()) {
            ChatLine name = ChatLine.of("&3■ ").hover("&f&l" + rule.name(),
                "&f" + rule.name() + "\n&7Nome na whitelist: &b" + rule.id());
            panel.spread(name, ChatLine.of("&7").hover(plural(rule.worlds().size(), "mundo", "mundos"),
                "&7Mundos deste grupo:\n&f" + String.join("\n&f", rule.worlds())));
            List<String> mods = new ArrayList<>(rule.mods());
            mods.remove("minecraft");
            panel.text(new ChatLine().add("   &7Mods  ")
                .add(mods.isEmpty() ? "&8só Minecraft" : "&f" + String.join("&8, &f", mods)), 12);
            panel.text(new ChatLine().add("   &7Quebrar  ").append(rule.breakModBlocks()
                ? ChatLine.of("").hover("&fblocos de outros mods", "&7Blocos de mods fora da lista podem ser quebrados.\n"
                    + "&7O que cair deles e não for permitido some.\n&8quebrar-blocos-de-mods: true")
                : ChatLine.of("").hover("&8só os permitidos", "&7Blocos de mods fora da lista não quebram.\n"
                    + "&8quebrar-blocos-de-mods: false")), 12);
            ChatLine exceptions = exceptions(rule);
            if (exceptions != null) {
                panel.text(new ChatLine().add("   &7Exceções  ").append(exceptions), 12);
            }
        }

        if (!status.crafts().isEmpty()) {
            panel.section("CRAFTS POR GRUPO");
        }
        for (Craft craft : status.crafts()) {
            ChatLine name = ChatLine.of("&3■ ").hover("&f&l" + craft.name(),
                "&fScripts de crafts/\n&7" + String.join("\n&7", craft.files()));
            ChatLine right = craft.problems().isEmpty() ? ChatLine.of("&a✔")
                : ChatLine.of("").hover("&e⚠ " + StatusPage.plural(craft.problems().size(), "aviso", "avisos"),
                    "&e" + String.join("\n&e", craft.problems()));
            panel.spread(name, right);
            panel.text(new ChatLine().add("   &7Bancada  " + diff(craft.craftingAdded(), craft.craftingRemoved())
                + "   &7Fornalha  " + diff(craft.smeltingAdded(), craft.smeltingRemoved())), 12);
        }

        panel.footer(new ChatLine()
            .run("&8[ &bAjuda &8]", "&7Clique para ver os comandos", "/mp ajuda").add("   ")
            .run("&8[ &bItem na mão &8]", "&7Clique para ver o ID Forge do item na sua mão", "/mp item")
            .add("   ")
            .suggest("&8[ &bRecarregar &8]", "&7Clique para preparar &b/mp recarregar", "/mp recarregar"));
        return panel;
    }

    /** "+2 −1" in colours, or a dash when nothing changed. */
    private static String diff(int added, int removed) {
        if (added == 0 && removed == 0) {
            return "&8igual";
        }
        return (added > 0 ? "&a+" + added : "") + (added > 0 && removed > 0 ? " " : "") + (removed > 0 ? "&c−" + removed : "");
    }

    private static ChatLine exceptions(Rule rule) {
        List<ChatLine> parts = new ArrayList<>();
        if (!rule.tools().isEmpty()) {
            parts.add(ChatLine.of("").hover("&f" + plural(rule.tools().size(), "ferramenta", "ferramentas"),
                "&bFerramentas permitidas\n&f" + String.join("\n&f", rule.tools())));
        }
        if (!rule.spells().isEmpty()) {
            List<String> names = rule.spells().stream().map(StatusPage::spellName).toList();
            parts.add(ChatLine.of("").hover("&f" + plural(rule.spells().size(), "magia", "magias"),
                "&bMagias permitidas\n&f" + String.join("\n&f", names)));
        }
        if (!rule.recipes().isEmpty()) {
            List<String> lines = new ArrayList<>();
            rule.recipes().forEach((tool, results) -> lines.add("&f" + tool + " &8→ &7" + String.join(", ", results)));
            int count = rule.recipes().values().stream().mapToInt(Set::size).sum();
            parts.add(ChatLine.of("").hover("&f" + plural(count, "receita", "receitas"),
                "&bReceitas das ferramentas\n" + String.join("\n", lines)));
        }
        if (parts.isEmpty()) {
            return null;
        }
        ChatLine line = new ChatLine();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                line.add("&8, ");
            }
            line.append(parts.get(i));
        }
        return line;
    }

    /** Ars Magica keys are 64 hex digits: the first 10 identify a spell for a human. */
    static String spellName(String spell) {
        String prefix = "arsmagica2:spell/";
        return spell.startsWith(prefix) ? "Ars Magica • " + spell.substring(prefix.length(), prefix.length() + 10) + "…"
            : spell;
    }

    private static String modeHelp(String mode) {
        return switch (mode) {
            case "absoluta" -> "&fModo absoluto\n&7Bloqueia as ações no mundo e também filtra\n"
                + "&7inventário, coleta, receitas, entidades,\n&7comandos e canais Forge dos mods.";
            case "leve" -> "&fModo leve\n&7Bloqueia as ações no mundo: usar, colocar,\n"
                + "&7quebrar, atacar, atirar, consumir, baldes\n&7e dispensers. Inventário e receitas ficam livres.";
            default -> "&7" + mode;
        };
    }

    static String plural(int count, String one, String many) {
        return count + " " + (count == 1 ? one : many);
    }
}
