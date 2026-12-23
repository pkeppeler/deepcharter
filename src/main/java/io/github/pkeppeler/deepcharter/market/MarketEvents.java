package io.github.pkeppeler.deepcharter.market;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.List;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.server.MinecraftServer;

/** Server-side events of the market feature. A listener must not throw, and must not move or change a pod. */
public final class MarketEvents {
    /**
     * A sale of the hold of each of {@code pods} has been paid: it is about to be dumped, and still holds what sold.
     */
    public static final Event<Selling> SELLING =
            EventFactory.createArrayBacked(Selling.class, listeners -> (server, pods) -> {
                for (Selling listener : listeners) {
                    listener.onSelling(server, pods);
                }
            });

    /**
     * Ore has left the holds of {@code pods} for something that is no sale. {@code paid} is what that paid: a work
     * order's reward when this delivery completed it, else 0.
     */
    public static final Event<Taken> TAKEN =
            EventFactory.createArrayBacked(Taken.class, listeners -> (server, pods, way, paid) -> {
                for (Taken listener : listeners) {
                    listener.onTaken(server, pods, way, paid);
                }
            });

    /** Where ore taken from a hold went. */
    public enum Way {
        WITHDRAWN,
        ORDER
    }

    private MarketEvents() {}

    @FunctionalInterface
    public interface Selling {
        void onSelling(MinecraftServer server, List<PodEntity> pods);
    }

    @FunctionalInterface
    public interface Taken {
        void onTaken(MinecraftServer server, List<PodEntity> pods, Way way, long paid);
    }
}
