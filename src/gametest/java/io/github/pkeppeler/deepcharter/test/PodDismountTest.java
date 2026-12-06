package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1683: where a rider stands after leaving its seat. A rider steps out on its own seat's side of
 * the pod (the Mole's pilot and the Prospector's pilot to the pod's left, the Prospector's navigator to its right),
 * onto the ground beside the pod: clear of the pod's box, never on its roof, and never off a ledge. Only where no side
 * has room, as in a bore, does it climb out on the roof. Every chassis, the tug included, gets out through this one
 * path ({@code PodEntity.getDismountLocationForPassenger}), so the Mole and the Prospector stand for them all.
 */
public class PodDismountTest {
    /** The structure, 9 by 9, so the floor and the strips beside the pod stay symmetric about {@link #MIDDLE}. */
    private static final String STRUCTURE = "deepcharter-test:pod_dismount";

    private static final double TOLERANCE = 1e-4;
    /**
     * The floor's top, in the test's coordinates: a stone floor at y 1, so the pod and the ground beside it are at y 2.
     */
    private static final int FLOOR_TOP = 2;

    private static final int FLOOR_SIZE = 9;
    private static final int MIDDLE = 4;
    /**
     * Ground beside a Prospector at {@link #MIDDLE} facing south (+z), as {minX, minZ, maxX, maxZ}: its box spans 3.05
     * to 5.95 on both axes, so its left (+x), its right, behind it (-z) and ahead of it start a block clear of it.
     */
    private static final int[] LEFT = {6, 0, 8, 8};

    private static final int[] RIGHT = {0, 0, 2, 8};
    private static final int[] BEHIND = {0, 0, 8, 2};
    private static final int[] AHEAD = {0, 6, 8, 8};
    /** A Mole's own tunnel: two wide and three tall, as it bores. */
    private static final int TUNNEL_HEIGHT = 3;
    /** The structure's height: the tunnel's rock fills it to the top. */
    private static final int STRUCTURE_HEIGHT = 8;
    /** The first z of rock past the tunnel's dead end, in the test's coordinates. */
    private static final int TUNNEL_END = 7;
    /**
     * How long after getting out the pilot is checked, in ticks: past vanilla's first in-wall hit, which lands on the
     * rider's first tick in the rock, and short of the 40 after which it forgets its last damage.
     */
    private static final int HURT_WINDOW = 20;
    /** A tunnel test's limit: the hurt window and room to spare. */
    private static final int TUNNEL_TICKS = HURT_WINDOW + 20;

    @GameTest(structure = STRUCTURE)
    public void theMolesPilotStepsOutOnTheLeft(GameTestHelper helper) {
        stepsOut(helper, PodRegistry.POD, 0f, 0, 1);
    }

    @GameTest(structure = STRUCTURE)
    public void theProspectorsPilotStepsOutOnTheLeft(GameTestHelper helper) {
        stepsOut(helper, PodRegistry.PROSPECTOR, 0f, 0, 1);
    }

    @GameTest(structure = STRUCTURE)
    public void theProspectorsNavigatorStepsOutOnTheRight(GameTestHelper helper) {
        stepsOut(helper, PodRegistry.PROSPECTOR, 0f, 1, -1);
    }

    /** The pod faces east (+x): its left is north (-z), so the side turns with the pod. */
    @GameTest(structure = STRUCTURE)
    public void theSideTurnsWithThePod(GameTestHelper helper) {
        stepsOut(helper, PodRegistry.PROSPECTOR, -90f, 0, 1);
    }

    /** Lava on the pilot's side: the pilot steps out on the other side, not into it (#1766 review). */
    @GameTest(structure = STRUCTURE)
    public void lavaOnThePilotsSideSendsThePilotOutTheOtherSide(GameTestHelper helper) {
        stepsOut(helper, PodRegistry.PROSPECTOR, 0f, 0, -1, h -> fill(h, LEFT, FLOOR_TOP, Blocks.LAVA));
    }

    /** Fire on the pilot's side burns where it would stand: it steps out on the other side. */
    @GameTest(structure = STRUCTURE)
    public void fireOnThePilotsSideSendsThePilotOutTheOtherSide(GameTestHelper helper) {
        stepsOut(helper, PodRegistry.PROSPECTOR, 0f, 0, -1, h -> fill(h, LEFT, FLOOR_TOP, Blocks.FIRE));
    }

    /** A magma floor on the pilot's side burns its feet: it steps out on the other side. */
    @GameTest(structure = STRUCTURE)
    public void magmaUnderThePilotsSideSendsThePilotOutTheOtherSide(GameTestHelper helper) {
        stepsOut(helper, PodRegistry.PROSPECTOR, 0f, 0, -1, h -> fill(h, LEFT, FLOOR_TOP - 1, Blocks.MAGMA_BLOCK));
    }

    /** Lava on both sides, behind and ahead: no safe ground, so the rider climbs out on the roof. */
    @GameTest(structure = STRUCTURE)
    public void lavaAllRoundSendsTheRiderOutOnTheRoof(GameTestHelper helper) {
        floor(helper);
        for (int[] area : List.of(LEFT, RIGHT, BEHIND, AHEAD)) {
            fill(helper, area, FLOOR_TOP, Blocks.LAVA);
        }
        PodEntity pod = pod(helper, PodRegistry.PROSPECTOR, 0f);
        MockPlayer rider = MockPlayers.join(helper, "LavaPilot");
        try {
            expect(helper, rider.player().startRiding(pod), "the pilot boards the Prospector");
            rider.player().stopRiding();
            expect(
                    helper,
                    rider.player().getY() >= pod.getBoundingBox().maxY - TOLERANCE,
                    "with lava all round the pilot should climb out on the roof, at %s; the roof is at %s",
                    rider.player().position(),
                    pod.getBoundingBox().maxY);
            helper.succeed();
        } finally {
            rider.leave();
            pod.discard();
        }
    }

    /**
     * A pod in a bore that its box fills has no room beside it: its rider climbs out on the roof, not into the rock.
     */
    @GameTest(structure = STRUCTURE)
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
     * #1973: a Mole that drilled into its own two-wide, three-tall tunnel and faces the dead end. No side has room, so
     * the rider steps out behind it, into the tunnel it came down, onto the floor and unhurt.
     */
    @GameTest(structure = STRUCTURE, maxTicks = TUNNEL_TICKS)
    public void inItsOwnTunnelFacingTheEndTheRiderStepsOutBehind(GameTestHelper helper) {
        outOfItsOwnTunnel(helper, 0f, Direction.NORTH);
    }

    /**
     * #1973: the same Mole turned round to drive home, so the dead end is behind it. The rider steps out ahead, into
     * the tunnel, not onto the roof, where a three-tall tunnel puts its head in the rock.
     */
    @GameTest(structure = STRUCTURE, maxTicks = TUNNEL_TICKS)
    public void inItsOwnTunnelFacingOutTheRiderStepsOutAhead(GameTestHelper helper) {
        outOfItsOwnTunnel(helper, 180f, Direction.NORTH);
    }

    /**
     * #1973: the Mole caught part way round, facing out at a slant. Its box does not turn, so the rider still finds the
     * tunnel straight out from the box's face, though the pod's own ahead points into the wall.
     */
    @GameTest(structure = STRUCTURE, maxTicks = TUNNEL_TICKS)
    public void inItsOwnTunnelHalfTurnedTheRiderStillStepsOutIntoTheTunnel(GameTestHelper helper) {
        outOfItsOwnTunnel(helper, 150f, Direction.NORTH);
    }

    /**
     * #1973: the half-turned Mole in a tunnel that runs west, the last of the box's faces tried, mirrored across the
     * diagonal from {@link #inItsOwnTunnelHalfTurnedTheRiderStillStepsOutIntoTheTunnel}. Every way before it is rock.
     */
    @GameTest(structure = STRUCTURE, maxTicks = TUNNEL_TICKS)
    public void inATunnelRunningWestHalfTurnedTheRiderStepsOutWest(GameTestHelper helper) {
        outOfItsOwnTunnel(helper, 120f, Direction.WEST);
    }

    /**
     * Carves a two-wide, three-tall tunnel running {@code open} (north or west) from a dead end {@link #TUNNEL_END}
     * blocks in, puts a Mole at its end facing {@code yaw}, lets its pilot off and checks, {@link #HURT_WINDOW} ticks
     * later, that the pilot stands on the tunnel's floor clear of the rock and the pod, {@code open} of the pod in the
     * tunnel, and took no damage. The rock runs up to the structure's top, so a pilot put on the roof has its eyes in
     * the rock.
     */
    private static void outOfItsOwnTunnel(GameTestHelper helper, float yaw, Direction open) {
        // A west tunnel is the north one with x and z swapped.
        boolean west = open == Direction.WEST;
        floor(helper);
        for (int y = FLOOR_TOP; y < STRUCTURE_HEIGHT; y++) {
            for (int x = 0; x < FLOOR_SIZE; x++) {
                for (int z = 0; z < FLOOR_SIZE; z++) {
                    int across = west ? z : x;
                    int along = west ? x : z;
                    boolean tunnel = y < FLOOR_TOP + TUNNEL_HEIGHT
                            && (across == MIDDLE || across == MIDDLE + 1)
                            && along < TUNNEL_END;
                    helper.setBlock(new BlockPos(x, y, z), tunnel ? Blocks.AIR : Blocks.STONE);
                }
            }
        }
        // On the line between the tunnel's two columns, so the 1.9-wide box clears both walls.
        double middle = MIDDLE + 1;
        double nearEnd = TUNNEL_END - 1.5;
        PodEntity pod = helper.spawn(
                PodRegistry.POD, west ? new Vec3(nearEnd, FLOOR_TOP, middle) : new Vec3(middle, FLOOR_TOP, nearEnd));
        pod.setYRot(yaw);
        pod.yRotO = yaw;
        MockPlayer rider = MockPlayers.join(helper, "TunnelPilot");
        ServerPlayer player = rider.player();
        // A creative or spectator rider takes no in-wall damage, which would hide the roof's cost.
        player.setGameMode(GameType.SURVIVAL);
        expect(helper, player.startRiding(pod), "the pilot boards the Mole");
        float health = player.getHealth();
        player.stopRiding();
        helper.runAfterDelay(HURT_WINDOW, () -> {
            try {
                expect(helper, player.getVehicle() == null, "the pilot is off the Mole");
                expect(
                        helper,
                        player.getLastDamageSource() == null && player.getHealth() >= health,
                        "the pilot should take no damage getting out, took %s (health %s, was %s) at %s",
                        player.getLastDamageSource(),
                        player.getHealth(),
                        health,
                        player.position());
                double floorY = helper.absoluteVec(new Vec3(0, FLOOR_TOP, 0)).y;
                expect(
                        helper,
                        Math.abs(player.getY() - floorY) < TOLERANCE,
                        "the pilot should stand on the tunnel's floor at y %s, not on the roof: at %s",
                        floorY,
                        player.position());
                expect(
                        helper,
                        !player.isInWall() && helper.getLevel().noCollision(player, player.getBoundingBox()),
                        "the pilot stands in the rock at %s",
                        player.position());
                expect(
                        helper,
                        !player.getBoundingBox().intersects(pod.getBoundingBox()),
                        "the pilot stands at %s, inside the Mole's box %s",
                        player.position(),
                        pod.getBoundingBox());
                double out = player.position().subtract(pod.position()).dot(Vec3.atLowerCornerOf(open.getUnitVec3i()));
                expect(
                        helper,
                        out > pod.getBbWidth() / 2,
                        "the pilot should step out into the tunnel %s of the Mole, it is %s %s of its middle",
                        open,
                        out,
                        open);
                helper.succeed();
            } finally {
                rider.leave();
                pod.discard();
            }
        });
    }

    /**
     * Seats {@code seat + 1} riders in a pod at {@code yaw} on a wide floor, lets the rider in seat {@code seat} off,
     * and checks that it stands on the floor beside the pod, on {@code side} of it (1 the pod's left, -1 its right).
     */
    private static void stepsOut(GameTestHelper helper, EntityType<PodEntity> type, float yaw, int seat, int side) {
        stepsOut(helper, type, yaw, seat, side, h -> {});
    }

    /** {@link #stepsOut(GameTestHelper, EntityType, float, int, int)} with {@code hazards} laid on the floor first. */
    private static void stepsOut(
            GameTestHelper helper,
            EntityType<PodEntity> type,
            float yaw,
            int seat,
            int side,
            Consumer<GameTestHelper> hazards) {
        floor(helper);
        hazards.accept(helper);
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

    /** Sets every cell of {@code area} ({minX, minZ, maxX, maxZ}, inclusive) at height {@code y} to {@code block}. */
    private static void fill(GameTestHelper helper, int[] area, int y, Block block) {
        for (int x = area[0]; x <= area[2]; x++) {
            for (int z = area[1]; z <= area[3]; z++) {
                helper.setBlock(new BlockPos(x, y, z), block);
            }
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
