package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.HullLosses;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.LogCapture;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Server GameTests for #1675: a wreck logs what drained its hull, with the last losses and their causes. */
public class HullLossesTest {
    private static final int FLOOR_Y = TestLayers.worldY(TestLayers.SURFACE, 1);
    private static final int FLOOR_RADIUS = 3;
    private static final AtomicInteger CHARTERS = new AtomicInteger();

    private static PodEntity podOverFloor(GameTestHelper helper, double height) {
        for (int x = 0; x <= 2 * FLOOR_RADIUS; x++) {
            for (int z = 0; z <= 2 * FLOOR_RADIUS; z++) {
                helper.setBlock(new BlockPos(x, FLOOR_Y, z), Blocks.STONE);
            }
        }
        PodEntity pod =
                helper.spawn(PodRegistry.POD, new Vec3(FLOOR_RADIUS + 0.5, FLOOR_Y + 1 + height, FLOOR_RADIUS + 0.5));
        // A founded charter of its own: an unowned pod, or one whose charter was never founded, is anyone's to restore
        // (PodComponents.mayAccess), and a neighbouring test's hangar console reaches 24 blocks (#1811's CI).
        UUID founder = UUID.randomUUID();
        if (Charters.found(helper.getLevel().getServer(), founder, "Hull Losses " + CHARTERS.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "founding the pod's charter should succeed");
        }
        PodComponents.register(
                pod,
                Charters.charterOfOrThrow(helper.getLevel().getServer(), founder)
                        .orElseThrow()
                        .id());
        return pod;
    }

    private static void clear(GameTestHelper helper, PodEntity pod) {
        pod.discard();
        for (int x = 0; x <= 2 * FLOOR_RADIUS; x++) {
            for (int z = 0; z <= 2 * FLOOR_RADIUS; z++) {
                // room-carver: clears the floor and any lava of the overworld test structure, not layer rock
                helper.setBlock(new BlockPos(x, FLOOR_Y, z), Blocks.AIR);
                helper.setBlock(new BlockPos(x, FLOOR_Y + 1, z), Blocks.AIR);
            }
        }
    }

    /** The one wreck line logged for {@code pod} since {@code log} started, or a failure. */
    private static String wreckLine(GameTestHelper helper, LogCapture log, PodEntity pod) {
        List<String> lines = log.infos();
        if (lines.size() != 1) {
            throw failure(helper, "one wreck line should name pod %s, got %s", pod.getUUID(), lines);
        }
        return lines.getFirst();
    }

    @GameTest(maxTicks = 100)
    public void aHardLandingWreckLogsTheLandingAsTheFinalCauseAfterTheEarlierLoss(GameTestHelper helper) {
        PodEntity pod = podOverFloor(helper, 12);
        LogCapture log = LogCapture.start(pod.getUUID().toString());
        HullLosses.take(pod, HullCause.CHARGE, 2f);
        pod.setHull(1f);
        helper.runAfterDelay(60, () -> {
            try {
                if (pod.hull() != 0f) {
                    throw failure(helper, "the landing should empty the hull, hull is %s", pod.hull());
                }
                String line = wreckLine(helper, log, pod);
                if (!line.contains("final cause hard landing")) {
                    throw failure(helper, "the wreck line should name the hard landing last: %s", line);
                }
                if (!line.contains("oldest first: charge blast 2.0; hard landing ")) {
                    throw failure(helper, "the wreck line should list the charge, then the landing: %s", line);
                }
                helper.succeed();
            } finally {
                clear(helper, pod);
            }
        });
    }

    @GameTest(maxTicks = 100)
    public void aLavaWreckLogsLavaAsTheFinalCause(GameTestHelper helper) {
        PodEntity pod = podOverFloor(helper, 0);
        LogCapture log = LogCapture.start(pod.getUUID().toString());
        pod.setHull(0.01f);
        helper.setBlock(new BlockPos(FLOOR_RADIUS, FLOOR_Y + 1, FLOOR_RADIUS), Blocks.LAVA);
        helper.runAfterDelay(10, () -> {
            try {
                if (pod.hull() != 0f) {
                    throw failure(helper, "the lava should empty the hull, hull is %s", pod.hull());
                }
                String line = wreckLine(helper, log, pod);
                if (!line.contains("final cause lava")) {
                    throw failure(helper, "the wreck line should name lava: %s", line);
                }
                if (!line.contains(" at ") || !line.contains("minecraft:overworld")) {
                    throw failure(helper, "the wreck line should say where the pod was: %s", line);
                }
                helper.succeed();
            } finally {
                clear(helper, pod);
            }
        });
    }

    @GameTest(maxTicks = 40)
    public void aRepairedPodZeroedDirectlyBlamesNoOldLoss(GameTestHelper helper) {
        PodEntity pod = podOverFloor(helper, 0);
        LogCapture log = LogCapture.start(pod.getUUID().toString());
        HullLosses.take(pod, HullCause.LAVA, 2f);
        pod.setHull(pod.maxHull());
        // The repair is seen on the pod's next tick; the hull is then zeroed by a path that is no loss.
        helper.runAfterDelay(2, () -> {
            try {
                pod.setHull(0f);
                String line = wreckLine(helper, log, pod);
                if (!line.contains("final cause unrecorded") || !line.endsWith("oldest first: none")) {
                    throw failure(helper, "a repaired pod zeroed directly should blame no old loss: %s", line);
                }
                helper.succeed();
            } finally {
                clear(helper, pod);
            }
        });
    }
}
