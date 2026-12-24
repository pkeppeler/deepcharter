package io.github.pkeppeler.deepcharter.market;

import io.github.pkeppeler.deepcharter.pod.HoldReason;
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
     * Ore has left the holds of {@code pods}, as {@code why} says: sold, withdrawn or handed to a work order. {@code paid}
     * is what a work order's reward paid when this delivery completed it, else 0.
     */
    public static final Event<Taken> TAKEN =
            EventFactory.createArrayBacked(Taken.class, listeners -> (server, pods, why, paid) -> {
                for (Taken listener : listeners) {
                    listener.onTaken(server, pods, why, paid);
                }
            });

    private MarketEvents() {}

    @FunctionalInterface
    public interface Selling {
        void onSelling(MinecraftServer server, List<PodEntity> pods);
    }

    @FunctionalInterface
    public interface Taken {
        void onTaken(MinecraftServer server, List<PodEntity> pods, HoldReason why, long paid);
    }
}
