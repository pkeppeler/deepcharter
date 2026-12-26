package io.github.pkeppeler.deepcharter.hangar;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The first press of each player on a press that destroys a pod and so asks twice: the write-off and the scrap (#2499).
 * The second press counts inside {@link HangarView#ARM_WINDOW_TICKS}, for the same pod at the same depth, and not
 * sooner than {@link HangarView#CONFIRM_DELAY_TICKS}. Server thread only.
 */
final class TwoPress {
    /** A first press: what it was for, at what depth, and the game time. */
    record Armed(UUID pod, int depth, long at) {
        /** A wreck that has sunk since costs more than was asked, so it is asked again. */
        boolean asksFor(UUID pod, int depth) {
            return this.pod.equals(pod) && this.depth == depth;
        }

        /** The second click of a double click is not a confirmation. */
        boolean tooSoon(long now) {
            return now - at < HangarView.CONFIRM_DELAY_TICKS;
        }

        HangarView.Asked asked(long now) {
            return new HangarView.Asked(pod, (int) (HangarView.ARM_WINDOW_TICKS - (now - at)));
        }
    }

    private final Map<UUID, Armed> armed = new HashMap<>();

    void arm(UUID player, UUID pod, int depth, long now) {
        armed.put(player, new Armed(pod, depth, now));
    }

    /** The first press {@code player} may still confirm. */
    Optional<Armed> of(UUID player, long now) {
        return Optional.ofNullable(armed.get(player)).filter(first -> now - first.at() < HangarView.ARM_WINDOW_TICKS);
    }

    void forget(UUID player) {
        armed.remove(player);
    }

    /** Forgets a first press for {@code pod}: restored and lost again, it needs two presses anew. */
    void disarm(UUID pod) {
        armed.values().removeIf(first -> first.pod().equals(pod));
    }

    void clear() {
        armed.clear();
    }

    /** Makes {@code player}'s first press {@code ticks} older, as if they had waited. */
    void age(UUID player, long ticks) {
        armed.computeIfPresent(player, (id, first) -> new Armed(first.pod(), first.depth(), first.at() - ticks));
    }
}
