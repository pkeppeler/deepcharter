package io.github.pkeppeler.deepcharter.market;

import java.util.Locale;

/**
 * The one way the game writes a dollar figure (#1717): whole dollars with a thousands separator, the same on every
 * machine, so "$2,000" reads alike on the ore tooltip, the processor screen and the account line. A lang line keeps the
 * {@code $} and passes this as its argument; {@code tools/tests/test_money_args.py} fails a {@code $%s} line given
 * anything else.
 */
public final class Money {
    private Money() {}

    /** {@code dollars} as "2,000", for a lang line's {@code $%s}. */
    public static String format(long dollars) {
        return String.format(Locale.ROOT, "%,d", dollars);
    }
}
