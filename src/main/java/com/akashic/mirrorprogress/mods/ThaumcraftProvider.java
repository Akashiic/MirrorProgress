package com.akashic.mirrorprogress.mods;

import com.akashic.mirrorprogress.nms.Nms;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.bukkit.entity.Player;

/**
 * Thaumcraft 4 research: completed research, discovered aspects and their pools, scanned objects/entities/phenomena
 * and warp. Thaumcraft keeps it in memory by player name ({@code PlayerKnowledge}) and in its own
 * {@code <name>.thaum} file, not in the player NBT, so it gets its own provider.
 *
 * <p>It uses Thaumcraft's own code for everything: {@code ResearchManager.savePlayerData} writes the exact file
 * Thaumcraft would write (captured as Base64), {@code loadPlayerData} reads it back after {@code wipePlayerKnowledge}.
 * A group the player never visited starts like a new Thaumcraft player: primal aspects plus the auto-unlocked
 * research. The client is then sent the same packets Thaumcraft sends at login, so the Thaumonomicon updates at once.
 */
public final class ThaumcraftProvider implements ModDataProvider {

    private static final String KEY = "conhecimento";

    private final Nms nms;
    private final Path tempDir;
    private final Method save;
    private final Method load;
    private final Method knowledge;
    private final Method wipe;
    private final Field warpCount;
    private final Method completeUnsaved;
    private final Method addPrimals;
    private final Method setAspectPool;
    private final Method aspectByKey;
    private final Object network;
    private final Method sendTo;
    private final List<Constructor<?>> playerPackets;
    private final Constructor<?> wipePacket;
    private final Constructor<?> warpPacket;
    private final Object proxyHolder;

    private ThaumcraftProvider(Nms nms, Path tempDir) throws ReflectiveOperationException {
        this.nms = nms;
        this.tempDir = tempDir;
        ClassLoader loader = nms.serverLoader();
        Class<?> player = Class.forName("net.minecraft.entity.player.EntityPlayer", false, loader);
        Class<?> playerMp = Class.forName("net.minecraft.entity.player.EntityPlayerMP", false, loader);
        Class<?> manager = Class.forName("thaumcraft.common.lib.research.ResearchManager", true, loader);
        save = manager.getMethod("savePlayerData", player, File.class, File.class);
        load = manager.getMethod("loadPlayerData", player, File.class, File.class, boolean.class);
        completeUnsaved = manager.getMethod("completeResearchUnsaved", String.class, String.class);
        Class<?> thaumcraft = Class.forName("thaumcraft.common.Thaumcraft", true, loader);
        proxyHolder = thaumcraft.getField("proxy").get(null);
        knowledge = proxyHolder.getClass().getMethod("getPlayerKnowledge");
        Class<?> knowledgeClass = knowledge.getReturnType();
        wipe = knowledgeClass.getMethod("wipePlayerKnowledge", String.class);
        warpCount = knowledgeClass.getField("warpCount");
        addPrimals = knowledgeClass.getMethod("addDiscoveredPrimalAspects", String.class);
        Class<?> aspect = Class.forName("thaumcraft.api.aspects.Aspect", true, loader);
        setAspectPool = knowledgeClass.getMethod("setAspectPool", String.class, aspect, short.class);
        aspectByKey = aspect.getMethod("getAspect", String.class);
        network = Class.forName("thaumcraft.common.lib.network.PacketHandler", true, loader).getField("INSTANCE").get(null);
        Class<?> message = Class.forName("cpw.mods.fml.common.network.simpleimpl.IMessage", false, loader);
        sendTo = network.getClass().getMethod("sendTo", message, playerMp);
        String packets = "thaumcraft.common.lib.network.playerdata.";
        wipePacket = Class.forName(packets + "PacketSyncWipe", true, loader).getConstructor();
        playerPackets = List.of(
            Class.forName(packets + "PacketSyncResearch", true, loader).getConstructor(player),
            Class.forName(packets + "PacketSyncScannedItems", true, loader).getConstructor(player),
            Class.forName(packets + "PacketSyncScannedEntities", true, loader).getConstructor(player),
            Class.forName(packets + "PacketSyncScannedPhenomena", true, loader).getConstructor(player),
            Class.forName(packets + "PacketSyncAspects", true, loader).getConstructor(player));
        warpPacket = Class.forName(packets + "PacketSyncWarp", true, loader).getConstructor(player, byte.class);
    }

    /** The provider, or null when Thaumcraft is not installed. */
    public static ThaumcraftProvider detect(Nms nms, Path dataFolder) {
        try {
            return new ThaumcraftProvider(nms, dataFolder.resolve("tmp"));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return null;
        }
    }

    @Override
    public String id() {
        return "thaumcraft";
    }

    @Override
    public String describe() {
        return "Thaumcraft (pesquisas, aspectos, escaneados e warp)";
    }

    @Override
    public Map<String, String> capture(Player player) throws Exception {
        Files.createDirectories(tempDir);
        Path file = tempDir.resolve(player.getUniqueId() + ".thaum");
        Path backup = tempDir.resolve(player.getUniqueId() + ".thaumbak");
        try {
            save.invoke(null, nms.handle(player), file.toFile(), backup.toFile());
            if (!Files.isRegularFile(file)) {
                throw new IllegalStateException("o Thaumcraft não gravou as pesquisas de " + player.getName());
            }
            return Map.of(KEY, Base64.getEncoder().encodeToString(Files.readAllBytes(file)));
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(backup);
        }
    }

    @Override
    public void apply(Player player, Map<String, String> data, boolean verify) throws Exception {
        Object entity = nms.handle(player);
        String name = player.getName();
        Object pk = knowledge.invoke(proxyHolder);
        wipe.invoke(pk, name);
        ((Map<?, ?>) warpCount.get(pk)).remove(name);

        String encoded = data == null ? null : data.get(KEY);
        Files.createDirectories(tempDir);
        Path file = tempDir.resolve(player.getUniqueId() + ".thaum");
        Path backup = tempDir.resolve(player.getUniqueId() + ".thaumbak");
        try {
            Files.deleteIfExists(backup);
            if (encoded != null) {
                Files.write(file, Base64.getDecoder().decode(encoded));
            } else {
                Files.deleteIfExists(file);
            }
            load.invoke(null, entity, file.toFile(), backup.toFile(), false);
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(backup);
        }
        if (encoded == null) {
            startLikeNewPlayer(name, pk);
        }
        sync(entity);
        if (encoded != null) {
            // After the login packets, which re-roll the aspect pools on the server (found on the real server),
            // put the saved amounts back and send the aspects once more.
            restoreAspectPools(name, pk, nms.fromBase64(encoded));
            sendTo.invoke(network, playerPackets.getLast().newInstance(entity), entity);
        }

        if (verify && encoded != null) {
            Object expected = nms.fromBase64(encoded);
            Object actual = nms.fromBase64(capture(player).get(KEY));
            if (!expected.equals(actual)) {
                String want = String.valueOf(expected);
                String got = String.valueOf(actual);
                throw new VerificationException("o Thaumcraft não carregou as pesquisas por inteiro (esperado "
                    + want.substring(0, Math.min(400, want.length())) + ", ficou "
                    + got.substring(0, Math.min(400, got.length())) + ")");
            }
        }
    }

    /**
     * Puts every aspect pool back to its saved amount. Found on the real server: Thaumcraft reloads the research,
     * scans and warp exactly, but its login sync packets re-roll the research-point pools.
     */
    private void restoreAspectPools(String name, Object pk, Object saved) throws Exception {
        for (Object entry : nms.compoundList(saved, "THAUMCRAFT.ASPECTS")) {
            Object aspect = aspectByKey.invoke(null, nms.getString(entry, "key"));
            if (aspect != null) {
                setAspectPool.invoke(pk, name, aspect, nms.getShort(entry, "amount"));
            }
        }
    }

    /** What Thaumcraft gives a new player: the primal aspects and every auto-unlocked research. */
    private void startLikeNewPlayer(String name, Object pk) throws ReflectiveOperationException {
        addPrimals.invoke(pk, name);
        ClassLoader loader = nms.serverLoader();
        Map<?, ?> categories = (Map<?, ?>) Class.forName("thaumcraft.api.research.ResearchCategories", true, loader)
            .getField("researchCategories").get(null);
        for (Object category : categories.values()) {
            Map<?, ?> research = (Map<?, ?>) category.getClass().getField("research").get(category);
            for (Object item : research.values()) {
                if ((Boolean) item.getClass().getMethod("isAutoUnlock").invoke(item)) {
                    completeUnsaved.invoke(null, name, (String) item.getClass().getField("key").get(item));
                }
            }
        }
    }

    /** The packets Thaumcraft sends at login, so the client's Thaumonomicon and warp match at once. */
    private void sync(Object entity) throws ReflectiveOperationException {
        sendTo.invoke(network, wipePacket.newInstance(), entity);
        for (Constructor<?> packet : playerPackets) {
            sendTo.invoke(network, packet.newInstance(entity), entity);
        }
        for (byte type = 0; type <= 2; type++) {
            sendTo.invoke(network, warpPacket.newInstance(entity, type), entity);
        }
    }
}
