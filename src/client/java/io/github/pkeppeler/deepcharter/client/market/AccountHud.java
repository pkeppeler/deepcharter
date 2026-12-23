package io.github.pkeppeler.deepcharter.client.market;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterSidebar;
import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarHud;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.theme.ReadoutLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionHud;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.market.Money;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The charter's name and balance at the left edge, in the row under chat's lowest line (#1919): chat never reaches it,
 * closed or open (the open chat's input box is lower still), and vanilla's status rows start right of it, at the
 * hotbar's left edge. On a GUI narrower than vanilla's narrowest (213 x 120), it goes up to {@code accountY}, above
 * the status rows, but never above the bottom of the block readout's room (#1871). Shown while on a charter, in the
 * same spot on foot and in the pilot's seat (#1642), so the money never moves. While the charter owes, the line says
 * that too (#2272, {@link #place}). While the charter accounts sidebar is drawn with this charter's row on it, the
 * line leaves out what the sidebar says (#2266), so no figure shows twice.
 */
public final class AccountHud {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "account");
    /** The account line's lang key. */
    public static final String KEY = "hud.deepcharter.account";

    /** The balance alone, which the line falls back to where the whole of it would run into something. */
    public static final String MONEY_KEY = "hud.deepcharter.account_money";

    /**
     * Vanilla's armour and air row, the top of its status rows over the hotbar, is this far above the bottom of the GUI
     * (26.3's {@code Hud}), and the rows are this tall down to the hotbar.
     */
    private static final int VANILLA_STATUS_TOP = 49;

    private static final int VANILLA_STATUS_HEIGHT = 26;

    /** Half vanilla's hotbar; its status rows start at the hotbar's left edge. */
    private static final int VANILLA_HOTBAR_HALF = 91;

    /**
     * The balance the row is laid out for, $9,999,999: on the narrowest GUI (320 wide) it fits under chat left of the
     * status rows, and a GUI too narrow for it puts the line above them instead.
     */
    private static final long WIDEST_LAID_OUT = 9_999_999;

    /** Vanilla's crosshair sprite, this many GUI pixels square in the middle of the GUI. */
    private static final int CROSSHAIR = 15;

    /** This line's source of what a popup keeps clear of. */
    public static final HudKeepClear.Source KEEP_CLEAR = AccountHud::keepClear;

    private AccountHud() {}

    /** The rows as they are drawn, top to bottom, and where: what is drawn and what is kept clear are this one box. */
    public record Placed(List<Component> rows, HudKeepClear.Rect box) {}

    public static void init() {
        // hud-top-ok: it sits low, from the bottom edge or far down a narrow GUI
        HudElementRegistry.addLast(ID, AccountHud::extract);
        HudKeepClear.register(KEEP_CLEAR);
        // It steps aside for a transmission: on a short GUI the panel has no room that is not on the line (#1476).
        HudKeepClear.yields(KEEP_CLEAR);
    }

    /**
     * Where the line goes on a GUI {@code guiWidth} x {@code guiHeight}, and in which form.
     *
     * <p>The row is the GUI's alone: under chat's lowest line wherever a balance of {@link #WIDEST_LAID_OUT} fits there
     * left of vanilla's status rows, which is every GUI of 320 or more wide, and otherwise {@code accountY} down, above
     * them, but never above the bottom of the block readout's room (#1871: on a narrow GUI over 216 high {@code
     * accountY} put the line on the readout's hint). That room ends at least {@link ReadoutLook#CLEAR_OF_VANILLA} above
     * the bottom, so the line still clears the status rows. Neither the balance nor the pose moves it, so the money
     * never moves (#1642) and never lands on chat (#1919).
     *
     * <p>The form is {@code full}, the charter's name and balance, while the whole line fits left of the status rows
     * and clear of {@code covered} (the cockpit, the crosshair), and {@code money}, the balance alone, otherwise. The
     * status rows count seated too, where the cockpit hides them, so getting in or out never changes the form; a
     * growing balance or a longer name can. The balance always shows in full: one wider than the room runs on toward
     * the status rows, never up onto chat.
     *
     * <p>While {@code debt} is owed, the same line ends with it where that fits; otherwise it is a second row under the
     * name and balance, or under the balance alone where the name does not fit, and a figure too wide for the sidebar's
     * word is written "-$100,000".
     */
    public static Placed place(
            Font font,
            String name,
            long balance,
            long debt,
            int guiWidth,
            int guiHeight,
            List<HudKeepClear.Rect> covered) {
        HudKeepClear.Rect status = statusRows(guiWidth, guiHeight);
        Component full = named(name, balance);
        Component money = money(balance);
        Optional<Component> owes = owes(debt);
        List<Component> one = List.of(owes.map(owed -> joined(full, owed)).orElse(full));
        HudKeepClear.Rect single = box(font, one, top(font, 1, guiWidth, guiHeight));
        if (fits(single, status, covered)) {
            return new Placed(one, single);
        }
        if (owes.isEmpty()) {
            return new Placed(List.of(money), box(font, List.of(money), single.y()));
        }
        int top = top(font, 2, guiWidth, guiHeight);
        Component first = fits(box(font, List.of(full), top), status, covered) ? full : money;
        List<Component> rows = List.of(first, owedFitting(font, debt, top, status, covered));
        return new Placed(rows, box(font, rows, top));
    }

    /** The line when all it has to say is what is owed: the sidebar says the balance and cut the debt's row. */
    private static Placed owedOnly(Font font, long debt, int guiWidth, int guiHeight, List<HudKeepClear.Rect> covered) {
        int top = top(font, 1, guiWidth, guiHeight);
        List<Component> rows = List.of(owedFitting(font, debt, top, statusRows(guiWidth, guiHeight), covered));
        return new Placed(rows, box(font, rows, top));
    }

    /**
     * What is owed as a row of its own at {@code top} says it: "owes $2,000", the sidebar's words, or "-$100,000" where
     * those reach the status rows or {@code covered}.
     */
    private static Component owedFitting(
            Font font, long debt, int top, HudKeepClear.Rect status, List<HudKeepClear.Rect> covered) {
        Component owed = CharterSidebar.debt(debt);
        return fits(box(font, List.of(owed), top), status, covered) ? owed : CharterSidebar.debtShort(debt);
    }

    /**
     * Where the first of {@code rows} rows goes. Two rows start right at chat's lowest edge, with no gap, so that both
     * stay above the hotbar's off-hand slot.
     */
    private static int top(Font font, int rows, int guiWidth, int guiHeight) {
        HudLook look = HudLook.current();
        int underChat = ChatKeepsClear.bottom(guiHeight) + (rows == 1 ? look.accountChatGap() : 0);
        return box(font, List.of(money(WIDEST_LAID_OUT)), ChatKeepsClear.bottom(guiHeight) + look.accountChatGap())
                        .overlaps(statusRows(guiWidth, guiHeight))
                ? Math.max(
                        Math.min(
                                (int) (guiHeight * look.accountY()),
                                guiHeight - VANILLA_STATUS_TOP - height(font, rows) - 1),
                        ReadoutLook.current().blockBottom(guiHeight))
                : underChat;
    }

    /** From one row to the next: a pixel less than a line, which still keeps a descender off the row below. */
    private static int rowPitch(Font font) {
        return font.lineHeight - 1;
    }

    private static int height(Font font, int rows) {
        return font.lineHeight + (rows - 1) * rowPitch(font);
    }

    private static boolean fits(HudKeepClear.Rect box, HudKeepClear.Rect status, List<HudKeepClear.Rect> covered) {
        return !box.overlaps(status) && covered.stream().noneMatch(box::overlaps);
    }

    private static HudKeepClear.Rect box(Font font, List<Component> rows, int top) {
        return new HudKeepClear.Rect(
                "account line",
                HudLook.current().accountMargin(),
                top,
                rows.stream().mapToInt(font::width).max().orElseThrow(),
                height(font, rows.size()));
    }

    /** Vanilla's status rows (experience, health, food, armour, air) on a GUI {@code guiWidth} x {@code guiHeight}. */
    private static HudKeepClear.Rect statusRows(int guiWidth, int guiHeight) {
        return new HudKeepClear.Rect(
                "status rows",
                guiWidth / 2 - VANILLA_HOTBAR_HALF,
                guiHeight - VANILLA_STATUS_TOP,
                2 * VANILLA_HOTBAR_HALF,
                VANILLA_STATUS_HEIGHT);
    }

    /**
     * The line drawn now on a GUI {@code guiWidth} x {@code guiHeight}, or empty when the player is on no charter, when
     * the sidebar says all of it, or when a transmission's panel is over it, where the line waits for the panel to go
     * rather than show cut at its edge.
     */
    public static Optional<Placed> placed(Minecraft client, int guiWidth, int guiHeight) {
        return ClientCharter.view()
                .flatMap(charter -> switch (CharterSidebarHud.says(
                        client, guiWidth, guiHeight, charter.row(), charter.debt() > 0)) {
                    case ALL -> Optional.<Placed>empty();
                    case BALANCE ->
                        Optional.of(owedOnly(
                                client.font,
                                charter.debt(),
                                guiWidth,
                                guiHeight,
                                covered(client, guiWidth, guiHeight)));
                    case NOTHING ->
                        Optional.of(place(
                                client.font,
                                charter.name(),
                                charter.balance(),
                                charter.debt(),
                                guiWidth,
                                guiHeight,
                                covered(client, guiWidth, guiHeight)));
                })
                .filter(line -> TransmissionHud.panel(client, guiWidth, guiHeight)
                        .filter(line.box()::overlaps)
                        .isEmpty());
    }

    /**
     * What the whole line must not run into, or it gives way to the balance: the cockpit, and the crosshair, which a
     * short GUI (213 x 120) brings down to the line.
     */
    public static List<HudKeepClear.Rect> covered(Minecraft client, int guiWidth, int guiHeight) {
        List<HudKeepClear.Rect> covered = new ArrayList<>(CockpitHud.covers(client, guiWidth, guiHeight));
        covered.add(crosshair(guiWidth, guiHeight));
        return covered;
    }

    /** Vanilla's crosshair on a GUI {@code guiWidth} x {@code guiHeight}. */
    public static HudKeepClear.Rect crosshair(int guiWidth, int guiHeight) {
        return new HudKeepClear.Rect(
                "crosshair", (guiWidth - CROSSHAIR) / 2, (guiHeight - CROSSHAIR) / 2, CROSSHAIR, CROSSHAIR);
    }

    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        placed(client, guiWidth, guiHeight).ifPresent(line -> into.add(line.box()));
    }

    /** "Name  $12,345". */
    private static Component named(String name, long balance) {
        return Component.translatable(KEY, name, Money.format(balance));
    }

    /** "owes $2,000", as the sidebar says it, or empty for a charter that owes nothing. */
    private static Optional<Component> owes(long debt) {
        return debt > 0 ? Optional.of(CharterSidebar.debt(debt)) : Optional.empty();
    }

    private static Component joined(Component line, Component owed) {
        return Component.empty().append(line).append("  ").append(owed);
    }

    /** The balance alone, "$12,345", written as in the whole line. */
    public static Component money(long balance) {
        return Component.translatable(MONEY_KEY, Money.format(balance));
    }

    public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        placed(client, graphics.guiWidth(), graphics.guiHeight()).ifPresent(line -> {
            int y = line.box().y();
            for (Component row : line.rows()) {
                graphics.text(
                        client.font, row, line.box().x(), y, HudLook.current().accountColor());
                y += rowPitch(client.font);
            }
        });
    }
}
