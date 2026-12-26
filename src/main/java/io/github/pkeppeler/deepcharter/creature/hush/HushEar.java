package io.github.pkeppeler.deepcharter.creature.hush;

import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SpacedSounds;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * What the Hush hears in the Quiet (#920): every {@link HushTuning#lookTicks} ticks it takes the noises that people and
 * their pods make there, and shows each as a ripple across the skin, whether or not the Hush is awake, so that what
 * ripples is known before anything comes down. Held in memory only: a noise is over in seconds.
 */
final class HushEar {
    /**
     * @param pos  where it is made: the top of what makes it
     * @param loud how loud, as {@link HushTuning.Noise}
     */
    record Noise(Vec3 pos, double loud) {}

    /** A noise that is over, which it goes on looking for until game time {@code until}. */
    private record Echo(Noise noise, long until) {}

    /** Where a person on foot stood at the last look, and at which game time. */
    private record Step(Vec3 at, long when) {}

    /** The looks between two ripples of a noise that goes on. */
    private static final long RIPPLE_LOOKS = 4;

    /** Ticks a block broken by hand is heard for, and the least between two that one person is heard to break. */
    private static final int DIG_TICKS = 20;

    /** Ticks a bolt or a crash is heard for. */
    private static final int BANG_TICKS = 40;

    /** The game time at which each person was last heard to break a block. */
    private static final Map<UUID, Long> LAST_DIG = new HashMap<>();

    private static final Map<ResourceKey<Level>, List<Noise>> LIVE = new HashMap<>();
    private static final Map<ResourceKey<Level>, List<Echo>> ECHOES = new HashMap<>();
    private static final Map<UUID, Step> STEPS = new HashMap<>();

    private HushEar() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            LIVE.clear();
            LAST_DIG.clear();
            ECHOES.clear();
            STEPS.clear();
        });
        ServerTickEvents.END_LEVEL_TICK.register(HushEar::tick);
        SonarEvents.PINGED.register(HushEar::pinged);
        DrawSources.BANG.register(HushEar::banged);
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> dug(level, player, pos));
    }

    private static void pinged(SonarPing ping) {
        if (HushShape.inQuiet(ping.level(), ping.pod().getBlockY())) {
            HushTuning.Noise loud = HushTuning.DEFAULT.noise();
            echo(ping.level(), top(ping.pod()), loud.ping(), loud.pingTicks());
        }
    }

    private static void banged(ServerLevel level, Vec3 at) {
        if (HushShape.inQuiet(level, (int) Math.floor(at.y))) {
            echo(level, at, HushTuning.DEFAULT.noise().bang(), BANG_TICKS);
        }
    }

    /** Who digs makes the noise, not the block: it comes down on them. */
    private static void dug(Level in, Player player, BlockPos pos) {
        if (!(in instanceof ServerLevel level)
                || player.isCreative()
                || player.isPassenger()
                || !HushShape.inQuiet(level, pos.getY())) {
            return;
        }
        if (isDue(LAST_DIG, player.getUUID(), level.getGameTime(), DIG_TICKS)) {
            echo(level, top(player), HushTuning.DEFAULT.noise().dig(), DIG_TICKS);
        }
    }

    /**
     * Whether {@code every} ticks have passed at {@code now} since {@code who} was last counted in {@code last}, or the
     * game time has gone back. If so, they are counted now.
     */
    static boolean isDue(Map<UUID, Long> last, UUID who, long now, int every) {
        Long counted = last.get(who);
        if (counted != null && now - counted < every && now >= counted) {
            return false;
        }
        last.put(who, now);
        return true;
    }

    /** What sounds in {@code level} now, echoes among them. Decoys are not: {@link DrawSources}. */
    static List<Noise> heard(ServerLevel level) {
        List<Noise> all = new ArrayList<>(LIVE.getOrDefault(level.dimension(), List.of()));
        ECHOES.getOrDefault(level.dimension(), List.of()).forEach(echo -> all.add(echo.noise()));
        return all;
    }

    /** A noise that is over at once and echoes for {@code ticks}. */
    static void echo(ServerLevel level, Vec3 pos, double loud, int ticks) {
        Noise noise = new Noise(pos, loud);
        ECHOES.computeIfAbsent(level.dimension(), key -> new ArrayList<>())
                .add(new Echo(noise, level.getGameTime() + ticks));
        HushSync.ripple(level, noise);
        beat(level, noise);
    }

    /**
     * The skin over {@code noise} beats once: the louder the noise, the lower. One beat sounds at a time near there, so
     * that a crew at work is no drum and what comes down is heard over it.
     */
    private static void beat(ServerLevel level, Noise noise) {
        LayerChain.layerAt(level, (int) Math.floor(noise.pos().y)).ifPresent(band -> {
            double y = HushShape.restHeight(band) + HushShape.sag(noise.pos().x, noise.pos().z);
            float pitch = (float) (1.35
                    - 0.5
                            * Math.min(
                                    1, noise.loud() / HushTuning.DEFAULT.noise().decoy()));
            Vec3 at = new Vec3(noise.pos().x, y, noise.pos().z);
            SpacedSounds.play(
                    level,
                    at,
                    DeepSound.CREATURE_HUSH_RIPPLE,
                    SoundSource.HOSTILE,
                    HushSync.OVERHEAD,
                    pitch,
                    HushSound.RIPPLE.ticksAt(pitch));
        });
    }

    private static void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (now % HushTuning.DEFAULT.lookTicks() != 0) {
            return;
        }
        List<Echo> echoes = ECHOES.get(level.dimension());
        if (echoes != null) {
            echoes.removeIf(echo -> echo.until() <= now);
        }
        List<Noise> noises = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || !HushShape.inQuiet(level, player.getBlockY())) {
                continue;
            }
            Noise made = player.getVehicle() instanceof PodEntity pod ? ofPod(pod, player) : ofSteps(player, now);
            if (made != null) {
                noises.add(made);
            }
        }
        STEPS.values().removeIf(step -> now - step.when() > HushTuning.DEFAULT.patienceTicks());
        if (noises.isEmpty()) {
            LIVE.remove(level.dimension());
        } else {
            LIVE.put(level.dimension(), noises);
        }
        if (now % (RIPPLE_LOOKS * HushTuning.DEFAULT.lookTicks()) == 0) {
            noises.forEach(noise -> HushSync.ripple(level, noise));
            noises.stream().max(Comparator.comparingDouble(Noise::loud)).ifPresent(noise -> beat(level, noise));
            for (Vec3 decoy : DrawSources.sounding(level)) {
                if (HushShape.inQuiet(level, (int) Math.floor(decoy.y))) {
                    HushSync.ripple(
                            level, new Noise(decoy, HushTuning.DEFAULT.noise().decoy()));
                }
            }
        }
    }

    /** A pod is as loud as what its pilot does with it: the keys count, so a held pod that strains is heard. */
    private static @Nullable Noise ofPod(PodEntity pod, ServerPlayer rider) {
        if (pod.getControllingPassenger() != rider || Wrecks.isWreck(pod)) {
            return null;
        }
        HushTuning.Noise loud = HushTuning.DEFAULT.noise();
        Input input = rider.getLastClientInput();
        boolean keys =
                input.forward() || input.backward() || input.left() || input.right() || input.jump() || input.sprint();
        double made = 0;
        if (pod.drilling()) {
            made = loud.drill();
        } else if (keys) {
            made = PodTowing.towed(pod).isEmpty() ? loud.pod() : loud.tow();
        }
        return made > 0 ? new Noise(top(pod), made) : null;
    }

    private static @Nullable Noise ofSteps(ServerPlayer person, long now) {
        Step before = STEPS.put(person.getUUID(), new Step(person.position(), now));
        if (before == null || before.when() >= now || person.isShiftKeyDown() || person.isCreative()) {
            return null;
        }
        // The pace that counts as a step, and the leap that counts as a teleport, are the drifters'.
        DrifterTuning.Noise pace = DrifterTuning.DEFAULT.noise();
        double moved = Math.hypot(person.getX() - before.at().x, person.getZ() - before.at().z) / (now - before.when());
        if (moved < pace.footstepMin() || moved > pace.footstepMax()) {
            return null;
        }
        HushTuning.Noise loud = HushTuning.DEFAULT.noise();
        return new Noise(top(person), person.isSprinting() ? loud.sprint() : loud.walk());
    }

    static Vec3 top(Entity of) {
        return of.position().add(0, of.getBbHeight(), 0);
    }
}
