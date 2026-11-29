package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import java.util.Arrays;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * The zone fill's memory of the last few rocks it read in a chunk ({@link ZoneFillFeature}): for each, whether it is
 * ground and the ore and hazard states the fill has worked out in it, so each is worked out once per chunk. One rock
 * is not enough: a gradient dithers two rocks block by block (#1551), and a memory of one rock forgot each as soon as
 * it read the other, every other block, each time a tag lookup and its states worked out again.
 */
public final class ZoneFillHosts {
    /** Rocks kept: a gradient's two, with room for the odd placed block in between. */
    private static final int SLOTS = 4;

    private final @Nullable BlockState[] rocks = new BlockState[SLOTS];
    private final boolean[] ground = new boolean[SLOTS];
    private final @Nullable BlockState[][] oreStates;
    private final @Nullable BlockState[][] hazardStates;
    /** The slot of the rock last selected. */
    private int current;
    /** The slot the next new rock replaces, round robin. */
    private int replace;

    /** An empty memory for a fill of {@code ores} ore entries and {@code hazards} hazard entries. */
    public ZoneFillHosts(int ores, int hazards) {
        oreStates = new BlockState[SLOTS][ores];
        hazardStates = new BlockState[SLOTS][hazards];
    }

    /** Makes {@code rock} the current rock and says whether it is ground. */
    public boolean select(BlockState rock) {
        if (rocks[current] != rock) {
            current = slotOf(rock);
        }
        return ground[current];
    }

    private int slotOf(BlockState rock) {
        for (int slot = 0; slot < SLOTS; slot++) {
            if (rocks[slot] == rock) {
                return slot;
            }
        }
        int slot = replace;
        replace = (replace + 1) % SLOTS;
        rocks[slot] = rock;
        ground[slot] = rock.is(LayerBlocks.GROUND);
        Arrays.fill(oreStates[slot], null);
        Arrays.fill(hazardStates[slot], null);
        return slot;
    }

    /** The ore states worked out so far in the current rock, by entry; the fill writes each one it works out. */
    public @Nullable BlockState[] oreStates() {
        return oreStates[current];
    }

    /** The hazard states worked out so far in the current rock, by entry; the fill writes each one it works out. */
    public @Nullable BlockState[] hazardStates() {
        return hazardStates[current];
    }
}
