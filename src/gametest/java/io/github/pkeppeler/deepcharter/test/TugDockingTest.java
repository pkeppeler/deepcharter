package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * GameTest for #1941: a launched rescue tug in the hangar bay docks {@link HangarTuning#dockSettleTicks} after a player
 * aboard was told it is over the bay, not before. Leaving the bay and coming back starts the wait again, and a tug that
 * is in the bay with nobody aboard waits for a player to board, who is told and gets the whole wait.
 */
public class TugDockingTest {
    private static final int SETTLE = HangarTuning.DEFAULT.dockSettleTicks();
    /** Blocks over the bay's floor a tug is lifted to, out of the bay. */
    private static final int LIFT = 6;
    /** Ticks a test waits past the dock it expects before it fails. */
    private static final int SLACK = 20;
    /** Ticks an empty tug sits in the bay, longer than the wait, to show it does not dock. */
    private static final int EMPTY_TICKS = SETTLE + SLACK;

    /** Ticks each test runs at most once the bay is loaded: a few waits and their slack, at the stock two seconds. */
    private static final int RUN_TICKS = 300;

    private static final String OVER_BAY = "deepcharter.hangar.tug_over_bay";

    /** A tug in a free place of the bay, launched, and its level. */
    private record Bay(ServerLevel level, PodEntity tug, Vec3 slot) {}

    /** The pilot boards a launched tug on the bay's floor: told at once, it docks exactly the wait later. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aTugDocksTheWholeWaitAfterItsPilotIsTold(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        Bay[] bay = {null};
        long[] toldAt = {-1};
        setUp(helper, "tug-wait", pilot, bay);
        TestTicks.each(helper, () -> {
            if (bay[0] == null) {
                return;
            }
            try {
                long now = bay[0].level().getGameTime();
                if (toldAt[0] < 0) {
                    if (overBayLines(pilot[0]) > 0) {
                        toldAt[0] = now;
                    }
                    expect(helper, !bay[0].tug().isRemoved(), "the tug docked before its pilot was told");
                    return;
                }
                expectDockedOnTime(helper, bay[0].tug(), now, toldAt[0]);
                if (bay[0].tug().isRemoved()) {
                    end(pilot, bay);
                    helper.succeed();
                }
            } catch (RuntimeException failed) {
                end(pilot, bay);
                throw failed;
            }
        });
    }

    /** A tug that leaves the bay and comes back before its wait is over is told again, and waits again in full. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void leavingTheBayStartsTheWaitAgain(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        Bay[] bay = {null};
        long[] toldAt = {-1};
        long[] liftedAt = {-1};
        long[] backAt = {-1};
        setUp(helper, "tug-return", pilot, bay);
        TestTicks.each(helper, () -> {
            if (bay[0] == null) {
                return;
            }
            try {
                PodEntity tug = bay[0].tug();
                long now = bay[0].level().getGameTime();
                int lines = overBayLines(pilot[0]);
                if (toldAt[0] < 0) {
                    if (lines > 0) {
                        toldAt[0] = now;
                    }
                    return;
                }
                if (liftedAt[0] < 0) {
                    if (now - toldAt[0] >= SETTLE / 2) {
                        // Out of the bay, half way through the wait.
                        tug.setPos(bay[0].slot().add(0, LIFT, 0));
                        liftedAt[0] = now;
                    }
                    return;
                }
                if (backAt[0] < 0) {
                    expect(helper, !tug.isRemoved(), "the tug docked while it was out of the bay");
                    if (now - liftedAt[0] >= 2) {
                        tug.setPos(bay[0].slot());
                        backAt[0] = now;
                    }
                    return;
                }
                if (lines < 2) {
                    expect(helper, now - backAt[0] < SLACK, "the pilot was not told again as the tug came back");
                    expect(helper, !tug.isRemoved(), "the tug docked on its first wait after it left the bay");
                    return;
                }
                if (toldAt[0] < backAt[0]) {
                    toldAt[0] = now;
                }
                expectDockedOnTime(helper, tug, now, toldAt[0]);
                if (tug.isRemoved()) {
                    end(pilot, bay);
                    helper.succeed();
                }
            } catch (RuntimeException failed) {
                end(pilot, bay);
                throw failed;
            }
        });
    }

    /**
     * A launched tug in the bay with nobody aboard does not dock; a player who boards it there is told and it docks the
     * whole wait after that.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void anEmptyTugWaitsForAPlayerToBoard(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        Bay[] bay = {null};
        int[] age = {0};
        long[] toldAt = {-1};
        BlockPos anchor = anchor(helper);
        ServerLevel level = server(helper).overworld();
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> {
            bay[0] = launchedTug(helper, level, anchor);
            pilot[0] = MockPlayers.join(
                    server(helper), "tug-boarder", level, bay[0].slot().add(2, 0, 0));
        });
        TestTicks.each(helper, () -> {
            if (bay[0] == null) {
                return;
            }
            try {
                PodEntity tug = bay[0].tug();
                long now = level.getGameTime();
                age[0]++;
                if (age[0] < EMPTY_TICKS) {
                    expect(helper, !tug.isRemoved(), "a launched tug with nobody aboard docked");
                    return;
                }
                if (age[0] == EMPTY_TICKS) {
                    expect(helper, overBayLines(pilot[0]) == 0, "a player not aboard was told");
                    expect(helper, pilot[0].player().startRiding(tug, true, false), "the player boards the tug");
                    return;
                }
                if (toldAt[0] < 0) {
                    expect(helper, !tug.isRemoved(), "the tug docked before the player who boarded was told");
                    if (overBayLines(pilot[0]) > 0) {
                        toldAt[0] = now;
                    }
                    expect(helper, age[0] < EMPTY_TICKS + SLACK, "the player who boarded was never told");
                    return;
                }
                expectDockedOnTime(helper, tug, now, toldAt[0]);
                if (tug.isRemoved()) {
                    end(pilot, bay);
                    helper.succeed();
                }
            } catch (RuntimeException failed) {
                end(pilot, bay);
                throw failed;
            }
        });
    }

    /**
     * Not docked a tick before the wait is over since the line was seen at {@code toldAt}, and docked a tick after it:
     * the line and the test's tick may be a tick apart either way.
     */
    private static void expectDockedOnTime(GameTestHelper helper, PodEntity tug, long now, long toldAt) {
        if (now - toldAt < SETTLE - 1) {
            expect(
                    helper,
                    !tug.isRemoved(),
                    "the tug docked %s ticks after its pilot was told, before the %s tick wait",
                    now - toldAt,
                    SETTLE);
        } else if (now - toldAt > SETTLE + 1) {
            expect(
                    helper,
                    tug.isRemoved(),
                    "the tug had not docked %s ticks after its pilot was told; on the floor %s, at %s",
                    now - toldAt,
                    tug.onGround(),
                    tug.position());
        }
    }

    private static void setUp(GameTestHelper helper, String name, MockPlayer[] pilot, Bay[] bay) {
        BlockPos anchor = anchor(helper);
        ServerLevel level = server(helper).overworld();
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> {
            bay[0] = launchedTug(helper, level, anchor);
            pilot[0] = MockPlayers.join(server(helper), name, level, bay[0].slot());
            expect(helper, pilot[0].player().startRiding(bay[0].tug(), true, false), "the pilot boards the tug");
        });
    }

    private static BlockPos anchor(GameTestHelper helper) {
        return Colony.anchor(server(helper), ColonyAnchor.HANGAR)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
    }

    /** A tug on the floor of a free place in the bay, marked launched as one back from a trip is. */
    private static Bay launchedTug(GameTestHelper helper, ServerLevel level, BlockPos anchor) {
        Vec3 slot = Hangar.freeSlot(level, anchor, Chassis.TUG)
                .orElseThrow(() -> failure(helper, "the bay has no free place for a tug"));
        PodEntity tug = TestEntities.create(PodRegistry.TUG, level);
        tug.setPos(slot);
        level.addFreshEntity(tug);
        PodTug.markLaunched(tug);
        return new Bay(level, tug, slot);
    }

    private static int overBayLines(MockPlayer player) {
        return (int) player.actionBarMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals(OVER_BAY))
                .count();
    }

    private static void end(MockPlayer[] pilot, Bay[] bay) {
        if (pilot[0] != null) {
            pilot[0].leave();
        }
        if (bay[0] != null && !bay[0].tug().isRemoved()) {
            bay[0].tug().discard();
        }
    }
}
