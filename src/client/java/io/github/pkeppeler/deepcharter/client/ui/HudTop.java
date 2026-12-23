package io.github.pkeppeler.deepcharter.client.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * The rows at the top of the screen that a camera notch may cover, which everything anchored to the top starts under
 * (#2251, ADR 0228). The player sets them in Video Settings, in screen pixels, so the margin stays the same size at
 * every GUI scale; it is 0 until set, and 0 in a window, which sits below the notch. It is read on every frame, so
 * going fullscreen and changing the GUI scale take effect at once.
 *
 * <p>SDL's safe area cannot set it: SDL fills that only outside macOS's own fullscreen Spaces, which is where
 * Minecraft's fullscreen is (ADR 0228).
 */
public final class HudTop {
    /** The most the slider gives, in screen pixels: about twice a MacBook's notch. */
    public static final int MOST = 160;

    private static final int VERSION = 1;
    private static final String KEY = "options.deepcharter.hud_top_margin";

    private static @Nullable OptionInstance<Integer> option;
    private static @Nullable Boolean pretendedFullscreen;

    private HudTop() {}

    /** The margin as a rectangle, which a part that places itself (a step popup, the objective line) keeps clear of. */
    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        int margin = margin(client);
        if (margin > 0) {
            into.add(new HudKeepClear.Rect("top margin", 0, 0, guiWidth, margin));
        }
    }

    /**
     * Keeps the parts that place themselves out of the margin, and moves vanilla's two centred top elements, the boss
     * bars and the player list, down with ours.
     */
    public static void init() {
        HudKeepClear.register(HudTop::keepClear);
        below(VanillaHudElements.BOSS_BAR);
        below(VanillaHudElements.PLAYER_LIST);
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

    /** The margin in GUI pixels, now. Client thread. */
    public static int margin(Minecraft client) {
        Boolean pretended = pretendedFullscreen;
        boolean fullscreen =
                pretended != null ? pretended : client.options.fullscreen().get();
        int pixels = option().get();
        return fullscreen && pixels > 0
                ? Math.ceilDiv(pixels, Math.max(1, client.getWindow().getGuiScale()))
                : 0;
    }

    /** The slider in Video Settings. */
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
                                    : Component.translatable(KEY + ".pixels", pixels)),
                    new OptionInstance.IntRange(0, MOST, false),
                    load(file()),
                    pixels -> save(file(), pixels));
            option = made;
        }
        return made;
    }

    /** Pretends the window is fullscreen or not, or with null stops pretending. */
    // test-seam: a client test cannot put its offscreen window in fullscreen on a notched screen
    public static void pretendFullscreen(@Nullable Boolean fullscreen) {
        pretendedFullscreen = fullscreen;
    }

    private static Path file() {
        return Minecraft.getInstance()
                .gameDirectory
                .toPath()
                .resolve("config")
                .resolve(DeepCharter.MOD_ID + "-hud.json");
    }

    /** The margin kept in {@code file}; 0 when there is none, or it is of another version or does not parse. */
    private static int load(Path file) {
        if (!Files.exists(file)) {
            return 0;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            return root.get("version").getAsInt() == VERSION
                    ? Math.clamp(root.get("topMargin").getAsInt(), 0, MOST)
                    : 0;
        } catch (IOException
                | JsonParseException
                | IllegalStateException
                | NumberFormatException
                | UnsupportedOperationException
                | NullPointerException e) {
            DeepCharter.LOGGER.warn("The HUD settings file {} cannot be read; the top margin is off", file, e);
            return 0;
        }
    }

    private static void save(Path file, int pixels) {
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        root.addProperty("topMargin", pixels);
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, root.toString(), StandardCharsets.UTF_8);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            DeepCharter.LOGGER.warn("Cannot write the HUD settings to {}; the top margin lasts this run", file, e);
        }
    }
}
