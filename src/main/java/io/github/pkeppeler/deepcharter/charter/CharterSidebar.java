package io.github.pkeppeler.deepcharter.charter;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.market.Money;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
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
 * highest first, dormant charters included. A friendly way to keep score, it does not replace SPEC's records board.
 *
 * <p>The rows live in a dummy objective, {@link #OBJECTIVE}, on the server's scoreboard, so vanilla sorts them, saves
 * them with the world and sends them to every player, a late joiner too. Each row's holder is the charter's id, never
 * its name, so a player of the same name cannot share it; the row shows the name and the exact balance through the
 * score's display name and number format. The score itself, which only sorts, is the balance capped at
 * {@code Integer.MAX_VALUE}: two charters at or past that cap tie, and vanilla orders a tie by holder, so the richer
 * can sit below the poorer while both rows show their exact balances.
 *
 * <p>The sidebar slot is claimed only when the mod makes the objective, and only if the slot is empty: a host who puts
 * another objective there, or clears the slot with {@code /scoreboard objectives setdisplay sidebar}, keeps that choice
 * across restarts. A host who removes the objective itself gets it back on the next change or restart, every row
 * rebuilt, and in the slot again if the slot is empty. Each player can hide it on their own screen (the client's
 * {@code CharterSidebarHud}).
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
    static final String DEBT_KEY = "sidebar.deepcharter.charters.debt";

    /** The most characters (code points, so an emoji is one) of a charter's name the row shows. */
    public static final int NAME_CHARS = 14;

    private CharterSidebar() {}

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(CharterSidebar::rebuild);
        CharterEvents.FOUNDED.register(CharterSidebar::show);
        CharterEvents.ACCOUNT_CHANGED.register((server, charter, change) -> show(server, charter));
    }

    /**
     * Writes every charter's row and drops any row whose charter is gone; makes the objective first if it is missing.
     * Does nothing, and logs why, while the saved charters are unreadable.
     */
    public static void rebuild(MinecraftServer server) {
        if (!Charters.isReadable(server)) {
            DeepCharter.LOGGER.warn(
                    "The charter accounts sidebar was not rebuilt: the saved charters are of a version this build"
                            + " cannot read, so its rows stay as they were");
            return;
        }
        Scoreboard scoreboard = server.getScoreboard();
        Objective objective = objective(scoreboard);
        Set<String> holders = new HashSet<>();
        for (Charter charter : Charters.allOrThrow(server)) {
            write(scoreboard, objective, charter);
            holders.addAll(rowOwners(charter));
        }
        for (PlayerScoreEntry entry : scoreboard.listPlayerScores(objective)) {
            if (!holders.contains(entry.owner())) {
                scoreboard.resetSinglePlayerScore(ScoreHolder.forNameOnly(entry.owner()), objective);
            }
        }
    }

    /**
     * Writes {@code charter}'s row as it is now. When the objective is gone (a host removed it) or holds another number
     * of rows than there are charters (a host reset some), every row is rebuilt instead, so the sidebar never lists
     * only the charters that changed since.
     */
    public static void show(MinecraftServer server, Charter charter) {
        Scoreboard scoreboard = server.getScoreboard();
        @Nullable Objective objective = scoreboard.getObjective(OBJECTIVE);
        if (objective == null || missingRows(server, scoreboard, objective, charter)) {
            rebuild(server);
            return;
        }
        write(scoreboard, objective, charter);
    }

    /** True when a row of another charter is gone or stale. */
    private static boolean missingRows(
            MinecraftServer server, Scoreboard scoreboard, Objective objective, Charter changed) {
        Set<String> rows = scoreboard.listPlayerScores(objective).stream()
                .map(PlayerScoreEntry::owner)
                .collect(Collectors.toSet());
        rows.remove(holder(changed).getScoreboardName());
        rows.remove(debtHolder(changed).getScoreboardName());
        Set<String> wanted = new HashSet<>();
        for (Charter charter : Charters.allOrThrow(server)) {
            if (!charter.id().equals(changed.id())) {
                wanted.addAll(rowOwners(charter));
            }
        }
        return !rows.equals(wanted);
    }

    /** The holders' names of the rows {@code charter} has: one, and a second while it owes. */
    private static List<String> rowOwners(Charter charter) {
        String own = holder(charter).getScoreboardName();
        return charter.debt() > 0 ? List.of(own, debtHolder(charter).getScoreboardName()) : List.of(own);
    }

    /** The row's holder: the charter's id, which no player name can be. */
    public static ScoreHolder holder(Charter charter) {
        return ScoreHolder.forNameOnly(charter.id().value().toString());
    }

    /** The fewest charters the sidebar is shown for (#2266): a score with one entry compares nothing. */
    public static final int FEWEST_CHARTERS = 2;

    private static final String DEBT_SUFFIX = "~debt";

    /** Whether the row of holder {@code owner} is a charter's own, not the row under it that says what it owes. */
    public static boolean isCharterRow(String owner) {
        return !owner.endsWith(DEBT_SUFFIX);
    }

    /**
     * The holder of the second row of a charter in debt. Vanilla orders rows of one score by holder, so it stands
     * right under the charter's own.
     */
    public static ScoreHolder debtHolder(Charter charter) {
        return ScoreHolder.forNameOnly(debtRow(holder(charter).getScoreboardName()));
    }

    /** The holder of the debt row under the charter's own row, whose holder is {@code row}. */
    public static String debtRow(String row) {
        return row + DEBT_SUFFIX;
    }

    /**
     * The objective, made when it is missing and then put in the sidebar slot if the slot is empty. A slot a host
     * cleared or filled while the objective exists is never touched; a host who removes the objective gets it back,
     * rows and all, on the next change, in the slot only if the slot is empty.
     */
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

    /**
     * The charter's row, and under it what it owes while it owes: on a row of its own, since a name, a balance and a
     * debt side by side would reach the crosshair on a narrow GUI.
     */
    private static void write(Scoreboard scoreboard, Objective objective, Charter charter) {
        int value = (int) Math.min(charter.account(), Integer.MAX_VALUE);
        ScoreAccess score = scoreboard.getOrCreatePlayerScore(holder(charter), objective, true);
        score.display(Component.literal(shownName(charter.name())));
        score.numberFormatOverride(new FixedFormat(money(charter.account())));
        score.set(value);
        if (charter.debt() == 0) {
            scoreboard.resetSinglePlayerScore(debtHolder(charter), objective);
            return;
        }
        ScoreAccess owed = scoreboard.getOrCreatePlayerScore(debtHolder(charter), objective, true);
        owed.display(Component.literal(" "));
        owed.numberFormatOverride(new FixedFormat(debt(charter.debt())));
        owed.set(value);
    }

    /**
     * The name as the row shows it: at most {@link #NAME_CHARS} characters, the last an ellipsis when it is cut, so the
     * sidebar stays clear of the crosshair on the narrowest GUI (320 wide) with a $9,999,999 balance. It counts code
     * points, so a cut never splits a surrogate pair (an emoji) and leaves half of it behind (#2012).
     */
    public static String shownName(String name) {
        if (name.codePointCount(0, name.length()) <= NAME_CHARS) {
            return name;
        }
        return name.substring(0, name.offsetByCodePoints(0, NAME_CHARS - 1)) + "\u2026";
    }

    /** The balance as the row shows it, "$12,345". */
    public static Component money(long balance) {
        return Component.translatable(MONEY_KEY, Money.format(balance)).withStyle(ChatFormatting.GREEN);
    }

    /** What a charter owes without the word, "-$100,000", for a money line too narrow for {@link #debt}. */
    public static Component debtShort(long owed) {
        return Component.translatable("hud.deepcharter.account_debt_short", Money.format(owed))
                .withStyle(ChatFormatting.RED);
    }

    /** What a charter owes, as the row under it shows it: "owes $2,000". */
    public static Component debt(long owed) {
        return Component.translatable(DEBT_KEY, Money.format(owed)).withStyle(ChatFormatting.RED);
    }
}
