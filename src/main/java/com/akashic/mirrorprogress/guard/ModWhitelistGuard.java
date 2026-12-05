package com.akashic.mirrorprogress.guard;

import com.akashic.mirrorprogress.MirrorProgressPlugin;
import com.akashic.mirrorprogress.config.ModWhitelist;
import com.akashic.mirrorprogress.config.YamlDefaults;
import com.akashic.mirrorprogress.group.WorldGroup;
import com.akashic.mirrorprogress.nms.ArsMagicaSpells;
import com.akashic.mirrorprogress.util.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.logging.Level;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerPickupItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

/** Cancels supported block and item actions without changing the player's stored or live inventory. */
public final class ModWhitelistGuard implements Listener {

    private static final String BYPASS = "mirrorprogress.mods.ignorar";
    static final String UNKNOWN = "?";
    private static final long NOTICE_QUIET_PERIOD = TimeUnit.SECONDS.toNanos(5);

    record Rule(ModWhitelist.Allowances allowed, RegistryIds.Namespaces registry, boolean hasArsSpells) {
        @SuppressWarnings("deprecation") // 1.7.10 modded item IDs are not modern Bukkit namespaced keys.
        String itemMod(ItemStack item) {
            return item == null ? null : denied(registry.items(), item.getTypeId());
        }

        @SuppressWarnings("deprecation")
        String itemName(ItemStack item) {
            return item == null ? null : registry.itemNames().get(item.getTypeId());
        }

        String craftingItem(ItemStack item) {
            String name = itemName(item);
            return name != null && allowed.tools().contains(name) ? null : itemMod(item);
        }

        boolean allowsToolRecipe(ItemStack output, ItemStack[] matrix) {
            if (allowed.recipes().isEmpty()) {
                return false;
            }
            String result = itemName(output);
            if (result == null) {
                return false;
            }
            for (ItemStack item : matrix) {
                String tool = itemName(item);
                if (tool != null && allowed.recipes().getOrDefault(tool, Set.of()).contains(result)) {
                    return true;
                }
            }
            return false;
        }

        @SuppressWarnings("deprecation")
        String block(Block block) {
            return block == null ? null : denied(registry.blocks(), block.getTypeId());
        }

        private String denied(Map<Integer, String> namespaces, int id) {
            if (id == 0) {
                return null;
            }
            String namespace = namespaces.getOrDefault(id, UNKNOWN);
            return allowed.mods().contains(namespace) ? null : namespace;
        }
    }

    private record Policy(ModWhitelist config, Map<String, Rule> rules, RegistryIds.Namespaces registry) {
        Rule ruleFor(String worldName) {
            WorldGroup group = config.groups().groupOf(worldName);
            return group == null ? null : rules.get(group.id());
        }
    }

    private final MirrorProgressPlugin plugin;
    /** The last notice each player got, so holding the same blocked action does not repeat it. */
    private record Notice(String text, long at) {
    }

    private final Map<UUID, Notice> lastNotice = new HashMap<>();

    /** A mod block broken this tick under quebrar-blocos-de-mods: its drops are checked as they spawn. */
    private record BrokenBlock(World world, int x, int y, int z, Rule rule) {
        boolean around(org.bukkit.Location at) {
            return at.getWorld() == world && Math.abs(at.getX() - (x + 0.5)) <= 1.5
                && Math.abs(at.getY() - (y + 0.5)) <= 1.5 && Math.abs(at.getZ() - (z + 0.5)) <= 1.5;
        }
    }

    private final List<BrokenBlock> brokenThisTick = new ArrayList<>();
    private Policy policy;
    private ForgeAbilityHooks abilities;
    private BukkitTask channelWatch;
    private BukkitTask abilitySweep;
    private String startupError;
    private boolean noticeFailureLogged;

    public ModWhitelistGuard(MirrorProgressPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        try {
            abilities = new ForgeAbilityHooks(this, plugin.getLogger());
            abilities.installEvents(plugin.nms());
            // Mods can register channels after Bukkit enables the plugin.
            channelWatch = plugin.getServer().getScheduler().runTaskTimer(plugin, abilities::refreshChannels, 1L, 1L);
            if (abilities.hasChromatiCraft()) {
                abilitySweep = plugin.getServer().getScheduler().runTaskTimer(plugin, this::sweepAbilities, 20L, 10L);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Os ganchos Forge de habilidades estão indisponíveis.", e);
        }
        try {
            load(true);
        } catch (IllegalArgumentException e) {
            startupError = e.getMessage() + ". " + (policy == null
                ? restoreOnStartup() : "Proteção mantida nos mundos configurados");
            plugin.getLogger().severe(startupError + ". Corrija e use /mp recarregar.");
        }
    }

    public void stop() {
        policy = null;
        if (channelWatch != null) {
            channelWatch.cancel();
            channelWatch = null;
        }
        if (abilitySweep != null) {
            abilitySweep.cancel();
            abilitySweep = null;
        }
        if (abilities != null) {
            abilities.close();
            abilities = null;
        }
        lastNotice.clear();
        brokenThisTick.clear();
    }

    /** A failed reload leaves the entire last working policy active. */
    public void reload() {
        load(false);
    }

    private void load(boolean starting) {
        var file = configFile();
        ModWhitelist config;
        YamlConfiguration yaml;
        try {
            yaml = loadConfiguration(file, starting);
            config = ModWhitelist.read(yaml);
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            throw new IllegalArgumentException(ModWhitelist.FILE_NAME + ": " + e.getMessage(), e);
        }

        RegistryIds.Namespaces registry;
        try {
            registry = config.allowedByGroup().isEmpty() ? RegistryIds.Namespaces.EMPTY : RegistryIds.namespaces();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (starting) {
                installPolicy(config, RegistryIds.Namespaces.EMPTY);
            }
            throw new IllegalArgumentException(ModWhitelist.FILE_NAME
                + ": não foi possível ler o registro Forge (" + e + ")", e);
        }
        try {
            AtomicFiles.write(lastGoodFile(), yaml.saveToString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalArgumentException("Não foi possível salvar a última whitelist válida: " + e.getMessage(), e);
        }
        installPolicy(config, registry);
        if (policy != null) {
            Set<String> unknown = new LinkedHashSet<>();
            config.allowedByGroup().values().forEach(allowed -> unknown.addAll(allowed.mods()));
            unknown.removeAll(registry.registered());
            if (abilities != null) {
                unknown.removeAll(abilities.loadedMods());
            }
            if (!unknown.isEmpty()) {
                plugin.getLogger().warning(ModWhitelist.FILE_NAME + ": modids não encontrados no Forge: "
                    + String.join(", ", unknown));
            }
            Set<String> items = new LinkedHashSet<>();
            config.allowedByGroup().values().forEach(allowed -> {
                items.addAll(allowed.tools());
                items.addAll(allowed.spells());
                allowed.recipes().values().forEach(items::addAll);
            });
            items.removeIf(ModWhitelist::isArsSpell);
            items.removeAll(registry.itemNames().values());
            if (!items.isEmpty()) {
                plugin.getLogger().warning(ModWhitelist.FILE_NAME + ": itens não encontrados no Forge: "
                    + String.join(", ", items) + ". Confira os IDs com /mp item.");
            }
        }
        for (String warning : config.groups().warnings()) {
            plugin.getLogger().warning(ModWhitelist.FILE_NAME + ": " + warning);
        }
        startupError = null;
    }

    private YamlConfiguration loadConfiguration(Path file, boolean starting) throws IOException, InvalidConfigurationException {
        if (starting && Files.notExists(file)) {
            if (!Files.notExists(lastGoodFile())) {
                throw new IOException("arquivo ausente");
            }
            Path legacy = file.resolveSibling(ModWhitelist.LEGACY_FILE_NAME);
            if (!Files.notExists(legacy)) {
                YamlConfiguration migrated = ModWhitelist.migrateLegacy(readYaml(legacy));
                ModWhitelist.read(migrated);
                AtomicFiles.write(file, migrated.saveToString().getBytes(StandardCharsets.UTF_8));
                plugin.getLogger().info("Whitelist migrada de " + ModWhitelist.LEGACY_FILE_NAME + " para "
                    + ModWhitelist.FILE_NAME + ".");
            } else {
                plugin.saveResource(ModWhitelist.FILE_NAME, false);
            }
        }
        YamlDefaults.Update update = YamlDefaults.update(plugin, ModWhitelist.FILE_NAME, Set.of("grupos"),
            ModWhitelist::read);
        plugin.reportDefaults(ModWhitelist.FILE_NAME, update);
        if (update.added().contains(ModWhitelist.ABSOLUTE) && update.config().isConfigurationSection("grupos")
            && !update.config().getConfigurationSection("grupos").getKeys(false).isEmpty()) {
            // Up to 1.4 every whitelist filtered inventories, recipes, commands and Forge channels as well.
            plugin.getLogger().warning(ModWhitelist.FILE_NAME + ": '" + ModWhitelist.ABSOLUTE + "' não existia e vale"
                + " false (modo leve, o padrão desde a 1.5). Até a 1.4 a whitelist também filtrava inventário, coleta,"
                + " receitas, comandos e canais Forge: para manter isso, use " + ModWhitelist.ABSOLUTE
                + ": true e /mp recarregar.");
        }
        return update.config();
    }

    private static YamlConfiguration readYaml(Path file) throws IOException, InvalidConfigurationException {
        return ModWhitelist.readYaml(Files.readString(file, StandardCharsets.UTF_8));
    }

    private Path lastGoodFile() {
        return YamlDefaults.backupFolder(plugin.getDataFolder().toPath()).resolve(ModWhitelist.LAST_GOOD_FILE_NAME);
    }

    private Path configFile() {
        return plugin.getDataFolder().toPath().resolve(ModWhitelist.FILE_NAME);
    }

    private String restoreOnStartup() {
        ModWhitelist previous = null;
        Path backup = lastGoodFile();
        if (!Files.notExists(backup)) {
            try {
                previous = ModWhitelist.read(readYaml(backup));
            } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
                plugin.getLogger().warning("A cópia da última whitelist válida está ilegível: " + e.getMessage());
            }
        }
        ModWhitelist effective = previous == null ? ModWhitelist.emergencyVanillaOnly() : previous;
        RegistryIds.Namespaces registry = RegistryIds.Namespaces.EMPTY;
        if (!effective.allowedByGroup().isEmpty()) {
            try {
                registry = RegistryIds.namespaces();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                plugin.getLogger().log(Level.WARNING, "Registro Forge indisponível durante a recuperação da whitelist.", e);
            }
        }
        installPolicy(effective, registry);
        return previous == null ? "Contingência vanilla ativa em todos os mundos" : "Última whitelist válida restaurada";
    }

    private void installPolicy(ModWhitelist config, RegistryIds.Namespaces registry) {
        if (config.allowedByGroup().isEmpty()) {
            policy = null;
            return;
        }
        Map<String, Rule> result = new LinkedHashMap<>();
        config.allowedByGroup().forEach((group, allowed) -> result.put(group,
            new Rule(allowed, registry, allowed.spells().stream().anyMatch(ModWhitelist::isArsSpell))));
        policy = new Policy(config, Collections.unmodifiableMap(result), registry);
        if (abilities != null) {
            abilities.refreshChannels();
        }
    }

    public String startupError() {
        return startupError;
    }

    public java.util.Set<String> abilityMods() {
        return policy == null ? java.util.Set.of() : policy.config().abilityMods();
    }

    public String mode() {
        return policy == null ? "sem grupos" : policy.config().absolute() ? "absoluta" : "leve";
    }

    public void forEachGroup(BiConsumer<WorldGroup, ModWhitelist.Allowances> consumer) {
        if (policy != null) {
            for (WorldGroup group : policy.config().groups().groups()) {
                consumer.accept(group, policy.rules().get(group.id()).allowed());
            }
        }
    }

    public record ItemIdentity(String registryName, String spellKey) {
    }

    public record GrantResult(WorldGroup group, String entry, boolean changed) {
    }

    public GrantResult grantHeld(Player player, ModWhitelist.GrantKind kind, String result) {
        if (startupError != null) {
            throw new IllegalArgumentException("Corrija a whitelist e use /mp recarregar antes de fazer alterações.");
        }
        WorldGroup group = policy == null ? null : policy.config().groups().groupOf(player.getWorld().getName());
        if (group == null) {
            throw new IllegalArgumentException("Este mundo está fora da whitelist de mods.");
        }
        ItemStack held = player.getItemInHand();
        if (held == null || held.getAmount() <= 0 || held.getType() == org.bukkit.Material.AIR) {
            throw new IllegalArgumentException("Segure o item que você quer liberar.");
        }
        Rule rule = policy.rules().get(group.id());
        String name = rule.itemName(held);
        if (name == null) {
            throw new IllegalArgumentException("O Forge não identificou o item na mão.");
        }
        String entry = name;
        if (kind == ModWhitelist.GrantKind.SPELL && isArsCarrier(name)) {
            entry = abilities == null ? null : abilities.heldSpellKey(held);
            if (entry == null) {
                throw new IllegalArgumentException("Segure um pergaminho ou selecione uma magia válida no livro.");
            }
        }
        if (kind == ModWhitelist.GrantKind.RECIPE) {
            if (name.startsWith("minecraft:")) {
                throw new IllegalArgumentException("Segure a ferramenta de um mod usada na receita.");
            }
            if (result == null || !policy.registry().itemNames().containsValue(result)) {
                throw new IllegalArgumentException("Resultado desconhecido no Forge. Confira o ID exato com /mp item.");
            }
        } else if (rule.itemMod(held) == null) {
            return new GrantResult(group, entry, false);
        }

        Path file = configFile();
        byte[] updated;
        ModWhitelist edited;
        try {
            String original = Files.readString(file, StandardCharsets.UTF_8);
            YamlConfiguration yaml = ModWhitelist.readYaml(original);
            ModWhitelist disk = ModWhitelist.read(yaml);
            if (!disk.samePolicy(policy.config())) {
                throw new IllegalArgumentException("A whitelist no disco mudou. Use /mp recarregar e tente novamente.");
            }
            if (!disk.appendGrant(yaml, group, kind, entry, result)) {
                return new GrantResult(group, entry, false);
            }
            ModWhitelist expected = ModWhitelist.read(ModWhitelist.readYaml(yaml.saveToString()));
            String serialized = disk.appendGrantText(original, group, kind, entry, result)
                .filter(text -> sameAs(text, expected)).orElse(null);
            if (serialized == null) {
                // The layout is not one that can be edited in place: keep a copy with the operator's comments.
                serialized = yaml.saveToString();
                AtomicFiles.write(YamlDefaults.backupFolder(plugin.getDataFolder().toPath())
                    .resolve(ModWhitelist.FILE_NAME + ".pre-edicao"), original.getBytes(StandardCharsets.UTF_8));
                plugin.getLogger().warning(ModWhitelist.FILE_NAME + " foi regravado sem os comentários (formato não"
                    + " editável no lugar). A versão anterior está em " + YamlDefaults.BACKUP_FOLDER + "/"
                    + ModWhitelist.FILE_NAME + ".pre-edicao.");
            }
            edited = ModWhitelist.read(ModWhitelist.readYaml(serialized));
            updated = serialized.getBytes(StandardCharsets.UTF_8);
            if (!original.equals(Files.readString(file, StandardCharsets.UTF_8))) {
                throw new IllegalArgumentException("A whitelist mudou durante a operação. Tente novamente após /mp recarregar.");
            }
            AtomicFiles.write(file, updated);
        } catch (IOException | InvalidConfigurationException e) {
            throw new IllegalArgumentException("Falha ao editar " + ModWhitelist.FILE_NAME + " · " + e.getMessage(), e);
        }
        installPolicy(edited, policy.registry());
        try {
            AtomicFiles.write(lastGoodFile(), updated);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Whitelist aplicada. Falha ao atualizar a última cópia válida.", e);
        }
        return new GrantResult(group, entry, true);
    }

    private static boolean sameAs(String text, ModWhitelist expected) {
        try {
            return ModWhitelist.read(ModWhitelist.readYaml(text)).samePolicy(expected);
        } catch (InvalidConfigurationException | IllegalArgumentException e) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    public ItemIdentity identify(ItemStack item) throws ReflectiveOperationException {
        RegistryIds.Namespaces registry = policy == null ? RegistryIds.namespaces() : policy.registry();
        String name = registry.itemNames().get(item.getTypeId());
        return new ItemIdentity(name, isArsCarrier(name) && abilities != null ? abilities.heldSpellKey(item) : null);
    }

    private static boolean isArsCarrier(String name) {
        return ArsMagicaSpells.SCROLL.equals(name) || ArsMagicaSpells.BOOK.equals(name)
            || ArsMagicaSpells.ARCANE_BOOK.equals(name);
    }

    private String deniedItem(Rule rule, ItemStack item) {
        String mod = rule.itemMod(item);
        if (mod == null) {
            return null;
        }
        String name = rule.itemName(item);
        if (name != null && (rule.allowed().tools().contains(name) || rule.allowed().spells().contains(name))) {
            return null;
        }
        if (rule.hasArsSpells() && isArsCarrier(name) && abilities != null) {
            String spell = abilities.heldSpellKey(item);
            if (spell != null && rule.allowed().spells().contains(spell)) {
                return null;
            }
        }
        return mod;
    }

    private Rule rule(Player player) {
        return policy == null ? null : rule(player, player.getWorld());
    }

    private Rule rule(Player player, World world) {
        Rule rule = policy == null ? null : policy.ruleFor(world.getName());
        return rule == null || player.hasPermission(BYPASS) ? null : rule;
    }

    boolean hasRules() {
        return policy != null;
    }

    boolean hasAbsoluteRules() {
        return policy != null && policy.config().absolute();
    }

    private Rule absoluteRule(Player player) {
        return hasAbsoluteRules() ? rule(player) : null;
    }

    /** Whether any player packet can be filtered: every mod in the absolute mode, the ability mods in the light one. */
    boolean filtersPackets() {
        return policy != null && (policy.config().absolute() || !policy.config().abilityMods().isEmpty());
    }

    boolean denyForgePacket(Player player, String mod) {
        Rule rule = rule(player);
        if (rule == null || rule.allowed().mods().contains(mod)) {
            return false;
        }
        if (policy.config().absolute()) {
            return true;
        }
        if (policy.config().abilityMods().contains(mod)) {
            inform(player, mod, "mods-por-mundo.habilidade");
            return true;
        }
        return false;
    }

    /** Toggled abilities of mods that keep running by themselves (ChromatiCraft) are switched off here. */
    private void sweepAbilities() {
        if (policy == null || abilities == null) {
            return;
        }
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (rule(player) != null) {
                abilities.switchOffAbilities(player);
            }
        }
    }

    boolean denyArsSpell(Player player, Predicate<Set<String>> allowsCast) {
        Rule rule = rule(player);
        if (rule == null || rule.allowed().mods().contains("arsmagica2")) {
            return false;
        }
        if (rule.hasArsSpells() && allowsCast.test(rule.allowed().spells())) {
            return false;
        }
        inform(player, "arsmagica2", "mods-por-mundo.habilidade");
        return true;
    }

    boolean denyAbility(Player player, World world, Collection<String> owners) {
        if (owners.isEmpty()) {
            return false;
        }
        Rule rule = rule(player, world);
        if (rule == null) {
            return false;
        }
        for (String mod : owners) {
            if (!rule.allowed().mods().contains(mod)) {
                inform(player, mod, "mods-por-mundo.habilidade");
                return true;
            }
        }
        return false;
    }

    private void deny(Player player, Cancellable event, String mod) {
        if (mod != null) {
            event.setCancelled(true);
            inform(player, mod);
        }
    }

    private void inform(Player player, String mod) {
        inform(player, mod, UNKNOWN.equals(mod) ? "mods-por-mundo.desconhecido" : "mods-por-mundo.bloqueado");
    }

    private void inform(Player player, String mod, String key) {
        if (policy == null || !policy.config().blockNotices() || !player.isOnline()) {
            return;
        }
        UUID id = player.getUniqueId();
        long now = System.nanoTime();
        String text = key + '\0' + mod;
        Notice last = lastNotice.put(id, new Notice(text, now));
        // Each repetition restarts the quiet period; a different mod or kind of block is told at once.
        if (last != null && last.text().equals(text) && now - last.at() < NOTICE_QUIET_PERIOD) {
            return;
        }
        boolean actionBar = plugin.settings() != null && plugin.settings().notifyInActionBar;
        try {
            plugin.messages().notify(player, actionBar, key, "mod", mod);
        } catch (RuntimeException | LinkageError e) {
            if (!noticeFailureLogged) {
                noticeFailureLogged = true;
                plugin.getLogger().log(Level.WARNING, "Falha ao avisar o jogador sobre um bloqueio da whitelist.", e);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        Rule rule = rule(player);
        boolean physical = event.getAction() == Action.PHYSICAL;
        if (rule == null || (physical && !hasAbsoluteRules())) {
            return;
        }
        String mod = rule.block(event.getClickedBlock());
        if (mod != null && event.getAction() == Action.LEFT_CLICK_BLOCK && rule.allowed().breakModBlocks()) {
            mod = null; // Punching starts the digging that quebrar-blocos-de-mods allows.
        }
        if (mod == null && !physical) {
            ItemStack used = event.getItem();
            mod = deniedItem(rule, used == null ? player.getItemInHand() : used);
        }
        if (mod != null) {
            // Some air interactions already deny the block half of the event. Explicitly deny both halves.
            boolean alreadyDenied = event.useItemInHand() == Event.Result.DENY
                && event.useInteractedBlock() == Event.Result.DENY;
            event.setCancelled(true);
            event.setUseInteractedBlock(Event.Result.DENY);
            event.setUseItemInHand(Event.Result.DENY);
            if (!alreadyDenied && !physical) {
                inform(player, mod);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        Rule rule = rule(player, event.getBlockPlaced().getWorld());
        if (rule == null) {
            return;
        }
        String mod = deniedItem(rule, event.getItemInHand());
        if (mod == null) {
            mod = rule.block(event.getBlockPlaced());
        }
        if (mod == null && event instanceof BlockMultiPlaceEvent multi) {
            for (var state : multi.getReplacedBlockStates()) {
                mod = rule.block(state.getBlock());
                if (mod != null) {
                    break;
                }
            }
        }
        deny(player, event, mod);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Rule rule = rule(player, event.getBlock().getWorld());
        if (rule == null) {
            return;
        }
        Block block = event.getBlock();
        String mod = rule.block(block);
        String tool = deniedItem(rule, player.getItemInHand());
        if (mod != null && tool == null && rule.allowed().breakModBlocks()) {
            if (brokenThisTick.isEmpty()) {
                plugin.getServer().getScheduler().runTask(plugin, brokenThisTick::clear);
            }
            brokenThisTick.add(new BrokenBlock(block.getWorld(), block.getX(), block.getY(), block.getZ(), rule));
            return;
        }
        deny(player, event, mod != null ? mod : tool);
    }

    /** What a mod block broken under quebrar-blocos-de-mods drops (contents included) only stays if allowed. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(ItemSpawnEvent event) {
        if (brokenThisTick.isEmpty()) {
            return;
        }
        for (BrokenBlock broken : brokenThisTick) {
            if (broken.around(event.getLocation())
                && deniedItem(broken.rule(), event.getEntity().getItemStack()) != null) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        Entity target = event.getRightClicked();
        World world = target.getWorld();
        Rule rule = rule(player, world);
        if (rule != null) {
            denyEntityAction(player, world, event, target, deniedItem(rule, player.getItemInHand()));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMelee(EntityDamageByEntityEvent event) {
        Entity target = event.getEntity();
        World world = target.getWorld();
        if (event.getDamager() instanceof Player player) {
            Rule rule = rule(player, world);
            if (rule != null) {
                denyEntityAction(player, world, event, target, deniedItem(rule, player.getItemInHand()));
            }
        } else if (event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player player) {
            if (abilities != null && rule(player, world) != null && (abilities.denyEntity(player, world, projectile)
                || (hasAbsoluteRules() && abilities.denyEntity(player, world, target)))) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onProjectile(ProjectileLaunchEvent event) {
        Projectile projectile = event.getEntity();
        if (denyProjectile(projectile, projectile.getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onProjectileHit(ProjectileHitEvent event) {
        Projectile projectile = event.getEntity();
        if (denyProjectile(projectile, projectile.getWorld())) {
            projectile.remove();
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplosionPrime(ExplosionPrimeEvent event) {
        if (event.getEntity() instanceof Projectile projectile && denyProjectile(projectile, projectile.getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onProjectileExplode(EntityExplodeEvent event) {
        if (event.getEntity() instanceof Projectile projectile && denyProjectile(projectile, event.getLocation().getWorld())) {
            event.setCancelled(true);
        }
    }

    private boolean denyProjectile(Projectile projectile, World world) {
        return abilities != null && projectile.getShooter() instanceof Player player && rule(player, world) != null
            && abilities.denyEntity(player, world, projectile);
    }

    private void denyEntityAction(Player player, World world, Cancellable event, Entity entity, String itemMod) {
        if (itemMod != null) {
            deny(player, event, itemMod);
        } else if (hasAbsoluteRules() && abilities != null && abilities.denyEntity(player, world, entity)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (event.getEntity() instanceof Player player) {
            checkItem(player, event, event.getBow());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        checkItem(event.getPlayer(), event, event.getItem());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(PlayerPickupItemEvent event) {
        Rule rule = absoluteRule(event.getPlayer());
        if (rule != null && deniedItem(rule, event.getItem().getItemStack()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        checkBucket(event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        checkBucket(event);
    }

    private void checkBucket(PlayerBucketEvent event) {
        Player player = event.getPlayer();
        Rule rule = rule(player, event.getBlockClicked().getWorld());
        if (rule == null) {
            return;
        }
        String mod = deniedItem(rule, player.getItemInHand());
        if (mod == null) {
            mod = rule.block(event.getBlockClicked());
        }
        if (mod == null) {
            mod = deniedItem(rule, event.getItemStack());
        }
        deny(player, event, mod);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            Rule rule = absoluteRule(player);
            if (rule == null) {
                return;
            }
            ItemStack[] matrix = event.getInventory().getMatrix();
            if (rule.allowsToolRecipe(event.getCurrentItem(), matrix)) {
                return;
            }
            String mod = rule.craftingItem(event.getCurrentItem());
            if (mod == null) {
                for (ItemStack ingredient : matrix) {
                    mod = rule.craftingItem(ingredient);
                    if (mod != null) {
                        break;
                    }
                }
            }
            deny(player, event, mod);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event instanceof CraftItemEvent || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        Rule rule = absoluteRule(player);
        if (rule == null || (event.getSlotType() != InventoryType.SlotType.RESULT && canArrangeRecipe(rule, event.getView()))) {
            return;
        }
        int hotbar = event.getHotbarButton();
        String mod = switch (event.getAction()) {
            case PICKUP_ALL, PICKUP_SOME, PICKUP_HALF, PICKUP_ONE, MOVE_TO_OTHER_INVENTORY, CLONE_STACK ->
                deniedItem(rule, event.getCurrentItem());
            case PLACE_ALL, PLACE_SOME, PLACE_ONE, COLLECT_TO_CURSOR -> deniedItem(rule, event.getCursor());
            case SWAP_WITH_CURSOR, UNKNOWN ->
                firstDenied(deniedItem(rule, event.getCursor()), deniedItem(rule, event.getCurrentItem()));
            case HOTBAR_SWAP, HOTBAR_MOVE_AND_READD -> firstDenied(deniedItem(rule, event.getCurrentItem()),
                hotbar >= 0 && hotbar < 9 ? deniedItem(rule, player.getInventory().getItem(hotbar)) : null);
            case NOTHING, DROP_ALL_CURSOR, DROP_ONE_CURSOR, DROP_ALL_SLOT, DROP_ONE_SLOT -> null;
        };
        if (mod != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            Rule rule = absoluteRule(player);
            if (rule != null && (!canArrangeRecipe(rule, event.getView()) || event.getRawSlots().contains(0))) {
                String mod = deniedItem(rule, event.getOldCursor());
                if (mod == null) {
                    for (ItemStack item : event.getNewItems().values()) {
                        mod = deniedItem(rule, item);
                        if (mod != null) {
                            break;
                        }
                    }
                }
                if (mod != null) {
                    event.setCancelled(true);
                }
            }
        }
    }

    private static boolean canArrangeRecipe(Rule rule, InventoryView view) {
        // The table and the player's own inventory can stage ingredients. CraftItemEvent still checks the result.
        return view.getTopInventory().getType() == InventoryType.WORKBENCH && !rule.allowed().recipes().isEmpty();
    }

    private static String firstDenied(String first, String second) {
        return first != null ? first : second;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        // A dispenser places fluids, spawns entities and fires projectiles: world actions in both modes.
        if (policy != null) {
            Rule rule = policy.ruleFor(event.getBlock().getWorld().getName());
            if (rule != null && (deniedItem(rule, event.getItem()) != null || rule.block(event.getBlock()) != null)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastNotice.remove(event.getPlayer().getUniqueId());
    }

    private void checkItem(Player player, Cancellable event, ItemStack item) {
        Rule rule = rule(player);
        if (rule != null) {
            deny(player, event, deniedItem(rule, item));
        }
    }
}
