package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.client.pod.mixin.ChatComponentAccess;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;

/**
 * Vanilla chat stays clear of the panels of the HUD that share its rows: it stops short of the cockpit's readout plate
 * on the right (#1888, ADR 0147), and starts right of the panels at the left that register for it with {@link
 * HudKeepClear#register(HudKeepClear.Source, HudKeepClear.Source)}, such as the navigator's sonar scope (#2731). Those
 * stay whole, so chat gives way while it can still be read: it is moved right and wraps narrower. It moves by the page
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
     * The rows of chat showing now on a GUI {@code guiHeight} high, from their backdrop's left to its right; empty
     * while none shows.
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

    /** Where chat goes: how far right of vanilla's place, and the widest it may wrap. */
    private record Place(int shift, int cap) {}

    private static void tick(Minecraft client) {
        Place now = place(
                client,
                client.getWindow().getGuiScaledWidth(),
                client.getWindow().getGuiScaledHeight());
        shift = now.shift();
        if (now.cap() != cap) {
            cap = now.cap();
            rewrap(client.gui.hud.getChat());
        }
    }

    /**
     * Rewraps chat to its width now, and leaves it scrolled to the message it had lowest in view: by the message and
     * not the row, since the newer messages below it take more or fewer rows at another width.
     */
    private static void rewrap(ChatComponent chat) {
        ChatComponentAccess access = (ChatComponentAccess) chat;
        List<GuiMessage.Line> lines = access.deepcharter$trimmedMessages();
        int scrolled = access.deepcharter$chatScrollbarPos();
        Optional<GuiMessage> inView = scrolled > 0 && scrolled < lines.size()
                ? Optional.of(lines.get(scrolled).parent())
                : Optional.empty();
        boolean news = access.deepcharter$newMessageSinceScroll();
        access.deepcharter$refreshTrimmedMessages();
        chat.resetChatScroll();
        inView.ifPresent(message -> {
            chat.scrollChat(IntStream.range(0, lines.size())
                    .filter(row -> lines.get(row).parent() == message)
                    .findFirst()
                    .orElse(scrolled));
            access.deepcharter$setNewMessageSinceScroll(news);
        });
    }

    /**
     * Right of the panels at the left that share rows with the page chat shows now, {@link CockpitLook#chatGap} clear
     * of them, its backdrop ending where vanilla's would, or further right where that leaves it under {@link
     * CockpitLook#chatReadable} (or the player's own width, when that is narrower), and never past the screen or the
     * plate. Where even that width does not fit, the panels give way: chat stays in vanilla's place, clear of the
     * plate, whose warnings stay whole.
     */
    private static Place place(Minecraft client, int guiWidth, int guiHeight) {
        Options options = client.options;
        Optional<HudKeepClear.Rect> plate = CockpitHud.plate(client, guiWidth, guiHeight);
        Place unmoved =
                new Place(0, plate.map(found -> cap(found, guiHeight, options)).orElse(Integer.MAX_VALUE));
        double scale = options.chatScale().get();
        if (!(scale > 0)) {
            return unmoved;
        }
        double page = client.gui.hud.getChat().isChatFocused()
                ? options.chatHeightFocused().get()
                : options.chatHeightUnfocused().get();
        int width = ChatComponent.getWidth(options.chatWidth().get());
        HudKeepClear.Rect vanilla = column(guiHeight, 0, width, scale, ChatComponent.getHeight(page));
        OptionalInt panel = HudKeepClear.besideChat(client, guiWidth, guiHeight).stream()
                .filter(vanilla::overlaps)
                .mapToInt(HudKeepClear.Rect::right)
                .max();
        if (panel.isEmpty()) {
            return unmoved;
        }
        CockpitLook look = CockpitLook.current();
        int moved = panel.getAsInt() + look.chatGap();
        int needed = Math.min(width, (int) Math.round(look.chatReadable() * scale));
        int end = moved + across(needed, scale);
        int furthest = Math.max(vanilla.width(), end);
        HudKeepClear.Rect tallest = column(guiHeight, 0, width, scale, tallestPage(options));
        HudKeepClear.Rect reach = new HudKeepClear.Rect("chat", 0, tallest.y(), furthest, tallest.height());
        int limit = plate.filter(reach::overlaps)
                .map(found -> found.x() - look.chatGap())
                .orElse(guiWidth);
        return end > limit ? unmoved : new Place(moved, wrapFor(Math.min(furthest, limit) - moved, scale));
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
        return Math.max(NARROWEST, wrapFor(plate.x() - CockpitLook.current().chatGap(), scale));
    }

    /** The wrap width that ends chat's backdrop within {@code room} GUI pixels of its own left. */
    private static int wrapFor(int room, double scale) {
        int units = (int) Math.floor(room / scale) - BACKDROP;
        return (int) Math.floor(units * scale);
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
        int height = (int) Math.ceil(pageHeight * scale);
        return new HudKeepClear.Rect("chat", by, bottom(guiHeight) - height, across(width, scale), height);
    }

    /** How wide the backdrop of chat wrapped to {@code width} at {@code scale} is, in GUI pixels. */
    private static int across(int width, double scale) {
        return (int) Math.ceil(scale * (Math.ceil(width / scale) + BACKDROP));
    }
}
