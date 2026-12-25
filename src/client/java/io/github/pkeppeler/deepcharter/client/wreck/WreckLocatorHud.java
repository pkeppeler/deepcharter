package io.github.pkeppeler.deepcharter.client.wreck;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook.Layout;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.wreck.WreckHold;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * The wreck locator's panel (#1676), beside the scanner: in the cockpit left of the scanner's bezel, under the Ribbon;
 * on the plain HUD left of the scanner's map, or at top right with no scanner. Open, it holds a dial whose needle
 * points to the nearest wreck (up is the way the pod faces, marked by a tick), the compass point and the metres across
 * to it, whose it is, and how many metres down or up it lies, with what is in its hold under them for a locator that
 * reads it; with nothing in reach it says there is no signal and names the reach. Folded, it is a
 * title tab. The title names the locator's key as the player has bound it ({@link WreckLocatorKeys}). Anyone aboard a
 * pod with a locator sees it, as everyone aboard sees the scanner.
 */
public final class WreckLocatorHud {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "wreck_locator");
    private static final String KEY = "hud.deepcharter.wreck_locator.";

    /** Whether the panel is open; it starts open, so a new locator shows what it does. */
    private static boolean expanded = true;

    private WreckLocatorHud() {}

    public static void init() {
        HudElementRegistry.addLast(ID, WreckLocatorHud::extract);
        HudKeepClear.register(WreckLocatorHud::keepClear);
    }

    public static boolean expanded() {
        return expanded;
    }

    static void toggle() {
        expanded = !expanded;
    }

    /** The pod the local player rides, when it has a locator, so there is a panel to show. */
    private static Optional<PodEntity> pod(Minecraft client) {
        LocalPlayer player = client.player;
        return player != null
                        && player.getVehicle() instanceof PodEntity pod
                        && WreckLocator.reading(pod).isPresent()
                ? Optional.of(pod)
                : Optional.empty();
    }

    static boolean shown(Minecraft client) {
        return pod(client).isPresent();
    }

    private static Component title() {
        return Component.translatable(KEY + "title", Component.keybind("key.deepcharter.wreck_locator"));
    }

    /** The lines beside the dial, for {@code pod}'s reading. */
    private static List<Component> body(PodEntity pod, WreckLocator.Reading reading) {
        if (reading.unpowered()) {
            return List.of(Component.translatable(KEY + "no_power"), Component.translatable(KEY + "no_reading"));
        }
        if (!reading.found()) {
            return List.of(
                    Component.translatable(KEY + "none"),
                    Component.translatable(KEY + "reach", WreckLocator.reach(pod)));
        }
        Component point =
                Component.translatable(KEY + "point." + reading.compassPoint().toLowerCase(Locale.ROOT));
        Component depth = reading.metresDown() > 0
                ? Component.translatable(KEY + "down", reading.metresDown())
                : reading.metresUp() > 0
                        ? Component.translatable(KEY + "up", reading.metresUp())
                        : Component.translatable(KEY + "level");
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable(KEY + "whose." + reading.whose().name().toLowerCase(Locale.ROOT)));
        reading.chassis()
                .map(chassis -> KEY + "kind." + chassis)
                .filter(Language.getInstance()::has)
                .ifPresent(kind -> lines.add(Component.translatable(kind)));
        lines.add(Component.translatable(KEY + "across", point, reading.metresAcross()));
        lines.add(depth);
        return lines;
    }

    /**
     * The lines under the dial: what is in the hold, for a locator that reads it. A name too long for {@code width}
     * wraps: a hold takes any item.
     */
    private static List<Component> hold(Font font, WreckLocator.Reading reading, int width) {
        return reading.hold().map(WreckLocatorHud::holdLines).orElse(List.of()).stream()
                .flatMap(line -> font.getSplitter().splitLines(line, width, Style.EMPTY).stream())
                .<Component>map(line -> Component.literal(line.getString()))
                .toList();
    }

    private static List<Component> holdLines(WreckHold hold) {
        if (!hold.known()) {
            return List.of(Component.translatable(KEY + "hold_unknown"));
        }
        if (hold.best().isEmpty()) {
            return List.of(Component.translatable(KEY + "hold_empty"));
        }
        List<Component> lines = new ArrayList<>();
        for (WreckHold.Kind kind : hold.best()) {
            String name = new ItemStack(BuiltInRegistries.ITEM.getValue(kind.item()))
                    .getHoverName()
                    .getString()
                    .toUpperCase(Locale.ROOT);
            lines.add(Component.translatable(KEY + (lines.isEmpty() ? "hold" : "hold_also"), kind.count(), name));
        }
        if (hold.more() > 0) {
            lines.add(Component.translatable(KEY + (hold.more() == 1 ? "hold_more_one" : "hold_more"), hold.more()));
        }
        return lines;
    }

    /** What the panel says now, the title first: the title alone when folded, and nothing when it is not shown. */
    public static List<Component> lines(Minecraft client) {
        List<Component> lines = new ArrayList<>();
        pod(client).ifPresent(pod -> {
            lines.add(title());
            if (expanded()) {
                WreckLocator.Reading reading = WreckLocator.reading(pod).orElse(WreckLocator.Reading.NONE);
                lines.addAll(body(pod, reading));
                reading.hold().ifPresent(held -> lines.addAll(holdLines(held)));
            }
        });
        return lines;
    }

    /** The panel's box on a GUI {@code guiWidth} x {@code guiHeight} as it draws now; empty when it is not shown. */
    public static Optional<HudKeepClear.Rect> box(Minecraft client, int guiWidth, int guiHeight) {
        List<Component> lines = lines(client);
        if (lines.isEmpty()) {
            return Optional.empty();
        }
        ScannerLook.Locator look = ScannerLook.current().locator();
        Font font = client.font;
        int inner = 1 + look.pad();
        int right;
        int top;
        Optional<Layout> seated = CockpitHud.seated(client, guiWidth, guiHeight);
        if (seated.isPresent()) {
            right = ScannerHud.hasMap() ? seated.get().cap().left(guiWidth) - look.gap() : guiWidth - look.gap();
            top = seated.get().cap().top(guiHeight) + look.cockpitDrop();
        } else {
            Optional<HudKeepClear.Rect> scanner = ScannerHud.plainBox(client, guiWidth, guiHeight);
            int margin = ScannerLook.current().margin();
            right = scanner.map(rect -> rect.x() - look.gap()).orElse(guiWidth - margin);
            top = scanner.map(HudKeepClear.Rect::y).orElse(HudTop.margin(client) + margin);
        }
        int content = font.width(lines.getFirst());
        int height = 2 * inner + font.lineHeight - 1;
        Optional<PodEntity> ridden = pod(client);
        if (lines.size() > 1 && ridden.isPresent()) {
            WreckLocator.Reading reading = WreckLocator.reading(ridden.get()).orElse(WreckLocator.Reading.NONE);
            List<Component> beside = body(ridden.get(), reading);
            for (Component line : beside) {
                content = Math.max(content, look.dialPixels() + look.gap() + font.width(line));
            }
            List<Component> below = hold(font, reading, holdWidth(right));
            for (Component line : below) {
                content = Math.max(content, font.width(line));
            }
            height += 1 + bodyHeight(font, look, beside.size()) + below.size() * font.lineHeight;
        }
        int width = 2 * inner + content;
        return Optional.of(new HudKeepClear.Rect("wreck locator", right - width, top, width, height));
    }

    /** The room for a line of the hold in a panel ending at {@code right}: no wider than the scanner's bezel. */
    private static int holdWidth(int right) {
        return Math.min(right, CockpitLook.current().ribbon().cap().width())
                - 2 * (1 + ScannerLook.current().locator().pad());
    }

    private static int bodyHeight(Font font, ScannerLook.Locator look, int lines) {
        return Math.max(look.dialPixels(), lines * font.lineHeight);
    }

    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        box(client, guiWidth, guiHeight).ifPresent(into::add);
    }

    public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        Optional<PodEntity> ridden = pod(client);
        Optional<HudKeepClear.Rect> placed = box(client, graphics.guiWidth(), graphics.guiHeight());
        if (ridden.isEmpty() || placed.isEmpty()) {
            return;
        }
        PodEntity pod = ridden.get();
        HudKeepClear.Rect box = placed.get();
        ScannerLook.Locator look = ScannerLook.current().locator();
        Font font = client.font;
        graphics.fill(box.x(), box.y(), box.right(), box.bottom(), look.frameColor());
        graphics.fill(box.x() + 1, box.y() + 1, box.right() - 1, box.bottom() - 1, look.backColor());
        int left = box.x() + 1 + look.pad();
        int top = box.y() + 1 + look.pad();
        graphics.text(font, title(), left, top, look.titleColor());
        if (!expanded()) {
            return;
        }
        WreckLocator.Reading reading = WreckLocator.reading(pod).orElse(WreckLocator.Reading.NONE);
        int bodyTop = top + font.lineHeight;
        List<Component> beside = body(pod, reading);
        int bodyHeight = bodyHeight(font, look, beside.size());
        int dialTop = bodyTop + (bodyHeight - look.dialPixels()) / 2;
        dial(graphics, look, reading, pod.getYRot(), left, dialTop);
        int colour = reading.found() ? look.textColor() : look.noneColor();
        int textLeft = left + look.dialPixels() + look.gap();
        int textTop = bodyTop + (bodyHeight - beside.size() * font.lineHeight) / 2 + 1;
        for (Component line : beside) {
            graphics.text(font, line, textLeft, textTop, colour);
            textTop += font.lineHeight;
        }
        textTop = bodyTop + bodyHeight + 1;
        for (Component line : hold(font, reading, holdWidth(box.right()))) {
            graphics.text(font, line, left, textTop, colour);
            textTop += font.lineHeight;
        }
    }

    /**
     * The dial, {@code look.dialPixels()} square at ({@code left}, {@code top}): a ring, a tick at its top for the way
     * the pod at {@code yaw} faces, and a needle from the middle toward the wreck. With nothing in reach, only the
     * middle.
     */
    private static void dial(
            GuiGraphicsExtractor graphics,
            ScannerLook.Locator look,
            WreckLocator.Reading reading,
            float yaw,
            int left,
            int top) {
        int radius = look.dialPixels() / 2;
        int cx = left + radius;
        int cy = top + radius;
        for (int degrees = 0; degrees < 360; degrees += 10) {
            double a = Math.toRadians(degrees);
            dot(
                    graphics,
                    cx + (int) Math.round(Math.sin(a) * radius),
                    cy - (int) Math.round(Math.cos(a) * radius),
                    look.ringColor());
        }
        dot(graphics, cx, top, look.aheadColor());
        if (reading.found()) {
            double a = Math.toRadians(reading.relativeDegrees(yaw));
            for (int step = 1; step < radius; step++) {
                // Two pixels wide: the line and its neighbour half a pixel to the needle's right.
                for (double side : new double[] {0, 0.6}) {
                    dot(
                            graphics,
                            cx + (int) Math.round(Math.sin(a) * step + Math.cos(a) * side),
                            cy - (int) Math.round(Math.cos(a) * step - Math.sin(a) * side),
                            look.needleColor());
                }
            }
        }
        dot(graphics, cx, cy, reading.found() ? look.needleColor() : look.noneColor());
    }

    private static void dot(GuiGraphicsExtractor graphics, int x, int y, int colour) {
        graphics.fill(x, y, x + 1, y + 1, colour);
    }
}
