package io.github.pkeppeler.deepcharter.creature.boss;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;

/**
 * Whether a woken boss's fight is with a player, over every boss (#2804): each registers its own answer, so that the
 * next one is one more line in its {@code init} and whatever asks needs no code for it. A fight runs from the waking
 * until the boss is done with the player: it is driven off or sleeps, or they are no longer in it.
 */
public final class BossFights {
    private static final List<Predicate<ServerPlayer>> FIGHTS = new CopyOnWriteArrayList<>();

    private BossFights() {}

    /**
     * Adds a boss: {@code isWith} says whether one of its woken fights is with a player, who is one a fight can be with
     * ({@link BossCrew#fights}).
     */
    public static void register(Predicate<ServerPlayer> isWith) {
        FIGHTS.add(isWith);
    }

    public static boolean any(ServerPlayer player) {
        return BossCrew.fights(player) && FIGHTS.stream().anyMatch(isWith -> isWith.test(player));
    }
}
