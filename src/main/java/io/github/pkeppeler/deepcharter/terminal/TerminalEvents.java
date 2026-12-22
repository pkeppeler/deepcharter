package io.github.pkeppeler.deepcharter.terminal;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Server-side events of the terminal feature. They fire from {@link Terminals} after the change is made and saved. */
public final class TerminalEvents {
    /**
     * The fuse went into the breaker: the town has power from now on, for every charter. Fires once per world, with the
     * player who put it in. A listener that throws stops the call.
     */
    public static final Event<Powered> POWERED =
            EventFactory.createArrayBacked(Powered.class, listeners -> (server, player) -> {
                for (Powered listener : listeners) {
                    listener.onPowered(server, player);
                }
            });

    /**
     * A player opened the terminal at {@code pos} (its lower half): it passed every check and the server has sent its screen. Not fired for
     * a refusal.
     */
    public static final Event<Opened> OPENED =
            EventFactory.createArrayBacked(Opened.class, listeners -> (server, type, player, pos) -> {
                for (Opened listener : listeners) {
                    listener.onOpened(server, type, player, pos);
                }
            });

    /**
     * A terminal action ran and changed what it was asked to just after the
     * player's screen is refreshed. A listener that throws stops the call, but the action has taken effect and the
     * screen is current.
     */
    public static final Event<Acted> ACTED =
            EventFactory.createArrayBacked(Acted.class, listeners -> (server, type, player, action) -> {
                for (Acted listener : listeners) {
                    listener.onActed(server, type, player, action);
                }
            });

    /**
     * A request to open a terminal or run one of its actions was refused, whatever the reason; the player has been told why.
     * A listener that throws stops the call.
     */
    public static final Event<Refused> REFUSED =
            EventFactory.createArrayBacked(Refused.class, listeners -> (player, refusal) -> {
                for (Refused listener : listeners) {
                    listener.onRefused(player, refusal);
                }
            });

    /**
     * A pod came to rest with terminals in reach of {@code player}, seated in it, and they were told which
     * ({@link InReachCue}). A listener that throws stops the call.
     */
    public static final Event<InReach> IN_REACH = EventFactory.createArrayBacked(InReach.class, listeners -> player -> {
        for (InReach listener : listeners) {
            listener.onInReach(player);
        }
    });

    private TerminalEvents() {}

    @FunctionalInterface
    public interface InReach {
        void onInReach(ServerPlayer player);
    }

    @FunctionalInterface
    public interface Acted {
        void onActed(MinecraftServer server, TerminalType type, ServerPlayer player, Identifier action);
    }

    @FunctionalInterface
    public interface Refused {
        void onRefused(ServerPlayer player, TerminalRefusal refusal);
    }

    @FunctionalInterface
    public interface Opened {
        void onOpened(MinecraftServer server, TerminalType type, ServerPlayer player, BlockPos pos);
    }

    @FunctionalInterface
    public interface Powered {
        void onPowered(MinecraftServer server, ServerPlayer player);
    }
}
