package io.github.pkeppeler.deepcharter.client.scanner;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredPicture.Label;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredPicture.Scale;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredPicture.Shot;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayCamera;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayOreFile;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.theme.XrayLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.client.ui.WaypointRow;
import io.github.pkeppeler.deepcharter.client.waypoint.ClientWaypoints;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerSigns;
import io.github.pkeppeler.deepcharter.layer.Altimeter;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.Zones.Zone;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.scanner.explored.CrewPlacesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredViewPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The explored map (#2264): everything the player has explored in three linked views, one large and two small, on a
 * terminal's glass. The scanlines stop at the views, where they would hide single blocks. One crosshair is
 * shared: a click in a view moves it there, and the other two are cut through it.
 *
 * <p>What the scanner shows now lies in a frame, at full brightness; what is only remembered is darker. A pod that is
 * not in the level or cut shown is a hollow mark, with how far off it is and which way. The controls copy {@link
 * ScannerViewScreen}'s.
 *
 * <p>With the crew map the ground that only the rest of the charter explored has slanted lines, and each of them who
 * is in play is a small figure with their name (#2290). The outline of a tunnel that only they know is dashed.
 *
 * <p>With the x-ray the large view can show the mine in 3D instead (#2292, {@link ExploredXray}), with the same marks
 * and the same crosshair.
 */
public final class ExploredViewScreen extends Screen {
    private static final int MARGIN = 6;
    private static final int LINE = 11;
    private static final int LETTERS = MapLabels.LETTERS;
    private static final int CLEAR = MapLabels.CLEAR;

    /** The rows a distance is tried on beside its outline, in lines from the middle one. */
    private static final int[] ROW_SHIFTS = {0, 1, -1, 2, -2, 3, -3};

    /** An outline this near the scan's frame may have its distance on the frame's other side. */
    private static final int NEAR_FRAME = 3 * LINE;

    /** Pixels between two places tried along an edge of the frame. */
    private static final int SLIDE = 3;

    /** A distance is read with its own outline within this many pixels of it, and no other within {@link #APART}. */
    private static final int NEAR_LABEL = 8;

    private static final int APART = 4;

    /** The pixels a pressed pointer moves before it is a drag and not a click. */
    private static final int CLICK_SLACK = 2;

    /** Fewer cubes than this is a map just begun: about what one tier 1 scan and a look round fill. */
    private static final int FEW_CUBES = 40;

    /** How far a shaft's arrowheads point past its middle: clear of the crosshair's box and the pod. */
    private static final int ARROW = 9;

    /** As far from the pod as a line under the map is held to fit. */
    private static final int FAR = 9999;

    private static final int KEY_WIDTH = 5;
    private static final int KEY_HEIGHT = 48;

    /** Under this width one view is shown at a time. */
    private static final int WIDE = 420;

    /** Pixels between two depths on the ruler, at the least, and the steps it picks from. */
    private static final int RULER_GAP = 24;

    private static final int[] RULER_STEPS = {5, 10, 20, 50, 100, 200, 500};

    /** The steps of the post's depths in 3D. */
    private static final int[] POST_STEPS = {5, 10, 20, 50, 100, 200, 500, 1000};

    /** The room the ruler takes at the left of a side view. */
    private static final int RULER_WIDTH = 42;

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

    /** A waypoint's icon reaches this many pixels from its middle, its outline left out. */
    private static final int ICON_HALF = 3;

    /** How opaque the icon of a waypoint off the cut is, of 255. */
    private static final int OFF_CUT_ALPHA = 170;

    /** Four legs. */
    private static final PlaceMarker.Shape LAIR = (dx, dy, half) -> Math.abs(dx) == Math.abs(dy);

    /** A crewmate: a head on a body, which no waypoint's icon is like. */
    private static final PlaceMarker.Shape CREWMATE = (dx, dy, half) ->
            dy < 0 ? Math.abs(dx) <= 1 && dy >= -half : Math.abs(dx) <= Math.min(half, dy + 1) && dy <= half;

    /** The width a waypoint's name is cut to where the whole one has no room. */
    private static final int SHORT_NAME = 60;

    /** Off to the side of every view: where a place behind the 3D view's eye is drawn. */
    private static final ScreenPosition UNSEEN = new ScreenPosition(-FAR, -FAR);

    /** GUI pixels between two buttons over the large view. */
    private static final int BUTTON_GAP = 3;

    /** The least from the middle of a gap to its edges in the 3D view, so that the post between them shows. */
    private static final int GAP_HALF = 3;

    /** And the most, close before the eye. */
    private static final int GAP_MOST = 24;

    /** Clear pixels round a button's label. */
    private static final int BUTTON_PAD = 4;

    private final MapFeatures features;
    private final ExploredXray xray = new ExploredXray();

    /** How long the line stays that a right click on nothing gets, in ticks. */
    private static final int TIP_TICKS = 60;

    /** Whether the player left the map in 3D, until the game closes. */
    private static boolean leftIn3d;

    /** Whether the large view shows the mine in 3D. */
    private boolean in3d;

    /** Whether the player put the crosshair where it is: not the pod's place, nor the scan's that X led to. */
    private boolean cutIsTheirs;

    /** Whether the player asked for 3D where it cannot be drawn, until they do something else. */
    private boolean saysRefused;

    private int tipTicks;
    private final Map<Tool, CrtButton> buttons = new EnumMap<>(Tool.class);
    private final Map<MapPlane, ExploredPicture> pictures = new EnumMap<>(MapPlane.class);
    private MapPlane large;
    private boolean allDepths = true;
    private BlockPos crosshair;
    /** The place in the middle of the large view, in world blocks. */
    private double x;

    private double y;
    private double z;
    private int scale = OPENING_SCALE;

    /** Where the pointer was pressed, until it has moved far enough to be a drag or is let go. */
    private Optional<Vec2> pressed = Optional.empty();

    /** Whether the present press began on the large view, which alone a drag moves. */
    private boolean dragsLarge;

    /** The labels of the large view in the last frame, by where they are. */
    private Map<ScreenRectangle, Written> written = Map.of();

    /** A label's text and colour. */
    // test-seam: the client test reads the labels
    public record Written(String text, int colour) {}

    /** The ticks from those labels to their outlines, in the pieces that were drawn. */
    private List<ScreenRectangle> ticks = List.of();

    /** A distance with a place: the text, where, and its tick in pieces. */
    private record Placed(Component text, ScreenPosition at, List<ScreenRectangle> tick) {}

    /** All that the places of a view's distances follow from: they are kept until it changes. */
    private record Scene(int drawing, Pane pane, Optional<ScreenRectangle> frame, List<ScreenRectangle> taken) {}

    private record Kept(Scene scene, List<Placed> placed) {}

    private final Map<MapPlane, Kept> kept = new EnumMap<>(MapPlane.class);

    /** The scan's marks each view drew in the last frame. */
    private final Map<MapPlane, List<FlatScanMarks.Drawn>> drawnMarks = new EnumMap<>(MapPlane.class);

    /** A view's place on the screen, in GUI pixels, under its title. */
    private record Pane(MapPlane plane, int left, int top, int width, int height) {
        ScreenRectangle area() {
            return new ScreenRectangle(left, top, width, height);
        }

        boolean contains(double x, double y) {
            return x >= left && x < left + width && y >= top && y < top + height;
        }

        int right() {
            return left + width;
        }

        int bottom() {
            return top + height;
        }

        double middleX() {
            return left + width / 2.0;
        }

        double middleY() {
            return top + height / 2.0;
        }
    }

    public ExploredViewScreen(PodEntity ridden) {
        super(Component.translatable("screen.deepcharter.explored.title"));
        this.features = MapFeatures.of(ridden);
        BlockPos pod = ridden.blockPosition();
        ClientExplored.show(ridden.level().dimension());
        ClientExplored.showCrew(features.crew());
        this.crosshair = pod;
        this.in3d = leftIn3d && features.xray();
        this.large = features.fromAbove() ? MapPlane.WEST_EAST : MapPlane.along(ridden.getDirection());
        for (MapPlane plane : MapPlane.values()) {
            pictures.put(plane, new ExploredPicture(plane));
        }
        centreOn(pod);
    }

    /** Shown for the first time, or again once the waypoint list over it has closed. */
    @Override
    public void added() {
        super.added();
        ClientPlayNetworking.send(new ExploredViewPayload(true));
        if (in3d) {
            xray.open(middle3d());
        }
    }

    @Override
    protected void init() {
        Pane pane = panes().getFirst();
        int top = pane.top() - ListButton.HEIGHT - 2;
        addRenderableWidget(ListButton.at(this, pane.right(), top, MapLabels::type));
        buttons.clear();
        int right = pane.right() - ListButton.WIDTH - BUTTON_GAP;
        for (Tool tool : tools()) {
            Component label = type(toolLabel(tool));
            int wide = font.width(label) + BUTTON_PAD;
            CrtButton button = addRenderableWidget(
                    new CrtButton(right - wide, top, wide, ListButton.HEIGHT, label, _ -> use(tool)));
            button.active = tool != Tool.VIEW || !xray.isRefused();
            buttons.put(tool, button);
            right -= wide + BUTTON_GAP;
        }
    }

    /** What the x-ray adds to do, each with a key and a button that names it, from the right. */
    private enum Tool {
        VIEW,
        POD,
        ORE
    }

    private List<Tool> tools() {
        if (!features.xray()) {
            return List.of();
        }
        return in3d ? List.of(Tool.VIEW, Tool.POD, Tool.ORE) : List.of(Tool.VIEW);
    }

    private Component toolLabel(Tool tool) {
        return switch (tool) {
            case VIEW -> Component.translatable("screen.deepcharter.explored.button." + (in3d ? "flat" : "xray"));
            case POD ->
                Component.translatable("screen.deepcharter.explored.button.pod", ScannerViewScreen.CENTRE_KEY_NAME);
            case ORE -> {
                String key = "screen.deepcharter.explored.button.ore."
                        + XrayOreFile.shared().ore().id();
                Component whole = Component.translatable(key);
                yield oreFits(whole) ? whole : Component.translatable(key + ".short");
            }
        };
    }

    /** Whether the ore button has room for {@code label} beside the title. */
    private boolean oreFits(Component label) {
        int title = font.width(type(Component.translatable("screen.deepcharter.explored.xray")));
        int others = ListButton.WIDTH + buttonWidth(toolLabel(Tool.VIEW)) + buttonWidth(toolLabel(Tool.POD));
        return title + MARGIN + others + buttonWidth(label)
                <= panes().getFirst().width();
    }

    private int buttonWidth(Component label) {
        return font.width(type(label)) + BUTTON_PAD + BUTTON_GAP;
    }

    private void use(Tool tool) {
        switch (tool) {
            case VIEW -> {
                if (in3d
                        && !cutIsTheirs
                        && ScanMarks.current()
                                .filter(ExploredViewScreen::isVaultMarked)
                                .isPresent()) {
                    // As the line on the vault says: only the scan's own view, cut at it, has it.
                    ScanSlice scanned = scan().orElseThrow();
                    large = MapPlane.along(scanned.facing());
                    centreOn(scanned.origin());
                }
                show3d(!in3d);
            }
            case POD -> toPod();
            case ORE -> {
                XrayOreFile.shared().save(XrayOreFile.shared().ore().next());
                rebuildWidgets();
            }
        }
    }

    private void toPod() {
        pod().ifPresent(pod -> centreOn(pod.blockPosition()));
    }

    /** Shows the mine in 3D in the large view, or its flat view again. A pod without the x-ray has no 3D. */
    public void show3d(boolean show) {
        boolean can = features.xray() && !xray.isRefused();
        saysRefused = show && features.xray() && !can;
        if (show && can && !in3d) {
            Pane pane = panes().getFirst();
            xray.scaleTo(pane.height(), perBlock());
            xray.open(middle3d());
        }
        in3d = show && can;
        leftIn3d = in3d;
        rebuildWidgets();
    }

    /** Whether {@code pane} shows the mine in 3D: not where it cannot be drawn, which then has the flat view. */
    private boolean is3d(Pane pane) {
        return in3d && pane.plane() == large && !xray.isRefused();
    }

    /** The place in the middle of the large view. */
    private Vec3 middle3d() {
        return new Vec3(x, y, z);
    }

    /** Puts the crosshair, and the middle of the view, at {@code pos}, as the player's own choice. */
    public void moveTo(BlockPos pos) {
        cutAt(pos);
        look(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /** Sets the player's own cut. What leaves it where it is, such as Up at the top of the world, sets none. */
    private void cutAt(BlockPos pos) {
        cutIsTheirs |= !pos.equals(crosshair);
        crosshair = pos;
    }

    /** Puts the crosshair, and the middle of the view, at {@code pos}, which the player did not choose. */
    private void centreOn(BlockPos pos) {
        crosshair = pos;
        cutIsTheirs = false;
        look(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /**
     * Puts the middle of the large view at ({@code x}, {@code y}, {@code z}), or as near it as something explored or
     * the pod is, and leaves the crosshair.
     */
    public void look(double x, double y, double z) {
        Vec3 middle = ClientExplored.inSight(
                new Vec3(x, y, z), pod().map(PodEntity::blockPosition).orElse(crosshair));
        this.x = middle.x;
        this.y = middle.y;
        this.z = middle.z;
    }

    private static Optional<PodEntity> pod() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof PodEntity pod ? Optional.of(pod) : Optional.empty();
    }

    /** Shows {@code view} large: 1 west to east, 2 north to south, 3 from above. */
    public void enlarge(int view) {
        large = MapPlane.values()[view - 1];
        if (in3d) {
            show3d(false);
        }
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
        return !ClientExplored.filled() || (features.crew() && !ClientExplored.crewFilled());
    }

    /** The middle of the large view, in GUI pixels. */
    // test-seam: the client test points and clicks from there
    public int[] middle() {
        Pane pane = panes().getFirst();
        return new int[] {pane.left() + pane.width() / 2, pane.top() + pane.height() / 2};
    }

    /** What each line round the views takes and has: its width in pixels, or for a block's own line its rows. */
    // test-seam: the client test holds each line to the smallest GUI
    public List<int[]> lineWidths() {
        List<int[]> lines = new ArrayList<>();
        for (Pane pane : panes()) {
            boolean isLarge = pane.plane() == large;
            int beside = !isLarge ? 0 : (zoomFits(pane) ? 2 : 1) * MARGIN + buttonsWidth();
            int zoom = isLarge && zoomFits(pane) ? font.width(type(zoom())) : 0;
            lines.add(new int[] {font.width(type(title(pane))) + beside + zoom, pane.width()});
            if (is3d(pane)) {
                lines.add(new int[] {font.width(type(facing("label"))) + 4 * CLEAR, pane.width()});
            }
        }
        for (Component line : hints()) {
            lines.add(new int[] {font.width(type(line)), width - 2 * MARGIN});
        }
        for (String line : List.of("ore_hint.all", "ore_hint.near", "ore_hint.none", "ore_hint.always", "point")) {
            Component tip = Component.translatable("screen.deepcharter.explored." + line);
            lines.add(new int[] {font.width(type(tip)), width - 2 * MARGIN});
        }
        for (String line : List.of("loading", "loading_crew", "no_scanner", "just_begun", "building", "refused")) {
            Component notice = Component.translatable("screen.deepcharter.explored." + line);
            lines.add(new int[] {
                font.width(type(notice)) + 2 * CLEAR, panes().getFirst().width()
            });
        }
        int room = width - 2 * MARGIN;
        int deepest = level().getMinY();
        for (Block block : BuiltInRegistries.BLOCK) {
            lines.add(new int[] {
                wrapped(crews(line(block.getName(), deepest, FAR), true)).size(), 2
            });
        }
        for (FindKind kind : FindKind.values()) {
            Component name = Component.translatable(kind.nameKey());
            lines.add(new int[] {font.width(type(line(name, deepest, FAR))), room});
            lines.add(new int[] {font.width(type(ScannerViewScreen.worth(kind))), room});
        }
        return lines;
    }

    /** Whether the zoom has room between the title of the large view and its buttons; the 3D view has none. */
    private boolean zoomFits(Pane pane) {
        return !is3d(pane)
                && font.width(type(title(pane))) + font.width(type(zoom())) + buttonsWidth() + 2 * MARGIN
                        <= pane.width();
    }

    /** The room that the buttons over the large view take, from its right edge. */
    private int buttonsWidth() {
        return ListButton.WIDTH
                + tools().stream()
                        .mapToInt(tool -> buttonWidth(toolLabel(tool)))
                        .sum();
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
        // Under a camera notch, which would hide the titles and the button over the views.
        int top = HudTop.margin(Minecraft.getInstance()) + MARGIN + LINE;
        int bottom = height - MARGIN - 2 * LINE;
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
        CrtDraw.backdrop(graphics, 0, 0, width, height);
        CrtDraw.scanlines(graphics, width, height);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        ScannerLook look = ScannerLook.current();
        CrtTuning crt = CrtTuning.current();
        for (Pane pane : panes()) {
            boolean isLarge = pane.plane() == large;
            int right = pane.right();
            int bottom = pane.bottom();
            int line = pane.top() - LINE + 1;
            CrtDraw.glowText(graphics, font, type(title(pane)), pane.left(), line, crt.phosphorColor());
            Component zoom = type(zoom());
            if (isLarge && zoomFits(pane)) {
                int left = right - buttonsWidth() - MARGIN - font.width(zoom);
                CrtDraw.glowText(graphics, font, zoom, left, line, crt.phosphorColor());
            }
            CrtDraw.border(
                    graphics,
                    pane.left() - 1,
                    pane.top() - 1,
                    right + 1,
                    bottom + 1,
                    isLarge ? crt.phosphorColor() : crt.dimColor());
            graphics.enableScissor(pane.left(), pane.top(), right, bottom);
            try {
                draw(graphics, pane, look);
            } finally {
                graphics.disableScissor();
            }
        }
        List<Component> footer = footer(mouseX, mouseY);
        for (int i = 0; i < footer.size(); i++) {
            int top = height - MARGIN - (2 - i) * LINE + 4;
            CrtDraw.glowText(graphics, font, type(footer.get(i)), MARGIN, top, crt.phosphorColor());
        }
    }

    /** The two lines under the map: what is under the pointer and what it is worth, or else the controls. */
    private List<Component> footer(double mouseX, double mouseY) {
        List<Component> lines = new ArrayList<>();
        if (isOver(Tool.VIEW) && xray.isRefused()) {
            return List.of(Component.translatable("screen.deepcharter.explored.refused"));
        }
        if (isOver(Tool.ORE)) {
            String hint = "screen.deepcharter.explored.ore_hint.";
            return List.of(
                    Component.translatable(hint + XrayOreFile.shared().ore().id()),
                    Component.translatable(hint + "always"));
        }
        // A long name takes both lines; a find's is short, and leaves one for what it is worth.
        hover(mouseX, mouseY).ifPresent(line -> wrapped(line).forEach(part -> lines.add(Component.literal(part))));
        waypointAt(mouseX, mouseY)
                .map(WaypointRow::edit)
                .<Component>map(edit -> Component.translatable(
                        "screen.deepcharter.explored.waypoint_" + (edit.isPresent() ? "edit" : "list")))
                .or(() -> worth(mouseX, mouseY))
                .ifPresent(lines::add);
        if (lines.isEmpty() && tipTicks > 0) {
            lines.add(Component.translatable("screen.deepcharter.explored.point"));
        }
        return lines.isEmpty() ? hints() : lines;
    }

    private boolean isOver(Tool tool) {
        CrtButton button = buttons.get(tool);
        return button != null && button.isHovered();
    }

    private List<String> wrapped(Component line) {
        return CrtText.wrap(font, line.getString(), width - 2 * MARGIN);
    }

    private static Component type(Component text) {
        return MapLabels.type(text);
    }

    /**
     * What is under the pointer, how deep it lies and how far it is from the pod: a waypoint, or else the
     * block as it was last seen, or from above at all depths the highest open space.
     */
    // test-seam: the client test reads the line without reading pixels
    public Optional<Component> hover(double mouseX, double mouseY) {
        Optional<WaypointRow> waypoint = waypointAt(mouseX, mouseY);
        if (waypoint.isPresent()) {
            return waypoint.flatMap(row -> placeOf(row).map(pos -> line(row.name(), pos)));
        }
        Optional<CrewPlacesPayload.Place> mate = mateAt(mouseX, mouseY);
        if (mate.isPresent()) {
            return mate.map(found -> line(Component.literal(found.name()), placeOf(found)));
        }
        Optional<FlatScanMarks.Drawn> marked = markOver(mouseX, mouseY);
        if (marked.isPresent()) {
            return marked.map(this::reads);
        }
        Optional<BlockPos> at = blockAt(mouseX, mouseY);
        Optional<Pane> pane = paneAt(mouseX, mouseY);
        if (at.isEmpty() || pane.isEmpty()) {
            return Optional.empty();
        }
        if (isFromAbove(pane.get())) {
            return ClientExplored.highestSpace(at.get())
                    .map(pos -> line(Component.translatable("screen.deepcharter.scanner_view.open"), pos));
        }
        Optional<BlockPos> beside = crewsOutline(mouseX, mouseY);
        if (beside.isPresent()) {
            Component open = Component.translatable("screen.deepcharter.scanner_view.open");
            return beside.map(pos -> crews(line(open, pos), true));
        }
        return seen(mouseX, mouseY)
                .map(block -> crews(
                        line(ScannerViewScreen.name(block.cell(), block.state(), block.pos()), block.pos()),
                        // A find's second line says it, as its first has no room.
                        block.crews() && ScannerViewScreen.worth(block.cell()).isEmpty()));
    }

    /** Whether {@code pane} shows the highest open space of every column, and not a level. */
    private boolean isFromAbove(Pane pane) {
        return pane.plane() == MapPlane.ABOVE && allDepths && !is3d(pane);
    }

    /** The crew's tunnel off the cut whose outline is under the pointer, where the cut itself shows rock or nothing. */
    private Optional<BlockPos> crewsOutline(double mouseX, double mouseY) {
        if (seen(mouseX, mouseY)
                .filter(seen -> !(seen.cell() instanceof Cell.Rock))
                .isPresent()) {
            return Optional.empty();
        }
        return paneAt(mouseX, mouseY)
                .filter(pane -> !is3d(pane))
                .map(Pane::plane)
                .flatMap(plane -> blockAt(mouseX, mouseY)
                        .flatMap(at -> picture(plane).crewsOutline(plane.across(at), plane.down(at))));
    }

    private Component line(Component name, BlockPos pos) {
        BlockPos from = pod().map(PodEntity::blockPosition).orElse(crosshair);
        return line(name, pos.getY(), Math.round(Math.sqrt(pos.distSqr(from))));
    }

    private static Component line(Component name, int y, long distance) {
        return Component.translatable(
                "screen.deepcharter.explored.hover", name, Altimeter.readingNumber(level(), y), distance);
    }

    /** {@code line} about ground that, where {@code crews}, only the player's crew explored. */
    private static Component crews(Component line, boolean crews) {
        return crews ? Component.translatable("screen.deepcharter.explored.crews", line) : line;
    }

    /** What the find under the pointer pays and weighs, as the plain view says it (#1659). */
    // test-seam: the client test reads the line without reading pixels
    public Optional<Component> worth(double mouseX, double mouseY) {
        return seen(mouseX, mouseY)
                .filter(_ -> markOver(mouseX, mouseY).isEmpty())
                .flatMap(seen -> ScannerViewScreen.worth(seen.cell())
                        // Where the smallest GUI has no room for both, what it pays: the lines over it say whose it is.
                        .map(worth -> Optional.of(crews(worth, seen.crews()))
                                .filter(both -> font.width(type(both)) <= width - 2 * MARGIN)
                                .orElse(worth)));
    }

    /** Whether the scanner shows the block under the pointer now, or empty where nothing is known. */
    // test-seam: the client test tells the scan of now from what is remembered
    public Optional<Boolean> isScannedNow(double mouseX, double mouseY) {
        return seen(mouseX, mouseY).map(ExploredPicture.Seen::live);
    }

    private Optional<ExploredPicture.Seen> seen(double mouseX, double mouseY) {
        return paneAt(mouseX, mouseY)
                .flatMap(pane -> blockAt(mouseX, mouseY)
                        .flatMap(at -> is3d(pane)
                                ? ExploredPicture.remembered(at)
                                : picture(pane.plane())
                                        .at(
                                                pane.plane().across(at),
                                                pane.plane().down(at))));
    }

    /**
     * The controls, in two lines that fit the smallest GUI; a wider one also names the frame round the scan and the
     * crew's ground.
     */
    private List<Component> hints() {
        Component key = ScannerViewKeys.OPEN.getTranslatedKeyMessage();
        if (is3d(panes().getFirst())) {
            return hints3d(key);
        }
        boolean above = large == MapPlane.ABOVE;
        String view = !features.fromAbove() ? "memory" : above ? "above" : "side";
        String keys = !above ? view : allDepths ? "above_all" : "above_level";
        String hint = "screen.deepcharter.explored.hint.";
        Component first = Component.translatable(hint + view + ".1", ScannerViewScreen.CENTRE_KEY_NAME, key);
        // Farther out the ground is one colour all over, with no lines to name.
        Component crews =
                Component.translatable(hint + (ExploredPicture.isHatched(scale()) ? "crew_lines" : "crew_colour"));
        Component wide = Component.translatable(hint + (above ? "with_scan_above" : "with_scan"), first);
        // The scan's frame has its name on the map, so the crew's lines come before it where one has room. They are
        // named at every width, as nothing else on the map says what they are.
        List<Component> best = features.crew()
                ? List.of(
                        Component.translatable(hint + "with_crew", wide, crews),
                        Component.translatable(hint + "with_crew", first, crews),
                        Component.translatable(hint + "crew_and_cut", crews),
                        Component.translatable(hint + "crew", crews))
                : List.of(wide, first);
        return List.of(
                fitting(best, width - 2 * MARGIN),
                Component.translatable(
                        hint + (features.xray() ? "with_xray." : "") + keys + ".2",
                        key,
                        ScannerViewScreen.CENTRE_KEY_NAME));
    }

    /** The controls in 3D, and where there is room the colour of the crew's ground for who has the crew map. */
    private List<Component> hints3d(Component key) {
        String hint = "screen.deepcharter.explored.hint.";
        List<Component> first = Stream.of("1", "1.short")
                .<Component>map(line -> Component.translatable(hint + "xray." + line))
                .toList();
        List<Component> controls = Stream.of("2", "2.short")
                .<Component>map(
                        line -> Component.translatable(hint + "xray." + line, key, ScannerViewScreen.CENTRE_KEY_NAME))
                .toList();
        List<Component> second = new ArrayList<>();
        if (features.crew()) {
            Component crews = Component.translatable(hint + "xray.crew");
            controls.forEach(line -> second.add(Component.translatable(hint + "with_crew", line, crews)));
        }
        second.addAll(controls);
        int room = width - 2 * MARGIN;
        return List.of(fitting(first, room), fitting(second, room));
    }

    /** The first of {@code lines} that is no wider than {@code room}, or else the last. */
    private Component fitting(List<Component> lines, int room) {
        return lines.stream()
                .filter(line -> font.width(type(line)) <= room)
                .findFirst()
                .orElse(lines.getLast());
    }

    /** Which way the 3D view faces and that it shows no live scan, as its "title" or as a "label" in it. */
    private Component facing(String form) {
        Component way = Component.translatable("screen.deepcharter.explored.xray.way." + xray.heading());
        return Component.translatable("screen.deepcharter.explored.xray." + form, way);
    }

    /** Whether the title of the 3D view has room to say which way it faces; else a label in the view does. */
    private boolean isTitleWhole(Pane pane) {
        return font.width(type(facing("title"))) + buttonsWidth() + MARGIN <= pane.width();
    }

    private Component zoom() {
        return scale().blocks() > 1
                ? Component.translatable("screen.deepcharter.explored.zoom_out", scale().blocks())
                : Component.translatable("screen.deepcharter.explored.zoom_in", scale().pixels());
    }

    private Component title(Pane pane) {
        if (is3d(pane)) {
            return isTitleWhole(pane) ? facing("title") : Component.translatable("screen.deepcharter.explored.xray");
        }
        return switch (pane.plane()) {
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
        if (is3d(pane)) {
            draw3d(graphics, pane, look);
            return;
        }
        MapPlane plane = pane.plane();
        graphics.fill(pane.left(), pane.top(), pane.right(), pane.bottom(), look.frameColor());
        int gui = guiScale();
        ExploredPicture picture = picture(plane);
        picture.show(
                new Shot(
                        plane == MapPlane.ABOVE && allDepths,
                        plane.isUpright() && features.outlines(),
                        plane.depth(crosshair),
                        across(plane),
                        down(plane),
                        scale(),
                        pane.width() * gui,
                        pane.height() * gui,
                        look),
                scan());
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
        MapLabels labels = new MapLabels(
                graphics,
                font,
                look,
                new ScreenRectangle(pane.left(), pane.top(), pane.width(), pane.height()),
                box -> hidden(pane, box));
        if (plane == large) {
            written = labels.written();
        }
        keepMarksClear(pane, labels, look);
        Map<Integer, Zone> zones = plane.isUpright() ? zoneLines(graphics, pane, look) : Map.of();
        if (!plane.isUpright()) {
            shafts(graphics, pane, picture, labels, look);
        }
        scanMark(graphics, pane, look);
        Optional<ScanMarks> live = ScanMarks.current();
        drawnMarks.remove(plane);
        live.ifPresent(marks -> liveMarks(graphics, pane, labels, marks));
        if (scale().blocks() == 1) {
            // Farther out the frame is too small to see, and its name would lie on the crosshair's mark.
            frame(pane).ifPresent(frame -> nameFrame(pane, frame, labels, look));
        }
        notice(pane, labels, look);
        // Before any name, so that a crowded view drops a name and not the fall's warning.
        live.ifPresent(marks -> liveLines(pane, labels, marks, keptDistances(pane, picture, labels)));
        waypoints(graphics, pane, labels, look);
        lair(graphics, pane, labels, look);
        crewmates(graphics, pane, labels, look);
        podMark(graphics, pane, labels, look);
        if (plane.isUpright()) {
            ruler(graphics, pane, labels, look);
            zoneNames(pane, zones, labels, look);
            List<ScreenRectangle> drawn = distances(graphics, pane, picture, labels, look);
            if (plane == large) {
                ticks = drawn;
            }
        } else {
            compass(graphics, pane, labels, look);
        }
        // Written after the kept distances, so that these keep off them and not the other way.
        live.ifPresent(marks -> nameHeard(pane, labels));
        if (features.fromAbove()) {
            crosshair(graphics, pane, look);
        }
    }

    /** The mine in 3D, with the crosshair, the pod, the crew and the waypoints where they are seen in it. */
    private void draw3d(GuiGraphicsExtractor graphics, Pane pane, ScannerLook look) {
        ScreenRectangle bounds = new ScreenRectangle(pane.left(), pane.top(), pane.width(), pane.height());
        xray.draw(graphics, middle3d(), bounds);
        MapLabels labels = new MapLabels(graphics, font, look, bounds, _ -> MapLabels.Hidden.NOTHING);
        written = labels.written();
        ticks = List.of();
        keepIconsClear(pane, labels);
        labels.keepClear(crosshairBox(pane, look));
        if (!isTitleWhole(pane)) {
            Component facing = facing("label");
            int top = pane.top() + 2 * CLEAR;
            // An icon in the one corner sends it to the other.
            if (!labels.place(facing, pane.left() + 2 * CLEAR, top)
                    && !labels.place(facing, pane.right() - 2 * CLEAR - labels.width(facing), top)) {
                labels.force(facing, pane.left() + 2 * CLEAR, top);
            }
        }
        surface(graphics, pane, labels);
        post(graphics, pane);
        drawnMarks.remove(pane.plane());
        ScanMarks.current().ifPresent(marks -> liveMarks3d(graphics, pane, labels, marks));
        notice(pane, labels, look);
        if (minecraft.debugEntries.isOverlayVisible()) {
            labels.force(Component.literal(xray.stats().line()), pane.left(), pane.bottom());
        }
        pod().ifPresent(pod -> podName(pane, labels, look, pod));
        waypoints(graphics, pane, labels, look);
        lair(graphics, pane, labels, look);
        crewmates(graphics, pane, labels, look);
        podMark(graphics, pane, labels, look);
        ScreenRectangle box = crosshairBox(pane, look);
        graphics.outline(
                box.left(),
                box.top(),
                box.width(),
                box.height(),
                look.explored().crosshairColor());
        // After the names, which are left out where there is no room, as these are.
        depths(graphics, pane, labels);
    }

    /**
     * The {@link ScanMarks} in the 3D view, each at its true place or left out. A find past the scan is an arrow at the
     * scan's edge. The vault is not here: how far to the side it lies is not known, so that no place in 3D is true. A
     * gap is the two edges of its column, with a bar where its floor was found.
     */
    private void liveMarks3d(GuiGraphicsExtractor graphics, Pane pane, MapLabels labels, ScanMarks marks) {
        for (ScanMarks.Gap gap : marks.gaps()) {
            int colour = FlatScanMarks.edge(gap);
            Vec3 floor = Vec3.atBottomCenterOf(gap.bottom());
            XrayCamera camera = xray.camera(middle3d());
            camera.ahead(Vec3.atBottomCenterOf(gap.top().above()), floor).ifPresent(ends -> {
                // Hollow, as the flat views have it: what is solid and orange is the crew's. Each end is as wide as a
                // block is there.
                Vec2 roof = camera.seen(ends.getFirst(), pane.height()).orElseThrow();
                Vec2 foot = camera.seen(ends.getLast(), pane.height()).orElseThrow();
                int over = gapHalf(camera, pane, ends.getFirst());
                int under = gapHalf(camera, pane, ends.getLast());
                line(graphics, pane, new Vec2(roof.x - over, roof.y), new Vec2(foot.x - under, foot.y), colour);
                line(graphics, pane, new Vec2(roof.x + over, roof.y), new Vec2(foot.x + under, foot.y), colour);
                if (gap.floored() && ends.getLast().equals(floor)) {
                    ScreenRectangle at = pixel(pane, foot);
                    graphics.fill(at.left() - under, at.top(), at.left() + under + 1, at.top() + 1, colour);
                }
            });
        }
        ScreenRectangle view = pane.area();
        List<FlatScanMarks.Drawn> drawn = new ArrayList<>();
        for (ScanMarks.Point point : marks.points()) {
            if (point.sideUnknown()) {
                continue;
            }
            Vec3 place = Vec3.atCenterOf(point.pos());
            if (point.pastScan()) {
                Vec3 edge = Vec3.atCenterOf(scanEdge(scan().orElseThrow(), point.pos()));
                if (seenAt(pane, edge).isEmpty()) {
                    continue;
                }
                xray.camera(middle3d()).line(edge, place, pane.height()).ifPresent(ends -> {
                    ScreenRectangle from = FlatScanMarks.widened(pixel(pane, ends.getFirst()));
                    ScreenRectangle to = pixel(pane, ends.getLast());
                    // Seen from in front of or behind it, it points no way that an arrow could show.
                    if (view.containsPoint(from.left(), from.top()) && !from.containsPoint(to.left(), to.top())) {
                        FlatScanMarks.draw(graphics, point, to, from, view, false, drawn);
                    }
                });
            } else {
                seenAt(pane, place)
                        .filter(at -> view.containsPoint(at.x(), at.y()))
                        .ifPresent(at -> FlatScanMarks.draw(
                                graphics, point, new ScreenRectangle(at.x(), at.y(), 1, 1), view, view, false, drawn));
            }
        }
        drawnMarks.put(pane.plane(), drawn);
        if (drawn.stream().anyMatch(mark -> mark.point().kind() == ScanMarks.Kind.FIND)) {
            scanOutline(graphics, pane, scan().orElseThrow());
        }
        drawn.forEach(mark -> labels.keepClear(mark.box()));
        List<ScanMarks.Line> lines = new ArrayList<>(marks.lines());
        if (isVaultMarked(marks)) {
            lines.add(new ScanMarks.Line(
                    // X keeps a cut of the player's own, and the pod's key lets go of it.
                    cutIsTheirs
                            ? Component.translatable(
                                    "screen.deepcharter.explored.vault_flat.pod", ScannerViewScreen.CENTRE_KEY_NAME)
                            : Component.translatable("screen.deepcharter.explored.vault_flat"),
                    ScanMarks.colour(ScanMarks.Kind.VAULT)));
        }
        int row = pane.bottom() - 2 * CLEAR - LETTERS;
        for (ScanMarks.Line line : lines) {
            // Over what is in its way, as the fall's warning is never left out.
            while (row > pane.top() && !labels.placeLine(line.text(), pane.left() + 2 * CLEAR, row, line.colour())) {
                row--;
            }
            row -= LINE;
        }
    }

    /** GUI pixels from the middle of a gap to its edges at {@code place}. */
    private static int gapHalf(XrayCamera camera, Pane pane, Vec3 place) {
        return (int) Math.clamp(camera.pixelsABlock(place, pane.height()) / 2, GAP_HALF, GAP_MOST);
    }

    /** Whether the scan's own view has a mark or an arrow for the vault, which the 3D view cannot have. */
    private static boolean isVaultMarked(ScanMarks marks) {
        return marks.points().stream().anyMatch(point -> point.kind() == ScanMarks.Kind.VAULT);
    }

    /** The edge of the cells the scan reads, on which its arrows stand. */
    private void scanOutline(GuiGraphicsExtractor graphics, Pane pane, ScanSlice scanned) {
        ScanArea area = scanned.area();
        Vec3 middle = Vec3.atCenterOf(scanned.origin());
        Vec3 ahead = Vec3.atLowerCornerOf(scanned.facing().getUnitVec3i()).scale(area.halfWidth() + 0.5);
        List<Vec3> corners = List.of(
                middle.add(ahead).add(0, area.up() + 0.5, 0),
                middle.add(ahead).add(0, -area.down() - 0.5, 0),
                middle.subtract(ahead).add(0, -area.down() - 0.5, 0),
                middle.subtract(ahead).add(0, area.up() + 0.5, 0));
        outline(graphics, pane, corners, XrayLook.current().scanColor());
    }

    private void outline(GuiGraphicsExtractor graphics, Pane pane, List<Vec3> corners, int colour) {
        for (int i = 0; i < corners.size(); i++) {
            line(graphics, pane, corners.get(i), corners.get((i + 1) % corners.size()), colour);
        }
    }

    /** The cell of {@code scanned} nearest {@code pos}, which lies in its plane. */
    private static BlockPos scanEdge(ScanSlice scanned, BlockPos pos) {
        ScanArea area = scanned.area();
        int ahead = Math.clamp(ScannerHud.ahead(scanned, pos), -area.halfWidth(), area.halfWidth());
        int up = Math.clamp(pos.getY() - scanned.origin().getY(), -area.down(), area.up());
        return scanned.origin().relative(scanned.facing(), ahead).above(up);
    }

    private static ScreenRectangle pixel(Pane pane, Vec2 at) {
        return new ScreenRectangle(
                (int) Math.floor(pane.middleX() + at.x), (int) Math.floor(pane.middleY() + at.y), 1, 1);
    }

    /** Sea level, where depth counts from, as an outline over all that is known, with an N on its north side. */
    private void surface(GuiGraphicsExtractor graphics, Pane pane, MapLabels labels) {
        Optional<BoundingBox> known = ClientExplored.reach();
        if (known.isEmpty()) {
            return;
        }
        AABB box = AABB.of(known.get());
        double top = Depth.of(level(), 0);
        List<Vec3> corners = List.of(
                new Vec3(box.minX, top, box.minZ),
                new Vec3(box.maxX, top, box.minZ),
                new Vec3(box.maxX, top, box.maxZ),
                new Vec3(box.minX, top, box.maxZ));
        outline(graphics, pane, corners, XrayLook.current().surfaceColor());
        Component north = Component.translatable("screen.deepcharter.explored.north");
        xray.camera(middle3d())
                .line(corners.get(0), corners.get(1), pane.height())
                .flatMap(ends -> middleInView(pane, ends.getFirst(), ends.getLast()))
                .ifPresent(at -> {
                    int left = at.x() - labels.width(north) / 2;
                    if (!labels.place(north, left, at.y() - LETTERS - CLEAR)) {
                        labels.place(north, left, at.y() + 2 * CLEAR);
                    }
                });
    }

    /** The middle of what {@code pane} shows of a line between two places from its middle, or empty if nothing. */
    private static Optional<ScreenPosition> middleInView(Pane pane, Vec2 from, Vec2 to) {
        double first = 0;
        double last = 1;
        double[][] sides = {
            {from.x, to.x - from.x, pane.width() / 2.0 - LINE}, {from.y, to.y - from.y, pane.height() / 2.0 - LINE}
        };
        for (double[] side : sides) {
            if (side[1] == 0) {
                if (Math.abs(side[0]) > side[2]) {
                    return Optional.empty();
                }
                continue;
            }
            double one = (-side[2] - side[0]) / side[1];
            double other = (side[2] - side[0]) / side[1];
            first = Math.max(first, Math.min(one, other));
            last = Math.min(last, Math.max(one, other));
        }
        if (first > last) {
            return Optional.empty();
        }
        double at = (first + last) / 2;
        return Optional.of(new ScreenPosition((int) Math.floor(pane.middleX() + from.x + at * (to.x - from.x)), (int)
                Math.floor(pane.middleY() + from.y + at * (to.y - from.y))));
    }

    /**
     * The post through the pod that shows the depth: from sea level, or the pod over it, to the lowest that is known.
     */
    private record Post(BlockPos pod, int top, int bottom) {
        Vec3 at(double height) {
            return new Vec3(pod.getX() + 0.5, height, pod.getZ() + 0.5);
        }
    }

    private Post post() {
        BlockPos at = pod().map(PodEntity::blockPosition).orElse(crosshair);
        return new Post(at, Math.max(Depth.of(level(), 0), at.getY()), Math.min(ClientExplored.lowest(), at.getY()));
    }

    private void post(GuiGraphicsExtractor graphics, Pane pane) {
        Post post = post();
        line(
                graphics,
                pane,
                post.at(post.top()),
                post.at(post.bottom()),
                XrayLook.current().postColor());
    }

    /** Marks depths on the post, as far apart as there is room for. */
    private void depths(GuiGraphicsExtractor graphics, Pane pane, MapLabels labels) {
        Post post = post();
        int surface = Depth.of(level(), 0);
        Vec3 near = post.at(Math.clamp(y, post.bottom(), post.top()));
        double perBlock = xray.camera(middle3d())
                .line(near, near.add(0, 1, 0), pane.height())
                .map(ends -> Math.hypot(ends.getLast().x - ends.getFirst().x, ends.getLast().y - ends.getFirst().y))
                .orElse(0.0);
        int step = Arrays.stream(POST_STEPS)
                .filter(blocks -> blocks * perBlock >= RULER_GAP)
                .findFirst()
                .orElse(POST_STEPS[POST_STEPS.length - 1]);
        Map<Integer, ScreenPosition> seen = new TreeMap<>();
        // From the first whole step at or under the top, which is over sea level where the pod is.
        for (int depth = -Math.floorDiv(post.top() - surface, step) * step;
                surface - depth >= post.bottom();
                depth += step) {
            int at = depth;
            seenAt(pane, post.at(surface - depth + 0.5)).ifPresent(on -> seen.put(at, on));
        }
        boolean any = false;
        for (Map.Entry<Integer, ScreenPosition> mark : seen.entrySet()) {
            if (hasRoom(seen, mark.getKey(), mark.getValue(), step)) {
                any |= mark(graphics, labels, surface - mark.getKey(), mark.getValue());
            }
        }
        if (any) {
            return;
        }
        // Seen along its length the post has room for one, which is by the pod.
        int pod = surface - post.pod().getY();
        List<Map.Entry<Integer, ScreenPosition>> nearest = seen.entrySet().stream()
                .sorted(Comparator.comparingInt(mark -> Math.abs(mark.getKey() - pod)))
                .toList();
        for (Map.Entry<Integer, ScreenPosition> mark : nearest) {
            if (mark(graphics, labels, surface - mark.getKey(), mark.getValue())) {
                return;
            }
        }
    }

    /**
     * Whether {@code depth}, seen at {@code on}, is written on the post. The post gets crowded towards its far end, and
     * there only the depths of a coarser step are, as on a ruler. Each step taken is a multiple of the one before, so
     * that all of them stay apart.
     */
    private static boolean hasRoom(Map<Integer, ScreenPosition> seen, int depth, ScreenPosition on, int finest) {
        int last = finest;
        for (int step : POST_STEPS) {
            if (step % last != 0) {
                continue;
            }
            last = step;
            if (depth % step != 0) {
                continue;
            }
            ScreenPosition before = seen.get(depth - step);
            ScreenPosition after = seen.get(depth + step);
            if ((before != null || after != null) && isApart(on, before) && isApart(on, after)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a depth at {@code other} leaves room for one at {@code on}: one that is not seen takes none. */
    private static boolean isApart(ScreenPosition on, @Nullable ScreenPosition other) {
        return other == null || Math.hypot(on.x() - other.x(), on.y() - other.y()) >= RULER_GAP;
    }

    /** Marks {@code row} on the post, and answers whether its depth had a place. */
    private static boolean mark(GuiGraphicsExtractor graphics, MapLabels labels, int row, ScreenPosition on) {
        Component label = depth(row);
        int beside = 3 * CLEAR;
        int top = on.y() - LETTERS / 2;
        boolean placed = labels.place(label, on.x() + beside, top)
                || labels.place(label, on.x() - beside - labels.width(label), top);
        if (placed) {
            graphics.fill(
                    on.x() - 2,
                    on.y(),
                    on.x() + 3,
                    on.y() + 1,
                    XrayLook.current().postColor());
        }
        return placed;
    }

    /** A line between two places of the mine, over all that is drawn of it. */
    private void line(GuiGraphicsExtractor graphics, Pane pane, Vec3 from, Vec3 to, int colour) {
        xray.camera(middle3d())
                .line(from, to, pane.height())
                .ifPresent(ends -> line(graphics, pane, ends.getFirst(), ends.getLast(), colour));
    }

    /** A line between two points, given from the middle of {@code pane}. */
    private static void line(GuiGraphicsExtractor graphics, Pane pane, Vec2 from, Vec2 to, int colour) {
        graphics.pose().pushMatrix();
        graphics.pose().translate((float) pane.middleX() + from.x, (float) pane.middleY() + from.y);
        graphics.pose().rotate((float) Math.atan2(to.y - from.y, to.x - from.x));
        graphics.fill(0, 0, (int) Math.ceil(Math.hypot(to.x - from.x, to.y - from.y)), 1, colour);
        graphics.pose().popMatrix();
    }

    /** The cockpit's own scan, in the level the map shows. */
    private static Optional<ScanSlice> scan() {
        return Optional.ofNullable(ScannerHud.slice());
    }

    /** Lines at the top of the large view: that there is no 3D when it was asked for, and why there is little shown. */
    private void notice(Pane pane, MapLabels labels, ScannerLook look) {
        if (pane.plane() != large) {
            return;
        }
        // Black means not explored, so while cubes are still on their way the view says it is not all there.
        String why = loading()
                ? ClientExplored.filled() ? "loading_crew" : "loading"
                : is3d(pane) && xray.isBuilding()
                        ? "building"
                        : scan().isEmpty() ? "no_scanner" : ClientExplored.cubes() < FEW_CUBES ? "just_begun" : "";
        int top = pane.top() + look.explored().crosshairPixels() + CLEAR;
        for (String line : List.of(saysRefused ? "refused" : "", why)) {
            if (!line.isEmpty()) {
                notice(pane, labels, Component.translatable("screen.deepcharter.explored." + line), top);
                top += LINE;
            }
        }
    }

    private static void notice(Pane pane, MapLabels labels, Component line, int top) {
        int left = (int) pane.middleX() - labels.width(line) / 2;
        if (!labels.place(line, left, top) && !labels.place(line, left, top + LINE)) {
            labels.force(line, left, top);
        }
    }

    /**
     * The scan of now: a frame round it in the view it lies in, and in the others the line where it crosses them. A
     * view whose cut it does not reach shows neither.
     */
    private void scanMark(GuiGraphicsExtractor graphics, Pane pane, ScannerLook look) {
        scanExtent(pane).ifPresent(extent -> {
            int colour = look.explored().scanColor();
            if (frame(pane).isPresent()) {
                CrtDraw.border(graphics, extent.left(), extent.top(), extent.right(), extent.bottom(), colour);
            } else {
                graphics.fill(extent.left(), extent.top(), extent.right(), extent.bottom(), colour);
            }
        });
    }

    /** Where the scan of now is in {@code pane}: its frame, or the line where it crosses the view. */
    private Optional<ScreenRectangle> scanExtent(Pane pane) {
        if (scan().isEmpty()) {
            return Optional.empty();
        }
        ScanSlice slice = scan().get();
        MapPlane plane = pane.plane();
        MapPlane own = MapPlane.along(slice.facing());
        if (plane == own) {
            return frame(pane);
        }
        BlockPos origin = slice.origin();
        ScanArea area = slice.area();
        int middle = own.across(origin);
        if (plane.isUpright()) {
            if (Math.abs(plane.depth(crosshair) - middle) > area.halfWidth()) {
                return Optional.empty();
            }
            int at = screenX(pane, own.depth(origin) + 0.5);
            int top = screenY(pane, -1 - (origin.getY() + area.up()));
            int bottom = screenY(pane, -origin.getY() + area.down());
            return Optional.of(new ScreenRectangle(at, top, 1, bottom - top));
        }
        if (!allDepths
                && (crosshair.getY() > origin.getY() + area.up() || crosshair.getY() < origin.getY() - area.down())) {
            return Optional.empty();
        }
        boolean westEast = own == MapPlane.WEST_EAST;
        int x = screenX(pane, origin.getX() + (westEast ? -area.halfWidth() : 0.5));
        int y = screenY(pane, origin.getZ() + (westEast ? 0.5 : -area.halfWidth()));
        int length = (int) Math.round(area.columns() * scale().pixelsABlock() / guiScale());
        return Optional.of(new ScreenRectangle(x, y, westEast ? length : 1, westEast ? 1 : length));
    }

    /**
     * The {@link ScanMarks} in {@code pane}, each at its true place or left out. A find is placed in the scan's plane,
     * so it is in the scan's own view and from above; the vault, which may lie far beside the plane, only in the first.
     * Past the scan they are arrows at its edge. A heard contact has a real place and is drawn there in every view,
     * hollow and with how far off it is where the view is not cut through it. A gap is drawn where the cut holds it.
     */
    private void liveMarks(GuiGraphicsExtractor graphics, Pane pane, MapLabels labels, ScanMarks marks) {
        MapPlane plane = pane.plane();
        ScreenRectangle view = pane.area();
        Optional<ScreenRectangle> extent = scanExtent(pane);
        boolean own = frame(pane).isPresent();
        if (plane.isUpright()) {
            for (ScanMarks.Gap gap : marks.gaps()) {
                if (extent.isPresent() && (own || offCut(plane, gap.top()) == 0)) {
                    FlatScanMarks.draw(graphics, gap, pos -> cellOf(pane, pos));
                }
            }
        }
        List<FlatScanMarks.Drawn> drawn = new ArrayList<>();
        for (ScanMarks.Point point : marks.points()) {
            ScreenRectangle cell = cellOf(pane, point.pos());
            if (point.kind() == ScanMarks.Kind.HEARD) {
                if (view.containsPoint(cell.left() + cell.width() / 2, cell.top() + cell.height() / 2)) {
                    boolean hollow = heardOff(pane, point.pos()).isPresent();
                    FlatScanMarks.draw(graphics, point, cell, view, view, hollow, drawn);
                }
            } else if (extent.isPresent() && holdsFind(pane, own, point)) {
                ScreenRectangle scanned = FlatScanMarks.widened(extent.get());
                FlatScanMarks.draw(graphics, point, cell, scanned, view, false, drawn);
            }
        }
        drawnMarks.put(plane, drawn);
        // A heard one walks: it moves no kept distance (MapLabels.givingWay).
        drawn.forEach(mark -> {
            if (mark.point().kind() == ScanMarks.Kind.HEARD) {
                labels.keepClearMoving(mark.box());
            } else {
                labels.keepClear(mark.box());
            }
        });
    }

    /** By each heard mark of the large view that is off what the view shows, how far off it is. */
    private void nameHeard(Pane pane, MapLabels labels) {
        if (pane.plane() != large) {
            return;
        }
        drawnMarks.getOrDefault(pane.plane(), List.of()).stream()
                .filter(mark -> mark.point().kind() == ScanMarks.Kind.HEARD)
                .forEach(mark -> heardOff(pane, mark.point().pos())
                        .ifPresent(off -> nameOff(labels, mark, ScannerViewScreen.heardOffLabel(off), frame(pane))));
    }

    /** Whether {@code pane} has a place for the find or vault {@code point}; {@code own} is the scan's own view. */
    private boolean holdsFind(Pane pane, boolean own, ScanMarks.Point point) {
        return own
                || (point.kind() == ScanMarks.Kind.FIND
                        && !pane.plane().isUpright()
                        && offCut(pane.plane(), point.pos()) == 0);
    }

    /**
     * How far off a heard contact at {@code pos} lies from what {@code pane} shows, as words; empty where the view
     * holds it. Where the pane frames the scan, it is how far beside the scan's plane, as the plain view says it, even
     * with the cut moved.
     */
    private Optional<Component> heardOff(Pane pane, BlockPos pos) {
        MapPlane plane = pane.plane();
        Optional<Component> beside = scan().flatMap(slice -> ScannerHud.besideScan(slice, pos));
        if (frame(pane).isPresent()) {
            return beside;
        }
        int off = offCut(plane, pos);
        if (off != 0) {
            return Optional.of(plane.offset(off));
        }
        // From above at all depths nothing is off the cut, so it says how far beside the scan's plane it is.
        return plane.isUpright() ? Optional.empty() : beside;
    }

    /**
     * Writes how far off a mark lies beside it, else over or under it: past the crosshair's box, which a mark on the
     * pod's own column lies in. Never across the edge of the scan's {@code frame} or just over it, where it would read
     * as the frame's title.
     */
    private static void nameOff(
            MapLabels labels, FlatScanMarks.Drawn mark, Component off, Optional<ScreenRectangle> frame) {
        int width = labels.width(off);
        int middle = mark.box().left() + mark.box().width() / 2;
        int row = mark.box().top();
        int reach = ScannerLook.current().explored().crosshairBoxPixels() + 2 * CLEAR;
        List<ScreenPosition> spots = new ArrayList<>();
        for (int out : new int[] {reach, reach + LINE}) {
            spots.add(new ScreenPosition(middle + out, row));
            spots.add(new ScreenPosition(middle - out - width, row));
            spots.add(new ScreenPosition(middle - width / 2, row - out));
            spots.add(new ScreenPosition(middle - width / 2, row + out));
            spots.add(new ScreenPosition(middle + out, row - LINE));
            spots.add(new ScreenPosition(middle - out - width, row - LINE));
        }
        frame.ifPresent(edge -> {
            spots.add(new ScreenPosition(edge.right() + 2 * CLEAR, row));
            spots.add(new ScreenPosition(edge.left() - 2 * CLEAR - width, row));
        });
        int colour = ScanMarks.colour(mark.point().kind());
        for (ScreenPosition spot : spots) {
            ScreenRectangle box = new ScreenRectangle(spot.x() - 1, spot.y() - 1, width + 2, LETTERS + 2);
            if (frame.map(edge -> isOff(box, edge)).orElse(true) && labels.place(off, spot.x(), spot.y(), colour)) {
                return;
            }
        }
    }

    /** Whether {@code box} is well inside {@code frame}, or clear of it and of the row its name is on. */
    private static boolean isOff(ScreenRectangle box, ScreenRectangle frame) {
        boolean inside = box.left() > frame.left() + 1
                && box.right() < frame.right() - 1
                && box.top() > frame.top() + 1
                && box.bottom() < frame.bottom() - 1;
        return inside
                || !box.overlaps(new ScreenRectangle(
                        frame.left() - 1, frame.top() - LINE, frame.width() + 2, frame.height() + LINE + 1));
    }

    /**
     * The lines that name the nearest heard contact and fall, in the large view: under the scan of now, or else on the
     * rows inside its bottom edge. One that would hide lava, gas or a find at each is left out. The first of the lines
     * is the lower one.
     */
    private void liveLines(Pane pane, MapLabels labels, ScanMarks marks, List<ScreenRectangle> distances) {
        ScreenRectangle view = pane.area();
        // The part of the scan that is in view, so that a line stays by it however far the map is zoomed in.
        ScreenRectangle seen = scanExtent(pane).map(view::intersection).orElse(null);
        if (pane.plane() != large || seen == null) {
            return;
        }
        int below = Integer.MAX_VALUE;
        for (int i = 0; i < marks.lines().size(); i++) {
            ScanMarks.Line line = marks.lines().get(i);
            int width = labels.width(line.text());
            int room = Math.max(pane.left() + 1, pane.right() - width - 1);
            int first = Math.clamp(seen.left() + 1, pane.left() + 1, room);
            int last = Math.clamp(seen.right() - width, pane.left() + 1, room);
            List<Integer> rows = new ArrayList<>();
            rows.add(seen.bottom() + 2 * CLEAR + (marks.lines().size() - 1 - i) * LINE);
            for (int y = seen.bottom() - LINE; y >= seen.top(); y -= LINE) {
                rows.add(y);
            }
            int under = below;
            Optional<ScreenPosition> spot = rows.stream()
                    .filter(y -> y < under)
                    .flatMap(y -> Stream.of(new ScreenPosition(first, y), new ScreenPosition(last, y)))
                    .filter(at -> distances.stream().noneMatch(labels.boxOf(line.text(), at)::overlaps))
                    .filter(at -> labels.placeLine(line.text(), at.x(), at.y(), line.colour()))
                    .findFirst();
            below = spot.map(ScreenPosition::y).orElse(below);
        }
    }

    /** Where the distances kept from the last frame will be drawn again in {@code pane}, ticks and all. */
    private List<ScreenRectangle> keptDistances(Pane pane, ExploredPicture picture, MapLabels labels) {
        Kept before = kept.get(pane.plane());
        if (before == null
                || before.scene().drawing() != picture.drawings()
                || !before.scene().pane().equals(pane)
                || !before.scene().frame().equals(frame(pane))) {
            return List.of();
        }
        return before.placed().stream()
                .flatMap(distance -> Stream.concat(
                        Stream.of(labels.boxOf(distance.text(), distance.at())), distance.tick().stream()))
                .toList();
    }

    /** The mark the pointer reads, unless the cell under it is read instead ({@link FlatScanMarks#yields}). */
    private Optional<FlatScanMarks.Drawn> markOver(double mouseX, double mouseY) {
        Optional<Pane> pane = paneAt(mouseX, mouseY);
        if (pane.isEmpty()) {
            return Optional.empty();
        }
        MapPlane plane = pane.get().plane();
        if (is3d(pane.get())) {
            // What lies behind a mark is no cell of its own, so only the find that it is on reads in its place.
            return FlatScanMarks.at(drawnMarks.getOrDefault(plane, List.of()), mouseX, mouseY)
                    .filter(mark -> seen(mouseX, mouseY)
                            .filter(seen -> seen.pos().equals(mark.point().pos()))
                            .filter(seen -> FlatScanMarks.yields(mark, seen.cell(), true))
                            .isEmpty());
        }
        // From above at all depths the pointer reads the open space, not a cell of the cut.
        boolean cells = plane.isUpright() || !allDepths;
        return FlatScanMarks.at(drawnMarks.getOrDefault(plane, List.of()), mouseX, mouseY)
                .filter(mark -> !cells
                        || seen(mouseX, mouseY)
                                .filter(seen -> FlatScanMarks.yields(
                                        mark,
                                        seen.cell(),
                                        plane.across(seen.pos())
                                                        == plane.across(
                                                                mark.point().pos())
                                                && plane.down(seen.pos())
                                                        == plane.down(
                                                                mark.point().pos())))
                                .isEmpty());
    }

    /** What a mark reads as under the pointer. */
    private Component reads(FlatScanMarks.Drawn mark) {
        return mark.reads(
                scan().orElseThrow(),
                () -> line(mark.point().name(), mark.point().pos()));
    }

    /** Whether lines may not lie on {@code cell}: lava, gas or a find. */
    static boolean isWarning(Cell cell) {
        return switch (cell) {
            case Cell.Lava _, Cell.LavaNear _, Cell.Gas _, Cell.FindGlint _, Cell.Find _ -> true;
            case Cell.Air _, Cell.Rock _, Cell.Ore _ -> false;
        };
    }

    /** Where {@code pane} draws the block at {@code pos}, its depth aside. */
    private ScreenRectangle cellOf(Pane pane, BlockPos pos) {
        int across = pane.plane().across(pos);
        int down = pane.plane().down(pos);
        int left = screenX(pane, across);
        int top = screenY(pane, down);
        return new ScreenRectangle(
                left, top, Math.max(1, screenX(pane, across + 1) - left), Math.max(1, screenY(pane, down + 1) - top));
    }

    /** The frame round the scan of now in {@code pane}, where the scan lies in its cut. */
    private Optional<ScreenRectangle> frame(Pane pane) {
        MapPlane plane = pane.plane();
        return scan().filter(slice -> plane == MapPlane.along(slice.facing())
                        && ExploredPicture.inCut(plane.depth(slice.origin()), plane.depth(crosshair)))
                .map(slice -> {
                    ScanArea area = slice.area();
                    int middle = plane.across(slice.origin());
                    int left = screenX(pane, middle - area.halfWidth()) - 1;
                    int right = screenX(pane, middle + area.halfWidth() + 1) + 1;
                    int top = screenY(pane, plane.down(slice.origin()) - area.up()) - 1;
                    int bottom = screenY(pane, plane.down(slice.origin()) + area.down() + 1) + 1;
                    return new ScreenRectangle(left, top, right - left, bottom - top);
                });
    }

    /** What of the scan of now lies under {@code box}. */
    private MapLabels.Hidden hidden(Pane pane, ScreenRectangle box) {
        ScreenRectangle under = frame(pane).map(box::intersection).orElse(null);
        if (under == null || scale().blocks() > 1) {
            return MapLabels.Hidden.NOTHING;
        }
        ScanSlice slice = scan().orElseThrow();
        MapPlane plane = pane.plane();
        int step = slice.facing().getAxisDirection().getStep();
        MapLabels.Hidden most = MapLabels.Hidden.NOTHING;
        int first = (int) Math.floor(across(plane) + (under.left() - pane.middleX()) / perBlock());
        int last = (int) Math.floor(across(plane) + (under.right() - pane.middleX()) / perBlock());
        int top = (int) Math.floor(down(plane) + (under.top() - pane.middleY()) / perBlock());
        int bottom = (int) Math.floor(down(plane) + (under.bottom() - pane.middleY()) / perBlock());
        for (int across = first; across <= last; across++) {
            for (int down = top; down <= bottom; down++) {
                int ahead = step * (across - plane.across(slice.origin()));
                int up = plane.down(slice.origin()) - down;
                if (!slice.area().contains(ahead, up)) {
                    continue;
                }
                Cell cell = slice.cell(ahead, up);
                if (isWarning(cell)) {
                    return MapLabels.Hidden.WARNING;
                }
                if (cell instanceof Cell.Ore) {
                    most = MapLabels.Hidden.ORE;
                }
            }
        }
        return most;
    }

    /** The labels the large view wrote last. */
    // test-seam: the client test reads which distances are named at the zoom the map opens on
    public Collection<String> labels() {
        return written.values().stream().map(Written::text).toList();
    }

    /** Whether every distance the large view wrote has its own outline nearest. */
    // test-seam: the client test holds a distance to the line it is read with
    public boolean distancesReadRight() {
        Pane pane = panes().getFirst();
        ExploredPicture picture = picture(large);
        return written.entrySet().stream()
                .allMatch(entry -> picture.labels().stream()
                        .filter(label -> large.offset(label.distance())
                                .getString()
                                .equals(entry.getValue().text()))
                        .findFirst()
                        .map(label -> readsAs(
                                pane,
                                picture,
                                label,
                                new Spot(
                                        new ScreenPosition(
                                                entry.getKey().left() + 1,
                                                entry.getKey().top() + 1),
                                        ticks.stream()
                                                .filter(tick -> touches(tick, entry.getKey()))
                                                .findFirst()),
                                entry.getKey().width() - 2))
                        .orElse(true));
    }

    /** Whether {@code tick} begins or ends at {@code label}. */
    private static boolean touches(ScreenRectangle tick, ScreenRectangle label) {
        return tick.overlaps(
                new ScreenRectangle(label.left() - 1, label.top() - 1, label.width() + 2, label.height() + 2));
    }

    /** Whether a label of the large view lies on the block at ({@code pos}). */
    // test-seam: the client test holds the labels off a find
    public boolean isLabelled(BlockPos pos) {
        return written.keySet().stream().anyMatch(onScreen(pos)::overlaps);
    }

    /** Where the large view draws the block at {@code pos}. */
    // test-seam: the client test holds the ticks off an ore
    public ScreenRectangle onScreen(BlockPos pos) {
        Pane pane = panes().getFirst();
        if (is3d(pane)) {
            ScreenPosition at = iconAt(pane, pos);
            return new ScreenRectangle(at.x(), at.y(), 1, 1);
        }
        return cellOf(pane, pos);
    }

    /**
     * The name of the scan's frame in the frame's own colour: over its top edge at the left, or as near that as the
     * view shows of the frame, along the edge from a mark that is in the way. It is written before any other label
     * and left out only when the frame is out of view.
     */
    private static void nameFrame(Pane pane, ScreenRectangle frame, MapLabels labels, ScannerLook look) {
        if (frame.right() <= pane.left()
                || frame.left() >= pane.right()
                || frame.bottom() <= pane.top()
                || frame.top() >= pane.bottom()) {
            return;
        }
        Component name = Component.translatable("screen.deepcharter.explored.scan");
        int width = labels.width(name);
        int over = frame.top() + 1 - LETTERS - 2 * CLEAR;
        int top = over > pane.top() ? over : Math.max(frame.top(), pane.top()) + 2 * CLEAR;
        int first = Math.clamp(frame.left() + 1, pane.left() + 1, pane.right() - width - 1);
        int last = Math.clamp(frame.right() - width / 2, first, Math.max(first, pane.right() - width - 1));
        int left = IntStream.rangeClosed(first, last)
                .filter(x -> labels.isFree(name, x, top))
                .findFirst()
                .orElse(first);
        labels.write(
                name, left, top, ARGB.opaque(look.explored().scanColor())); // colour-ok: a theme colour, made solid
    }

    /** The part of the screen the large view draws its map in. */
    // test-seam: the client test holds the marks to it
    public ScreenRectangle mapArea() {
        return panes().getFirst().area();
    }

    /** The scan's frame in the large view. */
    // test-seam: the client test holds the labels to the frame
    public Optional<ScreenRectangle> scanFrame() {
        return frame(panes().getFirst());
    }

    /** Where each label of the large view is. */
    // test-seam: as scanFrame
    public Map<ScreenRectangle, Written> placed() {
        return Map.copyOf(written);
    }

    // test-seam: as scanFrame
    public List<ScreenRectangle> ticks() {
        return ticks;
    }

    /** How far {@code pos} lies off what {@code plane} shows, or 0 when it is in it. */
    private int offCut(MapPlane plane, BlockPos pos) {
        int depth = plane.depth(pos);
        int cut = plane.depth(crosshair);
        return ExploredPicture.inCut(depth, cut) || (plane == MapPlane.ABOVE && allDepths) ? 0 : depth - cut;
    }

    /** The label of a pod that is not in the level or cut that the large view shows. */
    // test-seam: the client test reads what the hollow mark says
    public Optional<Component> podAway() {
        return pod().map(pod -> offCut(large, pod.blockPosition()))
                .filter(off -> off != 0)
                .map(off -> podAway(large, off));
    }

    private static Component podAway(MapPlane plane, int off) {
        return Component.translatable("screen.deepcharter.explored.pod_away", plane.offset(off));
    }

    /** The pod's name in 3D with its depth, of all names the first to find its place. */
    private void podName(Pane pane, MapLabels labels, ScannerLook look, PodEntity pod) {
        ScreenRectangle mark = podAt(pane, pod);
        if (!pane.contains(mark.left(), mark.top())) {
            return;
        }
        Component name = Component.translatable(
                "screen.deepcharter.explored.pod_depth",
                depth(pod.blockPosition().getY()));
        int beside = look.explored().crosshairBoxPixels() + 2 * CLEAR;
        int row = mark.top() + mark.height() / 2 - LETTERS / 2;
        for (int y : new int[] {row, row + LINE, row - LINE}) {
            if (labels.place(name, mark.right() + beside, y, look.podColor())
                    || labels.place(name, mark.left() - beside - labels.width(name), y, look.podColor())) {
                return;
            }
        }
    }

    /** The pod: solid where the view shows the place it is in, hollow with the way to it where it is elsewhere. */
    private void podMark(GuiGraphicsExtractor graphics, Pane pane, MapLabels labels, ScannerLook look) {
        if (pod().isEmpty()) {
            return;
        }
        ScreenRectangle mark = podAt(pane, pod().get());
        if (is3d(pane)) {
            // Between tunnels of nearly its own colour: it has a dark edge and its name.
            graphics.outline(mark.left() - 1, mark.top() - 1, mark.width() + 2, mark.height() + 2, look.frameColor());
            graphics.fill(mark.left(), mark.top(), mark.right(), mark.bottom(), look.podColor());
            return;
        }
        int off = offCut(pane.plane(), pod().get().blockPosition());
        if (off == 0) {
            graphics.fill(mark.left(), mark.top(), mark.right(), mark.bottom(), look.podColor());
            return;
        }
        int colour = look.explored().podAwayColor();
        graphics.outline(mark.left(), mark.top(), mark.width(), mark.height(), colour);
        boolean inView = mark.right() > pane.left()
                && mark.left() < pane.right()
                && mark.bottom() > pane.top()
                && mark.top() < pane.bottom();
        if (inView) {
            Component away = podAway(pane.plane(), off);
            int box = look.explored().crosshairBoxPixels();
            int top = mark.top() + mark.height() / 2 - LETTERS / 2;
            int right = mark.right() + box + CLEAR;
            int left = mark.left() - box - CLEAR - labels.width(away);
            if (!labels.place(away, right, top)
                    && !labels.place(away, left, top)
                    && !labels.place(away, right, top + LINE)
                    && !labels.place(away, right, top - LINE)) {
                labels.force(away, right, top + LINE);
            }
        }
    }

    private ScreenRectangle podAt(Pane pane, PodEntity pod) {
        int half = scale().blocks() > 1 && !is3d(pane) ? 1 : 2;
        ScreenPosition at = iconAt(pane, pod.blockPosition());
        return new ScreenRectangle(at.x() - half, at.y() - half, 2 * half + 1, 2 * half + 1);
    }

    /** The block a waypoint is on in the level shown; empty where it cannot be told. */
    private static Optional<BlockPos> placeOf(WaypointRow row) {
        return row.target().map(target -> BlockPos.containing(target.at()));
    }

    /** The waypoints that are not hidden, which every view shows; the one the list has first is drawn last, on top. */
    private List<WaypointRow> waypoints() {
        return ClientWaypoints.rows(minecraft).stream()
                .filter(row -> row.shown() && row.target().isPresent())
                .toList()
                .reversed();
    }

    /** Where {@code place} is seen in the 3D view in {@code pane}, or empty when it is behind the eye. */
    private Optional<ScreenPosition> seenAt(Pane pane, Vec3 place) {
        return xray.camera(middle3d())
                .seen(place, pane.height())
                .map(at -> new ScreenPosition(
                        (int) Math.floor(pane.middleX() + at.x), (int) Math.floor(pane.middleY() + at.y)));
    }

    /** The middle of the icon of a waypoint at {@code pos}, or {@link #UNSEEN}. */
    private ScreenPosition iconAt(Pane pane, BlockPos pos) {
        if (is3d(pane)) {
            return seenAt(pane, Vec3.atCenterOf(pos)).orElse(UNSEEN);
        }
        return new ScreenPosition(
                screenX(pane, pane.plane().across(pos) + 0.5),
                screenY(pane, pane.plane().down(pos) + 0.5));
    }

    /** The waypoint whose icon is under the pointer, the one on top first. */
    private Optional<WaypointRow> waypointAt(double mouseX, double mouseY) {
        return waypoints().reversed().stream()
                .filter(row -> placeOf(row)
                        .filter(pos -> isOnIcon(pos, mouseX, mouseY))
                        .isPresent())
                .findFirst();
    }

    private Optional<CrewPlacesPayload.Place> mateAt(double mouseX, double mouseY) {
        return mates().reversed().stream()
                .filter(mate -> isOnIcon(placeOf(mate), mouseX, mouseY))
                .findFirst();
    }

    private boolean isOnIcon(BlockPos pos, double mouseX, double mouseY) {
        return paneAt(mouseX, mouseY)
                .map(pane -> iconBox(iconAt(pane, pos)))
                .filter(box ->
                        mouseX >= box.left() && mouseX < box.right() && mouseY >= box.top() && mouseY < box.bottom())
                .isPresent();
    }

    /**
     * The player's waypoints (#2289): an icon on each one's place, and in the large view its name. One that is not in
     * the level or cut shown is hollow and dimmer and says how far off it is, as the pod is. A name with no room is cut
     * short and then left out: the line under the map has it.
     */
    private void waypoints(GuiGraphicsExtractor graphics, Pane pane, MapLabels labels, ScannerLook look) {
        for (WaypointRow row : waypoints()) {
            BlockPos pos = placeOf(row).orElseThrow();
            mark(graphics, pane, labels, look, new Mark(row.name().getString(), pos, row.shape(), row.colour(), false));
        }
    }

    /** The Great Listener's lair (#929), once one of the player's charter has stood in it, as the waypoints are. */
    private void lair(GuiGraphicsExtractor graphics, Pane pane, MapLabels labels, ScannerLook look) {
        GreatListenerSigns.Signs signs =
                minecraft.player == null ? GreatListenerSigns.Signs.NONE : GreatListenerSigns.of(minecraft.player);
        signs.lair().filter(at -> at.dimension().equals(level().dimension())).ifPresent(at -> {
            String name = Component.translatable(
                            signs.silent()
                                    ? "creature.deepcharter.great_listener_map_silent"
                                    : "creature.deepcharter.great_listener_map")
                    .getString();
            mark(
                    graphics,
                    pane,
                    labels,
                    look,
                    new Mark(name, at.pos(), LAIR, look.explored().crewColor(), false));
        });
    }

    /** The player's crewmates in play, as the waypoints are. */
    private void crewmates(GuiGraphicsExtractor graphics, Pane pane, MapLabels labels, ScannerLook look) {
        for (CrewPlacesPayload.Place mate : mates()) {
            mark(
                    graphics,
                    pane,
                    labels,
                    look,
                    new Mark(
                            mate.name(),
                            placeOf(mate),
                            CREWMATE,
                            look.explored().crewColor(),
                            true));
        }
    }

    private List<CrewPlacesPayload.Place> mates() {
        return features.crew() ? ClientCrew.places() : List.of();
    }

    private static BlockPos placeOf(CrewPlacesPayload.Place mate) {
        return new BlockPos(mate.x(), Depth.of(level(), 0) - mate.depth(), mate.z());
    }

    /**
     * Something with a name and a place that every view shows.
     *
     * @param digs whether it is somebody who digs: their tunnel most often runs to one side, so their name goes over or
     *     under them first
     */
    private record Mark(String name, BlockPos pos, PlaceMarker.Shape shape, int colour, boolean digs) {}

    private void mark(GuiGraphicsExtractor graphics, Pane pane, MapLabels labels, ScannerLook look, Mark mark) {
        ScreenPosition at = iconAt(pane, mark.pos());
        if (!pane.contains(at.x(), at.y())) {
            return;
        }
        // The 3D view has no cut: all of it is in it.
        int off = is3d(pane) ? 0 : offCut(pane.plane(), mark.pos());
        PlaceMarker.icon(
                graphics,
                off == 0 ? mark.shape() : PlaceMarker.hollow(mark.shape()),
                at.x(),
                at.y(),
                ICON_HALF,
                off == 0 ? mark.colour() : PlaceMarker.faded(mark.colour(), OFF_CUT_ALPHA),
                look.rulerLabelBackColor());
        if (pane.plane() == large) {
            nameMark(pane, labels, mark, at, off);
        }
    }

    /** What an icon at {@code at} covers, its line included. */
    private static ScreenRectangle iconBox(ScreenPosition at) {
        return new ScreenRectangle(
                at.x() - ICON_HALF - 1, at.y() - ICON_HALF - 1, 2 * ICON_HALF + 3, 2 * ICON_HALF + 3);
    }

    /** Writes a mark's name beside it: whole, else cut short, and where it is off the cut at last with no distance. */
    private void nameMark(Pane pane, MapLabels labels, Mark mark, ScreenPosition at, int off) {
        String cut = CrtText.cut(font, mark.name(), SHORT_NAME);
        List<Component> names = off == 0
                ? List.of(Component.literal(mark.name()), Component.literal(cut))
                : List.of(away(pane, mark.name(), off), away(pane, cut, off), Component.literal(cut));
        for (Component text : names) {
            int beside = ICON_HALF + 1 + 2 * CLEAR;
            int width = labels.width(text);
            int row = at.y() - LETTERS / 2;
            // By the view's edge it is moved in as far as it must be.
            int over = Math.clamp(
                    at.x() - width / 2, pane.left() + 1, Math.max(pane.left() + 1, pane.right() - width - 1));
            List<ScreenPosition> sides =
                    List.of(new ScreenPosition(at.x() + beside, row), new ScreenPosition(at.x() - beside - width, row));
            List<ScreenPosition> ends = List.of(
                    new ScreenPosition(over, at.y() - beside - LETTERS), new ScreenPosition(over, at.y() + beside));
            if (Stream.of(mark.digs() ? ends : sides, mark.digs() ? sides : ends)
                    .flatMap(List::stream)
                    .anyMatch(spot -> labels.place(text, spot.x(), spot.y(), mark.colour()))) {
                return;
            }
        }
    }

    private static Component away(Pane pane, String name, int off) {
        return Component.translatable(
                "screen.deepcharter.explored.waypoint_away", name, pane.plane().offset(off));
    }

    /** The waypoint's place that a right click at the pointer means: what the line under the map names there. */
    private Optional<BlockPos> markedAt(double mouseX, double mouseY) {
        Optional<CrewPlacesPayload.Place> mate = mateAt(mouseX, mouseY);
        if (mate.isPresent()) {
            return mate.map(ExploredViewScreen::placeOf);
        }
        // A mark's place, where it has one: an arrow past the scan and a side not known have none.
        Optional<FlatScanMarks.Drawn> marked = markOver(mouseX, mouseY);
        if (marked.isPresent()) {
            return marked.map(FlatScanMarks.Drawn::point)
                    .filter(point -> !point.pastScan() && !point.sideUnknown())
                    .map(ScanMarks.Point::pos);
        }
        Optional<Pane> pane = paneAt(mouseX, mouseY);
        Optional<BlockPos> at = blockAt(mouseX, mouseY);
        return pane.filter(this::isFromAbove).isPresent()
                ? at.map(pos -> ClientExplored.highestSpace(pos).orElse(pos))
                : crewsOutline(mouseX, mouseY).or(() -> at);
    }

    /** Opens the screen of the waypoint under the pointer, or for a new one there. */
    private void mark(double mouseX, double mouseY) {
        Optional<WaypointRow> on = waypointAt(mouseX, mouseY);
        if (on.isPresent()) {
            on.get()
                    .edit()
                    .ifPresentOrElse(
                            edit -> edit.accept(this), () -> ClientWaypoints.openList(minecraft, Optional.of(this)));
            return;
        }
        Optional<BlockPos> at = markedAt(mouseX, mouseY);
        if (at.isEmpty() && paneAt(mouseX, mouseY).filter(this::is3d).isPresent()) {
            tipTicks = TIP_TICKS;
        }
        at.filter(pos -> !level().isOutsideBuildHeight(pos))
                .ifPresent(pos -> ClientWaypoints.addAt(minecraft, pos, this));
    }

    /** Keeps the labels off the crosshair's box, off its marks at the edges, off the pod and off every icon. */
    private void keepMarksClear(Pane pane, MapLabels labels, ScannerLook look) {
        keepIconsClear(pane, labels);
        if (features.fromAbove()) {
            labels.keepClear(crosshairBox(pane, look));
            crosshairMarks(pane, look).forEach(labels::keepClear);
        }
    }

    /** Keeps the labels off the pod and off every icon: before any is written, as the icons are drawn after some. */
    private void keepIconsClear(Pane pane, MapLabels labels) {
        Stream.concat(
                        waypoints().stream().flatMap(row -> placeOf(row).stream()),
                        mates().stream().map(ExploredViewScreen::placeOf))
                .forEach(pos -> labels.keepClear(iconBox(iconAt(pane, pos))));
        pod().ifPresent(pod -> labels.keepClear(podAt(pane, pod)));
    }

    /** From above, an arrowhead at each shaft that goes on over (up) or under (down) the crosshair's level. */
    private static void shafts(
            GuiGraphicsExtractor graphics, Pane pane, ExploredPicture picture, MapLabels labels, ScannerLook look) {
        for (ExploredPicture.Shaft shaft : picture.shafts()) {
            int x = pane.left() + shaft.x() / guiScale();
            int y = pane.top() + shaft.y() / guiScale();
            if (shaft.up()) {
                arrow(graphics, x, y - ARROW, 1, look);
            }
            if (shaft.down()) {
                arrow(graphics, x, y + ARROW, -1, look);
            }
            labels.keepClear(new ScreenRectangle(x - 3, y - ARROW, 7, 2 * ARROW + 1));
        }
    }

    /** An arrowhead three pixels high, its point at ({@code x}, {@code y}) and its base {@code way} from there. */
    private static void arrow(GuiGraphicsExtractor graphics, int x, int y, int way, ScannerLook look) {
        for (int row = 0; row < 3; row++) {
            int at = y + way * row;
            graphics.fill(x - row - 1, at, x + row + 2, at + 1, look.rulerLabelBackColor());
            graphics.fill(x - row, at, x + row + 1, at + 1, look.rulerLabelColor());
        }
    }

    /** From above: which way is north, and on the large view at all depths what the colours say. */
    private void compass(GuiGraphicsExtractor graphics, Pane pane, MapLabels labels, ScannerLook look) {
        labels.place(
                Component.translatable("screen.deepcharter.explored.north"),
                pane.left() + 2 * CLEAR,
                pane.top() + 2 * CLEAR);
        int highest = ClientExplored.highestSpace();
        int lowest = ClientExplored.lowestSpace();
        if (pane.plane() != large || !allDepths || highest < lowest) {
            return;
        }
        int left = pane.left() + 2 * CLEAR;
        int bottom = pane.bottom() - 3 * CLEAR;
        for (int row = 0; row < KEY_HEIGHT; row++) {
            int y = bottom - KEY_HEIGHT + row;
            int colour = ExploredPicture.depthColour(look.explored(), (float) row / (KEY_HEIGHT - 1));
            graphics.fill(left, y, left + KEY_WIDTH, y + 1, colour);
        }
        labels.keepClear(new ScreenRectangle(left, bottom - KEY_HEIGHT, KEY_WIDTH, KEY_HEIGHT));
        int text = left + KEY_WIDTH + 2 * CLEAR;
        labels.place(depth(highest), text, bottom - KEY_HEIGHT);
        labels.place(depth(lowest), text, bottom - LETTERS);
    }

    private static Component depth(int y) {
        return Component.translatable("screen.deepcharter.explored.depth", Altimeter.readingNumber(level(), y));
    }

    /**
     * A line at the top of each zone the player has been in, and those zones by the row of the line. A deeper zone has
     * none: the map says nothing of what is unexplored.
     */
    private Map<Integer, Zone> zoneLines(GuiGraphicsExtractor graphics, Pane pane, ScannerLook look) {
        Map<Integer, Zone> tops = new TreeMap<>();
        Optional<Zone> before = Optional.empty();
        for (int row : rows(pane)) {
            int at = -1 - row;
            Optional<Zone> zone = level().isOutsideBuildHeight(at) || at < ClientExplored.lowest()
                    ? Optional.empty()
                    : Zones.of(level(), at);
            if (zone.isPresent() && !zone.equals(before)) {
                int py = Math.max(pane.top(), screenY(pane, row));
                graphics.fill(pane.left(), py, pane.right(), py + 1, look.outOfRangeLineColor());
                tops.put(py, zone.get());
            }
            before = zone;
        }
        return tops;
    }

    /**
     * Each zone's name under its line: at the right edge, or beside the ruler when the right is taken. A small view has
     * no room beside its shaft and shows the lines alone.
     */
    private void zoneNames(Pane pane, Map<Integer, Zone> tops, MapLabels labels, ScannerLook look) {
        int next = Integer.MAX_VALUE;
        for (int py : tops.keySet().stream().sorted(Comparator.reverseOrder()).toList()) {
            // Zoomed far out a zone is lower than its name, which would lie on the next one.
            if (py + 2 * CLEAR + LETTERS < next) {
                name(pane, Objects.requireNonNull(tops.get(py), "a key of the map"), py, labels, look);
            }
            next = py;
        }
    }

    private void name(Pane pane, Zone zone, int top, MapLabels labels, ScannerLook look) {
        Component name = Component.translatable(zone.id().toLanguageKey("biome"));
        int right = pane.right() - labels.width(name) - look.explored().crosshairPixels() - 2 * CLEAR;
        boolean fits = pane.plane() == large || right > pane.middleX();
        if (fits && !labels.place(name, right, top + 2 * CLEAR)) {
            labels.place(name, pane.left() + RULER_WIDTH, top + 2 * CLEAR);
        }
    }

    /**
     * The crosshair: a mark in each margin and an open box round the place. No line crosses the map, as the place is
     * most often the pod's own shaft, which a line down it would hide.
     */
    private void crosshair(GuiGraphicsExtractor graphics, Pane pane, ScannerLook look) {
        int colour = look.explored().crosshairColor();
        for (ScreenRectangle mark : crosshairMarks(pane, look)) {
            graphics.fill(mark.left(), mark.top(), mark.right(), mark.bottom(), colour);
        }
        ScreenRectangle box = crosshairBox(pane, look);
        graphics.outline(box.left(), box.top(), box.width(), box.height(), colour);
    }

    private ScreenRectangle crosshairBox(Pane pane, ScannerLook look) {
        int box = look.explored().crosshairBoxPixels();
        ScreenPosition at = iconAt(pane, crosshair);
        return new ScreenRectangle(at.x() - box, at.y() - box, 2 * box + 1, 2 * box + 1);
    }

    /** The crosshair's marks in from the four edges of {@code pane}. */
    private List<ScreenRectangle> crosshairMarks(Pane pane, ScannerLook look) {
        int cx = screenX(pane, pane.plane().across(crosshair) + 0.5);
        int cy = screenY(pane, pane.plane().down(crosshair) + 0.5);
        int reach = look.explored().crosshairPixels();
        return List.of(
                new ScreenRectangle(cx, pane.top(), 1, reach),
                new ScreenRectangle(cx, pane.bottom() - reach, 1, reach),
                new ScreenRectangle(pane.left(), cy, reach, 1),
                new ScreenRectangle(pane.right() - reach, cy, reach, 1));
    }

    /**
     * The outlines' distances, the nearest outline's first: beside the outline or at its ends, or past the scan's frame
     * with a tick to the outline, and never by another outline. An outline that finds no place, or whose distance is
     * written already, keeps the others off its side, where they would be read as its own. Answers the ticks.
     */
    private List<ScreenRectangle> distances(
            GuiGraphicsExtractor graphics, Pane pane, ExploredPicture picture, MapLabels labels, ScannerLook look) {
        if (scale().blocks() > 1) {
            // A tunnel is under a pixel wide: a label would name nothing that can be made out.
            return List.of();
        }
        Scene scene = new Scene(picture.drawings(), pane, frame(pane), labels.taken());
        Kept before = kept.get(pane.plane());
        // The distances keep their places under what moves, and are not drawn while it is there.
        List<Placed> placed = labels.givingWay(() -> {
            if (before != null && before.scene().equals(scene)) {
                before.placed().forEach(distance -> labels.write(distance.text(), distance.at()));
                return before.placed();
            }
            List<Placed> found = place(pane, picture, labels, scene.frame());
            kept.put(pane.plane(), new Kept(scene, found));
            return found;
        });
        List<ScreenRectangle> pieces = placed.stream()
                .filter(distance -> !labels.isUnderMoving(distance.text(), distance.at()))
                .flatMap(distance -> distance.tick().stream())
                .filter(piece -> !labels.isUnderMoving(piece))
                .toList();
        for (ScreenRectangle piece : pieces) {
            graphics.fill(piece.left(), piece.top(), piece.right(), piece.bottom(), look.rulerLabelColor());
        }
        return pieces;
    }

    /** Finds each distance its place and writes it there. */
    private List<Placed> place(Pane pane, ExploredPicture picture, MapLabels labels, Optional<ScreenRectangle> frame) {
        List<Placed> placed = new ArrayList<>();
        Set<Integer> named = new HashSet<>();
        for (Label label : picture.labels()) {
            Component text = pane.plane().offset(label.distance());
            int width = labels.width(text);
            List<Spot> spots = spots(pane, label, width, frame);
            if (named.contains(label.distance())) {
                labels.reserve(text, spots.getFirst().at());
                continue;
            }
            List<Spot> own = spots.stream()
                    .filter(spot -> readsAs(pane, picture, label, spot, width)
                            && spot.tick().map(labels::isFree).orElseGet(() -> isOffEdge(spot, width, frame)))
                    .toList();
            Optional<ScreenPosition> found =
                    labels.place(text, own.stream().map(Spot::at).toList(), frame);
            if (found.isEmpty()) {
                labels.reserve(text, spots.getFirst().at());
                continue;
            }
            named.add(label.distance());
            Optional<ScreenRectangle> tick = own.stream()
                    .filter(spot -> spot.at().equals(found.get()))
                    .findFirst()
                    .flatMap(Spot::tick);
            tick.ifPresent(labels::keepClear);
            placed.add(new Placed(
                    text, found.get(), tick.map(whole -> pieces(pane, whole)).orElse(List.of())));
        }
        return placed;
    }

    /** Whether a distance at {@code spot} is well inside {@code frame} or well out of it, so it is no title of it. */
    private static boolean isOffEdge(Spot spot, int width, Optional<ScreenRectangle> frame) {
        ScreenRectangle near = new ScreenRectangle(
                spot.at().x() - 1 - NEAR_LABEL,
                spot.at().y() - 1 - NEAR_LABEL,
                width + 2 + 2 * NEAR_LABEL,
                LETTERS + 2 + 2 * NEAR_LABEL);
        ScreenRectangle box = new ScreenRectangle(spot.at().x() - 1, spot.at().y() - 1, width + 2, LETTERS + 2);
        return frame.map(edge -> !edge.overlaps(near)
                        || (box.left() > edge.left()
                                && box.right() < edge.right()
                                && box.top() > edge.top()
                                && box.bottom() < edge.bottom()))
                .orElse(true);
    }

    /** The pixels of a line from a distance to its outline that hide nothing of the scan but plain rock and space. */
    private List<ScreenRectangle> pieces(Pane pane, ScreenRectangle tick) {
        List<ScreenRectangle> pieces = new ArrayList<>();
        for (int x = tick.left(); x < tick.right(); x++) {
            for (int y = tick.top(); y < tick.bottom(); y++) {
                ScreenRectangle pixel = new ScreenRectangle(x, y, 1, 1);
                if (hidden(pane, pixel) == MapLabels.Hidden.NOTHING) {
                    pieces.add(pixel);
                }
            }
        }
        return pieces;
    }

    /** A place for a distance: at its outline, or past the scan's frame with a tick from there to the outline. */
    private record Spot(ScreenPosition at, Optional<ScreenRectangle> tick) {
        static Spot beside(int x, int y) {
            return new Spot(new ScreenPosition(x, y), Optional.empty());
        }

        static Spot ticked(int x, int y, ScreenRectangle tick) {
            return new Spot(new ScreenPosition(x, y), Optional.of(tick));
        }
    }

    /**
     * Adds the places past {@code edge}, the scan's frame, for the distance of an outline at {@code line} inside it.
     */
    private static void pastFrame(List<Spot> spots, ScreenRectangle line, int width, ScreenRectangle edge) {
        int gap = 2 * CLEAR;
        int middle = (line.left() + line.right()) / 2;
        int over = edge.top() - gap - LETTERS;
        for (int slide = 0; slide <= width / 2; slide += SLIDE) {
            for (int x : new int[] {middle - width / 2 - slide, middle - width / 2 + slide}) {
                if (line.top() - edge.top() <= NEAR_FRAME) {
                    for (int y : new int[] {over, over - LINE}) {
                        int from = y + LETTERS + 1;
                        spots.add(Spot.ticked(x, y, new ScreenRectangle(middle, from, 1, line.top() - from)));
                    }
                }
                if (edge.bottom() - line.bottom() <= NEAR_FRAME) {
                    int y = edge.bottom() + gap;
                    spots.add(Spot.ticked(x, y, new ScreenRectangle(middle, line.bottom(), 1, y - 1 - line.bottom())));
                }
            }
        }
        // From the middle row outward, so the tick does not run along the frame's own edge.
        int half = line.height() / 2 - 1;
        for (int step = 0; step <= 2 * Math.max(0, half / SLIDE); step++) {
            int y = line.top() + line.height() / 2 + (step % 2 == 0 ? 1 : -1) * ((step + 1) / 2) * SLIDE;
            if (line.left() - edge.left() <= NEAR_FRAME) {
                int x = edge.left() - gap - width;
                int from = x + width + 1;
                spots.add(Spot.ticked(x, y - LETTERS / 2, new ScreenRectangle(from, y, line.left() - from, 1)));
            }
            if (edge.right() - line.right() <= NEAR_FRAME) {
                int x = edge.right() + gap;
                spots.add(
                        Spot.ticked(x, y - LETTERS / 2, new ScreenRectangle(line.right(), y, x - 1 - line.right(), 1)));
            }
        }
    }

    /** Whether a distance at {@code spot} would be read as {@code label}'s: no other outline is near it. */
    private static boolean readsAs(Pane pane, ExploredPicture picture, Label label, Spot spot, int width) {
        if (spot.tick().isPresent()) {
            // The tick says whose it is, so it need only lie on no other outline.
            return picture.hasNoOther(around(pane, spot, width, CLEAR), label.number())
                    && picture.hasNoOther(inPicture(pane, spot.tick().get()), label.number());
        }
        return picture.hasNoOther(around(pane, spot, width, APART), label.number())
                && picture.has(around(pane, spot, width, NEAR_LABEL), label.number());
    }

    /** The picture's pixels {@code margin} GUI pixels round a distance at {@code spot}. */
    private static ScreenRectangle around(Pane pane, Spot spot, int width, int margin) {
        return inPicture(
                pane,
                new ScreenRectangle(
                        spot.at().x() - margin, spot.at().y() - margin, width + 2 * margin, LETTERS + 2 * margin));
    }

    /** {@code box} in the picture's pixels. */
    private static ScreenRectangle inPicture(Pane pane, ScreenRectangle box) {
        int gui = guiScale();
        return new ScreenRectangle(
                (box.left() - pane.left()) * gui,
                (box.top() - pane.top()) * gui,
                box.width() * gui,
                box.height() * gui);
    }

    /** Where a distance {@code width} wide may be written, the best first. */
    private static List<Spot> spots(Pane pane, Label label, int width, Optional<ScreenRectangle> frame) {
        int gui = guiScale();
        int left = pane.left() + label.box().left() / gui;
        int right = pane.left() + label.box().right() / gui;
        int top = pane.top() + label.box().top() / gui;
        int bottom = pane.top() + label.box().bottom() / gui;
        int gap = 2 * CLEAR;
        int row = pane.top() + label.y() / gui - LETTERS / 2;
        List<Spot> spots = new ArrayList<>();
        spots.add(Spot.beside(pane.left() + label.x() / gui + gap, row));
        for (int shift : ROW_SHIFTS) {
            int at = row + shift * LINE;
            if (at >= top - LINE && at <= bottom + LINE / 2) {
                spots.add(Spot.beside(right + gap, at));
                spots.add(Spot.beside(left - gap - width, at));
            }
        }
        // Under or over the outline: at its middle, by one of its ends there, or a quarter along it. The crosshair
        // may be at the middle of an outline that is wider than the view.
        int line = (left + right) / 2;
        int quarter = (right - left) / 4;
        for (int x :
                new int[] {line - width / 2, line - width, line, line - quarter - width / 2, line + quarter - width / 2
                }) {
            spots.add(Spot.beside(x, bottom + gap));
            spots.add(Spot.beside(x, top - gap - LETTERS));
        }
        frame.filter(edge ->
                        edge.left() <= left && edge.right() >= right && edge.top() <= top && edge.bottom() >= bottom)
                .ifPresent(edge ->
                        pastFrame(spots, new ScreenRectangle(left, top, right - left, bottom - top), width, edge));
        Spot first = spots.getFirst();
        spots.removeIf(spot -> spot.at().x() <= pane.left() + RULER_WIDTH);
        return spots.isEmpty() ? List.of(first) : spots;
    }

    /** Depths down the left edge, as the altimeter counts them. */
    private void ruler(GuiGraphicsExtractor graphics, Pane pane, MapLabels labels, ScannerLook look) {
        double perBlock = perBlock();
        int step = RULER_STEPS[RULER_STEPS.length - 1];
        for (int i = RULER_STEPS.length - 1; i >= 0 && RULER_STEPS[i] * perBlock >= RULER_GAP; i--) {
            step = RULER_STEPS[i];
        }
        for (int row : rows(pane)) {
            int at = -1 - row;
            if (!level().isOutsideBuildHeight(at) && Math.floorMod(Depth.of(level(), at), step) == 0) {
                int py = screenY(pane, row + 0.5);
                graphics.fill(pane.left(), py, pane.left() + 4, py + 1, look.rulerTickColor());
                labels.place(
                        Component.literal(Altimeter.readingNumber(level(), at)), pane.left() + 8, py - LETTERS / 2);
            }
        }
    }

    /** GUI pixels a block, now. */
    private double perBlock() {
        return scale().pixelsABlock() / guiScale();
    }

    /** The rows of an upright view that {@code pane} shows. */
    private int[] rows(Pane pane) {
        double middle = down(pane.plane());
        double half = pane.height() / 2.0 / perBlock();
        return IntStream.rangeClosed((int) Math.floor(middle - half), (int) Math.ceil(middle + half))
                .toArray();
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

    /**
     * The block under the GUI point, all three of its coordinates: the third is the crosshair's, or in 3D that of what
     * is seen there, which may be nothing.
     */
    public Optional<BlockPos> blockAt(double mouseX, double mouseY) {
        Optional<Pane> in = paneAt(mouseX, mouseY).filter(this::is3d);
        if (in.isPresent()) {
            Pane pane = in.get();
            return xray.at(middle3d(), mouseX - pane.middleX(), mouseY - pane.middleY(), pane.height());
        }
        double perBlock = perBlock();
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
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        saysRefused = false;
        tipTicks = 0;
        pressed = Optional.of(new Vec2((float) event.x(), (float) event.y()));
        dragsLarge = paneAt(event.x(), event.y())
                .filter(pane -> pane.plane() == large)
                .isPresent();
        return true;
    }

    /**
     * A press that is let go where it was made moves the crosshair there; a small view so clicked becomes the large
     * one. With the right button it marks the place, as map mods do.
     */
    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean clicked = pressed.isPresent();
        pressed = Optional.empty();
        if (clicked && event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            mark(event.x(), event.y());
            return true;
        }
        if (!clicked || !features.fromAbove()) {
            return true;
        }
        Optional<MapPlane> on = paneAt(event.x(), event.y()).map(Pane::plane);
        clickedAt(event.x(), event.y()).ifPresent(this::cutAt);
        on.filter(plane -> plane != large).ifPresent(plane -> {
            enlarge(plane.ordinal() + 1);
            moveTo(crosshair);
        });
        return true;
    }

    /** Where a click puts the crosshair: in 3D the place of the mark under the pointer, which the line below names. */
    private Optional<BlockPos> clickedAt(double mouseX, double mouseY) {
        if (paneAt(mouseX, mouseY).filter(this::is3d).isEmpty()) {
            return blockAt(mouseX, mouseY);
        }
        Optional<WaypointRow> waypoint = waypointAt(mouseX, mouseY);
        return waypoint.isPresent() ? waypoint.flatMap(ExploredViewScreen::placeOf) : markedAt(mouseX, mouseY);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        pressed = pressed.filter(
                at -> Math.abs(at.x - event.x()) <= CLICK_SLACK && Math.abs(at.y - event.y()) <= CLICK_SLACK);
        if (dragsLarge && is3d(panes().getFirst())) {
            if (event.button() != InputConstants.MOUSE_BUTTON_RIGHT) {
                look(xray.panned(middle3d(), dragX, dragY, panes().getFirst().height()));
            } else if (pressed.isEmpty()) {
                xray.turn(dragX, dragY);
            }
            return true;
        }
        if (dragsLarge) {
            double perBlock = perBlock();
            lookAt(across(large) - dragX / perBlock, down(large) - dragY / perBlock);
        }
        return true;
    }

    private void look(Vec3 at) {
        look(at.x, at.y, at.z);
    }

    /** Puts the middle of the large view at the place ({@code across}, {@code down}) of its plane. */
    private void lookAt(double across, double down) {
        switch (large) {
            case WEST_EAST -> look(across, -down, z);
            case NORTH_SOUTH -> look(x, -down, across);
            case ABOVE -> look(across, y, down);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        saysRefused = false;
        int steps = (int) Math.signum(scrollY != 0 ? scrollY : scrollX);
        Pane first = panes().getFirst();
        if (is3d(first) && (first.contains(mouseX, mouseY) || !minecraft.hasShiftDown())) {
            boolean over = first.contains(mouseX, mouseY);
            look(xray.zoomed(
                    middle3d(),
                    steps,
                    over ? mouseX - first.middleX() : 0,
                    over ? mouseY - first.middleY() : 0,
                    first.height()));
            return true;
        }
        if (minecraft.hasShiftDown() && features.fromAbove()) {
            MapPlane plane = paneAt(mouseX, mouseY).map(Pane::plane).orElse(large);
            cutAt(plane.pos(plane.across(crosshair), plane.down(crosshair), plane.depth(crosshair) + steps));
            return true;
        }
        Pane pane = panes().getFirst();
        double fromMiddleX = pane.contains(mouseX, mouseY) ? mouseX - pane.middleX() : 0;
        double fromMiddleY = pane.contains(mouseX, mouseY) ? mouseY - pane.middleY() : 0;
        double before = guiScale() / scale().pixelsABlock();
        zoomTo(scale + steps);
        // The block under the pointer stays under it.
        double less = before - guiScale() / scale().pixelsABlock();
        lookAt(across(large) + fromMiddleX * less, down(large) + fromMiddleY * less);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        saysRefused = false;
        if (ScannerViewKeys.OPEN.matches(event)) {
            onClose();
            return true;
        }
        if (!features.fromAbove() && FROM_ABOVE_KEYS.contains(event.key())) {
            return true;
        }
        if (event.key() == InputConstants.KEY_X && tools().contains(Tool.VIEW)) {
            use(Tool.VIEW);
            return true;
        }
        if (event.key() == InputConstants.KEY_O && tools().contains(Tool.ORE)) {
            use(Tool.ORE);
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
            case ScannerViewScreen.CENTRE_KEY -> toPod();
            default -> {
                return super.keyPressed(event);
            }
        }
        return true;
    }

    /** Moves the crosshair to the height {@code to}, in the world, and the flat view with it: the 3D view stays. */
    private void level(int to) {
        cutAt(crosshair.atY(Math.clamp(to, level().getMinY(), level().getMaxY())));
        if (!is3d(panes().getFirst())) {
            y = crosshair.getY() + 0.5;
        }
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
        ClientExplored.show(pod.level().dimension());
        if (in3d && xray.isRefused()) {
            show3d(true);
        }
        tipTicks = Math.max(0, tipTicks - 1);
        if (!features.fromAbove()) {
            // Map memory alone: one side view, which turns with the pod and is cut where the pod is.
            large = MapPlane.along(pod.getDirection());
            crosshair = pod.blockPosition();
        }
    }

    @Override
    public void removed() {
        ClientPlayNetworking.send(new ExploredViewPayload(false));
        ClientCrew.forget();
        pictures.values().forEach(ExploredPicture::release);
        xray.close();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
