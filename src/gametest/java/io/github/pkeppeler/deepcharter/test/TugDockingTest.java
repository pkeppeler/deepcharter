package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.SharedEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * GameTest for #1941: a launched rescue tug in the hangar bay docks {@link HangarTuning#dockSettleTicks} after a player
 * aboard was told it is over the bay, not before. Leaving the bay and coming back starts the wait again, and a tug that
 * is in the bay with nobody aboard waits for a player to board, who is told and gets the whole wait.
 *
 * <p>And for #2578: a tow far outside its cable's reach holds the tug from docking, stays on its cable and keeps a
 * second pod off it, and a lost tug lets go of it.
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

    /** Ticks a stuck tow holds its tug in the test, longer than the whole wait. */
    private static final int HELD_TICKS = EMPTY_TICKS;

    /** The stock ten seconds between two lines about a stuck tow: a copy, so a changed tuning fails the test. */
    private static final int REPEAT = 200;

    private static final String TOW_STUCK = "deepcharter.hangar.tug_tow_stuck";
    private static final String OVER_BAY = "deepcharter.hangar.tug_over_bay";

    /** A tug in a free place of the bay, launched, and its level. */
    private record Bay(ServerLevel level, PodEntity tug, Vec3 slot) {}

    /** The pilot boards a launched tug on the bay's floor: told at once, it docks exactly the wait later. */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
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
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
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
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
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
     * A tug whose working Mole is stuck out of the cable's reach waits in the bay, says so once and leaves it where it
     * is; it docks once the tow is back in reach (#2578).
     */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aTugWithAStuckMoleWaitsAndDocksOnceItIsBack(GameTestHelper helper) {
        waitWithAStuckTow(helper, "tug-laggard", false, Stuck::bring);
    }

    /** As the other, for a wreck, which docks once the cable is off it (#2578). */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aTugWithAStuckWreckWaitsAndDocksOnceItIsUnhooked(GameTestHelper helper) {
        waitWithAStuckTow(helper, "tug-wreck-laggard", true, stuck -> PodTowing.detach(stuck.towed()));
    }

    /** A tower whose tow is out of its reach still has it: it cannot hook a second pod (#2578). */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aTugWithAStuckTowCannotHookASecondPod(GameTestHelper helper) {
        BlockPos anchor = anchor(helper);
        ServerLevel level = server(helper).overworld();
        FarChunks.awaitAllEntityTicking(helper, level, List.of(anchor, anchor.offset(LAG, 0, 0)), () -> {
            Bay bay = launchedTug(helper, level, anchor);
            PodEntity towed = towBehind(helper, level, bay, false);
            towed.setPos(Vec3.atBottomCenterOf(anchor.offset(LAG, 0, 0)));
            PodEntity second = TestEntities.create(PodRegistry.POD, level);
            second.setPos(bay.slot().add(3, 0, 0));
            level.addFreshEntity(second);
            Optional<PodTowing.Refusal> refusal = PodTowing.refusal(bay.tug(), second);
            Optional<PodTowing.Refusal> towTheTug = PodTowing.refusal(second, bay.tug());
            // A plain click still boards a tug that tows (#2204): the pilot has to get back in to fetch the tow.
            MockPlayer person = MockPlayers.join(
                    server(helper), "tug-stuck-boarder", level, bay.slot().add(0, 0, 2));
            person.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
            InteractionResult click = UseEntity.on(person.player(), level, InteractionHand.MAIN_HAND, bay.tug());
            person.leave();
            towed.discard();
            second.discard();
            bay.tug().discard();
            expect(
                    helper,
                    refusal.equals(Optional.of(PodTowing.Refusal.ALREADY_TOWING)),
                    "the second hook was not refused as already towing: %s",
                    refusal);
            expect(
                    helper,
                    towTheTug.equals(Optional.of(PodTowing.Refusal.TOWED_TOWS)),
                    "a pod could tow the tug that has a tow: %s",
                    towTheTug);
            expect(helper, click == InteractionResult.PASS, "the click on the towing tug did not pass: %s", click);
            helper.succeed();
        });
    }

    /** A tug that is lost lets go of a tow far outside the cable's reach (#2578). */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aLostTugLetsGoOfATowThatLagsFarBehind(GameTestHelper helper) {
        BlockPos anchor = anchor(helper);
        ServerLevel level = server(helper).overworld();
        FarChunks.awaitAllEntityTicking(helper, level, List.of(anchor, anchor.offset(LAG, 0, 0)), () -> {
            Bay bay = launchedTug(helper, level, anchor);
            PodEntity towed = towBehind(helper, level, bay, false);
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
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aPodLeftOnACableToAGoneTugIsFreedByTheCable(GameTestHelper helper) {
        BlockPos anchor = anchor(helper);
        ServerLevel level = server(helper).overworld();
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> {
            Bay bay = launchedTug(helper, level, anchor);
            PodEntity towed = towBehind(helper, level, bay, false);
            bay.tug().discard();
            // A tug that goes lets go of it now: put back the cable that build left.
            Versioned.modifyOrThrow(
                    towed, PodTowing.STATE, state -> new PodTowing.State(Optional.of(UUID.randomUUID())));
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

    /** A tug coming down with a stuck tow says nothing while it is in the air, and says it once it lands (#2578). */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aStuckTowIsNotSaidUntilTheTugHasLanded(GameTestHelper helper) {
        int[] airborne = {0};
        int[] landed = {0};
        stuckTug(helper, "tug-landing", false, 1.5, (stuck, age) -> {
            stuck.hold();
            if (!stuck.bay().tug().onGround() && landed[0] == 0) {
                airborne[0]++;
                expect(helper, stuck.told() == 0, "a tug in the air was told its tow is stuck");
                return false;
            }
            if (++landed[0] < 3) {
                return false;
            }
            expect(helper, airborne[0] >= 2, "the tug was never in the air: %s ticks", airborne[0]);
            expect(helper, stuck.told() == 1, "the landed tug said it %s times", stuck.told());
            return true;
        });
    }

    /**
     * While the tug waits on the ground the line comes again every ten seconds, with one chime for the stay; a pilot
     * who gets off and on again is told afresh (#2578).
     */
    @GameTest(
            environment = SharedEnvironments.TOWN_BAY,
            maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 2 * REPEAT + RUN_TICKS)
    public void aStuckTowIsSaidAgainEveryTenSecondsAndChimesOncePerStay(GameTestHelper helper) {
        int off = REPEAT + 20;
        stuckTug(helper, "tug-repeat", false, 0, (stuck, age) -> {
            stuck.hold();
            if (age == REPEAT - 10) {
                stuck.expectTold(helper, 1, 1, "before ten seconds");
            } else if (age == off) {
                stuck.expectTold(helper, 2, 1, "after ten seconds");
                stuck.pilot().player().stopRiding();
            } else if (age == off + 5) {
                expect(
                        helper,
                        stuck.pilot().player().startRiding(stuck.bay().tug(), true, false),
                        "the pilot boards again");
            } else if (age == off + 10) {
                stuck.expectTold(helper, 3, 2, "after the pilot got off and on");
                return true;
            }
            return false;
        });
    }

    /**
     * A tow that falls out of reach during the dock's wait stops it: the pilot is told again each time it falls out,
     * and once it is back the whole wait starts over (#2578).
     */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aTowThatFallsOutDuringTheWaitStartsItOver(GameTestHelper helper) {
        int[] fell = {0};
        long[] toldAt = {-1};
        long[] overBayAt = {-1};
        stuckTug(helper, "tug-falls-out", false, 0, (stuck, age) -> {
            // Stuck for ten ticks, back in reach, out again half way through the wait, and back.
            boolean out = age <= 10 || (toldAt[0] >= 0 && fell[0] < 10);
            if (out) {
                stuck.hold();
                if (toldAt[0] >= 0) {
                    fell[0]++;
                }
            }
            long now = stuck.level().getGameTime();
            if (age == 10) {
                stuck.bring();
                stuck.expectTold(helper, 1, 1, "on the first fall");
            }
            int overBay = lines(stuck.pilot(), OVER_BAY);
            if (toldAt[0] < 0) {
                if (overBay == 1 && overBayAt[0] < 0) {
                    overBayAt[0] = now;
                } else if (overBay == 1 && now - overBayAt[0] >= SETTLE / 2) {
                    toldAt[0] = now;
                }
                return false;
            }
            if (fell[0] == 10 && out) {
                stuck.expectTold(helper, 2, 2, "on the second fall");
                stuck.bring();
                overBayAt[0] = -1;
                return false;
            }
            if (overBay < 2) {
                expect(helper, !stuck.bay().tug().isRemoved(), "the tug docked on the wait it started before");
                return false;
            }
            if (overBayAt[0] < 0) {
                overBayAt[0] = now;
            }
            expectDockedOnTime(helper, stuck.bay().tug(), now, overBayAt[0]);
            return stuck.bay().tug().isRemoved();
        });
    }

    /** A tug that leaves the bay with its tow stuck and comes back is told again, with the chime (#2578). */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aSecondVisitWithAStuckTowIsToldAgain(GameTestHelper helper) {
        stuckTug(helper, "tug-second-visit", false, 0, (stuck, age) -> {
            stuck.hold();
            PodEntity tug = stuck.bay().tug();
            if (age == 5) {
                stuck.expectTold(helper, 1, 1, "on the first visit");
                tug.setPos(stuck.bay().slot().add(0, LIFT, 0));
            } else if (age == 8) {
                tug.setPos(stuck.bay().slot());
            } else if (age == 30) {
                stuck.expectTold(helper, 2, 2, "on the second visit");
                return true;
            }
            return false;
        });
    }

    /** A tow in another level does not hold the tug: it docks on time and the tow comes off the cable (#2578). */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aTowInAnotherLevelDoesNotHoldTheTug(GameTestHelper helper) {
        BlockPos anchor = anchor(helper);
        ServerLevel level = server(helper).overworld();
        ServerLevel below = TestLayers.level(helper, 1);
        MockPlayer[] pilot = {null};
        Bay[] bay = {null};
        PodEntity[] tow = {null};
        long[] toldAt = {-1};
        boolean[] done = {false};
        FarChunks.awaitAllEntityTicking(helper, level, List.of(anchor), () -> {});
        FarChunks.awaitAllEntityTicking(helper, below, List.of(anchor), () -> {
            bay[0] = launchedTug(helper, level, anchor);
            tow[0] = towBehind(helper, level, bay[0], false);
            Entity moved = tow[0].teleport(
                    new TeleportTransition(below, tow[0].position(), Vec3.ZERO, 0f, 0f, TeleportTransition.DO_NOTHING));
            tow[0] = (PodEntity) Objects.requireNonNull(moved, "the tow did not cross");
            TestCleanups.onFinish(helper, tow[0]::discard);
            pilot[0] = pilotAboard(helper, "tug-other-level", bay[0]);
        });
        eachTick(helper, pilot, bay, () -> {
            if (done[0]) {
                return;
            }
            long now = level.getGameTime();
            if (toldAt[0] < 0) {
                if (overBayLines(pilot[0]) > 0) {
                    toldAt[0] = now;
                }
                return;
            }
            expectDockedOnTime(helper, bay[0].tug(), now, toldAt[0]);
            if (bay[0].tug().isRemoved()) {
                done[0] = true;
                expect(helper, lines(pilot[0], TOW_STUCK) == 0, "a tow in another level was said to be stuck");
                expect(helper, !PodTowing.isTowed(tow[0]), "the tow in the other level is still on the cable");
                expect(helper, tow[0].level() == below, "the tow was brought out of its level");
                expect(
                        helper,
                        lines(pilot[0], "deepcharter.hangar.tug_docked") == 1
                                && lines(pilot[0], "deepcharter.hangar.tug_docked_empty") == 0,
                        "the pilot was not told that the cable is let go");
                end(pilot, bay);
                helper.succeed();
            }
        });
    }

    /** The docking line says what the used-up tug left in the bay: its fitted tank, and what it held (#2736). */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void theDockingLineSaysWhatWasLeftInTheBay(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        Bay[] bay = {null};
        long[] toldAt = {-1};
        boolean[] done = {false};
        BlockPos anchor = anchor(helper);
        ServerLevel level = server(helper).overworld();
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> {
            bay[0] = launchedTug(helper, level, anchor);
            PodComponents.install(
                    bay[0].tug(),
                    ComponentItems.mint(server(helper), ComponentTrack.FUEL_TANK, 1, new CharterId(UUID.randomUUID())));
            bay[0].tug().cargo().stow(bay[0].tug(), HoldReason.GEAR, new ItemStack(PodRegistry.TOW_CABLE));
            // Whatever it drops is cleared even when the test fails: it would lie in the bay of every later test.
            AABB floor = bay[0].tug().getBoundingBox().inflate(3);
            TestCleanups.onFinish(
                    helper,
                    () -> level.getEntitiesOfClass(ItemEntity.class, floor).forEach(ItemEntity::discard));
            pilot[0] = pilotAboard(helper, "tug-left-behind", bay[0]);
        });
        eachTick(helper, pilot, bay, () -> {
            if (done[0]) {
                return;
            }
            long now = level.getGameTime();
            if (toldAt[0] < 0) {
                if (overBayLines(pilot[0]) > 0) {
                    toldAt[0] = now;
                }
                return;
            }
            expectDockedOnTime(helper, bay[0].tug(), now, toldAt[0]);
            if (!bay[0].tug().isRemoved() || lines(pilot[0], "deepcharter.hangar.tug_left") == 0) {
                return;
            }
            done[0] = true;
            end(pilot, bay);
            helper.succeed();
        });
    }

    /** A pilot told the tug is over the bay who then gets off leaves it to dock, as before (#2578). */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aTugItsPilotLeftDuringTheWaitStillDocks(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        Bay[] bay = {null};
        long[] toldAt = {-1};
        setUp(helper, "tug-left", pilot, bay);
        eachTick(helper, pilot, bay, () -> {
            long now = bay[0].level().getGameTime();
            if (toldAt[0] < 0) {
                if (overBayLines(pilot[0]) > 0) {
                    toldAt[0] = now;
                    pilot[0].player().stopRiding();
                }
                return;
            }
            succeedWhenDocked(helper, pilot, bay, now, toldAt[0]);
        });
    }

    /** A Mole whose own tow is stuck still has it: a click with the cable does not pick it (#2578). */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS)
    public void aCableClickOnAMoleWithAStuckTowDoesNotPickIt(GameTestHelper helper) {
        BlockPos anchor = anchor(helper);
        ServerLevel level = server(helper).overworld();
        FarChunks.awaitAllEntityTicking(helper, level, List.of(anchor, anchor.offset(LAG, 0, 0)), () -> {
            Vec3 at = Vec3.atBottomCenterOf(anchor.offset(0, 0, 4));
            PodEntity tower = TestEntities.create(PodRegistry.POD, level);
            tower.setPos(at);
            level.addFreshEntity(tower);
            TestCleanups.onFinish(helper, tower::discard);
            PodEntity towed = TestEntities.create(PodRegistry.POD, level);
            towed.setPos(at.add(3, 0, 0));
            level.addFreshEntity(towed);
            TestCleanups.onFinish(helper, towed::discard);
            PodTowing.attach(tower, towed);
            towed.setPos(Vec3.atBottomCenterOf(anchor.offset(LAG, 0, 0)));
            MockPlayer person = MockPlayers.join(server(helper), "tug-picker", level, at.add(0, 0, 2));
            person.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
            InteractionResult click = UseEntity.on(person.player(), level, InteractionHand.MAIN_HAND, tower);
            Optional<UUID> picked = PodTowing.pickedPodId(person.player());
            person.leave();
            expect(helper, click == InteractionResult.FAIL && picked.isEmpty(), "picked %s, %s", picked, click);
            helper.succeed();
        });
    }

    /**
     * A tug on the bay's floor, or {@code lift} blocks over it, with its pilot aboard and its Mole, or the Mole's
     * wreck, stuck far down the street; {@code step} runs once a tick, given the tick's number from 1, until it returns
     * true.
     */
    private static void stuckTug(
            GameTestHelper helper, String name, boolean wreck, double lift, BiPredicate<Stuck, Integer> step) {
        BlockPos anchor = anchor(helper);
        ServerLevel level = server(helper).overworld();
        Vec3 far = Vec3.atBottomCenterOf(anchor.offset(LAG, 0, 0));
        Stuck[] stuck = {null};
        MockPlayer[] pilot = {null};
        Bay[] bay = {null};
        int[] age = {0};
        long[] lastTick = {-1};
        boolean[] done = {false};
        FarChunks.awaitAllEntityTicking(helper, level, List.of(anchor, anchor.offset(LAG, 0, 0)), () -> {
            bay[0] = launchedTug(helper, level, anchor);
            PodEntity towed = towBehind(helper, level, bay[0], wreck);
            towed.setPos(far);
            bay[0].tug().setPos(bay[0].slot().add(0, lift, 0));
            pilot[0] = pilotAboard(helper, name, bay[0]);
            stuck[0] = new Stuck(level, bay[0], towed, pilot[0], far);
        });
        eachTick(helper, pilot, bay, () -> {
            // Two of this tick's events may run this: each tick counts once.
            if (done[0] || level.getGameTime() == lastTick[0]) {
                return;
            }
            lastTick[0] = level.getGameTime();
            boolean finished;
            try {
                finished = step.test(Objects.requireNonNull(stuck[0], "built with the bay"), ++age[0]);
            } catch (RuntimeException failed) {
                // A later tick's failure would take the place of this one's.
                done[0] = true;
                throw failed;
            }
            if (finished) {
                done[0] = true;
                end(pilot, bay);
                helper.succeed();
            }
        });
    }

    /** A tug with a stuck tow, its pilot and where the tow lags. */
    private record Stuck(ServerLevel level, Bay bay, PodEntity towed, MockPlayer pilot, Vec3 far) {
        /** Holds the tow where it lags, as rock holds one that does not fit: its own tick pulls it in. */
        void hold() {
            towed.setPos(far);
        }

        /** Puts the tow back within reach. */
        void bring() {
            towed.setPos(bay.slot().add(3, 0, 0));
        }

        int told() {
            return lines(pilot, TOW_STUCK);
        }

        void expectTold(GameTestHelper helper, int lines, int chimes, String when) {
            long heard = pilot.soundsHeard().stream()
                    .filter(DeepSound.UI_REFUSED.event().location()::equals)
                    .count();
            expect(
                    helper,
                    told() == lines && heard == chimes,
                    "%s: told %s times with %s chimes, not %s with %s",
                    when,
                    told(),
                    heard,
                    lines,
                    chimes);
        }
    }

    /**
     * The pilot's tug comes into the bay with its tow stuck far back. It is held there past the whole wait; then
     * {@code free} ends what holds it, and it docks the usual wait after it says it is over the bay.
     */
    private static void waitWithAStuckTow(GameTestHelper helper, String name, boolean wreck, Consumer<Stuck> free) {
        long[] toldAt = {-1};
        stuckTug(helper, name, wreck, 0, (stuck, age) -> {
            PodEntity tug = stuck.bay().tug();
            long now = stuck.level().getGameTime();
            if (age <= HELD_TICKS) {
                expect(
                        helper,
                        !tug.isRemoved(),
                        "the tug docked with its tow %s back",
                        stuck.towed().position());
                expect(helper, PodTowing.isTowed(stuck.towed()), "the stuck tow came off the cable");
                stuck.hold();
                if (age == HELD_TICKS) {
                    expect(
                            helper,
                            stuck.told() == 1,
                            "the pilot was told %s times that the tow is stuck",
                            stuck.told());
                    expect(helper, lines(stuck.pilot(), OVER_BAY) == 0, "the pilot was told the held tug docks");
                    free.accept(stuck);
                }
                return false;
            }
            if (toldAt[0] < 0) {
                if (lines(stuck.pilot(), OVER_BAY) > 0) {
                    toldAt[0] = now;
                }
                expect(helper, age < HELD_TICKS + SLACK, "the freed tug never said it was over the bay");
                return false;
            }
            expectDockedOnTime(helper, tug, now, toldAt[0]);
            return tug.isRemoved();
        });
    }

    /** A Mole, or its wreck, on the cable of the bay's tug, a few blocks behind it. */
    private static PodEntity towBehind(GameTestHelper helper, ServerLevel level, Bay bay, boolean wreck) {
        PodEntity towed = TestEntities.create(PodRegistry.POD, level);
        // A test that fails must not leave the tow down the street.
        TestCleanups.onFinish(helper, towed::discard);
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
            pilot[0] = pilotAboard(helper, name, bay[0]);
        });
    }

    /** A player who has just joined, at the tug's place in the bay and aboard it. */
    private static MockPlayer pilotAboard(GameTestHelper helper, String name, Bay bay) {
        MockPlayer pilot = MockPlayers.join(server(helper), name, bay.level(), bay.slot());
        expect(helper, pilot.player().startRiding(bay.tug(), true, false), "the pilot boards the tug");
        return pilot;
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
        // A test that times out runs no end(), and its tug would hold the place for the rest of the run.
        TestCleanups.onFinish(helper, tug::discard);
        tug.setPos(slot);
        level.addFreshEntity(tug);
        PodTug.markLaunched(tug);
        return new Bay(level, tug, slot);
    }

    private static int overBayLines(MockPlayer player) {
        return lines(player, OVER_BAY);
    }

    private static int lines(MockPlayer player, String key) {
        return (int) player.actionBarMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals(key))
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
