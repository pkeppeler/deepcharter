package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.client.pod.mixin.ChatComponentAccess;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import java.util.Optional;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.ChatComponent;

/**
 * Vanilla chat stays clear of the panels of the HUD that share its rows: it stops short of the cockpit's readout plate
 * on the right (#1888, ADR 0147), and starts right of the navigator's sonar scope or the operator's panel on the left
 * (#2731), which hang over the rows its lines fill. Those stay whole, so chat gives way: it is moved right and wraps
 * narrower, and its backdrop ends where vanilla's would, so it reaches nothing it did not before. It moves by the page
 * it shows, the taller one while it is open, so lines coming and going never move it.
 *
 * <p>For the plate: a line that arrives with a warning (the first lava burn's, beside COOLANT DRY) was hidden under it
 * on a small GUI. While it shares rows with chat, chat's backdrop ends {@link CockpitLook#chatGap} left of it and both
 * read in full. Chat is narrowed, never covered: the line that arrives with a warning says what to do about it.
 *
 * <p>The move and the cap are worked out once a client tick, and chat rewraps only when the cap changes: a warning
 * that widens the plate rewraps chat once, and both lift when the panel leaves chat's rows or the rider gets out.
 */
public final class ChatKeepsClear {
    /** Vanilla's chat (26.3 {@code ChatComponent}): its lowest line's bottom sits this far above the GUI's bottom. */
    private static final int BOTTOM = 40;
    /**
     * And a line's backdrop reaches this far past the wrap width, in chat units: the 4 its text is indented by and the
     * 8 the backdrop runs on past it.
     */
    private static final int BACKDROP = 12;
    /** The narrowest chat vanilla offers (its width option at 0), which the cap never goes under. */
    private static final int NARROWEST = ChatComponent.getWidth(0.0);

    /** How long vanilla's closed chat shows a line: 10 seconds. */
    private static final int SHOWN_TICKS = 200;

    /** The widest chat may wrap now, in GUI pixels; no cap while chat is clear of every panel. */
    private static int cap = Integer.MAX_VALUE;

    /** How far right of vanilla's place chat is drawn now, in GUI pixels. */
    private static int shift;

    private ChatKeepsClear() {}

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(ChatKeepsClear::tick);
    }

    /**
     * Where chat's lowest line ends on a GUI {@code guiHeight} high, at any chat scale: the row under it is free of
     * chat, closed or open, down to the open chat's input box.
     */
    public static int bottom(int guiHeight) {
        return guiHeight - BOTTOM;
    }

    /** The width chat wraps to, in GUI pixels: vanilla's {@code vanilla}, or the cap when that is narrower. Mixin. */
    public static int width(int vanilla) {
        return Math.min(vanilla, cap);
    }

    /** How far right of vanilla's place chat is drawn, in GUI pixels. Mixin. */
    public static int shift() {
        return shift;
    }

    /**
     * The rows of chat showing now on a GUI {@code guiHeight} high, from their backdrop's left to its right; empty while
     * none shows.
     */
    public static Optional<HudKeepClear.Rect> showing(Minecraft client, int guiHeight) {
        ChatComponent chat = client.gui.hud.getChat();
        double scale = client.options.chatScale().get();
        if (!(scale > 0)) {
            return Optional.empty();
        }
        boolean open = chat.isChatFocused();
        int ticks = client.gui.hud.getGuiTicks();
        long lines = ((ChatComponentAccess) chat)
                .deepcharter$trimmedMessages().stream()
                        .limit(chat.getLinesPerPage())
                        .filter(line -> open || ticks - line.addedTime() < SHOWN_TICKS)
                        .count();
        if (lines == 0) {
            return Optional.empty();
        }
        int width = width(ChatComponent.getWidth(client.options.chatWidth().get()));
        int height = (int) Math.ceil(lines * rowHeight(client) * scale);
        return Optional.of(column(guiHeight, shift, width, scale, (int) Math.ceil(height / scale)));
    }

    /** One row of chat in GUI pixels, at the player's chat scale and line spacing. */
    public static double rowPitch(Minecraft client) {
        return rowHeight(client) * client.options.chatScale().get();
    }

    private static int rowHeight(Minecraft client) {
        return (int) (client.font.lineHeight * (client.options.chatLineSpacing().get() + 1.0));
    }

    private static void tick(Minecraft client) {
        int guiWidth = client.getWindow().getGuiScaledWidth();
        int guiHeight = client.getWindow().getGuiScaledHeight();
        shift = beside(client, guiHeight);
        Optional<HudKeepClear.Rect> plate = CockpitHud.plate(client, guiWidth, guiHeight);
        int now = shift == 0
                ? plate.map(found -> cap(found, guiHeight, client.options)).orElse(Integer.MAX_VALUE)
                : capBeside(shift, plate, guiWidth, guiHeight, client.options);
        if (now != cap) {
            cap = now;
            ((ChatComponentAccess) client.gui.hud.getChat()).deepcharter$refreshTrimmedMessages();
        }
    }

    /**
     * How far right chat moves to start {@link CockpitLook#chatGap} clear of every panel at the left that shares rows
     * with the page it shows now; 0 when none does.
     */
    private static int beside(Minecraft client, int guiHeight) {
        Options options = client.options;
        double scale = options.chatScale().get();
        if (!(scale > 0)) {
            return 0;
        }
        double page = client.gui.hud.getChat().isChatFocused()
                ? options.chatHeightFocused().get()
                : options.chatHeightUnfocused().get();
        HudKeepClear.Rect vanilla = column(
                guiHeight, 0, ChatComponent.getWidth(options.chatWidth().get()), scale, ChatComponent.getHeight(page));
        return Stream.of(SonarHud.box(client, guiHeight), OperatorHud.box(client, guiHeight))
                .flatMap(Optional::stream)
                .filter(vanilla::overlaps)
                .mapToInt(panel -> panel.right() + CockpitLook.current().chatGap())
                .max()
                .orElse(0);
    }

    /**
     * The widest chat may wrap moved {@code by} to the right: its backdrop ends where vanilla's would, on the screen,
     * and short of {@code plate} where that shares its rows.
     */
    private static int capBeside(
            int by, Optional<HudKeepClear.Rect> plate, int guiWidth, int guiHeight, Options options) {
        double scale = options.chatScale().get();
        int vanilla = ChatComponent.getWidth(options.chatWidth().get());
        HudKeepClear.Rect page = column(guiHeight, 0, vanilla, scale, tallestPage(options));
        int right = Math.min(guiWidth, page.right());
        if (plate.filter(page::overlaps).isPresent()) {
            right = Math.min(right, plate.get().x() - CockpitLook.current().chatGap());
        }
        return wrapFor(right - by, scale);
    }

    /**
     * The widest chat may wrap on a GUI {@code guiHeight} high, with the player's chat options, for its backdrop to end
     * clear of {@code plate}; {@link Integer#MAX_VALUE} when the plate is clear of chat's tallest page, or chat is not
     * drawn.
     */
    public static int cap(HudKeepClear.Rect plate, int guiHeight, Options options) {
        double scale = options.chatScale().get();
        if (!(scale > 0)) {
            return Integer.MAX_VALUE;
        }
        int vanilla = ChatComponent.getWidth(options.chatWidth().get());
        if (!column(guiHeight, 0, vanilla, scale, tallestPage(options)).overlaps(plate)) {
            return Integer.MAX_VALUE;
        }
        return wrapFor(plate.x() - CockpitLook.current().chatGap(), scale);
    }

    /** The wrap width that ends chat's backdrop within {@code room} GUI pixels of its own left. */
    private static int wrapFor(int room, double scale) {
        int units = (int) Math.floor(room / scale) - BACKDROP;
        return Math.max(NARROWEST, (int) Math.floor(units * scale));
    }

    /** The height of chat's taller page, open or closed, in chat units. */
    private static int tallestPage(Options options) {
        return ChatComponent.getHeight(Math.max(
                options.chatHeightFocused().get(), options.chatHeightUnfocused().get()));
    }

    /**
     * Where chat can draw on a GUI {@code guiHeight} high, moved {@code by} to the right and wrapping to {@code width}
     * GUI pixels at chat scale {@code scale}, with pages up to {@code pageHeight} chat units tall: from there to its
     * backdrop's right, and from its page's top to its lowest line's bottom. A whole page, not the lines it shows now,
     * so a cap that adds lines never moves the column it was worked out from.
     */
    private static HudKeepClear.Rect column(int guiHeight, int by, int width, double scale, int pageHeight) {
        int across = (int) Math.ceil(scale * (Math.ceil(width / scale) + BACKDROP));
        int height = (int) Math.ceil(pageHeight * scale);
        return new HudKeepClear.Rect("chat", by, bottom(guiHeight) - height, across, height);
    }
}
