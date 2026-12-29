package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.creature.hush.Hush;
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
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;

/**
 * The navigator's sonar burst (#928), a part of its own: the ping key held for a second. It stuns the Listeners near
 * for a few seconds, and it is the loudest thing a pod does: a ping's noise ({@link SonarEvents#PINGED}) that carries
 * {@link SonarBurstTuning#noiseBlocks} blocks, so everything else that hears a ping comes to it.
 */
public final class PodSonarBurst {
    public static final int VERSION = 1;
    /** A volume above 1 carries farther: it is heard as far as it stuns, and then some. */
    private static final float VOLUME = 3f;

    private static final int TICKS_PER_SECOND = 20;

    /** Why a burst did not go out: what the navigator is told. */
    public enum Refusal {
        NO_PART("burst_no_part"),
        NO_POWER("no_power"),
        LOW_POWER("burst_low_power"),
        CHARGING("burst_charging");

        private final String key;

        Refusal(String key) {
            this.key = "deepcharter.pod.sonar." + key;
        }
    }

    /**
     * What came of a try.
     *
     * @param refusal why none went out, or empty when one did
     * @param stunned how many creatures it holds
     */
    public record Outcome(Optional<Refusal> refusal, int stunned) {
        private static Outcome refused(Refusal why) {
            return new Outcome(Optional.of(why), 0);
        }
    }

    /** A pod bursts: what a creature does about it, beside what it does about the noise. Server only. */
    public static final Event<Bursts> BURST = EventFactory.createArrayBacked(Bursts.class, listeners -> burst -> {
        int stunned = 0;
        for (Bursts listener : listeners) {
            stunned += listener.onBurst(burst);
        }
        return stunned;
    });

    /**
     * What a burst of a pod, which could make one, would do nothing to where it is, as a line for its navigator. With
     * no other creature near none goes out, and nothing is spent.
     */
    public static final Event<Vain> VAIN = EventFactory.createArrayBacked(Vain.class, listeners -> pod -> {
        for (Vain listener : listeners) {
            Optional<Component> why = listener.why(pod);
            if (why.isPresent()) {
                return why;
            }
        }
        return Optional.empty();
    });

    @FunctionalInterface
    public interface Vain {
        Optional<Component> why(PodEntity pod);
    }

    @FunctionalInterface
    public interface Bursts {
        /** How many creatures {@code burst} holds by this. */
        int onBurst(SonarPing burst);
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

    /** The navigator held the ping key: bursts from the pod they sit in, and says what came of it, or why nothing. */
    static void burstBy(ServerPlayer player) {
        if (!(player.getVehicle() instanceof PodEntity pod) || !PodSeat.isNavigator(pod, player)) {
            tell(player, Component.translatable("deepcharter.pod.sonar.not_navigator"));
            return;
        }
        Optional<Component> vain =
                refusal(pod).isPresent() ? Optional.empty() : VAIN.invoker().why(pod);
        if (vain.isPresent() && !isAnythingNear(pod)) {
            tell(player, vain.get());
            return;
        }
        Outcome outcome = burst(pod);
        if (vain.isPresent()) {
            // It went out for the others: what it does not hold is said as well.
            player.sendSystemMessage(vain.get());
        }
        if (outcome.refusal().isEmpty()) {
            tell(
                    player,
                    Component.translatable(
                            outcome.stunned() > 0
                                    ? "deepcharter.pod.sonar.burst_held"
                                    : "deepcharter.pod.sonar.burst_nobody",
                            SonarBurstTuning.DEFAULT.stunBlocks()));
        } else if (outcome.refusal().get() == Refusal.CHARGING) {
            long left = readyAt(pod) - pod.level().getGameTime();
            tell(
                    player,
                    Component.translatable(
                            "deepcharter.pod.sonar.burst_charging", Math.ceilDiv(left, TICKS_PER_SECOND)));
        } else {
            tell(player, Component.translatable(outcome.refusal().get().key));
        }
    }

    /** Whether a creature is near enough to {@code pod} for a burst to hold it. */
    private static boolean isAnythingNear(PodEntity pod) {
        double blocks = SonarBurstTuning.DEFAULT.stunBlocks();
        // entity-query: round a pod with a navigator in it; one it misses costs no more than a second press
        return !pod.level()
                .getEntitiesOfClass(
                        Mob.class,
                        AABB.ofSize(pod.position(), 2 * blocks, 2 * blocks, 2 * blocks),
                        mob -> mob.position().closerThan(pod.position(), blocks))
                .isEmpty();
    }

    /** On the action bar; in the chat while the Hush holds the pod, whose line there says how to get free. */
    private static void tell(ServerPlayer player, Component line) {
        if (Hush.isHeld(player)) {
            player.sendSystemMessage(line);
            return;
        }
        // action-bar: deepcharter.pod.sonar.burst_held deepcharter.pod.sonar.burst_nobody
        // action-bar: deepcharter.pod.sonar.burst_charging deepcharter.pod.sonar.burst_no_part
        // action-bar: deepcharter.pod.sonar.burst_low_power deepcharter.pod.sonar.no_power
        // action-bar: deepcharter.pod.sonar.not_navigator creature.deepcharter.great_listener_burst_tight
        player.sendOverlayMessage(line);
    }

    /** Why {@code pod} can make no burst now. */
    private static Optional<Refusal> refusal(PodEntity pod) {
        if (!fitted(pod)) {
            return Optional.of(Refusal.NO_PART);
        }
        if (!PodEvents.isPowered(pod)) {
            return Optional.of(Refusal.NO_POWER);
        }
        if (pod.level().getGameTime() < readyAt(pod)) {
            return Optional.of(Refusal.CHARGING);
        }
        float cost = SonarBurstTuning.DEFAULT.powerLitres()
                / PodStats.of(pod).tankLitres()
                * PodTuning.DEFAULT.shell().fullFuel();
        return pod.fuel() - cost < PodTuning.DEFAULT.fuel().urgentFuelPercent()
                ? Optional.of(Refusal.LOW_POWER)
                : Optional.empty();
    }

    /**
     * Server only. Bursts from {@code pod}, or says why not: it needs the part, power, a tank that can pay and stay
     * above its reserve, and the wait since the last one to be over. The ping's own wait does not matter to it.
     */
    public static Outcome burst(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)) {
            throw new IllegalStateException("a burst is made on the server");
        }
        SonarBurstTuning tuning = SonarBurstTuning.DEFAULT;
        Optional<Refusal> refusal = refusal(pod);
        if (refusal.isPresent()) {
            return Outcome.refused(refusal.get());
        }
        long now = level.getGameTime();
        float reserve = PodTuning.DEFAULT.fuel().urgentFuelPercent();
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
        int stunned = BURST.invoker().onBurst(burst);
        SonarEvents.PINGED.invoker().onPinged(burst);
        return new Outcome(Optional.empty(), stunned);
    }
}
