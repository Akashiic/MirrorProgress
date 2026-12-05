package com.akashic.mirrorprogress.guard;

import com.akashic.mirrorprogress.nms.ArsMagicaSpells;
import com.akashic.mirrorprogress.nms.Nms;
import com.akashic.mirrorprogress.nms.NmsException;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.util.AttributeKey;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Bridges the player-initiated abilities that do not go through Bukkit item and block events. */
final class ForgeAbilityHooks {

    private final ModWhitelistGuard guard;
    private final Logger logger;
    private final ClassLoader loader;
    private final Class<?> entityPlayer;
    private final Method bukkitEntity;
    private final Class<?> playHandler;
    private final Field connectedPlayer;
    private final Class<?> proxyPacket;
    private final Method packetPayload;
    private final Method packetHandler;
    private final ForgeModOwners owners;
    private final Object networkRegistry;
    private final Object serverSide;
    private final Method getChannel;
    private final Method channelNames;
    private final AttributeKey<?> channelOwner;
    private final List<Runnable> removers = new ArrayList<>();
    private final Set<Channel> observedChannels = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean reportedFailure;
    private int channelCount = -1;
    private int ticksSinceScan;
    private ArsMagicaSpells arsSpells;
    private Method playerHandle;
    private Method chromaAbilitiesOn;
    private Method chromaSetToPlayer;
    private Method chromaOnRemove;

    ForgeAbilityHooks(ModWhitelistGuard guard, Logger logger) throws ReflectiveOperationException {
        this.guard = guard;
        this.logger = logger;
        loader = Bukkit.getServer().getClass().getClassLoader();
        entityPlayer = load("net.minecraft.entity.player.EntityPlayerMP");
        bukkitEntity = entityPlayer.getMethod("getBukkitEntity");
        playHandler = load("net.minecraft.network.NetHandlerPlayServer");
        connectedPlayer = playerField(playHandler);
        proxyPacket = load("cpw.mods.fml.common.network.internal.FMLProxyPacket");
        packetPayload = proxyPacket.getMethod("payload");
        packetHandler = proxyPacket.getMethod("handler");
        owners = new ForgeModOwners(loader);
        Class<?> registry = load("cpw.mods.fml.common.network.NetworkRegistry");
        Class<?> side = load("cpw.mods.fml.relauncher.Side");
        networkRegistry = registry.getField("INSTANCE").get(null);
        serverSide = side.getField("SERVER").get(null);
        getChannel = registry.getMethod("getChannel", String.class, side);
        channelOwner = (AttributeKey<?>) registry.getField("MOD_CONTAINER").get(null);
        channelNames = registry.getMethod("channelNamesFor", side);
        installChromatiCraft();
    }

    /** ChromatiCraft keeps toggled abilities in the player's data and runs them every tick. */
    private void installChromatiCraft() {
        try {
            Class<?> abilities = load("Reika.ChromatiCraft.Registry.Chromabilities");
            Class<?> ability = load("Reika.ChromatiCraft.API.AbilityAPI$Ability");
            Class<?> player = load("net.minecraft.entity.player.EntityPlayer");
            chromaAbilitiesOn = abilities.getMethod("getAbilitiesOn", player);
            chromaSetToPlayer = abilities.getMethod("setToPlayer", player, boolean.class, ability);
            chromaOnRemove = ability.getMethod("onRemoveFromPlayer", player);
            playerHandle = load(Bukkit.getServer().getClass().getPackageName() + ".entity.CraftPlayer").getMethod("getHandle");
            logger.info("Whitelist: habilidades do ChromatiCraft conectadas.");
        } catch (ClassNotFoundException ignored) {
            // ChromatiCraft is optional.
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            chromaAbilitiesOn = null;
            logger.log(Level.WARNING, "Não foi possível conectar as habilidades do ChromatiCraft à whitelist.", e);
        }
    }

    boolean hasChromatiCraft() {
        return chromaAbilitiesOn != null;
    }

    /** Switches off, as ChromatiCraft itself does, every enabled ability whose mods this world does not allow. */
    void switchOffAbilities(Player player) {
        if (chromaAbilitiesOn == null) {
            return;
        }
        try {
            Object handle = playerHandle.invoke(player);
            for (var entry : ((java.util.Map<?, ?>) chromaAbilitiesOn.invoke(null, handle)).entrySet()) {
                if (!Boolean.TRUE.equals(entry.getValue())) {
                    continue;
                }
                Object ability = entry.getKey();
                Set<String> mods = new java.util.TreeSet<>(owners.ofClass(ability.getClass()));
                mods.add("chromaticraft"); // Every ability runs on ChromatiCraft's engine.
                if (guard.denyAbility(player, player.getWorld(), mods)) {
                    chromaSetToPlayer.invoke(null, handle, false, ability);
                    chromaOnRemove.invoke(ability, handle);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            reportFailure(e);
        }
    }

    void installEvents(Nms nms) {
        try {
            Class<?> spell = load("am2.api.events.SpellCastingEvent$Pre");
            Field caster = spell.getField("caster");
            Field stack = installSpellIdentity(nms, spell);
            registerEvent(spell, event -> player(caster.get(event)) instanceof Player player
                && guard.denyArsSpell(player, allowed -> allowsArsCast(stack, event, player, allowed)));
            logger.info("Whitelist: evento de conjuração do Ars Magica conectado.");
        } catch (ClassNotFoundException ignored) {
            // Ars Magica is optional.
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            arsSpells = null;
            logger.log(Level.WARNING, "Não foi possível conectar o evento de magia do Ars Magica.", e);
        }
        try {
            Class<?> event = load("net.minecraftforge.event.CommandEvent");
            Field command = event.getField("command");
            Field sender = event.getField("sender");
            registerEvent(event, action -> guard.hasAbsoluteRules() && player(sender.get(action)) instanceof Player player
                && guard.denyAbility(player, player.getWorld(), owners.command(command.get(action))));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.log(Level.WARNING, "Não foi possível conectar os comandos Forge à whitelist.", e);
        }
    }

    private Field installSpellIdentity(Nms nms, Class<?> event) {
        if (nms != null) {
            try {
                Field stack = event.getField("stack");
                arsSpells = new ArsMagicaSpells(nms);
                return stack;
            } catch (ReflectiveOperationException | NmsException | RuntimeException | LinkageError e) {
                logger.log(Level.WARNING, "A whitelist não conseguiu identificar magias individuais do Ars Magica.", e);
            }
        }
        return null;
    }

    private boolean allowsArsCast(Field stack, Object event, Player player, Set<String> allowed) {
        if (stack != null) {
            try {
                return arsSpells.allowsCast(stack.get(event), player.getItemInHand(), allowed::contains);
            } catch (ReflectiveOperationException | NmsException | RuntimeException | LinkageError e) {
                reportFailure(e);
            }
        }
        return false;
    }

    String heldSpellKey(ItemStack item) {
        if (arsSpells != null) {
            try {
                return arsSpells.heldKey(item);
            } catch (ReflectiveOperationException | NmsException | RuntimeException | LinkageError e) {
                reportFailure(e);
            }
        }
        return null;
    }

    void refreshChannels() {
        if (!guard.filtersPackets()) {
            channelCount = -1; // Refresh immediately once packets are filtered again.
            return;
        }
        try {
            var names = (Set<?>) channelNames.invoke(networkRegistry, serverSide);
            // Check new registrations on the next tick. A periodic full scan also catches channel replacements.
            if (names.size() == channelCount && ++ticksSinceScan < 20) {
                return;
            }
            channelCount = names.size();
            ticksSinceScan = 0;
            for (Object name : names) {
                if (name instanceof String channel && !systemChannel(channel)) {
                    try {
                        watchChannel(channel);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        reportFailure(e);
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            reportFailure(e);
        }
    }

    private void watchChannel(String name) throws ReflectiveOperationException {
        Channel channel = (Channel) getChannel.invoke(networkRegistry, name, serverSide);
        if (channel == null || observedChannels.contains(channel)) {
            return;
        }
        String owner = owners.modId(channel.attr(channelOwner).get());
        if (owner == null || !ForgeModOwners.SYSTEM_MODS.contains(owner)) {
            register(channel.pipeline(), "fml:outbound", "mirrorprogress:whitelist", packet -> {
                if (!guard.filtersPackets() || !proxyPacket.isInstance(packet)) {
                    return false;
                }
                Object handler = packetHandler.invoke(packet);
                if (!playHandler.isInstance(handler) || !(player(connectedPlayer.get(handler)) instanceof Player player)
                    || !guard.denyForgePacket(player, owner == null ? ModWhitelistGuard.UNKNOWN : owner)) {
                    return false;
                }
                ((ByteBuf) packetPayload.invoke(packet)).release();
                return true;
            });
        }
        observedChannels.add(channel);
    }

    private static boolean systemChannel(String channel) {
        return channel.startsWith("FML") || channel.startsWith("MC|") || channel.equals("FORGE")
            || channel.equals("REGISTER") || channel.equals("UNREGISTER");
    }

    Set<String> loadedMods() {
        return owners.loaded();
    }

    boolean denyEntity(Player player, World world, Entity target) {
        try {
            return guard.denyAbility(player, world, owners.entity(target));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            reportFailure(e);
            return false;
        }
    }

    private void registerEvent(Class<?> type, ActionFilter filter) throws ReflectiveOperationException {
        Class<?> listenerType = load("cpw.mods.fml.common.eventhandler.IEventListener");
        Class<?> priorityType = load("cpw.mods.fml.common.eventhandler.EventPriority");
        Object highest = priorityType.getField("HIGHEST").get(null);
        Object eventBus = load("net.minecraftforge.common.MinecraftForge").getField("EVENT_BUS").get(null);
        Field id = eventBus.getClass().getDeclaredField("busID");
        id.setAccessible(true);
        int busId = id.getInt(eventBus);
        Object sample = type.getConstructor().newInstance(); // Forge supplies the zero-argument constructor.
        Object listeners = type.getDeclaredMethod("getListenerList").invoke(sample);
        Method canceled = type.getMethod("isCanceled");
        Method cancel = type.getMethod("setCanceled", boolean.class);
        Object listener = Proxy.newProxyInstance(loader, new Class<?>[]{listenerType}, (proxy, method, args) ->
            switch (method.getName()) {
                case "invoke" -> {
                    try {
                        Object event = args[0];
                        if (guard.hasRules() && type.isInstance(event) && Bukkit.isPrimaryThread()
                            && !(Boolean) canceled.invoke(event) && filter.deny(event)) {
                            cancel.invoke(event, true);
                        }
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        reportFailure(e);
                    }
                    yield null;
                }
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> "MirrorProgress: " + type.getName();
                default -> throw new UnsupportedOperationException(method.getName());
            });
        Method unregister = listeners.getClass().getMethod("unregister", int.class, listenerType);
        listeners.getClass().getMethod("register", int.class, priorityType, listenerType)
            .invoke(listeners, busId, highest, listener);
        removers.add(() -> {
            try {
                unregister.invoke(listeners, busId, listener);
            } catch (ReflectiveOperationException e) {
                logger.log(Level.WARNING, "Não foi possível desconectar o evento " + type.getName() + ".", e);
            }
        });
    }

    private void register(ChannelPipeline pipeline, String after, String name, ActionFilter filter) {
        var handler = new ChannelInboundHandlerAdapter() {
            @Override
            public void channelRead(ChannelHandlerContext ctx, Object packet) {
                try {
                    if (guard.hasRules() && Bukkit.isPrimaryThread() && filter.deny(packet)) {
                        return;
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    reportFailure(e);
                }
                ctx.fireChannelRead(packet);
            }
        };
        pipeline.addAfter(after, name, handler);
        removers.add(() -> {
            if (pipeline.context(handler) != null) {
                pipeline.remove(handler);
            }
        });
    }

    void close() {
        for (Runnable remove : removers.reversed()) {
            try {
                remove.run();
            } catch (RuntimeException | LinkageError e) {
                logger.log(Level.WARNING, "Não foi possível desconectar uma regra de habilidades.", e);
            }
        }
        removers.clear();
        observedChannels.clear();
    }

    private Object player(Object entity) throws ReflectiveOperationException {
        return entityPlayer.isInstance(entity) ? bukkitEntity.invoke(entity) : null;
    }

    private Class<?> load(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Field playerField(Class<?> handler) throws NoSuchFieldException {
        try {
            return handler.getField("field_147369_b");
        } catch (NoSuchFieldException ignored) {
            return handler.getField("playerEntity");
        }
    }

    private void reportFailure(Throwable error) {
        if (!reportedFailure) {
            reportedFailure = true;
            logger.log(Level.WARNING, "Falha ao verificar a origem de uma ação Forge.", error);
        }
    }

    @FunctionalInterface
    private interface ActionFilter {
        boolean deny(Object packet) throws ReflectiveOperationException;
    }

}
