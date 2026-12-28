package io.github.pkeppeler.deepcharter.creature.listener;

import com.google.common.collect.MapMaker;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.pod.DampedHead;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * What rings in the Lattice (#928): the one thing that draws a Listener. A ring has a place and a reach, and nothing
 * else: a Listener goes to the place, not to who made it. Drilling crystal rings loudest; a ping, a blast and crystal
 * broken by hand ring once and die away; plain rock hardly rings, and an engine or a step not at all. A decoy rings
 * through {@link DrawSources}, which it is asked of here.
 *
 * <p>Held in memory only: a ring is over in seconds.
 */
public final class Rings {
    /** The biomes where rings are heard: layer 5's zones. */
    public static final TagKey<Biome> LATTICE =
            TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lattice"));

    /** What made a ring, as the line that a waking Listener brings names it. */
    public enum Cause {
        DRILL,
        PING,
        BLAST,
        HAND,
        DECOY,
        MACHINE;

        /** The lang key of the line for one that wakes to it. */
        String line() {
            return "creature.deepcharter.listener_woke_" + name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * A ring.
     *
     * @param at     where it rings
     * @param radius how far it is heard
     * @param until  the game time at which it is over
     * @param maker  whose drill, sonar or hand it was, which rings at one place at a time; null for nobody's
     */
    public record Ring(
            Vec3 at,
            double radius,
            long until,
            Cause cause,
            @Nullable UUID maker) {}

    /** The first crystal a pod cuts after it comes into the layer. */
    private record Grace(long lastCut, boolean over) {}

    private static final Map<ResourceKey<Level>, List<Ring>> LIVE = new HashMap<>();

    /** Weak and by identity, as every map by entity here. Server thread only. */
    private static final Map<PodEntity, Grace> GRACE = new MapMaker().weakKeys().makeMap();

    /** What else rings that no event tells of ({@link #listen}). */
    @FunctionalInterface
    public interface Ringing {
        /** The rings of {@code level} now. Called on the server thread, often: it only hands over what is known. */
        List<Ring> rings(ServerLevel level);
    }

    /** What {@link #listen} registered. Filled at init and never cleared. */
    private static final List<Ringing> RINGING = new ArrayList<>();

    private Rings() {}

    /** Adds what {@code ringing} knows of to what a Listener hears: an outpost's machines (ADR 0179). */
    public static void listen(Ringing ringing) {
        RINGING.add(ringing);
    }

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            LIVE.clear();
            GRACE.clear();
        });
        PodDrill.CUTTING.register(Rings::drilled);
        SonarEvents.PINGED.register(ping -> ring(
                ping.level(),
                ping.origin(),
                // A burst is heard farther than a ping by others, and no farther by a Listener.
                Math.min(ping.noiseBlocks(), SonarTuning.DEFAULT.noiseBlocks()),
                ListenerTuning.DEFAULT.ringing().echoTicks(),
                Cause.PING,
                ping.pod()));
        PodCharge.BLASTED.register((level, volume, gas) -> {
            // Only what a crew does rings: nobody picks a pocket of gas, and a quiet drill would open it all the same.
            if (!gas) {
                ListenerTuning.Ringing ringing = ListenerTuning.DEFAULT.ringing();
                ring(level, volume.getCenter(), ringing.blast(), ringing.echoTicks(), Cause.BLAST, null);
            }
        });
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (level instanceof ServerLevel server && !player.isCreative() && state.is(PodDrill.RINGING)) {
                ListenerTuning.Ringing ringing = ListenerTuning.DEFAULT.ringing();
                ring(server, Vec3.atCenterOf(pos), ringing.hand(), ringing.handTicks(), Cause.HAND, player);
            }
        });
    }

    /** Every tick of a pod's drill: it rings by the hardest thing it says, crystal before rock. */
    private static void drilled(PodEntity pod, ServerLevel level, boolean crystal) {
        ListenerTuning.Ringing ringing = ListenerTuning.DEFAULT.ringing();
        if (!inLattice(level, pod.position()) || PodSeats.onWatch(pod) == null) {
            return;
        }
        double reach = ringing.rock();
        if (crystal && isHeard(pod, level.getGameTime())) {
            reach = DampedHead.fitted(pod) ? ringing.damped() : ringing.crystal();
        }
        ring(level, pod.position(), reach, ringing.quietTicks(), Cause.DRILL, pod);
    }

    /**
     * Whether crystal that {@code pod} cuts at {@code now} is heard: not the first run of it since the pod came into
     * the layer, so that a crew has seen what a geode is before one answers.
     */
    private static boolean isHeard(PodEntity pod, long now) {
        Grace before = GRACE.get(pod);
        boolean over = before != null
                && (before.over()
                        || now - before.lastCut()
                                > ListenerTuning.DEFAULT.ringing().graceGapTicks());
        GRACE.put(pod, new Grace(now, over));
        return over;
    }

    /** A pod that has left the layer comes back to it as a new one. */
    static void forgetGrace(PodEntity pod) {
        if (GRACE.containsKey(pod) && !inLattice(pod.level(), pod.position())) {
            GRACE.remove(pod);
        }
    }

    static boolean inLattice(Level level, Vec3 at) {
        return level.getBiome(BlockPos.containing(at)).is(LATTICE);
    }

    /**
     * Rings at {@code at} for {@code ticks}, heard {@code radius} blocks off; nothing outside the Lattice. A maker's
     * new ring takes the place of the last, but a softer one of the same kind waits until the louder has died away: a
     * drill that goes from crystal to rock still rings.
     */
    static void ring(ServerLevel level, Vec3 at, double radius, int ticks, Cause cause, @Nullable Entity maker) {
        if (!inLattice(level, at)) {
            return;
        }
        long now = level.getGameTime();
        List<Ring> live = LIVE.computeIfAbsent(level.dimension(), key -> new ArrayList<>());
        live.removeIf(ring -> ring.until() <= now);
        UUID who = maker == null ? null : maker.getUUID();
        if (who != null) {
            for (int i = 0; i < live.size(); i++) {
                Ring ring = live.get(i);
                if (who.equals(ring.maker()) && ring.cause() == cause) {
                    if (ring.radius() > radius) {
                        // The louder one goes on from where its maker is now, for as long as it had left.
                        live.set(i, new Ring(at, ring.radius(), ring.until(), cause, who));
                        return;
                    }
                    live.remove(i);
                    break;
                }
            }
        }
        live.add(new Ring(at, radius, now + ticks, cause, who));
    }

    /** Whether anything at all rings in {@code level}: when nothing does, nobody has to be asked. */
    static boolean isAnything(ServerLevel level) {
        long now = level.getGameTime();
        return LIVE.getOrDefault(level.dimension(), List.of()).stream().anyMatch(ring -> ring.until() > now)
                || !DrawSources.sounding(level).isEmpty()
                || RINGING.stream().anyMatch(ringing -> !ringing.rings(level).isEmpty());
    }

    /** Everything that rings in {@code level} now, but for the decoys, which are {@link DrawSources}'. */
    public static List<Ring> live(ServerLevel level) {
        List<Ring> rings = new ArrayList<>(LIVE.getOrDefault(level.dimension(), List.of()));
        RINGING.forEach(ringing -> rings.addAll(ringing.rings(level)));
        long now = level.getGameTime();
        rings.removeIf(ring -> ring.until() <= now);
        return rings;
    }

    /** What one at {@code from} would go to, whoever made it. */
    static Optional<Ring> heard(ServerLevel level, Vec3 from, double times) {
        return heard(level, from, times, ring -> true);
    }

    /**
     * What one that stands at {@code from} would go to, by distance alone, of what {@code counts}: the nearest decoy
     * whose pull reaches it ({@link DrawSources#noiseTarget}), else the nearest ring, heard {@code times} as far as it
     * says.
     */
    static Optional<Ring> heard(ServerLevel level, Vec3 from, double times, Predicate<Ring> counts) {
        long now = level.getGameTime();
        Vec3 decoy = DrawSources.noiseTarget(level, from, from);
        if (decoy != from) {
            return Optional.of(new Ring(decoy, decoy.distanceTo(from), now + 1, Cause.DECOY, null))
                    .filter(counts);
        }
        double most = ListenerTuning.DEFAULT.ringing().most();
        Ring nearest = null;
        double best = Double.MAX_VALUE;
        for (Ring ring : live(level)) {
            double away = ring.at().distanceToSqr(from);
            double reach = Math.min(most, ring.radius() * times);
            if (away <= reach * reach && away < best && counts.test(ring)) {
                best = away;
                nearest = ring;
            }
        }
        return Optional.ofNullable(nearest);
    }
}
