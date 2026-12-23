package io.github.pkeppeler.deepcharter.client.scanner;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredPicture.Label;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredPicture.Scale;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredPicture.Shot;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.layer.Altimeter;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.Zones.Zone;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredViewPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

/**
 * The explored map (#2264), a plain first version: everything the player has explored in three linked views, one large
 * and two small. One crosshair is shared: a click in a view moves it there, and the other two are cut through it.
 */
public final class ExploredViewScreen extends Screen {
    private static final int MARGIN = 4;
    private static final int LINE = 11;
    /** Under this width one view is shown at a time. */
    private static final int WIDE = 420;

    /** Pixels between two depths on the ruler, at the least, and the steps it picks from. */
    private static final int RULER_GAP = 24;

    private static final int[] RULER_STEPS = {5, 10, 20, 50, 100, 200, 500};
    private static final int CROSSHAIR_MARGIN = 10;
    private static final int CROSSHAIR_BOX = 5;

    /** The room the ruler takes at the left of a side view. */
    private static final int RULER_WIDTH = 38;

    /** The keys that choose a view or move the cut, which only the view from above has. */
    private static final Set<Integer> FROM_ABOVE_KEYS = Set.of(
            InputConstants.KEY_1,
            InputConstants.KEY_2,
            InputConstants.KEY_3,
            InputConstants.KEY_L,
            InputConstants.KEY_UP,
            InputConstants.KEY_DOWN,
            InputConstants.KEY_PAGEUP,
            InputConstants.KEY_PAGEDOWN);

    private static final int OPENING_SCALE = 5;

    private final MapFeatures features;
    private final Map<MapPlane, ExploredPicture> pictures = new EnumMap<>(MapPlane.class);
    private MapPlane large;
    private boolean allDepths = true;
    private BlockPos crosshair;
    /** The place in the middle of the large view, in world blocks. */
    private double x;

    private double y;
    private double z;
    private int scale = OPENING_SCALE;

    /** A view's place on the screen, in GUI pixels, under its title. */
    private record Pane(MapPlane plane, int left, int top, int width, int height) {
        boolean contains(double x, double y) {
            return x >= left && x < left + width && y >= top && y < top + height;
        }
    }

    public ExploredViewScreen(PodEntity ridden, MapFeatures features) {
        super(Component.translatable("screen.deepcharter.explored.title"));
        this.features = features;
        BlockPos pod = ridden.blockPosition();
        this.crosshair = pod;
        this.large = features.fromAbove() ? MapPlane.WEST_EAST : along(ridden);
        for (MapPlane plane : MapPlane.values()) {
            pictures.put(plane, new ExploredPicture(plane));
        }
        moveTo(pod);
        ClientPlayNetworking.send(new ExploredViewPayload(true, pod));
    }

    /** Puts the crosshair, and the middle of the view, at {@code pos}. */
    public void moveTo(BlockPos pos) {
        crosshair = pos;
        look(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /** Puts the middle of the large view at ({@code x}, {@code y}, {@code z}) and leaves the crosshair. */
    public void look(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** Shows {@code view} large: 1 west to east, 2 north to south, 3 from above. */
    public void enlarge(int view) {
        large = MapPlane.values()[view - 1];
    }

    public void showAllDepths(boolean all) {
        allDepths = all;
    }

    /** The scale's place on the ladder, 0 the farthest. */
    public void zoomTo(int step) {
        scale = Math.clamp(step, farthest(), Scale.LADDER.size() - 1);
    }

    /** The farthest scale worth having: the nearest one at which the world's height fits in the large view. */
    private int farthest() {
        int room = panes().getFirst().height() * guiScale();
        for (int step = Scale.LADDER.size() - 1; step > 0; step--) {
            if (level().getHeight() * Scale.LADDER.get(step).pixelsABlock() <= room) {
                return step;
            }
        }
        return 0;
    }

    /** The place the views are cut through. */
    // test-seam: the client test reads where a click or the wheel left it
    public BlockPos crosshair() {
        return crosshair;
    }

    /** The view shown large, as {@link #enlarge} counts them. */
    // test-seam: the client test reads which side view the pod's facing chose
    public int large() {
        return large.ordinal() + 1;
    }

    /** Whether the view says that the map is still on its way. */
    // test-seam: the client test reads that the line goes once the map is whole
    public boolean loading() {
        return !ClientExplored.filled();
    }

    /** The middle of the large view, in GUI pixels. */
    // test-seam: the client test points and clicks from there
    public int[] middle() {
        Pane pane = panes().getFirst();
        return new int[] {pane.left() + pane.width() / 2, pane.top() + pane.height() / 2};
    }

    /** The widths of the lines written round the large view, and the room each has. */
    // test-seam: the client test holds each line to the smallest GUI
    public List<int[]> lineWidths() {
        int room = panes().getFirst().width();
        return List.of(
                new int[] {font.width(title(large)) + MARGIN + font.width(zoom()), room},
                new int[] {font.width(hint()), width - 2 * MARGIN});
    }

    /** The cubes the client holds, their packed bytes, and the milliseconds the large view last took to draw. */
    // test-seam: the scenario waits for the map to arrive and logs what a drawing costs
    public String state() {
        return ClientExplored.cubes() + " cubes, " + ClientExplored.bytes()
                + " B, drawn in %.1f ms".formatted(picture(large).lastMillis());
    }

    private ExploredPicture picture(MapPlane plane) {
        return Objects.requireNonNull(pictures.get(plane), "the constructor makes one for each plane");
    }

    private List<Pane> panes() {
        int top = MARGIN + LINE;
        int bottom = height - MARGIN - LINE;
        List<Pane> panes = new ArrayList<>();
        boolean three = width >= WIDE && features.fromAbove();
        int side = three ? (width - 3 * MARGIN) / 3 : 0;
        panes.add(new Pane(large, MARGIN, top, width - 2 * MARGIN - (three ? side + MARGIN : 0), bottom - top));
        if (three) {
            int each = (bottom - top - MARGIN - LINE) / 2;
            int at = top;
            for (MapPlane plane : MapPlane.values()) {
                if (plane != large) {
                    panes.add(new Pane(plane, width - MARGIN - side, at, side, each));
                    at += each + MARGIN + LINE;
                }
            }
        }
        return panes;
    }

    private static int guiScale() {
        return Minecraft.getInstance().getWindow().getGuiScale();
    }

    private Scale scale() {
        return Scale.LADDER.get(scale);
    }

    /** The side view along the way {@code pod} faces. */
    private static MapPlane along(PodEntity pod) {
        return pod.getDirection().getAxis() == Direction.Axis.X ? MapPlane.WEST_EAST : MapPlane.NORTH_SOUTH;
    }

    private double across(MapPlane plane) {
        if (plane != large) {
            return plane.across(crosshair) + 0.5;
        }
        return plane == MapPlane.NORTH_SOUTH ? z : x;
    }

    private double down(MapPlane plane) {
        if (plane != large) {
            return plane.down(crosshair) + 0.5;
        }
        return plane.isUpright() ? -y : z;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, ScannerLook.current().airColor());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        ScannerLook look = ScannerLook.current();
        for (Pane pane : panes()) {
            graphics.text(font, title(pane.plane()), pane.left(), pane.top() - LINE + 1, look.titleColor());
            if (pane.plane() == large) {
                Component zoom = zoom();
                graphics.text(
                        font,
                        zoom,
                        pane.left() + pane.width() - font.width(zoom),
                        pane.top() - LINE + 1,
                        look.rulerLabelColor());
            }
            graphics.enableScissor(pane.left(), pane.top(), pane.left() + pane.width(), pane.top() + pane.height());
            try {
                draw(graphics, pane, look);
            } finally {
                graphics.disableScissor();
            }
        }
        graphics.text(
                font,
                hover(mouseX, mouseY).orElseGet(this::hint),
                MARGIN,
                height - MARGIN - LINE + 3,
                look.rulerLabelColor());
    }

    /** The block under the pointer as it was last seen: its name, its depth and how far it is from the pod. */
    // test-seam: the client test reads the line without reading pixels
    public Optional<Component> hover(double mouseX, double mouseY) {
        Optional<Pane> pane = paneAt(mouseX, mouseY);
        Optional<BlockPos> at = blockAt(mouseX, mouseY);
        if (pane.isEmpty() || at.isEmpty() || minecraft.player == null) {
            return Optional.empty();
        }
        MapPlane plane = pane.get().plane();
        BlockPos pod = minecraft.player.blockPosition();
        return picture(plane)
                .at(plane.across(at.get()), plane.down(at.get()))
                .map(seen -> Component.translatable(
                        "screen.deepcharter.explored.hover",
                        name(seen.reading()),
                        Altimeter.readingNumber(level(), seen.pos().getY()),
                        Math.round(Math.sqrt(seen.pos().distSqr(pod)))));
    }

    private static Component name(Reading reading) {
        return switch (reading.kind()) {
            case OPEN, VISITED -> Component.translatable("screen.deepcharter.scanner_view.open");
            case LAVA -> Component.translatable("screen.deepcharter.scanner_view.lava");
            case LAVA_NEAR -> Component.translatable("screen.deepcharter.scanner_view.lava_near");
            case GAS -> Component.translatable("screen.deepcharter.scanner_view.gas");
            case FIND_GLINT -> Component.translatable("screen.deepcharter.scanner_view.find_glint");
            case CAVE_GLINT -> Component.translatable("screen.deepcharter.scanner_view.cave_glint");
            case ROCK, ORE, FIND -> reading.state().getBlock().getName();
        };
    }

    private Component hint() {
        return Component.translatable(
                features.fromAbove() ? "screen.deepcharter.explored.hint" : "screen.deepcharter.explored.hint_memory");
    }

    private Component zoom() {
        return scale().blocks() > 1
                ? Component.translatable("screen.deepcharter.explored.zoom_out", scale().blocks())
                : Component.translatable("screen.deepcharter.explored.zoom_in", scale().pixels());
    }

    private Component title(MapPlane plane) {
        return switch (plane) {
            case WEST_EAST -> Component.translatable("screen.deepcharter.explored.west_east", crosshair.getZ());
            case NORTH_SOUTH -> Component.translatable("screen.deepcharter.explored.north_south", crosshair.getX());
            case ABOVE ->
                allDepths
                        ? Component.translatable("screen.deepcharter.explored.above_all")
                        : Component.translatable(
                                "screen.deepcharter.explored.above_level",
                                Altimeter.readingNumber(level(), crosshair.getY()));
        };
    }

    private static Level level() {
        return Objects.requireNonNull(Minecraft.getInstance().level, "a screen over the game has a level");
    }

    private void draw(GuiGraphicsExtractor graphics, Pane pane, ScannerLook look) {
        MapPlane plane = pane.plane();
        graphics.fill(
                pane.left(), pane.top(), pane.left() + pane.width(), pane.top() + pane.height(), look.frameColor());
        int gui = guiScale();
        ExploredPicture picture = picture(plane);
        picture.show(new Shot(
                plane,
                plane == MapPlane.ABOVE && allDepths,
                plane.isUpright() && features.outlines(),
                plane.depth(crosshair),
                across(plane),
                down(plane),
                scale(),
                pane.width() * gui,
                pane.height() * gui,
                ClientExplored.revision(),
                look));
        graphics.blit(
                RenderPipelines.GUI_TEXTURED,
                picture.id(),
                pane.left(),
                pane.top(),
                0f,
                0f,
                pane.width(),
                pane.height(),
                pane.width(),
                pane.height());
        List<ScreenRectangle> taken = plane.isUpright() ? zones(graphics, pane, look) : new ArrayList<>();
        int boxX = screenX(pane, plane.across(crosshair) + 0.5) - CROSSHAIR_BOX;
        int boxY = screenY(pane, plane.down(crosshair) + 0.5) - CROSSHAIR_BOX;
        taken.add(new ScreenRectangle(boxX, boxY, 2 * CROSSHAIR_BOX + 1, 2 * CROSSHAIR_BOX + 1));
        if (loading()) {
            // Black means not explored, so while cubes are still on their way the view says it is not all there.
            Component loading = Component.translatable("screen.deepcharter.explored.loading");
            int left = pane.left() + (pane.width() - font.width(loading)) / 2;
            int top = pane.top() + CROSSHAIR_MARGIN + 2;
            taken.add(new ScreenRectangle(left - 1, top - 1, font.width(loading) + 2, LINE));
            label(graphics, loading, left, top, look);
        }
        labels(graphics, pane, picture, taken, look);
        Minecraft client = Minecraft.getInstance();
        if (client.player != null && client.player.getVehicle() instanceof PodEntity pod) {
            int px = screenX(pane, plane.across(pod.blockPosition()) + 0.5);
            int py = screenY(pane, plane.down(pod.blockPosition()) + 0.5);
            int half = scale().blocks() > 1 ? 1 : 2;
            graphics.fill(px - half, py - half, px + half + 1, py + half + 1, look.podColor());
        }
        if (features.fromAbove()) {
            crosshair(graphics, pane, look);
        }
        if (plane.isUpright()) {
            ruler(graphics, pane, look);
        }
    }

    /**
     * The names of the zones the player has been in at the right edge, each under a line at the zone's top, and where
     * they are written. A deeper zone is not named: the map says nothing of what is unexplored.
     */
    private List<ScreenRectangle> zones(GuiGraphicsExtractor graphics, Pane pane, ScannerLook look) {
        double perBlock = scale().pixelsABlock() / guiScale();
        int first = (int) Math.floor(down(pane.plane()) - pane.height() / 2.0 / perBlock);
        int last = (int) Math.ceil(down(pane.plane()) + pane.height() / 2.0 / perBlock);
        List<ScreenRectangle> taken = new ArrayList<>();
        Optional<Zone> before = Optional.empty();
        int free = pane.top();
        for (int row = first; row <= last; row++) {
            int at = -1 - row;
            Optional<Zone> zone = level().isOutsideBuildHeight(at) || at < ClientExplored.lowest()
                    ? Optional.empty()
                    : Zones.of(level(), at);
            if (zone.isPresent() && !zone.equals(before)) {
                int py = Math.max(pane.top(), screenY(pane, row));
                graphics.fill(pane.left(), py, pane.left() + pane.width(), py + 1, look.outOfRangeLineColor());
                Component name = Component.translatable(zone.get().id().toLanguageKey("biome"));
                if (py >= free && pane.width() > font.width(name) + RULER_WIDTH) {
                    int left = pane.left() + pane.width() - font.width(name) - CROSSHAIR_MARGIN - 2;
                    label(graphics, name, left, py + 2, look);
                    taken.add(new ScreenRectangle(left - 1, py + 1, font.width(name) + 2, LINE));
                    free = py + LINE;
                }
            }
            before = zone;
        }
        return taken;
    }

    /**
     * The crosshair: a mark in each margin and an open box round the place. No line crosses the map, as the place is
     * most often the pod's own shaft, which a line down it would hide.
     */
    private void crosshair(GuiGraphicsExtractor graphics, Pane pane, ScannerLook look) {
        int cx = screenX(pane, pane.plane().across(crosshair) + 0.5);
        int cy = screenY(pane, pane.plane().down(crosshair) + 0.5);
        int right = pane.left() + pane.width();
        int bottom = pane.top() + pane.height();
        int colour = look.finds().vaultMarkColor();
        graphics.fill(cx, pane.top(), cx + 1, pane.top() + CROSSHAIR_MARGIN, colour);
        graphics.fill(cx, bottom - CROSSHAIR_MARGIN, cx + 1, bottom, colour);
        graphics.fill(pane.left(), cy, pane.left() + CROSSHAIR_MARGIN, cy + 1, colour);
        graphics.fill(right - CROSSHAIR_MARGIN, cy, right, cy + 1, colour);
        graphics.outline(cx - CROSSHAIR_BOX, cy - CROSSHAIR_BOX, 2 * CROSSHAIR_BOX + 1, 2 * CROSSHAIR_BOX + 1, colour);
    }

    /** The outlines' distances, the largest outline's first; one that would lie on another line is left out. */
    private void labels(
            GuiGraphicsExtractor graphics,
            Pane pane,
            ExploredPicture picture,
            List<ScreenRectangle> taken,
            ScannerLook look) {
        for (Label label : picture.labels()) {
            Component text = Component.translatable(
                    label.front() ? "screen.deepcharter.explored.front" : "screen.deepcharter.explored.back",
                    label.distance());
            int left = pane.left() + label.x() / guiScale() + 2;
            int top = pane.top() + label.y() / guiScale() - 4;
            ScreenRectangle box = new ScreenRectangle(left - 1, top - 1, font.width(text) + 2, LINE);
            if (box.left() > pane.left() + RULER_WIDTH
                    && box.right() < pane.left() + pane.width()
                    && taken.stream().noneMatch(other -> other.overlaps(box))) {
                taken.add(box);
                label(graphics, text, left, top, look);
            }
        }
    }

    private void label(GuiGraphicsExtractor graphics, Component text, int left, int top, ScannerLook look) {
        graphics.fill(left - 1, top - 1, left + font.width(text) + 1, top + 8, look.rulerLabelBackColor());
        graphics.text(font, text, left, top, look.rulerLabelColor(), false);
    }

    /** Depths down the left edge, as the altimeter counts them. */
    private void ruler(GuiGraphicsExtractor graphics, Pane pane, ScannerLook look) {
        double perBlock = scale().pixelsABlock() / guiScale();
        int step = RULER_STEPS[RULER_STEPS.length - 1];
        for (int i = RULER_STEPS.length - 1; i >= 0 && RULER_STEPS[i] * perBlock >= RULER_GAP; i--) {
            step = RULER_STEPS[i];
        }
        int first = (int) Math.floor(down(pane.plane()) - pane.height() / 2.0 / perBlock);
        int last = (int) Math.ceil(down(pane.plane()) + pane.height() / 2.0 / perBlock);
        for (int row = first; row <= last; row++) {
            int at = -1 - row;
            if (!level().isOutsideBuildHeight(at) && Math.floorMod(Depth.of(level(), at), step) == 0) {
                int py = screenY(pane, row + 0.5);
                graphics.fill(pane.left(), py, pane.left() + 4, py + 1, look.rulerTickColor());
                label(graphics, Component.literal(Altimeter.readingNumber(level(), at)), pane.left() + 6, py - 3, look);
            }
        }
    }

    private int screenX(Pane pane, double across) {
        return (int) Math.floor(pane.left()
                + pane.width() / 2.0
                + (across - across(pane.plane())) * scale().pixelsABlock() / guiScale());
    }

    private int screenY(Pane pane, double down) {
        return (int) Math.floor(
                pane.top() + pane.height() / 2.0 + (down - down(pane.plane())) * scale().pixelsABlock() / guiScale());
    }

    /** The block under the GUI point, all three of its coordinates: the third is the crosshair's. */
    public Optional<BlockPos> blockAt(double mouseX, double mouseY) {
        double perBlock = scale().pixelsABlock() / guiScale();
        return paneAt(mouseX, mouseY)
                .map(pane -> pane.plane()
                        .pos(
                                (int) Math.floor(
                                        across(pane.plane()) + (mouseX - pane.left() - pane.width() / 2.0) / perBlock),
                                (int) Math.floor(
                                        down(pane.plane()) + (mouseY - pane.top() - pane.height() / 2.0) / perBlock),
                                pane.plane().depth(crosshair)));
    }

    private Optional<Pane> paneAt(double mouseX, double mouseY) {
        return panes().stream().filter(pane -> pane.contains(mouseX, mouseY)).findFirst();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!features.fromAbove()) {
            return true;
        }
        Optional<MapPlane> on = paneAt(event.x(), event.y()).map(Pane::plane);
        blockAt(event.x(), event.y()).ifPresent(at -> crosshair = at);
        // A small view that is clicked becomes the large one, at the place clicked.
        on.filter(plane -> plane != large).ifPresent(plane -> {
            large = plane;
            moveTo(crosshair);
        });
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        double perBlock = scale().pixelsABlock() / guiScale();
        double across = dragX / perBlock;
        double down = dragY / perBlock;
        switch (large) {
            case WEST_EAST -> look(x - across, y + down, z);
            case NORTH_SOUTH -> look(x, y + down, z - across);
            case ABOVE -> look(x - across, y, z - down);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int steps = (int) Math.signum(scrollY != 0 ? scrollY : scrollX);
        if (minecraft.hasShiftDown() && features.fromAbove()) {
            MapPlane plane = paneAt(mouseX, mouseY).map(Pane::plane).orElse(large);
            crosshair = plane.pos(plane.across(crosshair), plane.down(crosshair), plane.depth(crosshair) + steps);
        } else {
            zoomTo(scale + steps);
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!features.fromAbove() && FROM_ABOVE_KEYS.contains(event.key())) {
            return true;
        }
        switch (event.key()) {
            case InputConstants.KEY_1 -> enlarge(1);
            case InputConstants.KEY_2 -> enlarge(2);
            case InputConstants.KEY_3 -> enlarge(3);
            case InputConstants.KEY_L -> showAllDepths(!allDepths);
            case InputConstants.KEY_UP -> level(crosshair.getY() + ExploredPicture.THICKNESS);
            case InputConstants.KEY_DOWN -> level(crosshair.getY() - ExploredPicture.THICKNESS);
            case InputConstants.KEY_PAGEUP -> zone(1);
            case InputConstants.KEY_PAGEDOWN -> zone(-1);
            case InputConstants.KEY_C -> {
                if (minecraft.player != null && minecraft.player.getVehicle() instanceof PodEntity pod) {
                    moveTo(pod.blockPosition());
                }
            }
            default -> {
                if (!ScannerViewKeys.OPEN.matches(event)) {
                    return super.keyPressed(event);
                }
                onClose();
            }
        }
        return true;
    }

    /** Moves the crosshair to the height {@code to}, in the world. */
    private void level(int to) {
        crosshair = crosshair.atY(Math.clamp(to, level().getMinY(), level().getMaxY()));
        y = crosshair.getY() + 0.5;
    }

    /** Moves the crosshair to the middle of the next zone up ({@code way} 1) or down (-1). */
    private void zone(int way) {
        Optional<Integer> now = zoneMiddle(crosshair.getY());
        for (int at = crosshair.getY() + way; !level().isOutsideBuildHeight(at); at += way) {
            Optional<Integer> next = zoneMiddle(at);
            if (next.isPresent() && !next.equals(now)) {
                level(next.get());
                return;
            }
        }
    }

    private static Optional<Integer> zoneMiddle(int y) {
        return LayerChain.bandAt(level(), y).map(band -> band.isLayer() ? middle(band, y) : 0);
    }

    private static int middle(Band band, int y) {
        Zones.Span span = Zones.span(band, Zones.index(band, y));
        return (span.low() + span.high()) / 2;
    }

    @Override
    public void tick() {
        if (minecraft.player == null || !(minecraft.player.getVehicle() instanceof PodEntity pod)) {
            onClose();
            return;
        }
        if (!features.fromAbove()) {
            // Map memory alone: one side view, which turns with the pod and is cut where the pod is.
            large = along(pod);
            crosshair = pod.blockPosition();
        }
    }

    @Override
    public void removed() {
        ClientPlayNetworking.send(new ExploredViewPayload(false, crosshair));
        pictures.values().forEach(ExploredPicture::release);
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
