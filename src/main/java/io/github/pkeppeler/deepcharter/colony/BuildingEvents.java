package io.github.pkeppeler.deepcharter.colony;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Server-side events of the town's buildings. */
public final class BuildingEvents {
    /**
     * A fuse went into a building's breaker: it is awake from now on, for every charter. Fires once per world and
     * building, after it is saved, with the player who put it in. It does not fire for a world that loads with the
     * building awake, so anything that must hold while it is awake asks {@link Buildings#isAwake} instead. A listener
     * that throws stops the call.
     */
    public static final Event<Woke> WOKE =
            EventFactory.createArrayBacked(Woke.class, listeners -> (server, building, player) -> {
                for (Woke listener : listeners) {
                    listener.onWoke(server, building, player);
                }
            });

    private BuildingEvents() {}

    @FunctionalInterface
    public interface Woke {
        void onWoke(MinecraftServer server, Building building, ServerPlayer player);
    }
}
