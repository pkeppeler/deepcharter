package io.github.pkeppeler.deepcharter.economy;

/** How often one entry can be paid at most, or for a thing that is kept, how often it is worth paying for. */
public enum Often {
    ONCE_A_CHARTER,
    ONCE_A_PLAYER,
    NO_LIMIT;

    /** True for what a player does once and then has behind them. */
    public boolean once() {
        return switch (this) {
            case ONCE_A_CHARTER, ONCE_A_PLAYER -> true;
            case NO_LIMIT -> false;
        };
    }
}
