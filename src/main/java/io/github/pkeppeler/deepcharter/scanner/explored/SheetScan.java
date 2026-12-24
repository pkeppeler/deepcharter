package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * One look of a scanner that reads sheets a block thick: the one the cockpit shows, along the way the pod faces, and
 * from {@link ScannerTuning#crossTier()} a second one at right angles to it (#2291).
 */
final class SheetScan implements Scan {
    /**
     * The cells read in one tick, about 0.4 ms of work: tiers 1 and 2 in one or two ticks, tier 3 in 4 and tier 4's two
     * sheets in 16, inside {@link ExploredRecorder#RESCAN_TICKS}.
     */
    static final int CELLS_A_TICK = 1200;

    /** The columns {@code from} to {@code to} ahead of the pod, along {@code facing}. */
    private record Run(Direction facing, int from, int to) {}

    private final ResourceKey<Level> level;
    private final BlockPos origin;
    private final int tier;
    private final Chassis chassis;
    private final Set<Long> marked;
    private final boolean findPerk;
    private final Set<BlockPos> echoes;
    private final ScanArea area;
    private final List<Run> runs;
    private int run;

    /** The first column of the present run that is not in the map yet. */
    private int next;

    SheetScan(
            ResourceKey<Level> level,
            BlockPos origin,
            Direction facing,
            int tier,
            Chassis chassis,
            Set<Long> marked,
            boolean findPerk,
            Set<BlockPos> echoes) {
        this.level = level;
        this.origin = origin;
        this.tier = tier;
        this.chassis = chassis;
        this.marked = marked;
        this.findPerk = findPerk;
        this.echoes = echoes;
        this.area = ScannerTuning.DEFAULT.area(tier);
        int half = area.halfWidth();
        Run ahead = new Run(facing, -half, half);
        Direction side = facing.getClockWise();
        // The column both sheets hold is the first one's: lava beside one sheet need not lie beside the other, and the
        // two would write over each other for ever.
        this.runs = ScannerTuning.DEFAULT.scansAcross(tier)
                ? List.of(ahead, new Run(side, 1, half), new Run(side, -half, -1))
                : List.of(ahead);
        this.next = -half;
    }

    @Override
    public ResourceKey<Level> level() {
        return level;
    }

    @Override
    public boolean done() {
        return run == runs.size();
    }

    /** Reads the next columns into {@code map}, no more than {@link #CELLS_A_TICK} cells, and answers how many cells. */
    int goOn(ExploredMap map, LoadedChunks blocks, long now) {
        Run of = runs.get(run);
        int half = Math.clamp((CELLS_A_TICK / area.rows() - 1) / 2, 0, (of.to() - of.from()) / 2);
        // The last part ends on the last column, over some of the part before it.
        int middle = Math.min(next + half, of.to() - half);
        ScanArea part = new ScanArea(half, area.up(), area.down());
        ScanSlice slice = ScanSlice.part(
                blocks, origin.relative(of.facing(), middle), of.facing(), tier, chassis, marked, findPerk, part);
        map.remember(blocks, slice, echoes, findPerk, blocks::isSky, now);
        next = middle + half + 1;
        if (next > of.to()) {
            run++;
            next = done() ? 0 : runs.get(run).from();
        }
        return part.columns() * part.rows();
    }
}
