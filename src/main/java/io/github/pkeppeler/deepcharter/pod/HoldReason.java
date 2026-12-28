package io.github.pkeppeler.deepcharter.pod;

/**
 * Why a pod's hold changed. Every verb of {@link PodCargo} that changes it takes one, and the play log counts the ore
 * and finds that went in and out by it (ADR 0231).
 */
public enum HoldReason {
    MINED,
    /** Moved in or out by a player, at the pod's screen. */
    BY_HAND,
    DUMPED,
    SOLD,
    ORDERED,
    WITHDRAWN,
    /** A Tally ate it. */
    TALLY,
    /** A Recovery unit left with it. */
    RECOVERED,
    /** Off a Recovery unit that was broken on its way out. */
    WON_BACK,
    /** The brace patched the hull with it. */
    BRACE,
    TELEPORTED,
    SALVAGED,
    SCRAPPED,
    /** A tug spilled its stores as it left the world. */
    SPILLED,
    /** The Company took the pod and left what was in it. */
    TAKEN_BACK,
    /** A tool of the pod's own, which is no ore. */
    GEAR
}
