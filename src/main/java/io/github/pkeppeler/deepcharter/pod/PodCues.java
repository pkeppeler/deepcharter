package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.IntFunction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;

/** Cues for what hurts or blocks a pod (#854, "no silent mechanics"): action bar line, sound and particles. Server only. */
public final class PodCues {
    // An ephemeral throttle, not saved state (m2-rules: pod state is an attachment): a reload may repeat one cue.
    /** Tick of the last cue per pod, only while its pilot holds an overloaded jump. Server thread only. */
    private static final Map<PodEntity, Long> LAST_CUE = new WeakHashMap<>();
    /**
     * Ticks each pod's pilot has sat with the load past the brake limit (#1971), until the load drops under it or the
     * pilot leaves. Ephemeral as {@link #LAST_CUE} is: a reload tells a pilot again. Server thread only.
     */
    private static final Map<PodEntity, Integer> OVER_BRAKE = new WeakHashMap<>();
    /**
     * Tick each pod's pilot was last told the load is past the brake limit, until it drops under it or the pilot
     * leaves: the overload line holds off for {@link PodCuesTuning#noBrakeHoldTicks} after it, so it does not overwrite
     * the figures. Ephemeral as {@link #LAST_CUE} is. Server thread only.
     */
    private static final Map<PodEntity, Long> TOLD_NO_BRAKE = new WeakHashMap<>();

    /** Tick each pod last dropped an ore in its bin. Ephemeral as {@link #LAST_CUE} is. Server thread only. */
    private static final Map<PodEntity, Long> LAST_DROP = new WeakHashMap<>();
    /** The pods whose full hold has said so, until there is room again. Ephemeral as well. Server thread only. */
    private static final Set<PodEntity> TOLD_FULL = Collections.newSetFromMap(new WeakHashMap<>());

    /** How a hit sounds: a crash louder and lower the more of the hull it took (#1700), a blast always the same. */
    public enum HitSound {
        CRASH,
        BLAST
    }

    private PodCues() {}

    public static void init() {
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, PodCues::overloaded);
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, PodCues::noBrake);
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, PodCues::roomAgain);
        PodEvents.ORE_KEPT.register(PodCues::oreKept);
    }

    /**
     * One drop in the bin for a slab whose ore the hold kept (#1700), and none so soon after the last that a fast drill
     * would rattle.
     */
    private static void oreKept(PodEntity pod) {
        long now = pod.level().getGameTime();
        Long last = LAST_DROP.get(pod);
        if (last != null && now - last < PodCuesTuning.DEFAULT.oreGapTicks()) {
            return;
        }
        LAST_DROP.put(pod, now);
        float spread = PodCuesTuning.DEFAULT.orePitchSpread();
        float pitch = 1f + spread * (2f * pod.getRandom().nextFloat() - 1f);
        pod.level().playSound(null, pod, DeepSound.CARGO_COLLECT.event(), SoundSource.NEUTRAL, 1f, pitch);
    }

    /** The first ore {@code pod}'s full hold loses is heard (#1700), and no other until there was room again. */
    static void oreLost(PodEntity pod) {
        if (TOLD_FULL.add(pod)) {
            pod.level().playSound(null, pod, DeepSound.CARGO_FULL.event(), SoundSource.NEUTRAL, 1f, 1f);
        }
    }

    private static void roomAgain(PodEntity pod) {
        if (TOLD_FULL.contains(pod) && pod.cargoUsed() < PodStats.of(pod).cargoSlots()) {
            TOLD_FULL.remove(pod);
        }
    }

    /**
     * Damages the hull and, when the damage rounds to 1 or more, tells every seated player ({@code message} of the
     * rounded damage) and sounds and shows it at the pod. Riders are read first: a lethal hit ejects them.
     *
     * @param burst the particles at the pod's middle, with their count
     */
    public static void hurtHull(
            PodEntity pod,
            HullCause cause,
            float damage,
            IntFunction<Component> message,
            HitSound sound,
            ParticleOptions burst,
            int burstCount) {
        if (!(pod.level() instanceof ServerLevel level)) {
            throw new IllegalStateException("pod cues are the server's, this pod is on a client");
        }
        List<Entity> riders = List.copyOf(pod.getPassengers());
        HullLosses.take(pod, cause, damage);
        int shown = Math.round(damage);
        if (shown < 1) {
            return;
        }
        Component line = message.apply(shown);
        for (Entity rider : riders) {
            if (rider instanceof ServerPlayer player) {
                // action-bar: deepcharter.pod.hard_landing deepcharter.ore.gas_blast deepcharter.pod.collision
                // action-bar: deepcharter.pod.beat
                player.sendOverlayMessage(line);
            }
        }
        switch (sound) {
            case CRASH -> {
                PodCuesTuning tuning = PodCuesTuning.DEFAULT;
                float weight = tuning.crashWeight(damage / pod.maxHull());
                level.playSound(
                        null,
                        pod,
                        DeepSound.POD_CRASH.event(),
                        SoundSource.NEUTRAL,
                        Mth.lerp(weight, tuning.crashLightVolume(), 1f),
                        Mth.lerp(weight, tuning.crashLightPitch(), tuning.crashHeavyPitch()));
                DrawSources.BANG.invoker().onBang(level, pod.position());
            }
            case BLAST -> level.playSound(null, pod, DeepSound.POD_EXPLOSION.event(), SoundSource.NEUTRAL, 1f, 1f);
        }
        Vec3 middle = pod.getBoundingBox().getCenter();
        level.sendParticles(burst, middle.x, middle.y, middle.z, burstCount, 0.5, 0.5, 0.5, 0.02);
    }

    private static void overloaded(PodEntity pod) {
        if (!(pod.getControllingPassenger() instanceof ServerPlayer pilot) || !PodEvents.isPowered(pod)) {
            LAST_CUE.remove(pod);
            return;
        }
        Input input = pilot.getLastClientInput();
        // The same load as PodMovement.tick: a held rotor that cannot climb is a failed lift.
        PodLoad load = PodLoad.of(pod);
        if (!input.jump() || !load.cannotClimb()) {
            LAST_CUE.remove(pod);
            return;
        }
        long now = pod.level().getGameTime();
        Long last = LAST_CUE.get(pod);
        if (last != null && now - last < PodCuesTuning.DEFAULT.overloadRepeatTicks()) {
            return;
        }
        Long toldNoBrake = TOLD_NO_BRAKE.get(pod);
        if (toldNoBrake != null && now - toldNoBrake < PodCuesTuning.DEFAULT.noBrakeHoldTicks()) {
            return;
        }
        LAST_CUE.put(pod, now);
        pilot.sendOverlayMessage(
                PodLooseOre.overloadedByLoose(pod)
                        ? Component.translatable("deepcharter.pod.overloaded_loose", Component.keybind("key.inventory"))
                        : PodDump.overloadedByCargo(pod)
                                ? Component.translatable(
                                        "deepcharter.pod.overloaded",
                                        Component.keybind("key.inventory"),
                                        Component.keybind("key.drop"))
                                : Component.translatable("deepcharter.pod.overloaded_load"));
        ((ServerLevel) pod.level()).playSound(null, pod, DeepSound.CARGO_FULL.event(), SoundSource.NEUTRAL, 1f, 1f);
    }

    /**
     * Tells the pilot once, a second after the load reaches the brake limit, that the held rotor can no longer slow a
     * fall to a safe landing (#1971): before a drop, not after it. The cockpit's readout says it for as long as it
     * holds, and the LOAD gauge marks the limit. A load that drops under it and comes back is told again.
     */
    private static void noBrake(PodEntity pod) {
        PodLoad load = PodLoad.of(pod);
        if (!(pod.getControllingPassenger() instanceof ServerPlayer pilot)
                || !PodEvents.isPowered(pod)
                || !load.cannotBrake()) {
            OVER_BRAKE.remove(pod);
            TOLD_NO_BRAKE.remove(pod);
            return;
        }
        // Told after a short wait, not on the first tick: boarding a pod already past the limit, vanilla's dismount
        // hint takes the action bar on that tick and would hide the line.
        int ticks = OVER_BRAKE.merge(pod, 1, Integer::sum);
        if (ticks != PodCuesTuning.DEFAULT.noBrakeDelayTicks()) {
            return;
        }
        // action-bar: deepcharter.pod.no_brake
        pilot.sendOverlayMessage(noBrakeLine(load));
        TOLD_NO_BRAKE.put(pod, pod.level().getGameTime());
        // The overload's thud, lower: a load warning, not the hull alarm (the hull is whole until the drop).
        SoundPackets.playTo(pilot, DeepSound.CARGO_FULL, SoundSource.NEUTRAL, PodCuesTuning.DEFAULT.noBrakePitch());
    }

    /**
     * The no-brake line for {@code load}: its figures are {@link PodLoad#shownLoad} and {@link
     * PodLoad#shownBrakeLimit}, the pair {@link PodLoad#cannotBrake} compares, so the line never reads a load at or
     * under its limit.
     */
    public static Component noBrakeLine(PodLoad load) {
        return Component.translatable("deepcharter.pod.no_brake", load.shownLoad(), load.shownBrakeLimit());
    }
}
