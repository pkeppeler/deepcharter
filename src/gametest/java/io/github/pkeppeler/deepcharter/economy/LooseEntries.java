package io.github.pkeppeler.deepcharter.economy;

/** Entries that are not in the registry, to show what the balance tests say about a new one. */
public final class LooseEntries {
    private LooseEntries() {}

    public static Gain.Payout payout(String id, Often often, long dollars) {
        return new Gain.Payout(Economy.id(id), often, dollars);
    }

    public static Gain.Ware ware(String id, long dollars) {
        return new Gain.Ware(Economy.id(id), dollars);
    }

    public static Cost.Charge charge(String id, Cost.Kind kind, Often often, long dollars) {
        return new Cost.Charge(Economy.id(id), kind, often, dollars);
    }

    public static Cost.Rate rate(String id, Cost.Kind kind, long dollars) {
        return new Cost.Rate(Economy.id(id), kind, dollars);
    }
}
