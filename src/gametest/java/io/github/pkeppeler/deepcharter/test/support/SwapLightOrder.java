package io.github.pkeppeler.deepcharter.test.support;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Sets when the light of a swap's carve is published, against the packets that carry it, for the chunk of a lamp the
 * carve takes away (#2700). The light engine is held from the carve, so it publishes nowhere but where {@link Order}
 * says, all in one server tick. Fed by {@code SwapLightCarveMixin}, {@code SwapLightResendMixin} and {@code
 * SwapLightPacketMixin}. Server thread only.
 */
public final class SwapLightOrder {
    /** Where the carve's light is published. */
    public enum Order {
        /** After the carved chunk is sent and recorded: the engine is late. */
        AFTER_THE_SEND,
        /** After the carved chunk's packet is built, before the rider is recorded to hold it. */
        BETWEEN_PACKET_AND_RECORD,
        /** After the print is taken, before the packet is built, so the packet is newer than its print. */
        BETWEEN_PRINT_AND_PACKET,
        /**
         * As {@link #AFTER_THE_SEND}, and then the lamp is put back and published between the build and the record of
         * the first light packet of the chunk.
         */
        LAMP_BACK_UNDER_THE_LIGHT_PACKET
    }

    /** The longest the server thread waits for the released engine to publish. */
    private static final long PUBLISH_NANOS = 10_000_000_000L;

    private static final class Script {
        final ServerLevel level;
        final BlockPos lamp;
        final Order order;
        boolean held;
        /** Whether the light was published where the order says. */
        boolean happened;

        Script(ServerLevel level, BlockPos lamp, Order order) {
            this.level = level;
            this.lamp = lamp;
            this.order = order;
        }
    }

    private static final Map<ChunkPos, Script> SCRIPTS = new HashMap<>();

    private SwapLightOrder() {}

    /** Orders the light of the next carve of the chunk of {@code lamp}; forgotten, and released, when the test ends. */
    public static void set(GameTestHelper helper, ServerLevel level, BlockPos lamp, Order order) {
        ChunkPos chunk = ChunkPos.containing(lamp);
        SCRIPTS.put(chunk, new Script(level, lamp, order));
        TestCleanups.onFinish(helper, () -> {
            abandon(SCRIPTS.remove(chunk));
        });
    }

    /** Whether the carve's light was published where its {@link Order} says. */
    public static boolean happened(BlockPos lamp) {
        Script script = SCRIPTS.get(ChunkPos.containing(lamp));
        return script != null && script.happened;
    }

    /** A crossing is about to carve the chunk. */
    public static void carving(ServerLevel level, ChunkPos chunk) {
        Script script = script(level, chunk);
        if (script != null) {
            LightThreadHold.of(level.getChunkSource().getLightEngine()).deepcharter$hold();
            script.held = true;
        }
    }

    /** A packet of the chunk's light is about to be built, its print taken. */
    public static void building(ServerLevel level, ChunkPos chunk) {
        Script script = script(level, chunk);
        if (script != null && script.held && script.order == Order.BETWEEN_PRINT_AND_PACKET) {
            publish(script, 0);
        }
    }

    /** A rider is about to be recorded to hold the seam packet of the chunk. */
    public static void recordingSeam(ServerLevel level, ChunkPos chunk) {
        Script script = script(level, chunk);
        if (script != null && script.held && script.order == Order.BETWEEN_PACKET_AND_RECORD) {
            publish(script, 0);
        }
    }

    /**
     * The crossing is over, however it ended: an engine still held, because no resend released it, runs again. A held
     * engine must not outlast the tick: every test in the level waits on it.
     */
    public static void crossed() {
        SCRIPTS.values().forEach(SwapLightOrder::abandon);
    }

    private static void abandon(@org.jspecify.annotations.Nullable Script script) {
        if (script != null && script.held) {
            script.held = false;
            LightThreadHold.of(script.level.getChunkSource().getLightEngine()).deepcharter$release();
        }
    }

    /** The carved chunks are sent: an engine still held runs again. */
    public static void release(ServerLevel level, ChunkPos chunk) {
        Script script = script(level, chunk);
        if (script != null && script.held) {
            script.held = false;
            LightThreadHold.of(level.getChunkSource().getLightEngine()).deepcharter$release();
            if (script.order == Order.AFTER_THE_SEND) {
                script.happened = true;
            }
        }
    }

    /** A light packet of the chunk is built and sent, and not yet recorded. */
    public static void recordingLight(ServerLevel level, ChunkPos chunk) {
        Script script = script(level, chunk);
        if (script != null && !script.happened && script.order == Order.LAMP_BACK_UNDER_THE_LIGHT_PACKET) {
            level.setBlock(script.lamp, Blocks.GLOWSTONE.defaultBlockState(), Block.UPDATE_ALL);
            publish(script, 15);
        }
    }

    private static @org.jspecify.annotations.Nullable Script script(ServerLevel level, ChunkPos chunk) {
        Script script = SCRIPTS.get(chunk);
        return script != null && script.level == level ? script : null;
    }

    /**
     * Releases the engine and waits until it has published {@code light} at the lamp. The light thread needs nothing
     * from the server thread for a block's light, so this thread may wait on what it publishes.
     */
    private static void publish(Script script, int light) {
        script.held = false;
        script.happened = true;
        ServerLevel level = script.level;
        LightThreadHold.of(level.getChunkSource().getLightEngine()).deepcharter$release();
        long end = System.nanoTime() + PUBLISH_NANOS;
        // light-wait-ok: inside one crossing tick, which a Deadline's poll on a later tick cannot reach
        while (level.getBrightness(LightLayer.BLOCK, script.lamp) != light) {
            if (System.nanoTime() > end) {
                throw new IllegalStateException("the light engine did not publish " + light + " at " + script.lamp);
            }
            level.getChunkSource().getLightEngine().tryScheduleUpdate();
            Thread.onSpinWait();
        }
    }
}
