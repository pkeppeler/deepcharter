package io.github.pkeppeler.deepcharter.pod;

import com.google.common.collect.MapMaker;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * What a crew has its hands full with (#930): each hazard that asks for the pilot now says so here, and what comes of
 * itself waits until it is over. One trouble at a time. A trouble counts until a minute after it
 * began, however often it comes and goes in that time: one that a crew lives with, such as a crack they leave open,
 * holds nothing off for ever. One that costs them all the while counts for as long as it lasts. Nor does one that has
 * settled count again before it has been gone for a while: to get out of a pod beside a fall of lava and in again is
 * no new trouble. What has hold of a pod is {@link PodHolds}'s. Server only.
 */
public final class PodTroubles {
    /** Ticks from its beginning in which a trouble counts, unless it is a costly one. */
    public static final int MOST_TICKS = 1200;
    /** Ticks a trouble has to be gone before it can begin anew. */
    public static final int GONE_TICKS = 600;

    /** Ticks between two looks at a pod's troubles, by which it is known when each began. */
    private static final int LOOK_TICKS = 10;

    /**
     * One time a pod was in a trouble.
     *
     * @param began   game time of its beginning
     * @param seen    game time at which it was last there
     * @param settled it has been there without asking for the crew
     */
    private record Spell(long began, long seen, boolean settled) {}

    private static final class Trouble {
        private final Predicate<PodEntity> asks;
        private final Predicate<PodEntity> isThere;
        private final int mostTicks;
        private final Map<PodEntity, Spell> spells = new MapMaker().weakKeys().makeMap();

        private Trouble(Predicate<PodEntity> asks, Predicate<PodEntity> isThere, int mostTicks) {
            this.mostTicks = mostTicks;
            this.asks = asks;
            this.isThere = isThere;
        }

        /** Whether it asks for the crew of {@code pod} now, and may still; notes what it saw. */
        private boolean look(PodEntity pod) {
            long now = pod.level().getGameTime();
            boolean asksNow = asks.test(pod);
            Spell spell = spells.get(pod);
            if (spell != null && now - spell.seen() > GONE_TICKS) {
                spells.remove(pod);
                spell = null;
            }
            if (!asksNow && !isThere.test(pod)) {
                return false;
            }
            Spell next = spell == null
                    ? new Spell(now, now, !asksNow)
                    : new Spell(spell.began(), now, spell.settled() || !asksNow);
            spells.put(pod, next);
            return !next.settled() && now - next.began() < mostTicks;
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

    /** {@code asks} says whether a pod is in this trouble now. */
    public static void register(Predicate<PodEntity> asks) {
        register(asks, asks);
    }

    /**
     * The same for one that can be there without asking for the crew, as lava that comes no nearer: {@code isThere}
     * says so.
     */
    public static void register(Predicate<PodEntity> asks, Predicate<PodEntity> isThere) {
        TROUBLES.add(new Trouble(asks, isThere, MOST_TICKS));
    }

    /** The same for one that costs the pod for as long as it lasts, as a fire on its hull: nobody hides behind it. */
    public static void registerCostly(Predicate<PodEntity> asks) {
        TROUBLES.add(new Trouble(asks, asks, Integer.MAX_VALUE));
    }

    public static boolean any(PodEntity pod) {
        return TROUBLES.stream().anyMatch(trouble -> trouble.look(pod));
    }
}
