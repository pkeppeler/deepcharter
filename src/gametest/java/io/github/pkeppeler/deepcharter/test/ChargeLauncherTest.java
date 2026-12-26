package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.repair.ChargeLauncher;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.LauncherTuning;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.repair.ThrownKitEntity;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LauncherScene;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.ThrowRoom;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the operator's charge launcher (#923) and the change of seat that reaches it (ADR 0260), on real
 * Badgers in {@link ThrowRoom}s: a charge flies to where {@link ChargeLauncher#aim} said, blasts there by the rules of
 * a dropped one and leaves the pod whole; a shot that would be wasted or reach the pod is refused and kept, with why;
 * and a rider changes seats and back without a pod ever flying itself.
 */
public class ChargeLauncherTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChargeLauncherTest.class);
    private static final RepairTuning TUNING = RepairTuning.DEFAULT;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 400;
    /** The first room's middle; each test's is 64 on from the one before, as {@code TestSiteTable} claims them. */
    private static final int X = 41040;

    private static final int STEP = 64;
    /** Rows of z from the room's middle to the pod's: near its south wall, with the length of the room ahead. */
    private static final int POD_Z = -16;
    /** Ticks a shot may take to land. */
    private static final int LAND_BUDGET_TICKS = 60;

    private static final int SLACK_TICKS = 6;
    /** How far a landing may lie from where the panel put it: a charge is a quarter of a block across. */
    private static final double AIM_SLACK = 0.3;

    private static int room(int index) {
        return X + index * STEP;
    }

    private static void set(ThrowRoom room, int dx, int dy, int dz, Block block) {
        room.level().setBlock(room.cell(dx, dy, dz), block.defaultBlockState(), 2);
    }

    /** A Badger at rest near the room's south wall, facing north to south (+z). */
    private static PodEntity badger(ThrowRoom room) {
        PodEntity pod = TestEntities.create(PodRegistry.BADGER, room.level());
        pod.setPos(Vec3.atLowerCornerOf(room.cell(0, 0, POD_Z)));
        pod.setYRot(0f);
        pod.setFuel(100f);
        room.level().addFreshEntity(pod);
        return pod;
    }

    /** The room's person alone at the launcher of a Badger at rest. */
    private static PodEntity operate(GameTestHelper helper, ThrowRoom room) {
        PodEntity pod = badger(room);
        pod.setOnGround(true);
        ServerPlayer operator = room.thrower().player();
        expect(helper, operator.startRiding(pod), "the person could not board the Badger");
        PodSeats.Swap swap = PodSeats.swap(pod, operator);
        expect(helper, swap == PodSeats.Swap.TO_LAUNCHER, "a lone pilot at rest takes the launcher, got %s", swap);
        return pod;
    }

    private static void lookAt(ServerPlayer player, Vec3 target) {
        float[] look = LauncherScene.look(player.getEyePosition(), target);
        player.setYRot(look[0]);
        player.setXRot(look[1]);
    }

    private static int held(ServerPlayer player, Consumable charge) {
        return player.getInventory().countItem(RepairRegistry.item(charge));
    }

    private static void expectLine(GameTestHelper helper, MockPlayer who, Component line) {
        expect(
                helper,
                who.actionBarMessages().contains(line),
                "the bar should say '%s', it said %s",
                line.getString(),
                who.actionBarMessages());
    }

    private static Component repairLine(String key, Object... args) {
        return Component.translatable("message.deepcharter.repair." + key, args);
    }

    /**
     * From a Badger at rest the operator, alone, fires {@code charge} toward {@code (tx, ty, tz)} of the room: it lands
     * where the aim said, the fuse burns from there, and {@code verify} is run once it is past, with the pod's hull
     * found whole.
     */
    private static void fire(
            GameTestHelper helper,
            int index,
            Consumer<ThrowRoom> build,
            Consumable charge,
            double[] target,
            BiConsumer<ThrowRoom, BlockPos> verify) {
        PodEntity[] pod = {null};
        float[] hull = {0};
        ChargeLauncher.Aim[] aim = {null};
        int[] landedAt = {-1};
        ThrowRoom.start(
                helper,
                room(index),
                room -> {
                    build.accept(room);
                    pod[0] = operate(helper, room);
                },
                room -> {
                    ServerPlayer operator = room.thrower().player();
                    if (room.ticks() < 5) {
                        return;
                    }
                    if (room.ticks() == 5) {
                        hull[0] = pod[0].hull();
                        lookAt(
                                operator,
                                Vec3.atLowerCornerOf(room.cell(0, 0, 0)).add(target[0], target[1], target[2]));
                        aim[0] = ChargeLauncher.aim(pod[0], operator, charge);
                        expect(helper, aim[0].refusal().isEmpty(), "the shot should be allowed: %s", aim[0]);
                        expect(
                                helper,
                                ChargeUse.use(operator, charge).consumesAction(),
                                "the operator's %s should fire, the bar says %s",
                                charge,
                                room.thrower().actionBarMessages());
                        expect(helper, held(operator, charge) == 0, "a fired charge is used up");
                        return;
                    }
                    if (landedAt[0] < 0) {
                        expect(helper, room.ticks() <= 5 + LAND_BUDGET_TICKS, "the charge never landed");
                        if (room.kitLanded()) {
                            landedAt[0] = room.ticks();
                            Vec3 at = room.kits().getFirst().position();
                            LOGGER.info(
                                    "[launcher] {} landed {} blocks off after {} ticks",
                                    charge,
                                    String.format("%.1f", at.distanceTo(pod[0].position())),
                                    room.ticks() - 5);
                            expect(
                                    helper,
                                    at.distanceTo(aim[0].at()) < AIM_SLACK,
                                    "it should land where the panel said, %s, it landed at %s",
                                    aim[0].at(),
                                    at);
                        }
                        return;
                    }
                    int since = room.ticks() - landedAt[0];
                    if (since < TUNING.dropFuseTicks() - SLACK_TICKS) {
                        expect(helper, !room.kits().isEmpty(), "it blew %d ticks after landing", since);
                    } else if (since > TUNING.dropFuseTicks() + SLACK_TICKS) {
                        expect(helper, room.kits().isEmpty(), "a charge that has blown is gone");
                        expect(
                                helper,
                                pod[0].hull() == hull[0],
                                "the pod that fired takes nothing: %s of %s",
                                pod[0].hull(),
                                hull[0]);
                        verify.accept(room, BlockPos.containing(aim[0].at()));
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void dynamiteFiredAtTheFloorFarOffClearsItsCubeThereAndSparesCrustAndWhatIsBuilt(GameTestHelper helper) {
        Block ore = OreRegistry.block(OreType.IRONIUM);
        fire(
                helper,
                0,
                room -> {
                    // Down one side, ore, which a blast destroys as it does today, and brick by turns. Down the other
                    // the grained crust, clear of the brick: it crumbles what is built against it.
                    for (int dz = -8; dz <= 20; dz++) {
                        set(room, -1, -1, dz, dz % 2 == 0 ? ore : Blocks.BRICKS);
                        set(room, 1, -1, dz, LayerBlocks.GRAINED_CRUST);
                    }
                },
                Consumable.DYNAMITE,
                new double[] {0.5, 2, 4.5},
                (room, struck) -> {
                    int dz = struck.getZ() - ThrowRoom.Z;
                    expect(helper, dz > 0, "it lands far down the room, at %d", dz);
                    for (int z = dz - 1; z <= dz + 1; z++) {
                        expect(
                                helper,
                                room.level().getBlockState(room.cell(0, -1, z)).isAir(),
                                "the floor's stone at %d is cleared",
                                z);
                        ChargeUse.expectBlock(
                                helper,
                                room.level(),
                                room.cell(-1, -1, z),
                                z % 2 == 0 ? Blocks.AIR : Blocks.BRICKS,
                                "ore is blown away and brick is not");
                        ChargeUse.expectBlock(
                                helper, room.level(), room.cell(1, -1, z), LayerBlocks.GRAINED_CRUST, "crust");
                    }
                    expect(
                            helper,
                            room.level()
                                    .getEntitiesOfClass(ItemEntity.class, new AABB(struck).inflate(6), item -> true)
                                    .isEmpty(),
                            "a blast yields no ore: the launcher gathers nothing");
                    expectLine(helper, room.thrower(), repairLine("launch_fired", TUNING.dropFuseTicks() / 20));
                    expectLine(helper, room.thrower(), repairLine("charge_landed_clear", TUNING.dropFuseTicks() / 20));
                    expect(
                            helper,
                            room.thrower().soundsHeardAtPlaces().stream()
                                    .anyMatch(sound -> sound.id()
                                            .equals(DeepSound.POD_LAUNCHER_FIRE
                                                    .event()
                                                    .location())),
                            "the shot is heard");
                    expect(
                            helper,
                            room.thrower().soundsHeardAtPlaces().stream()
                                    .anyMatch(sound -> sound.id()
                                            .equals(DeepSound.DRILL_PLASTIC
                                                    .event()
                                                    .location())),
                            "the blast 23 blocks off is heard by who fired it");
                });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aBlastingChargeFiredAtADensestoneWallBoresIntoIt(GameTestHelper helper) {
        densestoneWall(helper, 1, Consumable.BLASTING_CHARGE, TUNING.chargeSideDepth());
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aShapedChargeFiredAtADensestoneWallClearsItsRuns(GameTestHelper helper) {
        densestoneWall(helper, 2, Consumable.SHAPED_CHARGE, 4);
    }

    /** A Densestone wall 4 thick across the room: the charge clears {@code depth} of it, and no deeper. */
    private static void densestoneWall(GameTestHelper helper, int index, Consumable charge, int depth) {
        int wall = 4;
        fire(
                helper,
                index,
                room -> {
                    for (int dx = -4; dx <= 4; dx++) {
                        for (int dy = 0; dy <= 6; dy++) {
                            for (int dz = 0; dz < wall; dz++) {
                                set(room, dx, dy, dz, HazardBlocks.COMPANY_ROCK);
                            }
                        }
                    }
                },
                charge,
                new double[] {0.5, 3.5, 0},
                (room, struck) -> {
                    for (int dz = 0; dz < wall; dz++) {
                        BlockPos cell = new BlockPos(struck.getX(), struck.getY(), ThrowRoom.Z + dz);
                        if (dz < depth) {
                            expect(helper, room.level().getBlockState(cell).isAir(), "%s should be cleared", cell);
                        } else {
                            ChargeUse.expectBlock(
                                    helper, room.level(), cell, HazardBlocks.COMPANY_ROCK, "past its depth");
                        }
                    }
                });
    }

    /**
     * What cannot work is refused before it is fired, and stays in the pack with its reason: a landing with the pod in
     * the blast, a roof, open air past the reach, and a blasting charge at plain rock.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aShotThatWouldBeWastedOrReachThePodIsRefusedAndKept(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ThrowRoom.start(helper, room(3), room -> pod[0] = operate(helper, room), room -> {
            ServerPlayer operator = room.thrower().player();
            if (room.ticks() == 7) {
                // A bar's line reaches the client a tick after it is sent.
                for (String why :
                        List.of("launch_too_close", "launch_roof", "charge_no_company_rock_hand", "not_piloting")) {
                    expectLine(helper, room.thrower(), repairLine(why));
                }
                expectLine(
                        helper,
                        room.thrower(),
                        repairLine("launch_no_target", Math.round(LauncherTuning.DEFAULT.reachBlocks())));
                expect(helper, room.kits().isEmpty(), "a refused shot fires nothing");
                pod[0].discard();
                helper.succeed();
            }
            if (room.ticks() != 5) {
                return;
            }
            Vec3 middle = Vec3.atBottomCenterOf(room.cell(0, 0, 0));
            refused(helper, room, pod[0], Consumable.DYNAMITE, pod[0].position(), ChargeLauncher.Refusal.TOO_CLOSE);
            refused(
                    helper,
                    room,
                    pod[0],
                    Consumable.DYNAMITE,
                    operator.getEyePosition().add(0, 20, 4),
                    ChargeLauncher.Refusal.ROOF);
            refused(helper, room, pod[0], Consumable.BLASTING_CHARGE, middle, ChargeLauncher.Refusal.NO_DENSESTONE);
            // What is not an explosive is still the pilot's.
            expect(
                    helper,
                    !ChargeUse.use(operator, Consumable.HULL_NANOBOTS).consumesAction(),
                    "the operator mends no hull from the launcher");
            // From one corner the room is longer than the reach: a lob to the other is still in the air there.
            pod[0].setPos(Vec3.atLowerCornerOf(room.cell(-20, 0, POD_Z)));
            pod[0].positionRider(operator);
            refused(
                    helper,
                    room,
                    pod[0],
                    Consumable.DYNAMITE,
                    operator.getEyePosition().add(44, 14, 40),
                    ChargeLauncher.Refusal.NO_TARGET);
        });
    }

    private static void refused(
            GameTestHelper helper,
            ThrowRoom room,
            PodEntity pod,
            Consumable charge,
            Vec3 target,
            ChargeLauncher.Refusal why) {
        ServerPlayer operator = room.thrower().player();
        lookAt(operator, target);
        Optional<ChargeLauncher.Refusal> said =
                ChargeLauncher.aim(pod, operator, charge).refusal();
        expect(
                helper,
                said.equals(Optional.of(why)),
                "aimed at %s the panel should say %s, it says %s",
                target,
                why,
                said);
        expect(helper, !ChargeUse.use(operator, charge).consumesAction(), "%s should be refused for %s", charge, why);
        expect(helper, held(operator, charge) == 1, "a refused %s stays in the pack", charge);
        expect(
                helper,
                !operator.getCooldowns().isOnCooldown(new ItemStack(RepairRegistry.item(charge))),
                "a refused shot starts no reload");
    }

    /** One shot holds up the next, whatever it is, for the reload. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aShotHoldsUpEveryExplosiveForTheReload(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ItemStack plastic = new ItemStack(RepairRegistry.item(Consumable.PLASTIC_EXPLOSIVES));
        ThrowRoom.start(helper, room(4), room -> pod[0] = operate(helper, room), room -> {
            ServerPlayer operator = room.thrower().player();
            int reload = LauncherTuning.DEFAULT.reloadTicks();
            if (room.ticks() == 5) {
                lookAt(operator, Vec3.atBottomCenterOf(room.cell(0, 0, 4)));
                expect(helper, ChargeUse.use(operator, Consumable.DYNAMITE).consumesAction(), "the dynamite fires");
                expect(helper, operator.getCooldowns().isOnCooldown(plastic), "the plastic waits for the reload too");
            } else if (room.ticks() == 5 + reload - 3) {
                expect(helper, operator.getCooldowns().isOnCooldown(plastic), "the reload still runs");
            } else if (room.ticks() == 5 + reload + 3) {
                expect(helper, !operator.getCooldowns().isOnCooldown(plastic), "the reload is over");
                pod[0].discard();
                helper.succeed();
            }
        });
    }

    /**
     * Three aboard: the pilot drives while the operator aims across the way it drives, and the charge still lands where
     * the aim said when it was fired. The pilot cannot fire and the operator does not drive.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aShotFromAMovingPodLandsWhereTheAimSaid(GameTestHelper helper) {
        PodEntity[] pod = {null};
        MockPlayer[] crew = {null};
        ChargeLauncher.Aim[] aim = {null};
        ThrowRoom.start(
                helper,
                room(5),
                room -> {
                    pod[0] = badger(room);
                    crew[0] = board(helper, room, pod[0], "LauncherPilot");
                    board(helper, room, pod[0], "LauncherNavigator");
                    expect(helper, room.thrower().player().startRiding(pod[0]), "the operator could not board");
                },
                room -> {
                    ServerPlayer operator = room.thrower().player();
                    crew[0].setInput(FORWARD);
                    room.thrower().setInput(FORWARD);
                    if (room.ticks() == 12) {
                        expect(
                                helper,
                                pod[0].getControllingPassenger() == crew[0].player()
                                        && PodSeat.isOperator(pod[0], operator),
                                "the first aboard pilots and the third operates");
                        expect(
                                helper,
                                pod[0].getDeltaMovement().horizontalDistance() > 0.05,
                                "the pilot drives: %s",
                                pod[0].getDeltaMovement());
                        // Off to the side, so a shot that carried the pod's speed would land ahead of the mark.
                        lookAt(operator, Vec3.atBottomCenterOf(room.cell(18, 0, 2)));
                        aim[0] = ChargeLauncher.aim(pod[0], operator, Consumable.DYNAMITE);
                        expect(
                                helper,
                                ChargeUse.use(operator, Consumable.DYNAMITE).consumesAction(),
                                "the operator fires while the pilot drives: %s, the bar says %s",
                                aim[0],
                                room.thrower().actionBarMessages());
                    } else if (room.ticks() > 12 && room.kitLanded()) {
                        Vec3 at = room.kits().getFirst().position();
                        expect(
                                helper,
                                at.distanceTo(aim[0].at()) < AIM_SLACK,
                                "it should land where the aim said, %s, it landed at %s",
                                aim[0].at(),
                                at);
                        crew[0].releaseInput();
                        room.thrower().releaseInput();
                        room.kits().forEach(ThrownKitEntity::discard);
                        pod[0].ejectPassengers();
                        pod[0].discard();
                        helper.succeed();
                    }
                    expect(helper, room.ticks() <= 12 + LAND_BUDGET_TICKS, "the charge never landed");
                });
    }

    /**
     * The aim keeps a shot off the pod as it stands. One that then moves to where the charge lies is hit as by any
     * other charge, and everyone aboard is told to get clear until it blows.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodThatMovesIntoTheBlastAfterTheShotIsHit(GameTestHelper helper) {
        movesIntoTheBlast(helper, 10, 0, false);
    }

    /** With hardly any hull left, such a pod keeps the last of it: a crew is not wrecked by its own shot. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aCrewIsNeverWreckedByItsOwnShot(GameTestHelper helper) {
        movesIntoTheBlast(helper, 14, 3, false);
    }

    /** Nor when its pod was unloaded and came back while the charge flew: the same pod, but a new entity. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodThatWasReloadedIsStillTheOneThatFired(GameTestHelper helper) {
        movesIntoTheBlast(helper, 20, 3, true);
    }

    /**
     * The pod moves beside the landing place, on {@code hull} points or, with 0, its whole hull; {@code reloaded}, it
     * is there as a new entity with its old UUID.
     */
    private static void movesIntoTheBlast(GameTestHelper helper, int index, float hull, boolean reloaded) {
        PodEntity[] pod = {null};
        ThrowRoom.start(helper, room(index), room -> pod[0] = operate(helper, room), room -> {
            ServerPlayer operator = room.thrower().player();
            if (room.ticks() == 5) {
                lookAt(operator, Vec3.atBottomCenterOf(room.cell(0, 2, 4)));
                ChargeLauncher.Aim aim = ChargeLauncher.aim(pod[0], operator, Consumable.DYNAMITE);
                expect(helper, ChargeUse.use(operator, Consumable.DYNAMITE).consumesAction(), "the shot is allowed");
                if (reloaded) {
                    PodEntity old = pod[0];
                    operator.stopRiding();
                    old.discard();
                    pod[0] = TestEntities.create(PodRegistry.BADGER, room.level());
                    pod[0].setUUID(old.getUUID());
                    pod[0].setPos(old.position());
                    room.level().addFreshEntity(pod[0]);
                    expect(helper, operator.startRiding(pod[0]), "could not board the pod that came back");
                }
                // Beside the landing place, within the blast's reach and out of the charge's way.
                pod[0].setPos(aim.at().add(4, 0, 0));
                if (hull > 0) {
                    pod[0].setHull(hull);
                }
            } else if (room.ticks() == 5 + LAND_BUDGET_TICKS + TUNING.dropFuseTicks()) {
                expect(helper, room.kits().isEmpty(), "the charge should have blown");
                expect(helper, held(operator, Consumable.DYNAMITE) == 0, "the charge does not come back");
                expect(
                        helper,
                        hull > 0 ? pod[0].hull() == 1 && !Wrecks.isWreck(pod[0]) : pod[0].hull() < pod[0].maxHull(),
                        "the pod in the blast is hit and lives, its hull is %s",
                        pod[0].hull());
                for (int seconds = 2; seconds >= 1; seconds--) {
                    expectLine(helper, room.thrower(), repairLine("launch_get_clear", seconds));
                }
                pod[0].discard();
                helper.succeed();
            }
        });
    }

    /**
     * A creature close before the pod: a charge would drop back off it into the pod's reach, so the shot is refused and
     * kept, whatever the creature is.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aShotAtACreatureBesideThePodIsRefused(GameTestHelper helper) {
        PodEntity[] pod = {null};
        Drifter[] drifter = {null};
        ThrowRoom.start(
                helper,
                room(15),
                room -> {
                    pod[0] = operate(helper, room);
                    drifter[0] = drifter(room, Vec3.atBottomCenterOf(room.cell(0, 1, POD_Z + 5)));
                },
                room -> {
                    if (room.ticks() == 5) {
                        Vec3 at = drifter[0].getBoundingBox().getCenter();
                        refused(helper, room, pod[0], Consumable.DYNAMITE, at, ChargeLauncher.Refusal.TOO_CLOSE);
                    } else if (room.ticks() == 5 + LAND_BUDGET_TICKS) {
                        expect(helper, room.kits().isEmpty() && drifter[0].isAlive(), "nothing is fired");
                        expect(helper, pod[0].hull() == pod[0].maxHull(), "the pod loses no hull");
                        drifter[0].discard();
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }

    /** A strike is a person's blow to the families that ask: it breaks a Tally and takes its health off a Retained. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aStrikeBreaksATallyAndHurtsARetained(GameTestHelper helper) {
        PodEntity[] pod = {null};
        Mob[] struck = {null};
        float[] before = {0};
        List<EntityType<? extends Mob>> kinds = List.of(CreatureRegistry.TALLY, CreatureRegistry.LAMPLESS_FIGURE);
        ThrowRoom.start(helper, room(16), room -> pod[0] = operate(helper, room), room -> {
            ServerPlayer operator = room.thrower().player();
            int turn = room.ticks() / 100;
            int tick = room.ticks() % 100;
            if (turn == kinds.size()) {
                pod[0].discard();
                helper.succeed();
            } else if (tick == 5) {
                struck[0] = TestEntities.mob(kinds.get(turn), room.level());
                struck[0].setNoAi(true);
                struck[0].setPos(Vec3.atBottomCenterOf(room.cell(0, 0, -4)));
                room.level().addFreshEntity(struck[0]);
                before[0] = struck[0].getHealth();
            } else if (tick == 8) {
                lookAt(operator, struck[0].getBoundingBox().getCenter().add(0, 0.5, 0));
                ChargeLauncher.Aim aim = ChargeLauncher.aim(pod[0], operator, Consumable.BLASTING_CHARGE);
                expect(
                        helper,
                        aim.strikes() && aim.refusal().isEmpty(),
                        "it should strike %s: %s",
                        kinds.get(turn),
                        aim);
                expect(
                        helper,
                        ChargeUse.use(operator, Consumable.BLASTING_CHARGE).consumesAction(),
                        "the shot is fired");
            } else if (tick == 90) {
                float taken = LauncherTuning.DEFAULT.strikeDamage();
                expect(
                        helper,
                        turn == 0 ? !struck[0].isAlive() : struck[0].getHealth() == before[0] - taken,
                        "%s had %s health and has %s",
                        kinds.get(turn),
                        before[0],
                        struck[0].getHealth());
                struck[0].discard();
            }
        });
    }

    /** Under water the drag is another, and a charge still lands where the aim said. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aShotThroughWaterLandsWhereTheAimSaid(GameTestHelper helper) {
        fire(
                helper,
                17,
                room -> {
                    // A walled trough before the pod, full to over the line of fire.
                    for (int dz = POD_Z + 3; dz <= 9; dz++) {
                        for (int dy = 0; dy <= 4; dy++) {
                            for (int dx = -3; dx <= 3; dx++) {
                                boolean wall = Math.abs(dx) == 3 || dz == 9;
                                set(room, dx, dy, dz, wall ? Blocks.STONE : Blocks.WATER);
                            }
                        }
                    }
                },
                Consumable.DYNAMITE,
                new double[] {0.5, 3, 4.5},
                (room, struck) -> {
                    int far = struck.getZ() - ThrowRoom.Z - POD_Z;
                    expect(
                            helper,
                            far > 5 && far < 16,
                            "water holds the shot short of a dry one's 23, it went %s",
                            far);
                });
    }

    /** What a fired charge was to clear is gone by the time it lands: it comes back, at the feet of a full pack. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFiredChargeThatFizzlesComesBackEvenToAFullPack(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ThrowRoom.start(
                helper,
                room(18),
                room -> {
                    pod[0] = operate(helper, room);
                    densestoneFloor(room, HazardBlocks.COMPANY_ROCK);
                },
                room -> {
                    ServerPlayer operator = room.thrower().player();
                    if (room.ticks() == 5) {
                        lookAt(operator, Vec3.atBottomCenterOf(room.cell(0, 2, 0)));
                        expect(
                                helper,
                                ChargeUse.use(operator, Consumable.BLASTING_CHARGE)
                                        .consumesAction(),
                                "the shot is allowed");
                        densestoneFloor(room, Blocks.STONE);
                        for (int slot = 0; slot < operator.getInventory().getContainerSize(); slot++) {
                            operator.getInventory().setItem(slot, new ItemStack(Items.STICK, 64));
                        }
                    } else if (room.ticks() == 5 + LAND_BUDGET_TICKS) {
                        expect(helper, room.kits().isEmpty(), "it fizzled");
                        expectLine(helper, room.thrower(), repairLine("charge_no_company_rock_dropped"));
                        List<ItemEntity> back = room.level()
                                .getEntitiesOfClass(
                                        ItemEntity.class,
                                        operator.getBoundingBox().inflate(4),
                                        item -> item.getItem().is(RepairRegistry.item(Consumable.BLASTING_CHARGE)));
                        expect(helper, back.size() == 1, "the charge lies at their feet, %s do", back.size());
                        back.forEach(ItemEntity::discard);
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }

    private static void densestoneFloor(ThrowRoom room, Block block) {
        for (int dx = -2; dx <= 3; dx++) {
            for (int dz = -8; dz <= 14; dz++) {
                set(room, dx, -1, dz, block);
            }
        }
    }

    /** The server fires nothing into a chunk that ticks no entities, where a charge would hang still for good. */
    @GameTest
    public void noShotGoesWhereEntitiesDoNotTick(GameTestHelper helper) {
        Vec3 here = helper.absoluteVec(new Vec3(2, 2, 2));
        Vec3 far = here.add(200_000, 0, 0);
        expect(
                helper,
                ChargeLauncher.refusal(helper.getLevel(), new ChargeLauncher.Aim(here, false, Optional.empty()))
                        .isEmpty(),
                "a shot at a place that ticks is fired");
        expect(
                helper,
                ChargeLauncher.refusal(helper.getLevel(), new ChargeLauncher.Aim(far, false, Optional.empty()))
                        .equals(Optional.of(ChargeLauncher.Refusal.NO_TARGET)),
                "a shot at a place that does not is refused");
        helper.succeed();
    }

    private static Drifter drifter(ThrowRoom room, Vec3 at) {
        Drifter drifter = TestEntities.mob(CreatureRegistry.DRIFTER, room.level());
        drifter.setNoAi(true);
        drifter.setPos(at);
        room.level().addFreshEntity(drifter);
        return drifter;
    }

    /**
     * A charge that strikes a drifter in flight pops it, and is spent even where it then lands on nothing it clears: a
     * blasting charge over plain rock would otherwise come back, a round that costs nothing.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aChargeThatStrikesADrifterPopsItAndIsSpent(GameTestHelper helper) {
        PodEntity[] pod = {null};
        // Ticks since the charge was spent: its line reaches the client a tick after it is sent.
        int[] goneAt = {0};
        Drifter[] drifter = {null};
        ThrowRoom.start(
                helper,
                room(6),
                room -> {
                    pod[0] = operate(helper, room);
                    drifter[0] = drifter(room, Vec3.atBottomCenterOf(room.cell(0, 1, -3)));
                },
                room -> {
                    ServerPlayer operator = room.thrower().player();
                    if (room.ticks() == 5) {
                        lookAt(operator, drifter[0].getBoundingBox().getCenter().add(0, 0.5, 0));
                        ChargeLauncher.Aim aim = ChargeLauncher.aim(pod[0], operator, Consumable.BLASTING_CHARGE);
                        expect(helper, aim.strikes(), "the aim should find the drifter: %s", aim);
                        expect(
                                helper,
                                ChargeUse.use(operator, Consumable.BLASTING_CHARGE)
                                        .consumesAction(),
                                "a shot at a creature is fired whatever lies behind it");
                    } else if (room.ticks() > 6 && room.kits().isEmpty() && goneAt[0]++ == 2) {
                        expect(helper, !drifter[0].isAlive(), "the drifter should have popped");
                        expect(
                                helper,
                                held(operator, Consumable.BLASTING_CHARGE) == 0,
                                "a charge that struck something does not come back");
                        expectLine(
                                helper,
                                room.thrower(),
                                repairLine(
                                        "spent.charge_no_company_rock",
                                        Component.translatableWithFallback(
                                                "message.deepcharter.repair.struck.drifter",
                                                drifter[0].getName().getString())));
                        pod[0].discard();
                        helper.succeed();
                    }
                    expect(helper, room.ticks() <= 5 + 2 * LAND_BUDGET_TICKS, "the charge is still about");
                });
    }

    /**
     * The panel's word on a strike holds at every distance: a flight strikes a creature exactly when the aim says so.
     * Each shot is flown here tick by tick, at a creature a little farther off than the last, over more than the length
     * of a flight's step.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void theAimSaysAStrikeExactlyWhenTheFlightStrikes(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ThrowRoom.start(helper, room(19), room -> pod[0] = operate(helper, room), room -> {
            if (room.ticks() != 5) {
                return;
            }
            ServerPlayer operator = room.thrower().player();
            List<String> wrong = new ArrayList<>();
            int strikes = 0;
            for (int step = 0; step < 90; step++) {
                Mob target = TestEntities.mob(EntityTypes.ZOMBIE, room.level());
                target.setNoAi(true);
                target.setPos(Vec3.atBottomCenterOf(room.cell(0, 0, -5)).add(0, 0, step * 0.05));
                room.level().addFreshEntity(target);
                float health = target.getHealth();
                lookAt(operator, target.getBoundingBox().getCenter().add(0, 0.5, 0));
                boolean said = ChargeLauncher.aim(pod[0], operator, Consumable.DYNAMITE)
                        .strikes();
                expect(helper, ChargeUse.use(operator, Consumable.DYNAMITE).consumesAction(), "shot %s fires", step);
                ThrownKitEntity kit = room.kits().getFirst();
                while (target.getHealth() == health && !kit.landed() && kit.tickCount < LAND_BUDGET_TICKS) {
                    kit.tickCount++;
                    kit.tick();
                }
                boolean struck = target.getHealth() < health;
                if (struck != said) {
                    wrong.add("shot " + step + " struck: " + struck);
                }
                strikes += struck ? 1 : 0;
                kit.discard();
                target.discard();
            }
            expect(helper, wrong.isEmpty(), "the aim said otherwise of %s", wrong);
            expect(helper, strikes > 80, "nearly every shot at a creature strikes it, %s did", strikes);
            pod[0].discard();
            helper.succeed();
        });
    }

    /** A blast pops a drifter in its reach and leaves one out of it, by the distance rule a hull has. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBlastPopsADrifterInReachOnly(GameTestHelper helper) {
        Drifter[] drifters = {null, null};
        ThrowRoom.start(
                helper,
                room(7),
                room -> {
                    BlockPos struck = room.cell(0, -1, 0);
                    room.thrower().player().teleportTo(struck.getX() + 0.5, ThrowRoom.FLOOR, struck.getZ() - 7);
                    drifters[0] = drifter(room, Vec3.atBottomCenterOf(room.cell(0, 2, 0)));
                    drifters[1] = drifter(room, Vec3.atBottomCenterOf(room.cell(0, 2, 9)));
                    expect(
                            helper,
                            ChargeUse.useOn(room.thrower().player(), Consumable.DYNAMITE, struck, Direction.UP)
                                    .consumesAction(),
                            "the dynamite is set by hand");
                },
                room -> {
                    if (room.ticks() < TUNING.chargeFuseTicks() - SLACK_TICKS) {
                        expect(helper, drifters[0].isAlive(), "the drifter popped before the blast");
                    } else if (room.ticks() > TUNING.chargeFuseTicks() + SLACK_TICKS) {
                        expect(helper, !drifters[0].isAlive(), "the drifter over the blast should pop");
                        expect(helper, drifters[1].isAlive(), "the drifter 9 blocks off should not");
                        drifters[1].discard();
                        helper.succeed();
                    }
                });
    }

    /** How a charge comes to its blast. */
    private enum Way {
        AT_REST,
        DROPPED,
        BY_HAND,
        FIRED
    }

    /**
     * Every charge harms a creature in its blast, whichever way it is used: at rest under a pod, dropped from one in
     * flight, set by hand and fired. One room, each use in turn on a mended floor, with a drifter beside the place.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 2600)
    public void everyChargePopsADrifterInItsBlastWhicheverWayItIsUsed(GameTestHelper helper) {
        record Use(Consumable charge, Way way) {}
        List<Use> uses = new ArrayList<>();
        for (Consumable charge : List.of(
                Consumable.DYNAMITE,
                Consumable.PLASTIC_EXPLOSIVES,
                Consumable.BLASTING_CHARGE,
                Consumable.SHAPED_CHARGE)) {
            for (Way way : Way.values()) {
                uses.add(new Use(charge, way));
            }
        }
        int every = 130;
        PodEntity[] pod = {null};
        Drifter[] drifter = {null};
        ThrowRoom.start(helper, room(11), room -> {}, room -> {
            int turn = (room.ticks() - 1) / every;
            int tick = (room.ticks() - 1) % every;
            ServerPlayer person = room.thrower().player();
            if (tick == 0 && turn > 0) {
                Use done = uses.get(turn - 1);
                expect(helper, !drifter[0].isAlive(), "%s %s left the drifter", done.charge(), done.way());
                person.stopRiding();
                if (pod[0] != null) {
                    pod[0].discard();
                }
                room.kits().forEach(ThrownKitEntity::discard);
            }
            if (turn >= uses.size()) {
                helper.succeed();
                return;
            }
            Use use = uses.get(turn);
            boolean fired = use.way() == Way.FIRED;
            if (tick == 1) {
                // Densestone two rows deep under all of the place, with stone round it, so each charge has its rock.
                for (int dx = -5; dx <= 5; dx++) {
                    for (int dz = POD_Z - 5; dz <= 12; dz++) {
                        for (int dy = -7; dy <= -1; dy++) {
                            boolean densestone = (dx + dz) % 2 == 0 && dy >= -2;
                            set(room, dx, dy, dz, densestone ? HazardBlocks.COMPANY_ROCK : Blocks.STONE);
                        }
                    }
                }
                drifter[0] = drifter(room, Vec3.atBottomCenterOf(room.cell(2, 0, 0)));
                Vec3 middle = Vec3.atLowerCornerOf(room.cell(0, 0, 0));
                switch (use.way()) {
                    case AT_REST, DROPPED -> {
                        pod[0] = TestEntities.create(PodRegistry.POD, room.level());
                        pod[0].setPos(use.way() == Way.DROPPED ? middle.add(0, 7, 0) : middle);
                        pod[0].setNoGravity(use.way() == Way.DROPPED);
                        pod[0].setOnGround(use.way() == Way.AT_REST);
                        room.level().addFreshEntity(pod[0]);
                        expect(helper, person.startRiding(pod[0]), "could not board");
                    }
                    case FIRED -> pod[0] = operate(helper, room);
                    case BY_HAND -> person.teleportTo(middle.x + 0.5, ThrowRoom.FLOOR, middle.z - 9);
                }
            } else if (tick == 6) {
                if (fired) {
                    lookAt(person, Vec3.atBottomCenterOf(room.cell(0, 2, 2)));
                }
                boolean used = (use.way() == Way.BY_HAND
                                ? ChargeUse.useOn(person, use.charge(), room.cell(0, -1, 0), Direction.UP)
                                : ChargeUse.use(person, use.charge()))
                        .consumesAction();
                expect(
                        helper,
                        used,
                        "%s %s should go, the bar says %s",
                        use.charge(),
                        use.way(),
                        room.thrower().actionBarMessages());
            } else if (tick > 6 && fired && room.kitLanded() && drifter[0].isAlive()) {
                // Where a shot lands is the arc's: the drifter is put beside it.
                drifter[0].setPos(room.kits().getFirst().position().add(2.5, 0, 0));
            }
        });
    }

    /** A crewmate on foot in the line of fire: the aim sees them as the flight would, and nothing is fired. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aShotWithSomeoneInTheWayIsRefused(GameTestHelper helper) {
        PodEntity[] pod = {null};
        MockPlayer[] mate = {null};
        ThrowRoom.start(
                helper,
                room(12),
                room -> {
                    pod[0] = operate(helper, room);
                    mate[0] = MockPlayers.join(helper, "InTheWay");
                    mate[0].player().setGameMode(GameType.SURVIVAL);
                    mate[0].teleportTo(room.level(), Vec3.atBottomCenterOf(room.cell(0, 0, -6)), 0f, 0f);
                },
                room -> {
                    if (room.ticks() == 5) {
                        Vec3 chest = mate[0].player().getBoundingBox().getCenter();
                        refused(helper, room, pod[0], Consumable.DYNAMITE, chest, ChargeLauncher.Refusal.IN_THE_WAY);
                    } else if (room.ticks() == 7) {
                        expect(helper, room.kits().isEmpty(), "nothing is fired at a crewmate");
                        expectLine(helper, room.thrower(), repairLine("launch_in_the_way"));
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }

    /**
     * Two aboard a Badger in flight: the pilot may go to the launcher, since the navigator takes the controls, is told
     * so, and flies. The pilot of a pod that then sits in the blast of its operator's charge is warned.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void withTwoAboardThePilotHandsOverInFlightAndTheNewPilotIsToldAndWarned(GameTestHelper helper) {
        PodEntity[] pod = {null};
        MockPlayer[] mate = {null};
        ThrowRoom.start(
                helper,
                room(13),
                room -> {
                    pod[0] = badger(room);
                    pod[0].setNoGravity(true);
                    pod[0].setPos(pod[0].position().add(0, 4, 0));
                    expect(helper, room.thrower().player().startRiding(pod[0]), "could not board");
                    mate[0] = board(helper, room, pod[0], "Relief");
                },
                room -> {
                    ServerPlayer operator = room.thrower().player();
                    if (room.ticks() == 5) {
                        expect(helper, !pod[0].onGround(), "the pod should be in flight");
                        expect(
                                helper,
                                PodSeats.swap(pod[0], operator) == PodSeats.Swap.TO_LAUNCHER
                                        && pod[0].getControllingPassenger() == mate[0].player(),
                                "with a navigator aboard the pilot may leave the controls in flight");
                    } else if (room.ticks() == 7) {
                        expectLine(helper, mate[0], Component.translatable("deepcharter.pod.seat.yours"));
                        expectLine(
                                helper,
                                room.thrower(),
                                Component.translatable(
                                        "deepcharter.pod.seat.theirs",
                                        mate[0].player().getName()));
                        lookAt(operator, Vec3.atBottomCenterOf(room.cell(0, 2, 4)));
                        Vec3 lands = ChargeLauncher.aim(pod[0], operator, Consumable.DYNAMITE)
                                .at();
                        expect(
                                helper,
                                ChargeUse.use(operator, Consumable.DYNAMITE).consumesAction(),
                                "it fires");
                        pod[0].setPos(lands.add(5, 0, 0));
                    } else if (room.ticks() == 7 + LAND_BUDGET_TICKS) {
                        expect(
                                helper,
                                mate[0].actionBarMessages().stream()
                                        .anyMatch(line -> line.getContents() instanceof TranslatableContents said
                                                && said.getKey().equals("message.deepcharter.repair.launch_get_clear")),
                                "the pilot in the blast is warned, their bar said %s",
                                mate[0].actionBarMessages());
                        pod[0].ejectPassengers();
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }

    /**
     * The seats, by the button of the pod screen: a lone pilot at rest takes the launcher, and nobody pilots; back at
     * the controls they pilot again. With them at the launcher the next aboard pilots, and coming back takes the
     * navigator's seat, not the pilot's. A crew of two so has a pilot and an operator, and a third finds the seat left.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRiderTakesTheOperatorsSeatAndGivesItUpWithoutTakingAnyoneElses(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ThrowRoom.start(
                helper,
                room(8),
                room -> {
                    pod[0] = badger(room);
                    expect(helper, room.thrower().player().startRiding(pod[0]), "could not board");
                },
                room -> {
                    if (room.ticks() != 5) {
                        return;
                    }
                    PodEntity badger = pod[0];
                    ServerPlayer first = room.thrower().player();
                    Vec3 pilotSeat = badger.getPassengerRidingPosition(first);
                    press(helper, badger, first);
                    expectSeat(helper, badger, first, PodSeat.OPERATOR);
                    expect(helper, badger.getControllingPassenger() == null, "nobody pilots");
                    expect(
                            helper,
                            PodSeats.onWatch(badger) == first && PodSeat.showsPodStatus(badger, first),
                            "alone at the launcher they mind the pod: its gauges and alarms are theirs");
                    Vec3 seat = badger.getPassengerRidingPosition(first).subtract(badger.position());
                    expect(
                            helper,
                            Math.abs(seat.x) < 0.01 && Math.abs(pilotSeat.x - badger.getX()) > 0.9,
                            "the operator sits in the middle seat, at %s",
                            seat);
                    press(helper, badger, first);
                    expectSeat(helper, badger, first, PodSeat.PILOT);
                    expect(helper, badger.getControllingPassenger() == first, "back at the controls they pilot");

                    press(helper, badger, first);
                    MockPlayer second = board(helper, room, badger, "SeatSecond");
                    expectSeat(helper, badger, second.player(), PodSeat.PILOT);
                    expect(helper, badger.getControllingPassenger() == second.player(), "the next aboard pilots");
                    expect(
                            helper,
                            !PodSeat.showsPodStatus(badger, first) && PodSeat.showsPodStatus(badger, second.player()),
                            "with a pilot aboard the gauges are the pilot's");
                    press(helper, badger, first);
                    expectSeat(helper, badger, first, PodSeat.NAVIGATOR);
                    expectSeat(helper, badger, second.player(), PodSeat.PILOT);

                    press(helper, badger, first);
                    MockPlayer third = board(helper, room, badger, "SeatThird");
                    expectSeat(helper, badger, third.player(), PodSeat.NAVIGATOR);
                    expect(
                            helper,
                            PodSeats.offer(badger, third.player()) == PodSeats.Swap.TAKEN
                                    && PodSeats.offer(badger, first) == PodSeats.Swap.FULL,
                            "a held seat is refused to the navigator, and a full pod to the operator: %s, %s",
                            PodSeats.offer(badger, third.player()),
                            PodSeats.offer(badger, first));
                    // The pilot gets off: the navigator moves up, and the operator keeps the launcher.
                    second.player().stopRiding();
                    expectSeat(helper, badger, third.player(), PodSeat.PILOT);
                    expectSeat(helper, badger, first, PodSeat.OPERATOR);
                    badger.ejectPassengers();
                    badger.discard();
                    helper.succeed();
                });
    }

    private static MockPlayer board(GameTestHelper helper, ThrowRoom room, PodEntity pod, String name) {
        MockPlayer mate = MockPlayers.join(helper, name);
        mate.teleportTo(room.level(), room.throwingSpot(), 0f, 0f);
        expect(helper, mate.player().startRiding(pod), "%s could not board", name);
        return mate;
    }

    /** The rider opens the pod's screen and presses the seat button, as its click reaches the server. */
    private static void press(GameTestHelper helper, PodEntity pod, ServerPlayer rider) {
        expect(helper, PodMenu.open(rider, pod).isEmpty(), "the rider's pod screen should open");
        expect(helper, rider.containerMenu instanceof PodMenu, "the pod's screen is open");
        rider.containerMenu.clickMenuButton(rider, PodMenu.SWAP_SEAT);
    }

    private static void expectSeat(GameTestHelper helper, PodEntity pod, ServerPlayer rider, PodSeat seat) {
        Optional<PodSeat> held = PodSeat.find(pod, rider);
        expect(
                helper,
                held.equals(Optional.of(seat)),
                "%s should hold the %s seat, holds %s",
                rider.getName().getString(),
                seat,
                held);
    }

    /**
     * No pod is left to fall: a pilot in flight is refused the launcher and told to land, and a lone operator whose pod
     * loses its floor is back at the controls, and told so.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodIsNeverLeftToFallForTheLauncher(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ThrowRoom.start(helper, room(9), room -> pod[0] = operate(helper, room), room -> {
            ServerPlayer rider = room.thrower().player();
            if (room.ticks() == 5) {
                expectSeat(helper, pod[0], rider, PodSeat.OPERATOR);
                for (int dx = -3; dx <= 2; dx++) {
                    for (int dz = -3; dz <= 2; dz++) {
                        for (int dy = -5; dy <= -1; dy++) {
                            set(room, dx, dy, POD_Z + dz, Blocks.AIR);
                        }
                    }
                }
            } else if (room.ticks() == 8) {
                expect(helper, !pod[0].onGround(), "the pod should be falling");
                expectSeat(helper, pod[0], rider, PodSeat.PILOT);
                expect(helper, pod[0].getControllingPassenger() == rider, "they fly it again");
                expectLine(helper, room.thrower(), Component.translatable("deepcharter.pod.seat.back_at_controls"));
                press(helper, pod[0], rider);
                expectSeat(helper, pod[0], rider, PodSeat.PILOT);
            } else if (room.ticks() == 10) {
                expectLine(helper, room.thrower(), Component.translatable("deepcharter.pod.seat.not_at_rest"));
                pod[0].discard();
                helper.succeed();
            }
        });
    }

    /**
     * With seats free, a rider's use click on the pod round them is passed on to the item in hand, on every chassis.
     */
    @GameTest
    public void aPodWithASeatFreePassesItsOwnRidersClickOn(GameTestHelper helper) {
        for (PodEntity pod :
                List.of(helper.spawn(PodRegistry.PROSPECTOR, 2, 2, 2), helper.spawn(PodRegistry.BADGER, 6, 2, 6))) {
            MockPlayer rider =
                    MockPlayers.join(helper, "OwnClick" + pod.chassis().seats());
            expect(helper, rider.player().startRiding(pod), "could not board");
            InteractionResult result = pod.interact(rider.player(), InteractionHand.MAIN_HAND, pod.position());
            expect(helper, result == InteractionResult.PASS, "the rider's own click gave %s", result);
            pod.discard();
        }
        helper.succeed();
    }

    /** A chassis with no operator's seat offers none, and a press leaves its pilot at the controls. */
    @GameTest
    public void aPodWithoutAnOperatorsSeatOffersNoSwap(GameTestHelper helper) {
        List<PodEntity> pods =
                List.of(helper.spawn(PodRegistry.POD, 2, 2, 2), helper.spawn(PodRegistry.PROSPECTOR, 6, 2, 6));
        for (PodEntity pod : pods) {
            MockPlayer pilot =
                    MockPlayers.join(helper, "NoLauncher" + pod.chassis().seats());
            expect(helper, pilot.player().startRiding(pod), "could not board");
            expect(
                    helper,
                    PodSeats.swap(pod, pilot.player()) == PodSeats.Swap.NONE
                            && pod.getControllingPassenger() == pilot.player(),
                    "a %s has no launcher to go to",
                    pod.chassis().id());
            pod.discard();
        }
        helper.succeed();
    }
}
