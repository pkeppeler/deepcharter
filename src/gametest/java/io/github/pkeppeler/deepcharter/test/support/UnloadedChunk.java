package io.github.pkeppeler.deepcharter.test.support;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * One trip of a far chunk through "loaded, unloaded, loaded again", for a test of what a query that sees only loaded chunks gets wrong
 * (m2-rules.md: never gate gameplay on an entity query). A GameTest cannot reload the world, so the chunk stops being forced, the test
 * waits until it is not loaded (which saves it with its entities), and a force loads it again.
 *
 * <p>The test method calls {@link #cycle} and gives itself {@code 2 * FarChunks.AWAIT_BUDGET_TICKS} ticks, plus the test's own work.
 * Claim the column in {@code TestSiteTable}: the chunk is left forced.
 */
public final class UnloadedChunk {
    private UnloadedChunk() {}

    /**
     * What the test does at each stage. Every stage runs on the server thread, in one tick.
     *
     * @param whileLoaded     runs once the chunk ticks and its saved entities have loaded: put the entities there
     * @param whileUnloaded   runs once the chunk is not loaded: ask the question that must not depend on it
     * @param backWhen        holds once the chunk's entities have loaded again
     * @param backWhat        what {@code backWhen} waits for and what is there instead, named in the failure after {@link FarChunks#WAIT_SECONDS} seconds
     * @param afterReload     runs once {@code backWhen} holds: check what loading did, and clean up
     */
    public record Stages(
            Runnable whileLoaded,
            Runnable whileUnloaded,
            BooleanSupplier backWhen,
            Supplier<String> backWhat,
            Runnable afterReload) {}

    /** Call from the test method, which succeeds when the last stage returns. */
    public static void cycle(GameTestHelper helper, ServerLevel level, BlockPos far, Stages stages) {
        cycle(helper, level, far, () -> true, stages);
    }

    /**
     * As {@link #cycle}, but the first stage also waits until {@code firstReady}, asked once the chunk's entities are
     * read.
     */
    public static void cycle(
            GameTestHelper helper, ServerLevel level, BlockPos far, BooleanSupplier firstReady, Stages stages) {
        int chunkX = far.getX() >> 4;
        int chunkZ = far.getZ() >> 4;
        ChunkPos chunk = new ChunkPos(chunkX, chunkZ);
        int[] phase = {0};
        FarChunks.Deadline[] by = {null};
        TestTicks.each(helper, () -> {
            switch (phase[0]) {
                case 1 -> {
                    // A chunk can tick before its entities are read, and an unload in that window keeps them all.
                    boolean read = level.areEntitiesLoaded(chunk.pack()) && firstReady.getAsBoolean();
                    by[0].await(
                            helper,
                            level,
                            read,
                            () -> "the entities of chunk " + chunk + " in " + level.dimension()
                                    + ", which the first stage waits for, were still not loaded, or its own condition never held"
                                    + " (look for \"Failed to read chunk\" in the log)");
                    if (read) {
                        stages.whileLoaded().run();
                        FarChunks.release(helper, level, chunkX, chunkZ);
                        by[0] = FarChunks.deadline();
                        phase[0] = 2;
                    }
                }
                case 2 -> {
                    if (by[0].awaitUnloaded(helper, level, chunkX, chunkZ)) {
                        // Gone from the chunk source is not yet gone from the entity manager: another holder that let
                        // go late in this tick leaves the entities in memory until the manager's next tick.
                        boolean gone = !level.areEntitiesLoaded(chunk.pack());
                        by[0].await(
                                helper,
                                level,
                                gone,
                                () -> "the entities of chunk " + chunk + " in " + level.dimension()
                                        + " were not unloaded");
                        if (gone) {
                            stages.whileUnloaded().run();
                            FarChunks.force(helper, level, chunkX, chunkZ);
                            by[0] = FarChunks.deadline();
                            phase[0] = 3;
                        }
                    }
                }
                case 3 -> {
                    boolean back = stages.backWhen().getAsBoolean();
                    by[0].await(
                            helper,
                            level,
                            back,
                            () -> "the chunk's entities did not load again: "
                                    + stages.backWhat().get());
                    if (back) {
                        phase[0] = 4;
                        stages.afterReload().run();
                        helper.succeed();
                    }
                }
                default -> {}
            }
        });
        FarChunks.awaitEntityTicking(helper, level, far, () -> {
            by[0] = FarChunks.deadline();
            phase[0] = 1;
        });
    }
}
