package com.akashic.mirrorprogress.guard;

import com.akashic.mirrorprogress.config.ModWhitelist;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Bridges the player-initiated abilities that do not go through Bukkit item and block events. */
final class ForgeAbilityHooks {

    private static final String AM2_CHANNEL = "AM2DataTunnel";
    private static final String AM2_MOD = "arsmagica2";
    private static final Set<String> SYSTEM_MODS = Set.of("minecraft", "forge", "fml", "mcp", "crucible");

    private final ModWhitelistGuard guard;
    private final Logger logger;
    private final ClassLoader loader;
    private final Class<?> entityPlayer;
    private final Method bukkitEntity;
    private final Class<?> playHandler;
    private final Field connectedPlayer;
    private final Class<?> proxyPacket;
    private final Method packetPayload;
    private final Class<?> indexedCodec;
    private final Object networkRegistry;
    private final Object serverSide;
    private final Method getChannel;
    private final AttributeKey<?> channelOwner;
    private final AttributeKey<?> netHandler;
    private final Method getModId;
    private final List<Runnable> removers = new ArrayList<>();
    private final Set<String> rawChannels = new HashSet<>();
    private boolean reportedFailure;
    private int affinityPacket = -1;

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
        indexedCodec = load("cpw.mods.fml.common.network.FMLIndexedMessageToMessageCodec");
        Class<?> registry = load("cpw.mods.fml.common.network.NetworkRegistry");
        Class<?> side = load("cpw.mods.fml.relauncher.Side");
        networkRegistry = registry.getField("INSTANCE").get(null);
        serverSide = side.getField("SERVER").get(null);
        getChannel = registry.getMethod("getChannel", String.class, side);
        channelOwner = (AttributeKey<?>) registry.getField("MOD_CONTAINER").get(null);
        netHandler = (AttributeKey<?>) registry.getField("NET_HANDLER").get(null);
        getModId = load("cpw.mods.fml.common.ModContainer").getMethod("getModId");
    }

    void installDefaults() {
        try {
            Class<?> spell = load("am2.api.events.SpellCastingEvent$Pre");
            Field caster = spell.getField("caster");
            registerEvent(spell, AM2_MOD, caster::get);
            logger.info("Whitelist: evento de conjuração do Ars Magica conectado.");
        } catch (ClassNotFoundException ignored) {
            // Ars Magica is optional.
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.log(Level.WARNING, "Não foi possível conectar o evento de magia do Ars Magica.", e);
        }
        try {
            Class<?> packetIds = load("am2.network.AMPacketIDs");
            affinityPacket = packetIds.getField("AFFINITY_ACTIVATE").getInt(null) & 255;
            attachRawChannel(AM2_CHANNEL, false);
        } catch (ClassNotFoundException | NoSuchFieldException ignored) {
            // The mod or its affinity shortcut is absent.
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.log(Level.WARNING, "Não foi possível conectar o atalho de afinidade do Ars Magica.", e);
        }
        attachDecoded("witchery", "witchery", "com.emoniph.witchery.network.", Set.of(
            "PacketSelectPlayerAbility", "PacketHowl", "PacketSpellPrepared", "PacketClearFallDamage"));
        try {
            Class<?> chant = load("com.emoniph.witchery.common.ChantCommand");
            Class<?> event = load("net.minecraftforge.event.CommandEvent");
            Field command = event.getField("command");
            Field sender = event.getField("sender");
            registerEvent(event, "witchery", action -> chant.isInstance(command.get(action)) ? sender.get(action) : null);
            logger.info("Whitelist: comando de encantamento do Witchery conectado.");
        } catch (ClassNotFoundException ignored) {
            // Witchery is optional.
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.log(Level.WARNING, "Não foi possível conectar o comando de encantamento do Witchery.", e);
        }
        attachDecoded("mo_channel", "mo", "matteroverdrive.network.packet.server.", Set.of(
            "PacketBioticActionKey", "PacketAndroidChangeAbility", "PacketUnlockBioticStat",
            "PacketResetBioStats", "PacketTeleportPlayer", "PacketDigBlock"));
    }

    void installConfigured(Set<String> channels) {
        for (String channel : channels) {
            try {
                attachRawChannel(channel, true);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                logger.log(Level.WARNING, "Não foi possível conectar o canal de ações '" + channel + "'.", e);
            }
        }
    }

    private void attachRawChannel(String name, boolean configured) throws ReflectiveOperationException {
        if (rawChannels.contains(name)) {
            return;
        }
        Channel channel = channel(name);
        String mod = owner(channel);
        if (mod == null) {
            if (configured) {
                logger.warning("Canal de ações ausente ou sem mod responsável: " + name);
            }
            return;
        }
        register(channel.pipeline(), "fml:outbound", "mirrorprogress:acoes", (ctx, packet) -> {
            if (!proxyPacket.isInstance(packet)) {
                return false;
            }
            ByteBuf payload = (ByteBuf) packetPayload.invoke(packet);
            if (!payload.isReadable()) {
                return false;
            }
            int id = payload.getUnsignedByte(payload.readerIndex());
            boolean affinity = AM2_CHANNEL.equals(name) && AM2_MOD.equals(mod) && id == affinityPacket;
            if ((affinity || guard.isConfiguredAction(name, id)) && denyFromChannel(ctx, mod)) {
                payload.release();
                return true;
            }
            return false;
        });
        rawChannels.add(name);
        logger.info("Whitelist: canal de ações " + name + " (" + mod + ") conectado.");
    }

    private void attachDecoded(String name, String mod, String prefix, Set<String> actions) {
        try {
            Channel channel = channel(name);
            if (!mod.equals(owner(channel))) {
                return;
            }
            ChannelPipeline pipeline = channel.pipeline();
            String codec = pipeline.toMap().entrySet().stream()
                .filter(entry -> indexedCodec.isInstance(entry.getValue()))
                .map(java.util.Map.Entry::getKey).findFirst().orElseThrow();
            register(pipeline, codec, "mirrorprogress:habilidades", (ctx, packet) -> {
                String type = packet.getClass().getName();
                return type.startsWith(prefix) && actions.contains(type.substring(prefix.length()))
                    && denyFromChannel(ctx, mod);
            });
            logger.info("Whitelist: habilidades de " + mod + " conectadas.");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.log(Level.WARNING, "Não foi possível conectar as habilidades de " + mod + ".", e);
        }
    }

    private void registerEvent(Class<?> type, String mod, EventPlayer player) throws ReflectiveOperationException {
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
                        if (type.isInstance(event) && !(Boolean) canceled.invoke(event) && Bukkit.isPrimaryThread()
                            && deny(player.entity(event), mod)) {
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

    private void register(ChannelPipeline pipeline, String after, String name, PacketFilter filter) {
        var handler = new ChannelInboundHandlerAdapter() {
            @Override
            public void channelRead(ChannelHandlerContext ctx, Object packet) {
                try {
                    if (Bukkit.isPrimaryThread() && filter.deny(ctx, packet)) {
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
    }

    private boolean denyFromChannel(ChannelHandlerContext ctx, String mod) throws ReflectiveOperationException {
        Object handler = ctx.channel().attr(netHandler).get();
        return playHandler.isInstance(handler) && deny(connectedPlayer.get(handler), mod);
    }

    private boolean deny(Object entity, String mod) throws ReflectiveOperationException {
        return entityPlayer.isInstance(entity) && bukkitEntity.invoke(entity) instanceof Player player
            && guard.denyAbility(player, mod);
    }

    private Channel channel(String name) throws ReflectiveOperationException {
        return (Channel) getChannel.invoke(networkRegistry, name, serverSide);
    }

    private String owner(Channel channel) throws ReflectiveOperationException {
        Object container = channel == null ? null : channel.attr(channelOwner).get();
        if (container == null) {
            return null;
        }
        String mod = ModWhitelist.normalize((String) getModId.invoke(container));
        return SYSTEM_MODS.contains(mod) ? null : mod;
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
            logger.log(Level.WARNING, "Falha ao verificar uma habilidade de mod.", error);
        }
    }

    @FunctionalInterface
    private interface PacketFilter {
        boolean deny(ChannelHandlerContext ctx, Object packet) throws ReflectiveOperationException;
    }

    @FunctionalInterface
    private interface EventPlayer {
        Object entity(Object event) throws ReflectiveOperationException;
    }
}
