package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;

/**
 * The navigator's sonar burst (#928), a part of its own: the ping key held for a second. It stuns the Listeners near
 * for a few seconds, and it is the loudest thing a pod does: a ping's noise ({@link SonarEvents#PINGED}) that carries
 * {@link SonarBurstTuning#noiseBlocks} blocks, so everything else that hears a ping comes to it.
 */
public final class PodSonarBurst {
    public static final int VERSION = 1;
    /** A volume above 1 carries farther: it is heard as far as it stuns, and then some. */
    private static final float VOLUME = 3f;

    /** Why a burst did not go out: what the navigator is told. */
    public enum Refusal {
        NOT_NAVIGATOR("not_navigator"),
        NO_PART("burst_no_part"),
        NO_POWER("no_power"),
        LOW_POWER("burst_low_power"),
        CHARGING("burst_charging");

        private final String key;

        Refusal(String key) {
            this.key = "deepcharter.pod.sonar." + key;
        }
    }

    /** A pod bursts: what a creature does about it, beside what it does about the noise. Server only. */
    public static final Event<Bursts> BURST = EventFactory.createArrayBacked(Bursts.class, listeners -> ping -> {
        for (Bursts listener : listeners) {
            listener.onBurst(ping);
        }
    });

    @FunctionalInterface
    public interface Bursts {
        void onBurst(SonarPing burst);
    }

    /** The game time from which the pod can burst again. Session only: a pod saved and loaded again can at once. */
    public static final AttachmentType<Versioned<Long>> READY_AT = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_sonar_burst"),
            builder -> builder.initializer(() -> Versioned.of(0L))
                    .syncWith(
                            Versioned.streamCodec(VERSION, ByteBufCodecs.VAR_LONG.cast()),
                            AttachmentSyncPredicate.all()));

    private PodSonarBurst() {}

    static void init() {
        SonarBurstPayload.register();
    }

    /** Whether {@code pod} has a burst that works: fitted, and counting for the pod's owner. Both sides. */
    public static boolean fitted(PodEntity pod) {
        return PodComponents.effectiveTier(pod, ComponentTrack.SONAR_BURST) > 0;
    }

    /** The share of the wait for the next burst that is over at game time {@code now}, 0 to 1. Both sides. */
    public static float charged(PodEntity pod, long now) {
        long left = readyAt(pod) - now;
        return Math.clamp(1f - (float) left / SonarBurstTuning.DEFAULT.cooldownTicks(), 0f, 1f);
    }

    private static long readyAt(PodEntity pod) {
        return Versioned.readable(pod, READY_AT).orElse(0L);
    }

    /** The navigator held the ping key: bursts from the pod they sit in, and says why when it does not. */
    static void burstBy(ServerPlayer player) {
        Optional<Refusal> refusal = player.getVehicle() instanceof PodEntity pod && PodSeat.isNavigator(pod, player)
                ? burst(pod)
                : Optional.of(Refusal.NOT_NAVIGATOR);
        // action-bar: deepcharter.pod.sonar.not_navigator deepcharter.pod.sonar.burst_no_part
        // action-bar: deepcharter.pod.sonar.no_power deepcharter.pod.sonar.burst_low_power
        // action-bar: deepcharter.pod.sonar.burst_charging
        refusal.ifPresent(why -> player.sendOverlayMessage(Component.translatable(why.key)));
    }

    /**
     * Server only. Bursts from {@code pod}, or says why not: it needs the part, power, a tank that can pay and stay
     * above its reserve, and the wait since the last one to be over. The ping's own wait does not matter to it.
     */
    public static Optional<Refusal> burst(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)) {
            throw new IllegalStateException("a burst is made on the server");
        }
        SonarBurstTuning tuning = SonarBurstTuning.DEFAULT;
        if (!fitted(pod)) {
            return Optional.of(Refusal.NO_PART);
        }
        if (!PodEvents.isPowered(pod)) {
            return Optional.of(Refusal.NO_POWER);
        }
        long now = level.getGameTime();
        if (now < readyAt(pod)) {
            return Optional.of(Refusal.CHARGING);
        }
        float reserve = PodTuning.DEFAULT.fuel().urgentFuelPercent();
        float cost = tuning.powerLitres()
                / PodStats.of(pod).tankLitres()
                * PodTuning.DEFAULT.shell().fullFuel();
        if (pod.fuel() - cost < reserve) {
            return Optional.of(Refusal.LOW_POWER);
        }
        PodFuel.drain(pod, tuning.powerLitres(), reserve);
        pod.setAttached(READY_AT, Versioned.of(now + tuning.cooldownTicks()));
        level.playSound(
                null,
                pod.getX(),
                pod.getY(),
                pod.getZ(),
                DeepSound.POD_SONAR_BURST.event(),
                SoundSource.NEUTRAL,
                VOLUME,
                1f);
        SonarPing burst = new SonarPing(pod, level, pod.position(), tuning.stunBlocks(), tuning.noiseBlocks());
        // Those it stuns first, so that none of them starts for the noise.
        BURST.invoker().onBurst(burst);
        SonarEvents.PINGED.invoker().onPinged(burst);
        return Optional.empty();
    }
}
