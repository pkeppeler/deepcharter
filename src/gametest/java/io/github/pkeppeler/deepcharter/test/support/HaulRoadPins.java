package io.github.pkeppeler.deepcharter.test.support;

/**
 * Whether the worlds a client GameTest run creates get the Haul Road (#2200). Generating its chunks takes about as long
 * again as the rest of a new world, which every client test world would pay against CI's five-minute jobs, so they go
 * without it ({@code test/mixin/ColonyRoadSkipMixin}) unless a class turns this on. Server GameTests always build it.
 */
public final class HaulRoadPins {
    /** Set before the world is created, by a client class that needs the road, and off again after. */
    public static volatile boolean built;

    private HaulRoadPins() {}
}
