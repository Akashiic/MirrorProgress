package com.akashic.mirrorprogress.command;

import com.akashic.mirrorprogress.MirrorProgressPlugin;
import com.akashic.mirrorprogress.config.ModWhitelist.GrantKind;
import com.akashic.mirrorprogress.config.Settings;
import com.akashic.mirrorprogress.group.WorldGroup;
import com.akashic.mirrorprogress.mods.ExtendedPropertiesProvider;
import com.akashic.mirrorprogress.mods.ModDataProvider;
import com.akashic.mirrorprogress.profile.Part;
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
import java.util.stream.Collectors;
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
        List.of("status", "info", "item", "ver", "diagnostico", "backups", "restaurar", "recarregar");
    private static final String GRANT_USAGE = "/mp liberar item | magia | receita <ID Forge do resultado>";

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
                    } else {
                        plugin.messages().send(sender, "comando.recarregar-erro", "erro", error);
                    }
                }
                default -> help(sender, label);
            }
        } catch (Exception e) {
            sender.sendMessage(ChatColor.RED + "Erro: " + e.getMessage());
            plugin.getLogger().log(java.util.logging.Level.WARNING, "/" + label + " " + String.join(" ", args), e);
        }
        return true;
    }

    private void help(CommandSender s, String label) {
        line(s, "&b/" + label + " status &7- grupos, mundos e o que está ligado");
        line(s, "&b/" + label + " info <jogador> &7- em que grupo ele está e os perfis guardados");
        line(s, "&b/" + label + " item [jogador] &7- ID Forge e chave da magia na mão");
        if (s instanceof Player player && player.isOp()) {
            line(s, "&b/" + label + " liberar item|magia|receita &7- adiciona uma exceção no grupo do mundo atual");
        }
        line(s, "&b/" + label + " ver <jogador> <grupo> [bau] &7- ver o inventário guardado (só leitura)");
        line(s, "&b/" + label + " diagnostico <jogador> [testar] &7- dados de mods no jogador");
        line(s, "&b/" + label + " backups <jogador> <grupo> &7- versões antigas do perfil");
        line(s, "&b/" + label + " restaurar <jogador> <grupo> <n> &7- voltar o perfil para o backup n");
        line(s, "&b/" + label + " recarregar &7- reler config.yml, mensagens.yml e world-whitelist-mods.yml");
    }

    private void status(CommandSender s) {
        Settings settings = plugin.settings();
        line(s, "&b&lMirrorProgress &7v" + plugin.getDescription().getVersion());
        if (plugin.modWhitelist().startupError() != null) {
            line(s, "&c" + plugin.modWhitelist().startupError());
        }
        line(s, "&7Whitelist de mods &8· &f" + plugin.modWhitelist().mode());
        plugin.modWhitelist().forEachGroup((group, allowed) -> {
            line(s, "&7Mods permitidos em &b" + group.displayName() + " &8(" + group.id() + ")&7: &f"
                + String.join(", ", allowed.mods()) + " &8[" + String.join(", ", group.patterns()) + "]");
            if (!allowed.tools().isEmpty()) {
                line(s, "  &7Ferramentas &8· &f" + String.join(", ", allowed.tools()));
            }
            if (!allowed.spells().isEmpty()) {
                line(s, "  &7Magias &8· &f" + String.join(", ", allowed.spells()));
            }
            allowed.recipes().forEach((tool, results) ->
                line(s, "  &7Receitas com &f" + tool + " &8· &f" + String.join(", ", results)));
        });
        if (settings == null) {
            line(s, "&cconfig.yml com erro: trocas entre mundos bloqueadas até corrigir (/mp recarregar)");
            return;
        }
        line(s, "&7Itens: " + (plugin.nms() != null ? "&aNBT completo (itens de mods preservados)"
            : "&cmodo seguro - troca entre grupos bloqueada (veja o console)"));
        if (plugin.engine() != null) {
            line(s, "&7Marcador: &f" + plugin.engine().marker().describe());
        }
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
            line(s, "&b" + group.id() + " &7(" + group.displayName() + ")"
                + (group == settings.groups.defaultGroup() ? " &8[padrão]" : "")
                + " &7- " + online + " online - mundos: &f" + (worlds.isEmpty() ? "nenhum carregado" : String.join(", ", worlds)));
        }
        line(s, "&7Separado por grupo: &f" + settings.parts.stream().map(Part::key).collect(Collectors.joining(", ")));
        String mods = plugin.mods().active().stream().map(ModDataProvider::describe).collect(Collectors.joining("; "));
        line(s, "&7Mods: &f" + (mods.isEmpty() ? "nenhum" : mods));
        plugin.guard().blocked().forEach((group, ids) ->
            line(s, "&7Bloqueados em &b" + group + "&7: &f" + ids.size() + " bloco(s)/item(ns) de armazenamento compartilhado"));
    }

    private void identifyItem(CommandSender sender, String[] args) throws ReflectiveOperationException {
        Player target = args.length > 1 ? online(args[1]) : sender instanceof Player player ? player : null;
        if (target == null) {
            throw new IllegalArgumentException(args.length > 1 ? "jogador offline ou não encontrado: " + args[1]
                : "use /mp item <jogador>");
        }
        ItemStack item = target.getItemInHand();
        if (item == null || item.getType() == org.bukkit.Material.AIR || item.getAmount() <= 0) {
            line(sender, "&7Nenhum item na mão de &f" + target.getName() + "&7.");
            return;
        }
        var id = plugin.modWhitelist().identify(item);
        if (id.registryName() == null) {
            line(sender, "&cO Forge não identificou o item na mão de " + target.getName() + ".");
            return;
        }
        line(sender, "&b&lMirrorProgress &8· &7Item na mão de &f" + target.getName());
        line(sender, "&7Registro Forge &8· &f" + id.registryName());
        if (id.spellKey() != null) {
            line(sender, "&7Chave da magia ativa &8· &f" + id.spellKey());
        }
    }

    private void grantHeld(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            line(sender, "&cUse este comando dentro do jogo, no mundo da whitelist.");
            return;
        }
        if (!player.isOp()) {
            plugin.messages().send(sender, "comando.sem-permissao");
            return;
        }
        try {
            GrantKind kind = args.length < 2 ? null : switch (args[1].toLowerCase(Locale.ROOT)) {
                case "item" -> GrantKind.ITEM;
                case "magia" -> GrantKind.SPELL;
                case "receita" -> GrantKind.RECIPE;
                default -> null;
            };
            if (kind == null || args.length != (kind == GrantKind.RECIPE ? 3 : 2)) {
                line(sender, "&7Use &b" + GRANT_USAGE);
                return;
            }
            String output = kind == GrantKind.RECIPE ? args[2] : null;
            var result = plugin.modWhitelist().grantHeld(player, kind, output);
            String entry = output == null ? result.entry() : result.entry() + " → " + output;
            String group = result.group().id();
            String message = result.changed() ? "&aLiberação salva e aplicada" : "&7Já permitido";
            line(sender, "&b&lMirrorProgress &8· " + message + " &7em &f" + group + " &8· &f" + entry);
            if (result.changed()) {
                plugin.getLogger().info(player.getName() + " atualizou a whitelist de " + group + " · " + args[1] + " · " + entry);
            }
        } catch (IllegalArgumentException e) {
            line(sender, "&b&lMirrorProgress &8· &c" + e.getMessage());
        }
    }

    private void info(CommandSender s, String[] args) {
        require(args, 2, "info <jogador>");
        OfflinePlayer target = player(args[1]);
        UUID id = target.getUniqueId();
        line(s, "&b" + target.getName() + " &8(" + id + ")");
        if (target.isOnline() && plugin.engine() != null) {
            Player online = target.getPlayer();
            line(s, "&7Agora: no mundo &f" + online.getWorld().getName() + "&7, com o progresso de &b"
                + plugin.engine().liveGroup(id)
                + (plugin.engine().isQuarantined(id) ? " &c(bloqueado até reconectar)" : ""));
        }
        SimpleDateFormat date = new SimpleDateFormat("dd/MM/yyyy HH:mm");
        String liveGroup = target.isOnline() && plugin.engine() != null ? plugin.engine().liveGroup(id) : null;
        for (String group : plugin.store().groupsWithProfile(id)) {
            if (group.equals(liveGroup)) {
                line(s, "&7Perfil de &b" + group + "&7: em uso agora (o progresso real está com o jogador)");
                continue;
            }
            try {
                Profile p = plugin.store().load(group, id);
                line(s, "&7Perfil guardado em &b" + group + "&7: " + p.itemCount() + " itens, nível " + p.level
                    + ", salvo em " + date.format(new Date(p.savedAt))
                    + (p.orphans.isEmpty() ? "" : " &e(" + p.orphans.size() + " órfãos)"));
            } catch (ProfileStore.ProfileException e) {
                line(s, "&cPerfil de " + group + " ilegível: " + e.getMessage());
            }
        }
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
            line(s, "&7" + target.getName() + " está jogando com esse progresso agora: mostrando o inventário real.");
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
            line(s, "&cSem Forge (ou modo seguro): não há dados de mods para listar.");
            return;
        }
        boolean test = args.length > 2 && args[2].equalsIgnoreCase("testar");
        List<String> ids = extended.listIds(target);
        line(s, "&b" + ids.size() + " dados de mods em " + target.getName() + ":");
        for (String id : ids) {
            boolean chosen = extended.configuredIds().contains(id);
            String result = "";
            if (test) {
                result = extended.dryRun(target, id).map(problem -> " &c✖ " + problem)
                    .orElseGet(() -> " &a✔ seguro" + extended.takeDryRunNote().map(n -> " &7(aviso: " + n + ")").orElse(""));
            }
            line(s, " &7- &f" + id + (chosen ? " &b[separado por grupo]" : "") + result);
        }
        if (!test) {
            line(s, "&7Use &b/mp diagnostico " + target.getName() + " testar &7para saber quais são seguros"
                + " (o teste não muda nada no jogador).");
        }
    }

    private void backups(CommandSender s, String[] args) throws Exception {
        require(args, 3, "backups <jogador> <grupo>");
        OfflinePlayer target = player(args[1]);
        List<Path> list = plugin.store().backups(args[2], target.getUniqueId());
        if (list.isEmpty()) {
            line(s, "&7Nenhum backup de " + target.getName() + " em " + args[2] + ".");
            return;
        }
        line(s, "&bBackups de " + target.getName() + " em " + args[2] + " &7(1 = mais novo):");
        for (int i = 0; i < list.size(); i++) {
            String summary;
            try {
                Profile p = plugin.store().readBackup(list.get(i), args[2], target.getUniqueId());
                summary = p.itemCount() + " itens, nível " + p.level;
            } catch (ProfileStore.ProfileException e) {
                summary = "&cilegível";
            }
            String kind = ProfileStore.isLiveBackup(list.get(i)) ? "em uso" : "guardado ao sair";
            String name = list.get(i).getFileName().toString().replace(".yml", "").replace("-atual", "");
            line(s, " &b" + (i + 1) + " &7- " + name + " &8(" + kind + ", " + summary + "&8)");
        }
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
            line(s, "&aO progresso atual de " + target.getName() + " em " + group + " foi trocado pelo backup " + n
                + " (o que ele tinha virou um backup novo).");
        } else {
            plugin.store().save(backup);
            line(s, "&aPerfil de " + target.getName() + " em " + group + " restaurado para o backup " + n
                + "; vale quando ele entrar em " + group + ".");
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

    private static void line(CommandSender s, String text) {
        s.sendMessage(ChatColor.translateAlternateColorCodes('&', text));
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
            if (sender instanceof Player player && player.isOp()) {
                options.add("liberar");
            }
        } else if (args[0].equalsIgnoreCase("liberar")) {
            if (args.length == 2 && sender instanceof Player player && player.isOp()) {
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
