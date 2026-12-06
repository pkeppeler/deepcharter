package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.CueLines;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1660 (ADR 0174): two pods of one charter that meet lose hull by their closing speed, on the
 * hard landing's curve, once per contact, and a hard enough hit wrecks them; pods of different charters, an unowned
 * pod, pods of one tow train, and a pod docking beside another at drive speed lose nothing.
 *
 * <p>A drop sets one pod hovering high above the structure, where nothing else is, and a second just above it
 * sinking at a set speed with no gravity, so the two meet on the first tick at 0.98 of that speed (one tick of the
 * pod's drag) and the mover falls on through. Lanes are far enough apart that no two drops touch.
 */
public class PodCollisionTest {
    private static final double FULL_HULL = PodTuning.DEFAULT.shell().fullHull();
    /** Helper-relative height of the struck pod: high above the structure, so the mover falls clear before it lands. */
    private static final double DROP_Y = TestLayers.worldY(TestLayers.SURFACE, 40.0);
    /** The mover starts this far above the struck pod's top, so they meet on the first tick. */
    private static final double DROP_GAP = 0.05;
    /** Blocks between lanes: wider than two pods. */
    private static final double LANE = 5;
    /** The pod's drag on one tick (PodTuning.Movement.verticalDrag): the speed the two meet at. */
    private static final double FIRST_TICK = 0.98;
    /** A drop at this sink speed would wreck a stock pod of the struck's charter (free fall's terminal speed). */
    private static final double LETHAL = 3.9;

    private static final int DROP_TICKS = 60;
    private static final int FLOOR_Y = TestLayers.worldY(TestLayers.SURFACE, 1);

    /** A drop set up by {@link #drop}: the pod sinking onto the hovering one, and whether they have parted yet. */
    private record Drop(PodEntity mover, PodEntity struck, double speed) {
        boolean passed() {
            return mover.getBoundingBox().maxY < struck.getBoundingBox().minY;
        }

        double moverLost() {
            return FULL_HULL - mover.hull();
        }

        double struckLost() {
            return FULL_HULL - struck.hull();
        }

        void discard() {
            mover.discard();
            struck.discard();
        }
    }

    private static Drop drop(
            GameTestHelper helper,
            int lane,
            Optional<CharterId> moverOwner,
            Optional<CharterId> struckOwner,
            double speed) {
        double x = 2.5 + lane * LANE;
        PodEntity struck = hovering(helper, new Vec3(x, DROP_Y, 2.5), struckOwner);
        double top = DROP_Y + struck.getBbHeight() + DROP_GAP;
        PodEntity mover = hovering(helper, new Vec3(x, top, 2.5), moverOwner);
        mover.setDeltaMovement(0, -speed, 0);
        return new Drop(mover, struck, speed);
    }

    private static PodEntity hovering(GameTestHelper helper, Vec3 at, Optional<CharterId> owner) {
        PodEntity pod = helper.spawn(PodRegistry.POD, at);
        pod.setNoGravity(true);
        pod.setDeltaMovement(Vec3.ZERO);
        owner.ifPresent(id -> PodComponents.register(pod, id));
        return pod;
    }

    /** Hull each pod of one charter loses meeting another at {@code closing} a tick: 70 a block a tick over 0.7. */
    private static double expected(double closing) {
        // Independent literals: the hard landing's threshold and slope (PodHardLandingTest pins the same).
        return Math.max(0, (closing - 0.7) * 70);
    }

    /** Fails until every drop has passed through, then hands them to {@code check} and discards them. */
    private static void whenPassed(GameTestHelper helper, List<Drop> drops, Runnable check) {
        helper.succeedWhen(() -> {
            for (Drop drop : drops) {
                if (!drop.passed()) {
                    throw failure(helper, "waiting for the drop at %s to pass through", drop.speed());
                }
            }
            try {
                check.run();
            } finally {
                drops.forEach(Drop::discard);
            }
        });
    }

    @GameTest(maxTicks = DROP_TICKS)
    public void podsOfOneCharterLoseHullThatGrowsWithClosingSpeed(GameTestHelper helper) {
        CharterId crew = CharterId.random();
        double[] speeds = {1.0, 1.4, 1.8};
        List<Drop> drops = new ArrayList<>();
        for (int i = 0; i < speeds.length; i++) {
            drops.add(drop(helper, i, Optional.of(crew), Optional.of(crew), speeds[i]));
        }
        MockPlayer pilot = MockPlayers.join(helper, "collision-pilot");
        if (!pilot.player().startRiding(drops.get(1).mover(), true, false)) {
            throw failure(helper, "the pilot could not board the pod");
        }
        whenPassed(helper, drops, () -> {
            try {
                double before = 0;
                for (Drop drop : drops) {
                    double want = expected(drop.speed() * FIRST_TICK);
                    if (Math.abs(drop.moverLost() - want) > 0.01 || Math.abs(drop.struckLost() - want) > 0.01) {
                        throw failure(
                                helper,
                                "meeting at %s blocks a tick, each pod should lose %s hull; the mover lost %s, the"
                                        + " struck pod %s",
                                drop.speed() * FIRST_TICK,
                                want,
                                drop.moverLost(),
                                drop.struckLost());
                    }
                    if (drop.struckLost() <= before) {
                        throw failure(helper, "a faster meeting must cost more than a slower one");
                    }
                    before = drop.struckLost();
                }
                if (CueLines.told(pilot.actionBarMessages(), "deepcharter.pod.collision") != 1) {
                    throw failure(
                            helper,
                            "the pilot should be told once why the hull dropped, heard %s",
                            pilot.actionBarMessages());
                }
            } finally {
                pilot.leave();
            }
        });
    }

    @GameTest(maxTicks = DROP_TICKS)
    public void aSlowTouchBetweenPodsOfOneCharterCostsNothing(GameTestHelper helper) {
        CharterId crew = CharterId.random();
        // At the threshold (0.7 a tick after the first tick's drag) and well under it.
        List<Drop> drops = List.of(
                drop(helper, 0, Optional.of(crew), Optional.of(crew), 0.7 / FIRST_TICK),
                drop(helper, 1, Optional.of(crew), Optional.of(crew), 0.3));
        whenPassed(helper, drops, () -> {
            for (Drop drop : drops) {
                if (drop.moverLost() != 0 || drop.struckLost() != 0) {
                    throw failure(
                            helper,
                            "a touch at %s blocks a tick should cost nothing; lost %s and %s",
                            drop.speed() * FIRST_TICK,
                            drop.moverLost(),
                            drop.struckLost());
                }
            }
        });
    }

    @GameTest(maxTicks = DROP_TICKS)
    public void aHardEnoughHitWrecksBothPodsAndKillsTheCrew(GameTestHelper helper) {
        CharterId crew = CharterId.random();
        Drop drop = drop(helper, 0, Optional.of(crew), Optional.of(crew), LETHAL);
        MockPlayer pilot = MockPlayers.join(helper, "collision-wreck");
        pilot.player().setGameMode(GameType.SURVIVAL);
        if (!pilot.player().startRiding(drop.struck(), true, false)) {
            throw failure(helper, "the pilot could not board the pod");
        }
        helper.succeedWhen(() -> {
            if (!Wrecks.isWreck(drop.mover()) || !Wrecks.isWreck(drop.struck())) {
                throw failure(
                        helper,
                        "a hit at %s blocks a tick should wreck both pods; hulls %s and %s",
                        LETHAL * FIRST_TICK,
                        drop.mover().hull(),
                        drop.struck().hull());
            }
            if (!pilot.player().isDeadOrDying() || pilot.player().getVehicle() != null) {
                throw failure(
                        helper,
                        "the wreck's crew should die through CrewFate, health %s, vehicle %s",
                        pilot.player().getHealth(),
                        pilot.player().getVehicle());
            }
            pilot.leave();
            drop.discard();
        });
    }

    @GameTest(maxTicks = DROP_TICKS)
    public void podsOfDifferentChartersNeverHurtEachOther(GameTestHelper helper) {
        List<Drop> drops = List.of(
                drop(helper, 0, Optional.of(CharterId.random()), Optional.of(CharterId.random()), 1.8),
                drop(helper, 1, Optional.of(CharterId.random()), Optional.of(CharterId.random()), LETHAL));
        whenPassed(helper, drops, () -> unhurt(helper, drops, "pods of different charters"));
    }

    /** An unowned pod belongs to no charter: it neither hurts nor is hurt by a charter's pod, or another unowned. */
    @GameTest(maxTicks = DROP_TICKS)
    public void anUnownedPodNeverHurtsOrIsHurt(GameTestHelper helper) {
        CharterId crew = CharterId.random();
        List<Drop> drops = List.of(
                drop(helper, 0, Optional.empty(), Optional.of(crew), LETHAL),
                drop(helper, 1, Optional.of(crew), Optional.empty(), LETHAL),
                drop(helper, 2, Optional.empty(), Optional.empty(), LETHAL));
        whenPassed(helper, drops, () -> unhurt(helper, drops, "an unowned pod"));
    }

    private static void unhurt(GameTestHelper helper, List<Drop> drops, String which) {
        for (Drop drop : drops) {
            if (drop.moverLost() != 0 || drop.struckLost() != 0) {
                throw failure(
                        helper,
                        "%s at %s blocks a tick should lose nothing; lost %s and %s",
                        which,
                        drop.speed() * FIRST_TICK,
                        drop.moverLost(),
                        drop.struckLost());
            }
        }
    }

    /**
     * The cable drags a towed pod into its tug and back, and a chain bunches up: no two pods of one tow train hurt each
     * other. One lane hooks the struck pod straight to the mover; the other hooks it behind a pod the mover tows.
     */
    @GameTest(maxTicks = DROP_TICKS)
    public void podsOfOneTowTrainNeverHurtEachOther(GameTestHelper helper) {
        CharterId crew = CharterId.random();
        Drop direct = drop(helper, 0, Optional.of(crew), Optional.of(crew), 1.8);
        PodTowing.attach(direct.mover(), direct.struck());
        Drop chained = drop(helper, 1, Optional.of(crew), Optional.of(crew), 1.8);
        PodEntity middle = hovering(helper, chained.struck().position().add(0, 0, 3), Optional.of(crew));
        PodTowing.attach(chained.mover(), middle);
        PodTowing.attach(middle, chained.struck());
        List<Drop> drops = List.of(direct, chained);
        boolean[] met = {false, false};
        helper.succeedWhen(() -> {
            for (int i = 0; i < drops.size(); i++) {
                Drop drop = drops.get(i);
                met[i] |= drop.mover().getBoundingBox().intersects(drop.struck().getBoundingBox());
                if (!met[i] || helper.getTick() < 10) {
                    throw failure(helper, "waiting for the mover of lane %s to run into its train", i);
                }
            }
            for (PodEntity pod : List.of(direct.mover(), direct.struck(), chained.mover(), middle, chained.struck())) {
                if (pod.hull() != FULL_HULL) {
                    throw failure(
                            helper, "pods of one tow train should lose nothing meeting; a pod has %s", pod.hull());
                }
            }
            PodTowing.detach(direct.struck());
            PodTowing.detach(chained.struck());
            PodTowing.detach(middle);
            drops.forEach(Drop::discard);
            middle.discard();
        });
    }

    /**
     * A pod driven at its stock speed into a parked pod of its charter, as into a hangar bay beside it, and a pod put
     * down overlapping one (a hangar slot, a command) cost nothing: the first is under the threshold, the second never
     * met the other during a tick.
     */
    @GameTest(maxTicks = DROP_TICKS)
    public void aPodDockingBesideAParkedOneCostsNothing(GameTestHelper helper) {
        CharterId crew = CharterId.random();
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                helper.setBlock(new BlockPos(x, FLOOR_Y, z), Blocks.STONE);
            }
        }
        double ground = FLOOR_Y + 1;
        PodEntity parked = owned(helper, new Vec3(2.5, ground, 5.5), crew);
        // Yaw 0 drives toward +z, into the parked pod a block ahead.
        PodEntity docking = owned(helper, new Vec3(2.5, ground, 2.5), crew);
        PodEntity besideParked = owned(helper, new Vec3(6.0, ground, 3.0), crew);
        PodEntity putDown = owned(helper, new Vec3(6.5, ground + 0.5, 3.5), crew);
        MockPlayer pilot = MockPlayers.join(helper, "collision-docking");
        if (!pilot.player().startRiding(docking, true, false)) {
            throw failure(helper, "the pilot could not board the pod");
        }
        pilot.setInput(FORWARD);
        boolean[] met = {false};
        helper.succeedWhen(() -> {
            met[0] |= docking.getBoundingBox().intersects(parked.getBoundingBox());
            if (!met[0] || helper.getTick() < 20) {
                throw failure(helper, "waiting for the docking pod to reach the parked one");
            }
            for (PodEntity pod : List.of(parked, docking, besideParked, putDown)) {
                if (pod.hull() != FULL_HULL) {
                    throw failure(helper, "docking beside a parked pod should cost nothing; a pod has %s", pod.hull());
                }
            }
            pilot.releaseInput();
            pilot.leave();
            for (PodEntity pod : List.of(parked, docking, besideParked, putDown)) {
                pod.discard();
            }
        });
    }

    private static PodEntity owned(GameTestHelper helper, Vec3 at, CharterId owner) {
        PodEntity pod = helper.spawn(PodRegistry.POD, at);
        PodComponents.register(pod, owner);
        return pod;
    }
}
