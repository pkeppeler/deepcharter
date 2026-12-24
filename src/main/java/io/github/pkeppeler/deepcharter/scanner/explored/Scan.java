package io.github.pkeppeler.deepcharter.scanner.explored;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** What a pod's scanner reads in one go, on its way into the map of a player aboard, a part each tick. */
sealed interface Scan permits SheetScan, BoxScan {
    /** The level the pod was in when the scan began. */
    ResourceKey<Level> level();

    /** Whether all of it is in the map. */
    boolean done();
}
