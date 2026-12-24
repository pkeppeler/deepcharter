package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;

/** What the progression model does with one thing that has a price. {@link Rules} gives each entry its own. */
public sealed interface Rule {
    /** The climb pays it or is paid it. {@link Probe} holds this to be true. */
    record Counted() implements Rule {}

    /** No pod that works a built layer takes it, so nobody buys it yet. Worked out from the pods, never stated. */
    final class OutOfReach implements Rule {
        private OutOfReach() {}

        /** Throws for a thing that a pod of a built layer takes. */
        static OutOfReach of(Buy buy) {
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
     * @param most  how many of it a player pays for, or is paid for, on one dive at most, above 0
     */
    record Aside(int layer, double most) implements Rule {
        public Aside {
            requireBuilt(layer);
            if (!(most > 0)) {
                throw new IllegalArgumentException(
                        "a player pays for more than " + most + " of it, or it has no price");
            }
        }
    }

    /**
     * Pays no more than what a player gives up for it, such as a work order that pays what its ore would have sold for.
     * {@link LeftOut} holds the two to each other.
     *
     * @param givenUp what they give up, itself a thing with a price
     * @param count   how many of that
     */
    record Even(EconomyEntry givenUp, int count) implements Rule {}

    /**
     * What a mistake costs, from {@code layer} down: {@link Stakes} prices it in minutes of digging. What those minutes
     * may be is a question of #2316.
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
