package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;

import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.repair.ThrownKitEntity;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.ThrowRoom;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for an explosive used from the seat of a flying pod (#1644, ADR 0126): it drops from under the pod,
 * falls, lands on the first solid block, and goes off {@code RepairTuning.dropFuseTicks} after it lands, with the blast
 * it has from a resting pod, centred where it landed. A pod still hovering in reach takes the hit; a charge that lands
 * on nothing it can clear fizzles, says so and goes back in the pack.
 *
 * <p>The scene is a {@link ThrowRoom}: a stone floor at {@code FLOOR}, a pod held hovering over {@code (x, Z)}, its
 * middle over the cell {@code (0, -1, 0)} the charge lands on, piloted by the room's person. A blasting or shaped
 * charge's face is {@code RepairTuning.looseWidth} cells across from that cell toward +x and +z, as a Mole's bore
 * square sits.
 */
public class DroppedChargeTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(DroppedChargeTest.class);
    private static final RepairTuning TUNING = RepairTuning.DEFAULT;
    private static final int WIDTH = TUNING.looseWidth();
    /** Rows over the floor a pod hovers out of the blast's reach, a plastic explosives cube's included. */
    private static final int HIGH = 7;
    /** Rows over the floor a pod hovers in the blast's reach. */
    private static final int LOW = 2;
    /** Ticks a drop may take to land. */
    private static final int LAND_BUDGET_TICKS = 60;

    private static final int SLACK_TICKS = 6;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 400;

    private static final int BLASTING_X = 9184;
    private static final int LOW_X = 9248;
    private static final int SHAPED_X = 9312;
    private static final int DYNAMITE_X = 9376;
    private static final int PLASTIC_X = 9440;
    private static final int FIZZLE_X = 9504;
    private static final int LAVA_X = 9568;
    private static final int SPARES_X = 9632;
    private static final int CLIMB_X = 9696;
    private static final int VOID_X = 9760;
    private static final int HULL_X = 9824;

    private interface Verify {
        void check(GameTestHelper helper, ThrowRoom room, PodEntity pod, float hullAtDrop);
    }

    private static void set(ThrowRoom room, int dx, int dy, int dz, Block block) {
        room.level().setBlock(room.cell(dx, dy, dz), block.defaultBlockState(), 2);
    }

    private static void expectAir(GameTestHelper helper, ThrowRoom room, BlockPos pos, String what) {
        expect(
                helper,
                room.level().getBlockState(pos).isAir(),
                "%s: %s should be air, was %s",
                what,
                pos,
                room.level().getBlockState(pos).getBlock());
    }

    private static Vec3 hover(ThrowRoom room, int rows) {
        BlockPos over = room.cell(0, rows, 0);
        return new Vec3(over.getX() + 0.5, over.getY(), over.getZ() + 0.5);
    }

    /**
     * Seats the room's person in a pod held {@code rows} over the floor, builds the extras with {@code build}, uses
     * {@code charge} from the seat, then checks the charge falls, lands, that {@code watched} stands until the drop
     * fuse is nearly out, and runs {@code verify} once it is past.
     */
    private static void dropThenBlast(
            GameTestHelper helper,
            int x,
            int rows,
            Consumer<ThrowRoom> build,
            Consumable charge,
            int[] watched,
            Verify verify) {
        PodEntity[] pod = {null};
        float[] hull = {0};
        int[] landedAt = {-1};
        boolean[] fell = {false};
        int fuse = TUNING.dropFuseTicks();
        ThrowRoom.start(
                helper,
                x,
                room -> {
                    build.accept(room);
                    pod[0] = seat(helper, room, rows);
                },
                room -> {
                    hold(pod[0], hover(room, rows));
                    ServerPlayer pilot = room.thrower().player();
                    if (room.ticks() == 2) {
                        expect(helper, !pod[0].onGround(), "the pod should be in flight");
                        hull[0] = pod[0].hull();
                        InteractionResult result = ChargeUse.use(pilot, charge);
                        expect(
                                helper,
                                result.consumesAction(),
                                "%s used in flight should drop, the use gave %s and the bar says %s",
                                charge,
                                result,
                                room.thrower().actionBarMessages());
                        expect(
                                helper,
                                pilot.getInventory().countItem(RepairRegistry.item(charge)) == 0,
                                "a dropped charge is used up");
                        return;
                    }
                    if (room.ticks() < 2) {
                        return;
                    }
                    BlockPos watch = room.cell(watched[0], watched[1], watched[2]);
                    boolean gone = room.level().getBlockState(watch).isAir();
                    if (landedAt[0] < 0) {
                        expect(helper, !gone, "the charge blew before it landed");
                        List<ThrownKitEntity> kits = room.kits();
                        if (!kits.isEmpty() && !kits.getFirst().landed()) {
                            fell[0] = true;
                            expect(
                                    helper,
                                    kits.getFirst().getItem().is(RepairRegistry.item(charge)),
                                    "the falling charge should look like %s, it is %s",
                                    charge,
                                    kits.getFirst().getItem());
                        }
                        if (room.kitLanded()) {
                            expect(helper, fell[0], "the charge should be seen falling before it lands");
                            landedAt[0] = room.ticks();
                        } else {
                            expect(helper, room.ticks() <= LAND_BUDGET_TICKS, "the charge never landed");
                        }
                        return;
                    }
                    int since = room.ticks() - landedAt[0];
                    if (since < fuse - SLACK_TICKS) {
                        expect(helper, !gone, "the charge blew %d ticks after landing: its fuse is %d", since, fuse);
                    } else if (since > fuse + SLACK_TICKS) {
                        expect(helper, room.kits().isEmpty(), "a charge that has blown is gone");
                        verify.check(helper, room, pod[0], hull[0]);
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }

    private static PodEntity seat(GameTestHelper helper, ThrowRoom room, int rows) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, room.level());
        pod.setPos(hover(room, rows));
        // No gravity, so the pod stays at its height through the tick as a pilot on the rotor holds it.
        pod.setNoGravity(true);
        room.level().addFreshEntity(pod);
        expect(helper, room.thrower().player().startRiding(pod), "the person could not board the pod");
        return pod;
    }

    /** Holds the pod where it hovers, as a pilot on the rotor does. */
    private static void hold(PodEntity pod, Vec3 at) {
        pod.setPos(at);
        pod.setDeltaMovement(Vec3.ZERO);
    }

    private static void expectHullLost(GameTestHelper helper, PodEntity pod, float hullAtDrop, double expected) {
        double lost = hullAtDrop - pod.hull();
        expect(helper, Math.abs(lost - expected) < 0.01, "the pod should lose %.2f hull, it lost %.2f", expected, lost);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aBlastingChargeUsedInFlightFallsAndBlastsTheBoreSquareWhereItLandsAfterItsFuse(GameTestHelper helper) {
        int bottom = -TUNING.chargeDepth();
        dropThenBlast(
                helper,
                BLASTING_X,
                HIGH,
                room -> set(room, 0, -1, 0, HazardBlocks.COMPANY_ROCK),
                Consumable.BLASTING_CHARGE,
                new int[] {0, -1, 0},
                (h, room, pod, hull) -> {
                    for (int dx = 0; dx < WIDTH; dx++) {
                        for (int dz = 0; dz < WIDTH; dz++) {
                            for (int dy = bottom; dy <= -1; dy++) {
                                expectAir(h, room, room.cell(dx, dy, dz), "inside the bore square");
                            }
                        }
                    }
                    ChargeUse.expectBlock(h, room.level(), room.cell(WIDTH, -1, 0), Blocks.STONE, "beside the square");
                    ChargeUse.expectBlock(h, room.level(), room.cell(0, bottom - 1, 0), Blocks.STONE, "under it");
                    expectHullLost(h, pod, hull, 0);
                    MockPlayer pilot = room.thrower();
                    expectLine(
                            h,
                            pilot,
                            Component.translatable(
                                    "message.deepcharter.repair.charge_dropped",
                                    blocks(TUNING.chargeReach()),
                                    TUNING.dropFuseTicks() / 20));
                    expectLine(
                            h,
                            pilot,
                            Component.translatable(
                                    "message.deepcharter.repair.charge_landed_clear", TUNING.dropFuseTicks() / 20));
                    expect(
                            h,
                            pilot.soundsHeardAtPlaces().stream()
                                    .anyMatch(sound -> sound.id()
                                            .equals(DeepSound.DRILL_DYNAMITE
                                                    .event()
                                                    .location())),
                            "the drop should be heard, the pilot heard %s",
                            pilot.soundsHeardAtPlaces());
                });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPodStillHoveringInReachWhenADroppedChargeGoesOffTakesTheHit(GameTestHelper helper) {
        dropThenBlast(
                helper,
                LOW_X,
                LOW,
                room -> set(room, 0, -1, 0, HazardBlocks.COMPANY_ROCK),
                Consumable.BLASTING_CHARGE,
                new int[] {0, -1, 0},
                (h, room, pod, hull) -> {
                    expectHullLost(h, pod, hull, TUNING.chargeDamage() * (1 - LOW / TUNING.chargeReach()));
                    // The pod is the pilot's shield: its hull takes the blast, not the pilot too.
                    ServerPlayer pilot = room.thrower().player();
                    expect(h, pilot.getHealth() == pilot.getMaxHealth(), "the pilot was hurt: %s", pilot.getHealth());
                    // The bar counts the climb left from the hover: the reach less the rows over the floor.
                    expectLine(
                            h,
                            room.thrower(),
                            Component.translatable(
                                    "message.deepcharter.repair.charge_landed",
                                    blocks(TUNING.chargeReach() - LOW),
                                    TUNING.dropFuseTicks() / 20));
                });
    }

    /**
     * A drop that never lands goes back in the pack, and the bar says so: it never blew. The charge is taken out of
     * the world while it falls, as its chunk unloading under it or the bottom of the world does (both remove it; the
     * bottom of a layer is too far down for a test to wait out the fall).
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDroppedChargeThatNeverLandsIsGivenBack(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ThrowRoom.start(helper, VOID_X, room -> pod[0] = seat(helper, room, HIGH), room -> {
            hold(pod[0], hover(room, HIGH));
            ServerPlayer pilot = room.thrower().player();
            if (room.ticks() == 2) {
                expect(
                        helper,
                        ChargeUse.use(pilot, Consumable.BLASTING_CHARGE).consumesAction(),
                        "the charge should drop");
            } else if (room.ticks() == 3) {
                List<ThrownKitEntity> kits = room.kits();
                expect(helper, kits.size() == 1 && !kits.getFirst().landed(), "the charge should be falling");
                kits.getFirst().remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            } else if (room.ticks() == 5) {
                expect(
                        helper,
                        pilot.getInventory().countItem(RepairRegistry.item(Consumable.BLASTING_CHARGE)) == 1,
                        "a charge lost before it landed goes back in the pack");
                expectLine(
                        helper,
                        room.thrower(),
                        Component.translatable("message.deepcharter.repair.charge_lost_dropped"));
                pod[0].discard();
                helper.succeed();
            }
        });
    }

    /** As a seated charge is, a drop is refused, and kept, when the pod could not live through its blast. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDropIsRefusedAndKeptOnAHullNoMoreThanTheBlast(GameTestHelper helper) {
        PodEntity[] pod = {null};
        Component[] expected = {Component.empty()};
        ThrowRoom.start(
                helper,
                HULL_X,
                room -> {
                    set(room, 0, -1, 0, HazardBlocks.COMPANY_ROCK);
                    pod[0] = seat(helper, room, HIGH);
                },
                room -> {
                    hold(pod[0], hover(room, HIGH));
                    ServerPlayer pilot = room.thrower().player();
                    if (room.ticks() == 2) {
                        pod[0].setHull(TUNING.chargeDamage());
                        expect(
                                helper,
                                !ChargeUse.use(pilot, Consumable.BLASTING_CHARGE)
                                        .consumesAction(),
                                "a pod with no more hull than the blast should be refused the drop");
                        expect(
                                helper,
                                pilot.getInventory().countItem(RepairRegistry.item(Consumable.BLASTING_CHARGE)) == 1,
                                "a refused drop stays in the pack");
                        expected[0] = Component.translatable(
                                "message.deepcharter.repair.charge_hull_low_dropped", "20", "20.0");
                    } else if (room.ticks() == 4) {
                        expect(helper, room.kits().isEmpty(), "a refused drop drops nothing");
                        expectLine(helper, room.thrower(), expected[0]);
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }

    /**
     * Pacing in the player's units (#1644): a stock Mole hovering low over the floor drops plastic explosives, the
     * blast that stands tallest over where it lands, and the pilot holds the rotor. In the drop fuse it climbs out of
     * reach and takes nothing. The rows climbed by the blast go to the log.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPilotWhoClimbsAfterTheDropIsClearOfTheTallestBlastBeforeItGoesOff(GameTestHelper helper) {
        PodEntity[] pod = {null};
        float[] hull = {0};
        int[] landedAt = {-1};
        int fuse = TUNING.dropFuseTicks();
        ThrowRoom.start(helper, CLIMB_X, room -> pod[0] = seat(helper, room, LOW), room -> {
            MockPlayer pilot = room.thrower();
            if (room.ticks() < 2) {
                hold(pod[0], hover(room, LOW));
                return;
            }
            if (room.ticks() == 2) {
                hold(pod[0], hover(room, LOW));
                hull[0] = pod[0].hull();
                expect(
                        helper,
                        ChargeUse.use(pilot.player(), Consumable.PLASTIC_EXPLOSIVES)
                                .consumesAction(),
                        "the plastic explosives should drop");
                pod[0].setNoGravity(false);
            }
            pilot.setInput(JUMP);
            if (landedAt[0] < 0) {
                if (room.kitLanded()) {
                    landedAt[0] = room.ticks();
                }
                expect(helper, room.ticks() <= LAND_BUDGET_TICKS, "the charge never landed");
                return;
            }
            if (room.ticks() - landedAt[0] == fuse - 1) {
                LOGGER.info(
                        "[dropped-charge] a stock Mole holding the rotor from {} rows climbed to {} rows over"
                                + " the floor in the {} tick fuse; plastic explosives reach {} rows",
                        LOW,
                        String.format(
                                Locale.ROOT,
                                "%.2f",
                                pod[0].getY() - room.cell(0, 0, 0).getY()),
                        fuse,
                        TUNING.plasticRadius() + 1 + TUNING.chargeReach());
            }
            if (room.ticks() - landedAt[0] > fuse + SLACK_TICKS) {
                pilot.setInput(Input.EMPTY);
                expectHullLost(helper, pod[0], hull[0], 0);
                pod[0].discard();
                helper.succeed();
            }
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aShapedChargeDroppedInFlightClearsTheCompanyRockColumnsWhereItLands(GameTestHelper helper) {
        int rock = 6;
        dropThenBlast(
                helper,
                SHAPED_X,
                HIGH,
                room -> {
                    for (int dy = -rock; dy <= -1; dy++) {
                        set(room, 0, dy, 0, HazardBlocks.COMPANY_ROCK);
                        set(room, 1, dy, 1, HazardBlocks.COMPANY_ROCK);
                    }
                },
                Consumable.SHAPED_CHARGE,
                new int[] {0, -1, 0},
                (h, room, pod, hull) -> {
                    for (int dy = -rock; dy <= -1; dy++) {
                        expectAir(h, room, room.cell(0, dy, 0), "the column the charge landed on");
                        expectAir(h, room, room.cell(1, dy, 1), "the column across the square");
                    }
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(0, -rock - 1, 0), Blocks.STONE, "under the column");
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(1, -1, 0), Blocks.STONE, "stone in the square: the drill's");
                });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void dynamiteDroppedInFlightClearsItsCubeRoundWhereItLands(GameTestHelper helper) {
        cube(helper, DYNAMITE_X, Consumable.DYNAMITE, TUNING.dynamiteRadius());
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void plasticExplosivesDroppedInFlightClearTheirCubeRoundWhereTheyLand(GameTestHelper helper) {
        cube(helper, PLASTIC_X, Consumable.PLASTIC_EXPLOSIVES, TUNING.plasticRadius());
    }

    private static void cube(GameTestHelper helper, int x, Consumable charge, int radius) {
        dropThenBlast(
                helper,
                x,
                HIGH,
                room -> set(room, 1, -1, 1, HazardBlocks.COMPANY_ROCK),
                charge,
                new int[] {0, -1, 0},
                (h, room, pod, hull) -> {
                    for (int dx = -radius; dx <= radius; dx++) {
                        for (int dz = -radius; dz <= radius; dz++) {
                            for (int dy = -radius; dy <= -1; dy++) {
                                if (dx != 1 || dz != 1 || dy != -1) {
                                    expectAir(h, room, room.cell(dx, dy, dz), "natural rock in the cube");
                                }
                            }
                        }
                    }
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(1, -1, 1), HazardBlocks.COMPANY_ROCK, "Company rock stays");
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(radius + 1, -1, 0), Blocks.STONE, "beside the cube");
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(0, -radius - 1, 0), Blocks.STONE, "under the cube");
                    expectHullLost(h, pod, hull, 0);
                    // The cube stands radius + 1 over the floor it lands on, so the climb clear is that and the reach.
                    expectLine(
                            h,
                            room.thrower(),
                            Component.translatable(
                                    "message.deepcharter.repair.charge_dropped",
                                    blocks(radius + 1 + TUNING.chargeReach()),
                                    TUNING.dropFuseTicks() / 20));
                });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aDroppedChargeThatLandsOnNoCompanyRockFizzlesSaysSoAndIsGivenBack(GameTestHelper helper) {
        fizzles(helper, FIZZLE_X, room -> {}, Consumable.BLASTING_CHARGE, "charge_no_company_rock_dropped");
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aDroppedShapedChargeOverLavaFizzlesRatherThanOpenIt(GameTestHelper helper) {
        fizzles(
                helper,
                LAVA_X,
                room -> {
                    set(room, 0, -1, 0, HazardBlocks.COMPANY_ROCK);
                    set(room, 0, -2, 0, Blocks.LAVA);
                },
                Consumable.SHAPED_CHARGE,
                "charge_opens_lava_dropped");
    }

    private static void fizzles(
            GameTestHelper helper, int x, Consumer<ThrowRoom> build, Consumable charge, String key) {
        PodEntity[] pod = {null};
        int[] landedAt = {-1};
        int fuse = TUNING.dropFuseTicks();
        ThrowRoom.start(
                helper,
                x,
                room -> {
                    build.accept(room);
                    pod[0] = seat(helper, room, HIGH);
                },
                room -> {
                    hold(pod[0], hover(room, HIGH));
                    ServerPlayer pilot = room.thrower().player();
                    if (room.ticks() == 2) {
                        expect(helper, ChargeUse.use(pilot, charge).consumesAction(), "%s should drop", charge);
                        return;
                    }
                    if (room.ticks() < 2) {
                        return;
                    }
                    if (landedAt[0] < 0) {
                        if (room.kitLanded() || (room.ticks() > 4 && room.kits().isEmpty())) {
                            landedAt[0] = room.ticks();
                        }
                        expect(helper, room.ticks() <= LAND_BUDGET_TICKS, "the charge never landed");
                        return;
                    }
                    if (room.ticks() - landedAt[0] > fuse + SLACK_TICKS) {
                        expect(helper, room.kits().isEmpty(), "a fizzled charge is gone");
                        expect(
                                helper,
                                !room.level().getBlockState(room.cell(0, -1, 0)).isAir(),
                                "a fizzled charge clears nothing");
                        expect(
                                helper,
                                pilot.getInventory().countItem(RepairRegistry.item(charge)) == 1,
                                "a fizzled charge goes back in the pack");
                        expectLine(helper, room.thrower(), Component.translatable("message.deepcharter.repair." + key));
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aDroppedChargeSparesWhatIsBuiltAndLava(GameTestHelper helper) {
        dropThenBlast(
                helper,
                SPARES_X,
                HIGH,
                room -> {
                    set(room, 0, -1, 0, HazardBlocks.COMPANY_ROCK);
                    set(room, 1, -1, 1, SlagBrick.BLOCK);
                    set(room, 0, -2, 1, Blocks.OAK_PLANKS);
                    set(room, 1, -3, 0, Blocks.LAVA);
                },
                Consumable.BLASTING_CHARGE,
                new int[] {0, -1, 0},
                (h, room, pod, hull) -> {
                    ChargeUse.expectBlock(h, room.level(), room.cell(1, -1, 1), SlagBrick.BLOCK, "a slag brick");
                    ChargeUse.expectBlock(h, room.level(), room.cell(0, -2, 1), Blocks.OAK_PLANKS, "planks");
                    ChargeUse.expectBlock(h, room.level(), room.cell(1, -3, 0), Blocks.LAVA, "lava");
                });
    }

    /** A distance as the bar says it: "1 block", "3 blocks". */
    private static Component blocks(double blocks) {
        return blocks == 1
                ? Component.translatable("message.deepcharter.repair.distance_one")
                : Component.translatable(
                        "message.deepcharter.repair.distance",
                        blocks == Math.rint(blocks) ? String.valueOf((long) blocks) : String.valueOf(blocks));
    }

    private static void expectLine(GameTestHelper helper, MockPlayer person, Component line) {
        expect(
                helper,
                person.actionBarMessages().stream().anyMatch(m -> m.getString().equals(line.getString())),
                "the bar should have said '%s', it said %s",
                line.getString(),
                person.actionBarMessages());
    }
}
