package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.LooseOreTuning;
import io.github.pkeppeler.deepcharter.pod.PodCues;
import io.github.pkeppeler.deepcharter.pod.PodCuesTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodMovement;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.TowTuning;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * The pod's load against its lift (#1449), and the ore a seated pilot carries in their pack, which weighs on the pod (#1446).
 */
public class PodLoadTest {
    private static final int FLOOR_Y = TestLayers.worldY(TestLayers.SURFACE, 1);
    private static final int FLOOR_RADIUS = 2;
    private static final float TOLERANCE = 1e-4f;
    /** What ore in a rider's pack weighs, as a multiple of its mass (ADR 0110). */
    private static final float LOOSE = LooseOreTuning.DEFAULT.weightFactor();
    /** Ticks of held jump in which an unloaded pod climbs well clear of its floor. */
    private static final int CLIMB_TICKS = 15;
    /**
     * Blocks a load under the climb limit rises in {@link #CLIMB_TICKS}: an einsteinium, a platinium and an ironium in
     * the pack (45 of 50) rise well over this.
     */
    private static final double CLIMBED = 0.1;
    /** The no-brake warning's lang key (#1971). */
    private static final String NO_BRAKE = "deepcharter.pod.no_brake";
    /**
     * Blocks a pod drops from in the brake tests: a load over the brake limit lands well past the hard-landing speed
     * from here.
     */
    private static final double DROP = 24;
    /**
     * Ticks after which a pilot over the brake limit has been told: the line's wait and two more. A drop of {@link
     * #DROP} with a load of 83 has fallen about 13 blocks by then, so the pod is still in the air.
     */
    private static final int TOLD_BY_TICKS = PodCuesTuning.DEFAULT.noBrakeDelayTicks() + 2;
    /** Ticks a drop of {@link #DROP} takes to land and settle, with time to spare at the slowest held-rotor sink. */
    private static final int DROP_TICKS = 120;
    /**
     * Ticks of a simulated fall in the brake-limit sum: about 60 time constants of the drag, so the sink has settled.
     */
    private static final int SETTLE_TICKS = 3000;
    /** Load units each side of the brake limit the near-limit cases sit. */
    private static final float NEAR = 0.5f;
    /** #1971's tug: the load at which it lands hard with the rotor held. */
    private static final float TUG_LOAD = 83f;
    /** The overload line's key: the load is in the bay, so it names the dump keys. */
    private static final String OVERLOADED = "deepcharter.pod.overloaded";
    /** Ticks each burn is measured over: two seconds. */
    private static final int BURN_TICKS = 40;
    /** The share the measured burn ratio may stray from the rates' ratio: a tick's rounding at either end. */
    private static final double BURN_SLACK = 0.1;

    /** A pod on a small stone floor with a mock pilot seated. */
    private record Rig(GameTestHelper helper, PodEntity pod, MockPlayer pilot) {
        static Rig build(GameTestHelper helper, String name) {
            return build(helper, name, PodRegistry.POD);
        }

        static Rig build(GameTestHelper helper, String name, EntityType<PodEntity> chassis) {
            return build(helper, name, chassis, 0);
        }

        /** A pod {@code height} blocks over the floor, at rest. */
        static Rig build(GameTestHelper helper, String name, EntityType<PodEntity> chassis, double height) {
            floor(helper, Blocks.STONE);
            PodEntity pod =
                    helper.spawn(chassis, new Vec3(FLOOR_RADIUS + 0.5, FLOOR_Y + 1 + height, FLOOR_RADIUS + 0.5));
            return new Rig(helper, pod, seat(helper, pod, name));
        }

        void finish() {
            pilot.leave();
            pod.discard();
            floor(helper, Blocks.AIR);
        }
    }

    /** A mock player seated in {@code pod}'s next free seat. */
    private static MockPlayer seat(GameTestHelper helper, PodEntity pod, String name) {
        MockPlayer rider = MockPlayers.join(helper, name);
        rider.teleportTo(helper.getLevel(), pod.position(), 0f, 0f);
        if (!rider.player().startRiding(pod)) {
            rider.leave();
            throw failure(helper, "%s could not mount the pod", name);
        }
        return rider;
    }

    private static void floor(GameTestHelper helper, Block block) {
        for (int x = 0; x <= 2 * FLOOR_RADIUS; x++) {
            for (int z = 0; z <= 2 * FLOOR_RADIUS; z++) {
                helper.setBlock(new BlockPos(x, FLOOR_Y, z), block);
            }
        }
    }

    private static void near(GameTestHelper helper, String what, double expected, double actual) {
        expect(helper, Math.abs(expected - actual) <= TOLERANCE, "%s should be %s, got %s", what, expected, actual);
    }

    /**
     * #1446: ore in a seated pilot's pack rode with no weight, so a pack was free cargo. It weighs on the pod now,
     * double its mass (ADR 0110) and on top of the bay's (never counted twice), and a pack heavier than the engine
     * keeps the pod on the ground.
     */
    @GameTest(maxTicks = 60)
    public void aSeatedPilotsPackOreWeighsOnThePodAndKeepsAHeavyPodDown(GameTestHelper helper) {
        Rig rig = Rig.build(helper, "pack-ore pilot");
        float ironium = OreType.IRONIUM.mass();
        float goldium = OreType.GOLDIUM.mass();
        rig.pod.cargo().tryAdd(rig.pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
        rig.pod.cargo().tryAdd(rig.pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
        rig.pilot.player().getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), 3));
        near(helper, "the bay's mass with two goldium", 2 * goldium, rig.pod.cargoMass());
        near(
                helper,
                "the pod's extra mass with three ironium in the pack",
                3 * ironium * LOOSE,
                PodEvents.extraMass(rig.pod));
        // Enough pack ore to outweigh the engine on its own: the rotor gets no lift at all.
        int heavy = (int) Math.ceil(PodStats.of(rig.pod).enginePower() / ironium);
        rig.pilot.player().getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), heavy));
        double startY = rig.pod.getY();
        rig.pilot.setInput(JUMP);
        helper.runAfterDelay(CLIMB_TICKS, () -> {
            try {
                expect(
                        helper,
                        rig.pod.getY() - startY < TOLERANCE && !rig.pod.flying(),
                        "a pilot with %s ironium in the pack outweighs the engine, yet the pod rose %s (flying %s)",
                        heavy + 3,
                        rig.pod.getY() - startY,
                        rig.pod.flying());
                helper.succeed();
            } finally {
                rig.finish();
            }
        });
    }

    /**
     * A passenger's pack weighs on the pod as the pilot's does: a Prospector's second seat carried ore for free. Once the passenger
     * gets out their pack weighs nothing on the pod.
     */
    @GameTest(maxTicks = 40)
    public void aPassengersPackOreWeighsOnThePodUntilTheyGetOut(GameTestHelper helper) {
        Rig rig = Rig.build(helper, "seat pilot", PodRegistry.PROSPECTOR);
        MockPlayer passenger = seat(helper, rig.pod, "seat passenger");
        try {
            passenger.player().getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), 3));
            near(
                    helper,
                    "the extra mass of a passenger with three ironium",
                    3 * OreType.IRONIUM.mass() * LOOSE,
                    PodEvents.extraMass(rig.pod));
            passenger.player().stopRiding();
            near(helper, "the extra mass once the passenger is out", 0, PodEvents.extraMass(rig.pod));
            helper.succeed();
        } finally {
            passenger.leave();
            rig.finish();
        }
    }

    /**
     * A towed pod weighs with everything its own extra mass counts: the pack of whoever sits in it and its lining bricks, on top of the
     * cable's base mass and its bay.
     */
    @GameTest(maxTicks = 40)
    public void aTowedPodWeighsWithItsRidersPackAndItsBricks(GameTestHelper helper) {
        Rig rig = Rig.build(helper, "tow pilot");
        PodEntity towed = helper.spawn(PodRegistry.POD, new Vec3(FLOOR_RADIUS + 0.5, FLOOR_Y + 1, FLOOR_RADIUS + 2.4));
        MockPlayer rider = seat(helper, towed, "towed rider");
        int bricks = 4;
        try {
            towed.cargo().tryAdd(towed, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
            rider.player().getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), 2));
            PodLining.modify(towed, state -> state.fused(0, bricks));
            PodTowing.attach(rig.pod, towed);
            near(
                    helper,
                    "the tower's extra mass",
                    TowTuning.DEFAULT.baseMass()
                            + OreType.GOLDIUM.mass()
                            + 2 * OreType.IRONIUM.mass() * LOOSE
                            + bricks * PodLiningTuning.DEFAULT.brickMass(),
                    PodEvents.extraMass(rig.pod));
            helper.succeed();
        } finally {
            PodTowing.detach(towed);
            rider.leave();
            towed.discard();
            rig.finish();
        }
    }

    /**
     * A lining pod's rotor has no thrust, held still by the arm rather than by weight, so its climb limit is the engine's power: a load
     * between a stock Mole's climb limit and its engine does not light OVERLOADED while it lines.
     */
    @GameTest(maxTicks = 40)
    public void aLiningPodsClimbLimitIsTheEngine(GameTestHelper helper) {
        Rig rig = Rig.build(helper, "lining pilot");
        try {
            for (int i = 0; i < 3; i++) {
                rig.pod.cargo().tryAdd(rig.pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM));
            }
            PodLining.modify(
                    rig.pod,
                    state -> LiningStocks.state(state.spoil(), state.bricks(), state.used(), true, state.dry()));
            PodStats stats = PodStats.of(rig.pod);
            PodLoad load = PodLoad.of(rig.pod, stats);
            expect(
                    helper,
                    stats.thrustAcceleration() == 0f && load.load() > 50f && load.load() < stats.enginePower(),
                    "the rig should be a lining pod (thrust %s) with a load between 50 and the engine, got %s",
                    stats.thrustAcceleration(),
                    load);
            near(helper, "a lining pod's climb limit", stats.enginePower(), load.climbLimit());
            expect(helper, !load.cannotClimb(), "a lining pod with %s does not read OVERLOADED", load);
            helper.succeed();
        } finally {
            rig.finish();
        }
    }

    /**
     * The load is the bay, the pilot's whole pack (ore and fuel), a towed pod with its own cargo and the lining's bricks, against the engine's power;
     * and the client's copy of the extra mass is the server's after the pod's tick.
     */
    @GameTest(maxTicks = 40)
    public void theLoadIsTheBayThePackATowAndTheBricksAgainstTheEngine(GameTestHelper helper) {
        Rig rig = Rig.build(helper, "load pilot");
        PodEntity towed = helper.spawn(PodRegistry.POD, new Vec3(FLOOR_RADIUS + 0.5, FLOOR_Y + 1, FLOOR_RADIUS + 2.4));
        int bricks = 10;
        rig.pod.cargo().tryAdd(rig.pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
        rig.pod.cargo().tryAdd(rig.pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
        towed.cargo().tryAdd(towed, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
        rig.pilot.player().getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), 1));
        rig.pilot.player().getInventory().add(new ItemStack(Items.COAL, 8));
        PodTowing.attach(rig.pod, towed);
        PodLining.modify(rig.pod, state -> state.fused(0, bricks));
        double expected = 2 * OreType.GOLDIUM.mass()
                + OreType.IRONIUM.mass() * LOOSE
                + 8 * FuelTuning.DEFAULT.weight().coal()
                + TowTuning.DEFAULT.baseMass()
                + OreType.IRONIUM.mass()
                + bricks * PodLiningTuning.DEFAULT.brickMass();
        PodLoad load = PodLoad.of(rig.pod);
        try {
            near(helper, "the load of bay, pack, tow and bricks", expected, load.load());
            near(helper, "the limit", PodStats.of(rig.pod).enginePower(), load.limit());
            near(helper, "the load past the bay", PodEvents.extraMass(rig.pod), load.load() - rig.pod.cargoMass());
        } catch (RuntimeException e) {
            PodTowing.detach(towed);
            towed.discard();
            rig.finish();
            throw e;
        }
        helper.runAfterDelay(2, () -> {
            try {
                near(
                        helper,
                        "the extra mass the client is sent",
                        PodEvents.extraMass(rig.pod),
                        Versioned.readable(rig.pod, PodLoad.EXTRA).orElseThrow().mass());
                helper.succeed();
            } finally {
                PodTowing.detach(towed);
                towed.discard();
                rig.finish();
            }
        });
    }

    /**
     * Lift and the load share one source: under the limit the held rotor thrusts, at the limit it does not and the load leaves no lift, and ore
     * taken from the bay (as a dump takes it) brings the load under the limit on the same tick.
     */
    @GameTest(maxTicks = 60)
    public void theRotorThrustsExactlyWhileTheLoadIsUnderTheLimit(GameTestHelper helper) {
        Rig rig = Rig.build(helper, "limit pilot");
        float limit = PodStats.of(rig.pod).enginePower();
        int einsteinium = 4;
        for (int i = 0; i < einsteinium; i++) {
            rig.pod.cargo().tryAdd(rig.pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM));
        }
        int under = (int) ((limit - rig.pod.cargoMass()) / (OreType.IRONIUM.mass() * LOOSE)) - 1;
        rig.pilot.player().getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), under));
        rig.pilot.setInput(JUMP);
        helper.runAfterDelay(2, () -> {
            PodLoad below = PodLoad.of(rig.pod);
            if (below.lift() == 0f || !rig.pod.flying()) {
                rig.finish();
                throw failure(helper, "a load of %s under the limit thrusts, flying %s", below, rig.pod.flying());
            }
            rig.pilot.player().getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), 1));
            helper.runAfterDelay(2, () -> {
                PodLoad at = PodLoad.of(rig.pod);
                if (at.lift() != 0f || rig.pod.flying()) {
                    rig.finish();
                    throw failure(
                            helper,
                            "a load of %s at the limit has no lift and does not thrust, flying %s",
                            at,
                            rig.pod.flying());
                }
                rig.pod.cargo().take(rig.pod, HoldReason.DUMPED, OreType.EINSTEINIUM, 1);
                try {
                    expect(
                            helper,
                            PodLoad.of(rig.pod).lift() > 0f,
                            "ore taken from the bay leaves the load under the limit on the same tick, got %s",
                            PodLoad.of(rig.pod));
                    helper.succeed();
                } finally {
                    rig.finish();
                }
            });
        });
    }

    /**
     * The climb limit is where the held rotor stops climbing, well under the engine's power: a load under it climbs, a
     * load over it stays on the ground while the engine still has lift left. An einsteinium and a platinium in the bay
     * and {@code packIronium} in the pack, where ore weighs {@link #LOOSE} times its mass.
     */
    private static void climbs(GameTestHelper helper, int packIronium, boolean expected) {
        Rig rig = Rig.build(helper, "climb pilot " + packIronium);
        rig.pod.cargo().tryAdd(rig.pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM));
        rig.pod.cargo().tryAdd(rig.pod, HoldReason.MINED, OreRegistry.stack(OreType.PLATINIUM));
        rig.pilot.player().getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), packIronium));
        PodLoad load = PodLoad.of(rig.pod);
        double startY = rig.pod.getY();
        rig.pilot.setInput(JUMP);
        helper.runAfterDelay(CLIMB_TICKS, () -> {
            try {
                double rose = rig.pod.getY() - startY;
                expect(
                        helper,
                        load.cannotClimb() != expected && (rose > CLIMBED) == expected && load.lift() > 0f,
                        "%s should %s and keep some lift (climb limit %s): it rose %s",
                        load,
                        expected ? "climb" : "not climb",
                        load.climbLimit(),
                        rose);
                helper.succeed();
            } finally {
                rig.finish();
            }
        });
    }

    @GameTest(maxTicks = 40)
    public void aLoadJustUnderTheClimbLimitClimbs(GameTestHelper helper) {
        climbs(helper, 1, true);
    }

    @GameTest(maxTicks = 40)
    public void aLoadJustOverTheClimbLimitDoesNotClimbThoughTheEngineStillLiftsSome(GameTestHelper helper) {
        climbs(helper, 2, false);
    }

    /**
     * The climb limit is the real tuning's, against the gravity the pod's own movement pulls it with ({@code gravityPull}): half the engine for a stock Mole,
     * whose thrust at full lift is twice gravity, and the whole engine for a pod with no gravity, which climbs while it has any lift.
     */
    @GameTest
    public void theClimbLimitIsWhereThrustPaysGravity(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(1.5, 3, 1.5));
        try {
            PodStats stats = PodStats.of(pod);
            near(helper, "a stock Mole's climb limit", 50, PodLoad.of(pod).climbLimit());
            pod.setNoGravity(true);
            near(
                    helper,
                    "the climb limit of a pod with no gravity",
                    stats.enginePower(),
                    PodLoad.of(pod).climbLimit());
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    // ---- the brake limit (#1971) and the straining rotor (#1963) ----

    /**
     * The fastest sink of a fall from rest with the rotor held all the way, under {@code load} on a pod of {@code
     * stats}: {@link PodMovement#thrust} and {@link PodTuning.Movement#fall}, the two rules {@code PodMovement} runs.
     */
    private static double heldFallSink(PodStats stats, float load) {
        PodTuning.Movement tuning = PodTuning.DEFAULT.movement();
        double thrust = PodMovement.thrust(stats, Math.max(0f, stats.enginePower() - load));
        double vy = 0;
        double fastest = 0;
        for (int i = 0; i < SETTLE_TICKS; i++) {
            vy = tuning.fall(vy + thrust, tuning.gravity());
            fastest = Math.max(fastest, -vy);
        }
        return fastest;
    }

    /**
     * #1971: the brake limit is the load at which a held rotor stops holding a fall to a safe landing. Half a unit
     * under it, the sink of a fall of any height settles under the hard-landing speed; half a unit over, it passes it.
     * A stock Mole's is about 59, over its climb limit of 50 and under its engine. The real pod's drops near the limit
     * are {@link #heldDropNear}'s.
     */
    @GameTest
    public void theBrakeLimitIsWhereAHeldRotorStopsHoldingAFall(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(1.5, 3, 1.5));
        try {
            PodStats stats = PodStats.of(pod);
            PodLoad load = PodLoad.of(pod, stats);
            float brake = load.brakeLimit();
            expect(
                    helper,
                    brake > load.climbLimit() && brake < load.limit() && Math.round(brake) == 59,
                    "a stock Mole's brake limit is about 59, between its climb limit and its engine, got %s",
                    load);
            double under = heldFallSink(stats, brake - NEAR);
            double over = heldFallSink(stats, brake + NEAR);
            expect(
                    helper,
                    under <= stats.hardLandingSpeed() && over > stats.hardLandingSpeed(),
                    "a held rotor holds a fall to %s a tick: %s under the brake limit %s it sinks at most %s, %s over %s",
                    stats.hardLandingSpeed(),
                    NEAR,
                    brake,
                    under,
                    NEAR,
                    over);
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    /** The lines the pilot was told with {@code key}, as their arguments, oldest first. */
    private static List<List<Object>> lines(MockPlayer pilot, String key) {
        return pilot.actionBarMessages().stream()
                .map(Component::getContents)
                .filter(contents -> contents instanceof TranslatableContents translatable
                        && translatable.getKey().equals(key))
                .map(contents -> List.of(((TranslatableContents) contents).getArgs()))
                .toList();
    }

    /** The key of the last action-bar line the pilot was told, or none. */
    private static String lastLine(MockPlayer pilot) {
        List<Component> told = pilot.actionBarMessages();
        return told.isEmpty()
                ? "none"
                : told.getLast().getContents() instanceof TranslatableContents translatable
                        ? translatable.getKey()
                        : told.getLast().getString();
    }

    /**
     * The landing speed of the pod's last landing, from the hull it lost: {@link HardLanding#hullDamage} turned back,
     * so the hard-landing speed itself for a landing that cost nothing.
     */
    private static double landingSpeed(PodEntity pod) {
        PodStats stats = PodStats.of(pod);
        float lost = pod.maxHull() - pod.hull();
        return stats.hardLandingSpeed() + lost / stats.hullDamagePerSpeed();
    }

    /**
     * The real pod near the brake limit, {@code offset} from it: it starts {@link #DROP} blocks up already sinking at
     * the hard-landing speed, as a long fall leaves it, and the pilot holds the rotor from the first tick. Under the
     * limit the held rotor slows it, so it lands at or under the hard-landing speed and loses no hull; over it the sink
     * keeps growing, so it lands past that speed and loses hull. Starting at the speed a long fall has reached keeps
     * the drop inside the test's room: from rest, half a unit off the limit takes about 70 blocks to tell apart.
     */
    private static void heldDropNear(GameTestHelper helper, float offset) {
        Rig rig = Rig.build(helper, "near brake pilot " + (offset > 0 ? "over" : "under"), PodRegistry.POD, DROP);
        PodLoad empty = PodLoad.of(rig.pod);
        rig.pod.setCargoMass(empty.brakeLimit() + offset);
        rig.pod.setDeltaMovement(0, -PodStats.of(rig.pod).hardLandingSpeed(), 0);
        PodLoad start = PodLoad.of(rig.pod);
        boolean over = offset > 0;
        rig.pilot.setInput(JUMP);
        helper.runAfterDelay(DROP_TICKS, () -> {
            try {
                double hard = PodStats.of(rig.pod).hardLandingSpeed();
                double landed = landingSpeed(rig.pod);
                expect(
                        helper,
                        rig.pod.onGround() && start.cannotBrake() == over && (over ? landed > hard : landed <= hard),
                        "a held rotor %s the brake limit (%s) should land %s the hard-landing speed %s: landed at %s"
                                + " (hull %s of %s), on the ground %s",
                        over ? "just over" : "just under",
                        start,
                        over ? "past" : "at or under",
                        hard,
                        landed,
                        rig.pod.hull(),
                        rig.pod.maxHull(),
                        rig.pod.onGround());
                helper.succeed();
            } finally {
                rig.finish();
            }
        });
    }

    @GameTest(maxTicks = DROP_TICKS + 20)
    public void aHeldRotorJustUnderTheBrakeLimitLandsAtMostAtTheHardLandingSpeed(GameTestHelper helper) {
        heldDropNear(helper, -NEAR);
    }

    @GameTest(maxTicks = DROP_TICKS + 20)
    public void aHeldRotorJustOverTheBrakeLimitLandsPastTheHardLandingSpeed(GameTestHelper helper) {
        heldDropNear(helper, NEAR);
    }

    /**
     * #1971's tug: a load of about 83, dropped {@link #DROP} blocks from rest with the rotor held from the first tick,
     * lands hard, and the pilot was told once while the pod was still in the air, with the load as the LOAD gauge
     * rounds it and the brake limit as the warning writes it.
     */
    @GameTest(maxTicks = DROP_TICKS + 20)
    public void aHeldRotorOverTheBrakeLimitLandsHardAndThePilotWasToldFirst(GameTestHelper helper) {
        Rig rig = Rig.build(helper, "brake pilot", PodRegistry.POD, DROP);
        rig.pod.setCargoMass(TUG_LOAD);
        PodLoad start = PodLoad.of(rig.pod);
        List<List<Object>> expected = List.of(List.of(start.shownLoad(), start.shownBrakeLimit()));
        rig.pilot.setInput(JUMP);
        helper.runAfterDelay(TOLD_BY_TICKS, () -> {
            List<List<Object>> told = lines(rig.pilot, NO_BRAKE);
            if (!told.equals(expected) || rig.pod.onGround()) {
                rig.finish();
                throw failure(
                        helper,
                        "with %s the pilot should be told %s before the pod lands, was told %s (on the ground %s)",
                        start,
                        expected,
                        told,
                        rig.pod.onGround());
            }
        });
        helper.runAfterDelay(DROP_TICKS, () -> {
            try {
                expect(
                        helper,
                        rig.pod.onGround()
                                && landingSpeed(rig.pod) > PodStats.of(rig.pod).hardLandingSpeed()
                                && lines(rig.pilot, NO_BRAKE).size() == 1,
                        "a held rotor under %s, dropped %s blocks, lands hard: landed at %s, told %s",
                        start,
                        DROP,
                        landingSpeed(rig.pod),
                        lines(rig.pilot, NO_BRAKE));
                helper.succeed();
            } finally {
                rig.finish();
            }
        });
    }

    /**
     * The overload line repeats while jump is held, but not over the no-brake line: once the pilot is told the brake
     * limit, the overload line holds off for {@link PodCuesTuning#noBrakeHoldTicks}, so the figures stay on the bar.
     * The pilot holds jump from the first tick: the overload line comes at once, the no-brake line a second later, and
     * the next overload line only after the hold.
     */
    @GameTest(maxTicks = 140)
    public void theNoBrakeLineHoldsTheBarBeforeTheOverloadLineRepeats(GameTestHelper helper) {
        Rig rig = Rig.build(helper, "hold pilot");
        rig.pod.setCargoMass(TUG_LOAD);
        rig.pilot.setInput(JUMP);
        int told = PodCuesTuning.DEFAULT.noBrakeDelayTicks();
        int held = told + PodCuesTuning.DEFAULT.noBrakeHoldTicks();
        helper.runAfterDelay(held - 2, () -> {
            String during = lastLine(rig.pilot);
            int overloadsDuring = lines(rig.pilot, OVERLOADED).size();
            helper.runAfterDelay(6, () -> {
                try {
                    expect(
                            helper,
                            during.equals(NO_BRAKE)
                                    && overloadsDuring == 1
                                    && lines(rig.pilot, OVERLOADED).size() == 2,
                            "through the hold the bar's last line is the no-brake line after one overload line, then the"
                                    + " overload line repeats: last %s with %s overload lines, then %s",
                            during,
                            overloadsDuring,
                            lines(rig.pilot, OVERLOADED).size());
                    helper.succeed();
                } finally {
                    rig.finish();
                }
            });
        });
    }

    /** The arguments of {@code line}. */
    private static List<Object> args(Component line) {
        return List.of(((TranslatableContents) line.getContents()).getArgs());
    }

    /**
     * The warning reads a load strictly over its limit and misses no load at or over the true limit: a load exactly at
     * a whole limit (59 against 59) and a load just over a fractional one (59.45 against 59.4) are each warned, as
     * "LOAD 59, brake limit 58", and a sweep of limits and loads finds no load at or over its limit unwarned and no
     * warning whose load is not over its limit. A load up to a unit short of the limit may be warned early.
     */
    @GameTest
    public void theNoBrakeWarningReadsALoadOverItsLimitAndMissesNoneAtIt(GameTestHelper helper) {
        PodLoad whole = new PodLoad(59f, 100f, 50f, 59f);
        PodLoad fractional = new PodLoad(59.45f, 100f, 50f, 59.4f);
        expect(
                helper,
                whole.cannotBrake()
                        && args(PodCues.noBrakeLine(whole)).equals(List.of(59, 58))
                        && fractional.cannotBrake()
                        && args(PodCues.noBrakeLine(fractional)).equals(List.of(59, 58)),
                "a load at a whole limit and one just over a fractional limit are warned as 59 over 58: %s %s, %s %s",
                whole.cannotBrake(),
                args(PodCues.noBrakeLine(whole)),
                fractional.cannotBrake(),
                args(PodCues.noBrakeLine(fractional)));
        for (int brakeTenths = 500; brakeTenths <= 700; brakeTenths++) {
            float brake = brakeTenths / 10f;
            for (int loadHundredths = 4000; loadHundredths <= 8000; loadHundredths++) {
                PodLoad load = new PodLoad(loadHundredths / 100f, 100f, 50f, brake);
                boolean missed = load.load() >= brake && !load.cannotBrake();
                boolean misread = load.cannotBrake() && load.shownLoad() <= load.shownBrakeLimit();
                boolean early = load.cannotBrake() && load.load() < brake - 1f;
                if (missed || misread || early) {
                    throw failure(
                            helper,
                            "%s: unwarned at or over its limit %s, warned with a load not over its limit %s, warned"
                                    + " more than a unit early %s",
                            load,
                            missed,
                            misread,
                            early);
                }
            }
        }
        helper.succeed();
    }

    /** The real pod loaded exactly to its brake limit is told, with the figures the warning rule gives. */
    @GameTest(maxTicks = 60)
    public void aLoadExactlyAtTheBrakeLimitIsTold(GameTestHelper helper) {
        Rig rig = Rig.build(helper, "at brake pilot");
        rig.pod.setCargoMass(PodLoad.of(rig.pod).brakeLimit());
        PodLoad at = PodLoad.of(rig.pod);
        helper.runAfterDelay(TOLD_BY_TICKS, () -> {
            try {
                List<List<Object>> told = lines(rig.pilot, NO_BRAKE);
                expect(
                        helper,
                        told.equals(List.of(List.of(at.shownLoad(), at.shownBrakeLimit())))
                                && at.shownLoad() > at.shownBrakeLimit(),
                        "a load exactly at the brake limit (%s) is told once, a load over its limit: told %s",
                        at,
                        told);
                helper.succeed();
            } finally {
                rig.finish();
            }
        });
    }

    /** A load that drops under the brake limit and comes back past it is told again, a second after it comes back. */
    @GameTest(maxTicks = 100)
    public void aLoadThatDropsUnderTheBrakeLimitAndComesBackIsToldAgain(GameTestHelper helper) {
        Rig rig = Rig.build(helper, "recross pilot");
        rig.pod.setCargoMass(TUG_LOAD);
        int wait = TOLD_BY_TICKS;
        helper.runAfterDelay(wait, () -> {
            int first = lines(rig.pilot, NO_BRAKE).size();
            rig.pod.setCargoMass(0f);
            helper.runAfterDelay(5, () -> {
                rig.pod.setCargoMass(TUG_LOAD);
                helper.runAfterDelay(wait, () -> {
                    try {
                        expect(
                                helper,
                                first == 1 && lines(rig.pilot, NO_BRAKE).size() == 2,
                                "the no-brake line comes once a crossing: %s after the first, %s after the second",
                                first,
                                lines(rig.pilot, NO_BRAKE).size());
                        helper.succeed();
                    } finally {
                        rig.finish();
                    }
                });
            });
        });
    }

    /**
     * A straining rotor burns at the moving rate, as a flying one does; a pod at rest burns at the idle rate. The load
     * is past the engine, so the rotor has no lift and the pod does not fly: only straining can count the held jump as
     * work. The burn follows the pilot's input, not the load (the load-scaled burn is declined, mechanics.md).
     */
    @GameTest(maxTicks = 2 * BURN_TICKS + 20)
    public void aStrainingRotorBurnsAtTheMovingRateAndAPodAtRestAtTheIdleRate(GameTestHelper helper) {
        Rig rig = Rig.build(helper, "burn pilot");
        rig.pod.setCargoMass(PodStats.of(rig.pod).enginePower() + 5f);
        PodTuning.Fuel fuel = PodTuning.DEFAULT.fuel();
        float atRest = rig.pod.fuel();
        helper.runAfterDelay(BURN_TICKS, () -> {
            float idleBurn = atRest - rig.pod.fuel();
            float held = rig.pod.fuel();
            rig.pilot.setInput(JUMP);
            helper.runAfterDelay(BURN_TICKS, () -> {
                try {
                    float strainBurn = held - rig.pod.fuel();
                    double ratio = strainBurn / idleBurn;
                    double expected = fuel.movingLitresPerSecond() / fuel.idleLitresPerSecond();
                    expect(
                            helper,
                            idleBurn > 0f
                                    && Math.abs(ratio - expected) < expected * BURN_SLACK
                                    && rig.pod.straining()
                                    && !rig.pod.flying(),
                            "a straining rotor burns %s times what a pod at rest does (the moving rate over the idle"
                                    + " rate), got %s (idle %s, straining %s, straining %s, flying %s)",
                            expected,
                            ratio,
                            idleBurn,
                            strainBurn,
                            rig.pod.straining(),
                            rig.pod.flying());
                    helper.succeed();
                } finally {
                    rig.finish();
                }
            });
        });
    }

    /**
     * #1963: a held rotor that cannot climb strains, so the pod is seen to try. Under the climb limit it flies and does
     * not strain; over it, with lift left, it strains; past the engine, with no lift at all, it strains still and the
     * pod stays down; let go, it stops.
     */
    @GameTest(maxTicks = 60)
    public void aHeldRotorStrainsWhileTheLoadCannotClimb(GameTestHelper helper) {
        Rig rig = Rig.build(helper, "strain pilot");
        PodLoad empty = PodLoad.of(rig.pod);
        double startY = rig.pod.getY();
        rig.pod.setCargoMass(empty.climbLimit() - 5f);
        rig.pilot.setInput(JUMP);
        helper.runAfterDelay(2, () -> {
            boolean light = rig.pod.flying() && !rig.pod.straining();
            rig.pod.setDeltaMovement(Vec3.ZERO);
            rig.pod.teleportTo(rig.pod.getX(), startY, rig.pod.getZ());
            rig.pod.setCargoMass(empty.climbLimit() + 5f);
            helper.runAfterDelay(2, () -> {
                boolean someLift = rig.pod.straining();
                rig.pod.setCargoMass(empty.limit() + 5f);
                helper.runAfterDelay(10, () -> {
                    boolean noLift = rig.pod.straining() && !rig.pod.flying() && rig.pod.getY() - startY < TOLERANCE;
                    rig.pilot.releaseInput();
                    helper.runAfterDelay(2, () -> {
                        try {
                            expect(
                                    helper,
                                    light && someLift && noLift && !rig.pod.straining(),
                                    "a held rotor strains exactly while it cannot climb: under the climb limit flying and"
                                            + " not straining %s, over it straining %s, past the engine straining and down"
                                            + " %s, let go not straining %s",
                                    light,
                                    someLift,
                                    noLift,
                                    !rig.pod.straining());
                            helper.succeed();
                        } finally {
                            rig.finish();
                        }
                    });
                });
            });
        });
    }
}
