package io.github.pkeppeler.deepcharter.test.support.balance;

/** What the progression model does with one thing that has a price. {@link Rules} gives each entry its own. */
public sealed interface Rule {
    /** The climb pays it or is paid it. {@link Probe} holds this to be true. */
    record Counted() implements Rule {}

    /** No pod that works a built layer takes it, so nobody buys it yet. */
    record OutOfReach() implements Rule {}

    /**
     * Not in the climb, and so small that it need not be: {@link LeftOut} holds that to {@link Limits}.
     *
     * @param layer where it starts to matter
     * @param most  how many of it a player pays for, or is paid for, on one dive at most
     * @param inPlaceOf dollars a player gives up to be paid it, such as what the ore of a work order would have sold for
     */
    record Aside(int layer, double most, double inPlaceOf) implements Rule {
        Aside(int layer, double most) {
            this(layer, most, 0);
        }
    }

    /**
     * What a mistake costs, from {@code layer} down: {@link Stakes} prices it in minutes of digging. What those minutes
     * may be is a question of #2316.
     */
    record Loss(int layer) implements Rule {}
}
