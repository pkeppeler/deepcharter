package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import java.util.HashMap;
import java.util.Map;

/**
 * What the progression model takes each thing with a price to cost or pay: the game's own dollars, but for those a
 * question changes. Every price the model uses is read here, so a probe can change any one of them.
 *
 * @param changed the dollars of the entries that differ from the game's
 */
public record Prices(Map<EconomyEntry, Double> changed) {
    /** The game's own. */
    public static final Prices AS_THEY_ARE = new Prices(Map.of());

    public Prices {
        changed = Map.copyOf(changed);
    }

    public double of(EconomyEntry entry) {
        return changed.getOrDefault(entry, (double) entry.dollars());
    }

    /** How many times the game's own dollars {@code entry} is here: for a price that grows with depth from it. */
    double times(EconomyEntry entry) {
        return of(entry) / entry.dollars();
    }

    /** These with {@code entry} at {@code dollars}. */
    public Prices with(EconomyEntry entry, double dollars) {
        Map<EconomyEntry, Double> more = new HashMap<>(changed);
        more.put(entry, dollars);
        return new Prices(more);
    }
}
