package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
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
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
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
                    scene.level.setBlock(scene.at(-1, 3, -1), Blocks.LAVA.defaultBlockState(), STILL);
                    ScannerPods.fit(scene.level.getServer(), scene.pilot.player(), scene.pod, ComponentTrack.LINER, 2);
                },
                scene -> {
                    // One slab on, the ring is due at once: the pod is in another column.
                    scene.pilot.setInput(scene.ticks < 60 ? facingEast(scene) : Input.EMPTY);
                    expect(
                            helper,
                            scene.ticks < LINING_TICKS - 100 || scene.isBrick(scene.at(-1, 3, -1)),
                            "the liner left the lava in the roof");
                    return scene.isBrick(scene.at(-1, 3, -1));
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

    /** An empty pod, and one without power, sink in falling water as they did: faster than in still water. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aPodWithNobodyAtTheRotorIsPushedAsBefore(GameTestHelper helper) {
        run(helper, 9, PodRegistry.POD, DrownedShaftTest::fall, scene -> {
            if (scene.ticks == 1) {
                expect(helper, !scene.pod.isPushedByFluid(), "the current pushes a crewed pod with power");
                scene.pod.setStranded(true);
                expect(helper, scene.pod.isPushedByFluid(), "the current does not push a crewed pod without power");
                scene.pod.setStranded(false);
                scene.pilot.player().stopRiding();
                expect(helper, scene.pod.isPushedByFluid(), "the current does not push an empty pod");
                return false;
            }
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
