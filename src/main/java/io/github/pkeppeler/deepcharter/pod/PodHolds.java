package io.github.pkeppeler.deepcharter.pod;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Input;

/**
 * What can take hold of a pod (#930): each such thing registers how to tell that it has one, so that whoever
 * gives way to the others can ask. A limpet is no hold: the pod goes where it likes with one on. Server only.
 */
public final class PodHolds {
    /** One thing that takes pods. */
    public static final class Hold {
        private final String holder;
        private final Predicate<PodEntity> has;

        private Hold(String holder, Predicate<PodEntity> has) {
            this.holder = holder;
            this.has = has;
        }
    }

    private static final List<Hold> HOLDS = new CopyOnWriteArrayList<>();

    private PodHolds() {}

    /** {@code has} says whether {@code holder}, by its name for the log, holds a pod now. */
    public static Hold register(String holder, Predicate<PodEntity> has) {
        Hold hold = new Hold(holder, has);
        HOLDS.add(hold);
        return hold;
    }

    /** Whether anything holds {@code pod}. */
    public static boolean any(PodEntity pod) {
        return HOLDS.stream().anyMatch(hold -> hold.has.test(pod));
    }

    /** The name of what holds {@code pod}, {@code own} apart; the first that registered of several. */
    public static Optional<String> holderBut(Hold own, PodEntity pod) {
        return HOLDS.stream()
                .filter(hold -> hold != own && hold.has.test(pod))
                .map(hold -> hold.holder)
                .findFirst();
    }

    /**
     * Whether the pilot holds a key that drills, down or ahead: what has hold of the hull is cut with it, whatever lies
     * round the pod. Server only.
     */
    public static boolean isCut(PodEntity pod) {
        if (!(pod.getControllingPassenger() instanceof ServerPlayer pilot)) {
            return false;
        }
        Input input = pilot.getLastClientInput();
        return input.sprint() || input.forward();
    }
}
