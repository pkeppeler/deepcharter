package io.github.pkeppeler.deepcharter.pod;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * What can take hold of a pod (#930): each such thing registers how to tell that it has one, so that no two of them pull
 * at the same pod. A limpet is no hold: the pod goes where it likes with one on. Server only.
 */
public final class PodHolds {
    /** One thing that takes pods. */
    public static final class Hold {
        private final Predicate<PodEntity> has;

        private Hold(Predicate<PodEntity> has) {
            this.has = has;
        }
    }

    private static final List<Hold> HOLDS = new CopyOnWriteArrayList<>();

    private PodHolds() {}

    /** {@code has} says whether the thing holds a pod now. */
    public static Hold register(Predicate<PodEntity> has) {
        Hold hold = new Hold(has);
        HOLDS.add(hold);
        return hold;
    }

    /** Whether anything but {@code own} holds {@code pod}. */
    public static boolean anyBut(Hold own, PodEntity pod) {
        return HOLDS.stream().anyMatch(hold -> hold != own && hold.has.test(pod));
    }
}
