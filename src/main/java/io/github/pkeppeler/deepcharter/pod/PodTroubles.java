package io.github.pkeppeler.deepcharter.pod;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * What a crew has its hands full with (#930): each hazard that asks for the pilot now says so here, and what comes of
 * itself waits until it is over. One trouble at a time. What has hold of a pod is {@link PodHolds}'s. Server only.
 */
public final class PodTroubles {
    private static final List<Predicate<PodEntity>> TROUBLES = new CopyOnWriteArrayList<>();

    private PodTroubles() {}

    /** {@code has} says whether a pod is in this trouble now. */
    public static void register(Predicate<PodEntity> has) {
        TROUBLES.add(has);
    }

    public static boolean any(PodEntity pod) {
        return TROUBLES.stream().anyMatch(has -> has.test(pod));
    }
}
