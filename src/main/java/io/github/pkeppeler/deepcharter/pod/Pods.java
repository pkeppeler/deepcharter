package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;

/**
 * The one door through which the mod makes a pod and takes one out of the world, each with its {@link PodReason}, which
 * the play log writes (ADR 0231). {@code checkPodDoorGate} fails the build on a pod made or removed anywhere else. A
 * pod that only leaves the loaded world, or is saved and loaded, is neither made nor removed.
 */
public final class Pods {
    private Pods() {}

    /**
     * Makes a pod, lets {@code prepare} place and fit it, and adds it to {@code level}. Empty, with nothing logged, when
     * the pod is not made or the world refuses it.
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
        prepare.accept(pod);
        if (!level.addFreshEntity(pod)) {
            return Optional.empty();
        }
        became(pod, why);
        return Optional.of(pod);
    }

    /** Takes {@code pod} out of the world for good. */
    public static void remove(PodEntity pod, PodReason why) {
        became(pod, why);
        pod.discard();
    }

    /** {@code pod} has changed as {@code why} says, and stays in the world. */
    public static void became(PodEntity pod, PodReason why) {
        if (pod.level() instanceof ServerLevel) {
            PlayLog.pod(why, pod.chassis());
        }
    }
}
