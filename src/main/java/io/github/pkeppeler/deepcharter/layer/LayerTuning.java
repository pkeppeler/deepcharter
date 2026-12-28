package io.github.pkeppeler.deepcharter.layer;

import java.util.Arrays;
import java.util.List;

/**
 * Tunables for the layer feature. Add one component per tunable and give it its value in
 * {@link #DEFAULT}; read it as {@code LayerTuning.DEFAULT.thing()}.
 *
 * @param seaLevel       the Y of depth 0 on the surface
 * @param crustThickness blocks of breach crust at the floor of each layer; the layer JSONs stack this many
 * @param pocketRadius   a crossing carves a pocket this many blocks out from the arrival column on each side
 * @param pocketHeight   blocks of air in that pocket; an entity arrives at its bottom, so this is also how far
 *                       from the crossing line it starts
 * @param structureSpacing  each kind of structure has one site in every square of this many blocks (a multiple of 16)
 * @param structureFloorMargin  structures keep this many blocks above the floor of the layer, clear of the crust and the rock floor
 * @param structureCeilingMargin  structures keep this many blocks below the top of the layer, clear of the rock roof
 * @param lavaHullPerSecond hull points a pod loses each second while it is in or touching lava, before a radiator,
 *                        where lava burns as it does at the top
 * @param lavaTimes how many times as fast lava burns a hull in each layer, layer 1 first (#2717, ADR 0311); at a
 *                        depth with no entry it burns as in the last layer
 * @param lavaLeastSeconds the seconds a full hull lasts in lava at least, before a radiator, however deep: a tug's thin
 *                       hull has time to climb out
 * @param lavaCueTicks      ticks between the hiss that tells the crew the hull is burning
 * @param grainPulseTicks   ticks between two pulses of the grained crust (#746); 100 is 5 s, inside the 4 to 6 s of the design (#185)
 * @param grainSqueezeHull  hull a pod that is neither moving nor drilling loses to each pulse while it touches the grained crust
 * @param grainSqueezeDamage health a player on foot loses to each pulse while touching the grained crust
 * @param grainSkateHeatPerSecond hull heat a pod takes each second its drill skates sideways across the grain, before a radiator
 * @param grainDecoyChance the chance that a boundary's crust is grained when its layer data leaves it to the seed (#216): about a third, so a
 *                         grained crust is a seam only about a third of the time
 * @param glowcapLight      the block light of a glowcap, layer 3's glowing fungus (#972), read once when the block is registered: a small
 *                          light, so the fungus glows and the caverns stay dark (art direction: small things glow)
 * @param crystalLight      the block light of layer 5's crystal block (#2563), read once when the block is registered
 * @param clusterLight      the block light of a cluster of its points
 * @param threadLight       the block light of the one thread block in {@link CrystalThreadBlock#SPAN} that gives any
 * @param arteryLight       the block light of the wall of an artery in layer 6 (#2717), read once when it is registered
 * @param seamLeadPerRow    blocks of lead before a floor per row of the world below (#1159): the lead of a 2048-tall world is 656 blocks
 * @param seamFloorMargin   blocks above a floor inside which a vehicle always streams the area below, however slowly it moves
 * @param seamSpeedWindow   ticks over which a vehicle's descent speed is read
 * @param seamDesignFallSpeed blocks per tick of the fastest fall the lead is sized for (terminal speed, 78 blocks a second)
 * @param seamRadius        chunks out from the centre that the arrival area holds
 * @param seamRefreshTicks  ticks between two refreshes of the ticket under a vehicle that stays in the zone
 * @param seamTicketTimeout ticks the arrival ticket outlasts its last refresh
 * @param seamRecentreChunks chunks (Chebyshev) a vehicle must be from the arrival area's centre before the area moves to it: one area per vehicle
 * @param seamBytesPerTick  estimated bytes of arrival-area chunks the server sends a rider each tick (#1185); at least one chunk goes each tick
 * @param seamMissedWindowTicks ticks after a crossing that the server keeps the chunks it skipped, for a client that reports them missing
 * @param seamSwapRadius    chunks out from the arrival chunk that a rider must hold before the crossing may be a swap
 *     (#1229); at most the chunks the server can send ahead, {@code seamRadius} less 1
 * @param seamArrivalHoldTicks ticks at most that a crossing keeps the arrival ticket while its riders' own tickets do
 *     not yet hold the area (#1994, ADR 0178); at least {@code seamTicketTimeout}
 * @param handBreak       how hand tools fare against rock with depth: the slowdown and the drills (#1647, ADR 0131)
 */
public record LayerTuning(
        int seaLevel,
        int crustThickness,
        int pocketRadius,
        int pocketHeight,
        int structureSpacing,
        int structureFloorMargin,
        int structureCeilingMargin,
        float lavaHullPerSecond,
        List<Float> lavaTimes,
        float lavaLeastSeconds,
        int lavaCueTicks,
        int grainPulseTicks,
        float grainSqueezeHull,
        float grainSqueezeDamage,
        float grainSkateHeatPerSecond,
        double grainDecoyChance,
        int glowcapLight,
        int crystalLight,
        int clusterLight,
        int threadLight,
        int arteryLight,
        double seamLeadPerRow,
        int seamFloorMargin,
        int seamSpeedWindow,
        double seamDesignFallSpeed,
        int seamRadius,
        int seamRefreshTicks,
        int seamTicketTimeout,
        int seamRecentreChunks,
        int seamBytesPerTick,
        int seamMissedWindowTicks,
        int seamSwapRadius,
        int seamArrivalHoldTicks,
        HandBreakTuning handBreak) {
    /** Layers 1 to 5 as the original has it, and layer 6 so that a thick hull has seconds to get out of its rivers. */
    private static final List<Float> LAVA_TIMES = List.of(1f, 1f, 1f, 1f, 1f, 14f);

    public static final LayerTuning DEFAULT = new LayerTuning(
            63,
            3,
            2,
            4,
            384,
            24,
            56,
            10f,
            LAVA_TIMES,
            5f,
            15,
            100,
            5f,
            4f,
            4f,
            1.0 / 3,
            6,
            9,
            7,
            8,
            10,
            0.32,
            160,
            10,
            3.9,
            4,
            20,
            100,
            2,
            49_152,
            100,
            3,
            6_000,
            HandBreakTuning.DEFAULT);

    public LayerTuning {
        lavaTimes = List.copyOf(lavaTimes);
        for (int i = 0; i < lavaTimes.size(); i++) {
            if (!(lavaTimes.get(i) >= (i == 0 ? 1f : lavaTimes.get(i - 1)))) {
                throw new IllegalArgumentException("lava burns no cooler deeper down, got " + lavaTimes);
            }
        }
        if (lavaTimes.isEmpty() || !(lavaLeastSeconds > 0f)) {
            throw new IllegalArgumentException("lava needs a burn for layer 1 and a least time above 0");
        }
        if (glowcapLight < 0 || glowcapLight > 15) {
            throw new IllegalArgumentException("glowcapLight is a block light, 0 to 15, got " + glowcapLight);
        }
        for (int light : new int[] {crystalLight, clusterLight, threadLight, arteryLight}) {
            if (light < 0 || light > 15) {
                throw new IllegalArgumentException("a crystal's or an artery's block light is 0 to 15, got " + light);
            }
        }
        if (seamRefreshTicks < 1 || seamRefreshTicks >= seamTicketTimeout) {
            throw new IllegalArgumentException("seamRefreshTicks must be at least 1 and under seamTicketTimeout "
                    + seamTicketTimeout + ", or the ticket lapses between refreshes; got " + seamRefreshTicks);
        }
        if (seamBytesPerTick < 16_384) {
            throw new IllegalArgumentException("seamBytesPerTick must be at least 16384, got " + seamBytesPerTick);
        }
        if (seamMissedWindowTicks < 20) {
            throw new IllegalArgumentException(
                    "seamMissedWindowTicks must be at least 20, got " + seamMissedWindowTicks);
        }
        if (seamSwapRadius < 1 || seamSwapRadius > seamRadius - 1) {
            throw new IllegalArgumentException("seamSwapRadius must be from 1 to the send radius " + (seamRadius - 1)
                    + " (seamRadius less 1), got " + seamSwapRadius);
        }
        if (seamArrivalHoldTicks < seamTicketTimeout) {
            throw new IllegalArgumentException("seamArrivalHoldTicks must be at least seamTicketTimeout "
                    + seamTicketTimeout + ", or the hold ends before the ticket would have lapsed; got "
                    + seamArrivalHoldTicks);
        }
        if (seamRecentreChunks < 1) {
            throw new IllegalArgumentException("seamRecentreChunks must be at least 1, got " + seamRecentreChunks);
        }
        if (seamSpeedWindow < 1) {
            throw new IllegalArgumentException("seamSpeedWindow must be at least 1, got " + seamSpeedWindow);
        }
        if (grainPulseTicks < 2) {
            throw new IllegalArgumentException("grainPulseTicks must be at least 2, got " + grainPulseTicks);
        }
        if (!(grainDecoyChance >= 0 && grainDecoyChance <= 1)) {
            throw new IllegalArgumentException("grainDecoyChance must be from 0 to 1, got " + grainDecoyChance);
        }
        if (structureSpacing <= 0 || structureSpacing % 16 != 0) {
            throw new IllegalArgumentException(
                    "structureSpacing must be a positive multiple of 16, got " + structureSpacing);
        }
        // A site keeps its margin from its cell's edge so its shell lies in the cell: the cell needs room for it.
        int widest = Arrays.stream(StructureKind.values())
                .mapToInt(StructureKind::margin)
                .max()
                .orElseThrow();
        if (structureSpacing <= 2 * widest) {
            throw new IllegalArgumentException(
                    "structureSpacing " + structureSpacing + " leaves no room for a structure with margin " + widest);
        }
    }

    /**
     * How many times as fast lava burns a hull of {@code maxHull} points in {@code layer} as it does at the top. The
     * surface burns as layer 1 does, and a depth under the last entry as the last. A thin hull is spared what would
     * take it whole in less than {@link #lavaLeastSeconds}.
     */
    public float lavaTimes(int layer, float maxHull) {
        float times = lavaTimes.get(Math.clamp(layer, 1, lavaTimes.size()) - 1);
        return Math.clamp(maxHull / lavaLeastSeconds / lavaHullPerSecond, 1f, times);
    }
}
