package com.akashic.mirrorprogress.guard;

import com.akashic.mirrorprogress.MirrorProgressPlugin;
import com.akashic.mirrorprogress.config.ModWhitelist;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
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

    private final MirrorProgressPlugin plugin;
    private final Map<UUID, Long> lastNotice = new HashMap<>();
    private Map<String, Rule> rules = Map.of();
    private String startupError;

    public ModWhitelistGuard(MirrorProgressPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        try {
            load(true);
        } catch (IllegalArgumentException e) {
            startupError = e.getMessage();
            plugin.getLogger().severe(startupError + ". Corrija e use /mp recarregar.");
        }
    }

    /** A failed reload leaves the entire last working policy active. */
    public void reload() {
        load(false);
    }

    private void load(boolean starting) {
        var file = plugin.getDataFolder().toPath().resolve(ModWhitelist.FILE_NAME);
        Map<String, Set<String>> worlds;
        try {
            if (starting && Files.notExists(file)) {
                plugin.saveResource(ModWhitelist.FILE_NAME, false);
            }
            var yaml = new YamlConfiguration();
            yaml.options().pathSeparator('\0'); // Dots are legal in world names and are literal here.
            try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                yaml.load(reader);
            }
            worlds = ModWhitelist.read(yaml);
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            throw new IllegalArgumentException(ModWhitelist.FILE_NAME + ": " + e.getMessage(), e);
        }

        if (worlds.isEmpty()) {
            rules = Map.of();
        } else {
            RegistryIds.Namespaces registry;
            try {
                registry = RegistryIds.namespaces();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                if (starting) {
                    rules = buildRules(worlds, RegistryIds.Namespaces.EMPTY);
                }
                throw new IllegalArgumentException(ModWhitelist.FILE_NAME
                    + ": não foi possível ler o registro Forge (" + e + ")", e);
            }
            rules = buildRules(worlds, registry);
            Set<String> unknown = new LinkedHashSet<>();
            worlds.values().forEach(unknown::addAll);
            unknown.removeAll(registry.registered());
            if (!unknown.isEmpty()) {
                plugin.getLogger().warning(ModWhitelist.FILE_NAME + ": modids sem blocos ou itens registrados: "
                    + String.join(", ", unknown));
            }
        }
        startupError = null;
    }

    private static Map<String, Rule> buildRules(Map<String, Set<String>> worlds, RegistryIds.Namespaces registry) {
        Map<String, Rule> result = new LinkedHashMap<>();
        worlds.forEach((world, allowed) -> result.put(world, new Rule(allowed, registry)));
        return Collections.unmodifiableMap(result);
    }

    public String startupError() {
        return startupError;
    }

    public void forEachWorld(BiConsumer<String, Set<String>> consumer) {
        rules.forEach((name, rule) -> consumer.accept(name, rule.allowed()));
    }

    private Rule rule(Player player) {
        return rules.isEmpty() ? null : rule(player, player.getWorld());
    }

    private Rule rule(Player player, World world) {
        Rule rule = rules.isEmpty() ? null : rules.get(ModWhitelist.normalize(world.getName()));
        return rule == null || player.hasPermission(BYPASS) ? null : rule;
    }

    private void deny(Player player, Cancellable event, String mod) {
        if (mod != null) {
            event.setCancelled(true);
            inform(player, mod);
        }
    }

    private void inform(Player player, String mod) {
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
        if (UNKNOWN.equals(mod)) {
            plugin.messages().notify(player, actionBar, "mods-por-mundo.desconhecido");
        } else {
            plugin.messages().notify(player, actionBar, "mods-por-mundo.bloqueado", "mod", mod);
        }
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
        if (!rules.isEmpty()) {
            Rule rule = rules.get(ModWhitelist.normalize(event.getBlock().getWorld().getName()));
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
