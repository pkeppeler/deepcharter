package io.github.pkeppeler.deepcharter.pod;

/** Why a pod entered the world, left it or changed: what {@link Pods} is told, and what its play-log line says. */
public enum PodReason {
    /** A charter was given a pod: a Mole, new or from the motor pool, or a bare one for a pod it gave up. */
    ISSUED,
    /** A terminal sold it. */
    BOUGHT,
    /** A wreck was set down in the world for players to come across. */
    FOUND,
    /** An operator's command made it. */
    SPAWNED,
    RESTORED,
    TOWED_HOME,
    WRECKED,
    /** A tug was destroyed, which leaves no wreck. */
    LOST,
    /** A written-off wreck was destroyed. */
    GIVEN_UP,
    SCRAPPED,
    /** The Company took it: a tug back in its bay, a wreck delivered to it, or one that a later start handed out. */
    TAKEN_BACK,
    /** A part was fitted outside the upgrade terminal. */
    FITTED,
    /** A command or the void took it, not the mod. */
    DESTROYED
}
