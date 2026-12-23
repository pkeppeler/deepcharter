package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.pod.PodEntity;

/**
 * Which parts of the explored map a pod shows: the one place that decides it. What is remembered never depends on it.
 *
 * @param memory    the large view shows everything explored, in the side view along the way the pod faces
 * @param fromAbove the view from above, and all three views linked
 * @param outlines  explored space near a side view's cut is outlined, with its distance
 */
public record MapFeatures(boolean memory, boolean fromAbove, boolean outlines) {
    /** Until the add-ons are sold (#2264), this system property turns all of it on, for a look at the plain version. */
    public static final String TRIAL_PROPERTY = "deepcharter.exploredMap";

    /** What {@code pod} shows. Both sides ask it: the server sends nothing that the pod does not show. */
    public static MapFeatures of(PodEntity pod) {
        boolean trial = Boolean.getBoolean(TRIAL_PROPERTY) && pod.isAlive();
        return new MapFeatures(trial, trial, trial);
    }
}
