package io.github.pkeppeler.deepcharter.client.wreck;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.layer.Beat;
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
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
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

    /** Half of the vanilla crosshair, rounded up, over the middle of the GUI. */
    private static final int CROSSHAIR_REACH = 8;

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
        Component point = Component.translatable(KEY + "point."
                + WreckLocator.Reading.compassPoint(reading.dx(), reading.dz()).toLowerCase(Locale.ROOT));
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

    private static List<FormattedCharSequence> wrapped(Font font, List<Component> lines, int width) {
        return lines.stream().flatMap(line -> font.split(line, width).stream()).toList();
    }

    /**
     * The hold's lines that keep the panel above the crosshair: every kind the hold names on a line of its own; else
     * the count of the others behind the last name; else the best kind with that count; else with a bare "+2".
     */
    private static List<Component> fitted(Font font, WreckHold hold, int width, int most) {
        List<Component> full = holdLines(hold, hold.best().size());
        if (wrapped(font, full, width).size() <= most) {
            return full;
        }
        List<Component> joined = joinMore(hold, hold.best().size(), "");
        if (wrapped(font, joined, width).size() <= most) {
            return joined;
        }
        List<Component> one = joinMore(hold, 1, "");
        return wrapped(font, one, width).size() <= most ? one : joinMore(hold, 1, "_short");
    }

    /**
     * {@link #holdLines} of the best {@code shown} kinds, with the count of the others behind the last, {@code wording}
     * "_short" as a bare number.
     */
    private static List<Component> joinMore(WreckHold hold, int shown, String wording) {
        List<Component> lines = holdLines(hold, shown);
        int more = hold.more() + hold.best().size() - shown;
        if (more > 0 && lines.size() > 1) {
            Component whole = lines.removeLast();
            Component count = wording.isEmpty() ? whole : Component.translatable(KEY + "hold_more" + wording, more);
            lines.add(Component.empty().append(lines.removeLast()).append(" ").append(count));
        }
        return lines;
    }

    private static List<Component> holdLines(WreckHold hold, int shown) {
        if (!hold.known()) {
            return new ArrayList<>(List.of(Component.translatable(KEY + "hold_unknown")));
        }
        if (hold.best().isEmpty()) {
            return new ArrayList<>(List.of(Component.translatable(KEY + "hold_empty")));
        }
        List<Component> lines = new ArrayList<>();
        for (WreckHold.Kind kind : hold.best().subList(0, shown)) {
            String name = new ItemStack(BuiltInRegistries.ITEM.getValue(kind.item()))
                    .getHoverName()
                    .getString()
                    .toUpperCase(Locale.ROOT);
            lines.add(Component.translatable(KEY + (lines.isEmpty() ? "hold" : "hold_also"), kind.count(), name));
        }
        int more = hold.more() + hold.best().size() - shown;
        if (more > 0) {
            lines.add(Component.translatable(KEY + (more == 1 ? "hold_more_one" : "hold_more"), more));
        }
        return lines;
    }

    /** What the panel draws on a GUI of one size. */
    private record Layout(
            int right,
            int top,
            WreckLocator.Reading reading,
            List<Component> beside,
            List<Component> below,
            List<FormattedCharSequence> wrapped) {}

    private static Layout layout(Minecraft client, PodEntity pod, int guiWidth, int guiHeight) {
        ScannerLook.Locator look = ScannerLook.current().locator();
        Font font = client.font;
        int right;
        int top;
        Optional<CockpitLook.Layout> seated = CockpitHud.seated(client, guiWidth, guiHeight);
        if (seated.isPresent()) {
            right = ScannerHud.hasMap() ? seated.get().cap().left(guiWidth) - look.gap() : guiWidth - look.gap();
            top = seated.get().cap().top(guiHeight) + look.cockpitDrop();
            // On a narrow screen the open panel reaches under the band's middle, where the BEAT plate hangs in layer 7.
            // It stays lower there throughout, so that it does not jump as the plate comes and goes with each slab.
            if (expanded() && Beat.at(pod.level(), pod.getBlockY()).isPresent()) {
                CockpitHud.Box beat =
                        CockpitHud.beatBox(font, seated.get(), CockpitLook.current(), guiWidth, guiHeight);
                if (right - seated.get().cap().width() < beat.left() + beat.width()) {
                    top = Math.max(top, beat.top() + beat.height() + look.gap());
                }
            }
        } else {
            Optional<HudKeepClear.Rect> scanner = ScannerHud.plainBox(client, guiWidth, guiHeight);
            int margin = ScannerLook.current().margin();
            right = scanner.map(rect -> rect.x() - look.gap()).orElse(guiWidth - margin);
            top = scanner.map(HudKeepClear.Rect::y).orElse(HudTop.margin(client) + margin);
        }
        WreckLocator.Reading reading = WreckLocator.reading(pod).orElse(WreckLocator.Reading.NONE);
        if (!expanded()) {
            return new Layout(right, top, reading, List.of(), List.of(), List.of());
        }
        List<Component> beside = body(pod, reading);
        int above = top + 2 * (1 + look.pad()) + font.lineHeight + bodyHeight(font, look, beside.size());
        int most = (guiHeight / 2 - CROSSHAIR_REACH - above) / font.lineHeight;
        List<Component> below = reading.hold()
                .map(held -> fitted(font, held, holdWidth(right), most))
                .orElse(List.of());
        return new Layout(right, top, reading, beside, below, wrapped(font, below, holdWidth(right)));
    }

    /** What the panel says now, the title first: the title alone when folded, and nothing when it is not shown. */
    // test-seam: the words the panel draws, which the client tests read instead of its pixels
    public static List<Component> lines(Minecraft client) {
        List<Component> lines = new ArrayList<>();
        pod(client).ifPresent(pod -> {
            Layout layout = layout(
                    client,
                    pod,
                    client.getWindow().getGuiScaledWidth(),
                    client.getWindow().getGuiScaledHeight());
            lines.add(title());
            lines.addAll(layout.beside());
            lines.addAll(layout.below());
        });
        return lines;
    }

    /** The panel's box on a GUI {@code guiWidth} x {@code guiHeight} as it draws now; empty when it is not shown. */
    public static Optional<HudKeepClear.Rect> box(Minecraft client, int guiWidth, int guiHeight) {
        return pod(client).map(pod -> box(client, layout(client, pod, guiWidth, guiHeight)));
    }

    private static HudKeepClear.Rect box(Minecraft client, Layout layout) {
        ScannerLook.Locator look = ScannerLook.current().locator();
        Font font = client.font;
        int inner = 1 + look.pad();
        int content = font.width(title());
        int height = 2 * inner + font.lineHeight - 1;
        if (!layout.beside().isEmpty()) {
            for (Component line : layout.beside()) {
                content = Math.max(content, look.dialPixels() + look.gap() + font.width(line));
            }
            for (FormattedCharSequence line : layout.wrapped()) {
                content = Math.max(content, font.width(line));
            }
            height += 1
                    + bodyHeight(font, look, layout.beside().size())
                    + layout.wrapped().size() * font.lineHeight;
        }
        int width = 2 * inner + content;
        return new HudKeepClear.Rect("wreck locator", layout.right() - width, layout.top(), width, height);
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
        if (ridden.isEmpty()) {
            return;
        }
        PodEntity pod = ridden.get();
        Layout layout = layout(client, pod, graphics.guiWidth(), graphics.guiHeight());
        HudKeepClear.Rect box = box(client, layout);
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
        WreckLocator.Reading reading = layout.reading();
        int bodyTop = top + font.lineHeight;
        List<Component> beside = layout.beside();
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
        for (FormattedCharSequence line : layout.wrapped()) {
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
