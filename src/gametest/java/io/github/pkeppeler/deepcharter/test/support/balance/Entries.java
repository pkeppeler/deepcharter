package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;

/** The game's entries by id. In the game an entry is its feature's own, so that no other can sell at its price. */
public final class Entries {
    private Entries() {}

    /** The entry whose id has the path {@code path}, such as {@code hangar/tug}. */
    public static EconomyEntry of(String path) {
        return Economy.entries().stream()
                .filter(entry -> entry.id().getPath().equals(path))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("nothing with a price is called " + path));
    }
}
