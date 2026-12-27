package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.deposit;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.give;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.stand;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;

import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.SharedEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TownBayEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #2279: the hangar roof's hatch, the bay's places round it, and a pilot lowering a wreck in tow
 * through it, onto the floor, with a Mole and with a rescue tug, and restoring it at the console.
 */
public class HangarHatchTest {
    /** Blocks over the anchor the roof's layer is, as the hangar is built. A copy, so a changed hall fails. */
    private static final int ROOF_UP = 8;
    /** The hatch's cells each way from the anchor. */
    private static final int HATCH_HALF = 2;
    /** Blocks from the anchor's middle to the hatch's edge. */
    private static final double HATCH_EDGE = HATCH_HALF + 0.5;
    /** Blocks over the bay's floor a tower starts at, so what it tows hangs over the roof. */
    private static final int START_UP = 17;
    /** The pilot holds the rotor while the pod sinks faster than this, in blocks per tick: a normal sink. */
    private static final double SINK = 0.2;
    /** Ticks a descent may take before the test fails. */
    private static final int DESCENT_TICKS = 700;
    /** The first column, along X and along Z, of the chunk the unloaded frame's case loads (TestSiteTable). */
    private static final int FAR = 170_000;

    private static final int HIGH_Y = 200; // fixed-pos: open sky over land no test builds on

    /** The bay door's span along Z from the anchor's middle, on the east side. */
    private static final double DOOR_FROM = -2.5;

    private static final double DOOR_TO = 1.5;

    /** How far from the anchor's middle a Mole tower drives before it lands, clear of what it set down. */
    private static final double ASIDE = 3.5;

    /** Blocks east of the anchor at which a pod stands on the street, clear of the bay's door. */
    private static final double STREET = 13;

    private static final int DOOR_TICKS = 200;

    private enum Leg {
        LOWER,
        ASIDE,
        LAND,
        DONE
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theRoofHasAHatchAndTheBayKeepsItsPlacesRoundIt(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        BlockPos anchor = hangarAnchor(helper);
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> {
            for (int dx = -HATCH_HALF; dx <= HATCH_HALF; dx++) {
                for (int dz = -HATCH_HALF; dz <= HATCH_HALF; dz++) {
                    for (int up = ROOF_UP; up <= ROOF_UP + 3; up++) {
                        BlockPos pos = anchor.offset(dx, up, dz);
                        expect(helper, level.getBlockState(pos).isAir(), "the hatch is shut at %s", pos);
                    }
                }
            }
            BlockPos frame = anchor.offset(HATCH_HALF + 1, ROOF_UP, 0);
            expect(helper, level.getBlockState(frame).is(ColonyKit.LUME_BAND), "no frame at %s", frame);
            BlockPos lamp = anchor.offset(HATCH_HALF + 1, ROOF_UP + 1, HATCH_HALF + 1);
            expect(helper, level.getBlockState(lamp).is(ColonyBlocks.COMPANY_LAMP), "no lamp at %s", lamp);
            List<String> problems = new ArrayList<>();
            // A block a player leaves in the middle of the hole does not turn the bay back into the old grid.
            level.setBlockAndUpdate(anchor.above(ROOF_UP), Blocks.STONE.defaultBlockState());
            Vec3 plugged;
            try {
                plugged = Hangar.freeSlot(level, anchor, Chassis.MOLE)
                        .orElseThrow(() -> failure(helper, "the bay has no free place for a Mole"))
                        .subtract(Vec3.atBottomCenterOf(anchor));
            } finally {
                // The roof is the shared colony's: put back however this ends.
                level.setBlockAndUpdate(anchor.above(ROOF_UP), Blocks.AIR.defaultBlockState());
            }
            expect(
                    helper,
                    Math.max(Math.abs(plugged.x), Math.abs(plugged.z)) > HATCH_EDGE,
                    "with a block in the hatch a Mole parks at %s from the anchor",
                    plugged);
            for (Chassis chassis : Chassis.drawn()) {
                List<PodEntity> parked = new ArrayList<>();
                List<Boolean> inDoorway = new ArrayList<>();
                for (var slot = Hangar.freeSlot(level, anchor, chassis);
                        slot.isPresent();
                        slot = Hangar.freeSlot(level, anchor, chassis)) {
                    Vec3 off = slot.get().subtract(Vec3.atBottomCenterOf(anchor));
                    double clear = Math.max(Math.abs(off.x), Math.abs(off.z)) - chassis.width() / 2;
                    if (clear < HATCH_EDGE) {
                        problems.add(chassis.id() + " parks under the hatch at " + off);
                    }
                    inDoorway.add(off.x > 0
                            && off.z + chassis.width() / 2 > DOOR_FROM
                            && off.z - chassis.width() / 2 < DOOR_TO);
                    PodEntity pod = TestEntities.create(PodRegistry.typeOf(chassis), level);
                    pod.setPos(slot.get());
                    level.addFreshEntity(pod);
                    parked.add(pod);
                }
                if (parked.isEmpty()) {
                    problems.add("no place for a " + chassis.id());
                }
                parked.forEach(PodEntity::discard);
                int first = inDoorway.indexOf(true);
                if (first >= 0 && inDoorway.subList(first, inDoorway.size()).contains(false)) {
                    problems.add(chassis.id() + " fills the doorway before the rest: " + inDoorway);
                }
                if (chassis == Chassis.MOLE && first < 0) {
                    problems.add("no place of a Mole is in the doorway, so their order is not tested");
                }
            }
            expect(helper, problems.isEmpty(), "%s", String.join("\n", problems));
            helper.succeed();
        });
    }

    /** A bay built before the hatch has no frame in its roof, and keeps the old grid: the anchor first. */
    @GameTest
    public void aBayWithNoHatchFillsFromTheAnchor(GameTestHelper helper) {
        BlockPos anchor = helper.absolutePos(new BlockPos(3, 2, 3));
        Vec3 slot = Hangar.freeSlot(helper.getLevel(), anchor, Chassis.MOLE)
                .orElseThrow(() -> failure(helper, "a bay with no hatch has no free place"));
        expect(helper, slot.equals(Vec3.atBottomCenterOf(anchor)), "the first place is %s, not %s", slot, anchor);
        helper.succeed();
    }

    /**
     * With the frame's chunk not loaded the bay cannot tell whether its roof has a hatch, and keeps the ring: the
     * grid's first place, the anchor, would be under one. One chunk is loaded by itself, so its eastern neighbour,
     * which holds the frame, is not.
     */
    @GameTest
    public void anUnloadedFrameKeepsTheRing(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        BlockPos anchor = new BlockPos(FAR + 14, HIGH_Y, FAR + 8);
        BlockPos frame = anchor.offset(HATCH_HALF + 1, ROOF_UP, 0);
        // sync-load: one chunk that nothing else holds, loaded alone so that the one east of it stays out
        level.getChunk(anchor);
        expect(helper, !LoadedBlocks.isLoaded(level, frame), "the frame's chunk at %s is loaded already", frame);
        Vec3 off = Hangar.freeSlot(level, anchor, Chassis.MOLE)
                .orElseThrow(() -> failure(helper, "no free place in the loaded half of the bay"))
                .subtract(Vec3.atBottomCenterOf(anchor));
        expect(helper, !LoadedBlocks.isLoaded(level, frame), "asking for a place loaded the frame's chunk");
        expect(
                helper,
                Math.max(Math.abs(off.x), Math.abs(off.z)) > HATCH_EDGE,
                "with the frame not loaded a Mole parks at %s from the anchor",
                off);
        helper.succeed();
    }

    @GameTest(environment = TownBayEnvironments.HATCH_MOLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DESCENT_TICKS)
    public void aMoleLowersAWreckThroughTheHatchAndItIsRestoredUnhurt(GameTestHelper helper) {
        lower(helper, PodRegistry.POD, PodRegistry.POD, "hatch-mole");
    }

    @GameTest(environment = TownBayEnvironments.HATCH_TUG, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DESCENT_TICKS)
    public void aTugLowersAWreckStraightDownDocksAndLeavesItRestorable(GameTestHelper helper) {
        lower(helper, PodRegistry.TUG, PodRegistry.POD, "hatch-tug");
    }

    @GameTest(environment = TownBayEnvironments.HATCH_WIDEST, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DESCENT_TICKS)
    public void theWidestAndTallestWreckPassesTheHatchUnderATug(GameTestHelper helper) {
        lower(helper, PodRegistry.TUG, PodRegistry.HAULER, "hatch-hauler");
    }

    /**
     * The tallest and widest pod drives out of the bay by its door, 4 x 4, onto the street (#2550): by its pilot's
     * keys, along the door's middle, without a scratch.
     */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DESCENT_TICKS)
    public void aHaulerDrivesOutOfTheBaysDoor(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        BlockPos anchor = hangarAnchor(helper);
        Vec3 floor = Vec3.atBottomCenterOf(anchor);
        double middle = floor.z + (DOOR_FROM + DOOR_TO) / 2;
        PodEntity[] pod = {null};
        float[] hull = {0};
        long[] started = {0};
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> {
            MockPlayer pilot = member(helper, "door-hauler");
            pod[0] = TestEntities.create(PodRegistry.HAULER, level);
            pod[0].setPos(floor.x, floor.y, middle);
            pod[0].setYRot(-90);
            level.addFreshEntity(pod[0]);
            TestCleanups.onFinish(helper, () -> {
                pilot.leave();
                pod[0].discard();
            });
            PodComponents.register(pod[0], charterOf(helper, pilot).id());
            pod[0].setFuel(5f);
            pilot.teleportTo(level, floor, -90, 0);
            expect(helper, pilot.player().startRiding(pod[0], true, false), "the pilot boards the Hauler");
            pilot.setInput(new Input(true, false, false, false, false, false, false));
            hull[0] = pod[0].hull();
            started[0] = helper.getTick();
        });
        TestTicks.each(helper, () -> {
            if (pod[0] == null || started[0] < 0) {
                return;
            }
            if (pod[0].getX() - floor.x > STREET) {
                expect(helper, pod[0].hull() == hull[0], "the door cost it hull: %s", pod[0].hull());
                started[0] = -1;
                helper.succeed();
            } else if (helper.getTick() - started[0] > DOOR_TICKS) {
                throw failure(
                        helper,
                        "the Hauler did not get out of the door, it is at %s from the anchor",
                        pod[0].position().subtract(floor));
            }
        });
    }

    /**
     * A pilot in a tower of {@code towerType} lowers a wreck of {@code wreckType} through the hatch. A Mole sets it
     * down, drives aside and lands beside it; a tug comes straight down and docks. Neither is hurt, the wreck rests on
     * the floor under the hatch, and the console restores it.
     */
    private static void lower(
            GameTestHelper helper, EntityType<PodEntity> towerType, EntityType<PodEntity> wreckType, String name) {
        ServerLevel level = server(helper).overworld();
        BlockPos anchor = hangarAnchor(helper);
        Vec3 floor = Vec3.atBottomCenterOf(anchor);
        boolean tug = towerType == PodRegistry.TUG;
        PodEntity[] pods = {null, null};
        MockPlayer[] pilot = {null};
        Leg[] leg = {Leg.LOWER};
        float[] towerHull = {0};
        float[] health = {0};
        long[] started = {0};
        Runnable end = () -> {
            if (pilot[0] != null) {
                pilot[0].leave();
            }
            for (PodEntity pod : pods) {
                if (pod != null) {
                    pod.discard();
                }
            }
        };
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> {
            pods[0] = TestEntities.create(towerType, level);
            pods[0].setPos(floor.add(0, START_UP, 0));
            level.addFreshEntity(pods[0]);
            pods[1] = TestEntities.create(wreckType, level);
            double below = (pods[0].getBbWidth() + pods[1].getBbWidth()) / 2 + 5;
            pods[1].setPos(floor.add(0, START_UP - below, 0));
            level.addFreshEntity(pods[1]);
            pilot[0] = member(helper, name);
            PodComponents.register(pods[0], charterOf(helper, pilot[0]).id());
            PodComponents.register(pods[1], charterOf(helper, pilot[0]).id());
            pods[1].damageHull(pods[1].maxHull());
            PodTowing.attach(pods[0], pods[1]);
            pilot[0].teleportTo(level, floor.add(0, START_UP, 0), 0, 0);
            expect(helper, pilot[0].player().startRiding(pods[0], true, false), "the pilot boards the tower");
            towerHull[0] = pods[0].hull();
            health[0] = pilot[0].player().getHealth();
            started[0] = helper.getTick();
        });
        TestTicks.each(helper, () -> {
            PodEntity tower = pods[0];
            PodEntity wreck = pods[1];
            if (tower == null || leg[0] == Leg.DONE) {
                return;
            }
            try {
                MockPlayer rider = pilot[0];
                double height = tower.getY() - floor.y;
                double sink = -tower.getDeltaMovement().y;
                boolean rotor = sink > SINK;
                boolean forward = false;
                switch (leg[0]) {
                    case LOWER -> {
                        // A tug comes straight down and rests on the floor; a Mole keeps over the wreck's top.
                        if (!tug && wreck.getY() - floor.y < 0.05 && height < ROOF_UP - tower.getBbHeight() - 0.5) {
                            leg[0] = Leg.ASIDE;
                        }
                        if (tug && tower.onGround()) {
                            leg[0] = Leg.LAND;
                        }
                    }
                    case ASIDE -> {
                        // Hover while driving west, out from over the wreck.
                        rotor = tower.getDeltaMovement().y < 0;
                        tower.setYRot(90);
                        forward = true;
                        if (tower.getX() <= floor.x - ASIDE) {
                            leg[0] = Leg.LAND;
                        }
                    }
                    case LAND, DONE -> {}
                }
                boolean docks = tug && leg[0] == Leg.LAND;
                if (!tower.isRemoved()) {
                    rider.setInput(docks ? Input.EMPTY : new Input(forward, false, false, false, rotor, false, false));
                }
                boolean settled = tug ? tower.isRemoved() : leg[0] == Leg.LAND && tower.onGround() && sink < 0.01;
                if (!settled) {
                    expect(
                            helper,
                            helper.getTick() - started[0] < DESCENT_TICKS,
                            "the wreck did not come down: leg %s, tower at %s, wreck at %s, from the anchor %s",
                            leg[0],
                            tower.position(),
                            wreck.position(),
                            floor);
                    return;
                }
                leg[0] = Leg.DONE;
                expect(helper, wreck.getY() - floor.y < 0.05, "the wreck rests on the floor, at %s", wreck.position());
                expect(
                        helper,
                        Math.abs(wreck.getX() - floor.x) < 1.0 && Math.abs(wreck.getZ() - floor.z) < 1.0,
                        "it came down under the hatch, at %s",
                        wreck.position());
                expect(helper, tug || tower.hull() == towerHull[0], "the tower was hurt: hull %s", tower.hull());
                expect(helper, rider.player().getHealth() == health[0], "the pilot was hurt");
                restore(helper, wreck, rider);
                end.run();
                helper.succeed();
            } catch (RuntimeException failed) {
                end.run();
                throw failed;
            }
        });
    }

    /** The pilot, on foot at the console, restores the wreck lowered into the bay. */
    private static void restore(GameTestHelper helper, PodEntity wreck, MockPlayer pilot) {
        BlockPos console =
                HangarConsole.find(server(helper)).orElseThrow(() -> failure(helper, "the hangar has no console"));
        pilot.player().stopRiding();
        stand(helper, pilot, console);
        deposit(helper, pilot, FoundingMoleHangarTest.RICH);
        HangarTuning.DEFAULT
                .restoreCost(wreck.chassis())
                .catalyst()
                .ifPresent(ore -> give(pilot.player(), OreRegistry.item(ore.ore()), ore.count()));
        WorldData.swap(server(helper))
                .with(TownPower.TYPE, TownPowers.on())
                .run(() -> expectDone(
                        helper,
                        Terminals.act(pilot.player(), console, HangarTerminal.RESTORE_WRECK, new CompoundTag()),
                        "restoring the lowered wreck"));
        expect(helper, !Wrecks.isWreck(wreck), "the lowered wreck is restored");
    }
}
