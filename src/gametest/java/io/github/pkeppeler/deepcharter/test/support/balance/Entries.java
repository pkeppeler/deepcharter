package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The game's entries by id. In the game an entry is its feature's own, so that no other can sell at its price. */
public final class Entries {
    /** What was found: every dive asks for several, and reading the registry each time took longer than the dives. */
    private static final Map<String, EconomyEntry> FOUND = new ConcurrentHashMap<>();

    private Entries() {}

    /** The entry whose id has the path {@code path}, such as {@code hangar/tug}. */
    public static EconomyEntry of(String path) {
        return FOUND.computeIfAbsent(path, Entries::find);
    }

    private static EconomyEntry find(String path) {
        return Economy.entries().stream()
                .filter(entry -> entry.id().getPath().equals(path))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("nothing with a price is called " + path));
    }
}
