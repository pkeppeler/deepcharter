package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.creature.LamplessFigure;
import io.github.pkeppeler.deepcharter.creature.Tally;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.repair.ChargeLauncher;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.ThrownKitEntity;
import io.github.pkeppeler.deepcharter.repair.ThrownKitTuning;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LauncherScene;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.ThrowRoom;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the flare and decoy rounds of the operator's launcher (#2469): each lands where {@link
 * ChargeLauncher#aim} said, turning back off what a thrown one turns back off, does there what a thrown one does, and
 * each family of creature reacts to it by its own rule. A shot that would be wasted is refused and kept.
 */
public class LauncherRoundsTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(LauncherRoundsTest.class);
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 400;
    /** Room for a decoy's whole time, {@code ThrownKitTuning.Decoy.DEFAULT.noiseTicks}. */
    private static final int LONG_TICKS = MAX_TICKS + 1000;
    /** The first room's middle; each test's is 64 on from the one before, as {@code TestSiteTable} claims them. */
    private static final int X = 43000;

    private static final int STEP = 64;
    /** Rows of z from the room's middle to the pod's: near its south wall, with the length of the room ahead. */
    private static final int POD_Z = -16;

    private static final int LAND_BUDGET_TICKS = 100;
    private static final double AIM_SLACK = 0.3;

    private static int room(int index) {
        return X + index * STEP;
    }

    private static PodEntity badger(ThrowRoom room) {
        PodEntity pod = TestEntities.create(PodRegistry.BADGER, room.level());
        pod.setPos(Vec3.atLowerCornerOf(room.cell(0, 0, POD_Z)));
        pod.setYRot(0f);
        pod.setFuel(100f);
        room.add(pod);
        return pod;
    }

    /** The room's person alone at the launcher of a Badger at rest, with ore in the bay for a Tally to want. */
    private static PodEntity operate(GameTestHelper helper, ThrowRoom room) {
        PodEntity pod = badger(room);
        pod.setOnGround(true);
        ServerPlayer operator = room.thrower().player();
        expect(helper, operator.startRiding(pod), "the person could not board the Badger");
        expect(
                helper,
                PodSeats.swap(pod, operator, PodSeat.OPERATOR) == PodSeats.Swap.TO_LAUNCHER,
                "a lone pilot at rest takes the launcher");
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
        expect(helper, !pod.cargo().entries().isEmpty(), "the bay takes an ore");
        return pod;
    }

    private static void set(ThrowRoom room, int dx, int dy, int dz, Block block) {
        room.level().setBlock(room.cell(dx, dy, dz), block.defaultBlockState(), 2);
    }

    private static Vec3 point(ThrowRoom room, double dx, double dy, double dz) {
        return Vec3.atLowerCornerOf(room.cell(0, 0, 0)).add(dx, dy, dz);
    }

    private static void lookAt(ServerPlayer player, Vec3 target) {
        float[] look = LauncherScene.look(player.getEyePosition(), target);
        player.setYRot(look[0]);
        player.setXRot(look[1]);
    }

    private static int held(ServerPlayer player, Consumable item) {
        return player.getInventory().countItem(RepairRegistry.item(item));
    }

    private static Component repairLine(String key, Object... args) {
        return Component.translatable("message.deepcharter.repair." + key, args);
    }

    private static void expectLine(GameTestHelper helper, MockPlayer who, Component line) {
        expect(
                helper,
                who.actionBarMessages().contains(line),
                "the bar should say '%s', it said %s",
                line.getString(),
                who.actionBarMessages());
    }

    /** Aims at {@code target}, checks the shot is allowed and fires it, returning what the panel said. */
    private static ChargeLauncher.Aim fire(
            GameTestHelper helper, ThrowRoom room, PodEntity pod, Consumable item, Vec3 target) {
        ServerPlayer operator = room.thrower().player();
        lookAt(operator, target);
        ChargeLauncher.Aim aim = ChargeLauncher.aim(pod, operator, item);
        expect(helper, aim.refusal().isEmpty(), "the shot should be allowed: %s", aim);
        expect(
                helper,
                ChargeUse.use(operator, item).consumesAction(),
                "the operator's %s should fire, the bar says %s",
                item,
                room.thrower().actionBarMessages());
        expect(helper, held(operator, item) == 0, "a fired round is used up");
        return aim;
    }

    /** A Badger's operator fires a flare: it stands where the panel said, and Moloch's things keep off its light. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFiredFlareStandsWhereThePanelSaidAndKeepsMolochsThingsOff(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ChargeLauncher.Aim[] aim = {null};
        ThrowRoom.start(helper, room(0), room -> pod[0] = operate(helper, room), room -> {
            if (room.ticks() == 5) {
                expect(helper, LamplessFigure.draws(pod[0]), "a dark pod draws the Retained");
                expect(helper, Tally.draws(pod[0]), "a dark pod with ore draws a Tally");
                aim[0] = fire(helper, room, pod[0], Consumable.THROWN_FLARE, point(room, 0.5, 0, POD_Z + 8.5));
            } else if (room.ticks() > 5 && room.flare() != null) {
                BlockPos flare = room.flare();
                expect(
                        helper,
                        flare.equals(BlockPos.containing(aim[0].at())),
                        "the flare should stand at %s, it stands at %s",
                        BlockPos.containing(aim[0].at()),
                        flare);
                expect(helper, !LamplessFigure.draws(pod[0]), "a flare within reach lights the pod for the Retained");
                expect(helper, !Tally.draws(pod[0]), "a flare within reach lights the pod for a Tally");
                Vec3 near = Vec3.atBottomCenterOf(flare).add(2, 0, 0);
                expect(helper, DrawSources.litByFlare(room.level(), near), "a person beside it is lit");
                Vec3 drill = near.add(20, 0, 0);
                expect(
                        helper,
                        DrawSources.noiseTarget(room.level(), near, drill).equals(drill),
                        "a flare is no noise: a drifter still heads for the drill");
                room.level().removeBlock(flare, false);
                pod[0].discard();
                helper.succeed();
            }
            expect(helper, room.ticks() <= 5 + LAND_BUDGET_TICKS, "the flare never stood");
        });
    }

    /**
     * A decoy fired from a pod that then drives off sounds where it landed, for as long as a thrown one, and calls only
     * what goes to the drill: the Retained and the Tallies want the dark.
     */
    @GameTest(maxTicks = LONG_TICKS)
    public void aFiredDecoyRingsWhereItLandsForItsWholeTimeAndCallsNothingOfMolochs(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ChargeLauncher.Aim[] aim = {null};
        Vec3[] decoy = {null};
        int[] landedAt = {-1};
        int noise = ThrownKitTuning.Decoy.DEFAULT.noiseTicks();
        ThrowRoom.start(helper, room(1), room -> pod[0] = operate(helper, room), room -> {
            Vec3 drifter = point(room, 10, 2, 0);
            Vec3 drill = point(room, 20, 2, 0);
            if (room.ticks() == 5) {
                aim[0] = fire(helper, room, pod[0], Consumable.THROWN_DECOY, point(room, -6, 0, POD_Z + 14));
                pod[0].setPos(pod[0].position().add(8, 0, 0));
            } else if (landedAt[0] < 0 && room.ticks() > 5) {
                expect(helper, room.ticks() <= 5 + LAND_BUDGET_TICKS, "the decoy never landed");
                if (room.kitLanded()) {
                    landedAt[0] = room.ticks();
                    decoy[0] = room.kits().getFirst().position();
                    expect(
                            helper,
                            decoy[0].distanceTo(aim[0].at()) < AIM_SLACK,
                            "it should land where the panel said, %s, it landed at %s",
                            aim[0].at(),
                            decoy[0]);
                    expect(helper, LamplessFigure.draws(pod[0]), "a noise does not light the pod for the Retained");
                    expect(helper, Tally.draws(pod[0]), "a noise does not light the pod for a Tally");
                }
            } else if (landedAt[0] > 0) {
                int since = room.ticks() - landedAt[0];
                boolean called =
                        DrawSources.noiseTarget(room.level(), drifter, drill).equals(decoy[0]);
                if (since < noise - 2) {
                    expect(helper, !room.kits().isEmpty() && called, "it fell silent %d ticks after landing", since);
                } else if (since > noise + 5) {
                    expect(helper, room.kits().isEmpty() && !called, "it still rings %d ticks on", since);
                    pod[0].discard();
                    helper.succeed();
                }
            }
        });
    }

    /** A wall, a roof and a creature turn a flare or a decoy back as they do a thrown one, and the panel follows it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRoundTurnedBackLandsWhereThePanelSaid(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ChargeLauncher.Aim[] aim = {null};
        Drifter[] drifter = {null};
        // The wall over the south end of the room, a low roof, and a drifter in the way.
        double[][] targets = {{0.5, 3, POD_Z + 12}, {0.5, 4, POD_Z + 6}, {0.5, 2, POD_Z + 4}};
        ThrowRoom.start(
                helper,
                room(2),
                room -> {
                    pod[0] = operate(helper, room);
                    for (int dx = -4; dx <= 4; dx++) {
                        for (int dy = 0; dy <= 8; dy++) {
                            set(room, dx, dy, POD_Z + 12, Blocks.STONE);
                        }
                        for (int dz = POD_Z + 5; dz <= POD_Z + 7; dz++) {
                            set(room, dx, 5, dz, Blocks.STONE);
                        }
                    }
                },
                room -> {
                    int turn = room.ticks() / LAND_BUDGET_TICKS;
                    int tick = room.ticks() % LAND_BUDGET_TICKS;
                    if (turn == targets.length) {
                        pod[0].discard();
                        helper.succeed();
                        return;
                    }
                    Vec3 target = point(room, targets[turn][0], targets[turn][1], targets[turn][2]);
                    if (tick == 5) {
                        if (turn == 1) {
                            for (int dx = -4; dx <= 4; dx++) {
                                for (int dy = 0; dy <= 8; dy++) {
                                    set(room, dx, dy, POD_Z + 12, Blocks.AIR);
                                }
                            }
                            target = point(room, 0.5, 5, POD_Z + 6);
                        }
                        if (turn == 2) {
                            drifter[0] = TestEntities.mob(CreatureRegistry.DRIFTER, room.level());
                            drifter[0].setNoAi(true);
                            drifter[0].setPos(point(room, 0.5, 1, POD_Z + 5));
                            room.add(drifter[0]);
                            target = drifter[0].getBoundingBox().getCenter();
                        }
                        aim[0] = fire(helper, room, pod[0], Consumable.THROWN_DECOY, target);
                    } else if (tick > 5 && room.kitLanded()) {
                        Vec3 at = room.kits().getFirst().position();
                        expect(
                                helper,
                                at.distanceTo(aim[0].at()) < AIM_SLACK,
                                "turn %d should land where the panel said, %s, it landed at %s",
                                turn,
                                aim[0].at(),
                                at);
                        if (drifter[0] != null) {
                            expect(
                                    helper,
                                    drifter[0].isAlive() && drifter[0].getHealth() == drifter[0].getMaxHealth(),
                                    "a decoy round harms nothing");
                            drifter[0].discard();
                        }
                        room.kits().forEach(ThrownKitEntity::discard);
                    } else if (tick == LAND_BUDGET_TICKS - 1) {
                        expect(helper, room.kits().isEmpty(), "turn %d never landed", turn);
                    }
                });
    }

    /** A shot of {@code item} with the view {@code pitch} degrees above level, straight down the room. */
    private record Shot(Consumable item, float pitch) {}

    private static void pitch(ServerPlayer player, float above) {
        player.setYRot(0f);
        player.setXRot(-above);
    }

    /**
     * Fires {@code shots} in turn from a lone operator's pod in a room {@code build} floods, and holds each landing to
     * the mark. {@code verify} is run on each as it lands.
     */
    private static void landsAtTheMark(
            GameTestHelper helper,
            int index,
            Consumer<ThrowRoom> build,
            List<Shot> shots,
            BiConsumer<ThrowRoom, ThrownKitEntity> verify) {
        PodEntity[] pod = {null};
        ChargeLauncher.Aim[] aim = {null};
        boolean[] landed = {false};
        ThrowRoom.start(
                helper,
                room(index),
                room -> {
                    build.accept(room);
                    pod[0] = operate(helper, room);
                },
                room -> {
                    ServerPlayer operator = room.thrower().player();
                    int turn = room.ticks() / LAND_BUDGET_TICKS;
                    int tick = room.ticks() % LAND_BUDGET_TICKS;
                    if (turn == shots.size()) {
                        pod[0].discard();
                        helper.succeed();
                        return;
                    }
                    Shot shot = shots.get(turn);
                    if (tick == 5) {
                        landed[0] = false;
                        pitch(operator, shot.pitch());
                        aim[0] = ChargeLauncher.aim(pod[0], operator, shot.item());
                        expect(helper, aim[0].refusal().isEmpty(), "turn %d should be allowed: %s", turn, aim[0]);
                        expect(
                                helper,
                                ChargeUse.use(operator, shot.item()).consumesAction(),
                                "turn %d should fire",
                                turn);
                    } else if (tick > 5 && !landed[0] && room.kitLanded()) {
                        landed[0] = true;
                        ThrownKitEntity kit = room.kits().getFirst();
                        expect(
                                helper,
                                kit.position().distanceTo(aim[0].at()) < AIM_SLACK,
                                "turn %d should land where the panel said, %s, it landed at %s",
                                turn,
                                aim[0].at(),
                                kit.position());
                        verify.accept(room, kit);
                        room.kits().forEach(ThrownKitEntity::discard);
                    } else if (tick == LAND_BUDGET_TICKS - 1) {
                        expect(helper, landed[0], "turn %d never landed", turn);
                    }
                });
    }

    /** A stone tank of water across the room, from {@code fromZ} to {@code toZ} rows of its middle. */
    private static void flood(ThrowRoom room, int fromZ, int toZ, int height) {
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = fromZ - 1; dz <= toZ + 1; dz++) {
                boolean wall = Math.abs(dx) == 8 || dz == fromZ - 1 || dz == toZ + 1;
                for (int dy = 0; dy < height; dy++) {
                    set(room, dx, dy, dz, wall ? Blocks.STONE : Blocks.WATER);
                }
            }
        }
    }

    /**
     * Under water a fired round, charge or decoy, carries about 30 blocks and no farther, lands where the panel said,
     * and a decoy rings where it lies. A shot that would go farther is refused with that reach.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void underWaterAFiredRoundCarriesThirtyBlocksToTheMark(GameTestHelper helper) {
        PodEntity[] pod = {null};
        float[] farthest = {0};
        ThrowRoom.start(
                helper,
                room(6),
                room -> {
                    flood(room, POD_Z - 4, 23, 11);
                    pod[0] = operate(helper, room);
                },
                room -> {
                    ServerPlayer operator = room.thrower().player();
                    switch (room.ticks()) {
                        case 5 -> {
                            double carries = 0;
                            boolean beyond = false;
                            for (float above = 0; above <= 40; above++) {
                                pitch(operator, above);
                                ChargeLauncher.Aim aim = ChargeLauncher.aim(pod[0], operator, Consumable.DYNAMITE);
                                double far = aim.at().distanceTo(ChargeLauncher.muzzle(pod[0], operator));
                                if (aim.refusal().isEmpty() && far > carries) {
                                    carries = far;
                                    farthest[0] = above;
                                }
                                if (aim.refusal().equals(Optional.of(ChargeLauncher.Refusal.NO_TARGET)) && !beyond) {
                                    beyond = true;
                                    expect(
                                            helper,
                                            !ChargeUse.use(operator, Consumable.DYNAMITE)
                                                    .consumesAction(),
                                            "a shot past the water's reach is not fired");
                                }
                            }
                            expect(helper, carries >= 26 && carries <= 30, "it should carry about 30, got %s", carries);
                            expect(helper, beyond, "some pitch should pass the water's reach");
                            expect(helper, ChargeLauncher.reachBlocks(pod[0], operator) == 30, "the reach under water");
                        }
                        case 7 -> expectLine(helper, room.thrower(), repairLine("launch_no_target_water"));
                        case 40 -> {
                            pitch(operator, farthest[0]);
                            ChargeLauncher.Aim aim = ChargeLauncher.aim(pod[0], operator, Consumable.THROWN_DECOY);
                            expect(helper, aim.refusal().isEmpty(), "a decoy goes there too: %s", aim);
                            expect(
                                    helper,
                                    ChargeUse.use(operator, Consumable.THROWN_DECOY)
                                            .consumesAction(),
                                    "it fires");
                        }
                        case 140 -> {
                            expect(helper, room.kitLanded(), "the decoy lies under water");
                            Vec3 decoy = room.kits().getFirst().position();
                            Vec3 near = decoy.add(10, 0, 0);
                            expect(
                                    helper,
                                    DrawSources.noiseTarget(room.level(), near, near.add(20, 0, 0))
                                            .equals(decoy),
                                    "it rings under water");
                            room.kits().forEach(ThrownKitEntity::discard);
                            pod[0].discard();
                            helper.succeed();
                        }
                        default -> {}
                    }
                });
    }

    /** A round flown under water, a charge or a decoy, flat or lofted, lands on the mark. */
    @GameTest(maxTicks = MAX_TICKS)
    public void roundsFlownUnderWaterLandAtTheMark(GameTestHelper helper) {
        landsAtTheMark(
                helper,
                7,
                room -> flood(room, POD_Z - 4, 23, 11),
                List.of(
                        new Shot(Consumable.DYNAMITE, 0f),
                        new Shot(Consumable.DYNAMITE, 8f),
                        new Shot(Consumable.THROWN_DECOY, 4f),
                        new Shot(Consumable.THROWN_DECOY, -5f)),
                (room, kit) -> expect(
                        helper,
                        kit.isInWater()
                                || !room.level()
                                        .getFluidState(kit.blockPosition())
                                        .isEmpty(),
                        "it lies in the water"));
    }

    /**
     * A submerged muzzle shooting out through the surface lands on the mark. A dry one shooting into water is held by
     * {@code ChargeLauncherTest.aShotThroughWaterLandsWhereTheAimSaid}.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRoundThroughTheSurfaceLandsAtTheMark(GameTestHelper helper) {
        landsAtTheMark(
                helper,
                8,
                room -> {
                    // A tank round the pod alone, and a dry wall past it that stops the flight inside the reach.
                    flood(room, POD_Z - 4, POD_Z + 6, 4);
                    for (int dx = -8; dx <= 8; dx++) {
                        for (int dy = 0; dy <= 10; dy++) {
                            set(room, dx, dy, POD_Z + 20, Blocks.STONE);
                        }
                    }
                },
                List.of(
                        new Shot(Consumable.DYNAMITE, 24f),
                        new Shot(Consumable.THROWN_DECOY, 27f),
                        new Shot(Consumable.DYNAMITE, 26f)),
                (room, kit) -> expect(
                        helper,
                        room.level().getFluidState(kit.blockPosition()).isEmpty()
                                && kit.getZ() > ThrowRoom.Z + POD_Z + 7,
                        "it came down dry beyond the tank, at %s",
                        kit.position()));
    }

    /**
     * A wall close before the pod turns a round back onto the pod's own place: it passes the pod and lies where the
     * panel said, at each gap between the hull and the wall.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRoundTurnedBackByAWallBesideThePodLandsAtTheMark(GameTestHelper helper) {
        turnedBackByAWall(helper, 9, false);
    }

    /** The same under water, where only a decoy goes: a flare would drown there. */
    @GameTest(maxTicks = MAX_TICKS)
    public void underWaterARoundTurnedBackByAWallBesideThePodLandsAtTheMark(GameTestHelper helper) {
        turnedBackByAWall(helper, 11, true);
    }

    private static void turnedBackByAWall(GameTestHelper helper, int index, boolean wet) {
        double[] gaps = {0.3, 0.5, 0.9};
        List<Consumable> rounds =
                wet ? List.of(Consumable.THROWN_DECOY) : List.of(Consumable.THROWN_FLARE, Consumable.THROWN_DECOY);
        PodEntity[] pod = {null};
        ChargeLauncher.Aim[] aim = {null};
        boolean[] landed = {false};
        ThrowRoom.start(
                helper,
                room(index),
                room -> {
                    if (wet) {
                        flood(room, POD_Z - 6, POD_Z + 8, 6);
                    }
                    pod[0] = operate(helper, room);
                    for (int dx = -5; dx <= 5; dx++) {
                        for (int dy = 0; dy <= 8; dy++) {
                            set(room, dx, dy, POD_Z + 8, Blocks.STONE);
                        }
                    }
                },
                room -> {
                    ServerPlayer operator = room.thrower().player();
                    int turn = room.ticks() / LAND_BUDGET_TICKS;
                    int tick = room.ticks() % LAND_BUDGET_TICKS;
                    if (turn == gaps.length * rounds.size()) {
                        pod[0].discard();
                        helper.succeed();
                        return;
                    }
                    double gap = gaps[turn / rounds.size()];
                    Consumable round = rounds.get(turn % rounds.size());
                    if (tick == 2) {
                        double face = ThrowRoom.Z + POD_Z + 8 - gap;
                        pod[0].setPos(pod[0].getX(), pod[0].getY(), face - pod[0].getBbWidth() / 2);
                    } else if (tick == 5) {
                        landed[0] = false;
                        pitch(operator, 0f);
                        aim[0] = ChargeLauncher.aim(pod[0], operator, round);
                        expect(helper, aim[0].refusal().isEmpty(), "gap %s should be allowed: %s", gap, aim[0]);
                        expect(helper, ChargeUse.use(operator, round).consumesAction(), "gap %s should fire", gap);
                    } else if (tick > 5 && !landed[0]) {
                        Vec3 at = round == Consumable.THROWN_FLARE
                                ? Optional.ofNullable(room.flare())
                                        .map(Vec3::atBottomCenterOf)
                                        .orElse(null)
                                : room.kitLanded() ? room.kits().getFirst().position() : null;
                        if (at != null) {
                            landed[0] = true;
                            // A flare stands in the middle of its cell, so it is held to the mark across that cell.
                            double off = at.distanceTo(aim[0].at());
                            LOGGER.info(
                                    "[rounds] wet {} gap {} {}: mark {} landing {}, {} apart",
                                    wet,
                                    gap,
                                    round,
                                    aim[0].at(),
                                    at,
                                    String.format("%.2f", off));
                            expect(helper, off < 1, "gap %s %s landed %s from its mark", gap, round, off);
                            if (round == Consumable.THROWN_FLARE) {
                                room.level().removeBlock(Objects.requireNonNull(room.flare()), false);
                            }
                            room.kits().forEach(ThrownKitEntity::discard);
                        }
                    } else if (tick == LAND_BUDGET_TICKS - 1) {
                        expect(helper, landed[0], "gap %s %s never landed", gap, round);
                    }
                });
    }

    /**
     * A flare's warning is the creatures' own rule: a mark that says it covers the pod leaves the pod drawing nothing
     * once it stands, and one that says the pod is outside leaves it drawing as before.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFlaresWarningSaysWhetherThePodIsStillDark(GameTestHelper helper) {
        PodEntity[] pod = {null};
        // Blocks down the room from the pod that each flare is aimed to land.
        int[] ahead = {7, 13};
        ThrowRoom.start(helper, room(10), room -> pod[0] = operate(helper, room), room -> {
            ServerPlayer operator = room.thrower().player();
            int turn = room.ticks() / LAND_BUDGET_TICKS;
            int tick = room.ticks() % LAND_BUDGET_TICKS;
            if (turn == ahead.length) {
                pod[0].discard();
                helper.succeed();
                return;
            }
            if (tick == 5) {
                lookAt(operator, point(room, 0.5, 0, POD_Z + ahead[turn] + 0.5));
                ChargeLauncher.Aim aim = ChargeLauncher.aim(pod[0], operator, Consumable.THROWN_FLARE);
                boolean covers = ChargeLauncher.coversPod(pod[0], aim);
                expect(helper, covers == (turn == 0), "%s ahead: covers %s, %s", ahead[turn], covers, aim);
                expect(helper, ChargeUse.use(operator, Consumable.THROWN_FLARE).consumesAction(), "it fires");
            } else if (tick == LAND_BUDGET_TICKS - 5) {
                BlockPos flare = room.flare();
                expect(helper, flare != null, "the flare should stand");
                expect(helper, Tally.draws(pod[0]) == (turn == 1), "the Tally should agree with the warning");
                expect(helper, LamplessFigure.draws(pod[0]) == (turn == 1), "the Retained should agree with it");
                room.level().removeBlock(Objects.requireNonNull(flare), false);
            }
        });
    }

    /** A flare aimed into water would go out: it is refused and kept, with why. A decoy rings under water. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFlareThatWouldDrownIsRefusedAndKept(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ThrowRoom.start(
                helper,
                room(3),
                room -> {
                    pod[0] = operate(helper, room);
                    // A pool sunk in the floor, two deep, so neither cell a flare would stand in is dry.
                    for (int dx = -6; dx <= 6; dx++) {
                        for (int dz = POD_Z + 3; dz <= POD_Z + 35; dz++) {
                            set(room, dx, -1, dz, Blocks.WATER);
                            set(room, dx, -2, dz, Blocks.WATER);
                        }
                    }
                },
                room -> {
                    ServerPlayer operator = room.thrower().player();
                    if (room.ticks() == 5) {
                        lookAt(operator, point(room, 0.5, 0, POD_Z + 9));
                        ChargeLauncher.Aim aim = ChargeLauncher.aim(pod[0], operator, Consumable.THROWN_FLARE);
                        expect(
                                helper,
                                aim.refusal().equals(Optional.of(ChargeLauncher.Refusal.NO_FOOTING)),
                                "the panel should refuse a flare into water: %s",
                                aim);
                        expect(
                                helper,
                                !ChargeUse.use(operator, Consumable.THROWN_FLARE)
                                        .consumesAction(),
                                "it is not fired");
                        expect(helper, held(operator, Consumable.THROWN_FLARE) == 1, "a refused shot keeps the flare");
                        expect(
                                helper,
                                ChargeLauncher.aim(pod[0], operator, Consumable.THROWN_DECOY)
                                        .refusal()
                                        .isEmpty(),
                                "a decoy rings under water");
                    } else if (room.ticks() == 7) {
                        expectLine(helper, room.thrower(), repairLine("launch_no_footing"));
                        expect(helper, room.kits().isEmpty(), "nothing is fired");
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }

    /** A round that reaches no floor within the launcher's reach is refused and kept, with why. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRoundWithNoFloorInReachIsRefusedAndKept(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ThrowRoom.start(
                helper,
                room(4),
                room -> {
                    pod[0] = operate(helper, room);
                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dz = POD_Z + 3; dz <= POD_Z + 7; dz++) {
                            for (int dy = -58; dy < 0; dy++) {
                                set(room, dx, dy, dz, Blocks.AIR);
                            }
                        }
                    }
                },
                room -> {
                    ServerPlayer operator = room.thrower().player();
                    if (room.ticks() == 5) {
                        lookAt(operator, point(room, 0.5, 0, POD_Z + 5.5));
                        expect(
                                helper,
                                !ChargeUse.use(operator, Consumable.THROWN_DECOY)
                                        .consumesAction(),
                                "it is not fired");
                        expect(helper, held(operator, Consumable.THROWN_DECOY) == 1, "a refused shot keeps the decoy");
                    } else if (room.ticks() == 7) {
                        expectLine(helper, room.thrower(), repairLine("launch_no_floor", 48L));
                        expect(helper, room.kits().isEmpty(), "nothing is fired");
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }

    /** A dry muzzle firing into water names the water in the refusal, and the reach is still dry air's (#2630). */
    @GameTest(maxTicks = MAX_TICKS)
    public void aShotFromTheDryIntoWaterThatReachesNothingNamesTheWater(GameTestHelper helper) {
        PodEntity[] pod = {null};
        ThrowRoom.start(
                helper,
                room(12),
                room -> {
                    pod[0] = operate(helper, room);
                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dz = POD_Z + 3; dz <= POD_Z + 7; dz++) {
                            for (int dy = -58; dy < 0; dy++) {
                                set(room, dx, dy, dz, Blocks.WATER);
                            }
                        }
                    }
                },
                room -> {
                    ServerPlayer operator = room.thrower().player();
                    if (room.ticks() == 5) {
                        lookAt(operator, point(room, 0.5, 0, POD_Z + 5.5));
                        ChargeLauncher.Aim aim = ChargeLauncher.aim(pod[0], operator, Consumable.THROWN_DECOY);
                        long reach = ChargeLauncher.reachBlocks(pod[0], operator);
                        expect(helper, reach == 48, "the muzzle should be dry, reach %s", reach);
                        expect(helper, aim.waterStopped(reach), "the water should be named: %s", aim);
                        expect(
                                helper,
                                !ChargeUse.use(operator, Consumable.THROWN_DECOY)
                                        .consumesAction(),
                                "it is not fired");
                    } else if (room.ticks() == 7) {
                        expectLine(helper, room.thrower(), repairLine("launch_no_floor_water"));
                        room.kits().forEach(ThrownKitEntity::discard);
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }

    /**
     * A shot reloads everything the launcher takes. The pilot of the same pod cannot throw from the seat and is told
     * the launcher is aboard; a thrown charge stays a thing for the hand.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aShotReloadsAllTheLauncherTakesAndOtherSeatsAreToldOfIt(GameTestHelper helper) {
        PodEntity[] pod = {null};
        MockPlayer[] pilot = {null};
        ThrowRoom.start(
                helper,
                room(5),
                room -> {
                    pod[0] = badger(room);
                    pod[0].setOnGround(true);
                    pilot[0] = MockPlayers.join(helper, "RoundPilot");
                    pilot[0].player().setGameMode(GameType.SURVIVAL);
                    pilot[0].teleportTo(room.level(), pod[0].position(), 0f, 0f);
                    expect(helper, pilot[0].player().startRiding(pod[0]), "the pilot could not board");
                    ServerPlayer operator = room.thrower().player();
                    expect(helper, operator.startRiding(pod[0]), "the operator could not board");
                    expect(
                            helper,
                            PodSeats.swap(pod[0], operator, PodSeat.OPERATOR) == PodSeats.Swap.TO_LAUNCHER,
                            "the second takes the launcher");
                },
                room -> {
                    ServerPlayer operator = room.thrower().player();
                    if (room.ticks() == 5) {
                        fire(helper, room, pod[0], Consumable.THROWN_FLARE, point(room, 0.5, 0, POD_Z + 8.5));
                        for (Consumable item : Consumable.values()) {
                            boolean cooling = operator.getCooldowns()
                                    .isOnCooldown(RepairRegistry.item(item).getDefaultInstance());
                            expect(helper, !ChargeLauncher.takes(item) || cooling, "%s should be reloading", item);
                        }
                        expect(
                                helper,
                                !ChargeUse.use(pilot[0].player(), Consumable.THROWN_FLARE)
                                        .consumesAction(),
                                "the pilot's throw is refused");
                        operator.getInventory().clearContent();
                        expect(
                                helper,
                                !ChargeUse.use(operator, Consumable.THROWN_CHARGE)
                                        .consumesAction(),
                                "a thrown charge is not fired");
                    } else if (room.ticks() == 7) {
                        expectLine(helper, pilot[0], repairLine("throw_or_fire_from_seat"));
                        expectLine(helper, room.thrower(), repairLine("throw_from_seat"));
                        expectLine(helper, room.thrower(), repairLine("launch_flare_away"));
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }
}
