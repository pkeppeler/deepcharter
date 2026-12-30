package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.repair.ChargeLauncher;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The crew's camera (#1281, #1268, #1680; ADR 0095). Taking any seat, the pilot's or a crew seat behind it, switches to
 * the third-person chase view, with no opt-out, and leaving it restores the view the player had; F5 still cycles in
 * between. A seat swap inside one pod (the pilot leaves and the navigator takes the controls) keeps the view. While
 * seated the view's yaw turns with the pod by the pod's own turn each tick, as a vanilla boat adds its rotation to its
 * riders', so the mouse look the player has stays: it is not clamped, as a boat's is. In the third-person view the
 * angle also eases back behind a pod that is driving, once the mouse has been still for a moment. With no room behind
 * the rider for the chase view (a pod backed against a bore wall, or a view turned toward a side wall in a tight bore),
 * its camera goes to the rider's eyes until there is room again (#1972, ADR 0169). The operator's view does neither: it
 * is the launcher's aim, and holds still in the world, and it looks over the
 * pod ({@link #pivot}, #923). Client thread only.
 */
public final class PodChase {
    /** Ticks the mouse is still before the chase view starts to settle behind the pod. */
    static final int LOOK_HOLD_TICKS = 20;

    /** Degrees a tick the chase view settles at: under the pod's own steering turn, so it eases. */
    static final float SETTLE_DEGREES = 4f;

    /** Blocks a tick the pod must be driving at for the chase view to settle behind it. */
    private static final double DRIVING = 0.02;

    /**
     * Blocks of room behind a rider's eyes under which the chase view's camera goes to the eyes: closer, the rider's
     * head and the pod's tail fill the view. Over the 1.59 that a Crawler's front row has in a shaft of its own bore.
     */
    public static final double EYES_BELOW = 1.7;

    /** Blocks of room the chase view needs to leave the eyes again: over {@link #EYES_BELOW}, so it never flickers. */
    public static final double CHASE_ABOVE = 2.2;

    /** Blocks over an operator's eyes that their chase view stands: the floor 10 blocks ahead shows over the pod. */
    private static final double OPERATOR_LIFT = 4;

    /** Blocks the lifted view keeps under a roof, so the roof never fills it. */
    private static final double UNDER_A_ROOF = 0.3;

    /**
     * Blocks over the hull's top the lifted view needs to be taken, and to be kept: under that the pod fills the view.
     * The two differ so that a roof at the edge never makes it flicker.
     */
    private static final double OVER_TAKES = 1.6;

    private static final double OVER_KEEPS = 1.2;
    /** Blocks past the hull that the launcher's sight stands: ahead of the cutters on the pod's nose. */
    private static final double SIGHT_AHEAD = 1.6;

    /** Blocks the sight keeps off the rock it looks at. */
    private static final double OFF_THE_ROCK = 0.2;

    /** Whether the operator's chase view stood over the pod on the last frame. */
    private static boolean lifted;

    /** Off only while a test or scenario that stages its own cockpit view runs, which {@link #setAutomatic} sets. */
    private static boolean automatic = true;

    /** The pod the local player sits in, null when none. */
    private static @Nullable PodEntity seat;
    /** The view the player had before taking the seat. */
    private static @Nullable CameraType before;
    /** The pod's yaw at the last tick, to take this tick's turn from. */
    private static float lastPodYaw;

    /**
     * The view's yaw as this class left it at the end of the last tick. A different yaw at the next tick is the
     * mouse's, which holds off settling and is kept.
     */
    private static float lastViewYaw;

    /** Ticks since the mouse last moved the view. */
    private static int stillTicks;

    /** Whether the chase view's camera was at the rider's eyes on the last frame. */
    private static boolean atEyes;

    private PodChase() {}

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(PodChase::tick);
        ClientDisconnect.onLeave("pod chase camera", () -> leave(Minecraft.getInstance()));
    }

    // test-seam: client tests and recorded scenarios stage a first-person cockpit and keep the camera they set, so each
    // one starts with the chase off (ClientTestLog); PodChaseClientTest and the pod-controls scenario run it as shipped
    public static void setAutomatic(boolean automatic) {
        PodChase.automatic = automatic;
        forget();
    }

    private static void tick(Minecraft client) {
        if (!automatic) {
            return;
        }
        LocalPlayer player = client.player;
        if (player == null || !(player.getVehicle() instanceof PodEntity seated)) {
            leave(client);
            return;
        }
        if (seated != seat) {
            // A pod after a pod keeps the view the player first had.
            if (seat == null) {
                before = client.options.getCameraType();
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            }
            seat = seated;
            lastPodYaw = seated.getYRot();
            lastViewYaw = player.getYRot();
            stillTicks = 0;
            return;
        }
        float yaw = player.getYRot();
        stillTicks = Math.abs(Mth.wrapDegrees(yaw - lastViewYaw)) > 0f ? 0 : stillTicks + 1;
        float turned = Mth.wrapDegrees(seated.getYRot() - lastPodYaw);
        lastPodYaw = seated.getYRot();
        if (PodSeat.isOperator(seated, player)) {
            // The operator aims the launcher with the view, which so holds its place in the world while the pilot
            // turns and drives (#923). The mouse counts as just moved, so a change of seat starts no settling.
            lastViewYaw = yaw;
            stillTicks = 0;
            return;
        }
        boolean chasing = client.options.getCameraType() != CameraType.FIRST_PERSON;
        float settle = chasing && stillTicks >= LOOK_HOLD_TICKS && drives(seated)
                ? settleTurn(Mth.wrapDegrees(yaw + turned - seated.getYRot()))
                : 0f;
        lastViewYaw = yaw + turned - settle;
        player.setYRot(lastViewYaw);
    }

    /**
     * Whether the camera of {@code viewer}, in {@code view} with {@code room} blocks clear behind its eyes, stands at
     * the eyes instead (ADR 0169): in the chase view of a pod's rider, when the room is under {@link #EYES_BELOW}, and
     * until it is over {@link #CHASE_ABOVE} again. Asked by the camera on every frame.
     */
    public static boolean cameraAtEyes(Entity viewer, CameraType view, double room) {
        atEyes = view == CameraType.THIRD_PERSON_BACK
                && viewer.getVehicle() instanceof PodEntity
                && room < (atEyes ? CHASE_ABOVE : EYES_BELOW);
        return atEyes;
    }

    /**
     * Where the camera of {@code viewer}, in {@code view}, moves back from: its {@code eyes}, or, for an operator in
     * the chase view, {@link #OPERATOR_LIFT} over them, so that they see over the pod to what they aim at (#923). A
     * roof holds it lower, and under one too low to see over the pod the camera goes to the launcher's sight instead
     * ({@link #atTheSight}). Asked on every frame, before the rest.
     */
    public static Vec3 pivot(Entity viewer, CameraType view, Vec3 eyes) {
        if (!aims(viewer, view) || !(viewer.getVehicle() instanceof PodEntity pod)) {
            lifted = false;
            return eyes;
        }
        double top = clip(viewer, eyes, eyes.add(0, OPERATOR_LIFT, 0)).y - UNDER_A_ROOF;
        lifted = top - eyes.y > pod.getBoundingBox().maxY - viewer.getEyeY() + (lifted ? OVER_KEEPS : OVER_TAKES);
        return lifted ? new Vec3(eyes.x, top, eyes.z) : eyes;
    }

    /** Whether {@code viewer} is an operator whose chase view has no room over the pod, as in a bore. */
    public static boolean atTheSight(Entity viewer, CameraType view) {
        return aims(viewer, view) && !lifted;
    }

    /**
     * Where the chase view goes when it has no room: the {@code eyes}, or for an operator the launcher's sight, just
     * past the hull along the view, from where nothing of the pod is in front of the target.
     */
    public static Vec3 noRoomPlace(Entity viewer, Vec3 eyes) {
        if (!(viewer instanceof Player operator)
                || !(viewer.getVehicle() instanceof PodEntity pod)
                || !PodSeat.isOperator(pod, viewer)) {
            return eyes;
        }
        Vec3 muzzle = ChargeLauncher.muzzle(pod, operator);
        Vec3 look = operator.getLookAngle();
        Vec3 sight = clip(viewer, muzzle, muzzle.add(look.scale(SIGHT_AHEAD + OFF_THE_ROCK)))
                .subtract(look.scale(OFF_THE_ROCK));
        // The hull is where the last tick left it and the eyes are drawn between ticks: the sight goes with the eyes.
        return sight.add(eyes.subtract(viewer.getEyePosition()));
    }

    private static boolean aims(Entity viewer, CameraType view) {
        return view == CameraType.THIRD_PERSON_BACK
                && viewer.getVehicle() instanceof PodEntity pod
                && PodSeat.isOperator(pod, viewer);
    }

    private static Vec3 clip(Entity viewer, Vec3 from, Vec3 to) {
        return viewer.level()
                .clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer))
                .getLocation();
    }

    /** The turn that brings a view {@code offset} degrees off the pod's nose a step nearer it. */
    static float settleTurn(float offset) {
        return Mth.clamp(offset, -SETTLE_DEGREES, SETTLE_DEGREES);
    }

    private static boolean drives(PodEntity pod) {
        return pod.getDeltaMovement().horizontalDistanceSqr() > DRIVING * DRIVING;
    }

    private static void leave(Minecraft client) {
        if (seat != null && before != null) {
            client.options.setCameraType(before);
        }
        forget();
    }

    private static void forget() {
        seat = null;
        before = null;
    }
}
