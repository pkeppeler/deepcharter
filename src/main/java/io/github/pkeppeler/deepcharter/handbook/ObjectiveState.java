package io.github.pkeppeler.deepcharter.handbook;

/**
 * The states that decide the objective line (ADR 0208), checked in this order: the first that holds for a player has
 * the line, or has no line. {@link ObjectiveLine#decide} is each one's case.
 */
public enum ObjectiveState {
    /** A spectator: no line. */
    SPECTATOR,
    /** On no charter and not walked yet: the keys that walk and look, once ever (#2296). */
    WALK,
    /** On no charter: the steps that come before one, then sign on. */
    NO_CHARTER,
    /** A rider who does not drive: no line. */
    PASSENGER,
    DRIVING_DRY,
    /** On the first tow, whose steps {@code TowObjective} names (ADR 0214). */
    TOW_JOB,
    /** Driving a tug with a wrecked Mole to bring home. */
    TUG,
    /*
     * The road's steps (#2201, ADR 0213): a player whose first Mole is at the motor pool, or will be, until it stands
     * in the lit town.
     */
    /** No can, and a Mole never fuelled: the broken hauler has one. */
    ROAD_HAULER,
    /** A can to pour into the Mole. */
    ROAD_FUEL,
    /** A fuelled Mole to climb into. */
    ROAD_BOARD,
    /** Aboard by the old shaft, without a haul that pays yet. */
    ROAD_DRILL,
    /** In the shaft with a haul that pays, or the vein empty. */
    ROAD_FLY_OUT,
    /** To Prosperity, and the fuse into its breaker. */
    ROAD_TOWN,
    /** Below, with the low-fuel tone sounding and fuel in the pack. */
    DRIVING_LOW_CARRYING,
    /** Below, with the low-fuel tone sounding. */
    DRIVING_LOW,
    /**
     * A pod on the cable of the pod they drive, or of their own tug while they are on foot, has fallen out of the
     * cable's reach: before any line that takes it for towed or sends them for another, after the low-fuel tone's
     * (#2590).
     */
    TOW_STUCK,
    /** Below, with a full hold. */
    DRIVING_HOLD_FULL,
    /** Driving a pod with another on its cable, away from home. */
    TOWING,
    /** In a tug with nothing on its cable while a pod of the charter needs a tow: fetch it (#2339). */
    TUG_RESCUE,
    /** Driving a tug while their Mole, no wreck, is below or away. */
    TUG_TO_MOLE,
    DRIVING_NEVER_FLOWN,
    DRIVING_NEVER_DRILLED,
    /** In town with a damaged hull: sell what is aboard, then repair, before anything else is bought. */
    REPAIR_IN_TOWN,
    /** In town, below half a tank. */
    LOW_IN_TOWN,
    FOOT_WRECK,
    /** Out of the tug at a pod to fetch: hook it up, then get back in (#2339). */
    FOOT_RESCUE,
    FOOT_DRY,
    /** By their own tug in the bay, back from a trip with nothing on its cable: it docks once boarded (#2590). */
    FOOT_TUG_HOME,
    /**
     * In PROSPECTOR-0002's bay with her gone, and no Prospector of their crew's: the way to another (#2648). Before the
     * lines that send a sound player elsewhere, since it is told where they stand.
     */
    EMPTY_BAY,
    /**
     * On foot out of the colony near a crew's pod bigger than a Mole, with their own Mole away or gone: that pod has
     * the line (#2736). In town the hangar, the fuses and the open steps keep it.
     */
    CREW_POD,
    /** Their Mole is gone. */
    FOOT_NO_MOLE,
    FOOT_MOLE_AWAY,
    /** A shut building's fuse in the pack, in a lit town or above it: put it in (#2303). */
    BUILDING_FUSE,
    /** Their own Mole has no scanner though the crew has fitted one: earn, sell, buy (#2284). */
    BARE_MOLE,
    /**
     * In layer 6 and has lately read Roz's chalk: the way to her Crawler (#713), which nobody of their crew has found
     * yet. After all that is about their own pod and their crew's, before the open steps.
     */
    CRAWLER_BELOW,
    OPEN_STEP,
    /** With no step open, and the crew's last Prospector scrapped: the way to another (#2648). */
    NEXT_PROSPECTOR,
    /** Out of layer 6, with no step open, having read Roz's chalk there: the way to her Crawler (#713). */
    NEXT_CRAWLER,
    /** With no step open, in a world started late: what its stage was started for (#2345). */
    LATE_START,
    NOTHING
}
