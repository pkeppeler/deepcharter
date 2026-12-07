package io.github.pkeppeler.deepcharter.client.market;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.theme.ReadoutLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionHud;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
 * same spot on foot and in the pilot's seat (#1642), so the money never moves.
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

    private static final HudKeepClear.Source SOURCE = AccountHud::keepClear;

    private AccountHud() {}

    /** The line as it is drawn, {@code text}, and where: what is drawn and what is kept clear are this one box. */
    public record Placed(Component text, HudKeepClear.Rect box) {}

    public static void init() {
        HudElementRegistry.addLast(ID, AccountHud::extract);
        HudKeepClear.register(SOURCE);
        // It steps aside for a transmission: on a short GUI the panel has no room that is not on the line (#1476).
        HudKeepClear.yields(SOURCE);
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
     */
    public static Placed place(
            Font font, Component full, Component money, int guiWidth, int guiHeight, List<HudKeepClear.Rect> covered) {
        HudLook look = HudLook.current();
        HudKeepClear.Rect status = statusRows(guiWidth, guiHeight);
        int underChat = ChatKeepsClear.bottom(guiHeight) + look.accountChatGap();
        int top = line(font, money(WIDEST_LAID_OUT), underChat).overlaps(status)
                ? Math.max(
                        Math.min(
                                (int) (guiHeight * look.accountY()),
                                guiHeight - VANILLA_STATUS_TOP - font.lineHeight - 1),
                        ReadoutLook.current().blockBottom(guiHeight))
                : underChat;
        HudKeepClear.Rect whole = line(font, full, top);
        boolean fits = !whole.overlaps(status) && covered.stream().noneMatch(whole::overlaps);
        return fits ? new Placed(full, whole) : new Placed(money, line(font, money, top));
    }

    private static HudKeepClear.Rect line(Font font, Component text, int top) {
        return new HudKeepClear.Rect(
                "account line", HudLook.current().accountMargin(), top, font.width(text), font.lineHeight);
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
     * The line drawn now on a GUI {@code guiWidth} x {@code guiHeight}, or empty when the player is on no charter or
     * a transmission's panel is over it, where the line waits for the panel to go rather than show cut at its edge.
     */
    public static Optional<Placed> placed(Minecraft client, int guiWidth, int guiHeight) {
        return text().flatMap(full -> ClientCharter.view()
                        .map(charter -> place(
                                client.font,
                                full,
                                money(charter.balance()),
                                guiWidth,
                                guiHeight,
                                covered(client, guiWidth, guiHeight))))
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

    /**
     * The whole line, the charter's name and balance, or empty when the player is on no charter. Public so tests can
     * check it without reading pixels.
     */
    public static Optional<Component> text() {
        return ClientCharter.view().map(charter -> whole(charter.name(), charter.balance()));
    }

    /** The whole line for a charter named {@code name} with {@code balance} dollars: "Name  $12,345". */
    public static Component whole(String name, long balance) {
        return Component.translatable(KEY, name, grouped(balance));
    }

    /** The balance alone, "$12,345", grouped as in the whole line so the money reads the same in both. */
    public static Component money(long balance) {
        return Component.translatable(MONEY_KEY, grouped(balance));
    }

    private static String grouped(long balance) {
        // Locale.US so the thousands separator is the same on every machine.
        return String.format(Locale.US, "%,d", balance);
    }

    public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        placed(client, graphics.guiWidth(), graphics.guiHeight())
                .ifPresent(line -> graphics.text(
                        client.font,
                        line.text(),
                        line.box().x(),
                        line.box().y(),
                        HudLook.current().accountColor()));
    }
}
