package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;

/**
 * Which parts of the explored map a pod shows: the one place that decides it. What is remembered never depends on it.
 *
 * @param memory    the large view shows everything explored, in the side view along the way the pod faces
 * @param fromAbove the view from above, and all three views linked
 * @param outlines  explored space near a side view's cut is outlined, with its distance
 * @param crew      what the rest of the player's charter explored, where they are, and the waypoints they share
 * @param xray      the explored mine in 3D (#2292)
 */
public record MapFeatures(boolean memory, boolean fromAbove, boolean outlines, boolean crew, boolean xray) {
    /**
     * What {@code pod} shows, by its map parts. Both sides ask it: the server sends nothing that the pod does not show.
     * Each part works over the one before it, so one whose part below is gone shows nothing.
     */
    public static MapFeatures of(PodEntity pod) {
        boolean memory = PodComponents.effectiveTier(pod, ComponentTrack.MAP_MEMORY) > 0;
        boolean fromAbove = memory && PodComponents.effectiveTier(pod, ComponentTrack.MAP_ABOVE) > 0;
        boolean outlines = fromAbove && PodComponents.effectiveTier(pod, ComponentTrack.MAP_OUTLINES) > 0;
        return new MapFeatures(
                memory,
                fromAbove,
                outlines,
                outlines && PodComponents.effectiveTier(pod, ComponentTrack.MAP_CREW) > 0,
                fromAbove && PodComponents.effectiveTier(pod, ComponentTrack.MAP_XRAY) > 0);
    }
}
