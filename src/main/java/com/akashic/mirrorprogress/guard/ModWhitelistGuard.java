package com.akashic.mirrorprogress.guard;

import com.akashic.mirrorprogress.MirrorProgressPlugin;
import com.akashic.mirrorprogress.config.ModWhitelist;
import com.akashic.mirrorprogress.group.GroupResolver;
import com.akashic.mirrorprogress.group.WorldGroup;
import com.akashic.mirrorprogress.util.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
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
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerPickupItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

/** Cancels supported block and item actions without changing the player's stored or live inventory. */
public final class ModWhitelistGuard implements Listener {

    private static final String BYPASS = "mirrorprogress.mods.ignorar";
    private static final String UNKNOWN = "?";
    private static final long NOTICE_INTERVAL = TimeUnit.SECONDS.toNanos(2);

    record Rule(Set<String> allowed, RegistryIds.Namespaces registry) {
        @SuppressWarnings("deprecation") // 1.7.10 modded item IDs are not modern Bukkit namespaced keys.
        String item(ItemStack item) {
            return item == null ? null : denied(registry.items(), item.getTypeId());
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
            return allowed.contains(namespace) ? null : namespace;
        }
    }

    private record Policy(GroupResolver groups, Map<String, Rule> rules, Map<String, Set<Integer>> actionPackets) {
        Rule ruleFor(String worldName) {
            WorldGroup group = groups.groupOf(worldName);
            return group == null ? null : rules.get(group.id());
        }
    }

    private final MirrorProgressPlugin plugin;
    private final Map<UUID, Long> lastNotice = new HashMap<>();
    private Policy policy;
    private ForgeAbilityHooks abilities;
    private String startupError;

    public ModWhitelistGuard(MirrorProgressPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        try {
            abilities = new ForgeAbilityHooks(this, plugin.getLogger());
            abilities.installDefaults();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Os ganchos Forge de habilidades estão indisponíveis.", e);
        }
        try {
            load(true);
        } catch (IllegalArgumentException e) {
            startupError = e.getMessage();
            plugin.getLogger().severe(startupError + ". Corrija e use /mp recarregar.");
        }
    }

    public void stop() {
        policy = null;
        if (abilities != null) {
            abilities.close();
            abilities = null;
        }
        lastNotice.clear();
    }

    /** A failed reload leaves the entire last working policy active. */
    public void reload() {
        load(false);
    }

    private void load(boolean starting) {
        var file = plugin.getDataFolder().toPath().resolve(ModWhitelist.FILE_NAME);
        ModWhitelist config;
        try {
            config = loadConfiguration(file, starting);
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            throw new IllegalArgumentException(ModWhitelist.FILE_NAME + ": " + e.getMessage(), e);
        }

        if (config.allowedByGroup().isEmpty()) {
            policy = null;
        } else {
            RegistryIds.Namespaces registry;
            try {
                registry = RegistryIds.namespaces();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                if (starting) {
                    policy = buildPolicy(config, RegistryIds.Namespaces.EMPTY);
                }
                throw new IllegalArgumentException(ModWhitelist.FILE_NAME
                    + ": não foi possível ler o registro Forge (" + e + ")", e);
            }
            if (abilities != null) {
                abilities.installConfigured(config.actionPackets().keySet());
            }
            policy = buildPolicy(config, registry);
            Set<String> unknown = new LinkedHashSet<>();
            config.allowedByGroup().values().forEach(unknown::addAll);
            unknown.removeAll(registry.registered());
            if (!unknown.isEmpty()) {
                plugin.getLogger().warning(ModWhitelist.FILE_NAME + ": modids sem blocos ou itens registrados: "
                    + String.join(", ", unknown));
            }
        }
        for (String warning : config.groups().warnings()) {
            plugin.getLogger().warning(ModWhitelist.FILE_NAME + ": " + warning);
        }
        startupError = null;
    }

    private ModWhitelist loadConfiguration(Path file, boolean starting) throws IOException, InvalidConfigurationException {
        if (starting && Files.notExists(file)) {
            Path legacy = file.resolveSibling(ModWhitelist.LEGACY_FILE_NAME);
            if (!Files.notExists(legacy)) {
                YamlConfiguration migrated = ModWhitelist.migrateLegacy(readYaml(legacy));
                ModWhitelist config = ModWhitelist.read(migrated);
                AtomicFiles.write(file, migrated.saveToString().getBytes(StandardCharsets.UTF_8));
                plugin.getLogger().info("Whitelist migrada de " + ModWhitelist.LEGACY_FILE_NAME + " para "
                    + ModWhitelist.FILE_NAME + ".");
                return config;
            }
            plugin.saveResource(ModWhitelist.FILE_NAME, false);
        }
        return ModWhitelist.read(readYaml(file));
    }

    private static YamlConfiguration readYaml(Path file) throws IOException, InvalidConfigurationException {
        var yaml = new YamlConfiguration();
        yaml.options().pathSeparator('\0'); // Dots in names are literal, including in keys in the old format.
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            yaml.load(reader);
        }
        return yaml;
    }

    private static Policy buildPolicy(ModWhitelist config, RegistryIds.Namespaces registry) {
        Map<String, Rule> result = new LinkedHashMap<>();
        config.allowedByGroup().forEach((group, allowed) -> result.put(group, new Rule(allowed, registry)));
        return new Policy(config.groups(), Collections.unmodifiableMap(result), config.actionPackets());
    }

    public String startupError() {
        return startupError;
    }

    public void forEachGroup(BiConsumer<WorldGroup, Set<String>> consumer) {
        if (policy != null) {
            for (WorldGroup group : policy.groups().groups()) {
                consumer.accept(group, policy.rules().get(group.id()).allowed());
            }
        }
    }

    private Rule rule(Player player) {
        return policy == null ? null : rule(player, player.getWorld());
    }

    private Rule rule(Player player, World world) {
        Rule rule = policy == null ? null : policy.ruleFor(world.getName());
        return rule == null || player.hasPermission(BYPASS) ? null : rule;
    }

    boolean isConfiguredAction(String channel, int id) {
        if (policy == null) {
            return false;
        }
        Set<Integer> actions = policy.actionPackets().get(channel);
        return actions != null && actions.contains(id);
    }

    boolean denyAbility(Player player, String mod) {
        Rule rule = rule(player);
        if (rule == null || rule.allowed().contains(mod)) {
            return false;
        }
        inform(player, mod, "mods-por-mundo.habilidade");
        return true;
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
        if (!player.isOnline()) {
            return;
        }
        UUID id = player.getUniqueId();
        long now = System.nanoTime();
        Long last = lastNotice.get(id);
        if (last != null && now - last < NOTICE_INTERVAL) {
            return;
        }
        lastNotice.put(id, now);
        boolean actionBar = plugin.settings() != null && plugin.settings().notifyInActionBar;
        plugin.messages().notify(player, actionBar, key, "mod", mod);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        Rule rule = rule(player);
        if (rule == null) {
            return;
        }
        String mod = rule.block(event.getClickedBlock());
        if (mod == null && event.getAction() != Action.PHYSICAL) {
            mod = rule.item(event.getItem());
        }
        if (mod != null) {
            // Some air interactions already deny the block half of the event. Explicitly deny both halves.
            boolean alreadyDenied = event.useItemInHand() == Event.Result.DENY
                && event.useInteractedBlock() == Event.Result.DENY;
            event.setCancelled(true);
            event.setUseInteractedBlock(Event.Result.DENY);
            event.setUseItemInHand(Event.Result.DENY);
            if (!alreadyDenied) {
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
        String mod = rule.item(event.getItemInHand());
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
        if (rule != null) {
            String mod = rule.block(event.getBlock());
            deny(player, event, mod != null ? mod : rule.item(player.getItemInHand()));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        checkItem(event.getPlayer(), event, event.getPlayer().getItemInHand());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMelee(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player) {
            checkItem(player, event, player.getItemInHand());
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
        checkItem(event.getPlayer(), event, event.getItem().getItemStack());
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
        String mod = rule.item(player.getItemInHand());
        if (mod == null) {
            mod = rule.block(event.getBlockClicked());
        }
        if (mod == null) {
            mod = rule.item(event.getItemStack());
        }
        deny(player, event, mod);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            Rule rule = rule(player);
            if (rule == null) {
                return;
            }
            String mod = rule.item(event.getCurrentItem());
            if (mod == null) {
                for (ItemStack ingredient : event.getInventory().getMatrix()) {
                    mod = rule.item(ingredient);
                    if (mod != null) {
                        break;
                    }
                }
            }
            deny(player, event, mod);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (policy != null) {
            Rule rule = policy.ruleFor(event.getBlock().getWorld().getName());
            if (rule != null && (rule.item(event.getItem()) != null || rule.block(event.getBlock()) != null)) {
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
            deny(player, event, rule.item(item));
        }
    }
}
