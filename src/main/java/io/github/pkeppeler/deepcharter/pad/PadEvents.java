package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Server-side events of the pad feature. A listener must not throw. */
public final class PadEvents {
    /**
     * A trip has been made and {@code fare} dollars taken for it from {@code charter}, from its account, its debt or
     * both. {@code presser} pressed for it. It fires in the server tick, after the count.
     */
    public static final Event<Billed> BILLED =
            EventFactory.createArrayBacked(Billed.class, listeners -> (server, presser, charter, fare) -> {
                for (Billed listener : listeners) {
                    listener.onBilled(server, presser, charter, fare);
                }
            });

    private PadEvents() {}

    @FunctionalInterface
    public interface Billed {
        void onBilled(MinecraftServer server, ServerPlayer presser, CharterId charter, long fare);
    }
}
