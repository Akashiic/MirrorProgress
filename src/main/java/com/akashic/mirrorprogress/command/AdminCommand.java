package com.akashic.mirrorprogress.command;

import com.akashic.mirrorprogress.MirrorProgressPlugin;
import com.akashic.mirrorprogress.command.chat.ChatLine;
import com.akashic.mirrorprogress.command.chat.ChatPanel;
import com.akashic.mirrorprogress.config.ModWhitelist.GrantKind;
import com.akashic.mirrorprogress.config.Settings;
import com.akashic.mirrorprogress.group.WorldGroup;
import com.akashic.mirrorprogress.mods.ExtendedPropertiesProvider;
import com.akashic.mirrorprogress.mods.ModDataProvider;
import com.akashic.mirrorprogress.profile.Profile;
import com.akashic.mirrorprogress.profile.ProfileStore;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Administration commands for {@code /mirrorprogress} (or {@code /mp}).
 * Staff only; players never need a command, the system works by itself.
 */
public final class AdminCommand implements TabExecutor {

    private static final List<String> SUBCOMMANDS =
        List.of("status", "ajuda", "info", "item", "ver", "diagnostico", "backups", "restaurar", "recarregar");
    private static final String GRANT_USAGE = "/mp liberar item | magia | receita <ID Forge do resultado>";
    private static final String GRANT_PERMISSION = "mirrorprogress.liberar";
    private static final String BRAND = "&b&lMirror&3&lProgress";
    private static final Map<String, String> PART_NAMES = Map.of("inventario", "inventário", "bau-do-fim", "baú do fim",
        "experiencia", "experiência", "vida-e-fome", "vida e fome", "modo-de-jogo", "modo de jogo",
        "mods", "dados de mods");
    private static final Map<String, String> MOD_NAMES = Map.of("baubles", "Baubles", "cosmetic-armor", "Cosmetic Armor",
        "thaumcraft", "Thaumcraft");

    private final MirrorProgressPlugin plugin;

    public AdminCommand(MirrorProgressPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("mirrorprogress.admin")) {
            plugin.messages().send(sender, "comando.sem-permissao");
            return true;
        }
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        try {
            switch (sub) {
                case "status" -> status(sender);
                case "ajuda", "help", "?" -> help(sender, label);
                case "info" -> info(sender, args);
                case "item" -> identifyItem(sender, args);
                case "liberar" -> grantHeld(sender, args);
                case "ver" -> view(sender, args);
                case "diagnostico" -> diagnose(sender, args);
                case "backups" -> backups(sender, args);
                case "restaurar" -> restore(sender, args);
                case "recarregar" -> {
                    String error = plugin.reload();
                    if (error == null) {
                        plugin.messages().send(sender, "comando.recarregado");
                        if (plugin.modWhitelist().startupError() != null || plugin.nms() == null) {
                            notice(sender, "&eH\u00e1 alertas: veja &b/" + label + " status&e.");
                        }
                    } else {
                        plugin.messages().send(sender, "comando.recarregar-erro", "erro", error);
                    }
                }
                default -> help(sender, label);
            }
        } catch (IllegalArgumentException e) {
            notice(sender, "&c" + e.getMessage());
        } catch (Exception e) {
            notice(sender, "&cErro: " + e.getMessage() + " &8(detalhes no console)");
            plugin.getLogger().log(java.util.logging.Level.WARNING, "/" + label + " " + String.join(" ", args), e);
        }
        return true;
    }

    private void help(CommandSender s, String label) {
        helpPanel("/" + label, s.hasPermission(GRANT_PERMISSION)).send(s, plugin.getLogger());
    }

    static ChatPanel helpPanel(String mp, boolean canGrant) {
        var panel = new ChatPanel().title(BRAND).center("&7Comandos da staff &8\u2022 &7passe o mouse ou clique");
        panel.section("PROGRESSO");
        command(panel, mp, "status", "", "vis\u00e3o geral", "Grupos, mundos, mods separados, whitelist e alertas.");
        command(panel, mp, "info", " <jogador>", "grupo e perfis", "Em que grupo o jogador est\u00e1 e os perfis guardados.");
        command(panel, mp, "ver", " <jogador> <grupo> [bau]", "invent\u00e1rio guardado",
            "Abre o invent\u00e1rio (ou o ba\u00fa do fim) guardado, s\u00f3 para ler.");
        command(panel, mp, "backups", " <jogador> <grupo>", "vers\u00f5es antigas", "As vers\u00f5es antigas do perfil.");
        command(panel, mp, "restaurar", " <jogador> <grupo> <n>", "volta ao backup",
            "Volta o perfil para o backup n (o atual vira um backup novo).");
        command(panel, mp, "diagnostico", " <jogador> [testar]", "dados de mods",
            "Os dados de mods no jogador; com testar, quais s\u00e3o seguros.");
        panel.section("WHITELIST DE MODS");
        command(panel, mp, "item", " [jogador]", "ID na m\u00e3o", "O ID Forge e a chave da magia do item na m\u00e3o.");
        if (canGrant) {
            command(panel, mp, "liberar", " item|magia|receita", "exce\u00e7\u00e3o aqui",
                "Libera o item na m\u00e3o no grupo do mundo atual,\nsem apagar os coment\u00e1rios do arquivo.");
        }
        command(panel, mp, "recarregar", "", "rel\u00ea as configs",
            "Rel\u00ea config.yml, mensagens.yml e world-whitelist-mods.yml.\nCom erro, nada muda.");
        return panel.footer(null);
    }

    private static void command(ChatPanel panel, String mp, String name, String args, String brief, String description) {
        String usage = mp + " " + name + args;
        panel.text(new ChatLine().suggest("&b" + mp + " " + name + "&3" + args,
            "&b" + usage + "\n&7" + description + "\n&8Clique para escrever no chat", mp + " " + name + " ")
            .add("  &8\u2022 &7" + brief), 12);
    }

    private void status(CommandSender s) {
        Settings settings = plugin.settings();
        List<String> alerts = new ArrayList<>();
        if (plugin.modWhitelist().startupError() != null) {
            alerts.add(plugin.modWhitelist().startupError());
        }
        if (settings == null) {
            alerts.add("config.yml com erro: trocas entre mundos bloqueadas at\u00e9 corrigir e usar /mp recarregar.");
        }
        if (plugin.nms() == null) {
            alerts.add("Modo seguro: a troca entre grupos est\u00e1 bloqueada (o motivo est\u00e1 no console).");
        }
        List<String> parts = settings == null ? null
            : settings.parts.stream().map(part -> PART_NAMES.getOrDefault(part.key(), part.key())).toList();
        List<StatusPage.Mod> mods = new ArrayList<>();
        for (ModDataProvider mod : plugin.mods().active()) {
            String name = mod instanceof ExtendedPropertiesProvider extended
                ? StatusPage.plural(extended.configuredIds().size(), "dado de mod", "dados de mods")
                : MOD_NAMES.getOrDefault(mod.id(), mod.id());
            mods.add(new StatusPage.Mod(name, mod.describe()));
        }
        List<StatusPage.Group> groups = new ArrayList<>();
        if (settings != null) {
            for (WorldGroup group : settings.groups.groups()) {
                List<String> worlds = new ArrayList<>();
                for (World world : Bukkit.getWorlds()) {
                    if (settings.groups.groupOf(world.getName()) == group) {
                        worlds.add(world.getName());
                    }
                }
                int online = 0;
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (plugin.engine() != null && group.id().equals(plugin.engine().liveGroup(p.getUniqueId()))) {
                        online++;
                    }
                }
                List<String> blocked = plugin.guard().blocked().containsKey(group.id())
                    ? settings.blocked.getOrDefault(group.id(), List.of()) : List.of();
                groups.add(new StatusPage.Group(group.id(), group.displayName(), group == settings.groups.defaultGroup(),
                    worlds, online, blocked));
            }
        }
        List<StatusPage.Rule> rules = new ArrayList<>();
        plugin.modWhitelist().forEachGroup((group, allowed) -> rules.add(new StatusPage.Rule(group.id(),
            group.displayName(), group.patterns(), allowed.mods(), allowed.tools(), allowed.spells(), allowed.recipes(),
            allowed.breakModBlocks())));
        List<StatusPage.Craft> crafts = new ArrayList<>();
        plugin.crafts().overlays().values().forEach(overlay -> crafts.add(new StatusPage.Craft(
            settings == null || settings.groups.byId(overlay.group()) == null ? overlay.group()
                : settings.groups.byId(overlay.group()).displayName(), overlay.files(), overlay.craftingAdded(),
            overlay.craftingRemoved(), overlay.smeltingAdded(), overlay.smeltingRemoved(),
            java.util.stream.Stream.of(
                    plugin.crafts().furnaceUnavailable() == null ? java.util.stream.Stream.<String>empty()
                        : java.util.stream.Stream.of("fornalha por grupo desligada neste servidor (motivo no console)"),
                    plugin.crafts().layersUnavailable() == null ? java.util.stream.Stream.<String>empty()
                        : java.util.stream.Stream.of("o NEI dos jogadores não mostra estes crafts: atualize o CraftTweaker"),
                    overlay.problems().stream())
                .flatMap(stream -> stream).toList())));
        if (plugin.crafts().unavailable() != null && plugin.crafts().hasGroupFolders()) {
            alerts.add("Crafts por grupo desligados: " + plugin.crafts().unavailable() + ".");
        }
        var status = new StatusPage.Status(plugin.getDescription().getVersion(), alerts, plugin.nms() != null,
            plugin.engine() == null ? null : plugin.engine().marker().describe(), parts, mods, groups,
            new StatusPage.Whitelist(plugin.modWhitelist().mode(), rules, plugin.modWhitelist().abilityMods()), crafts);
        StatusPage.render(status).send(s, plugin.getLogger());
    }

    private void identifyItem(CommandSender sender, String[] args) throws ReflectiveOperationException {
        Player target = args.length > 1 ? online(args[1]) : sender instanceof Player player ? player : null;
        if (target == null) {
            throw new IllegalArgumentException(args.length > 1 ? "jogador offline ou não encontrado: " + args[1]
                : "use /mp item <jogador>");
        }
        ItemStack item = target.getItemInHand();
        if (item == null || item.getType() == org.bukkit.Material.AIR || item.getAmount() <= 0) {
            notice(sender, "&7Nenhum item na mão de &f" + target.getName() + "&7.");
            return;
        }
        var id = plugin.modWhitelist().identify(item);
        if (id.registryName() == null) {
            notice(sender, "&cO Forge não identificou o item na mão de " + target.getName() + ".");
            return;
        }
        var panel = new ChatPanel().title(BRAND).section("ITEM NA MÃO");
        panel.row("Jogador", "&f" + target.getName());
        panel.row("ID Forge", new ChatLine().suggest("&b" + id.registryName(),
            "&7Clique para copiar para o chat", id.registryName()));
        if (id.spellKey() != null) {
            panel.row("Magia", new ChatLine().suggest("&b" + StatusPage.spellName(id.spellKey()),
                "&7Chave completa:\n&f" + id.spellKey() + "\n&8Clique para copiar para o chat", id.spellKey()));
        }
        if (sender.hasPermission(GRANT_PERMISSION) && sender == target) {
            String kind = id.spellKey() != null ? "magia" : "item";
            panel.footer(new ChatLine().suggest("&8[ &bLiberar neste mundo &8]",
                "&7Adiciona uma exceção no grupo deste mundo:\n&b/mp liberar " + kind, "/mp liberar " + kind));
        } else {
            panel.footer(null);
        }
        panel.send(sender, plugin.getLogger());
    }

    private void grantHeld(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            notice(sender, "&cUse este comando dentro do jogo, no mundo da whitelist.");
            return;
        }
        if (!player.hasPermission(GRANT_PERMISSION)) {
            plugin.messages().send(sender, "comando.sem-permissao");
            return;
        }
        GrantKind kind = args.length < 2 ? null : switch (args[1].toLowerCase(Locale.ROOT)) {
            case "item" -> GrantKind.ITEM;
            case "magia" -> GrantKind.SPELL;
            case "receita" -> GrantKind.RECIPE;
            default -> null;
        };
        if (kind == null || args.length != (kind == GrantKind.RECIPE ? 3 : 2)) {
            notice(sender, "&7Use &b" + GRANT_USAGE);
            return;
        }
        String output = kind == GrantKind.RECIPE ? args[2] : null;
        var result = plugin.modWhitelist().grantHeld(player, kind, output);
        String entry = output == null ? result.entry() : result.entry() + " \u2192 " + output;
        String group = result.group().displayName();
        if (result.changed()) {
            notice(sender, "&a\u2714 &fLiberado em &b" + group + "&f: &7" + StatusPage.spellName(entry));
            plugin.getLogger().info(player.getName() + " atualizou a whitelist de " + result.group().id() + " · "
                + args[1] + " · " + entry);
        } else {
            notice(sender, "&7Já permitido em &b" + group + "&7: " + StatusPage.spellName(entry));
        }
    }

    private void info(CommandSender s, String[] args) {
        require(args, 2, "info <jogador>");
        OfflinePlayer target = player(args[1]);
        UUID id = target.getUniqueId();
        var panel = new ChatPanel().title(BRAND).section("JOGADOR");
        panel.row("Nome", new ChatLine().hover("&f" + target.getName(), "&7UUID: &f" + id));
        String liveGroup = target.isOnline() && plugin.engine() != null ? plugin.engine().liveGroup(id) : null;
        if (target.isOnline() && plugin.engine() != null) {
            Player online = target.getPlayer();
            panel.row("Agora", "&f" + online.getWorld().getName() + " &8\u2022 &7progresso de &b" + liveGroup
                + (plugin.engine().isQuarantined(id) ? " &c(bloqueado até reconectar)" : ""));
        } else {
            panel.row("Agora", "&8offline");
        }
        panel.section("PERFIS");
        SimpleDateFormat date = new SimpleDateFormat("dd/MM/yyyy HH:mm");
        List<String> groups = plugin.store().groupsWithProfile(id);
        if (groups.isEmpty()) {
            panel.center("&8Nenhum perfil guardado ainda.");
        }
        for (String group : groups) {
            if (group.equals(liveGroup)) {
                panel.row(group, "&a\u25cf &fem uso agora &8(o progresso está com o jogador)");
                continue;
            }
            try {
                Profile p = plugin.store().load(group, id);
                panel.row(group, new ChatLine().add("&f" + p.itemCount() + " &7itens  &8\u2022  &7nível &f" + p.level
                    + "  &8\u2022  &7" + date.format(new Date(p.savedAt)))
                    .add(p.orphans.isEmpty() ? "" : "  &e" + StatusPage.plural(p.orphans.size(), "órfão", "órfãos")));
            } catch (ProfileStore.ProfileException e) {
                panel.row(group, "&c\u2716 ilegível: " + e.getMessage());
            }
        }
        panel.footer(null);
        panel.send(s, plugin.getLogger());
    }

    private void view(CommandSender s, String[] args) throws Exception {
        require(args, 3, "ver <jogador> <grupo> [bau]");
        if (!(s instanceof Player viewer)) {
            throw new IllegalArgumentException("só dentro do jogo");
        }
        if (plugin.nms() == null) {
            throw new IllegalArgumentException("modo seguro: os itens não podem ser lidos");
        }
        OfflinePlayer target = player(args[1]);
        String group = args[2];
        boolean chest = args.length > 3;
        if (target.isOnline() && plugin.engine() != null
            && group.equals(plugin.engine().liveGroup(target.getUniqueId()))) {
            Player live = target.getPlayer();
            notice(s, "&7" + target.getName() + " está jogando com esse progresso agora: mostrando o inventário real.");
            viewer.openInventory(chest ? live.getEnderChest() : live.getInventory());
            return;
        }
        Profile p = plugin.store().load(group, target.getUniqueId());
        if (p == null) {
            throw new IllegalArgumentException(target.getName() + " não tem perfil guardado em " + group);
        }
        Inventory view = Bukkit.createInventory(new ReadOnlyView(), 54,
            ChatColor.DARK_AQUA + shorten(target.getName() + " - " + group + (chest ? " (baú)" : "")));
        if (chest) {
            fill(view, p.enderChest, 0);
        } else {
            fill(view, p.inventory, 0);
            fill(view, p.armor, 45);
            int slot = 49;
            for (String encoded : p.overflow) {
                if (slot < 54) {
                    ItemStack item = plugin.nms().decodeItem(encoded);
                    view.setItem(slot++, item);
                }
            }
        }
        viewer.openInventory(view);
    }

    private void fill(Inventory view, Map<Integer, String> slots, int offset) throws Exception {
        for (Map.Entry<Integer, String> e : slots.entrySet()) {
            int slot = offset + e.getKey();
            if (slot >= 0 && slot < view.getSize()) {
                view.setItem(slot, plugin.nms().decodeItem(e.getValue()));
            }
        }
    }

    private void diagnose(CommandSender s, String[] args) throws Exception {
        require(args, 2, "diagnostico <jogador> [testar]");
        Player target = online(args[1]);
        if (target == null) {
            throw new IllegalArgumentException("o jogador precisa estar online");
        }
        ExtendedPropertiesProvider extended = plugin.mods().extended();
        if (extended == null) {
            notice(s, "&cSem Forge (ou modo seguro): não há dados de mods para listar.");
            return;
        }
        boolean test = args.length > 2 && args[2].equalsIgnoreCase("testar");
        List<String> ids = extended.listIds(target);
        var panel = new ChatPanel().title(BRAND)
            .section("DADOS DE MODS")
            .center("&f" + target.getName() + " &8\u2022 &7" + StatusPage.plural(ids.size(), "dado", "dados")
                + (test ? " &8\u2022 &7teste sem alterar nada" : ""));
        for (String id : ids) {
            boolean chosen = extended.configuredIds().contains(id);
            ChatLine line = ChatLine.of(chosen ? "&b\u25a0 " : "&8\u25a0 ").add((chosen ? "&f" : "&7") + id);
            if (chosen) {
                line.hover(" &3separado", "&7Este dado é separado por grupo\n&7(mods.propriedades-estendidas)");
            }
            if (test) {
                line.add(extended.dryRun(target, id).map(problem -> "  &c\u2716 " + problem)
                    .orElseGet(() -> "  &a\u2714 seguro" + extended.takeDryRunNote().map(n -> " &7(aviso: " + n + ")")
                        .orElse("")));
            }
            panel.text(line, 12);
        }
        if (test) {
            panel.footer(null);
        } else {
            panel.footer(new ChatLine().run("&8[ &bTestar quais são seguros &8]",
                "&7Roda &b/mp diagnostico " + target.getName() + " testar\n&7O teste não muda nada no jogador.",
                "/mp diagnostico " + target.getName() + " testar"));
        }
        panel.send(s, plugin.getLogger());
    }

    private void backups(CommandSender s, String[] args) throws Exception {
        require(args, 3, "backups <jogador> <grupo>");
        OfflinePlayer target = player(args[1]);
        List<Path> list = plugin.store().backups(args[2], target.getUniqueId());
        if (list.isEmpty()) {
            notice(s, "&7Nenhum backup de &f" + target.getName() + " &7em &b" + args[2] + "&7.");
            return;
        }
        var panel = new ChatPanel().title(BRAND).section("BACKUPS")
            .center("&f" + target.getName() + " &8\u2022 &b" + args[2] + " &8\u2022 &71 = mais novo");
        for (int i = 0; i < list.size(); i++) {
            String summary;
            try {
                Profile p = plugin.store().readBackup(list.get(i), args[2], target.getUniqueId());
                summary = "&f" + p.itemCount() + " &7itens &8\u2022 &7nível &f" + p.level;
            } catch (ProfileStore.ProfileException e) {
                summary = "&c\u2716 ilegível";
            }
            boolean live = ProfileStore.isLiveBackup(list.get(i));
            String name = list.get(i).getFileName().toString().replace(".yml", "").replace("-atual", "");
            String restore = "/mp restaurar " + target.getName() + " " + args[2] + " " + (i + 1);
            panel.text(new ChatLine()
                .suggest("&b" + (i + 1), "&7Clique para preparar\n&b" + restore, restore)
                .add("  &7" + name + "  ")
                .hover(live ? "&3em uso" : "&8ao sair", live ? "&7Cópia do progresso que estava em uso"
                    : "&7Cópia guardada quando saiu do grupo")
                .add("  " + summary), 16);
        }
        panel.footer(null);
        panel.send(s, plugin.getLogger());
    }

    private void restore(CommandSender s, String[] args) throws Exception {
        require(args, 4, "restaurar <jogador> <grupo> <n>");
        Player target = online(args[1]);
        if (target == null) {
            throw new IllegalArgumentException("o jogador precisa estar online (o progresso dele pode estar no"
                + " arquivo do Minecraft, que só muda com ele no servidor)");
        }
        if (plugin.engine() == null) {
            throw new IllegalArgumentException("o sistema está em modo seguro");
        }
        String group = args[2];
        List<Path> list = plugin.store().backups(group, target.getUniqueId());
        int n = Integer.parseInt(args[3]);
        if (n < 1 || n > list.size()) {
            throw new IllegalArgumentException("backup " + n + " não existe (há " + list.size() + ")");
        }
        Profile backup = plugin.store().readBackup(list.get(n - 1), group, target.getUniqueId());
        backup.savedAt = System.currentTimeMillis();
        if (group.equals(plugin.engine().liveGroup(target.getUniqueId()))) {
            plugin.engine().replaceLive(target, backup);
            notice(s, "&a\u2714 &fO progresso atual de &b" + target.getName() + " &fem &b" + group
                + " &ffoi trocado pelo backup " + n + " &7(o que ele tinha virou um backup novo).");
        } else {
            plugin.store().save(backup);
            notice(s, "&a\u2714 &fPerfil de &b" + target.getName() + " &fem &b" + group + " &frestaurado para o backup "
                + n + "&7; vale quando ele entrar em " + group + ".");
        }
    }

    @SuppressWarnings("deprecation")
    private OfflinePlayer player(String name) {
        Player online = online(name);
        if (online != null) {
            return online;
        }
        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        if (offline == null || !offline.hasPlayedBefore()) {
            throw new IllegalArgumentException("jogador não encontrado: " + name);
        }
        return offline;
    }

    /** Names are deprecated in 1.7.10 (the UUID transition), but staff type names. */
    @SuppressWarnings("deprecation")
    private static Player online(String name) {
        return Bukkit.getPlayerExact(name);
    }

    private static void require(String[] args, int count, String usage) {
        if (args.length < count) {
            throw new IllegalArgumentException("use /mp " + usage);
        }
    }

    /** One short line with the plugin's prefix (mensagens.yml). */
    private void notice(CommandSender s, String text) {
        s.sendMessage(plugin.messages().get("prefixo") + ChatColor.translateAlternateColorCodes('&', text));
    }

    /** 1.7.10 inventory titles are limited to 32 characters. */
    private static String shorten(String title) {
        return title.length() > 30 ? title.substring(0, 30) : title;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("mirrorprogress.admin")) {
            return List.of();
        }
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(SUBCOMMANDS);
            if (sender instanceof Player && sender.hasPermission(GRANT_PERMISSION)) {
                options.add("liberar");
            }
        } else if (args[0].equalsIgnoreCase("liberar")) {
            if (args.length == 2 && sender instanceof Player && sender.hasPermission(GRANT_PERMISSION)) {
                options.addAll(List.of("item", "magia", "receita"));
            }
        } else if (args.length == 2 && !args[0].equalsIgnoreCase("recarregar") && !args[0].equalsIgnoreCase("status")) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                options.add(p.getName());
            }
        } else if (args.length == 3 && List.of("ver", "backups", "restaurar").contains(args[0].toLowerCase(Locale.ROOT))
            && plugin.settings() != null) {
            for (WorldGroup group : plugin.settings().groups.groups()) {
                options.add(group.id());
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("diagnostico")) {
            options.add("testar");
        } else if (args.length == 4 && args[0].equalsIgnoreCase("ver")) {
            options.add("bau");
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(option -> option.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
}
