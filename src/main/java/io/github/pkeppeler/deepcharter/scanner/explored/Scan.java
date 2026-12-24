package io.github.pkeppeler.deepcharter.scanner.explored;

/** What a pod's scanner reads in one go, on its way into the map of a player aboard, a part each tick. */
sealed interface Scan permits SheetScan, BoxScan {
    /** Whether all of it is in the map. */
    boolean done();
}
