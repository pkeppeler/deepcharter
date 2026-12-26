package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.ChargeSite;
import io.github.pkeppeler.deepcharter.pod.HardRock;
import io.github.pkeppeler.deepcharter.pod.HardRockTuning;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OreBlocks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for hornfels (#2563, ADR 0289): a drill under tier 5 cuts it seven times as slowly and every other
 * rock as before, the crew is told while it does and once each in full, and a charge of any kind opens one slab of it.
 */
public class HardRockTest {
    private static final int Z = 33600;
    private static final int X = 33600;
    /** Blocks between two rooms, and from a room's middle to its sides. */
    private static final int STEP = 32;

    private static final int ROOM = 6;
    private static final int FLOOR = TestLayers.worldY(1, 60);
    private static final int BED = 7;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 1500;
    private static final String BAR = "deepcharter.pod.drill.hard_rock";
    private static final String FIRST = "deepcharter.pod.drill.hard_rock_first";

    /** The rule itself: the rock, under the tier. No chassis takes a tier 5 drill yet, so its side is read here. */
    @GameTest
    public void onlyHornfelsIsHardAndOnlyUnderTheTier(GameTestHelper helper) {
        int tier = HardRockTuning.DEFAULT.drillTier();
        int slower = HardRockTuning.DEFAULT.slower();
        expect(helper, tier == 5 && slower == 7, "hornfels asks for tier %s and is %s times as slow", tier, slower);
        for (int drill = 0; drill <= 6; drill++) {
            int times = HardRock.slows(LayerBlocks.HORNFELS.defaultBlockState(), drill);
            expect(helper, times == (drill < tier ? slower : 1), "a tier %s drill is slowed %s times", drill, times);
            for (Block other : List.of(
                    LayerBlocks.SILTSTONE,
                    LayerBlocks.CHALCEDONY,
                    LayerBlocks.LATTICE_CRYSTAL,
                    HazardBlocks.COMPANY_ROCK,
                    OreBlocks.of(OreType.RUBY))) {
                expect(
                        helper,
                        HardRock.slows(other.defaultBlockState(), drill) == 1,
                        "a tier %s drill is slowed by %s",
                        drill,
                        other);
            }
        }
        helper.succeed();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aWeakDrillCutsHornfelsSlowlyAndSaysSo(GameTestHelper helper) {
        bore(helper, 0, LayerBlocks.HORNFELS, true);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theSameDrillCutsSiltstoneAsBefore(GameTestHelper helper) {
        bore(helper, 1, LayerBlocks.SILTSTONE, false);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theSameDrillCutsCrystalAsBefore(GameTestHelper helper) {
        bore(helper, 2, LayerBlocks.LATTICE_CRYSTAL, false);
    }

    /** Two rows down with a crew of two aboard: the time of the second, and what each of them was told. */
    private static void bore(GameTestHelper helper, int room, Block rock, boolean hard) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos feet = new BlockPos(X + room * STEP, FLOOR, Z);
        MockPlayer pilot = MockPlayers.join(helper, "hard-rock-pilot-" + room);
        MockPlayer mate = MockPlayers.join(helper, "hard-rock-mate-" + room);
        for (MockPlayer player : List.of(pilot, mate)) {
            player.teleportTo(level, Vec3.atBottomCenterOf(feet), 0f, 0f);
            player.player().setPermanentlyInvulnerable(true);
        }
        PodEntity[] pod = {null};
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            room(level, feet, rock);
            pod[0] = TestEntities.create(PodRegistry.PROSPECTOR, level);
            pod[0].setPos(Vec3.atBottomCenterOf(feet));
            level.addFreshEntity(pod[0]);
            expect(
                    helper,
                    pilot.player().startRiding(pod[0]) && mate.player().startRiding(pod[0]),
                    "the crew could not board");
        });
        int[] rowAt = {0, 0, 0};
        int[] done = {0};
        TestTicks.each(helper, () -> {
            if (pod[0] == null || (rowAt[0] == 0 && !pod[0].onGround())) {
                return;
            }
            pod[0].setFuel(100f);
            pilot.setInput(Inputs.SPRINT);
            if (rowAt[0] == 0) {
                rowAt[0] = pod[0].tickCount;
            }
            for (int row = 1; row <= 2; row++) {
                if (rowAt[row] == 0 && level.getBlockState(feet.below(row)).isAir()) {
                    rowAt[row] = pod[0].tickCount;
                }
            }
            if (rowAt[2] == 0 || done[0]++ < 3) {
                return;
            }
            // Measured 316 ticks in hornfels and 49 in the others, the fall between two rows included.
            int took = rowAt[2] - rowAt[1];
            if (hard ? took < 250 || took > 400 : took > 60) {
                throw failure(helper, "a stock Prospector took %s ticks for a row of %s", took, rock);
            }
            expect(helper, said(pilot.actionBarMessages(), BAR) == hard, "the bar said %s", pilot.actionBarMessages());
            for (MockPlayer player : List.of(pilot, mate)) {
                long told = player.chatMessages().stream()
                        .filter(line -> is(line, FIRST))
                        .count();
                expect(helper, told == (hard ? 1 : 0), "one of the crew was told %s times", told);
                Optional<Component> hint = BlockReadouts.SHARED
                        .readout(rock.defaultBlockState(), level, feet.below(3), player.player())
                        .orElseThrow()
                        .hint();
                expect(
                        helper,
                        hint.filter(line -> is(line, "hint.deepcharter.hard_rock"))
                                        .isPresent()
                                == hard,
                        "the readout of %s from a seat says %s",
                        rock,
                        hint);
            }
            pod[0].discard();
            helper.succeed();
        });
    }

    private static boolean said(List<Component> lines, String key) {
        return lines.stream().anyMatch(line -> is(line, key));
    }

    private static boolean is(Component line, String key) {
        return line.getContents() instanceof TranslatableContents text
                && text.getKey().equals(key);
    }

    private static void room(ServerLevel level, BlockPos feet, Block bed) {
        RoomCarver.carve(level, feet.offset(-ROOM, -BED, -ROOM), feet.offset(ROOM, -1, ROOM), bed.defaultBlockState());
        RoomCarver.carve(
                level, feet.offset(-ROOM, 0, -ROOM), feet.offset(ROOM, 6, ROOM), Blocks.AIR.defaultBlockState());
    }

    /** Each charge against a wall of hornfels three slabs thick opens one, and in siltstone all that it reaches. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aChargeAgainstAWallOpensOneSlabOfHornfels(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos feet = new BlockPos(X + 3 * STEP, FLOOR, Z);
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            RepairTuning tuning = RepairTuning.DEFAULT;
            BlockPos struck = feet.offset(1, 2, 0);
            for (PodCharge.Kind kind : List.of(PodCharge.Kind.BLASTING, PodCharge.Kind.CUBE)) {
                for (int reach : kind == PodCharge.Kind.CUBE
                        ? List.of(tuning.dynamiteRadius(), tuning.plasticRadius())
                        : List.of(tuning.chargeSideDepth(), 3)) {
                    ChargeSite site = kind == PodCharge.Kind.CUBE
                            ? ChargeSite.cube(struck.west(), reach)
                            : ChargeSite.onFace(struck, Direction.WEST, 0, 1, reach);
                    for (Block rock : List.of(LayerBlocks.HORNFELS, LayerBlocks.SILTSTONE)) {
                        room(level, feet, Blocks.STONE);
                        fill(level, feet.offset(1, 0, -3), feet.offset(3, 5, 3), rock);
                        blast(level, kind, site);
                        int opened = opened(level, struck);
                        int expected = rock == LayerBlocks.HORNFELS ? 1 : Math.min(3, reach);
                        expect(
                                helper,
                                opened == expected,
                                "a %s of reach %s opens %s slabs of %s, not %s",
                                kind,
                                reach,
                                opened,
                                rock,
                                expected);
                    }
                }
            }
            helper.succeed();
        });
    }

    /** Slabs of the wall gone behind the struck cell, none of them past one that stands. */
    private static int opened(ServerLevel level, BlockPos struck) {
        int slabs = 0;
        while (slabs < 3 && level.getBlockState(struck.east(slabs)).isAir()) {
            slabs++;
        }
        return slabs;
    }

    /** Densestone in hornfels still goes, however deep in the blast, and the hornfels round it stays. */
    @GameTest(maxTicks = MAX_TICKS)
    public void densestoneInHornfelsStillGoes(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos feet = new BlockPos(X + 4 * STEP, FLOOR, Z);
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            room(level, feet, LayerBlocks.HORNFELS);
            BlockPos struck = feet.below();
            BlockPos deep = struck.below(3);
            level.setBlock(deep, HazardBlocks.COMPANY_ROCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            ChargeSite site = ChargeSite.onFace(struck, Direction.UP, 0, 1, RepairTuning.DEFAULT.chargeDepth());
            blast(level, PodCharge.Kind.BLASTING, site);
            expect(helper, level.getBlockState(struck).isAir(), "the first slab still stands");
            expect(helper, level.getBlockState(deep).isAir(), "the Densestone in the fourth row still stands");
            for (int row = 1; row <= 2; row++) {
                expect(
                        helper,
                        level.getBlockState(struck.below(row)).is(LayerBlocks.HORNFELS),
                        "the blast went %s rows into hornfels",
                        row + 1);
            }
            helper.succeed();
        });
    }

    /** A stick used from the seat opens the slab under the pod and none under that. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aStickFromTheSeatOpensOneSlab(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos feet = new BlockPos(X + 5 * STEP, FLOOR, Z);
        MockPlayer pilot = MockPlayers.join(helper, "hard-rock-stick");
        pilot.teleportTo(level, Vec3.atBottomCenterOf(feet), 0f, 0f);
        pilot.player().setPermanentlyInvulnerable(true);
        PodEntity[] pod = {null};
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            room(level, feet, LayerBlocks.HORNFELS);
            pilot.player().setGameMode(GameType.SURVIVAL);
            pod[0] = TestEntities.create(PodRegistry.BADGER, level);
            pod[0].setPos(new Vec3(feet.getX(), feet.getY(), feet.getZ()));
            level.addFreshEntity(pod[0]);
            expect(helper, pilot.player().startRiding(pod[0]), "the pilot could not board");
        });
        TestTicks.each(helper, () -> {
            if (pod[0] == null || !pod[0].onGround()) {
                return;
            }
            expect(
                    helper,
                    ChargeUse.use(pilot.player(), Consumable.PLASTIC_EXPLOSIVES).consumesAction(),
                    "the stick was refused: %s",
                    pilot.actionBarMessages());
            for (BlockPos under : BlockPos.betweenClosed(feet.offset(-2, -1, -2), feet.offset(1, -1, 1))) {
                expect(helper, level.getBlockState(under).isAir(), "%s stands under the pod", under.toShortString());
                expect(
                        helper,
                        level.getBlockState(under.below()).is(LayerBlocks.HORNFELS),
                        "the stick opened a second slab at %s",
                        under.below().toShortString());
            }
            pod[0].discard();
            helper.succeed();
        });
    }

    private static void fill(ServerLevel level, BlockPos a, BlockPos b, Block block) {
        RoomCarver.carve(level, a, b, block.defaultBlockState());
    }

    private static void blast(ServerLevel level, PodCharge.Kind kind, ChargeSite site) {
        PodCharge.burn(
                level, PodCharge.fuse(kind, site, 0, RepairTuning.DEFAULT, Optional.empty()), (pod, damage) -> 0f);
    }
}
