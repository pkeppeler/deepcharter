package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.Beat;
import io.github.pkeppeler.deepcharter.layer.BeatTuning;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * What the beat of layer 7 does to a drill (#2813, ADR 0339): one that turns in bone on the beat jars the hull, once a
 * beat. A pilot who lets go for the stroke pays nothing, and the slab keeps its cut ({@link PodDrill}). A better
 * breach brace takes most of a jar.
 */
public final class BeatJar {
    public static final Identifier FIRST_JAR_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_beat");

    /** How long a pod's drill has turned in a beat. */
    private record Struck(long beat, int ticks) {}

    /** The last beat that each pod's drill turned in. Server thread only; weak, so a pod that is gone does not leak. */
    private static final Map<PodEntity, Struck> STRUCK = new WeakHashMap<>();

    private BeatJar() {}

    /** Hull that a jar takes from {@code pod}. */
    public static float cost(PodEntity pod) {
        return pod.maxHull() * BeatTuning.DEFAULT.share(PodBrace.tier(pod));
    }

    /** {@code pod}'s drill turns in bone, this tick. Server only. */
    static void cutting(PodEntity pod) {
        Optional<Beat> beat = Beat.at(pod.level(), pod.getBlockY()).filter(Beat::strikes);
        if (beat.isEmpty()) {
            return;
        }
        Struck last = STRUCK.get(pod);
        long number = beat.get().number();
        int ticks = last != null && last.beat() == number ? last.ticks() + 1 : 1;
        STRUCK.put(pod, new Struck(number, ticks));
        // Once a beat, on the first tick past what it forgives.
        if (ticks == BeatTuning.DEFAULT.forgiven() + 1) {
            PodEvents.BEAT_MET.invoker().onBeatMet(pod, true);
            strike(pod);
        } else {
            passed(pod, beat.get(), ticks);
        }
    }

    /** {@code pod}'s pilot has let go in a slab of bone that keeps its cut, and it rests this tick. Server only. */
    static void resting(PodEntity pod) {
        Beat.at(pod.level(), pod.getBlockY()).filter(Beat::strikes).ifPresent(beat -> {
            Struck last = STRUCK.get(pod);
            passed(pod, beat, last != null && last.beat() == beat.number() ? last.ticks() : 0);
        });
    }

    /** A beat that ends on a drill in bone, and has not jarred it, was kept. */
    private static void passed(PodEntity pod, Beat beat, int ticks) {
        if (beat.since() == BeatTuning.DEFAULT.stroke() - 1 && ticks <= BeatTuning.DEFAULT.forgiven()) {
            PodEvents.BEAT_MET.invoker().onBeatMet(pod, false);
        }
    }

    private static void strike(PodEntity pod) {
        List<Entity> riders = List.copyOf(pod.getPassengers());
        PodCues.hurtHull(
                pod,
                HullCause.BEAT,
                cost(pod),
                shown -> Component.translatable("deepcharter.pod.beat", shown),
                PodCues.HitSound.CRASH,
                ParticleTypes.POOF,
                Math.round(4 + cost(pod) / pod.maxHull() * 90));
        for (Entity rider : riders) {
            if (rider instanceof ServerPlayer player
                    && ReadMarks.isReadable(player)
                    && !ReadMarks.isRead(player, FIRST_JAR_MARK)) {
                ReadMarks.mark(player, FIRST_JAR_MARK);
                player.sendSystemMessage(Component.translatable("deepcharter.pod.beat_first"));
            }
        }
    }
}
