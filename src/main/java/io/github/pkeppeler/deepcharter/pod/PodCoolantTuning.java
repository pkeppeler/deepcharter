package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;

/**
 * Tunables for the coolant part (#1666), read as {@code PodCoolantTuning.DEFAULT.thing()}. The part's price is {@code
 * UpgradeTuning}'s; a canister's is here, since the pump sells it, not the upgrade terminal.
 *
 * @param quenchesPerCanister lava cells one canister quenches, above 0
 * @param canisterPrice       dollars a canister costs at the pump, above 0
 * @param aheadEveryTicks     how often a drilling pod with a reach ahead looks at the rock ahead, in ticks, above 0
 * @param aheadCost           quenches a lava cell ahead of the drill spends, 1 or more: lava that might never have
 *                            reached the shaft is dearer to stop than lava touching the hull
 * @param tiers               one entry for each part tier from 1, as many as {@link ComponentTrack#COOLANT} has
 */
public record PodCoolantTuning(
        int quenchesPerCanister, long canisterPrice, int aheadEveryTicks, int aheadCost, List<Tier> tiers) {
    /**
     * What one tier of the coolant system does.
     *
     * @param canisters  how many canisters its rack holds, above 0
     * @param primeTicks ticks lava must touch the hull before the nozzles fire, 0 or more: the burn a contact costs
     * @param slabsAhead slabs of the bore ahead, the one the drill bores first, whose lava it quenches before the
     *                   drill opens them; 0 for none
     */
    public record Tier(int canisters, int primeTicks, int slabsAhead) {
        public Tier {
            if (canisters < 1 || primeTicks < 0 || slabsAhead < 0) {
                throw new IllegalArgumentException(
                        "a coolant tier needs a canister, a prime of 0 or more and a reach of 0 or more, got "
                                + canisters + ", " + primeTicks + ", " + slabsAhead);
            }
        }
    }

    /**
     * (A) A canister quenches 8 cells, about two lava contacts of a Mole, at $30, a quarter of a stock layer 1 run
     * (EconomyAffordabilityTest). A cell ahead costs a quench, as one at the hull. Tier 1 holds 1 canister and fires
     * after half a second of contact (5 hull at 10 a second); tier 2, the best a Mole takes, holds 2, fires after a
     * quarter second and quenches the slab the drill bores; tier 3, a Prospector's, holds 3, fires at once and quenches
     * that slab and the 2 past it. The racks are small on purpose: a tier 2 rack runs dry in about half the bores of
     * layer 1 (mechanics.md), so a pilot carries the liner too or turns back.
     */
    public static final PodCoolantTuning DEFAULT =
            new PodCoolantTuning(8, 30L, 10, 1, List.of(new Tier(1, 10, 0), new Tier(2, 5, 1), new Tier(3, 0, 3)));

    public PodCoolantTuning {
        tiers = List.copyOf(tiers);
        if (quenchesPerCanister < 1 || canisterPrice < 1 || aheadEveryTicks < 1 || aheadCost < 1) {
            throw new IllegalArgumentException(
                    "a canister quenches and costs above 0, and the look ahead runs every tick or less often");
        }
        if (tiers.size() != ComponentTrack.COOLANT.maxTier()) {
            throw new IllegalArgumentException("the coolant system has " + ComponentTrack.COOLANT.maxTier()
                    + " part tiers, the tuning has " + tiers.size());
        }
    }

    /** What the coolant system does at {@code tier}, 1 or more. */
    public Tier tier(int tier) {
        ComponentTrack.COOLANT.requirePartTier(tier);
        return tiers.get(tier - 1);
    }
}
