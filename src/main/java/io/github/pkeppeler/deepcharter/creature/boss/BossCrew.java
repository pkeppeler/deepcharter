package io.github.pkeppeler.deepcharter.creature.boss;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/** The people and the pods a boss's fight is with. */
public final class BossCrew {
    private BossCrew() {}

    /** Whether {@code player} can be in a fight at all: alive, and neither a spectator nor in creative. */
    public static boolean fights(Player player) {
        return !player.isSpectator() && !player.isCreative() && player.isAlive();
    }

    /** The pods with someone of {@code crew} aboard. */
    public static Stream<PodEntity> aboard(List<ServerPlayer> crew) {
        return crew.stream()
                .map(Entity::getVehicle)
                .filter(PodEntity.class::isInstance)
                .map(PodEntity.class::cast)
                .distinct();
    }

    /**
     * Whether {@code pod} is there for a boss: a working one with a player minding it. One that is dry, wrecked or
     * parked with nobody in it is dead to it. So is one on a cable: of a pair it is the tower that counts.
     */
    public static boolean isMinded(PodEntity pod) {
        return !pod.isRemoved()
                && !Wrecks.isWreck(pod)
                && !PodTowing.isTowed(pod)
                && PodEvents.isPowered(pod)
                && PodSeats.onWatch(pod) != null;
    }
}
