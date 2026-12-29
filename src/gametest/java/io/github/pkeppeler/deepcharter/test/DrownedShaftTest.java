package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLiner;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for what layer 4 did to a crew that lines its shaft and minds its load (#2792): lava in a tunnel's
 * roof, a ring that walled the tunnel up, a lid on the pod's own shaft, falling water that held a laden pod down, and
 * obsidian under the drill. Each has a block of plain rock of its own in layer 4, cut as the case needs.
 */
public class DrownedShaftTest {
    private static final int LAYER = 4;
    private static final int X = 49_000;
    private static final int Z = 56_000;
    private static final int APART = 64;
    /** Blocks of rock each way round a case's middle. */
    private static final int ROCK = 12;

    private static final int FLOOR = TestLayers.worldY(LAYER, 100);
    /** Rows of shaft or rock over the floor. */
    private static final int TALL = 24;

    private static final int BRICKS = 48;
    private static final int LINING_TICKS = 700;
    private static final int PIT_TICKS = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS + 200;
    private static final int LAVA_RUNS = 300;
    private static final int STILL = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static final BlockState FALLING_WATER =
            Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 8);

    /** One case: its pod at the middle of its rock, on the floor, with its pilot aboard. */
    private static final class Case {
        final ServerLevel level;
        final int x;
        final MockPlayer pilot;
        final PodEntity pod;
        int ticks;

        Case(ServerLevel level, int x, MockPlayer pilot, PodEntity pod) {
            this.level = level;
            this.x = x;
            this.pilot = pilot;
            this.pod = pod;
        }

        /** A cell {@code dx}, {@code dy}, {@code dz} from the middle of the floor; a Mole stands on -1 and 0. */
        BlockPos at(int dx, int dy, int dz) {
            return new BlockPos(x + dx, FLOOR + dy, Z + dz);
        }

        void cut(int x1, int x2, int y1, int y2, int z1, int z2) {
            BlockPos.betweenClosed(at(x1, y1, z1), at(x2, y2, z2))
                    .forEach(cell -> level.setBlock(cell, Blocks.AIR.defaultBlockState(), STILL));
        }

        boolean isBrick(BlockPos cell) {
            return level.getBlockState(cell).is(SlagBrick.BLOCK);
        }

        int bricksIn(BlockPos from, BlockPos to) {
            int bricks = 0;
            for (BlockPos cell : BlockPos.betweenClosed(from, to)) {
                bricks += isBrick(cell) ? 1 : 0;
            }
            return bricks;
        }

        boolean lavaIn(BlockPos from, BlockPos to) {
            return BlockPos.betweenClosedStream(from, to)
                    .anyMatch(cell -> level.getFluidState(cell).is(FluidTags.LAVA));
        }

        /** Presses the lining key until it finds nothing more, as often as {@code presses}; true once it is through. */
        boolean lined(int[] presses) {
            if (PodLining.working(pod)) {
                return false;
            }
            if (presses[0] == 0) {
                return true;
            }
            presses[0]--;
            PodLining.toggle(pilot.player());
            return false;
        }
    }

    private interface Stage {
        void set(Case scene);
    }

    /** Called each tick; true when the case is done. */
    private interface Step {
        boolean tick(Case scene);
    }

    private static void run(GameTestHelper helper, int place, EntityType<PodEntity> type, Stage stage, Step step) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        int x = X + place * APART;
        MockPlayer pilot = MockPlayers.join(helper, "drowned-shaft-" + place);
        List<BlockPos> ground = new ArrayList<>();
        for (int dx = -16; dx <= 16; dx += 16) {
            for (int dz = -16; dz <= 16; dz += 16) {
                ground.add(new BlockPos(x + dx, FLOOR, Z + dz));
            }
        }
        Case[] scene = {null};
        FarChunks.awaitAllEntityTicking(helper, level, ground, () -> {
            RoomCarver.carve(
                    level, x - ROCK, x + ROCK, FLOOR - 6, FLOOR + TALL, Z - ROCK, Z + ROCK, LayerBlocks.SILTSTONE);
            PodEntity pod = TestEntities.create(type, level);
            double middle = pod.chassis().boreWidth() % 2 == 0 ? 0 : 0.5;
            pod.setPos(x + middle, FLOOR, Z + middle);
            scene[0] = new Case(level, x, pilot, pod);
            int low = -(pod.chassis().boreWidth() / 2);
            int high = low + pod.chassis().boreWidth() - 1;
            scene[0].cut(low, high, 0, pod.chassis().boreHeight() - 1, low, high);
            level.addFreshEntity(pod);
            PodLining.modify(pod, state -> LiningStocks.state(0, BRICKS, 0, false, false));
            // arrived-ok: a server GameTest's mock, sent into chunks the test holds
            pilot.teleportTo(level, pod.position(), 0f, 0f);
            pilot.player().setGameMode(GameType.SURVIVAL);
            expect(helper, pilot.player().startRiding(pod), "the pilot could not board");
            stage.set(scene[0]);
        });
        TestTicks.each(helper, () -> {
            Case now = scene[0];
            if (now == null) {
                return;
            }
            now.ticks++;
            now.pilot.player().setAirSupply(now.pilot.player().getMaxAirSupply());
            if (step.tick(now)) {
                now.pod.discard();
                pilot.leave();
                helper.succeed();
            }
        });
    }

    // ---- the roof ----

    /** A tunnel through the pod, east to west, as wide and tall as its bore. */
    private static void tunnel(Case scene) {
        scene.cut(-8, 8, 0, 2, -1, 0);
    }

    /** A still source over a tunnel takes a brick by hand, and nothing runs into the tunnel after. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS + LAVA_RUNS)
    public void theLiningKeyBricksLavaInATunnelsRoof(GameTestHelper helper) {
        int[] presses = {1};
        int[] linedAt = {0};
        run(
                helper,
                0,
                PodRegistry.POD,
                scene -> {
                    tunnel(scene);
                    scene.level.setBlock(scene.at(0, 3, 0), Blocks.LAVA.defaultBlockState(), STILL);
                },
                scene -> {
                    if (linedAt[0] == 0) {
                        linedAt[0] = scene.lined(presses) ? scene.ticks : 0;
                        return false;
                    }
                    expect(helper, scene.isBrick(scene.at(0, 3, 0)), "the lava in the roof is not bricked over");
                    expect(
                            helper,
                            !scene.lavaIn(scene.at(-8, 0, -1), scene.at(8, 2, 0)),
                            "lava ran into a lined tunnel");
                    return scene.ticks > linedAt[0] + LAVA_RUNS;
                });
    }

    /** The liner does it too, by itself. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void theLinerBricksLavaInATunnelsRoof(GameTestHelper helper) {
        run(
                helper,
                1,
                PodRegistry.POD,
                scene -> {
                    tunnel(scene);
                    scene.level.setBlock(scene.at(1, 3, -1), Blocks.LAVA.defaultBlockState(), STILL);
                    ScannerPods.fit(scene.level.getServer(), scene.pilot.player(), scene.pod, ComponentTrack.LINER, 2);
                },
                scene -> {
                    // One slab on, the ring is due at once: the pod is in another column.
                    scene.pilot.setInput(scene.ticks < 60 ? facingEast(scene) : Input.EMPTY);
                    expect(
                            helper,
                            scene.ticks < LINING_TICKS - 100 || scene.isBrick(scene.at(1, 3, -1)),
                            "the liner left the lava in the roof");
                    return scene.isBrick(scene.at(1, 3, -1));
                });
    }

    private static Input facingEast(Case scene) {
        scene.pod.setYRot(-90f);
        return scene.pod.getX() < scene.x + 0.9 ? Inputs.FORWARD : Input.EMPTY;
    }

    // ---- the tunnel ----

    /** The second press rings the slab, a pocket in the wall with it, and leaves both ends of the tunnel open. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void theRingLeavesTheTunnelThePodCameByOpen(GameTestHelper helper) {
        int[] presses = {2};
        run(
                helper,
                2,
                PodRegistry.POD,
                scene -> {
                    tunnel(scene);
                    scene.cut(0, 0, 1, 1, 1, 2);
                },
                scene -> {
                    if (!scene.lined(presses)) {
                        return false;
                    }
                    expect(helper, scene.isBrick(scene.at(0, 1, 1)), "the pocket in the wall is not bricked");
                    int walled = scene.bricksIn(scene.at(-8, 0, -1), scene.at(8, 2, 0));
                    expect(helper, walled == 0, "%s bricks wall the tunnel up", walled);
                    return true;
                });
    }

    /**
     * Lava in the open end of the tunnel: the first press bricks it, and the second lays none more there, though that
     * end is no longer open over its whole face.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void aSecondPressLeavesOpenWhatTheFirstOnesBricksLeft(GameTestHelper helper) {
        int[] presses = {1};
        int[] first = {-1};
        run(
                helper,
                13,
                PodRegistry.POD,
                scene -> {
                    tunnel(scene);
                    scene.level.setBlock(scene.at(1, 0, 0), Blocks.LAVA.defaultBlockState(), STILL);
                },
                scene -> {
                    if (!scene.lined(presses)) {
                        return false;
                    }
                    int walled = scene.bricksIn(scene.at(-8, 0, -1), scene.at(8, 2, 0));
                    if (first[0] < 0) {
                        first[0] = walled;
                        expect(helper, walled > 0 && walled < 6, "the first press laid %s bricks", walled);
                        presses[0] = 1;
                        return false;
                    }
                    expect(helper, walled == first[0], "%s bricks in the tunnel, %s before", walled, first[0]);
                    return true;
                });
    }

    /** The same after a liner's ring that ran out of brick on that side. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void thePilotsRingLeavesOpenWhatTheLinersLeft(GameTestHelper helper) {
        int[] presses = {2};
        int[] first = {-1};
        run(
                helper,
                14,
                PodRegistry.POD,
                scene -> {
                    tunnel(scene);
                    scene.level.setBlock(scene.at(1, 0, 0), Blocks.LAVA.defaultBlockState(), STILL);
                    PodLining.modify(scene.pod, state -> LiningStocks.state(0, 1, 0, false, false));
                    linerIsDue(scene);
                },
                scene -> {
                    if (first[0] < 0) {
                        int laid = scene.bricksIn(scene.at(-8, 0, -1), scene.at(8, 2, 0));
                        expect(helper, scene.ticks < 100, "the liner laid nothing");
                        if (laid > 0) {
                            first[0] = laid;
                            PodLining.modify(scene.pod, state -> LiningStocks.state(0, BRICKS, 0, false, false));
                        }
                        return false;
                    }
                    if (!scene.lined(presses)) {
                        return false;
                    }
                    int walled = scene.bricksIn(scene.at(-8, 0, -1), scene.at(8, 2, 0));
                    expect(
                            helper,
                            walled < 6,
                            "%s bricks wall the tunnel up, %s of them the liner's",
                            walled,
                            first[0]);
                    return true;
                });
    }

    /** Fits a liner whose ring is due now, as one's is that drove here. */
    private static void linerIsDue(Case scene) {
        ScannerPods.fit(scene.level.getServer(), scene.pilot.player(), scene.pod, ComponentTrack.LINER, 2);
        scene.pod.setAttached(
                PodLiner.STATE,
                Versioned.of(new PodLiner.State(Optional.of(new PodLiner.Anchor(FLOOR, scene.x - 32, Z)))));
    }

    // ---- a pit under a tunnel ----

    @GameTest(maxTicks = PIT_TICKS)
    public void aMoleARowUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 15, PodRegistry.POD, 1, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aMoleTwoRowsUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 16, PodRegistry.POD, 2, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aProspectorARowUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 17, PodRegistry.PROSPECTOR, 1, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aProspectorTwoRowsUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 18, PodRegistry.PROSPECTOR, 2, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aBadgerARowUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 19, PodRegistry.BADGER, 1, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aBadgerTwoRowsUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 20, PodRegistry.BADGER, 2, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aHaulerARowUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 21, PodRegistry.HAULER, 1, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aHaulerThreeRowsUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 22, PodRegistry.HAULER, 3, false);
    }

    /** Its ring falls due three slabs down, where its roof row is the top one of the tunnel. */
    @GameTest(maxTicks = PIT_TICKS)
    public void aHaulersLinerThreeRowsUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 23, PodRegistry.HAULER, 3, true);
    }

    /**
     * A pod {@code deep} rows down in the floor of a tunnel no higher than itself, with lava in the wall beside the row
     * over it. It lines, twice or by its liner, and then flies up and out along the tunnel: no drill cuts in the air,
     * so a brick there would keep it in its pit.
     */
    private static void pit(GameTestHelper helper, int place, EntityType<PodEntity> type, int deep, boolean liner) {
        int[] presses = {liner ? 0 : 2};
        run(
                helper,
                place,
                type,
                scene -> {
                    int low = -(scene.pod.chassis().boreWidth() / 2);
                    int high = low + scene.pod.chassis().boreWidth() - 1;
                    int height = scene.pod.chassis().boreHeight();
                    scene.cut(low, high, 0, deep + height - 1, low, high);
                    scene.cut(low, ROCK - 2, deep, deep + height - 1, low, high);
                    scene.level.setBlock(scene.at(low - 1, height, low), Blocks.LAVA.defaultBlockState(), STILL);
                    if (liner) {
                        linerIsDue(scene);
                    }
                },
                scene -> {
                    int low = -(scene.pod.chassis().boreWidth() / 2);
                    int high = low + scene.pod.chassis().boreWidth() - 1;
                    int height = scene.pod.chassis().boreHeight();
                    int over = scene.bricksIn(scene.at(low, height, low), scene.at(high, deep + height - 1, high));
                    expect(helper, over == 0, "%s bricks lie over the pod in its pit", over);
                    if (scene.ticks < 40 || !scene.lined(presses)) {
                        return false;
                    }
                    scene.pod.setYRot(-90f);
                    // On the tunnel's edge it stands: a drill needs ground under it to cut what a ring laid ahead.
                    boolean onTheEdge = scene.pod.getX() > scene.x + 0.8 && scene.pod.getY() > FLOOR + deep - 0.01;
                    scene.pilot.setInput(
                            !onTheEdge && scene.pod.getY() < FLOOR + deep + 0.02
                                    ? Inputs.FORWARD_JUMP
                                    : Inputs.FORWARD);
                    expect(
                            helper,
                            scene.ticks < PIT_TICKS - FarChunks.AWAIT_BUDGET_TICKS - 20,
                            "it did not get out: %s",
                            scene.pod.position());
                    return scene.pod.getX() > scene.x + 2;
                });
    }

    /** With no lava about, two presses in such a pit lay no brick in the tunnel over it either. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void theRingLeavesTheTunnelOverAPitOpen(GameTestHelper helper) {
        int[] presses = {2};
        run(helper, 28, PodRegistry.POD, scene -> scene.cut(-8, 8, 1, 3, -1, 0), scene -> {
            if (!scene.lined(presses)) {
                return false;
            }
            int walled = scene.bricksIn(scene.at(-8, 1, -1), scene.at(8, 3, 0));
            expect(helper, walled == 0, "%s bricks wall the tunnel up", walled);
            return true;
        });
    }

    // ---- a drift the pod's own shaft passes ----

    @GameTest(maxTicks = PIT_TICKS)
    public void aMolesLinerShutsADriftItsShaftPasses(GameTestHelper helper) {
        drift(helper, 29, PodRegistry.POD, true);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void theLiningKeyShutsADriftTheShaftPasses(GameTestHelper helper) {
        drift(helper, 30, PodRegistry.POD, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aBadgersLinerShutsADriftItsShaftPasses(GameTestHelper helper) {
        drift(helper, 31, PodRegistry.BADGER, true);
    }

    /**
     * A pod a row under the floor of a drift, its own shaft open over it, with lava a few cells into the drift: that is
     * no pit, for it flies up its shaft, and the ring keeps the lava out of the drift's mouth.
     */
    private static void drift(GameTestHelper helper, int place, EntityType<PodEntity> type, boolean liner) {
        int[] presses = {liner ? 0 : 1};
        run(
                helper,
                place,
                type,
                scene -> {
                    int low = -(scene.pod.chassis().boreWidth() / 2);
                    int high = low + scene.pod.chassis().boreWidth() - 1;
                    scene.cut(-8, 8, 1, scene.pod.chassis().boreHeight(), low, high);
                    scene.cut(low, high, 0, TALL - 4, low, high);
                    scene.level.setBlock(scene.at(high + 3, 1, 0), Blocks.LAVA.defaultBlockState(), STILL);
                    if (liner) {
                        linerIsDue(scene);
                    }
                },
                scene -> {
                    // By hand at once, before the lava has run up to the pod.
                    if ((liner && scene.ticks < 40) || !scene.lined(presses)) {
                        return false;
                    }
                    int mouth = -(scene.pod.chassis().boreWidth() / 2)
                            + scene.pod.chassis().boreWidth();
                    expect(helper, scene.isBrick(scene.at(mouth, 1, 0)), "lava runs in by the drift's open mouth");
                    return true;
                });
    }

    /** In a pit with lava farther down the tunnel, the pilot reads when to press, not that a lid would shut them in. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void inAPitUnderATunnelThePilotReadsWhenToPress(GameTestHelper helper) {
        says(helper, 32, "deepcharter.pod.lining.lava_off", 0, scene -> {
            scene.cut(-8, 8, 1, 3, -1, 0);
            scene.level.setBlock(scene.at(3, 1, 0), Blocks.LAVA.defaultBlockState(), STILL);
        });
    }

    /** In that pit the key does cover lava right beside the pod, and the first burn's line may say so. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void inAPitTheKeyCoversLavaBesideThePod(GameTestHelper helper) {
        int[] presses = {1};
        run(
                helper,
                33,
                PodRegistry.POD,
                scene -> {
                    scene.cut(-8, 8, 1, 3, -1, 0);
                    scene.level.setBlock(scene.at(1, 1, 0), Blocks.LAVA.defaultBlockState(), STILL);
                    expect(
                            helper,
                            PodLining.canCover(scene.pod, scene.pilot.player()),
                            "the key covers the lava beside the pod");
                },
                scene -> {
                    if (!scene.lined(presses)) {
                        return false;
                    }
                    expect(helper, scene.isBrick(scene.at(1, 1, 0)), "the lava beside the pod is not bricked over");
                    return true;
                });
    }

    // ---- the lid ----

    /** Lava falls down the shaft onto the pod: no press ever lays a brick over it there, and the pilot reads why. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1500)
    public void noLiningLiesOverThePodInItsOwnShaft(GameTestHelper helper) {
        int[] pressed = {0};
        run(
                helper,
                3,
                PodRegistry.POD,
                scene -> {
                    scene.cut(-1, 0, 0, TALL - 4, -1, 0);
                    scene.level.setBlock(scene.at(0, TALL - 4, 0), Blocks.LAVA.defaultBlockState(), Block.UPDATE_ALL);
                },
                scene -> {
                    if (scene.ticks % 40 == 0) {
                        if (!PodLining.working(scene.pod)) {
                            PodLining.toggle(scene.pilot.player());
                            pressed[0]++;
                        }
                    }
                    int over = scene.bricksIn(scene.at(-1, 3, -1), scene.at(0, TALL - 4, 0));
                    expect(helper, over == 0, "%s bricks lie over the pod in its own shaft", over);
                    if (scene.ticks < 1200) {
                        return false;
                    }
                    boolean told = scene.pilot.actionBarMessages().stream()
                            .anyMatch(line -> line.getContents() instanceof TranslatableContents words
                                    && words.getKey().equals("deepcharter.pod.lining.shuts_you_in"));
                    expect(helper, pressed[0] > 5 && told, "the pilot was not told why no lid is laid");
                    return true;
                });
    }

    /** A pocket of lava over a tunnel as wide and tall as the bore is left, and the pilot reads that it is. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void lavaThatStandsInAWayUpIsNamed(GameTestHelper helper) {
        says(
                helper,
                24,
                "deepcharter.pod.lining.shuts_you_in",
                0,
                scene -> BlockPos.betweenClosed(scene.at(-1, 3, -1), scene.at(0, 5, 0))
                        .forEach(cell -> scene.level.setBlock(cell, Blocks.LAVA.defaultBlockState(), STILL)));
    }

    /** A dry tunnel, open at both ends, has nothing to line, and the pilot reads why. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void aDryTunnelSaysThatNoLavaGetsIn(GameTestHelper helper) {
        says(helper, 25, "deepcharter.pod.lining.no_lava", 0, DrownedShaftTest::tunnel);
    }

    /** Lava beside the pod is covered and an open pocket is left: a second press has a ring to lay. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void aCoverThatLeavesARingSaysToPressAgain(GameTestHelper helper) {
        says(helper, 34, "deepcharter.pod.lining.covered", 1, scene -> {
            scene.level.setBlock(scene.at(1, 0, 0), Blocks.LAVA.defaultBlockState(), STILL);
            scene.cut(-2, -2, 1, 1, 0, 0);
        });
    }

    /** Lava that ran into the tunnel drains once its source in the roof is bricked: it is no ring to promise. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void lavaThatDrainsPromisesNoRing(GameTestHelper helper) {
        int[] presses = {1};
        run(
                helper,
                37,
                PodRegistry.POD,
                scene -> {
                    tunnel(scene);
                    scene.level.setBlock(scene.at(0, 3, 0), Blocks.LAVA.defaultBlockState(), Block.UPDATE_ALL);
                },
                scene -> {
                    boolean ran = scene.lavaIn(scene.at(-8, 0, -1), scene.at(8, 2, 0));
                    if (presses[0] == 1 && !ran) {
                        return false;
                    }
                    if (!scene.lined(presses)) {
                        return false;
                    }
                    List<String> said = keys(scene.pilot.actionBarMessages());
                    expect(helper, !said.contains("deepcharter.pod.lining.covered"), "the press said %s", said);
                    expect(helper, scene.ticks < 400, "the press said %s", said);
                    return said.contains("deepcharter.pod.lining.covered_all");
                });
    }

    /** With nothing else open there is no ring to promise. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void aCoverThatLeavesNothingPromisesNoRing(GameTestHelper helper) {
        says(
                helper,
                35,
                "deepcharter.pod.lining.covered_all",
                1,
                scene -> scene.level.setBlock(scene.at(1, 0, 0), Blocks.LAVA.defaultBlockState(), STILL));
    }

    /** Lava is left in the way up: the pilot reads that it is there and what to do. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void aCoverUnderLavaInTheWayUpSaysToFlyPastIt(GameTestHelper helper) {
        says(helper, 36, "deepcharter.pod.lining.covered_below", 1, scene -> {
            scene.level.setBlock(scene.at(1, 0, 0), Blocks.LAVA.defaultBlockState(), STILL);
            BlockPos.betweenClosed(scene.at(-1, 3, -1), scene.at(0, 5, 0))
                    .forEach(cell -> scene.level.setBlock(cell, Blocks.LAVA.defaultBlockState(), STILL));
        });
    }

    /** So it does with a dry pocket left open: lava in the cell above comes before a ring. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void lavaInTheWayUpIsSaidBeforeTheRing(GameTestHelper helper) {
        says(helper, 38, "deepcharter.pod.lining.covered_below", 1, scene -> {
            scene.level.setBlock(scene.at(1, 0, 0), Blocks.LAVA.defaultBlockState(), STILL);
            scene.cut(-2, -2, 1, 1, 0, 0);
            BlockPos.betweenClosed(scene.at(-1, 3, -1), scene.at(0, 5, 0))
                    .forEach(cell -> scene.level.setBlock(cell, Blocks.LAVA.defaultBlockState(), STILL));
        });
    }

    /** In a pit with more lava farther along the tunnel, a cover ends on when to press again. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void aCoverInAPitSaysWhenToPressNext(GameTestHelper helper) {
        says(helper, 39, "deepcharter.pod.lining.lava_off", 1, scene -> {
            scene.cut(-8, 8, 1, 3, -1, 0);
            scene.level.setBlock(scene.at(1, 1, 0), Blocks.LAVA.defaultBlockState(), STILL);
            scene.level.setBlock(scene.at(4, 1, 0), Blocks.LAVA.defaultBlockState(), STILL);
        });
    }

    /** One press says {@code key} and lays {@code laid} bricks. */
    private static void says(GameTestHelper helper, int place, String key, int laid, Stage stage) {
        int[] presses = {1};
        run(helper, place, PodRegistry.POD, stage, scene -> {
            if (!scene.lined(presses) || scene.ticks < 10) {
                return false;
            }
            List<String> said = keys(scene.pilot.actionBarMessages());
            if (!said.contains(key)) {
                expect(helper, scene.ticks < 200, "the press said %s", said);
                return false;
            }
            int used = BRICKS - PodLining.of(scene.pod).bricks();
            expect(helper, used == laid, "the press laid %s bricks, not %s", used, laid);
            return true;
        });
    }

    private static List<String> keys(List<Component> lines) {
        return lines.stream()
                .map(Component::getContents)
                .filter(TranslatableContents.class::isInstance)
                .map(line -> ((TranslatableContents) line).getKey())
                .toList();
    }

    /**
     * Lava falls down the shaft and burns the hull, and a pocket in the wall is open: the pilot reads to fly up, not
     * to brick, for R holds none of it. The key still lays the pocket.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1500)
    public void underLavaInItsOwnShaftThePilotReadsToFlyUpAndTheKeyStillRings(GameTestHelper helper) {
        int[] burned = {0};
        run(
                helper,
                26,
                PodRegistry.POD,
                scene -> {
                    scene.cut(-1, 0, 0, 12, -1, 0);
                    scene.cut(1, 2, 1, 1, 0, 0);
                    scene.level.setBlock(scene.at(-1, 12, -1), Blocks.LAVA.defaultBlockState(), Block.UPDATE_ALL);
                },
                scene -> {
                    scene.pod.setHull(scene.pod.maxHull());
                    List<String> said = keys(scene.pilot.chatMessages()).stream()
                            .filter(key -> key.startsWith("deepcharter.layer.first_lava_burn"))
                            .toList();
                    expect(helper, scene.ticks < 1400, "said %s, pocket %s", said, scene.isBrick(scene.at(1, 1, 0)));
                    if (said.isEmpty()) {
                        return false;
                    }
                    expect(
                            helper,
                            said.equals(List.of("deepcharter.layer.first_lava_burn")),
                            "the pilot read %s",
                            said);
                    if (burned[0]++ == 0) {
                        PodLining.toggle(scene.pilot.player());
                    }
                    return scene.isBrick(scene.at(1, 1, 0));
                });
    }

    /** Over a roof they can brick the pilot reads the key, the crew that the pilot can, and without power neither. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 400)
    public void thePilotReadsTheKeyAndTheCrewThatThePilotCanBrickIt(GameTestHelper helper) {
        MockPlayer mate = MockPlayers.join(helper, "drowned-shaft-mate");
        run(
                helper,
                27,
                PodRegistry.BADGER,
                scene -> {
                    scene.cut(-6, 6, 0, 2, -2, 1);
                    mate.teleportTo(scene.level, scene.pod.position(), 0f, 0f);
                    expect(helper, mate.player().startRiding(scene.pod), "the mate could not board");
                    scene.level.setBlock(scene.at(0, 3, 0), Blocks.LAVA.defaultBlockState(), Block.UPDATE_ALL);
                    scene.pod.setStranded(true);
                    expect(
                            helper,
                            !PodLining.canCover(scene.pod, scene.pilot.player()),
                            "without power the key covers nothing");
                    scene.pod.setStranded(false);
                },
                scene -> {
                    List<String> pilot = keys(scene.pilot.chatMessages());
                    List<String> crew = keys(mate.chatMessages());
                    expect(helper, scene.ticks < 300, "the pilot read %s, the crew %s", pilot, crew);
                    boolean both = pilot.contains("deepcharter.layer.first_lava_burn_brick")
                            && crew.contains("deepcharter.layer.first_lava_burn_crew");
                    if (both) {
                        mate.leave();
                    }
                    return both;
                });
    }

    // ---- falling water ----

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aLadenMoleClimbsThroughFallingWater(GameTestHelper helper) {
        climbs(helper, 4, PodRegistry.POD);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aLadenProspectorClimbsThroughFallingWater(GameTestHelper helper) {
        climbs(helper, 5, PodRegistry.PROSPECTOR);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aLadenBadgerClimbsThroughFallingWater(GameTestHelper helper) {
        climbs(helper, 6, PodRegistry.BADGER);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aLadenHaulerClimbsThroughFallingWater(GameTestHelper helper) {
        climbs(helper, 7, PodRegistry.HAULER);
    }

    /** A tug lifts little of its own, so it is laden as a tow would load it. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aLadenTugClimbsThroughFallingWater(GameTestHelper helper) {
        climbs(helper, 8, PodRegistry.TUG);
    }

    /** At 98% of the load its gauge says it lifts, under water that falls the whole height of its shaft. */
    private static void climbs(GameTestHelper helper, int place, EntityType<PodEntity> type) {
        run(helper, place, type, DrownedShaftTest::fall, scene -> {
            if (scene.ticks == 1) {
                PodLining.modify(scene.pod, state -> LiningStocks.state(0, 0, 0, false, false));
                scene.pod.setCargoMass(0.98f * PodLoad.of(scene.pod).climbLimit());
            }
            scene.pod.setFuel(100f);
            scene.pilot.setInput(Inputs.JUMP);
            expect(
                    helper,
                    scene.ticks < 500,
                    "with %s it hangs %.2f blocks up after 25 s",
                    PodLoad.of(scene.pod),
                    scene.pod.getY() - FLOOR);
            return scene.pod.getY() > FLOOR + 6;
        });
    }

    /** Water falls through every cell of the pod's shaft, from a row of sources at its top. */
    private static void fall(Case scene) {
        int low = -(scene.pod.chassis().boreWidth() / 2);
        int high = low + scene.pod.chassis().boreWidth() - 1;
        BlockPos.betweenClosed(scene.at(low, 0, low), scene.at(high, TALL - 4, high))
                .forEach(cell -> scene.level.setBlock(cell, FALLING_WATER, STILL));
        BlockPos.betweenClosed(scene.at(low, TALL - 3, low), scene.at(high, TALL - 3, high))
                .forEach(cell -> scene.level.setBlock(cell, Blocks.WATER.defaultBlockState(), STILL));
    }

    /** An empty pod, one without power and a wreck are pushed down by falling water as they were. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void anEmptyPodIsPushedDownByFallingWater(GameTestHelper helper) {
        isPushed(helper, 9, scene -> scene.pilot.player().stopRiding());
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aStrandedPodIsPushedDownByFallingWater(GameTestHelper helper) {
        isPushed(helper, 11, scene -> scene.pod.setStranded(true));
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aWreckIsPushedDownByFallingWater(GameTestHelper helper) {
        isPushed(helper, 12, scene -> scene.pod.damageHull(scene.pod.maxHull()));
    }

    /** Let go in the middle of its shaft, it sinks faster than its weight alone takes it. */
    private static void isPushed(GameTestHelper helper, int place, Stage fault) {
        double[] byWeight = {0};
        run(helper, place, PodRegistry.POD, DrownedShaftTest::fall, scene -> {
            if (scene.ticks == 1) {
                fault.set(scene);
                scene.pod.setPos(scene.pod.getX(), FLOOR + 14, scene.pod.getZ());
                scene.pod.setDeltaMovement(Vec3.ZERO);
                return false;
            }
            PodTuning.Movement movement = PodTuning.DEFAULT.movement();
            byWeight[0] = movement.fall(byWeight[0], movement.gravity());
            if (scene.ticks < 10) {
                return false;
            }
            double sinks = scene.pod.getDeltaMovement().y;
            expect(
                    helper,
                    sinks < byWeight[0] - 0.05,
                    "it sinks at %.3f a tick, and by its weight alone at %.3f",
                    sinks,
                    byWeight[0]);
            return true;
        });
    }

    // ---- obsidian ----

    /** A slab with obsidian in it takes a drill as long as the layer's rock. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 2400)
    public void theDrillTakesObsidianAsTheLayersRock(GameTestHelper helper) {
        int[] rockTook = {0};
        run(
                helper,
                10,
                PodRegistry.POD,
                scene -> scene.level.setBlock(scene.at(0, -2, 0), Blocks.OBSIDIAN.defaultBlockState(), STILL),
                scene -> {
                    scene.pod.setFuel(100f);
                    scene.pilot.setInput(Inputs.SPRINT);
                    double down = FLOOR - scene.pod.getY();
                    if (rockTook[0] == 0) {
                        rockTook[0] = down > 0.9 ? scene.ticks : 0;
                        return false;
                    }
                    int took = scene.ticks - rockTook[0];
                    expect(
                            helper,
                            took <= rockTook[0] + 20,
                            "a slab with obsidian takes over %s ticks, one of rock %s",
                            took,
                            rockTook[0]);
                    if (down < 1.9) {
                        return false;
                    }
                    DeepCharter.LOGGER.info("[obsidian] {} ticks, rock {}", took, rockTook[0]);
                    return true;
                });
    }
}
