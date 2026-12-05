package io.github.pkeppeler.deepcharter.client.market;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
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
 * hotbar's left edge. On a GUI too narrow for even the balance there (213 x 120), it goes up to {@code accountY},
 * above the status rows. Shown while on a charter, in the same spot on foot and in the pilot's seat (#1642), so the
 * money never moves.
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

    /** Vanilla's crosshair sprite, this many GUI pixels square in the middle of the GUI. */
    private static final int CROSSHAIR = 15;

    private AccountHud() {}

    /** The line as it is drawn, {@code text}, and where: what is drawn and what is kept clear are this one box. */
    public record Placed(Component text, HudKeepClear.Rect box) {}

    public static void init() {
        HudElementRegistry.addLast(ID, AccountHud::extract);
        HudKeepClear.register(AccountHud::keepClear);
    }

    /**
     * Where the line goes on a GUI {@code guiWidth} x {@code guiHeight}, and in which form: {@code full}, the charter's
     * name and balance, or {@code money}, the balance alone, where the whole line would run into vanilla's status rows
     * or one of {@code covered} (the cockpit, the crosshair). The row is under chat's lowest line wherever the balance
     * fits there left of the status rows, which is every GUI of 320 or more wide, and otherwise {@code accountY} down,
     * above them. The row is chosen by the balance alone, never by what {@code covered} holds, so the line keeps its
     * spot on foot and seated (#1642).
     */
    public static Placed place(
            Font font, Component full, Component money, int guiWidth, int guiHeight, List<HudKeepClear.Rect> covered) {
        HudLook look = HudLook.current();
        HudKeepClear.Rect status = statusRows(guiWidth, guiHeight);
        int underChat = ChatKeepsClear.bottom(guiHeight) + look.accountChatGap();
        int top = line(font, money, underChat).overlaps(status)
                ? Math.min((int) (guiHeight * look.accountY()), guiHeight - VANILLA_STATUS_TOP - font.lineHeight - 1)
                : underChat;
        HudKeepClear.Rect whole = line(font, full, top);
        boolean fits = !whole.overlaps(status) && covered.stream().noneMatch(whole::overlaps);
        return fits ? new Placed(full, whole) : new Placed(money, line(font, money, top));
    }

    private static HudKeepClear.Rect line(Font font, Component text, int top) {
        return new HudKeepClear.Rect(
                "account line", HudLook.current().accountMargin(), top, font.width(text), font.lineHeight);
    }

    /** Vanilla's status rows (experience, health, food, armour and air) on a GUI {@code guiWidth} x {@code guiHeight}. */
    private static HudKeepClear.Rect statusRows(int guiWidth, int guiHeight) {
        return new HudKeepClear.Rect(
                "status rows",
                guiWidth / 2 - VANILLA_HOTBAR_HALF,
                guiHeight - VANILLA_STATUS_TOP,
                2 * VANILLA_HOTBAR_HALF,
                VANILLA_STATUS_HEIGHT);
    }

    /** The line drawn now on a GUI {@code guiWidth} x {@code guiHeight}, or empty when the player is on no charter. */
    public static Optional<Placed> placed(Minecraft client, int guiWidth, int guiHeight) {
        return text().flatMap(full -> ClientCharter.view()
                .map(charter -> place(
                        client.font,
                        full,
                        money(charter.balance()),
                        guiWidth,
                        guiHeight,
                        covered(client, guiWidth, guiHeight))));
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
