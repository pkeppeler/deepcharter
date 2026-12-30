package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.pod.BoneRole;
import io.github.pkeppeler.deepcharter.client.pod.GeoMeasure;
import io.github.pkeppeler.deepcharter.client.pod.GeoModel;
import io.github.pkeppeler.deepcharter.client.pod.PodGeoRenderer;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.PodLoads;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest for #382, #400, #1683 and #1684: each rider sits upright inside the cab. It pins the seat offsets of
 * each chassis to literal values (the Prospector has two, side by side), holds each to the {@code seat_*} bone of the
 * chassis model, seats real riders in each pod and holds them against the cab of the pod's own model: a rider's feet
 * are not below the pod's floor, its head is inside the cab's window band, its head and body touch no cube of the model
 * (so no hull cuts through a rider), the camera at its eye keeps clear of every cube (so no pitch looks from inside a
 * hull face), and it looks ahead through a pane at the cutter.
 */
public class PodSeatsClientTest implements FabricClientGameTest {
    private static final double TOLERANCE = 1e-6;
    private static final double PIXELS_PER_BLOCK = 16;
    /**
     * How near a cube may come to the eye, in blocks. The camera's near plane is 0.05 away, and its corner, at the widest field of view
     * the game offers (110 degrees) on a 21:9 window, is 0.19 from the eye, so a cube outside 0.2 never shows an inside face.
     */
    private static final double NEAR_CLEARANCE = 0.2;
    /** The player's head, in blocks: the head cube of the model spans these heights above the feet, and is 7.5 pixels wide and deep. */
    private static final double HEAD_BOTTOM = 1.406;

    private static final double HEAD_TOP = 1.875;
    private static final double HEAD_HALF_WIDTH = 3.75;
    /**
     * The player's body, in blocks above the feet (the hips to the shoulders), and its half width and half depth in
     * pixels, facing ahead as a rider sits to drive. The legs are not held: they run forward from the hips, on the
     * cab's floor and under the dash.
     */
    private static final double BODY_BOTTOM = 0.703;

    private static final double BODY_HALF_WIDTH = 3.75;
    private static final double BODY_HALF_DEPTH = 1.875;
    /**
     * How far a rider hangs below its seat: the player's vehicle attachment, in blocks. A seat bone's pivot is the
     * rider's feet.
     */
    private static final double HANG = 0.6;
    /** A pane is a sheet: a cube no thicker than this and at least {@link #PANE_MIN_SIDE} across the other two ways. */
    private static final double PANE_THICKNESS = 1;

    private static final double PANE_MIN_SIDE = 8;

    /**
     * The seats of each chassis, pilot first, in blocks from the pod's feet with +z the way the pod faces: the bottom
     * of the seat. A literal, so a change to a seat is a change to this test. Every seat is 0.6 above the rider's feet,
     * which is how far a rider hangs below its seat, and the feet are 2.5 pixels up, so the hips rest on the cab's
     * floor. The Mole's pilot sits 9 pixels back of its middle; the Prospector's two sit 10 back, the pilot 7.5 pixels
     * to the left and the navigator 7.5 to the right; the Badger's three sit 14 back, the pilot 16 to the left, the
     * navigator 16 to the right and the operator between them; the Hauler's three sit
     * 8 back, as far apart as the Badger's; the Crawler's four sit in two rows, the
     * first 5 back, 8.5 to each side and 2 pixels higher than in another pod, the second 20 back, 21 to each side and
     * 6 higher again.
     */
    private static final Map<Chassis, List<Vec3>> SEATS = Map.of(
            Chassis.MOLE, List.of(new Vec3(0, 0.75625, -0.5625)),
            Chassis.PROSPECTOR, List.of(new Vec3(0.46875, 0.75625, -0.625), new Vec3(-0.46875, 0.75625, -0.625)),
            Chassis.BADGER,
                    List.of(new Vec3(1, 0.75625, -0.875), new Vec3(-1, 0.75625, -0.875), new Vec3(0, 0.75625, -0.875)),
            Chassis.HAULER,
                    List.of(new Vec3(1, 0.75625, -0.5), new Vec3(-1, 0.75625, -0.5), new Vec3(0, 0.75625, -0.5)),
            Chassis.CRAWLER,
                    List.of(
                            new Vec3(0.53125, 0.88125, -0.3125),
                            new Vec3(-0.53125, 0.88125, -0.3125),
                            new Vec3(1.3125, 1.25625, -1.25),
                            new Vec3(-1.3125, 1.25625, -1.25)),
            Chassis.TUG, List.of(new Vec3(0, 0.75625, -0.375)));

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            for (Chassis chassis : Chassis.drawn()) {
                seatAndCheck(context, singleplayer, chassis);
            }
        }
    }

    private static void seatAndCheck(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Chassis chassis) {
        List<Vec3> seats = Objects.requireNonNull(SEATS.get(chassis), () -> "no pinned seats for " + chassis.id());
        require(
                seats.size() == chassis.seats(),
                chassis.id() + " should have " + chassis.seats() + " pinned seats, has " + seats);
        require(
                chassis != Chassis.PROSPECTOR
                        || (seats.get(0).z == seats.get(1).z
                                && seats.get(0).x == -seats.get(1).x
                                && seats.get(0).x > 0),
                "the Prospector's pilot sits on the left and its navigator beside it on the right: " + seats);

        int[] pod = {0};
        MockPlayer[] crew = {null, null, null};
        singleplayer.getServer().runOnServer(server -> pod[0] = board(server, chassis, crew));
        ClientWait.until(
                context,
                "the " + chassis.id() + " with " + chassis.seats() + " riders on the client",
                client -> ClientLight.clientLevel(client).getEntity(pod[0]) instanceof PodEntity shown
                        && shown.getPassengers().size() == chassis.seats()
                        && ClientSession.player(client).getVehicle() == shown,
                client -> ClientLight.clientLevel(client).getEntity(pod[0]) instanceof PodEntity shown
                        ? shown.getPassengers().size() + " riders"
                        : "no pod");
        // A rider is drawn where the pod places it, which the client does a tick or two after the passenger list syncs.
        ClientWait.until(
                context,
                "every rider of the " + chassis.id() + " in its seat",
                client -> ClientLight.clientLevel(client).getEntity(pod[0]) instanceof PodEntity shown && seated(shown),
                client -> ClientLight.clientLevel(client).getEntity(pod[0]) instanceof PodEntity shown
                        ? riders(shown)
                        : "no pod");
        context.runOnClient(client ->
                check(client, TestEntities.require(ClientLight.clientLevel(client), pod[0], PodEntity.class), seats));

        singleplayer.getServer().runOnServer(server -> {
            server.getPlayerList().getPlayers().getFirst().stopRiding();
            for (MockPlayer mate : crew) {
                if (mate != null) {
                    mate.player().stopRiding();
                    mate.leave();
                }
            }
            TestEntities.require(server.overworld(), pod[0]).discard();
        });
        ClientWait.until(
                context,
                "the " + chassis.id() + " gone",
                client -> ClientLight.clientLevel(client).getEntity(pod[0]) == null
                        && ClientSession.player(client).getVehicle() == null);
    }

    /**
     * A pod of {@code chassis} facing +z beside the player, with the player aboard and, for each seat after the first,
     * a mock player, kept in {@code crew}: the pod's id.
     */
    private static int board(MinecraftServer server, Chassis chassis, MockPlayer[] crew) {
        ServerLevel level = server.overworld();
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        PodEntity pod = TestEntities.create(PodRegistry.typeOf(chassis), level);
        pod.setPos(player.position());
        pod.setYRot(0f);
        level.addFreshEntity(pod);
        require(player.startRiding(pod), "the player could not board the " + chassis.id());
        String[] names = {"Navigator", "Operator", "Fitter"};
        for (int seat = 1; seat < chassis.seats(); seat++) {
            MockPlayer mate = MockPlayers.join(server, names[seat - 1], level, pod.position());
            crew[seat - 1] = mate;
            require(mate.player().startRiding(pod), "the " + names[seat - 1] + " could not board the " + chassis.id());
        }
        return pod.getId();
    }

    /** True when every rider's position is the one the pod gives it, which is where {@link #check} reads it. */
    private static boolean seated(PodEntity pod) {
        return pod.getPassengers().stream()
                .allMatch(rider -> rider.position().distanceTo(placed(pod, rider)) < TOLERANCE);
    }

    /** Where the pod puts {@code rider}: its seat less the rider's own attachment to a vehicle. */
    private static Vec3 placed(PodEntity pod, Entity rider) {
        return pod.getPassengerRidingPosition(rider).subtract(rider.getVehicleAttachmentPoint(pod));
    }

    private static String riders(PodEntity pod) {
        return pod.getPassengers().stream()
                .map(rider -> rider.position() + " for " + placed(pod, rider))
                .toList()
                .toString();
    }

    private static void check(Minecraft client, PodEntity pod, List<Vec3> seats) {
        Chassis chassis = pod.chassis();
        // The engine seats each rider at the offset: the entity type's passenger attachments are the pinned seats.
        for (int i = 0; i < seats.size(); i++) {
            Vec3 attachment = pod.getType().getDimensions().attachments().getClamped(EntityAttachment.PASSENGER, i, 0f);
            require(
                    attachment.distanceTo(seats.get(i)) < TOLERANCE,
                    chassis.id() + "'s passenger attachment " + i + " is " + attachment + ", not the pinned seat "
                            + seats.get(i));
            Entity rider = pod.getPassengers().get(i);
            Vec3 seated = pod.getPassengerRidingPosition(rider).subtract(pod.position());
            require(
                    seated.distanceTo(seats.get(i)) < TOLERANCE,
                    chassis.id() + "'s rider " + i + " sits at " + seated + ", not the pinned seat " + seats.get(i));
        }
        PodGeoRenderer renderer =
                (PodGeoRenderer) client.getEntityRenderDispatcher().getRenderer(pod);
        GeoModel geo = PodLoads.of(client, renderer, pod).geo();
        List<GeoModel.RestCube> cab = GeoMeasure.restCubes(
                geo, bone -> !GeoMeasure.inCutter(geo, bone, null) && bone.role() != BoneRole.DRILL_MOUNT);
        double[] windows = geo.restBounds(bone -> bone.name().equals("canopy"));
        // The seats follow the model, so a new chassis or skin cannot move its cab away from them.
        List<GeoModel.Bone> seatBones = geo.bones().stream()
                .filter(bone -> bone.name().startsWith("seat_"))
                .toList();
        require(
                seatBones.size() == seats.size(),
                chassis.id() + "'s model has the seat bones "
                        + seatBones.stream().map(GeoModel.Bone::name).toList() + ", one per seat is " + seats.size());
        for (int i = 0; i < seats.size(); i++) {
            Vec3 pivot = seatBones.get(i).pivot();
            Vec3 fromBone = new Vec3(pivot.x, pivot.y, -pivot.z)
                    .scale(1 / PIXELS_PER_BLOCK)
                    .add(0, HANG, 0);
            require(
                    fromBone.distanceTo(seats.get(i)) < TOLERANCE,
                    chassis.id() + "'s seat " + i + " is " + seats.get(i) + ", but its bone "
                            + seatBones.get(i).name() + " at " + pivot + " puts it at " + fromBone);
        }
        for (int i = 0; i < seats.size(); i++) {
            Entity rider = pod.getPassengers().get(i);
            String who = chassis.id() + "'s " + PodSeat.values()[i];
            // The rider stands on the pod's floor: its feet are not below the pod's.
            require(
                    rider.position().y >= pod.position().y - TOLERANCE,
                    who + "'s feet, at y " + rider.position().y + ", are below the pod's feet, at y "
                            + pod.position().y);
            Vec3 eye = model(pod, rider.getEyePosition());
            double[] head = box(
                    model(pod, rider.position().add(0, HEAD_BOTTOM, 0)),
                    model(pod, rider.position().add(0, HEAD_TOP, 0)),
                    HEAD_HALF_WIDTH);
            // The head is in the window band, so the pilot shows through the windows and not over the roof. The tug's
            // tub is open (#1627): its pilot's head rises over the windscreen, as a rider's does in a boat.
            require(
                    chassis.isTug() || (head[1] >= windows[1] && head[4] <= windows[4]),
                    who + "'s head spans y " + head[1] + " to " + head[4] + ", not inside the window band " + windows[1]
                            + " to " + windows[4]);
            Vec3 hips = model(pod, rider.position().add(0, BODY_BOTTOM, 0));
            Vec3 shoulders = model(pod, rider.position().add(0, HEAD_BOTTOM, 0));
            double[] body = {
                hips.x - BODY_HALF_WIDTH,
                hips.y,
                hips.z - BODY_HALF_DEPTH,
                shoulders.x + BODY_HALF_WIDTH,
                shoulders.y,
                shoulders.z + BODY_HALF_DEPTH
            };
            for (GeoModel.RestCube cube : cab) {
                require(
                        !overlap(head, cube.box(), 0),
                        who + "'s head, " + show(head) + ", is inside a cube of the bone "
                                + cube.bone().name() + ": " + show(cube.box()));
                require(
                        !overlap(body, cube.box(), 0),
                        who + "'s body, " + show(body) + ", is inside a cube of the bone "
                                + cube.bone().name() + ": " + show(cube.box()));
                // The camera sits at the eye, and a pitch does not move it: so a cube clear of the eye by the near
                // plane's reach is never seen from inside.
                double[] near = {eye.x, eye.y, eye.z, eye.x, eye.y, eye.z};
                require(
                        !overlap(near, cube.box(), NEAR_CLEARANCE * PIXELS_PER_BLOCK),
                        who + "'s eye " + eye + " is within " + NEAR_CLEARANCE + " blocks of a cube of the bone "
                                + cube.bone().name() + ": " + show(cube.box()));
            }
            // Each rider looking ahead, and at the cutter, has a pane first in the way. The tug has no cutter, and its
            // pilot looks over the windscreen. A second row (#713) looks at the cutter past the seats before it, so it
            // is asked only to see ahead.
            if (chassis.isTug()) {
                continue;
            }
            Vec3 cutter = centre(geo.restBounds(bone -> GeoMeasure.inCutter(geo, bone, "tricone")));
            boolean secondRow = seats.get(i).z < seats.getFirst().z;
            Vec3 ahead = eye.add(0, 0, -1);
            for (Vec3 target : secondRow ? List.of(ahead) : List.of(ahead, cutter)) {
                GeoModel.RestCube first = firstHit(cab, eye, target.subtract(eye));
                require(
                        first != null && first.bone().name().equals("canopy") && isPane(first.box()),
                        who + " should see " + (target == cutter ? "the cutter" : "ahead")
                                + " through a pane, but the first cube in the way is "
                                + (first == null ? "nothing" : first.bone().name() + " " + show(first.box())));
            }
        }
    }

    /** {@code world} as a point of the model: pixels, y up, the pod facing -z at heading 0, which is how the pod is placed (yaw 0). */
    private static Vec3 model(PodEntity pod, Vec3 world) {
        Vec3 d = world.subtract(pod.position()).scale(PIXELS_PER_BLOCK);
        return new Vec3(d.x, d.y, -d.z);
    }

    /** The box between the model points {@code bottom} and {@code top}'s heights, {@code half} pixels either side of them in x and z. */
    private static double[] box(Vec3 bottom, Vec3 top, double half) {
        return new double[] {bottom.x - half, bottom.y, bottom.z - half, top.x + half, top.y, top.z + half};
    }

    private static boolean overlap(double[] a, double[] b, double margin) {
        for (int i = 0; i < 3; i++) {
            if (a[i + 3] + margin <= b[i] || a[i] - margin >= b[i + 3]) {
                return false;
            }
        }
        return true;
    }

    private static Vec3 centre(double[] b) {
        return new Vec3((b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2);
    }

    private static boolean isPane(double[] b) {
        List<Double> sides = new ArrayList<>(List.of(b[3] - b[0], b[4] - b[1], b[5] - b[2]));
        sides.sort(Double::compare);
        return sides.get(0) <= PANE_THICKNESS + TOLERANCE && sides.get(1) >= PANE_MIN_SIDE;
    }

    /** The cube that the ray from {@code from} along {@code direction} enters first, or null. */
    private static GeoModel.@Nullable RestCube firstHit(List<GeoModel.RestCube> cubes, Vec3 from, Vec3 direction) {
        GeoModel.RestCube first = null;
        double nearest = Double.MAX_VALUE;
        double[] origin = {from.x, from.y, from.z};
        double[] d = {direction.x, direction.y, direction.z};
        for (GeoModel.RestCube cube : cubes) {
            double in = 0;
            double out = Double.MAX_VALUE;
            for (int i = 0; i < 3; i++) {
                if (Math.abs(d[i]) < TOLERANCE) {
                    if (origin[i] < cube.box()[i] || origin[i] > cube.box()[i + 3]) {
                        out = -1;
                    }
                    continue;
                }
                double t0 = (cube.box()[i] - origin[i]) / d[i];
                double t1 = (cube.box()[i + 3] - origin[i]) / d[i];
                in = Math.max(in, Math.min(t0, t1));
                out = Math.min(out, Math.max(t0, t1));
            }
            if (in < out && in > 0 && in < nearest) {
                nearest = in;
                first = cube;
            }
        }
        return first;
    }

    private static String show(double[] b) {
        return String.format("x %.1f..%.1f y %.1f..%.1f z %.1f..%.1f", b[0], b[3], b[1], b[4], b[2], b[5]);
    }
}
