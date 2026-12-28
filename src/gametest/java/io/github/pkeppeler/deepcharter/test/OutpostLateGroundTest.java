package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.outpost.OutpostSettling;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits.Ledger;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LateChunk;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms.Room;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Server GameTest for away settling beside ground that is on its way (#2584). */
public class OutpostLateGroundTest {
    /** The hall's middle, on a chunk corner, so that its zone is the four chunks round it. */
    private static final int X = 15360;

    private static final int Z = 9600;
    private static final int WINDOWS = 3;

    @GameTest(maxTicks = 2 * FarChunks.AWAIT_BUDGET_TICKS)
    public void aFirstSurveyThatMeetsLateGroundIsNotKeptAndUsesUpNoWindow(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos floor = new BlockPos(X, TestLayers.worldY(1, 60), Z);
        Room room = new Room(
                level, new Outpost(SettlingRooms.nobody(), 1, level.dimension(), floor), floor.offset(3, 1, 3));
        FarChunks.Deadline[] by = {FarChunks.deadline()};
        helper.startSequence()
                .thenWaitUntil(() -> {
                    boolean here = true;
                    for (int chunkX = (X >> 4) - 1; chunkX <= X >> 4; chunkX++) {
                        for (int chunkZ = (Z >> 4) - 1; chunkZ <= Z >> 4; chunkZ++) {
                            here &= LateChunk.loadAlone(level, chunkX, chunkZ);
                        }
                    }
                    by[0].await(helper, level, here, () -> "the zone's own chunks did not load");
                    // await-ok: a throw in thenWaitUntil only asks again on the next tick
                    expect(helper, here, "the zone's own chunks are not there yet");
                })
                // It runs in the same tick, while the tickets that hold the zone's chunks alone last.
                .thenExecute(() -> {
                    int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
                    level.setBlock(room.barrel(), Blocks.BARREL.defaultBlockState(), flags);
                    SettlingRooms.stock(room, Items.COAL, 64);
                    // From the barrel to the last column of the zone's chunk: the next is in the late one.
                    for (int x = room.barrel().getX() + 1; x < X + 16; x++) {
                        level.setBlock(
                                new BlockPos(
                                        x, room.barrel().getY(), room.barrel().getZ()),
                                Blocks.AIR.defaultBlockState(),
                                flags);
                    }
                    LateChunk.ask(helper, level, (X >> 4) + 1, Z >> 4);
                    Ledger early = settle(room);
                    expect(
                            helper,
                            early.survey().isEmpty() && early.settledTo() == 0,
                            "a first survey that was cut short is kept, or used up windows: %s",
                            early);
                    by[0] = FarChunks.deadline();
                })
                .thenWaitUntil(() -> {
                    Ledger later = settle(room);
                    boolean settled = later.survey().isPresent() && later.settledTo() == WINDOWS;
                    by[0].await(helper, level, settled, () -> "the outpost was never settled: " + later);
                    // await-ok: a throw in thenWaitUntil only asks again on the next tick
                    expect(helper, settled, "the outpost is not settled yet: %s", later);
                })
                .thenSucceed();
    }

    private static Ledger settle(Room room) {
        // light-wait-ok: one call asserts that no survey is kept, the other waits under that step's Deadline for a kept
        // survey and settled windows; neither turns on light
        return OutpostSettling.settle(
                room.level(), room.outpost(), room.ledger(), SettlingRooms.after(WINDOWS), SettlingRooms.SURE_RETAINED);
    }
}
