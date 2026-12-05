package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.client.pod.mixin.ChatComponentAccess;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.ChatComponent;

/**
 * Vanilla chat stops short of the cockpit's readout plate (#1888, ADR 0147). On a small GUI chat's lines reach under
 * the plate, and a line that arrives with a warning (the first lava burn's, beside COOLANT DRY) hid it. While the
 * plate shares rows with chat, chat wraps narrower, so its backdrop ends {@link CockpitLook#chatGap} left of the plate
 * and both read in full. Chat is narrowed, never covered: the line that arrives with a warning says what to do about
 * it.
 *
 * <p>The cap is worked out once a client tick, and chat rewraps only when it changes: a warning that widens the plate
 * rewraps chat once, and the cap lifts when the plate leaves chat's rows or the pilot gets out.
 */
public final class ChatKeepsClear {
    /** Vanilla's chat (26.3 {@code ChatComponent}): its lowest line's bottom sits this far above the GUI's bottom. */
    static final int BOTTOM = 40;
    /**
     * And a line's backdrop reaches this far past the wrap width, in chat units: the 4 its text is indented by and the
     * 8 the backdrop runs on past it.
     */
    static final int BACKDROP = 12;
    /** The narrowest chat vanilla offers (its width option at 0), which the cap never goes under. */
    static final int NARROWEST = ChatComponent.getWidth(0.0);

    /** The widest chat may wrap now, in GUI pixels; no cap while the plate is clear of chat. */
    private static int cap = Integer.MAX_VALUE;

    private ChatKeepsClear() {}

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(ChatKeepsClear::tick);
    }

    /** The width chat wraps to, in GUI pixels: vanilla's {@code vanilla}, or the cap when that is narrower. Mixin. */
    public static int width(int vanilla) {
        return Math.min(vanilla, cap);
    }

    private static void tick(Minecraft client) {
        int now = cap(
                client,
                client.getWindow().getGuiScaledWidth(),
                client.getWindow().getGuiScaledHeight());
        if (now != cap) {
            cap = now;
            ((ChatComponentAccess) client.gui.hud.getChat()).deepcharter$refreshTrimmedMessages();
        }
    }

    /**
     * The widest chat may wrap on a GUI {@code guiWidth} x {@code guiHeight}, in GUI pixels, for its backdrop to end
     * clear of the plate as it draws now; {@link Integer#MAX_VALUE} with no plate.
     */
    public static int cap(Minecraft client, int guiWidth, int guiHeight) {
        return CockpitHud.plate(client, guiWidth, guiHeight)
                .map(plate -> cap(plate, guiHeight, client.options))
                .orElse(Integer.MAX_VALUE);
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
        double tallest = Math.max(
                options.chatHeightFocused().get(), options.chatHeightUnfocused().get());
        if (!column(guiHeight, vanilla, scale, ChatComponent.getHeight(tallest)).overlaps(plate)) {
            return Integer.MAX_VALUE;
        }
        int room = (int) Math.floor((plate.x() - CockpitLook.current().chatGap()) / scale) - BACKDROP;
        return Math.max(NARROWEST, (int) Math.floor(room * scale));
    }

    /**
     * Where chat can draw on a GUI {@code guiHeight} high, wrapping to {@code width} GUI pixels at chat scale {@code
     * scale}, with pages up to {@code pageHeight} chat units tall: from the left edge to its backdrop's right, and from
     * its tallest page's top to its lowest line's bottom. The tallest page, not the lines it shows now, so a cap that
     * adds lines never moves the column it was worked out from.
     */
    public static HudKeepClear.Rect column(int guiHeight, int width, double scale, int pageHeight) {
        int right = (int) Math.ceil(scale * (Math.ceil(width / scale) + BACKDROP));
        int height = (int) Math.ceil(pageHeight * scale);
        return new HudKeepClear.Rect("chat", 0, guiHeight - BOTTOM - height, right, height);
    }
}
