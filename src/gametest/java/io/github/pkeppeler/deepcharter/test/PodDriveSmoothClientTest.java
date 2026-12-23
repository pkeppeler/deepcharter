package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.PodDrives.SETTLE_TOLERANCE;
import static io.github.pkeppeler.deepcharter.test.support.PodDrives.STEP_MARGIN;
import static io.github.pkeppeler.deepcharter.test.support.PodDrives.onClient;

import io.github.pkeppeler.deepcharter.pod.PodGlideTuning;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.PodDrives;
import io.github.pkeppeler.deepcharter.test.support.PodDrives.Rig;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #961: a pod drives as smoothly on a client as a boat. The drives over flat ground, up a climb and
 * into a wall, under a jittery network, are {@link PodDriveSmoothDrivesClientTest}'s (a class of their own, so neither
 * outruns a CI shard, #1574).
 *
 * <p>This class covers a push of a standing pod (ADR 0082): it is eased over, with no cliff in the pace. The teleports,
 * the coast at a thin wall and the pin are {@link PodDriveSnapClientTest}'s. The late-server drives are {@link
 * PodDriveLateClientTest}'s and {@link PodDriveLateSprintClientTest}'s.
 */
public class PodDriveSmoothClientTest extends PodDriveSmoothCases implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(PodDriveSmoothClientTest.class);

    /**
     * Blocks a pod is pushed away from where the client draws it, on either side of the catch-up's old cliff at 2, and
     * past the snap gap.
     */
    private static final double[] PUSH_GAPS = {1.0, 2.0, 2.01, 5.0, 15.0, 20.0};

    /**
     * The push whose arrival time is floored: the catch-up's {@code gap / catchUpTicks} term is what gets a
     * gap this big home.
     */
    private static final double FLOOR_GAP = 15.0;

    /**
     * Client ticks the push of {@link #FLOOR_GAP} blocks has to arrive in. Measured 31; without the {@code gap /
     * catchUpTicks} term the pace is 0.27 a tick and it takes 57.
     */
    private static final int FLOOR_TICKS = 40;

    /** Two gaps this close in size draw pushes whose steps differ by no more than this: the catch-up has no cliff. */
    private static final double CLIFF_TOLERANCE = 0.02;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            PodMovementClientTest.moveToOpenGround(context, two);
            Rig rig = PodDrives.rig(context, two, PodMovementClientTest.mountBoth(two));
            context.waitTicks(10);

            expectPushesEase(context, rig);
        }
    }

    /**
     * A pod that stands where it is drawn and is moved {@code gap} blocks (a push, a tow, a teleport) is eased over to
     * its new place at no more than a share of the gap a tick, and the pace is continuous in the gap: no jump at the
     * old cliff of 2 blocks. Beyond {@code snapGap} it glides over in a few ticks, as it always did.
     */
    private static void expectPushesEase(ClientGameTestContext context, Rig rig) {
        double stock = PodTuning.DEFAULT.movement().horizontalSpeed();
        PodGlideTuning tuning = PodGlideTuning.DEFAULT;
        double[] longest = new double[PUSH_GAPS.length];
        for (int i = 0; i < PUSH_GAPS.length; i++) {
            double gap = PUSH_GAPS[i];
            String what = "a pod pushed " + gap + " blocks";
            returnToStart(context, rig);
            Vec3 to = rig.ownStart().add(0, 0, gap);
            rig.two().server().runOnServer(server -> PodDrives.put(server.overworld(), rig.ownPodId(), to));
            awaitMoveTaken(context, rig, rig.ownStart(), to, what);
            // The pod stood still on its start until the move came, so the first drawn step is measured from there.
            Vec3 last = rig.ownStart();
            Vec3 afterSnap = rig.ownStart();
            int arrivedAt = -1;
            for (int tick = 0; tick <= PUSH_TICKS; tick++) {
                if (tick > 0) {
                    context.waitTick();
                }
                Vec3 now = onClient(context, rig.ownPodId());
                longest[i] = Math.max(longest[i], now.distanceTo(last));
                last = now;
                if (arrivedAt < 0 && now.distanceTo(to) <= SETTLE_TOLERANCE) {
                    arrivedAt = tick;
                }
                if (tick == SNAP_TICKS) {
                    afterSnap = now;
                }
            }
            LOGGER.info(
                    "PodDriveSmoothClientTest: {}: arrived {} ticks after the client took the move, longest tick {}, {} blocks short after {} ticks, {} after {}",
                    what,
                    arrivedAt,
                    longest[i],
                    afterSnap.distanceTo(to),
                    SNAP_TICKS,
                    last.distanceTo(to),
                    PUSH_TICKS);
            if (gap > tuning.snapGap()) {
                require(
                        afterSnap.distanceTo(to) <= SETTLE_TOLERANCE,
                        what + " should glide over within " + SNAP_TICKS
                                + " ticks of the client taking the move, but was " + afterSnap.distanceTo(to)
                                + " short");
            } else {
                double bound = Math.max(STEP_MARGIN * stock, gap / tuning.catchUpTicks() + CLIFF_TOLERANCE);
                require(longest[i] <= bound, what + " drew " + longest[i] + " blocks in a tick, over " + bound);
            }
            require(
                    last.distanceTo(to) <= SETTLE_TOLERANCE,
                    what + " is " + last.distanceTo(to) + " blocks short of its place after " + PUSH_TICKS + " ticks");
            if (gap == FLOOR_GAP) {
                require(
                        arrivedAt >= 0 && arrivedAt <= FLOOR_TICKS,
                        what + " arrived " + arrivedAt + " ticks after the client took the move, over " + FLOOR_TICKS
                                + ": the catch-up is too slow for a big gap");
            }
        }
        double justUnder = longest[1];
        double justOver = longest[2];
        require(
                Math.abs(justOver - justUnder) <= CLIFF_TOLERANCE,
                "a push of 2.01 blocks drew " + justOver + " blocks in a tick and one of 2.0 drew " + justUnder
                        + ": the catch-up has a cliff");
    }
}
