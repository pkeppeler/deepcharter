package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import java.util.Arrays;

/** What the progression model does with one thing that has a price. {@link Rules} gives each entry its own. */
public sealed interface Rule {
    /** The climb pays it or is paid it. {@link Probe} holds this to be true. */
    record Counted() implements Rule {}

    /**
     * No pod that works a built layer takes it, or it lies in a layer that is not built (the Crawler's wreck, #713), so
     * nobody buys it yet. Worked out from the pods, never stated.
     */
    final class OutOfReach implements Rule {
        private OutOfReach() {}

        /** Throws for a thing that a pod of a built layer takes. */
        static OutOfReach of(Buy buy) {
            // A wreck may lie in a layer that is still to come, as the Crawler's does. A part may not.
            if (!(buy instanceof Buy.Restore)) {
                requireBuilt(buy.fromLayer());
            }
            if (buy.reachable()) {
                throw new IllegalArgumentException(buy.id() + " is in reach of a pod that works a built layer");
            }
            return new OutOfReach();
        }
    }

    /**
     * Not in the climb, and so small that it need not be: {@link LeftOut} holds that to {@link Limits}.
     *
     * @param layer where it starts to matter, a built one
     * @param most  how many of it a player pays for, or is paid for, on one dive at most, 1 or more
     */
    record Aside(int layer, double most) implements Rule {
        public Aside {
            requireBuilt(layer);
            if (!(most >= 1)) {
                throw new IllegalArgumentException("a player pays for at least one, not " + most + " of it");
            }
        }
    }

    /**
     * Pays no more than what a player gives up for it. What that is comes from the game's own data and is never stated;
     * {@link LeftOut} holds the two to each other.
     */
    final class Even implements Rule {
        private final EconomyEntry givenUp;
        private final int count;

        private Even(EconomyEntry givenUp, int count) {
            this.givenUp = givenUp;
            this.count = count;
        }

        /** The pay of a work order, for the ore it takes. Throws for a payment that is no order's. */
        static Even order(EconomyEntry pay) {
            WorkOrder order = Arrays.stream(WorkOrder.values())
                    .filter(each -> pay.id().getPath().equals("order/" + each.getSerializedName()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(pay + " is the pay of no work order"));
            return new Even(order.ore().sale(), order.quantity());
        }

        /** The catalyst that lies at a wreck, which its restore takes. Throws for anything the restore leaves. */
        static Even restoring(Chassis chassis, EconomyEntry found) {
            return HangarTuning.DEFAULT
                    .restoreCost(chassis)
                    .catalyst()
                    .filter(catalyst -> catalyst.ore().sale() == found)
                    .map(catalyst -> new Even(found, catalyst.count()))
                    .orElseThrow(
                            () -> new IllegalArgumentException("restoring a " + chassis.id() + " takes no " + found));
        }

        /** An ore bought at the catalyst shop, for the shop's price. Throws for one it does not sell. */
        static Even bought(EconomyEntry ore) {
            if (!ore.id().getPath().startsWith("ore/")) {
                throw new IllegalArgumentException("the catalyst shop sells no " + ore);
            }
            return new Even(Entries.of(ore.id().getPath().replace("ore/", "catalyst/")), 1);
        }

        /** True when {@code other} has the same given up. */
        boolean same(Even other) {
            return givenUp == other.givenUp && count == other.count;
        }

        EconomyEntry givenUp() {
            return givenUp;
        }

        int count() {
            return count;
        }

        @Override
        public String toString() {
            return "Even[" + count + " of " + givenUp + "]";
        }
    }

    /**
     * What a mistake costs, from {@code layer} down: {@link Stakes} prices it in minutes of digging. The range
     * for those is in {@code balance/limits.txt}, and {@link Questions} holds the game to it.
     */
    record Loss(int layer) implements Rule {
        public Loss {
            requireBuilt(layer);
        }
    }

    private static void requireBuilt(int layer) {
        if (layer < 1 || layer > CampaignBands.lastLayer()) {
            throw new IllegalArgumentException(
                    "layer " + layer + " is not built: the layers are 1 to " + CampaignBands.lastLayer());
        }
    }
}
