package io.github.pkeppeler.deepcharter.client.charter;

import io.github.pkeppeler.deepcharter.charter.CharterSidebar;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.NumberFormat;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import org.jspecify.annotations.Nullable;

/**
 * The charters' accounts in vanilla's scoreboard sidebar (#1940, ADR 0173), on this client. Vanilla draws it; this
 * wraps vanilla's element so that, while the sidebar shows the charters' objective ({@link CharterSidebar#OBJECTIVE}),
 * it is drawn only when it lists two or more charters ({@link #compares}), the player has not hidden it ({@link
 * CharterSidebarKeys}) and its box overlaps no other part of
 * the HUD that {@link HudKeepClear} lists: seated, the cockpit and the scanner's bezel take the right of the screen, so
 * it steps aside there and comes back on foot. A host's own objective in the slot is drawn as vanilla draws it.
 *
 * <p>The box is vanilla's own geometry (26.3's {@code Hud.displayScoreboardSidebar}): the widest of the title and
 * each row's name, ":" and score, 3 in from the right edge and 2 of backdrop round it; the rows end a third of their
 * height below the middle of the GUI, and the title sits one line above them. Past vanilla's 15 rows the width is
 * taken over every row, not only the 15 drawn, so the box can only be wider than what is drawn.
 */
public final class CharterSidebarHud {
    /** Vanilla shows at most this many rows. */
    private static final int MAX_ROWS = 15;

    /** Vanilla's order of the rows (26.3's {@code Hud.SCORE_DISPLAY_ORDER}): highest score first, ties by holder. */
    private static final Comparator<PlayerScoreEntry> VANILLA_ORDER = Comparator.comparingInt(PlayerScoreEntry::value)
            .reversed()
            .thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER);

    private static final int LINE = 9;
    private static final int EDGE = 3;
    private static final int BACKDROP = 2;

    private static final HudKeepClear.Source SOURCE = CharterSidebarHud::keepClear;

    /** Whether the player has hidden it; it starts shown, as the host asked for a score everyone sees. */
    private static boolean hidden;

    private CharterSidebarHud() {}

    public static void init() {
        HudElementRegistry.replaceElement(VanillaHudElements.SCOREBOARD, vanilla -> (graphics, deltaTracker) -> {
            Minecraft client = Minecraft.getInstance();
            if (objective(client).isEmpty() || drawn(client, graphics.guiWidth(), graphics.guiHeight())) {
                vanilla.extractRenderState(graphics, deltaTracker);
            }
        });
        HudKeepClear.register(SOURCE);
        HudKeepClear.yields(SOURCE);
    }

    public static boolean hidden() {
        return hidden;
    }

    static void toggle() {
        hidden = !hidden;
    }

    /** Sets whether it is hidden, for a test that must start from a known state and put it back. */
    // test-seam: client tests start from a shown sidebar and restore the player's choice in a finally
    public static void setHidden(boolean value) {
        hidden = value;
    }

    /**
     * The charters' objective when it is the one vanilla's sidebar shows this player: a sidebar slot of the player's
     * team colour comes first, as vanilla's does.
     */
    public static Optional<Objective> objective(Minecraft client) {
        LocalPlayer player = client.player;
        if (client.level == null || player == null) {
            return Optional.empty();
        }
        Scoreboard scoreboard = client.level.getScoreboard();
        @Nullable Objective shown = null;
        PlayerTeam team = scoreboard.getPlayersTeam(player.getScoreboardName());
        if (team != null && team.getColor().isPresent()) {
            shown = scoreboard.getDisplayObjective(team.getColor().get().displaySlot());
        }
        if (shown == null) {
            shown = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
        }
        return shown != null && shown.getName().equals(CharterSidebar.OBJECTIVE)
                ? Optional.of(shown)
                : Optional.empty();
    }

    /**
     * Whether the charters' objective lists enough charters to show (#2266). Read from the rows this client has now, so
     * the sidebar comes and goes as charters do, with no rejoin.
     */
    public static boolean compares(Objective objective) {
        return objective.getScoreboard().listPlayerScores(objective).stream()
                        .filter(entry -> CharterSidebar.isCharterRow(entry.owner()))
                        .count()
                >= CharterSidebar.FEWEST_CHARTERS;
    }

    /**
     * Where vanilla draws the charters' sidebar on a GUI {@code guiWidth} x {@code guiHeight}, whether or not it is
     * drawn now; empty when the sidebar shows another objective or none, and with fewer than {@link
     * CharterSidebar#FEWEST_CHARTERS} charters, when the sidebar is not drawn at all (#2266).
     */
    public static Optional<HudKeepClear.Rect> box(Minecraft client, int guiWidth, int guiHeight) {
        return objective(client)
                .filter(CharterSidebarHud::compares)
                .map(objective -> box(client.font, objective, guiWidth, guiHeight));
    }

    /** The rows vanilla draws, in its order. */
    private static List<PlayerScoreEntry> rows(Objective objective) {
        return objective.getScoreboard().listPlayerScores(objective).stream()
                .filter(entry -> !entry.isHidden())
                .sorted(VANILLA_ORDER)
                .limit(MAX_ROWS)
                .toList();
    }

    /** How much of a charter's money the drawn sidebar says. */
    public enum Says {
        NOTHING,
        /** Its balance, but not the debt it owes, whose row is past the last one drawn. */
        BALANCE,
        /** Its balance and whatever it owes. */
        ALL
    }

    /**
     * What the sidebar says now, on a GUI {@code guiWidth} x {@code guiHeight}, of the charter whose own row has the
     * holder {@code row} and which owes something when {@code owes}. The money line leaves out what is said here, so no
     * figure shows twice (#2266).
     */
    public static Says says(Minecraft client, int guiWidth, int guiHeight, String row, boolean owes) {
        Optional<Objective> objective = objective(client);
        if (objective.isEmpty() || !drawn(client, guiWidth, guiHeight)) {
            return Says.NOTHING;
        }
        List<String> owners =
                rows(objective.get()).stream().map(PlayerScoreEntry::owner).toList();
        if (!owners.contains(row)) {
            return Says.NOTHING;
        }
        return !owes || owners.contains(CharterSidebar.debtRow(row)) ? Says.ALL : Says.BALANCE;
    }

    private static HudKeepClear.Rect box(Font font, Objective objective, int guiWidth, int guiHeight) {
        Scoreboard scoreboard = objective.getScoreboard();
        NumberFormat format = objective.numberFormatOrDefault(StyledFormat.SIDEBAR_DEFAULT);
        List<PlayerScoreEntry> rows = rows(objective);
        int widest = font.width(objective.getDisplayName());
        int colon = font.width(":");
        for (PlayerScoreEntry row : rows) {
            Component name = PlayerTeam.formatNameForTeam(scoreboard.getPlayersTeam(row.owner()), row.ownerName());
            int score = font.width(row.formatValue(format));
            widest = Math.max(widest, font.width(name) + (score > 0 ? colon + score : 0));
        }
        int rowsHeight = rows.size() * LINE;
        int bottom = guiHeight / 2 + rowsHeight / 3;
        int left = guiWidth - widest - EDGE - BACKDROP;
        int right = guiWidth - EDGE + BACKDROP;
        int top = bottom - rowsHeight - LINE - 1;
        return new HudKeepClear.Rect("charter accounts", left, top, right - left, bottom - top);
    }

    /**
     * Whether the charters' sidebar is drawn now on a GUI {@code guiWidth} x {@code guiHeight}: it is shown, not
     * hidden by the player, and clear of every other part of the HUD and of the crosshair, which a very wide row
     * (a balance past billions on the narrowest GUI) could reach.
     */
    public static boolean drawn(Minecraft client, int guiWidth, int guiHeight) {
        if (hidden) {
            return false;
        }
        Optional<HudKeepClear.Rect> box = box(client, guiWidth, guiHeight);
        if (box.isEmpty() || box.get().overlaps(AccountHud.crosshair(guiWidth, guiHeight))) {
            return false;
        }
        // Not the money line either: it asks whether this is drawn, so asking it here would never end. The top margin
        // is for the notch, in the middle: the sidebar at the right edge stays.
        return HudKeepClear.rectsExcept(Set.of(SOURCE, AccountHud.KEEP_CLEAR), client, guiWidth, guiHeight).stream()
                .noneMatch(
                        rect -> !rect.what().equals(HudTop.STRIP) && box.get().overlaps(rect));
    }

    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        if (drawn(client, guiWidth, guiHeight)) {
            box(client, guiWidth, guiHeight).ifPresent(into::add);
        }
    }
}
