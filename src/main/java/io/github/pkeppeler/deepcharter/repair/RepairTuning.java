package io.github.pkeppeler.deepcharter.repair;

/**
 * Tunables for the repair feature, read as {@code RepairTuning.DEFAULT.thing()}. Item prices (issue 210, each with its rationale) live in
 * {@link Consumable}.
 *
 * @param repairCostPerHp   dollars for each hull point the station repairs. The original's $15 was for a 10 point hull; ours is
 *                          100 points, and $1 makes a full repair of the stock hull cost less than an early run's $115
 * @param itemCooldownTicks ticks before the same item can be used again (the original's half second)
 * @param reserveLitres     litres the Reserve Fuel Tank adds (the original's 25)
 * @param nanobotHp         hull points the Hull Nanobots MK 1 add (the original's 30)
 * @param dynamiteRadius    the dynamite clears blocks within this many of the pod's feet row on each axis, so 1 is 3 x 3 x 3 and 1 slab under
 *                          the pod
 * @param plasticRadius     the same for the plastic explosives, so 2 is 5 x 5 x 5 and 2 slabs under the pod
 * @param quantumScatter    blocks, at most, that the Quantum Teleporter lands from the destination ("results may vary")
 * @param chargeFuseTicks   ticks from setting a blasting charge to its blast (3 s: time to climb clear, not time to wait)
 * @param chargeDepth       slab rows below the pod that a blasting charge clears: 4 since issue 1458, deeper than the plastic explosives
 *                          reach below a pod, and no wider than the bore, because a wider chamber is more air for the liner to ring
 * @param chargeSideDepth   slabs along the facing that a blasting charge set sideways clears: 2 (#1613, ADR 0121)
 * @param chargeDamage      hull points a pod takes from a blast that touches it; less with distance
 * @param chargeReach       blocks from the blast, at most, that a pod is hurt; the damage falls to 0 there
 * @param shapedDepth       slab rows below the pod, at most, that a shaped charge clears down a Company rock column: 12, the three
 *                          blasting charges it replaces
 * @param shapedSideDepth   slabs along the facing, at most, that a shaped charge set sideways clears: 8, as ADR 0052
 *                          first set the downward run (#1613)
 * @param arrivalTicketTicks ticks a teleporter's hold on its landing chunk lasts, counted as
 *                          {@link RepairRegistry#TELEPORT_ARRIVAL} says (#1353)
 * @param dropFuseTicks     ticks from a dropped charge landing to its blast: 2 s, the user's pick (#1644), time
 *                          for a hovering pilot to climb out of {@code chargeReach}
 * @param looseWidth        cells across the face of a blasting or shaped charge that no pod sets, dropped or set
 *                          by hand: 2, a Mole's bore square (#1644, #1656)
 * @param nanobotMk2Hp      hull points the MK 2 nanobots add (#1671): 80, a quarter of a tier 2 hull's 300
 * @param nanobotMk3Share   the share of the pod's max hull the MK 3 nanobots add (#1671): a half, so they grow with
 *                          the hull part, 250 on a tier 3 hull and 400 on a tier 4
 * @param creatureDamage health a creature at a charge's blast takes, less with distance as a pod's hull does (#923): 8,
 *                       a thrown charge's to a person, so a drifter's 4 goes within half the reach
 */
public record RepairTuning(
        long repairCostPerHp,
        int itemCooldownTicks,
        float reserveLitres,
        float nanobotHp,
        int dynamiteRadius,
        int plasticRadius,
        double quantumScatter,
        int chargeFuseTicks,
        int chargeDepth,
        int chargeSideDepth,
        float chargeDamage,
        double chargeReach,
        int shapedDepth,
        int shapedSideDepth,
        int arrivalTicketTicks,
        int dropFuseTicks,
        int looseWidth,
        float nanobotMk2Hp,
        float nanobotMk3Share,
        float creatureDamage) {
    public static final RepairTuning DEFAULT =
            new RepairTuning(1L, 10, 25f, 30f, 1, 2, 8.0, 60, 4, 2, 20f, 3.0, 12, 8, 100, 40, 2, 80f, 0.5f, 8f);
}
