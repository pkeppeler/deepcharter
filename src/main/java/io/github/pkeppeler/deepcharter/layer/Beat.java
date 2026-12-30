package io.github.pkeppeler.deepcharter.layer;

import java.util.Optional;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The pulse in the bone of layer 7 (#2813, ADR 0339), slow in the vaults and quicker by zone on the way down. When it
 * beats follows from the level's game time and the zone alone, so the server, which judges a drill by it, and a client,
 * which shows and sounds it, work it out alike and nothing is sent.
 *
 * @param period ticks from one beat to the next here
 * @param since  ticks since the last one began
 * @param number which beat that was, counted from the level's start
 */
public record Beat(int period, int since, long number) {
    /** The layer that beats. */
    public static final int LAYER = CampaignBands.LAYERS.indexOf(CampaignBands.LAYER_7) + 1;

    /** The beat at height {@code y} of {@code level} now; empty outside the layer. */
    public static Optional<Beat> at(Level level, int y) {
        return Zones.of(level, y)
                .filter(zone -> zone.layer() == LAYER)
                .map(zone -> at(level.getGameTime(), zone.index()));
    }

    /** The beat of zone {@code zone} at {@code time}. */
    public static Beat at(long time, int zone) {
        int period = BeatTuning.DEFAULT.periods().get(zone);
        return new Beat(period, (int) Math.floorMod(time, (long) period), Math.floorDiv(time, (long) period));
    }

    /** Whether the beat is on now. */
    public boolean strikes() {
        return since < BeatTuning.DEFAULT.stroke();
    }

    /** Ticks to the next one. */
    public int until() {
        return period - since;
    }

    /** How far the next beat has swelled, 0 to 1; 1 while one is on. */
    public double swell() {
        return strikes() ? 1 : Math.max(0, 1 - (double) until() / BeatTuning.DEFAULT.swell());
    }

    /** Whether {@code state} is bone, that rings with the beat: the layer's rock, what sits in it, and the ribs. */
    public static boolean isBone(BlockState state) {
        return state.is(LayerBlocks.VAULT_BONE) || RockTint.rockOf(state) == LayerBlocks.PHOSPHORITE;
    }
}
