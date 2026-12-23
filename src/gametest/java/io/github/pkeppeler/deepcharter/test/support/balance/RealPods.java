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
 * The numbers of a pod with parts fitted, read from a real pod: every listener of {@link PodStats#MODIFY} has its say, so
 * a part or a chassis that changes a dive counts in the model the day it does (a liner's slower drill, a Badger's faster
 * one). The pod is never put in a world, and its parts are set on it directly, so no serial is used up.
 */
public final class RealPods implements ModInitializer {
    private record Fitted(Chassis chassis, Map<ComponentTrack, Integer> tiers) {}

    /** One answer for each chassis and set of parts: a climb asks for the same pod dive after dive. */
    private static final Map<Fitted, PodStats> KNOWN = new HashMap<>();

    private static @Nullable MinecraftServer running;

    /** Server thread only, as the tests run. */
    public static PodStats stats(Chassis chassis, Map<ComponentTrack, Integer> tiers) {
        Map<ComponentTrack, Integer> parts = new EnumMap<>(ComponentTrack.class);
        parts.putAll(tiers);
        return KNOWN.computeIfAbsent(new Fitted(chassis, parts), RealPods::read);
    }

    private static PodStats read(Fitted fitted) {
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
        return stats;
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
