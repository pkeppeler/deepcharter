package io.github.pkeppeler.deepcharter.test.support;

import java.util.Set;

/**
 * The environments whose tests may keep a pod in the town's one hangar bay past their tick (#2611); {@link TownBayGuard}
 * fails a test of any other that does. A new test takes {@link SharedEnvironments#TOWN_BAY}. An entry here is a batch
 * that holds no second test with a pod in the bay, and says why it is not that one.
 */
public final class TownBayEnvironments {
    /** One case: a charter's tug tows its wreck home and docks, over a long job that needs its batch to itself. */
    public static final String TOW_JOB = "deepcharter-test:tow_job";

    /** One case: a job's tug is sold and given back in the bay, five times over. */
    public static final String TOW_JOB_GIVEN_BACK = "deepcharter-test:tow_job_d";

    /** One case: another charter's tug docks in the bay while a job waits for its pay. */
    public static final String TOW_JOB_DOCKING = "deepcharter-test:tow_job_g";

    /** One case: a Mole lowers a wreck through the hatch, onto the bay's floor. */
    public static final String HATCH_MOLE = "deepcharter-test:hangar_hatch";

    /** One case: a tug does. */
    public static final String HATCH_TUG = "deepcharter-test:hangar_hatch_tug";

    /** One case: a tug does, with the widest wreck. */
    public static final String HATCH_BADGER = "deepcharter-test:hangar_hatch_badger";

    /** {@code TownBayGuardTest}'s: a test that may keep a pod is still failed for the one it leaves behind. */
    public static final String GUARD = "deepcharter-test:town_bay_guard_kept";

    private static final Set<String> KEEP = Set.of(
            SharedEnvironments.TOWN_BAY,
            TOW_JOB,
            TOW_JOB_GIVEN_BACK,
            TOW_JOB_DOCKING,
            HATCH_MOLE,
            HATCH_TUG,
            HATCH_BADGER,
            GUARD,
            // TugTripTest docks a tug and its tow there at the end of a drive through the campaign world, whose tests
            // must name a campaign environment. No other test of that batch comes to town.
            CampaignEnvironments.D);

    private TownBayEnvironments() {}

    static boolean mayKeep(String environment) {
        return KEEP.contains(environment);
    }
}
