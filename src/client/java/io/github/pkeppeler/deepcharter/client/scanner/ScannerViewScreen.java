package io.github.pkeppeler.deepcharter.client.scanner;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The scanner's full view (#1507): the ridden pod's scan, the same one the cockpit window shows ({@link ScannerHud}),
 * on the whole screen. The controls copy the full-screen map mods (JourneyMap, Xaero's World Map): drag with any button
 * to pan, scroll to zoom round the pointer, {@value #CENTRE_KEY_NAME} to centre on the pod again, and the view's key or
 * Escape to close. Zoom comes in whole GUI pixels a cell: a pixel a step from 1 to the size that draws a block's
 * 16-pixel texture at full size on screen ({@link #fullZoom}), then whole multiples of that size up to {@value
 * #MAGNIFY} times it (#1948), where the texture's pixels are drawn as blocks of screen pixels, nearest neighbour. The
 * cell under the pointer is named under the map, as the block readout names a block.
 *
 * <p>It is not a pause screen, so the world goes on; as with any screen open, the pilot's keys reach the pod no more:
 * it stops on its treads and stops drilling, and one in the air falls.
 */
public final class ScannerViewScreen extends Screen {
    /** The key that centres the view on the pod: C, as in "centre". */
    public static final int CENTRE_KEY = InputConstants.KEY_C;

    static final String CENTRE_KEY_NAME = "C";
    /** The screen pixels of a block's texture: the full-size zoom draws a cell this large, or just over. */
    private static final int TEXTURE_PIXELS = 16;
    /** How many times full size the closest zoom draws a block's texture (#1948). */
    public static final int MAGNIFY = 4;

    private static final int MARGIN = 4;
    private static final int LINE = 12;

    private int zoom = 1;
    /** Where the area's top left cell is drawn, in GUI pixels; fractional, so a zoom round the pointer keeps still. */
    private double mapLeft;

    private double mapTop;
    /** The marks drawn in the last frame. */
    private final List<FlatScanMarks.Drawn> drawnMarks = new ArrayList<>();
    /** Whether the view has been placed once; a resize keeps its zoom. */
    private boolean placed;

    public ScannerViewScreen() {
        super(Component.translatable("screen.deepcharter.scanner_view.title"));
    }

    /** The full-size zoom at GUI scale {@code guiScale}: a cell is a block's texture at full size, or just over. */
    public static int fullZoom(int guiScale) {
        return Math.max(1, Math.ceilDiv(TEXTURE_PIXELS, Math.max(1, guiScale)));
    }

    /** The closest zoom at GUI scale {@code guiScale}: {@value #MAGNIFY} times full size. */
    public static int maxZoom(int guiScale) {
        return MAGNIFY * fullZoom(guiScale);
    }

    /**
     * The zoom on the wheel's ladder nearest {@code wanted} without passing it: any whole size up to full size, then a
     * whole multiple of it, so past full size the full-size picture, built as below it, is scaled up by a whole factor.
     * Never under 1 or past {@link #maxZoom}.
     */
    public static int onLadder(int wanted, int guiScale) {
        int full = fullZoom(guiScale);
        return wanted <= full ? Math.max(1, wanted) : Math.min(wanted / full, MAGNIFY) * full;
    }

    /** The zoom one wheel step in ({@code steps} 1) or out (-1) from {@code zoom}, kept on the ladder. */
    public static int step(int zoom, int steps, int guiScale) {
        int full = fullZoom(guiScale);
        int from = onLadder(zoom, guiScale);
        if (steps > 0) {
            return from < full ? from + 1 : Math.min(from + full, maxZoom(guiScale));
        }
        return from > full ? from - full : Math.max(1, from - 1);
    }

    /**
     * The zoom the view opens at: the largest on the ladder that shows the whole area ({@code fit}), but never the
     * closest, so the wheel can always zoom in from it (#1948). An area that fits only at 1 px opens there, with no
     * zoom out left.
     */
    public static int opening(int fit, int guiScale) {
        return Math.min(onLadder(fit, guiScale), step(maxZoom(guiScale), -1, guiScale));
    }

    @Override
    protected void init() {
        // On the row of the zoom, which is short and centred; the heading over it takes the whole width.
        addRenderableWidget(ListButton.at(this, width - MARGIN, headingTop() + LINE - 1, label -> label));
        ScanSlice scanned = ScannerHud.slice();
        if (scanned == null) {
            return;
        }
        ScanArea area = scanned.area();
        int fit = Math.min(viewWidth() / area.columns(), viewHeight() / area.rows());
        zoom = placed ? onLadder(zoom, guiScale()) : opening(fit, guiScale());
        placed = true;
        centre(area);
    }

    private static int guiScale() {
        return Minecraft.getInstance().getWindow().getGuiScale();
    }

    private int viewLeft() {
        return MARGIN;
    }

    private int viewTop() {
        return headingTop() + 2 * LINE;
    }

    private int headingTop() {
        return HudTop.margin(Minecraft.getInstance()) + MARGIN;
    }

    private int viewWidth() {
        return Math.max(1, width - 2 * MARGIN);
    }

    private int viewHeight() {
        return Math.max(1, height - viewTop() - 2 * LINE - MARGIN);
    }

    /** Puts the pod's cell in the middle of the view. */
    private void centre(ScanArea area) {
        mapLeft = viewLeft() + viewWidth() / 2.0 - (area.halfWidth() + 0.5) * zoom;
        mapTop = viewTop() + viewHeight() / 2.0 - (area.up() + 0.5) * zoom;
    }

    /** GUI pixels a cell, now. */
    // test-seam: the client test reads the zoom a scroll leaves
    public int zoom() {
        return zoom;
    }

    /** The cell under the GUI point ({@code x}, {@code y}) as (ahead, up), or empty off the map or the view. */
    public Optional<int[]> cellAt(double x, double y) {
        ScanSlice scanned = ScannerHud.slice();
        if (scanned == null
                || x < viewLeft()
                || x >= viewLeft() + viewWidth()
                || y < viewTop()
                || y >= viewTop() + viewHeight()) {
            return Optional.empty();
        }
        ScanArea area = scanned.area();
        // The cells are drawn at the rounded place, so they are read there too.
        int ahead = (int) Math.floor((x - Math.round(mapLeft)) / zoom) - area.halfWidth();
        int up = area.up() - (int) Math.floor((y - Math.round(mapTop)) / zoom);
        return area.contains(ahead, up) ? Optional.of(new int[] {ahead, up}) : Optional.empty();
    }

    /** What the cell under the GUI point ({@code x}, {@code y}) reads as, or empty off the map. */
    // test-seam: the client test reads the hover line without reading pixels
    public Optional<Component> hoverAt(double x, double y) {
        ScanSlice scanned = ScannerHud.slice();
        Optional<int[]> cell = cellAt(x, y);
        if (scanned != null) {
            Optional<FlatScanMarks.Drawn> mark = markOver(scanned, x, y);
            if (mark.isPresent()) {
                return mark.map(found -> reads(scanned, found));
            }
        }
        if (scanned == null || cell.isEmpty()) {
            return Optional.empty();
        }
        int ahead = cell.get()[0];
        int up = cell.get()[1];
        return Optional.of(Component.translatable(
                "screen.deepcharter.scanner_view.hover", name(scanned, ahead, up), where(ahead, up)));
    }

    /** The cell's name as the tier reads it: a block as its readout names it, so a disguised block stays disguised. */
    private static Component name(ScanSlice scanned, int ahead, int up) {
        return name(scanned.cell(ahead, up), scanned.state(ahead, up), BlockPos.of(scanned.posLong(ahead, up)));
    }

    /** {@code cell} of {@code state} at {@code pos}, as its tier reads it. */
    static Component name(Cell cell, BlockState state, BlockPos pos) {
        return switch (cell) {
            case Cell.Air air -> Component.translatable("screen.deepcharter.scanner_view.open");
            case Cell.Lava lava -> Component.translatable("screen.deepcharter.scanner_view.lava");
            case Cell.LavaNear near -> Component.translatable("screen.deepcharter.scanner_view.lava_near");
            case Cell.Gas gas -> Component.translatable("screen.deepcharter.scanner_view.gas");
            case Cell.FindGlint glint ->
                Component.translatable(
                        glint.cave()
                                ? "screen.deepcharter.scanner_view.cave_glint"
                                : "screen.deepcharter.scanner_view.find_glint");
            case Cell.Find find ->
                FindRegistry.kindOf(find.block())
                        .map(kind -> Component.translatable(kind.nameKey()))
                        .orElseGet(() -> find.block() == LayerBlocks.CAVE_CRATE
                                ? Component.translatable("screen.deepcharter.scanner_view.crate_cave")
                                : find.block().getName());
            case Cell.Rock _, Cell.Ore _ -> {
                Minecraft client = Minecraft.getInstance();
                yield client.level == null || client.player == null
                        ? state.getBlock().getName()
                        : BlockReadouts.SHARED
                                .readout(state, client.level, pos, client.player)
                                .map(BlockReadouts.Readout::name)
                                .orElseGet(() -> state.getBlock().getName());
            }
        };
    }

    /** Where the cell lies from the pod's feet, in metres along the facing and up or down. */
    static Component where(int ahead, int up) {
        Component along = ahead == 0
                ? Component.translatable("screen.deepcharter.scanner_view.at_pod")
                : Component.translatable(
                        ahead > 0 ? "screen.deepcharter.scanner_view.ahead" : "screen.deepcharter.scanner_view.behind",
                        Math.abs(ahead));
        Component height = up == 0
                ? Component.translatable("screen.deepcharter.scanner_view.level")
                : Component.translatable(
                        up > 0 ? "screen.deepcharter.scanner_view.up" : "screen.deepcharter.scanner_view.down",
                        Math.abs(up));
        return Component.translatable("screen.deepcharter.scanner_view.where", along, height);
    }

    @Override
    public void tick() {
        // The view shows the ridden pod's scan; once there is none (the player got out, the scanner went) it closes.
        if (ScannerHud.slice() == null) {
            onClose();
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // The view draws its own: the out-of-range raster, so nothing past the scanner's reach reads as rock or air.
        ScannerLook look = ScannerLook.current();
        graphics.fill(0, 0, width, height, look.outOfRangeColor());
        for (int y = 1; y < height; y += 2) {
            graphics.fill(0, y, width, y + 1, look.outOfRangeLineColor());
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        ScanSlice scanned = ScannerHud.slice();
        if (scanned == null) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        ScannerLook look = ScannerLook.current();
        int left = (int) Math.round(mapLeft);
        int top = (int) Math.round(mapTop);
        int viewBottom = viewTop() + viewHeight();
        graphics.enableScissor(viewLeft(), viewTop(), viewLeft() + viewWidth(), viewBottom);
        try {
            ScannerHud.drawCells(
                    graphics, client, scanned, ScannerMap.VIEW, zoom, left, top, viewLeft(), viewTop(), viewBottom);
            marks(graphics, client, scanned, left, top);
            cellAt(mouseX, mouseY).ifPresent(cell -> {
                ScanArea area = scanned.area();
                int x = left + (cell[0] + area.halfWidth()) * zoom;
                int y = top + (area.up() - cell[1]) * zoom;
                graphics.outline(x - 1, y - 1, zoom + 2, zoom + 2, look.titleColor());
            });
        } finally {
            graphics.disableScissor();
        }
        List<Component> heading = heading(scanned);
        for (int line = 0; line < heading.size(); line++) {
            centred(graphics, heading.get(line), headingTop() + line * LINE, look.titleColor());
        }
        hoverAt(mouseX, mouseY).ifPresent(line -> centred(graphics, line, viewBottom + 2, look.titleColor()));
        centred(graphics, footer(mouseX, mouseY), viewBottom + 2 + LINE, look.rulerLabelColor());
    }

    /**
     * The {@link ScanMarks} over the cells, kept to the part of the area in view and clear of the depth ruler. A mark
     * beside the scan's plane is hollow and says how far off it is, where that has room. The lines stand at the bottom
     * left of the map, or as near it as hides no lava, gas or find, or else are left out.
     */
    private void marks(GuiGraphicsExtractor graphics, Minecraft client, ScanSlice scanned, int left, int top) {
        drawnMarks.clear();
        ScanArea area = scanned.area();
        ScreenRectangle cells = new ScreenRectangle(left, top, area.columns() * zoom, area.rows() * zoom);
        ScreenRectangle shown = cells.intersection(mapArea());
        Optional<ScanMarks> current = ScanMarks.current();
        if (shown == null || current.isEmpty() || client.level == null) {
            return;
        }
        ScanMarks marks = current.get();
        int ruler = ScannerRuler.width(font, client.level, scanned, ScannerLook.current());
        ScreenRectangle room = new ScreenRectangle(
                shown.left() + ruler, shown.top(), Math.max(0, shown.width() - ruler), shown.height());
        Function<BlockPos, ScreenRectangle> cellOf = ScannerHud.cells(scanned, zoom, left, top);
        marks.gaps().forEach(gap -> FlatScanMarks.draw(graphics, gap, cellOf));
        for (ScanMarks.Point point : marks.points()) {
            boolean hollow = ScannerHud.besideScan(scanned, point.pos()).isPresent();
            FlatScanMarks.draw(graphics, point, cellOf.apply(point.pos()), cells, room, hollow, drawnMarks);
        }
        List<ScreenRectangle> taken = new ArrayList<>();
        taken.add(cellOf.apply(scanned.origin()));
        drawnMarks.forEach(mark -> taken.add(mark.box()));
        sayBeside(graphics, client, scanned, room, taken);
        writeLines(graphics, client, scanned, marks.lines(), shown, taken);
    }

    /** Writes how far off each mark beside the scan's plane is, by the mark, where {@code room} has a place. */
    private void sayBeside(
            GuiGraphicsExtractor graphics,
            Minecraft client,
            ScanSlice scanned,
            ScreenRectangle room,
            List<ScreenRectangle> taken) {
        for (FlatScanMarks.Drawn mark : drawnMarks) {
            Optional<Component> off =
                    ScannerHud.besideScan(scanned, mark.point().pos());
            if (off.isEmpty()) {
                continue;
            }
            ScanMarks.Line line = new ScanMarks.Line(
                    heardOffLabel(off.get()), ScanMarks.colour(mark.point().kind()));
            int width = font.width(line.text());
            int y = mark.box().top() - 2;
            int before = mark.box().left() - 2 - width;
            int after = mark.box().right() + 2;
            int middle = mark.box().left() + mark.box().width() / 2 - width / 2;
            Stream.iterate(0, row -> row + 1)
                    .limit(3)
                    .flatMap(row -> Stream.of(-row, row))
                    .map(row -> y + row * (font.lineHeight + 1))
                    .flatMap(at -> Stream.of(after, before, middle)
                            .map(x -> new ScreenRectangle(x, at, width, font.lineHeight)))
                    .filter(box -> isClear(scanned, box, room, taken))
                    .findFirst()
                    .ifPresent(box -> write(graphics, client, line, box, taken));
        }
    }

    /** Writes {@code lines} at the bottom of {@code shown}, the first the bottom one. */
    private void writeLines(
            GuiGraphicsExtractor graphics,
            Minecraft client,
            ScanSlice scanned,
            List<ScanMarks.Line> lines,
            ScreenRectangle shown,
            List<ScreenRectangle> taken) {
        // The bottom one first, so each takes a row over the one before it.
        int below = shown.bottom() + 1;
        for (ScanMarks.Line line : lines) {
            int width = font.width(line.text());
            for (int y = below - font.lineHeight - 1; y >= shown.top() + 1; y -= font.lineHeight + 1) {
                int row = y;
                Optional<ScreenRectangle> box = Stream.of(shown.left() + 2, shown.right() - width - 2)
                        .map(x -> new ScreenRectangle(x, row, width, font.lineHeight))
                        .filter(spot -> isClear(scanned, spot, shown, taken))
                        .findFirst();
                if (box.isPresent()) {
                    write(graphics, client, line, box.get(), taken);
                    below = y;
                    break;
                }
            }
        }
    }

    private void write(
            GuiGraphicsExtractor graphics,
            Minecraft client,
            ScanMarks.Line line,
            ScreenRectangle box,
            List<ScreenRectangle> taken) {
        ScannerHud.backedLine(graphics, client, box.left(), box.top(), line);
        taken.add(box);
    }

    /** Whether a line at {@code box} is inside {@code room}, off all that is {@code taken} and hides no warning. */
    private boolean isClear(ScanSlice scanned, ScreenRectangle box, ScreenRectangle room, List<ScreenRectangle> taken) {
        if (box.left() < room.left()
                || box.right() > room.right()
                || box.top() < room.top()
                || box.bottom() > room.bottom()
                || taken.stream().anyMatch(box::overlaps)) {
            return false;
        }
        int left = (int) Math.round(mapLeft);
        int top = (int) Math.round(mapTop);
        ScanArea area = scanned.area();
        for (int x = box.left() - 1; x <= box.right(); x++) {
            for (int y = box.top() - 1; y <= box.bottom(); y++) {
                int ahead = Math.floorDiv(x - left, zoom) - area.halfWidth();
                int up = area.up() - Math.floorDiv(y - top, zoom);
                if (area.contains(ahead, up) && ExploredViewScreen.isWarning(scanned.cell(ahead, up))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** A heard mark's offset, naming what is that far off: the label stands a little way from its mark. */
    static Component heardOffLabel(Component off) {
        return Component.translatable("deepcharter.scanner.mark.heard_off", off);
    }

    /** The mark the pointer at ({@code x}, {@code y}) reads, unless the cell under it is read instead. */
    private Optional<FlatScanMarks.Drawn> markOver(ScanSlice scanned, double x, double y) {
        return FlatScanMarks.at(drawnMarks, x, y)
                .filter(mark -> cellAt(x, y)
                        .filter(cell -> FlatScanMarks.yields(
                                mark,
                                scanned.cell(cell[0], cell[1]),
                                cell[0]
                                                == ScannerHud.ahead(
                                                        scanned, mark.point().pos())
                                        && cell[1]
                                                == mark.point().pos().getY()
                                                        - scanned.origin().getY()))
                        .isEmpty());
    }

    /** What a mark reads as under the pointer. */
    private Component reads(ScanSlice scanned, FlatScanMarks.Drawn mark) {
        BlockPos pos = mark.point().pos();
        return mark.reads(
                scanned,
                () -> Component.translatable(
                        "screen.deepcharter.scanner_view.hover",
                        mark.point().name(),
                        ScannerHud.besideScan(scanned, pos)
                                .orElseGet(() -> where(
                                        ScannerHud.ahead(scanned, pos),
                                        pos.getY() - scanned.origin().getY()))));
    }

    private void centred(GuiGraphicsExtractor graphics, Component line, int y, int colour) {
        graphics.text(font, line, (width - font.width(line)) / 2, y, colour);
    }

    /** The two lines over the map: the scanner and its reach, then the zoom. Two, so each fits a 320-wide GUI. */
    private List<Component> heading(ScanSlice scanned) {
        ScanArea area = scanned.area();
        return List.of(
                Component.translatable(
                        "screen.deepcharter.scanner_view.heading",
                        Component.translatable("deepcharter.scanner.title", scanned.tier()),
                        area.halfWidth(),
                        area.up(),
                        area.down()),
                Component.translatable("screen.deepcharter.scanner_view.zoom", zoom));
    }

    private static Component hint() {
        return Component.translatable(
                "screen.deepcharter.scanner_view.hint",
                CENTRE_KEY_NAME,
                ScannerViewKeys.OPEN.getTranslatedKeyMessage());
    }

    /** The lines the screen writes round the map, the pointer's line included when it is on a cell. */
    // test-seam: the client test holds each line to the width of the smallest GUI
    public List<Component> lines(double mouseX, double mouseY) {
        ScanSlice scanned = ScannerHud.slice();
        List<Component> lines = new ArrayList<>(scanned == null ? List.of() : heading(scanned));
        hoverAt(mouseX, mouseY).ifPresent(lines::add);
        lines.add(footer(mouseX, mouseY));
        return lines;
    }

    /**
     * The line under the pointer's: what a named find under the pointer pays and weighs (#1659), so a pilot can judge
     * the detour, or else the controls. The pointer's own line has no room for both on a 320-wide GUI.
     */
    private Component footer(double mouseX, double mouseY) {
        ScanSlice scanned = ScannerHud.slice();
        Optional<int[]> cell = cellAt(mouseX, mouseY);
        if (scanned == null
                || cell.isEmpty()
                || markOver(scanned, mouseX, mouseY).isPresent()) {
            return hint();
        }
        return worth(scanned.cell(cell.get()[0], cell.get()[1])).orElseGet(ScannerViewScreen::hint);
    }

    /** What a named find pays and weighs, or empty for any other cell. */
    static Optional<Component> worth(Cell cell) {
        return cell instanceof Cell.Find find
                ? FindRegistry.kindOf(find.block()).map(ScannerViewScreen::worth)
                : Optional.empty();
    }

    /** A find kind's colony and outpost prices and its mass, as its item's tooltip writes them. */
    static Component worth(FindKind kind) {
        return Component.translatable(
                "screen.deepcharter.scanner_view.find_worth",
                Money.format(OutpostRates.colonyFindPrice(kind)),
                Money.format(OutpostRates.outpostFindPrice(kind)),
                OreEncumbrance.shown(OreEncumbrance.tenths(kind.mass())));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        // A press off the waypoints' button starts a drag.
        super.mouseClicked(event, doubleClick);
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        pan(dragX, dragY);
        return true;
    }

    /** Moves the map by ({@code dx}, {@code dy}) GUI pixels, keeping some of it in the middle of the view. */
    // test-seam: the client test pans by a known amount and reads where the pod's cell went
    public void pan(double dx, double dy) {
        ScanSlice scanned = ScannerHud.slice();
        if (scanned == null) {
            return;
        }
        mapLeft += dx;
        mapTop += dy;
        keepInView(scanned.area());
    }

    /** Some of the map always covers the middle of the view, so a drag never loses it. */
    private void keepInView(ScanArea area) {
        double middleX = viewLeft() + viewWidth() / 2.0;
        double middleY = viewTop() + viewHeight() / 2.0;
        mapLeft = Math.clamp(mapLeft, middleX - area.columns() * zoom + 1, middleX - 1);
        mapTop = Math.clamp(mapTop, middleY - area.rows() * zoom + 1, middleY - 1);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) {
            zoomAt(mouseX, mouseY, scrollY > 0 ? 1 : -1);
        }
        return true;
    }

    /** One zoom step in ({@code steps} 1) or out (-1), the point under ({@code x}, {@code y}) staying where it is. */
    private void zoomAt(double x, double y, int steps) {
        ScanSlice scanned = ScannerHud.slice();
        int next = step(zoom, steps, guiScale());
        if (scanned == null || next == zoom) {
            return;
        }
        mapLeft = x - (x - mapLeft) * next / zoom;
        mapTop = y - (y - mapTop) * next / zoom;
        zoom = next;
        keepInView(scanned.area());
    }

    /** The part of the screen the map is drawn in, which its marks and their lines stay inside. */
    // test-seam: the client test holds the marks to it
    public ScreenRectangle mapArea() {
        return new ScreenRectangle(viewLeft(), viewTop(), viewWidth(), viewHeight());
    }

    /** Where the pod's cell is drawn, its top left corner in GUI pixels. */
    // test-seam: the client test reads where a pan or a centre left the pod
    public int[] podCell() {
        ScanSlice scanned = ScannerHud.slice();
        ScanArea area = scanned == null ? new ScanArea(0, 0, 0) : scanned.area();
        return new int[] {
            (int) Math.round(mapLeft) + area.halfWidth() * zoom, (int) Math.round(mapTop) + area.up() * zoom
        };
    }

    /** The middle of the map view, in GUI pixels. */
    // test-seam: the client test checks the pod is centred there
    public int[] viewMiddle() {
        return new int[] {viewLeft() + viewWidth() / 2, viewTop() + viewHeight() / 2};
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == CENTRE_KEY) {
            ScanSlice scanned = ScannerHud.slice();
            if (scanned != null) {
                centre(scanned.area());
            }
            return true;
        }
        if (ScannerViewKeys.OPEN.matches(event)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    /** The view's picture can be large and nothing draws it once the view is closed (#1507). Render thread. */
    @Override
    public void removed() {
        ScannerMap.VIEW.release();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * Whether the full view key opens a map: aboard a pod with Map memory, with or without a scanner, or with a scan to
     * show. Where it does not, the key opens the waypoint list (#2262).
     */
    public static boolean opens(Minecraft client) {
        return remembering(client).isPresent() || ScannerHud.hasMap();
    }

    /** Opens the explored map (#2264) aboard a pod with Map memory, else the scan. Only while {@link #opens}. */
    static void open(Minecraft client) {
        Optional<PodEntity> pod = remembering(client);
        if (pod.isPresent()) {
            client.gui.setScreen(new ExploredViewScreen(pod.get()));
        } else {
            client.gui.setScreen(new ScannerViewScreen());
        }
    }

    /** The ridden pod, when it has Map memory. */
    private static Optional<PodEntity> remembering(Minecraft client) {
        return client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && MapFeatures.of(pod).memory()
                ? Optional.of(pod)
                : Optional.empty();
    }
}
