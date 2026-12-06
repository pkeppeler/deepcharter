package io.github.pkeppeler.deepcharter.test.support;

import java.util.BitSet;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.DataLayer;
import org.jspecify.annotations.Nullable;

/**
 * The block light sections {@code LightSync} sent a watched player, per chunk (fed by {@code LightSyncSendMixin}). Inert until a test
 * {@link #watch}es a player, and it forgets the player on {@link #unwatch}.
 */
public final class LightSyncSends {
    private static final Map<UUID, Map<Long, BitSet>> SENT = new ConcurrentHashMap<>();
    /** The block light of each section in the last packet that carried it, by player, chunk and section. */
    private static final Map<UUID, Map<Long, Map<Integer, byte[]>>> LAST = new ConcurrentHashMap<>();

    private LightSyncSends() {}

    public static void watch(UUID player) {
        SENT.put(player, new ConcurrentHashMap<>());
        LAST.put(player, new ConcurrentHashMap<>());
    }

    public static void unwatch(UUID player) {
        SENT.remove(player);
        LAST.remove(player);
    }

    /**
     * The block light of the section, counted from the lowest, in the last packet {@code LightSync} sent the player for
     * {@code chunk} that carried it: all zeros for a section sent empty, null if none carried it.
     */
    public static byte @Nullable [] lastBlockLight(UUID player, ChunkPos chunk, int section) {
        Map<Long, Map<Integer, byte[]>> chunks = LAST.get(player);
        if (chunks == null) {
            throw new IllegalStateException("player " + player + " is not watched");
        }
        Map<Integer, byte[]> sections = chunks.get(chunk.pack());
        return sections == null ? null : sections.get(section);
    }

    /** The light sections, counted from the lowest, that a packet to the player for {@code chunk} carried, empty or not. */
    public static BitSet sectionsCarried(UUID player, ChunkPos chunk) {
        Map<Long, BitSet> chunks = SENT.get(player);
        if (chunks == null) {
            throw new IllegalStateException("player " + player + " is not watched");
        }
        BitSet sections = chunks.get(chunk.pack());
        if (sections == null) {
            return new BitSet();
        }
        synchronized (sections) {
            return (BitSet) sections.clone();
        }
    }

    /** Called by the mixin: {@code LightSync} sends {@code light} to {@code player}. */
    public static void record(ServerPlayer player, ClientboundLightUpdatePacket light) {
        Map<Long, BitSet> chunks = SENT.get(player.getUUID());
        if (chunks == null) {
            return;
        }
        ClientboundLightUpdatePacketData data = light.lightData();
        BitSet sections = chunks.computeIfAbsent(new ChunkPos(light.x(), light.z()).pack(), key -> new BitSet());
        synchronized (sections) {
            sections.or(data.blockYMask());
            sections.or(data.emptyBlockYMask());
        }
        Map<Long, Map<Integer, byte[]>> lastByChunk = LAST.get(player.getUUID());
        if (lastByChunk == null) {
            return;
        }
        Map<Integer, byte[]> last = lastByChunk.computeIfAbsent(
                new ChunkPos(light.x(), light.z()).pack(), key -> new ConcurrentHashMap<>());
        // The packet lists the data of the set bits of the mask, lowest first.
        Iterator<byte[]> updates = data.blockUpdates().iterator();
        for (int i = data.blockYMask().nextSetBit(0);
                i >= 0;
                i = data.blockYMask().nextSetBit(i + 1)) {
            last.put(i, updates.next().clone());
        }
        for (int i = data.emptyBlockYMask().nextSetBit(0);
                i >= 0;
                i = data.emptyBlockYMask().nextSetBit(i + 1)) {
            last.put(i, new byte[DataLayer.SIZE]);
        }
    }
}
