package io.github.pkeppeler.deepcharter.client.layer;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.lighting.LevelLightEngine;

/**
 * Keeps the client's light right for a block the server changes while light it was sent earlier is still queued
 * (#1890, ADR 0155). The client sets a packet's blocks at once but queues its light, ten packets a frame ({@code
 * ClientLevel.pollLightUpdates}), and the server read that light before the change. When it is applied it replaces
 * what the client's light engine made of the change, and a chunk whose light is still queued has its light off, so the
 * engine drops a check in it outright ({@code checkNode} returns while the section stores no light). Vanilla sends
 * light packets only to players at the edge of their view, so nothing corrects the client.
 *
 * <p>So a block the server sets while the queue holds anything is checked again from the back of the queue: the queue
 * runs in order, so the check runs after every light the client was sent before the change, and recomputes the block's
 * light from what the client then holds, as the server's engine did. Blocks set one after another, with nothing else
 * queued between them, share one entry.
 *
 * <p>Client thread only. A level's open batch goes with the level.
 */
public final class LightQueueRecheck {
    /** The batch at the back of each level's queue, which a block set now joins; none once anything else is queued. */
    private static final Map<ClientLevel, LongSet> OPEN = new WeakHashMap<>();

    private LightQueueRecheck() {}

    /**
     * Queues a check of {@code pos} behind the light {@code level} holds queued, when it holds any.
     *
     * @param queueEmpty whether the level's light queue is empty: then the engine's own check of the block stands
     */
    public static void serverSet(ClientLevel level, BlockPos pos, boolean queueEmpty) {
        if (queueEmpty) {
            return;
        }
        LongSet open = OPEN.get(level);
        if (open == null) {
            LongSet batch = new LongOpenHashSet();
            level.queueLightUpdate(() -> check(level, batch));
            OPEN.put(level, batch); // after the queueing, which closes the batch before it
            open = batch;
        }
        open.add(pos.asLong());
    }

    /** Something else joined the level's queue: a block set after it must be checked after it too. */
    public static void queued(ClientLevel level) {
        var _ = OPEN.remove(level);
    }

    private static void check(ClientLevel level, LongSet batch) {
        OPEN.remove(level, batch);
        LevelLightEngine engine = level.getLightEngine();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        batch.forEach(packed -> engine.checkBlock(pos.set(packed)));
    }
}
