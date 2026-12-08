package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The void below (#1387): open space under the rock the drill bores, and what a free fall into it would cost. A braced
 * pod crosses the crust with a few hull to spare, and a cave under the crust lands it hard enough to wreck it; the
 * crust warning prices that fall ({@link PodBrace}), and the drill sounds hollow for the last rows before it breaks
 * through into a fall that lands hard; a thermal scanner senses the cavity further down, anywhere in a layer
 * ({@link #sensed}, #1392). All read the blocks under the pod's footprint, so the server and the client
 * agree from the blocks each has; an unloaded block or the bottom of the level ends the read as rock.
 */
public final class VoidBelow {
    private VoidBelow() {}

    /**
     * Hull a pod with {@code stats} loses landing after a free fall of {@code blocks} blocks from rest: the sink speed
     * {@link PodMovement} reaches over that distance, priced by {@link HardLanding#hullDamage}. 0 for a fall that lands
     * under the pod's hard landing speed.
     */
    public static float dropCost(PodStats stats, int blocks) {
        PodTuning.Movement movement = PodTuning.DEFAULT.movement();
        double sink = 0;
        double fallen = 0;
        while (fallen < blocks) {
            sink = (sink + movement.gravity()) * movement.verticalDrag();
            fallen += sink;
        }
        return HardLanding.hullDamage(stats, sink, 1f);
    }

    /**
     * Blocks the pod falls once the drill has bored the row at {@code rowY} under its footprint and stands on it no
     * longer: 1 when the row under that one is rock, up to {@link VoidBelowTuning#scanBlocks}. The pod lands on the
     * highest rock under any cell of its footprint.
     */
    static int fallAfter(PodEntity pod, int rowY) {
        Level level = pod.level();
        PodFootprint footprint = PodFootprint.of(pod);
        int scan = VoidBelowTuning.DEFAULT.scanBlocks();
        for (int fall = 1; fall < scan; fall++) {
            int y = rowY - fall;
            for (int dx = 0; dx < footprint.width(); dx++) {
                for (int dz = 0; dz < footprint.width(); dz++) {
                    if (holds(level, new BlockPos(footprint.lowX() + dx, y, footprint.lowZ() + dz))) {
                        return fall;
                    }
                }
            }
        }
        return scan;
    }

    /**
     * The first gap under the pod's feet within {@code rows} rows: the row the drill would break through on, counted
     * from the pod's feet (the row under them being 1), and the fall after it with its price. Empty over rock that
     * holds for all those rows.
     */
    private static Optional<Cavity> firstGap(PodEntity pod, int rows) {
        int feetY = PodFootprint.of(pod).feetY();
        for (int row = 1; row <= rows; row++) {
            int fall = fallAfter(pod, feetY - row);
            if (fall > 1) {
                return Optional.of(new Cavity(row, fall, dropCost(PodStats.of(pod), fall)));
            }
        }
        return Optional.empty();
    }

    /**
     * Whether the drill sounds hollow: within {@link VoidBelowTuning#hollowRows} rows of the pod's feet, the drill
     * would break through into a fall that lands hard. A fall that lands soft, or a gap under a nearer row, leaves the
     * drill as it is.
     */
    public static boolean hollow(PodEntity pod) {
        return firstGap(pod, VoidBelowTuning.DEFAULT.hollowRows())
                .filter(Cavity::landsHard)
                .isPresent();
    }

    /**
     * The cavity the pod's scanner senses under it (#1392): on a scanner of {@link ScannerTuning#cavityTier} or
     * better, the first gap within the rows its area reaches below the feet, when the fall into it lands
     * hard. Empty with no such scanner, over rock, and over a first gap that lands soft: the pod lands on that floor,
     * and the scanner reads on from there. Never throws on unreadable pod state.
     */
    public static Optional<Cavity> sensed(PodEntity pod) {
        int tier = PodComponents.effectiveTier(pod, ComponentTrack.SCANNER);
        ScannerTuning scanner = ScannerTuning.DEFAULT;
        if (!scanner.sensesCavities(tier)) {
            return Optional.empty();
        }
        return firstGap(pod, scanner.area(tier).down()).filter(Cavity::landsHard);
    }

    /**
     * A gap under the pod: the drill breaks through on the row {@code rowsDown} under the feet (1 being the row under
     * them), and the pod then falls {@code fall} blocks, 2 or more, which costs {@code cost} hull on landing.
     */
    public record Cavity(int rowsDown, int fall, float cost) {
        public boolean landsHard() {
            return cost > 0f;
        }
    }

    /**
     * Whether the block at {@code pos} stops a falling pod: rock or a fluid, or a block the level cannot read, which is
     * never priced as open.
     */
    private static boolean holds(Level level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos) || !LoadedBlocks.isLoaded(level, pos)) {
            return true;
        }
        BlockState state = level.getBlockState(pos);
        return !state.getCollisionShape(level, pos).isEmpty()
                || !state.getFluidState().isEmpty();
    }
}
