package io.github.pkeppeler.deepcharter.scanner;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;

/**
 * Tunables for the scanner feature, read as {@code ScannerTuning.DEFAULT.thing()}.
 *
 * <p>How the minimap looks (its colours, cell size and margin) is the client UI theme's, {@code theme/scanner.json}.
 *
 * @param areas the area each tier covers, tier 1 first (#1507). Each is fitted to a whole-pixel zoom step of the
 *     cockpit's 98 by 82 window, so its cells fill the window or overhang it evenly ({@code
 *     ScannerWindowFillClientTest}): tier 1 at 8 px a cell, tiers 2 and 3 at 2, tiers 4 and 5 at 1
 * @param lavaTier the lowest scanner tier that marks lava (the thermal tier); below it lava reads as open space, like
 *     air
 * @param lavaMargin how many blocks beyond the edge of the pod's bore the thermal tier looks for lava on either side of
 *     the slice's plane. The bore is wider than the one-block plane, so the plane alone misses most of the lava a pod
 *     touches (PR 287); the reach is {@link #lavaSpread(Chassis)}
 * @param cavityTier the lowest scanner tier that senses a cavity under the pod (#1392): the gap the drill would break
 *     through into within the rows its area reaches below the feet, drawn with the fall's depth, and the {@code VOID
 *     BELOW} line when the next landing is hard ({@code VoidBelow.sensedGaps}, {@code VoidBelow.reach})
 * @param gasTier the lowest scanner tier that shows gas pockets; below it they read as the rock they look like
 * @param findGlintTier the lowest scanner tier that glints at a find (#1659): "something's here"; below it a find reads
 *     as its host rock
 * @param findKindTier the lowest scanner tier that names a find's kind and draws it as the find it is
 * @param crossTier the lowest scanner tier that scans a second sheet, at right angles to the one the cockpit shows
 *     (#2291); only the explored map shows it
 * @param allRoundTier the lowest scanner tier that scans its whole area round the pod, not a sheet of it (#2291). It
 *     tells everything apart, so what it shows of a block follows from the block alone ({@code Reading.allRound})
 * @param rescanTicks client ticks between rescans
 */
public record ScannerTuning(
        List<ScanArea> areas,
        int lavaTier,
        int lavaMargin,
        int cavityTier,
        int gasTier,
        int findGlintTier,
        int findKindTier,
        int crossTier,
        int allRoundTier,
        int rescanTicks) {
    // #1507: tier 1 is 13 blocks across, and each tier above takes the range the tier below it had before. Tier 4 is
    // the old tier 3 one column and row wider, so it fills the window at 1 px; tier 5 keeps the old tier 4. Measured
    // in mechanics.md.
    public static final ScannerTuning DEFAULT = new ScannerTuning(
            List.of(
                    new ScanArea(6, 2, 8),
                    new ScanArea(24, 8, 32),
                    new ScanArea(36, 12, 48),
                    new ScanArea(49, 16, 65),
                    new ScanArea(72, 24, 96)),
            2,
            1,
            2,
            3,
            2,
            3,
            4,
            5,
            5);

    public ScannerTuning {
        areas = List.copyOf(areas);
        if (cavityTier < 1 || cavityTier > ComponentTrack.SCANNER.maxTier()) {
            throw new IllegalArgumentException(
                    "cavityTier must be 1 to " + ComponentTrack.SCANNER.maxTier() + ", got " + cavityTier);
        }
        if (findKindTier < findGlintTier) {
            throw new IllegalArgumentException("a scanner names a find's kind no earlier than it glints at one");
        }
        if (allRoundTier < Math.max(Math.max(lavaTier, gasTier), findKindTier)) {
            throw new IllegalArgumentException("a scanner that scans all round tells lava, gas and finds apart");
        }
        if (areas.size() != ComponentTrack.SCANNER.maxTier()) {
            throw new IllegalArgumentException("a scanner needs an area for each of its "
                    + ComponentTrack.SCANNER.maxTier() + " tiers, got " + areas.size());
        }
    }

    /** The area a scanner of {@code tier} covers; tier 0 is no scanner and has none, so it throws. */
    public ScanArea area(int tier) {
        return areas.get(ComponentTrack.SCANNER.requirePartTier(tier) - 1);
    }

    /**
     * How many blocks either side of the plane the thermal tier looks for lava for a pod of {@code chassis}: the most its bore reaches from
     * the plane's block (half the bore's width, the pod being centred in it) and {@link #lavaMargin} beyond. 2 for the Mole and the Prospector.
     */
    public int lavaSpread(Chassis chassis) {
        return chassis.boreWidth() / 2 + lavaMargin;
    }

    public boolean showsLava(int tier) {
        return tier >= lavaTier;
    }

    public boolean sensesCavities(int tier) {
        return tier >= cavityTier;
    }

    public boolean showsGas(int tier) {
        return tier >= gasTier;
    }

    public boolean glintsAtFinds(int tier) {
        return tier >= findGlintTier;
    }

    public boolean namesFinds(int tier) {
        return tier >= findKindTier;
    }

    public boolean scansAcross(int tier) {
        return tier >= crossTier;
    }

    public boolean scansAllRound(int tier) {
        return tier >= allRoundTier;
    }
}
