package io.github.pkeppeler.deepcharter.client.ui;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.ui.mixin.OptionsSubScreenAccess;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * The rows at the top of the screen that a camera notch may cover, which everything anchored to the top starts
 * under (#2251, ADR 0228). The player sets them in Accessibility Settings, in screen pixels, so the margin stays
 * the same size at every GUI scale; it is 0 until set, and 0 in a window, which sits below the notch. It is read
 * on every frame, so going fullscreen and changing the GUI scale take effect at once.
 *
 * <p>SDL's safe area cannot set it: SDL fills that only outside macOS's own fullscreen Spaces, which is where
 * Minecraft's fullscreen is (ADR 0228).
 */
public final class HudTop {
    /** The most the slider gives, in screen pixels: about twice a MacBook's notch. */
    public static final int MOST = 160;

    /** What the margin's keep-clear rectangle is called, for a part far from the notch that need not stay out of it. */
    public static final String STRIP = "top margin";

    /** The slider's step, in screen pixels. */
    private static final int STEP = 2;

    /**
     * The shapes (width over height) of a notched MacBook's whole panel, 1.54 to 1.55: an older MacBook is 1.6 and a
     * desktop display 1.78.
     */
    private static final double LOWEST_NOTCHED = 1.5;

    private static final double HIGHEST_NOTCHED = 1.57;

    /** How long after a join the hint waits, so it is not lost among the join's own lines: 5 seconds. */
    public static final int HINT_DELAY_TICKS = 100;

    private static final String KEY = "options.deepcharter.hud_top_margin";
    private static final String HINT_KEY = "message.deepcharter.hud.top_margin_hint";

    private static @Nullable OptionInstance<Integer> option;
    private static @Nullable HudTopFile file;
    private static @Nullable Boolean pretendedFullscreen;
    private static @Nullable Boolean pretendedMac;
    private static boolean warnedNoSlider;

    private HudTop() {}

    /**
     * Keeps the parts that place themselves out of the margin, moves vanilla's two centred top elements, the boss bars
     * and the player list, down with ours, and offers the slider to a player who may have a notch.
     */
    public static void init() {
        HudKeepClear.register(HudTop::keepClear);
        below(VanillaHudElements.BOSS_BAR);
        below(VanillaHudElements.PLAYER_LIST);
        ClientTickEvents.END_CLIENT_TICK.register(HudTop::hint);
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof AccessibilityOptionsScreen settings) {
                showWhereTheMarginEnds(settings);
            }
        });
    }

    /** While the slider is hovered or focused in fullscreen, a band as high as the margin lies over the screen top. */
    private static void showWhereTheMarginEnds(AccessibilityOptionsScreen screen) {
        @Nullable OptionsList list = ((OptionsSubScreenAccess) screen).deepcharter$list();
        @Nullable AbstractWidget slider = list == null ? null : list.findOption(option());
        if (slider == null) {
            // Another mod's options screen: the mixin that adds the slider is not required, so say so, once.
            if (!warnedNoSlider) {
                warnedNoSlider = true;
                DeepCharter.LOGGER.warn(
                        "Accessibility Settings has no HUD top margin slider: something replaced its options");
            }
            return;
        }
        ScreenEvents.afterExtract(screen).register((drawn, graphics, mouseX, mouseY, partialTick) -> {
            int margin = margin(Minecraft.getInstance());
            if (margin > 0 && slider.isHoveredOrFocused()) {
                graphics.nextStratum();
                graphics.fill(
                        0, 0, graphics.guiWidth(), margin, HudLook.current().topMarginBandColor());
                graphics.fill(
                        0,
                        margin - 1,
                        graphics.guiWidth(),
                        margin,
                        HudLook.current().topMarginEdgeColor());
            }
        });
    }

    /**
     * Whether a window {@code width} by {@code height} screen pixels has the shape of a notched MacBook's panel, which
     * in fullscreen is the whole panel.
     */
    public static boolean looksNotched(int width, int height) {
        double shape = (double) width / height;
        return shape >= LOWEST_NOTCHED && shape <= HIGHEST_NOTCHED;
    }

    /** Once ever, in chat: where the slider is, to a player who has not set it on what looks like a notched screen. */
    private static void hint(Minecraft client) {
        HudTopFile kept = kept();
        if (kept.hinted() || option().get() > 0) {
            return;
        }
        if (mac()
                && fullscreen(client)
                && client.player != null
                && client.player.tickCount >= HINT_DELAY_TICKS
                && client.gui.screen() == null
                && !client.gui.hud.isHidden()
                && looksNotched(
                        client.getWindow().getWidth(), client.getWindow().getHeight())) {
            client.gui.hud.getChat().addClientSystemMessage(Component.translatable(HINT_KEY));
            kept.save(0, true);
        }
    }

    /** The margin as a rectangle, which a part that places itself (a step popup, the objective line) keeps clear of. */
    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        int margin = margin(client);
        if (margin > 0) {
            into.add(new HudKeepClear.Rect(STRIP, 0, 0, guiWidth, margin));
        }
    }

    private static void below(Identifier element) {
        // hud-top-ok: this is the margin itself
        // keep-clear-ok: this moves vanilla's own element down; it draws nothing of its own
        HudElementRegistry.replaceElement(element, vanilla -> (graphics, deltaTracker) -> {
            int margin = margin(Minecraft.getInstance());
            if (margin == 0) {
                vanilla.extractRenderState(graphics, deltaTracker);
                return;
            }
            graphics.pose().pushMatrix();
            graphics.pose().translate(0, margin);
            vanilla.extractRenderState(graphics, deltaTracker);
            graphics.pose().popMatrix();
        });
    }

    private static boolean fullscreen(Minecraft client) {
        Boolean pretended = pretendedFullscreen;
        return pretended != null ? pretended : client.options.fullscreen().get();
    }

    private static boolean mac() {
        Boolean pretended = pretendedMac;
        return pretended != null ? pretended : Util.getPlatform() == Util.OS.OSX;
    }

    /** The margin in GUI pixels, now. Client thread. */
    public static int margin(Minecraft client) {
        int pixels = option().get();
        return fullscreen(client) && pixels > 0
                ? Math.ceilDiv(pixels, Math.max(1, client.getWindow().getGuiScale()))
                : 0;
    }

    /** The slider in Accessibility Settings, in screen pixels. */
    public static synchronized OptionInstance<Integer> option() {
        OptionInstance<Integer> made = option;
        if (made == null) {
            made = new OptionInstance<>(
                    KEY,
                    OptionInstance.cachedConstantTooltip(Component.translatable(KEY + ".tooltip")),
                    (caption, pixels) -> Component.translatable(
                            "options.generic_value",
                            caption,
                            pixels == 0
                                    ? Component.translatable("options.off")
                                    : Component.translatable(
                                            KEY + (fullscreen(Minecraft.getInstance()) ? ".pixels" : ".windowed"),
                                            pixels)),
                    new OptionInstance.IntRange(0, MOST / STEP, true)
                            .xmap(steps -> steps * STEP, pixels -> pixels / STEP, true),
                    kept().margin(),
                    // Setting it is finding it: the hint never shows after that.
                    pixels -> kept().save(pixels, true));
            option = made;
        }
        return made;
    }

    private static synchronized HudTopFile kept() {
        HudTopFile kept = file;
        if (kept == null) {
            Path config = Minecraft.getInstance().gameDirectory.toPath().resolve("config");
            kept = HudTopFile.in(config.resolve(DeepCharter.MOD_ID + "-hud.json"));
            file = kept;
        }
        return kept;
    }

    /** Pretends the window is fullscreen or not, or with null stops pretending. */
    // test-seam: a client test cannot put its offscreen window in fullscreen on a notched screen
    public static void pretendFullscreen(@Nullable Boolean fullscreen) {
        pretendedFullscreen = fullscreen;
    }

    /**
     * Pretends the computer is a Mac or not, and forgets that the hint has shown; with null stops pretending, and the
     * hint counts as shown again.
     */
    // test-seam: the hint shows only on a Mac, once per installation
    public static void pretendMac(@Nullable Boolean mac) {
        pretendedMac = mac;
        kept().save(option().get(), mac == null);
    }
}
