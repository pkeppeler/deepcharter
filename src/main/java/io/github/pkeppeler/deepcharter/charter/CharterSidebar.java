package io.github.pkeppeler.deepcharter.charter;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.FixedFormat;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.ScoreAccess;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.jspecify.annotations.Nullable;

/**
 * Every charter's account on vanilla's scoreboard sidebar (#1940, ADR 0173): one row per charter, its name and balance,
 * highest first, dormant charters included. It is a friendly way to keep score; it does not replace SPEC's records board.
 *
 * <p>The rows live in a dummy objective, {@link #OBJECTIVE}, on the server's scoreboard, so vanilla sorts them, saves
 * them with the world and sends them to every player, a late joiner too. Each row's holder is the charter's id, never
 * its name, so a player of the same name cannot share it; the row shows the name and the exact balance through the
 * score's display name and number format. The score itself, which only sorts, is the balance capped at
 * {@code Integer.MAX_VALUE}.
 *
 * <p>The sidebar slot is claimed once, when the objective is first made and only if the slot is empty: a host who puts
 * another objective there, or clears the slot with {@code /scoreboard objectives setdisplay sidebar}, keeps their
 * choice. Each player can hide it on their own screen (the client's {@code CharterSidebarHud}).
 *
 * <p>Every balance change goes through {@link Charters#deposit} or {@link Charters#spend}, which fire
 * {@link CharterEvents#ACCOUNT_CHANGED}; founding fires {@link CharterEvents#FOUNDED}. Server start rebuilds every row,
 * so a row is never stale after a change made by an older build.
 */
public final class CharterSidebar {
    /** The objective's name, which the client reads to tell the charters' sidebar from a host's own. */
    public static final String OBJECTIVE = "deepcharter_accounts";

    static final String TITLE_KEY = "sidebar.deepcharter.charters.title";
    static final String MONEY_KEY = "sidebar.deepcharter.charters.money";

    private CharterSidebar() {}

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(CharterSidebar::rebuild);
        CharterEvents.FOUNDED.register(CharterSidebar::show);
        CharterEvents.ACCOUNT_CHANGED.register((server, charter, delta) -> show(server, charter));
    }

    /**
     * Writes every charter's row and drops any row whose charter is gone; makes the objective first if it is missing.
     * Does nothing while the saved charters are unreadable.
     */
    public static void rebuild(MinecraftServer server) {
        if (!Charters.isReadable(server)) {
            return;
        }
        Scoreboard scoreboard = server.getScoreboard();
        Objective objective = objective(scoreboard);
        Set<String> holders = new HashSet<>();
        for (Charter charter : Charters.allOrThrow(server)) {
            write(scoreboard, objective, charter);
            holders.add(holder(charter).getScoreboardName());
        }
        for (PlayerScoreEntry entry : scoreboard.listPlayerScores(objective)) {
            if (!holders.contains(entry.owner())) {
                scoreboard.resetSinglePlayerScore(ScoreHolder.forNameOnly(entry.owner()), objective);
            }
        }
    }

    /** Writes {@code charter}'s row as it is now. */
    public static void show(MinecraftServer server, Charter charter) {
        Scoreboard scoreboard = server.getScoreboard();
        write(scoreboard, objective(scoreboard), charter);
    }

    /** The row's holder: the charter's id, which no player name can be. */
    public static ScoreHolder holder(Charter charter) {
        return ScoreHolder.forNameOnly(charter.id().value().toString());
    }

    /** The objective, made on first use and put in the empty sidebar slot then; never moved into the slot again. */
    public static Objective objective(Scoreboard scoreboard) {
        @Nullable Objective existing = scoreboard.getObjective(OBJECTIVE);
        if (existing != null) {
            return existing;
        }
        Objective made = scoreboard.addObjective(
                OBJECTIVE,
                ObjectiveCriteria.DUMMY,
                Component.translatable(TITLE_KEY),
                ObjectiveCriteria.RenderType.INTEGER,
                false,
                null);
        if (scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR) == null) {
            scoreboard.setDisplayObjective(DisplaySlot.SIDEBAR, made);
        }
        return made;
    }

    private static void write(Scoreboard scoreboard, Objective objective, Charter charter) {
        ScoreAccess score = scoreboard.getOrCreatePlayerScore(holder(charter), objective, true);
        score.display(Component.literal(charter.name()));
        score.numberFormatOverride(new FixedFormat(money(charter.account())));
        score.set((int) Math.min(charter.account(), Integer.MAX_VALUE));
    }

    /** The balance as the row shows it, "$12,345": exact past the score's int range. */
    public static Component money(long balance) {
        // Locale.US so the thousands separator is the same on every machine, as the account line's.
        return Component.translatable(MONEY_KEY, String.format(Locale.US, "%,d", balance))
                .withStyle(ChatFormatting.GREEN);
    }
}
