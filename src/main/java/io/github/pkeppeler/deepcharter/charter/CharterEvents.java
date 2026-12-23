package io.github.pkeppeler.deepcharter.charter;

import java.util.UUID;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server-side events for changes to a charter. They fire from {@link Charters} after the change is made and saved, with the
 * charter as it is now. A listener must not change the charter's people from inside the event.
 */
public final class CharterEvents {
    /** A charter was founded. Its Director is the founder. */
    public static final Event<Founded> FOUNDED =
            EventFactory.createArrayBacked(Founded.class, listeners -> (server, charter) -> {
                for (Founded listener : listeners) {
                    listener.onFounded(server, charter);
                }
            });

    /** A player applied to the charter. */
    public static final Event<Applied> APPLIED =
            EventFactory.createArrayBacked(Applied.class, listeners -> (server, charter, applicant) -> {
                for (Applied listener : listeners) {
                    listener.onApplied(server, charter, applicant);
                }
            });

    /** A player became crew of a charter: it was open, or its Director approved their application. */
    public static final Event<Joined> JOINED =
            EventFactory.createArrayBacked(Joined.class, listeners -> (server, charter, player) -> {
                for (Joined listener : listeners) {
                    listener.onJoined(server, charter, player);
                }
            });

    /** A Director or crew member left. Not fired for a withdrawn application. */
    public static final Event<Left> LEFT =
            EventFactory.createArrayBacked(Left.class, listeners -> (server, charter, player) -> {
                for (Left listener : listeners) {
                    listener.onLeft(server, charter, player);
                }
            });

    /** The Director left and crew took over. Fires after {@link #LEFT}. */
    public static final Event<DirectorChanged> DIRECTOR_CHANGED =
            EventFactory.createArrayBacked(DirectorChanged.class, listeners -> (server, charter, previous, next) -> {
                for (DirectorChanged listener : listeners) {
                    listener.onDirectorChanged(server, charter, previous, next);
                }
            });

    /** The last person left. The charter keeps its account and progress. Fires after {@link #LEFT}. */
    public static final Event<WentDormant> WENT_DORMANT =
            EventFactory.createArrayBacked(WentDormant.class, listeners -> (server, charter) -> {
                for (WentDormant listener : listeners) {
                    listener.onWentDormant(server, charter);
                }
            });

    /** A player revived the dormant charter and is now its Director. The charter keeps its account, progress and pods. */
    public static final Event<Revived> REVIVED =
            EventFactory.createArrayBacked(Revived.class, listeners -> (server, charter, director) -> {
                for (Revived listener : listeners) {
                    listener.onRevived(server, charter, director);
                }
            });

    /**
     * The account or the debt changed. {@code delta} is the change to the account: positive for a deposit, negative for
     * a spend, 0 when only the debt changed.
     */
    public static final Event<AccountChanged> ACCOUNT_CHANGED =
            EventFactory.createArrayBacked(AccountChanged.class, listeners -> (server, charter, delta) -> {
                for (AccountChanged listener : listeners) {
                    listener.onAccountChanged(server, charter, delta);
                }
            });

    /**
     * A removed player has just been told of it: at once when online, else as they next join. For a feature to add what
     * it knows about their loss.
     */
    public static final Event<RemovalTold> REMOVAL_TOLD =
            EventFactory.createArrayBacked(RemovalTold.class, listeners -> (server, player, charter) -> {
                for (RemovalTold listener : listeners) {
                    listener.onRemovalTold(server, player, charter);
                }
            });

    private CharterEvents() {}

    @FunctionalInterface
    public interface Founded {
        void onFounded(MinecraftServer server, Charter charter);
    }

    @FunctionalInterface
    public interface Applied {
        void onApplied(MinecraftServer server, Charter charter, UUID applicant);
    }

    @FunctionalInterface
    public interface Joined {
        void onJoined(MinecraftServer server, Charter charter, UUID player);
    }

    @FunctionalInterface
    public interface Left {
        void onLeft(MinecraftServer server, Charter charter, UUID player);
    }

    @FunctionalInterface
    public interface DirectorChanged {
        void onDirectorChanged(MinecraftServer server, Charter charter, UUID previous, UUID next);
    }

    @FunctionalInterface
    public interface WentDormant {
        void onWentDormant(MinecraftServer server, Charter charter);
    }

    @FunctionalInterface
    public interface Revived {
        void onRevived(MinecraftServer server, Charter charter, UUID director);
    }

    @FunctionalInterface
    public interface RemovalTold {
        void onRemovalTold(MinecraftServer server, ServerPlayer player, Charter charter);
    }

    @FunctionalInterface
    public interface AccountChanged {
        void onAccountChanged(MinecraftServer server, Charter charter, long delta);
    }
}
