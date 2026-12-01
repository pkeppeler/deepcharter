package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Rock hardens with depth for a hand tool (#1647, ADR 0131): through layer 1, natural rock breaks slower by hand the
 * deeper it lies, so hand mining becomes pointless before layer 2, where a vanilla tool cannot bite at all
 * ({@link HandBreak}). The pod drill never reads this, and a drill ({@link HandDrill}) keeps its own flat speed.
 *
 * <p>The first zone of layer 1, the Topsoil Claims, is untouched: an iron pick mines it at vanilla speed all the way to
 * its floor (the user's rule of 2026-12-01). Below it, the break time grows by {@code 2^(rows / doublingRows)}, with
 * {@code rows} counted down from the zone's floor (0 there, so twice as slow {@code doublingRows} rows below it), and
 * Efficiency and Haste no longer count: only the tool's own speed does. Like {@link HandBreak} it reads only the level,
 * so the client predicts the same progress the server checks.
 */
public final class HandDepth {
    private HandDepth() {}

    /**
     * How many times slower than vanilla a hand tool breaks {@code state} at {@code pos}: 1 for anything but natural
     * rock in layer 1, and for natural rock in layer 1's first zone.
     */
    public static double slowdown(Level level, BlockPos pos, BlockState state) {
        if (!state.is(HazardBlocks.NATURAL_ROCK)) {
            return 1.0;
        }
        return rowsBelowFirstZone(level, pos.getY())
                .map(rows -> Math.pow(
                        2.0, rows / (double) LayerTuning.DEFAULT.handBreak().doublingRows()))
                .orElse(1.0);
    }

    /**
     * The destroy progress a tick of {@code player}'s held tool on {@code state} before the slowdown: vanilla's, but
     * from the tool's own speed alone, so Efficiency, Haste, Mining Fatigue, water and footing do not count (as ADR
     * 0069 ruled for a pod-only block).
     */
    public static float baseProgress(Player player, Level level, BlockPos pos, BlockState state) {
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness <= 0.0F) {
            return hardness == 0.0F ? 1.0F : 0.0F;
        }
        float speed = player.getMainHandItem().getDestroySpeed(state);
        return speed / hardness / (player.hasCorrectToolForDrops(state) ? 30.0F : 100.0F);
    }

    /**
     * Rows of layer 1 below its first zone at {@code y}: empty outside layer 1 and in its first zone, 1 for the row
     * just below that zone's floor.
     */
    public static Optional<Integer> rowsBelowFirstZone(Level level, int y) {
        // LayerChain throws on a dimension type given inline; such a level is outside the chain.
        if (HandBreak.outsideChain(level)) {
            return Optional.empty();
        }
        Optional<Band> band = LayerChain.layerAt(level, y);
        if (band.isEmpty() || band.get().layer() != 1) {
            return Optional.empty();
        }
        int floor = firstZoneFloor(band.get());
        return y < floor ? Optional.of(floor - y) : Optional.empty();
    }

    /** The lowest Y of layer 1's first zone, the deepest row an iron pick mines at vanilla speed. */
    public static int firstZoneFloor(Band layerOne) {
        return Zones.span(layerOne.minY(), layerOne.height(), 0).low();
    }
}
