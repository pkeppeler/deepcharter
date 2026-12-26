package io.github.pkeppeler.deepcharter.test.support;

/**
 * The environments that several test classes share on purpose: their tests run in one batch, side by side, unless the
 * constant says otherwise. Any other environment belongs to one class, and {@code tools/tests/test_environment_ids.py}
 * fails a second file that writes its id (#1383). To share one, add it here with why. The campaign world's are
 * {@link CampaignEnvironments}.
 */
public final class SharedEnvironments {
    /** Tests of the fuse boxes, breakers and lights of the colony the server built: each needs its chunks ticking. */
    public static final String COLONY_POWER_CHUNK = "deepcharter-test:colony_power_chunk";

    /**
     * Tests of the Haul Road the server's own colony was built with. A test that empties its vein or stands in its pit
     * takes a batch of its own.
     */
    public static final String COLONY_ROAD = "deepcharter-test:colony_road";

    /** Tests of the road's motor pool: each needs its bays, and issues Moles under swapped-in hangar records. */
    public static final String ROAD_POOL = "deepcharter-test:road_pool";

    /**
     * Tests that keep a pod in the town's one bay past their tick, or that need the bay to themselves (#2578). Its
     * batches hold one test ({@link TestBatches}), so none finds the places taken by another. A test that takes a place
     * there and frees it in the same tick needs no environment.
     */
    public static final String TOWN_BAY = "deepcharter-test:town_bay";

    private SharedEnvironments() {}
}
