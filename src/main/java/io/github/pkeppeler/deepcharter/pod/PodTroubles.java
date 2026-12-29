package io.github.pkeppeler.deepcharter.pod;

import com.google.common.collect.MapMaker;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * What a crew has its hands full with (#930): each hazard that asks for the pilot now says so here, and what comes of
 * itself waits until it is over. One trouble at a time. A trouble counts for a minute at most from when it began: one
 * that a crew lives with, such as a crack they leave open, holds nothing off for ever. What has hold of a pod is
 * {@link PodHolds}'s. Server only.
 */
public final class PodTroubles {
    /** Ticks from its beginning in which a trouble counts. */
    public static final int MOST_TICKS = 1200;

    /** Ticks between two looks at a pod's troubles, by which it is known when each began. */
    private static final int LOOK_TICKS = 10;

    private static final class Trouble {
        private final Predicate<PodEntity> has;
        /** When it began for each pod that is in it, in game time. */
        private final Map<PodEntity, Long> since = new MapMaker().weakKeys().makeMap();

        private Trouble(Predicate<PodEntity> has) {
            this.has = has;
        }

        /** Whether {@code pod} is in it, and not for too long; notes when it began and that it is over. */
        private boolean look(PodEntity pod) {
            if (!has.test(pod)) {
                since.remove(pod);
                return false;
            }
            long now = pod.level().getGameTime();
            return now - since.computeIfAbsent(pod, begins -> now) < MOST_TICKS;
        }
    }

    private static final List<Trouble> TROUBLES = new CopyOnWriteArrayList<>();

    private PodTroubles() {}

    static void init() {
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, pod -> {
            if (pod.tickCount % LOOK_TICKS == 0) {
                TROUBLES.forEach(trouble -> trouble.look(pod));
            }
        });
    }

    /** {@code has} says whether a pod is in this trouble now. */
    public static void register(Predicate<PodEntity> has) {
        TROUBLES.add(new Trouble(has));
    }

    public static boolean any(PodEntity pod) {
        return TROUBLES.stream().anyMatch(trouble -> trouble.look(pod));
    }
}
