package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import org.jspecify.annotations.Nullable;

/**
 * The one door through which the mod makes a pod and takes one out of the world, each with a {@link PodReason}, which
 * the play log writes (ADR 0231). {@code checkPodDoorGate} fails the build on a pod made or removed anywhere else. A
 * pod that only leaves the loaded world, or is saved and loaded, is neither made nor removed.
 */
public final class Pods {
    /** The pod this door is changing now, whose other changes on the way write nothing. */
    private static @Nullable PodEntity changing;

    private Pods() {}

    /**
     * Makes a pod, lets {@code prepare} place and fit it, and adds it to {@code level}. Empty, with nothing logged,
     * when the pod is not made or the world refuses it.
     */
    public static Optional<PodEntity> spawn(
            ServerLevel level,
            EntityType<PodEntity> type,
            EntitySpawnReason spawn,
            PodReason why,
            Consumer<PodEntity> prepare) {
        PodEntity pod = type.create(level, spawn);
        if (pod == null) {
            return Optional.empty();
        }
        boolean[] added = {false};
        quietly(pod, () -> {
            prepare.accept(pod);
            added[0] = level.addFreshEntity(pod);
        });
        if (!added[0]) {
            return Optional.empty();
        }
        became(pod, why);
        return Optional.of(pod);
    }

    /** Takes {@code pod} out of the world for good. */
    public static void remove(PodEntity pod, PodReason why) {
        became(pod, why);
        quietly(pod, pod::discard);
        PlayLog.podGone(pod);
    }

    /** Runs {@code change}, whose own changes to {@code pod} write nothing, then writes it as {@code why}. */
    // const-param: the door takes a reason from every caller
    public static void as(PodEntity pod, PodReason why, Runnable change) {
        quietly(pod, change);
        became(pod, why);
    }

    /** {@code pod} has changed as {@code why} says, and stays in the world. */
    public static void became(PodEntity pod, PodReason why) {
        if (pod != changing && pod.level() instanceof ServerLevel) {
            PlayLog.pod(why, pod.chassis());
        }
    }

    /** Whether this door is changing {@code pod} now, and so writes what happens to it itself. */
    public static boolean writes(PodEntity pod) {
        return pod == changing;
    }

    private static void quietly(PodEntity pod, Runnable change) {
        PodEntity before = changing;
        changing = pod;
        try {
            change.run();
        } finally {
            changing = before;
        }
    }
}
