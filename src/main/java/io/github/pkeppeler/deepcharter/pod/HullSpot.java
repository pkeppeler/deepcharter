package io.github.pkeppeler.deepcharter.pod;

import io.netty.buffer.ByteBuf;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Where on a hull a limpet seals on (#921): the places the cutter, on the pod's nose, cannot reach. One limpet to a
 * spot, and only where open water lies beside it ({@link #isOpen}): in a bore that is the roof. It keeps its spot, so a
 * pod that then bores into rock shuts it in beyond a hand's reach ({@link #hasRoom}). The names are saved: never rename
 * one.
 */
public enum HullSpot {
    BACK(0, 0, -1),
    LEFT(1, 0, 0),
    RIGHT(-1, 0, 0),
    TOP(0, 1, 0);

    public static final StreamCodec<ByteBuf, HullSpot> STREAM =
            ByteBufCodecs.idMapper(index -> HullSpot.values()[index], HullSpot::ordinal);

    /**
     * Where the plates are, in the models' pixels from the pod's feet, read off the models ({@code
     * tools/pod_concepts.py}), whose sides stand inside the pod's square box.
     *
     * @param side      to a side plate, from the middle
     * @param sideUp    the height of it
     * @param sideAhead how far ahead of the middle it is
     * @param back      to the back plate, from the middle
     * @param backUp    the height of it
     * @param topUp     the height of the roof, a little under its plate, so that the rotor clears the shell
     * @param topAhead  how far ahead of the middle, and of the mast, the limpet sits on it
     */
    private record Plates(
            double side, double sideUp, double sideAhead, double back, double backUp, double topUp, double topAhead) {}

    private static final Map<Chassis, Plates> PLATES = Map.of(
            Chassis.MOLE, new Plates(10.5, 25, -9, 16, 14, 33, 3),
            Chassis.PROSPECTOR, new Plates(18.5, 25, -14, 22, 31, 35, -1),
            Chassis.BADGER, new Plates(27.5, 25, -18, 32, 18, 35, -9),
            Chassis.HAULER, new Plates(28, 30, -24, 31.5, 22, 49, -5));

    private static final double PIXEL = 1 / 16.0;

    /** Blocks to the pod's left, up, and ahead of its middle, that the spot faces. */
    private final int left;

    private final int up;

    private final int ahead;

    HullSpot(int left, int up, int ahead) {
        this.left = left;
        this.up = up;
        this.ahead = ahead;
    }

    /** The way out of the hull at this spot, of a pod that faces {@code yaw}. */
    public Vec3 outward(float yaw) {
        return turned(left, up, ahead, yaw);
    }

    /** {@code left}, {@code up} and {@code ahead} of a pod that faces {@code yaw}, as a step in the world. */
    private static Vec3 turned(double left, double up, double ahead, float yaw) {
        double sin = Mth.sin(yaw * Mth.DEG_TO_RAD);
        double cos = Mth.cos(yaw * Mth.DEG_TO_RAD);
        return new Vec3(left * cos - ahead * sin, up, left * sin + ahead * cos);
    }

    /** Where the plate it sits on is, from the feet of a {@code chassis} that faces {@code yaw}. */
    public Vec3 plate(Chassis chassis, float yaw) {
        Plates at = PLATES.get(chassis);
        if (at == null) {
            throw new IllegalArgumentException("no plates are known for a limpet to sit on a " + chassis);
        }
        return switch (this) {
            case BACK -> turned(0, at.backUp() * PIXEL, -at.back() * PIXEL, yaw);
            case LEFT, RIGHT -> turned(left * at.side() * PIXEL, at.sideUp() * PIXEL, at.sideAhead() * PIXEL, yaw);
            case TOP -> turned(0, at.topUp() * PIXEL, at.topAhead() * PIXEL, yaw);
        };
    }

    /**
     * Where the limpet at this spot is, for all but the drawing: over its plate, just outside {@code pod}'s box, so
     * that a person on foot can reach it past the hull.
     */
    public Vec3 hold(PodEntity pod) {
        Vec3 plate = plate(pod.chassis(), pod.getYRot());
        if (this == TOP) {
            return pod.position().add(plate.x, pod.getBbHeight(), plate.z);
        }
        Vec3 out = outward(pod.getYRot());
        // The box does not turn with the pod: out to its face along the way the spot looks.
        double face = pod.getBbWidth() / 2 / Math.max(Math.abs(out.x), Math.abs(out.z));
        double along = plate.x * out.x + plate.z * out.z;
        return pod.position().add(plate).add(out.scale(Math.max(0, face - along)));
    }

    /** Whether the plates of {@code chassis} are known, so that something can sit on one. */
    public static boolean knows(Chassis chassis) {
        return PLATES.containsKey(chassis);
    }

    /**
     * The spot of {@code pod} nearest to {@code from} with room beside it for a hand, or the roof where none has any.
     * The back comes last, since what sits there is seen from no seat: in a pod's own bore only it has room.
     */
    public static HullSpot nearestOpen(PodEntity pod, Vec3 from) {
        return Arrays.stream(values())
                .filter(spot -> spot.hasRoom(pod))
                .min(Comparator.<HullSpot, Boolean>comparing(spot -> spot == BACK)
                        .thenComparingDouble(spot -> spot.hold(pod).distanceToSqr(from)))
                .orElse(TOP);
    }

    /** Whether open water lies beside this spot of {@code pod}, for a limpet to come by. */
    boolean isOpen(PodEntity pod) {
        return hasRoom(pod) && pod.level().getFluidState(beside(pod)).is(FluidTags.WATER);
    }

    /** Whether no rock stands beside this spot of {@code pod}, so that a hand on foot can get at it. Either side. */
    boolean hasRoom(PodEntity pod) {
        BlockPos beside = beside(pod);
        return pod.level()
                .getBlockState(beside)
                .getCollisionShape(pod.level(), beside)
                .isEmpty();
    }

    private BlockPos beside(PodEntity pod) {
        return BlockPos.containing(hold(pod).add(outward(pod.getYRot()).scale(0.5)));
    }

    /** "THE LEFT SIDE", for a panel. */
    public Component place() {
        return Component.translatable("deepcharter.pod.hull_spot." + name().toLowerCase(Locale.ROOT));
    }
}
