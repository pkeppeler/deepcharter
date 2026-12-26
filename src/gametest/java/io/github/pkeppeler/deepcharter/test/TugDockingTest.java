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
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * GameTest for #1941: a launched rescue tug in the hangar bay docks {@link HangarTuning#dockSettleTicks} after a player
 * aboard was told it is over the bay, not before. Leaving the bay and coming back starts the wait again, and a tug that
 * is in the bay with nobody aboard waits for a player to board, who is told and gets the whole wait.
 *
 * <p>And for #2578: a tug that docks or is lost lets go of a tow that is far outside its cable's reach.
 */
public class TugDockingTest {
    /** The stock wait, two seconds, as the player is told it: a copy, so a changed tuning fails the test. */
    private static final int SETTLE = 40;
    /** Blocks over the bay's floor a tug is lifted to, out of the bay. */
    private static final int LIFT = 6;
    /** Ticks a test waits past the dock it expects before it fails. */
    private static final int SLACK = 20;
    /** Ticks an empty tug sits in the bay, longer than the wait, to show it does not dock. */
    private static final int EMPTY_TICKS = SETTLE + SLACK;

    /** Ticks each test runs at most once the bay is loaded: a few waits and their slack, at the stock two seconds. */
    private static final int RUN_TICKS = 300;

    /** Blocks along the street a lagging tow stands: far outside a cable's reach and the console's. */
    private static final int LAG = 48;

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
        eachTick(helper, pilot, bay, () -> {
            long now = bay[0].level().getGameTime();
            if (toldAt[0] < 0) {
                if (overBayLines(pilot[0]) > 0) {
                    toldAt[0] = now;
                }
                expect(helper, !bay[0].tug().isRemoved(), "the tug docked before its pilot was told");
                return;
            }
            succeedWhenDocked(helper, pilot, bay, now, toldAt[0]);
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
        eachTick(helper, pilot, bay, () -> {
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
            succeedWhenDocked(helper, pilot, bay, now, toldAt[0]);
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
        eachTick(helper, pilot, bay, () -> {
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
            succeedWhenDocked(helper, pilot, bay, now, toldAt[0]);
        });
    }

    /**
     * A working pod that lags far outside the cable's reach, as one wedged behind its tug does, comes off the cable
     * when the tug docks and is set down in the bay (#2578).
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aDockingTugBringsHomeATowThatLagsFarBehind(GameTestHelper helper) {
        dockWithALaggingTow(helper, "tug-laggard", false);
    }

    /** As the other, for a wreck: one out of the reach of the console is brought to the bay too (#2578). */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aDockingTugBringsHomeAWreckThatLagsFarBehind(GameTestHelper helper) {
        dockWithALaggingTow(helper, "tug-wreck-laggard", true);
    }

    /** A tug that is lost lets go of a tow far outside the cable's reach (#2578). */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aLostTugLetsGoOfATowThatLagsFarBehind(GameTestHelper helper) {
        BlockPos anchor = anchor(helper);
        ServerLevel level = server(helper).overworld();
        FarChunks.awaitAllEntityTicking(helper, level, List.of(anchor, anchor.offset(LAG, 0, 0)), () -> {
            Bay bay = launchedTug(helper, level, anchor);
            PodEntity towed = towBehind(level, bay, false);
            towed.setPos(Vec3.atBottomCenterOf(anchor.offset(LAG, 0, 0)));
            // All in this tick: the towed pod's own tick would pull it back onto its line.
            bay.tug().damageHull(bay.tug().maxHull());
            boolean free = !PodTowing.isTowed(towed);
            Vec3 at = towed.position();
            towed.discard();
            expect(helper, free, "a lost tug's tow at %s is still on its cable", at);
            helper.succeed();
        });
    }

    /**
     * A pod saved on a cable to a tug that is gone, as an older build could leave it, is freed by a click with the
     * cable (#2578).
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aPodLeftOnACableToAGoneTugIsFreedByTheCable(GameTestHelper helper) {
        BlockPos anchor = anchor(helper);
        ServerLevel level = server(helper).overworld();
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> {
            Bay bay = launchedTug(helper, level, anchor);
            PodEntity towed = towBehind(level, bay, false);
            bay.tug().discard();
            MockPlayer person = MockPlayers.join(
                    server(helper), "tug-orphan", level, towed.position().add(0, 0, 2));
            person.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
            boolean wasTowed = PodTowing.isTowed(towed);
            InteractionResult result = UseEntity.on(person.player(), level, InteractionHand.MAIN_HAND, towed);
            boolean free = !PodTowing.isTowed(towed);
            person.leave();
            towed.discard();
            expect(helper, wasTowed, "the pod did not start on a cable to the gone tug");
            expect(helper, result == InteractionResult.SUCCESS && free, "the click did not free it: %s", result);
            helper.succeed();
        });
    }

    private static void dockWithALaggingTow(GameTestHelper helper, String name, boolean wreck) {
        BlockPos anchor = anchor(helper);
        ServerLevel level = server(helper).overworld();
        MockPlayer[] pilot = {null};
        Bay[] bay = {null};
        boolean[] done = {false};
        FarChunks.awaitAllEntityTicking(helper, level, List.of(anchor, anchor.offset(LAG, 0, 0)), () -> {
            bay[0] = launchedTug(helper, level, anchor);
            pilot[0] = MockPlayers.join(server(helper), name, level, bay[0].slot());
            expect(helper, pilot[0].player().startRiding(bay[0].tug(), true, false), "the pilot boards the tug");
        });
        eachTick(helper, pilot, bay, () -> {
            PodEntity tug = bay[0].tug();
            if (done[0] || overBayLines(pilot[0]) == 0 || !tug.onGround()) {
                return;
            }
            PodEntity towed = towBehind(level, bay[0], wreck);
            towed.setPos(Vec3.atBottomCenterOf(anchor.offset(LAG, 0, 0)));
            // All in this tick: the towed pod's own tick would pull it back onto its line.
            Hangar.ageDocking(tug, SETTLE);
            PodEvents.AFTER_TICK.invoker().afterTick(tug);
            boolean docked = PodTug.retiring(tug);
            boolean free = !PodTowing.isTowed(towed);
            boolean home = Hangar.inBay(server(helper), towed);
            Vec3 at = towed.position();
            towed.discard();
            end(pilot, bay);
            // Both of this tick's events run this: the first is the only one.
            done[0] = true;
            expect(helper, docked, "the tug did not dock");
            expect(helper, free, "the tow at %s is still on the cable of the docked tug", at);
            expect(helper, home, "the tow was left at %s, not brought to the bay at %s", at, anchor);
            helper.succeed();
        });
    }

    /** A Mole, or its wreck, on the cable of the bay's tug, a few blocks behind it. */
    private static PodEntity towBehind(ServerLevel level, Bay bay, boolean wreck) {
        PodEntity towed = TestEntities.create(PodRegistry.POD, level);
        towed.setPos(bay.slot().add(3, 0, 0));
        level.addFreshEntity(towed);
        if (wreck) {
            towed.damageHull(towed.maxHull());
        }
        PodTowing.attach(bay.tug(), towed);
        return towed;
    }

    /** Runs {@code tick} each tick once the bay is built, ending the tug and the pilot if it throws. */
    private static void eachTick(GameTestHelper helper, MockPlayer[] pilot, Bay[] bay, Runnable tick) {
        TestTicks.each(helper, () -> {
            if (bay[0] == null) {
                return;
            }
            try {
                tick.run();
            } catch (RuntimeException failed) {
                end(pilot, bay);
                throw failed;
            }
        });
    }

    /** Fails a dock off the wait since {@code toldAt}; once the tug has docked, ends the test. */
    private static void succeedWhenDocked(GameTestHelper helper, MockPlayer[] pilot, Bay[] bay, long now, long toldAt) {
        expectDockedOnTime(helper, bay[0].tug(), now, toldAt);
        if (bay[0].tug().isRemoved()) {
            end(pilot, bay);
            helper.succeed();
        }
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
