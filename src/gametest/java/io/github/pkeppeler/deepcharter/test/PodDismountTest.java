package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1683: where a rider stands after leaving its seat. A rider steps out on its own seat's side of
 * the pod (the Mole's pilot and the Prospector's pilot to the pod's left, the Prospector's navigator to its right),
 * onto the ground beside the pod: clear of the pod's box, never on its roof, and never off a ledge. Only where no side
 * has room, as in a bore, does it climb out on the roof.
 */
public class PodDismountTest {
    private static final double TOLERANCE = 1e-4;
    /**
     * The floor's top, in the test's coordinates: a stone floor at y 1, so the pod and the ground beside it are at y 2.
     */
    private static final int FLOOR_TOP = 2;

    private static final int FLOOR_SIZE = 9;
    private static final int MIDDLE = 4;

    @GameTest
    public void theMolesPilotStepsOutOnTheLeft(GameTestHelper helper) {
        stepsOut(helper, PodRegistry.POD, 0f, 0, 1);
    }

    @GameTest
    public void theProspectorsPilotStepsOutOnTheLeft(GameTestHelper helper) {
        stepsOut(helper, PodRegistry.PROSPECTOR, 0f, 0, 1);
    }

    @GameTest
    public void theProspectorsNavigatorStepsOutOnTheRight(GameTestHelper helper) {
        stepsOut(helper, PodRegistry.PROSPECTOR, 0f, 1, -1);
    }

    /** The pod faces east (+x): its left is north (-z), so the side turns with the pod. */
    @GameTest
    public void theSideTurnsWithThePod(GameTestHelper helper) {
        stepsOut(helper, PodRegistry.PROSPECTOR, -90f, 0, 1);
    }

    /**
     * A pod in a bore that its box fills has no room beside it: its rider climbs out on the roof, not into the rock.
     */
    @GameTest
    public void inABoreTheRiderClimbsOutOnTheRoof(GameTestHelper helper) {
        floor(helper);
        PodEntity pod = pod(helper, PodRegistry.POD, 0f);
        for (int y = FLOOR_TOP; y < FLOOR_TOP + 3; y++) {
            for (int x = MIDDLE - 2; x <= MIDDLE + 2; x++) {
                for (int z = MIDDLE - 2; z <= MIDDLE + 2; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!pod.getBoundingBox().intersects(new AABB(helper.absolutePos(pos)))) {
                        helper.setBlock(pos, Blocks.STONE);
                    }
                }
            }
        }
        MockPlayer rider = MockPlayers.join(helper, "BorePilot");
        try {
            expect(helper, rider.player().startRiding(pod), "the pilot boards the Mole");
            rider.player().stopRiding();
            ServerPlayer player = rider.player();
            expect(
                    helper,
                    player.getY() >= pod.getBoundingBox().maxY - TOLERANCE,
                    "in a bore the pilot should climb out on the roof, at y %s, the roof is at %s",
                    player.getY(),
                    pod.getBoundingBox().maxY);
            helper.succeed();
        } finally {
            rider.leave();
            pod.discard();
        }
    }

    /**
     * Seats {@code seat + 1} riders in a pod at {@code yaw} on a wide floor, lets the rider in seat {@code seat} off,
     * and checks that it stands on the floor beside the pod, on {@code side} of it (1 the pod's left, -1 its right).
     */
    private static void stepsOut(GameTestHelper helper, EntityType<PodEntity> type, float yaw, int seat, int side) {
        floor(helper);
        PodEntity pod = pod(helper, type, yaw);
        List<MockPlayer> riders = new ArrayList<>();
        try {
            for (int i = 0; i <= seat; i++) {
                MockPlayer rider = MockPlayers.join(helper, "Rider" + i);
                riders.add(rider);
                expect(
                        helper,
                        rider.player().startRiding(pod),
                        "rider %s boards the %s",
                        i,
                        pod.chassis().id());
            }
            ServerPlayer leaving = riders.get(seat).player();
            leaving.stopRiding();
            expect(helper, leaving.getVehicle() == null, "the rider in seat %s is off the pod", seat);
            expect(
                    helper,
                    !leaving.getBoundingBox().intersects(pod.getBoundingBox()),
                    "the rider in seat %s stands at %s, inside the %s's box %s",
                    seat,
                    leaving.position(),
                    pod.chassis().id(),
                    pod.getBoundingBox());
            double floor = helper.absoluteVec(new Vec3(0, FLOOR_TOP, 0)).y;
            expect(
                    helper,
                    Math.abs(leaving.getY() - floor) < TOLERANCE,
                    "the rider in seat %s should stand on the ground at y %s, not on the roof or below: at %s",
                    seat,
                    floor,
                    leaving.position());
            // The pod's left at heading yaw, as vanilla turns a passenger attachment.
            Vec3 left = new Vec3(1, 0, 0).yRot(-yaw * ((float) Math.PI / 180f));
            double across = leaving.position().subtract(pod.position()).dot(left);
            expect(
                    helper,
                    across * side > pod.getBbWidth() / 2,
                    "the rider in seat %s should step out on the pod's %s, it is %s across from the middle",
                    seat,
                    side > 0 ? "left" : "right",
                    across);
            helper.succeed();
        } finally {
            riders.forEach(MockPlayer::leave);
            pod.discard();
        }
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < FLOOR_SIZE; x++) {
            for (int z = 0; z < FLOOR_SIZE; z++) {
                helper.setBlock(new BlockPos(x, FLOOR_TOP - 1, z), Blocks.STONE);
            }
        }
    }

    private static PodEntity pod(GameTestHelper helper, EntityType<PodEntity> type, float yaw) {
        PodEntity pod = helper.spawn(type, MIDDLE, FLOOR_TOP, MIDDLE);
        pod.setYRot(yaw);
        pod.yRotO = yaw;
        return pod;
    }
}
