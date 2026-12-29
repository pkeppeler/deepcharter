package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A pod's treads span a hole of its own size (#2694). A pod is a hair narrower than its bore, so over its own shaft it
 * hangs in the clear for a tick or two at most: under gravity alone, whether it fell in would be a matter of where a
 * tick caught it.
 *
 * <p>The rule: a pod that rolls from the ground onto a hole no wider than its bore stays level on it, moving or at
 * rest, while level ground with room for it goes on at two opposite sides, until its pilot asks to go down ({@link
 * PodDrill#asksDown}). So a wider hole drops it, and so does a shaft that ends a tunnel as wide as the shaft, with no
 * ground on the far side; ground that is dug or blasted from under a pod that stands on it drops it; and in the air, on
 * a cable or between the walls of its bore a pod has nothing to stand on. Server only, as all of a pod's own movement
 * is.
 */
final class PodSpan {
    /** How far under the feet, and past the hole's edge, the ground is looked for. */
    private static final double TOUCH = 0.01;

    private static final double HAIR = 1e-5;

    /** Ticks at rest before the cue's first line, so a tap of the keys on the way across shows none. */
    private static final int FIRST_LINE_TICKS = 10;

    /** Ticks between two lines of the cue, as the drill's own refusals have. */
    private static final int LINE_TICKS = 40;

    /** Lines of the cue for one stop: a pilot may park over their shaft for minutes. */
    private static final int LINES = 3;

    /** Rows a hole has to be open for the cue to call it a shaft. */
    private static final int SHAFT_ROWS = 2;

    private PodSpan() {}

    /**
     * Whether the hole under {@code pod} holds it up this tick, before it moves. {@code input} is its pilot's, empty
     * for a pod with no pilot or no power, which nobody can ask to go down.
     */
    static boolean holds(PodEntity pod, Input input) {
        return pod.onGround()
                && !pod.noPhysics
                && open(pod, below(box(pod)))
                && rolledOn(pod)
                && spans(pod)
                && !PodDrill.asksDown(pod, input);
    }

    /**
     * Tells the pilot of a powered pod at rest over a shaft of its own size that sprint drops it, and that the rotor
     * brakes the fall if it can. The pod may stand in the clear or on the shaft's lip: sprint takes it down from
     * either. {@link #LINES} times a stop, and again once the pilot has held a key or the pod has moved; nothing where
     * the keys would not take it down. {@code pilot} is null for a pod with none or with no power, and {@code from} is
     * where this tick's move started.
     */
    static void cue(PodEntity pod, @Nullable ServerPlayer pilot, PodLoad load, Vec3 from) {
        boolean still = from.equals(pod.position());
        if (pilot == null || !still || !pod.onGround() || pod.noPhysics || !PodBrace.idle(pilot.getLastClientInput())) {
            pod.setRestTicks(0);
            return;
        }
        int rested = pod.restTicks() + 1;
        if (rested > FIRST_LINE_TICKS + (LINES - 1) * LINE_TICKS) {
            return;
        }
        pod.setRestTicks(rested);
        if ((rested - FIRST_LINE_TICKS) % LINE_TICKS != 0 || !overShaft(pod) || PodDrill.refusesKeys(pod)) {
            return;
        }
        pilot.sendOverlayMessage(
                load.cannotBrake()
                        ? Component.translatable("deepcharter.pod.over_shaft_heavy")
                        : Component.translatable(
                                "deepcharter.pod.over_shaft",
                                Component.keybind("key.sprint"),
                                Component.keybind("key.jump")));
    }

    /**
     * Whether the pod's whole footprint is open and dry for {@link #SHAFT_ROWS} rows down, in a hole of its own size:
     * nobody is told to drop into lava or water that is in those rows.
     */
    private static boolean overShaft(PodEntity pod) {
        PodFootprint foot = PodFootprint.of(pod);
        double feet = pod.getBoundingBox().minY;
        AABB rows = new AABB(
                        foot.lowX(),
                        feet - SHAFT_ROWS,
                        foot.lowZ(),
                        foot.lowX() + foot.width(),
                        feet,
                        foot.lowZ() + foot.width())
                .deflate(HAIR);
        LoadedBlocks blocks = new LoadedBlocks(pod.level());
        return open(pod, rows)
                && BlockPos.betweenClosedStream(rows)
                        .allMatch(pos -> blocks.getFluidState(pos).isEmpty())
                && spans(pod);
    }

    /**
     * Whether the pod came onto the hole across the ground, by its treads or a push, rather than having the ground
     * taken from under it: it was held a tick ago, or it is not where it stood then. A pod with no move behind it was
     * saved as it stands on the hole.
     */
    private static boolean rolledOn(PodEntity pod) {
        PodMovement.OwnMove last = pod.ownMove();
        if (last == null || last.spanning()) {
            return true;
        }
        Vec3 stood = last.from();
        return stood.x != pod.getX() || stood.z != pod.getZ();
    }

    /** Whether the hole is no wider than the pod's bore, one way or the other, with ground at both ends. */
    private static boolean spans(PodEntity pod) {
        PodFootprint foot = PodFootprint.of(pod);
        // As if the pod stood in the middle of its bore: on a lip its own box reaches over the rim, which would count
        // as ground on both sides of the other axis.
        AABB box = box(pod).move(
                        foot.lowX() + foot.width() / 2.0 - pod.getX(),
                        0,
                        foot.lowZ() + foot.width() / 2.0 - pod.getZ());
        double west = foot.lowX();
        double east = west + foot.width();
        double north = foot.lowZ();
        double south = north + foot.width();
        boolean acrossX = goesOn(pod, new AABB(west - TOUCH, box.minY, box.minZ, west, box.maxY, box.maxZ))
                && goesOn(pod, new AABB(east, box.minY, box.minZ, east + TOUCH, box.maxY, box.maxZ));
        return acrossX
                || (goesOn(pod, new AABB(box.minX, box.minY, north - TOUCH, box.maxX, box.maxY, north))
                        && goesOn(pod, new AABB(box.minX, box.minY, south, box.maxX, box.maxY, south + TOUCH)));
    }

    /** Whether the ground goes on through {@code slice}, a sliver as tall as the pod: room for it, and ground below. */
    private static boolean goesOn(PodEntity pod, AABB slice) {
        return open(pod, slice) && !open(pod, below(slice));
    }

    /** The pod's box less a hair on every side, so that a wall or a floor it only touches is not in it. */
    private static AABB box(PodEntity pod) {
        return pod.getBoundingBox().deflate(HAIR);
    }

    private static AABB below(AABB box) {
        return new AABB(box.minX, box.minY - TOUCH, box.minZ, box.maxX, box.minY, box.maxZ);
    }

    /** Whether no block stops the pod in {@code box}. A block in a chunk that is not loaded stops nothing. */
    private static boolean open(PodEntity pod, AABB box) {
        return !pod.level().getBlockCollisions(pod, box).iterator().hasNext();
    }
}
