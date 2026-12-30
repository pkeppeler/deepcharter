package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.BRICKS;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.FLOOR;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.LINING_TICKS;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.ROCK;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.STILL;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.TALL;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.Z;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.run;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.tunnel;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.tunnelOverAPit;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLiner;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.DrownedShaft.Case;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * What a lining lays and what it leaves open in layer 4 (#2792): lava in a tunnel's roof, the tunnel the pod came by,
 * the way up from a pit under one, a drift its shaft passes, and its own shaft.
 */
public class DrownedShaftTest {
    private static final int PIT_TICKS = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS + 200;
    private static final int LAVA_RUNS = 300;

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
                    expect(helper, !scene.lavaInTunnel(), "lava ran into a lined tunnel");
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
                    int walled = scene.tunnelBricks();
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
                4,
                PodRegistry.POD,
                scene -> {
                    tunnel(scene);
                    scene.level.setBlock(scene.at(1, 0, 0), Blocks.LAVA.defaultBlockState(), STILL);
                },
                scene -> {
                    if (!scene.lined(presses)) {
                        return false;
                    }
                    int walled = scene.tunnelBricks();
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
                5,
                PodRegistry.POD,
                scene -> {
                    tunnel(scene);
                    scene.level.setBlock(scene.at(1, 0, 0), Blocks.LAVA.defaultBlockState(), STILL);
                    PodLining.modify(scene.pod, state -> LiningStocks.state(0, 1, 0, false, false));
                    linerIsDue(scene);
                },
                scene -> {
                    if (first[0] < 0) {
                        int laid = scene.tunnelBricks();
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
                    int walled = scene.tunnelBricks();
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

    @GameTest(maxTicks = PIT_TICKS)
    public void aMoleARowUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 6, PodRegistry.POD, 1, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aMoleTwoRowsUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 7, PodRegistry.POD, 2, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aProspectorARowUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 8, PodRegistry.PROSPECTOR, 1, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aProspectorTwoRowsUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 9, PodRegistry.PROSPECTOR, 2, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aBadgerARowUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 10, PodRegistry.BADGER, 1, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aBadgerTwoRowsUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 11, PodRegistry.BADGER, 2, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aHaulerARowUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 12, PodRegistry.HAULER, 1, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aHaulerThreeRowsUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 13, PodRegistry.HAULER, 3, false);
    }

    /** Its ring falls due three slabs down, where its roof row is the top one of the tunnel. */
    @GameTest(maxTicks = PIT_TICKS)
    public void aHaulersLinerThreeRowsUnderItsTunnelKeepsItsWayUp(GameTestHelper helper) {
        pit(helper, 14, PodRegistry.HAULER, 3, true);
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
                    int low = scene.low();
                    int high = scene.high();
                    int height = scene.pod.chassis().boreHeight();
                    scene.cut(low, high, 0, deep + height - 1, low, high);
                    scene.cut(low, ROCK - 2, deep, deep + height - 1, low, high);
                    scene.level.setBlock(scene.at(low - 1, height, low), Blocks.LAVA.defaultBlockState(), STILL);
                    if (liner) {
                        linerIsDue(scene);
                    }
                },
                scene -> {
                    int low = scene.low();
                    int high = scene.high();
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
        run(helper, 15, PodRegistry.POD, scene -> tunnelOverAPit(scene), scene -> {
            if (!scene.lined(presses)) {
                return false;
            }
            int walled = scene.bricksIn(scene.at(-8, 1, -1), scene.at(8, 3, 0));
            expect(helper, walled == 0, "%s bricks wall the tunnel up", walled);
            return true;
        });
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aMolesLinerShutsADriftItsShaftPasses(GameTestHelper helper) {
        drift(helper, 16, PodRegistry.POD, true);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void theLiningKeyShutsADriftTheShaftPasses(GameTestHelper helper) {
        drift(helper, 17, PodRegistry.POD, false);
    }

    @GameTest(maxTicks = PIT_TICKS)
    public void aBadgersLinerShutsADriftItsShaftPasses(GameTestHelper helper) {
        drift(helper, 18, PodRegistry.BADGER, true);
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
                    int low = scene.low();
                    int high = scene.high();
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
                    int mouth = scene.high() + 1;
                    expect(helper, scene.isBrick(scene.at(mouth, 1, 0)), "lava runs in by the drift's open mouth");
                    return true;
                });
    }

    /** In that pit the key does cover lava right beside the pod, and the first burn's line may say so. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void inAPitTheKeyCoversLavaBesideThePod(GameTestHelper helper) {
        int[] presses = {1};
        run(
                helper,
                19,
                PodRegistry.POD,
                scene -> {
                    tunnelOverAPit(scene);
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
}
