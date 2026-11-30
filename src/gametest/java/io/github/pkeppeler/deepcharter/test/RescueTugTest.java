package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.TugTuning;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartFitting;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1627, the rescue tug (ADR 0128): one seat, no drill and no parts, a cable for wrecks only at
 * one load whatever the wreck holds, lost and not wrecked when its hull runs out, and a tank that always keeps the
 * climb home. {@link RescueTugHangarTest} has the purchase and the dock.
 *
 * <p>The fuel tests drive the real tug in rooms of layer 1: a climb with a wreck in tow burns less a block than the
 * reserve keeps, a tug at its reserve idles without burning it, and a tug below its range is held at it. With a full
 * tank reaching past the deepest floor, they make the deepest round trip safe.
 */
public class RescueTugTest {
    /** The rooms, a row along x in layer 1, one per test that needs height. */
    private static final int ROOM_X = 27000;

    private static final int ROOM_STEP = 32;
    private static final int ROOM_Z = 27000;
    private static final int ROOM_SIDE = 12;
    private static final int ROOM_HEIGHT = 45;
    private static final int ROOM_FLOOR = TestLayers.worldY(1, 60);
    /**
     * Blocks the tug must climb before the burn is measured, so its rotor has reached its speed, and before the
     * measuring stops.
     */
    private static final double CLIMB_START = 2;

    private static final double CLIMB_END = 38;
    /** Ticks the reserve test idles a tug at its reserve. */
    private static final int IDLE_TICKS = 400;
    /** Ticks the hold test watches a tug below its range. */
    private static final int HOLD_TICKS = 80;
    /** Blocks above the floor a held tug starts, and how far over it the range ends. */
    private static final int HOLD_START = 15;

    private static final int HOLD_ABOVE = 12;
    /** Ticks after which a refused pilot has been sent the line. */
    private static final int LINE_TICKS = 81;

    private static final float EPSILON = 1e-4f;
    /** Ticks after which a mock has recorded a line the server sent it. */
    private static final int MESSAGE_TICKS = 4;

    @GameTest
    public void aTugHasOneSeatNoPartsAndAHitboxThatFitsEveryBore(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        MockPlayer pilot = MockPlayers.join(helper, "tug-pilot");
        MockPlayer second = MockPlayers.join(helper, "tug-stowaway");
        try {
            Chassis chassis = tug.chassis();
            expect(
                    helper,
                    chassis.isTug()
                            && chassis.seats() == 1
                            && !chassis.takesParts()
                            && tug.getBbWidth() == 0.95f
                            && tug.getBbHeight() == 1.9f
                            && chassis.boreWidth() == 1,
                    "the tug is one seat and no parts in a 0.95 x 1.9 hitbox, got %s",
                    chassis);
            expect(
                    helper,
                    !Chassis.all().contains(chassis),
                    "the tug is no working chassis: Chassis.all() leaves it out");
            expect(helper, Chassis.drawn().contains(chassis), "the tug is drawn, so it has a look and a model");
            expect(helper, pilot.player().startRiding(tug, true, false), "the pilot boards the tug");
            expect(
                    helper,
                    !second.player().startRiding(tug, true, false)
                            && tug.getPassengers().size() == 1,
                    "a second player finds no seat, the tug carries %s",
                    tug.getPassengers());
            CharterId charter = foundCharter(helper, pilot);
            PodComponents.register(tug, charter);
            expect(
                    helper,
                    PartFitting.check(pilot.player(), tug, ComponentTrack.DRILL)
                            .equals(Optional.of(PartFitting.Refusal.NO_PARTS)),
                    "a part unit is refused on a tug, got %s",
                    PartFitting.check(pilot.player(), tug, ComponentTrack.DRILL));
            helper.succeed();
        } finally {
            pilot.leave();
            second.leave();
            tug.discard();
            clearFloor(helper);
        }
    }

    @GameTest(maxTicks = LINE_TICKS + 20)
    public void aTugsPilotCannotDrillAndIsToldWhy(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        MockPlayer pilot = MockPlayers.join(helper, "tug-driller");
        expect(helper, pilot.player().startRiding(tug, true, false), "the pilot boards the tug");
        // Sprint with no direction held is the drill's key for down.
        pilot.setInput(Inputs.SPRINT);
        helper.runAfterDelay(LINE_TICKS, () -> {
            try {
                expect(
                        helper,
                        helper.getBlockState(new BlockPos(1, 1, 1)).is(Blocks.STONE) && !tug.drilling(),
                        "the tug must not bore the floor under it, it drills %s",
                        tug.drilling());
                expectTold(helper, pilot.actionBarMessages(), "deepcharter.pod.tug.no_drill");
                helper.succeed();
            } finally {
                pilot.leave();
                tug.discard();
                clearFloor(helper);
            }
        });
    }

    @GameTest
    public void aTugTowsOnlyAWreckAtOneLoadWhateverItHolds(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        PodEntity working = helper.spawn(PodRegistry.POD, new Vec3(5.5, 2, 1.5));
        PodEntity wreck = helper.spawn(PodRegistry.POD, new Vec3(1.5, 2, 5.5));
        wreck.damageHull(wreck.maxHull());
        MockPlayer person = MockPlayers.join(helper, "tug-hooker");
        try {
            person.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
            expect(helper, use(person, tug) == InteractionResult.SUCCESS, "picking the tug on foot works");
            expect(helper, use(person, working) == InteractionResult.FAIL, "a tug cannot tow a pod that still works");
            expect(helper, !PodTowing.isTowed(working), "the working pod stays off the cable");
            helper.runAfterDelay(2, () -> {
                try {
                    expectTold(
                            helper,
                            person.actionBarMessages(),
                            "message.deepcharter.towing.refused.tug_tows_wrecks_only");
                    expect(helper, Wrecks.isWreck(wreck), "the second pod is a wreck");
                    expect(helper, use(person, wreck) == InteractionResult.SUCCESS, "the tug hooks the wreck");
                    expect(
                            helper,
                            PodTowing.towerId(wreck).equals(Optional.of(tug.getUUID())),
                            "the wreck hangs from the tug, its tower is %s",
                            PodTowing.towerId(wreck));
                    expect(
                            helper,
                            Math.abs(PodEvents.extraMass(tug) - TugTuning.DEFAULT.towLoad()) < EPSILON,
                            "the wreck weighs the tug's tow load %s, it weighs %s",
                            TugTuning.DEFAULT.towLoad(),
                            PodEvents.extraMass(tug));
                    helper.succeed();
                } finally {
                    person.leave();
                    tug.discard();
                    working.discard();
                    wreck.discard();
                    clearFloor(helper);
                }
            });
        } catch (RuntimeException failed) {
            person.leave();
            tug.discard();
            working.discard();
            wreck.discard();
            clearFloor(helper);
            throw failed;
        }
    }

    @GameTest
    public void aTugWhoseHullRunsOutIsLostAndLeavesNoWreck(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        PodEntity wreck = helper.spawn(PodRegistry.POD, new Vec3(1.5, 2, 5.5));
        wreck.damageHull(wreck.maxHull());
        PodTowing.attach(tug, wreck);
        MockPlayer pilot = MockPlayers.join(helper, "tug-lost");
        Runnable end = () -> {
            pilot.leave();
            tug.discard();
            wreck.discard();
            clearFloor(helper);
        };
        try {
            CharterId charter = foundCharter(helper, pilot);
            PodComponents.register(tug, charter);
            expect(helper, pilot.player().startRiding(tug, true, false), "the pilot boards the tug");
            tug.damageHull(tug.maxHull());
            // Only round where the tug stood: other tests' tugs stand in their own structures nearby.
            AABB around = tug.getBoundingBox().inflate(2);
            List<PodEntity> tugs = helper.getLevel()
                    .getEntitiesOfClass(PodEntity.class, around, pod -> pod.getType() == PodRegistry.TUG);
            expect(helper, tug.isRemoved() && tugs.isEmpty(), "the tug is gone, and no tug wreck lies there: %s", tugs);
            expect(helper, !PodTowing.isTowed(wreck), "the wreck it towed is off the cable");
            expect(
                    helper,
                    HangarData.readable(helper.getLevel().getServer())
                            .flatMap(data -> data.slotOf(pilot.player().getUUID()))
                            .isEmpty(),
                    "the tug held no Mole place for its pilot");
            expect(helper, !pilot.player().isAlive(), "the pilot meets a wrecked pod's crew's fate");
        } catch (RuntimeException failed) {
            end.run();
            throw failed;
        }
        // The mock records what the server told it a tick after.
        helper.runAfterDelay(MESSAGE_TICKS, () -> {
            try {
                expectTold(helper, pilot.chatMessages(), "deepcharter.wreck.tug_lost");
                helper.succeed();
            } finally {
                end.run();
            }
        });
    }

    @GameTest
    public void aFullTugKeepsTheClimbHomeFromTheDeepestFloorAndTimeToFindTheWreck(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        try {
            PodStats stats = PodStats.of(tug);
            TugTuning tuning = TugTuning.DEFAULT;
            int deepest = TugTuning.deepestCampaignDepth();
            float spare = stats.tankLitres() - tuning.reserveLitres(stats, deepest);
            float travel = tuning.travelSeconds() * stats.movingLitresPerSecond();
            expect(helper, tug.fuel() == PodTuning.DEFAULT.shell().fullFuel(), "a new tug is full, has %s", tug.fuel());
            expect(
                    helper,
                    PodTug.depthLimit(tug) >= deepest,
                    "a full tug keeps the climb home from %s m, the deepest floor is %s m",
                    PodTug.depthLimit(tug),
                    deepest);
            expect(
                    helper,
                    spare + EPSILON >= travel,
                    "a full tank holds %s L beyond the deepest floor's reserve, %s s of driving needs %s L",
                    spare,
                    tuning.travelSeconds(),
                    travel);
            helper.succeed();
        } finally {
            tug.discard();
            clearFloor(helper);
        }
    }

    /** The handbook's tug page quotes the tuned price, so a retune that forgets the text fails here. */
    @GameTest
    public void theHandbookQuotesTheTugsPrice(GameTestHelper helper) {
        String page = HandbookChaptersOneToFiveTest.lang()
                .get("deepcharter.handbook.chapter.deepcharter.fuel_is_life.text.4")
                .getAsString();
        String price = "$" + HangarTerminal.money(HangarTuning.DEFAULT.tugPrice());
        expect(helper, page.contains(price), "the tug page says the price %s", price);
        expect(helper, page.contains("RANGE"), "the tug page names the RANGE tab that shows its reserve");
        helper.succeed();
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 300)
    public void aTugClimbingWithAWreckInTowBurnsLessABlockThanItsReserveKeeps(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        Vec3 start = room(level, 0);
        PodEntity[] pods = {null, null};
        MockPlayer[] pilot = {null};
        float[] from = {Float.NaN, Float.NaN};
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            pods[0] = spawn(level, PodRegistry.TUG, start);
            pods[1] = spawn(level, PodRegistry.POD, start.add(0, 0, 4));
            pods[1].damageHull(pods[1].maxHull());
            PodTowing.attach(pods[0], pods[1]);
            pilot[0] = MockPlayers.join(level.getServer(), "tug-climber", level, start);
            expect(helper, pilot[0].player().startRiding(pods[0], true, false), "the pilot boards the tug");
            pilot[0].setInput(Inputs.JUMP);
        });
        TestTicks.each(helper, () -> {
            PodEntity tug = pods[0];
            if (tug == null) {
                return;
            }
            try {
                double climbed = tug.getY() - start.y;
                if (Float.isNaN(from[0])) {
                    if (climbed >= CLIMB_START) {
                        from[0] = litres(tug);
                        from[1] = (float) tug.getY();
                    } else if (tug.tickCount > 100) {
                        throw failure(helper, "a tug with a wreck in tow must climb, it is %s up", climbed);
                    }
                    return;
                }
                if (climbed < CLIMB_END) {
                    if (tug.tickCount > 250) {
                        throw failure(helper, "the tug should have climbed %s blocks, it is %s up", CLIMB_END, climbed);
                    }
                    return;
                }
                PodStats stats = PodStats.of(tug);
                float perBlock = (from[0] - litres(tug)) / (float) (tug.getY() - from[1]);
                float kept = TugTuning.DEFAULT.litresPerBlock(stats);
                expect(
                        helper,
                        perBlock > 0f && perBlock <= kept,
                        "a climb with a wreck in tow burns %s L a block, the reserve keeps %s",
                        perBlock,
                        kept);
                end(pods, pilot);
                helper.succeed();
            } catch (RuntimeException failed) {
                end(pods, pilot);
                throw failed;
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + IDLE_TICKS + 40)
    public void aTugAtItsReserveIdlesWithoutBurningItAndIsNeverStranded(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        Vec3 start = room(level, 1);
        PodEntity[] pods = {null, null};
        MockPlayer[] pilot = {null};
        float[] reserve = {0f};
        int[] age = {0};
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            pods[0] = spawn(level, PodRegistry.TUG, start);
            reserve[0] = PodTug.floorPercent(pods[0]);
            pods[0].setFuel(reserve[0]);
            pilot[0] = MockPlayers.join(level.getServer(), "tug-idler", level, start);
            expect(helper, pilot[0].player().startRiding(pods[0], true, false), "the pilot boards the tug");
        });
        TestTicks.each(helper, () -> {
            PodEntity tug = pods[0];
            if (tug == null || ++age[0] < IDLE_TICKS) {
                return;
            }
            try {
                expect(
                        helper,
                        tug.fuel() >= reserve[0] - EPSILON && !tug.stranded(),
                        "a tug at its reserve of %s%% keeps it idling and is not stranded: has %s%%, stranded %s",
                        reserve[0],
                        tug.fuel(),
                        tug.stranded());
                expect(
                        helper,
                        PodTug.depthLimit(tug) >= Depth.of(level, tug.getBlockY()),
                        "the tug's range %s m reaches its own depth %s m",
                        PodTug.depthLimit(tug),
                        Depth.of(level, tug.getBlockY()));
                end(pods, pilot);
                helper.succeed();
            } catch (RuntimeException failed) {
                end(pods, pilot);
                throw failed;
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + HOLD_TICKS + 40)
    public void aTugBelowItsRangeIsHeldAtItAndToldWhy(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        Vec3 floor = room(level, 2);
        Vec3 start = floor.add(0, HOLD_START, 0);
        int limitY = (int) floor.y + HOLD_START + HOLD_ABOVE;
        PodEntity[] pods = {null, null};
        MockPlayer[] pilot = {null};
        int[] age = {0};
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(floor), () -> {
            pods[0] = spawn(level, PodRegistry.TUG, start);
            PodStats stats = PodStats.of(pods[0]);
            float litres = TugTuning.DEFAULT.reserveLitres(stats, Depth.of(level, limitY));
            pods[0].setFuel(
                    litres / stats.tankLitres() * PodTuning.DEFAULT.shell().fullFuel());
            pilot[0] = MockPlayers.join(level.getServer(), "tug-held", level, start);
            expect(helper, pilot[0].player().startRiding(pods[0], true, false), "the pilot boards the tug");
        });
        TestTicks.each(helper, () -> {
            PodEntity tug = pods[0];
            if (tug == null || ++age[0] < HOLD_TICKS) {
                return;
            }
            try {
                expect(
                        helper,
                        tug.getBlockY() >= limitY - 1 && tug.getY() > start.y,
                        "a tug whose fuel keeps the climb from y %s is held there, not at %s",
                        limitY,
                        tug.getY());
                expectTold(helper, pilot[0].actionBarMessages(), "deepcharter.pod.tug.depth_held");
                end(pods, pilot);
                helper.succeed();
            } catch (RuntimeException failed) {
                end(pods, pilot);
                throw failed;
            }
        });
    }

    private static float litres(PodEntity tug) {
        return tug.fuel()
                / PodTuning.DEFAULT.shell().fullFuel()
                * PodStats.of(tug).tankLitres();
    }

    /** Room {@code index} of the row: a stone bed and open air over it; returns the middle of its floor. */
    private static Vec3 room(ServerLevel level, int index) {
        int x = ROOM_X + index * ROOM_STEP;
        RoomCarver.carve(
                level, x, x + ROOM_SIDE, ROOM_FLOOR - 2, ROOM_FLOOR - 1, ROOM_Z, ROOM_Z + ROOM_SIDE, Blocks.STONE);
        RoomCarver.carve(
                level, x, x + ROOM_SIDE, ROOM_FLOOR, ROOM_FLOOR + ROOM_HEIGHT, ROOM_Z, ROOM_Z + ROOM_SIDE, Blocks.AIR);
        return new Vec3(x + ROOM_SIDE / 2 + 0.5, ROOM_FLOOR, ROOM_Z + ROOM_SIDE / 2 + 0.5);
    }

    private static PodEntity spawn(ServerLevel level, EntityType<PodEntity> type, Vec3 at) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }

    private static void end(PodEntity[] pods, MockPlayer[] pilot) {
        if (pilot[0] != null) {
            pilot[0].leave();
        }
        for (PodEntity pod : pods) {
            if (pod != null) {
                pod.discard();
            }
        }
    }

    private static InteractionResult use(MockPlayer person, PodEntity pod) {
        return UseEntity.on(person.player(), pod.level(), InteractionHand.MAIN_HAND, pod);
    }

    private static CharterId foundCharter(GameTestHelper helper, MockPlayer founder) {
        if (Charters.found(
                        helper.getLevel().getServer(),
                        founder.player().getUUID(),
                        "Tug Test " + founder.player().getUUID().toString().substring(0, 8))
                .isPresent()) {
            throw failure(helper, "founding the charter should succeed");
        }
        return Charters.charterOfOrThrow(
                        helper.getLevel().getServer(), founder.player().getUUID())
                .orElseThrow()
                .id();
    }

    private static void expectTold(GameTestHelper helper, List<Component> told, String key) {
        expect(
                helper,
                told.stream()
                        .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                                && contents.getKey().equals(key)),
                "the player should be told %s, was told %s",
                key,
                told);
    }

    /** A stone floor under the test's pods, at y 1 of the structure. */
    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < 9; x++) {
            for (int z = 0; z < 9; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
    }

    private static void clearFloor(GameTestHelper helper) {
        for (int x = 0; x < 9; x++) {
            for (int z = 0; z < 9; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.AIR);
            }
        }
    }
}
