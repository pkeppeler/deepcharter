package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.colony.ClientFindSets;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook.Decal;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.client.ui.PixelDigits;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HeardContact;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.VoidBelow;
import io.github.pkeppeler.deepcharter.pod.VoidBelowTuning;
import io.github.pkeppeler.deepcharter.scanner.EchoedBlocks;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.scanner.SurveyMarks;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import org.jspecify.annotations.Nullable;

/**
 * Side-view minimap of the ridden pod's surroundings, top right. Pod facing runs left to right. Drawn only while the pod has a
 * working scanner; its reach and detail follow the scanner's tier ({@link ScanSlice}).
 *
 * <p>Draws the cells as the blocks' own textures (see {@link ScannerMap}) and everything else with fill() and text(), in the
 * fixed colours of {@link ScannerLook}: none of it reads world light, so the map is as readable in the dark of a deep layer as on the surface. It reads the
 * client's own chunk data and rescans every {@link ScannerTuning#rescanTicks()} ticks.
 */
public final class ScannerHud {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "scanner");
    private static final ScannerTuning TUNING = ScannerTuning.DEFAULT;
    private static final int TITLE_HEIGHT = 10;
    private static final int FRAME = 1;
    /** GUI pixels kept clear between the altimeter and the panel. */
    private static final int ALTIMETER_GAP = 4;

    /** The ridden pod's scan; null while the player rides no pod or its scanner is not working. */
    private static @Nullable ScanSlice slice;

    /** The gaps the ridden pod's scanner senses under it at the last scan (#1392), nearest first. */
    private static List<VoidBelow.Cavity> gaps = List.of();

    private static int ticksUntilScan;

    private ScannerHud() {}

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(ScannerHud::tick);
        HudElementRegistry.addLast(ID, ScannerHud::extract);
        HudKeepClear.register(ScannerHud::keepClear);
    }

    /**
     * The plain panel's frame on a GUI {@code guiWidth} x {@code guiHeight}, top right: the cells, their frame and the title above them.
     * What is drawn and what is kept clear are this one box.
     */
    private static HudKeepClear.Rect frame(int guiWidth, int guiHeight, ScanArea area) {
        int cell = cellSize(guiWidth, guiHeight, area);
        int left = cellLeft(guiWidth, guiHeight, area, -area.halfWidth()) - FRAME;
        int right = cellLeft(guiWidth, guiHeight, area, area.halfWidth()) + cell + FRAME;
        int top = ScannerLook.current().margin();
        int bottom = cellTop(guiWidth, guiHeight, area, -area.down()) + cell + FRAME;
        return new HudKeepClear.Rect("scanner panel", left, top, right - left, bottom - top);
    }

    /**
     * The plain panel's box on a GUI {@code guiWidth} x {@code guiHeight}, as {@link #extract} draws it: empty when
     * there is no map, or the cockpit draws it in its window instead. The wreck locator's panel sits beside it.
     */
    public static Optional<HudKeepClear.Rect> plainBox(Minecraft client, int guiWidth, int guiHeight) {
        ScanSlice scanned = slice;
        return scanned != null && CockpitHud.seated(client, guiWidth, guiHeight).isEmpty()
                ? Optional.of(lowered(frame(guiWidth, guiHeight - HudTop.margin(client), scanned.area()), client))
                : Optional.empty();
    }

    /** {@code frame} under the HUD's top margin (#2251): the panel is laid out on what is left of the GUI and drawn that far down. */
    private static HudKeepClear.Rect lowered(HudKeepClear.Rect frame, Minecraft client) {
        return new HudKeepClear.Rect(
                frame.what(), frame.x(), frame.y() + HudTop.margin(client), frame.width(), frame.height());
    }

    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        plainBox(client, guiWidth, guiHeight).ifPresent(into::add);
    }

    /**
     * GUI pixels per cell: the tuned size when the panel fits the GUI and keeps right of the altimeter, otherwise the largest
     * that does, down to 1. Below that the panel clips or touches the altimeter; a tier 1 panel's 41 rows need a GUI about
     * 60 pixels tall.
     */
    public static int cellSize(int guiWidth, int guiHeight, ScanArea area) {
        ScannerLook look = ScannerLook.current();
        int altimeterHalfWidth = (PixelDigits.width(
                                PixelDigits.LONGEST_READING,
                                CockpitLook.current().digits())
                        + 1)
                / 2;
        int clearOfAltimeter = guiWidth / 2 + altimeterHalfWidth + ALTIMETER_GAP;
        int fitWidth = (guiWidth - look.margin() - 2 * FRAME - clearOfAltimeter) / area.columns();
        int fitHeight = (guiHeight - 2 * (look.margin() + FRAME) - TITLE_HEIGHT) / area.rows();
        return Math.max(1, Math.min(look.cellPixels(), Math.min(fitWidth, fitHeight)));
    }

    /** Left edge in GUI pixels of the cell {@code ahead} blocks along the facing. */
    public static int cellLeft(int guiWidth, int guiHeight, ScanArea area, int ahead) {
        int cell = cellSize(guiWidth, guiHeight, area);
        return guiWidth
                - ScannerLook.current().margin()
                - FRAME
                - area.columns() * cell
                + (ahead + area.halfWidth()) * cell;
    }

    /** Top edge in GUI pixels of the cell {@code up} blocks above the pod's feet. */
    public static int cellTop(int guiWidth, int guiHeight, ScanArea area, int up) {
        return ScannerLook.current().margin()
                + TITLE_HEIGHT
                + FRAME
                + (area.up() - up) * cellSize(guiWidth, guiHeight, area);
    }

    private static void tick(Minecraft client) {
        if (client.level == null || client.player == null || !(client.player.getVehicle() instanceof PodEntity pod)) {
            slice = null;
            gaps = List.of();
            ticksUntilScan = 0;
            return;
        }
        if (ticksUntilScan > 0) {
            ticksUntilScan--;
            return;
        }
        slice = ScanSlice.scan(
                        EchoedBlocks.ofTallies(client.level, pod),
                        pod,
                        SurveyMarks.of(client.player),
                        ClientFindSets.reach(client.level))
                .orElse(null);
        gaps = slice == null ? List.of() : VoidBelow.sensedGaps(pod);
        ticksUntilScan = TUNING.rescanTicks() - 1;
    }

    public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        ScanSlice scanned = slice;
        if (scanned == null || CockpitHud.seated(client).isPresent()) {
            return;
        }
        int guiWidth = client.getWindow().getGuiScaledWidth();
        int guiHeight = client.getWindow().getGuiScaledHeight() - HudTop.margin(client);
        ScannerLook look = ScannerLook.current();
        ScanArea area = scanned.area();
        int cell = cellSize(guiWidth, guiHeight, area);
        int left = cellLeft(guiWidth, guiHeight, area, -area.halfWidth());
        HudKeepClear.Rect frame = frame(guiWidth, guiHeight, area);
        int top = cellTop(guiWidth, guiHeight, area, area.up());

        // Laid out as on a GUI that much shorter, then drawn under the HUD's top margin.
        graphics.pose().pushMatrix();
        graphics.pose().translate(0, HudTop.margin(client));
        graphics.fill(frame.x(), frame.y(), frame.right(), frame.bottom(), look.frameColor());
        graphics.text(client.font, title(scanned), left, look.margin() + 1, look.titleColor());
        drawCells(graphics, client, scanned, ScannerMap.HUD, cell, left, top, left, top, top + area.rows() * cell);
        drawMarks(
                graphics,
                client,
                scanned,
                cell,
                left,
                top,
                new HudKeepClear.Rect("scanner cells", left, top, area.columns() * cell, area.rows() * cell));
        graphics.pose().popMatrix();
    }

    /** The ridden pod's scan, which the full view (#1507) shows too; null while there is no map. */
    static @Nullable ScanSlice slice() {
        return slice;
    }

    /** Whether the ridden pod has a working scanner, so there is a map to show; the cockpit draws its scanner bezel only then. */
    public static boolean hasMap() {
        return slice != null;
    }

    /**
     * Draws the map in the cockpit's scanner window instead of at top right: the cells at the smallest whole size that
     * covers {@code window}, centred in it and cut at its edge. Each tier's area is fitted to that size (#1507), so the
     * out-of-range raster under it shows only for an area that does not cover the window, which no shipped tier is.
     * Draws nothing without a slice, that is without a working scanner.
     */
    public static void drawInWindow(GuiGraphicsExtractor graphics, Minecraft client, Decal window) {
        ScanSlice scanned = slice;
        if (scanned == null) {
            return;
        }
        ScannerLook look = ScannerLook.current();
        ScanArea area = scanned.area();
        int windowLeft = window.left(graphics.guiWidth());
        int windowTop = window.top(graphics.guiHeight());
        int windowRight = windowLeft + window.width();
        int windowBottom = windowTop + window.height();
        graphics.fill(windowLeft, windowTop, windowRight, windowBottom, look.outOfRangeColor());
        for (int y = windowTop + 1; y < windowBottom; y += 2) {
            graphics.fill(windowLeft, y, windowRight, y + 1, look.outOfRangeLineColor());
        }
        // The cells overhang the window evenly; they are cut at its edge, never drawn over the gauges beside it.
        graphics.enableScissor(windowLeft, windowTop, windowRight, windowBottom);
        try {
            drawCells(
                    graphics,
                    client,
                    scanned,
                    ScannerMap.HUD,
                    windowCellSize(window, area),
                    windowCellLeft(graphics.guiWidth(), window, area, -area.halfWidth()),
                    windowCellTop(graphics.guiHeight(), window, area, area.up()),
                    windowLeft,
                    windowTop,
                    windowTop + window.height());
            drawMarks(
                    graphics,
                    client,
                    scanned,
                    windowCellSize(window, area),
                    windowCellLeft(graphics.guiWidth(), window, area, -area.halfWidth()),
                    windowCellTop(graphics.guiHeight(), window, area, area.up()),
                    new HudKeepClear.Rect("scanner window", windowLeft, windowTop, window.width(), window.height()));
        } finally {
            graphics.disableScissor();
        }
    }

    /**
     * GUI pixels per cell in the cockpit's window: the smallest whole size at which the area covers the window, so the
     * cells fill it and any overhang is cut evenly. A cell is never smaller than a pixel.
     */
    public static int windowCellSize(Decal window, ScanArea area) {
        int across = Math.ceilDiv(window.width(), area.columns());
        int down = Math.ceilDiv(window.height(), area.rows());
        return Math.max(1, Math.max(across, down));
    }

    /** Left edge in GUI pixels of the cell {@code ahead} blocks along the facing, in the cockpit's window (the area is centred in it). */
    public static int windowCellLeft(int guiWidth, Decal window, ScanArea area, int ahead) {
        int cell = windowCellSize(window, area);
        return window.left(guiWidth) + (window.width() - area.columns() * cell) / 2 + (ahead + area.halfWidth()) * cell;
    }

    /**
     * Top edge in GUI pixels of the cell {@code up} blocks above the pod's feet, in the cockpit's window. An area
     * taller than the window is centred in it, but never so far up that the row {@link #headroom} above the feet is cut
     * (#1507).
     */
    public static int windowCellTop(int guiHeight, Decal window, ScanArea area, int up) {
        int cell = windowCellSize(window, area);
        int centred = (window.height() - area.rows() * cell) / 2;
        OptionalInt headroom = headroom(area);
        int keepsHeadroom = headroom.isPresent() ? -(area.up() - headroom.getAsInt()) * cell : centred;
        return window.top(guiHeight) + Math.max(centred, keepsHeadroom) + (area.up() - up) * cell;
    }

    /**
     * The row above the pod's feet that the cockpit window always shows whole: the one over the tallest chassis's top
     * cell. Empty for an area that does not reach it (tier 1, 2 up, which the tallest pod fills to the top).
     */
    public static OptionalInt headroom(ScanArea area) {
        int tallest =
                Chassis.drawn().stream().mapToInt(Chassis::boreHeight).max().orElse(1);
        return area.up() >= tallest ? OptionalInt.of(tallest) : OptionalInt.empty();
    }

    /** The title of the cockpit's window, centred just under it. It is drawn after the bezel, which has a recess for it. */
    public static void drawTitleUnder(GuiGraphicsExtractor graphics, Minecraft client, Decal window) {
        ScanSlice scanned = slice;
        if (scanned == null) {
            return;
        }
        Component title = title(scanned);
        graphics.text(
                client.font,
                title,
                window.left(graphics.guiWidth()) + (window.width() - client.font.width(title)) / 2,
                window.top(graphics.guiHeight())
                        + window.height()
                        + CockpitLook.current().scannerTitleGap(),
                ScannerLook.current().titleColor());
    }

    private static Component title(ScanSlice scanned) {
        return Component.translatable("deepcharter.scanner.title", scanned.tier());
    }

    /**
     * The cells of {@code scanned}, drawn into {@code map}'s picture, and the pod, {@code cell} pixels each, the top
     * left cell of the area at ({@code left}, {@code top}). The known cells are one picture of the blocks' own
     * textures, one blit ({@link ScannerMap}); the pod is a flat marker over it, and the depth ruler ({@link
     * ScannerRuler}) runs down the left edge of what shows: from {@code visibleLeft} across, {@code visibleTop} to
     * {@code visibleBottom}.
     */
    static void drawCells(
            GuiGraphicsExtractor graphics,
            Minecraft client,
            ScanSlice scanned,
            ScannerMap map,
            int cell,
            int left,
            int top,
            int visibleLeft,
            int visibleTop,
            int visibleBottom) {
        ScannerLook look = ScannerLook.current();
        ScanArea area = scanned.area();
        graphics.fill(left, top, left + area.columns() * cell, top + area.rows() * cell, look.airColor());
        map.draw(graphics, scanned, look, cell, left, top);
        // The cells above the feet cell that the ridden pod fills: 1 for a Mole (two blocks tall), 2 for a Prospector.
        // The player is null for a frame after a disconnect, before the tick clears the slice.
        LocalPlayer player = client.player;
        int podCellsUp = player != null && player.getVehicle() instanceof PodEntity pod
                ? pod.chassis().boreHeight() - 1
                : 0;
        for (int up = 0; up <= podCellsUp; up++) {
            fillCell(graphics, area, cell, left, top, up, look.podColor());
        }
        ScannerRuler.draw(graphics, client, scanned, look, cell, left, top, visibleLeft, visibleTop, visibleBottom);
    }

    /**
     * What the scanner points at (#1878), over its cells: first the gaps under the pod (#1392), then the perk's finds
     * and the first colony's vault ({@link ScanSlice#marks}), and on a pod with a fossil sensor what the passive
     * listener hears, with the nearest one's kind and distance named at the bottom of {@code shown}. Above that line,
     * or in its place, {@code VOID <blocks>} names the nearest fall that lands hard. A mark beyond what shows is drawn
     * at the edge of {@code shown}, so it points the way.
     */
    private static void drawMarks(
            GuiGraphicsExtractor graphics,
            Minecraft client,
            ScanSlice scanned,
            int cell,
            int left,
            int top,
            HudKeepClear.Rect shown) {
        for (VoidBelow.Cavity gap : gaps) {
            drawGap(graphics, scanned, gap, cell, left, top);
        }
        ScannerLook.Finds look = ScannerLook.current().finds();
        for (ScanSlice.Mark mark : scanned.marks()) {
            int colour = switch (mark.kind()) {
                case FIND -> look.glintColor();
                case VAULT -> look.vaultMarkColor();
            };
            mark(graphics, scanned, cell, left, top, shown, mark.ahead(), mark.up(), colour);
        }
        int lines = 0;
        if (client.player != null && client.player.getVehicle() instanceof PodEntity pod && PodListening.sensed(pod)) {
            List<HeardContact> heard = PodListening.heard(pod);
            Direction facing = scanned.facing();
            for (HeardContact contact : heard) {
                BlockPos d = contact.pos().subtract(scanned.origin());
                int ahead = d.getX() * facing.getStepX() + d.getZ() * facing.getStepZ();
                mark(graphics, scanned, cell, left, top, shown, ahead, d.getY(), look.heardMarkColor());
            }
            if (!heard.isEmpty()) {
                HeardContact nearest = heard.getFirst();
                Component line = Component.translatable(
                        "deepcharter.scanner.heard", heardKind(nearest), Math.round(nearest.distanceBlocks()));
                bottomLine(graphics, client, shown, lines++, line, look.heardTextColor());
            }
        }
        // The nearest fall that lands hard is named at the bottom too, never beside the fall: a label there would hide
        // the cells round the pod's lane, ore included.
        for (VoidBelow.Cavity gap : gaps) {
            if (gap.landsHard()) {
                Component line = Component.translatable("deepcharter.scanner.void", gap.fall());
                bottomLine(
                        graphics,
                        client,
                        shown,
                        lines,
                        line,
                        ScannerLook.current().cavity().textColor());
                break;
            }
        }
    }

    /**
     * A line of text at the bottom left of {@code shown}, {@code index} lines up from the bottom, on a backing of the
     * frame's colour, so the map's cells behind it never blur it. The deepest rows of the map are the ones it covers,
     * the farthest from the pod.
     */
    private static void bottomLine(
            GuiGraphicsExtractor graphics,
            Minecraft client,
            HudKeepClear.Rect shown,
            int index,
            Component line,
            int colour) {
        int x = shown.x() + 2;
        int y = shown.y() + shown.height() - (index + 1) * (client.font.lineHeight + 1);
        graphics.fill(
                x - 1,
                y - 1,
                x + client.font.width(line) + 1,
                y + client.font.lineHeight,
                ScannerLook.current().frameColor());
        graphics.text(client.font, line, x, y, colour);
    }

    /**
     * A gap under the pod (#1392): the open cells it would fall through, under its column, washed and edged down both
     * sides, the floor edged where the area reaches it. A gap that lands hard is in the cavity's warning colours, one
     * that lands soft in the neutral colours. The nearest hard fall's depth is named at the bottom of the map ({@link
     * #drawMarks}).
     */
    private static void drawGap(
            GuiGraphicsExtractor graphics, ScanSlice scanned, VoidBelow.Cavity gap, int cell, int left, int top) {
        ScannerLook.Cavity look = ScannerLook.current().cavity();
        ScanArea area = scanned.area();
        int tint = gap.landsHard() ? look.tintColor() : look.softTintColor();
        int edge = gap.landsHard() ? look.edgeColor() : look.softEdgeColor();
        // The open rows: under the row the drill breaks through on, down to the row over the floor. The reach keeps
        // the top one on the map (VoidBelow.reach).
        int roofUp = -gap.rowsDown() - 1;
        int floorUp = -gap.rowsDown() - gap.fall();
        int lowestUp = Math.max(-area.down(), floorUp + 1);
        int x = left + area.halfWidth() * cell;
        int y0 = top + (area.up() - roofUp) * cell;
        int y1 = top + (area.up() - lowestUp + 1) * cell;
        graphics.fill(x, y0, x + cell, y1, tint);
        graphics.fill(x - 1, y0, x, y1, edge);
        graphics.fill(x + cell, y0, x + cell + 1, y1, edge);
        // A fall the probe stops reading at has no floor it found to draw.
        if (floorUp >= -area.down() && gap.fall() < VoidBelowTuning.DEFAULT.scanBlocks()) {
            graphics.fill(x - 1, y1, x + cell + 1, y1 + 1, edge);
        }
    }

    /** A mark of {@code colour} at the cell ({@code ahead}, {@code up}), kept inside {@code shown}. */
    private static void mark(
            GuiGraphicsExtractor graphics,
            ScanSlice scanned,
            int cell,
            int left,
            int top,
            HudKeepClear.Rect shown,
            int ahead,
            int up,
            int colour) {
        ScanArea area = scanned.area();
        int x = Math.clamp(left + (ahead + area.halfWidth()) * cell + cell / 2, shown.x() + 2, shown.right() - 3);
        int y = Math.clamp(top + (area.up() - up) * cell + cell / 2, shown.y() + 2, shown.bottom() - 3);
        graphics.fill(x - 1, y - 2, x + 2, y + 3, colour);
        graphics.fill(x - 2, y - 1, x + 3, y + 2, colour);
    }

    private static void fillCell(
            GuiGraphicsExtractor graphics, ScanArea area, int cell, int left, int top, int up, int colour) {
        int x = left + area.halfWidth() * cell;
        int y = top + (area.up() - up) * cell;
        graphics.fill(x, y, x + cell, y + cell, colour);
    }

    /**
     * The kind the line names: ours by a short scanner word ("DRIFTER"), which their entity types have no name for,
     * and anything else by its own name in capitals, so the line never shows a raw key.
     */
    static Component heardKind(HeardContact contact) {
        Identifier id = EntityType.getKey(contact.type());
        String fallback = contact.type().getDescription().getString().toUpperCase(Locale.ROOT);
        return id.getNamespace().equals(DeepCharter.MOD_ID)
                ? Component.translatableWithFallback("deepcharter.scanner.heard_kind." + id.getPath(), fallback)
                : Component.literal(fallback);
    }
}
