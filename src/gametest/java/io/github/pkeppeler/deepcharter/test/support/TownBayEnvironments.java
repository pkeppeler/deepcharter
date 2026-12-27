package io.github.pkeppeler.deepcharter.test.support;

import java.util.Set;

/**
 * The environments, and the one test, that may keep a pod in the town's one hangar bay past their tick (#2611): {@link
 * TownBayGuard} fails any other test that does. A new test takes {@link SharedEnvironments#TOWN_BAY}. The ones of
 * one case each were batches of one before there was a TOWN_BAY, which is all it would give them.
 */
public final class TownBayEnvironments {
    /** One case: a charter's tug tows its wreck home and docks, to be paid for the job. */
    public static final String TOW_JOB = "deepcharter-test:tow_job";

    /** One case: three charters' pilots stand at the hangar over their jobs, so it issues them their Moles. */
    public static final String TOW_JOB_REOPENED = "deepcharter-test:tow_job_b";

    /** One case: a job's tug is sold and given back in the bay, five times over. */
    public static final String TOW_JOB_GIVEN_BACK = "deepcharter-test:tow_job_d";

    /** One case: another charter's tug docks in the bay while a job waits for its pay. */
    public static final String TOW_JOB_DOCKING = "deepcharter-test:tow_job_g";

    /** One case: a Mole lowers a wreck through the hatch, onto the bay's floor. */
    public static final String HATCH_MOLE = "deepcharter-test:hangar_hatch";

    /** One case: a tug does. */
    public static final String HATCH_TUG = "deepcharter-test:hangar_hatch_tug";

    /** One case: a tug does, with the widest and tallest wreck. */
    public static final String HATCH_WIDEST = "deepcharter-test:hangar_hatch_badger";

    /** One case: its pilot drives through the town for as long as it runs, so the hangar issues them their Mole. */
    public static final String SERVICE_APRON = "deepcharter-test:service_apron";

    /** {@code TownBayGuardTest}'s: a test that may keep a pod is still failed for one it leaves behind. */
    public static final String GUARD = "deepcharter-test:town_bay_guard_kept";

    private static final Set<String> KEEP = Set.of(
            SharedEnvironments.TOWN_BAY,
            TOW_JOB,
            TOW_JOB_REOPENED,
            TOW_JOB_GIVEN_BACK,
            TOW_JOB_DOCKING,
            HATCH_MOLE,
            HATCH_TUG,
            HATCH_WIDEST,
            SERVICE_APRON,
            GUARD);

    /**
     * The one trip of {@code TugTripTest} that docks a tug and its tow in the bay, by its test id: it drives through
     * the campaign world, whose tests must name a campaign environment, and the others of that batch keep nothing in
     * town.
     */
    private static final String DOCKING_TRIP =
            "deepcharter-test:tug_trip_test_a_stock_tug_brings_adry_mole_with_afull_hold_up_from_layer_ones_floor";

    private TownBayEnvironments() {}

    static boolean mayKeep(String test, String environment) {
        return KEEP.contains(environment) || test.equals(DOCKING_TRIP);
    }
}
