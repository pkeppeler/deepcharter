package io.github.pkeppeler.deepcharter.fuel;

import java.util.List;

/**
 * Tunables for the fuel feature, read as {@code FuelTuning.DEFAULT.thing()}. What a fuel item gives is data
 * ({@code pod_fuel/<item>.json}), not a tunable.
 *
 * @param pricePerLitre dollars the pump charges for one litre (the original's price)
 * @param purchaseSteps the litres of the pump screen's buy buttons, besides FILL
 * @param reserveLitres what a reserve tank adds to the tank, and what it holds when it rescues a stranded pod
 * @param solidStack    how many of a solid fuel (coal, charcoal, biofuel) stack: a stack of 64 was 128 L in one slot
 * (#1280)
 * @param weight        what a solid fuel weighs, in pod units, so a pack of it slows a person and cuts a pod's lift as
 * ore does
 * @param can           what a fuel can holds and weighs (#2275)
 * @param soot          the fouling of the engine by solid fuel
 * @param returnGauge   when the return gauge's tier 2 chimes (#1275)
 */
public record FuelTuning(
        long pricePerLitre,
        List<Integer> purchaseSteps,
        float reserveLitres,
        int solidStack,
        Weight weight,
        Can can,
        Soot soot,
        Return returnGauge) {
    public static final FuelTuning DEFAULT = new FuelTuning(
            1,
            List.of(1, 5, 10),
            25f,
            16,
            new Weight(0.6f, 0.4f, 0.5f),
            new Can(10f, 1f, 0.7f),
            new Soot(3f, 12f, 0.5f, 0.5f, 0.3f, 2f, 10, 1200, 11f),
            new Return(0.25f, 0.5f));

    /**
     * The return gauge's point-of-no-return chime (#1275). It chimes once as the tank falls to {@code chimeHeadroom}
     * over the fuel the climb home takes, and again only after the tank has been back over {@code rearmHeadroom} (a
     * refuel, or a climb that shrank the mark), so it never chatters on a tank that wavers about the line. A quarter
     * over the mark leaves a pilot who turns at once the slack of a slow start, a wrong turn or a few more slabs.
     *
     * @param chimeHeadroom the share over the mark at and under which it chimes
     * @param rearmHeadroom the share over the mark the tank must pass before it chimes again
     */
    public record Return(float chimeHeadroom, float rearmHeadroom) {
        public Return {
            if (!(chimeHeadroom > 0 && rearmHeadroom > chimeHeadroom)) {
                throw new IllegalArgumentException(
                        "the chime must sound over the mark and re-arm above where it sounds, got " + chimeHeadroom
                                + ", " + rearmHeadroom);
            }
        }
    }

    /**
     * The fuel can. It holds one stock tank. Full it weighs 8, more than the lightest ore (5) and about twice what coal
     * weighs a litre: a spare one in the pack costs a pilot ore on every trip, so it is what a person brings down and
     * not a cheap second tank. Empty it is too light to slow anyone.
     *
     * @param litres       what it holds, whole litres so that a fill is a whole price
     * @param emptyMass    its own mass, in pod units
     * @param massPerLitre the mass of each litre in it
     */
    public record Can(float litres, float emptyMass, float massPerLitre) {
        public Can {
            if (!(litres >= 1 && litres == Math.rint(litres) && emptyMass > 0 && massPerLitre > 0)) {
                throw new IllegalArgumentException("a can holds whole litres and weighs something, got " + litres
                        + " L, " + emptyMass + " and " + massPerLitre + " a litre");
            }
        }

        /** What it holds, as a player reads it. */
        public int shownLitres() {
            return (int) litres;
        }

        public float fullMass() {
            return emptyMass + litres * massPerLitre;
        }
    }

    /** Mass of one item of each solid fuel. */
    public record Weight(float coal, float charcoal, float biofuel) {
        public Weight {
            if (!(coal > 0 && charcoal > 0 && biofuel > 0)) {
                throw new IllegalArgumentException(
                        "a solid fuel must weigh something, got " + coal + ", " + charcoal + ", " + biofuel);
            }
        }
    }

    /**
     * What soot does. A litre of fuel adds its fuel's {@code soot} (data, {@code pod_fuel/*.json}) litres of soot as it
     * burns. Up to the grace nothing happens. From the grace to the limp limit the engine loses output and burns more,
     * in a straight line. At the limit it is in limp mode (never stopped, so a pod deep down can always climb home).
     *
     * @param graceLitres      the soot the engine takes before it loses anything: the readout and the first line come
     *                         here
     * @param limpLitres       the soot at which the engine drops to limp mode, which only a service at the colony ends
     * @param lossAtLimit      the share of top speed and climb speed lost just under the limit
     * @param extraBurnAtLimit the extra share of fuel burned just under the limit
     * @param limpOutput       the share of top speed and climb speed left in limp mode
     * @param limpBurn         how many times the clean burn the engine burns in limp mode
     * @param servicePerLitre  dollars the repair station charges to clear a litre of soot
     * @param scrapeTicks      ticks the free flue scrape at the colony's repair station takes (a minute)
     * @param scrapeLeavesLitres the soot a flue scrape leaves: under the limp limit, so the pod launches, and over the
     *                         grace, so it is still slow until it is serviced
     */
    public record Soot(
            float graceLitres,
            float limpLitres,
            float lossAtLimit,
            float extraBurnAtLimit,
            float limpOutput,
            float limpBurn,
            long servicePerLitre,
            int scrapeTicks,
            float scrapeLeavesLitres) {
        public Soot {
            if (!(graceLitres >= 0 && limpLitres > graceLitres)) {
                throw new IllegalArgumentException(
                        "the limp limit must come after the grace: " + graceLitres + ", " + limpLitres);
            }
            if (!(lossAtLimit > 0 && lossAtLimit < 1 && extraBurnAtLimit > 0)) {
                throw new IllegalArgumentException("bad soot loss: " + lossAtLimit + ", " + extraBurnAtLimit);
            }
            if (!(limpOutput > 0 && limpOutput < 1 - lossAtLimit + 1e-6 && limpBurn >= 1 + extraBurnAtLimit)) {
                throw new IllegalArgumentException(
                        "limp mode must be the worst of the engine, but still move: " + limpOutput + ", " + limpBurn);
            }
            if (servicePerLitre < 1) {
                throw new IllegalArgumentException("a litre of soot must cost at least $1, got " + servicePerLitre);
            }
            if (scrapeTicks < 1 || !(scrapeLeavesLitres > graceLitres && scrapeLeavesLitres < limpLitres)) {
                throw new IllegalArgumentException(
                        "a flue scrape takes time and leaves the engine between the grace and the limit, got "
                                + scrapeTicks + " ticks, " + scrapeLeavesLitres + " L");
            }
        }
    }

    public FuelTuning {
        if (pricePerLitre < 1) {
            throw new IllegalArgumentException("the price of a litre must be at least $1, got " + pricePerLitre);
        }
        purchaseSteps = List.copyOf(purchaseSteps);
        if (purchaseSteps.stream().anyMatch(step -> step < 1)) {
            throw new IllegalArgumentException("every purchase step must be at least 1 litre, got " + purchaseSteps);
        }
        if (solidStack < 1 || solidStack > 64) {
            throw new IllegalArgumentException("a solid fuel stack is 1 to 64, got " + solidStack);
        }
        if (!(reserveLitres > 0)) {
            throw new IllegalArgumentException("the reserve must hold some litres, got " + reserveLitres);
        }
    }
}
