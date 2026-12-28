package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import org.jspecify.annotations.Nullable;

/**
 * A real pod with parts fitted, and its numbers: every listener of {@link PodStats#MODIFY} has its say,
 * so a part or a chassis that changes a dive counts in the model the day it does (a liner's slower drill, a Badger's
 * faster one). The pod is never put in a world, and its parts are set on it directly, so no serial is used up.
 */
public final class RealPods implements ModInitializer {
    private record Fitted(Chassis chassis, Map<ComponentTrack, Integer> tiers) {}

    /**
     * A pod as the model asks after it: {@code stats} for what the parts give a number, and {@code pod} itself for what
     * the game asks of the pod, such as what its radiator leaves of a blast. It is in no world. {@code works} keeps
     * what it made of each layer it was asked about.
     *
     * @param deadWeight mass aboard that is of no use, for a question of what a part does besides what it weighs
     * @param packed     slag bricks the pilot's pack has room for besides the rack: none, but where a question asks
     */
    record Fit(
            Chassis chassis,
            Map<ComponentTrack, Integer> tiers,
            PodEntity pod,
            PodStats stats,
            float deadWeight,
            int packed,
            Map<Digging.Ground, Digging.Work> works) {
        /** There is one for each chassis and set of parts, so it is only ever itself. */
        @Override
        public boolean equals(@Nullable Object other) {
            return this == other;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }

        /** This pod with {@code track} at {@code tier}, 0 for none. */
        Fit with(ComponentTrack track, int tier) {
            Map<ComponentTrack, Integer> changed = new EnumMap<>(ComponentTrack.class);
            changed.putAll(tiers);
            changed.put(track, tier);
            return fit(chassis, changed);
        }

        /** This pod with {@code mass} aboard that is of no use. */
        Fit laden(float mass) {
            return new Fit(chassis, tiers, pod, stats, mass, packed, new HashMap<>());
        }

        /** This pod with a pilot who carries {@code bricks} slag bricks, and fills up on them in town. */
        Fit carrying(int bricks) {
            return new Fit(chassis, tiers, pod, stats, deadWeight, bricks, new HashMap<>());
        }
    }

    /** One answer for each chassis and set of parts: a climb asks for the same pod dive after dive. */
    private static final Map<Fitted, Fit> KNOWN = new HashMap<>();

    private static @Nullable MinecraftServer running;

    /** Server thread only, as the tests run. */
    public static PodStats stats(Chassis chassis, Map<ComponentTrack, Integer> tiers) {
        return fit(chassis, tiers).stats();
    }

    /** As {@link #stats}, with the pod. */
    static Fit fit(Chassis chassis, Map<ComponentTrack, Integer> tiers) {
        Map<ComponentTrack, Integer> parts = new EnumMap<>(ComponentTrack.class);
        // No part and no entry are one pod.
        tiers.forEach((track, tier) -> {
            if (tier > 0) {
                parts.put(track, tier);
            }
        });
        return KNOWN.computeIfAbsent(new Fitted(chassis, parts), RealPods::read);
    }

    private static Fit read(Fitted fitted) {
        CharterId charter = new CharterId(new UUID(0, 2294));
        Map<ComponentTrack, PartLabel> parts = new EnumMap<>(ComponentTrack.class);
        fitted.tiers().forEach((track, tier) -> {
            if (tier > 0) {
                parts.put(track, new PartLabel(tier, charter, "MODEL"));
            }
        });
        PodEntity pod = TestEntities.create(PodRegistry.typeOf(fitted.chassis()), server().overworld());
        pod.setAttached(
                PodComponents.STATE,
                Versioned.of(
                        new PodComponents.State(Optional.of(new PodComponents.Registration(charter, "MODEL")), parts)));
        PodStats stats = PodStats.of(pod);
        pod.discard();
        return new Fit(fitted.chassis(), Map.copyOf(fitted.tiers()), pod, stats, 0f, 0, new HashMap<>());
    }

    private static MinecraftServer server() {
        return Objects.requireNonNull(running, "the progression model reads real pods, so it runs on a server");
    }

    /** Remembers the server, for the model is asked by code that no test hands a helper. */
    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> running = server);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            running = null;
            KNOWN.clear();
        });
    }
}
