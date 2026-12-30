package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.BRICKS;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.LINING_TICKS;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.STILL;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.lavaOverThePod;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.run;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.tunnel;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.tunnelOverAPit;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.DrownedShaft;
import io.github.pkeppeler.deepcharter.test.support.DrownedShaft.Stage;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * What a pilot in layer 4 reads of the lining key (#2792): why a press lays nothing, what a finished cover leaves, and
 * the first burn's line.
 */
public class DrownedShaftLinesTest {
    /** In a pit with lava farther down the tunnel, the pilot reads when to press, not that a lid would shut them in. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void inAPitUnderATunnelThePilotReadsWhenToPress(GameTestHelper helper) {
        says(helper, 33, "deepcharter.pod.lining.lava_off", 0, scene -> {
            tunnelOverAPit(scene);
            scene.level.setBlock(scene.at(3, 1, 0), Blocks.LAVA.defaultBlockState(), STILL);
        });
    }

    /** A pocket of lava over a tunnel as wide and tall as the bore is left, and the pilot reads that it is. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void lavaThatStandsInAWayUpIsNamed(GameTestHelper helper) {
        says(helper, 29, "deepcharter.pod.lining.shuts_you_in", 0, DrownedShaft::lavaOverThePod);
    }

    /** A dry tunnel, open at both ends, has nothing to line, and the pilot reads why. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void aDryTunnelSaysThatNoLavaGetsIn(GameTestHelper helper) {
        says(helper, 30, "deepcharter.pod.lining.no_lava", 0, DrownedShaft::tunnel);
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
                    boolean ran = scene.lavaInTunnel();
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
            lavaOverThePod(scene);
        });
    }

    /** So it does with a dry pocket left open: lava in the cell above comes before a ring. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void lavaInTheWayUpIsSaidBeforeTheRing(GameTestHelper helper) {
        says(helper, 38, "deepcharter.pod.lining.covered_below", 1, scene -> {
            scene.level.setBlock(scene.at(1, 0, 0), Blocks.LAVA.defaultBlockState(), STILL);
            scene.cut(-2, -2, 1, 1, 0, 0);
            lavaOverThePod(scene);
        });
    }

    /** In a pit with more lava farther along the tunnel, a cover ends on when to press again. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LINING_TICKS)
    public void aCoverInAPitSaysWhenToPressNext(GameTestHelper helper) {
        says(helper, 39, "deepcharter.pod.lining.lava_off", 1, scene -> {
            tunnelOverAPit(scene);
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
                31,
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
                32,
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
}
