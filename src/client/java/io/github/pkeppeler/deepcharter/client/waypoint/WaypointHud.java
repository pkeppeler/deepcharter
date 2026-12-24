package io.github.pkeppeler.deepcharter.client.waypoint;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.SeatedHotbar;
import io.github.pkeppeler.deepcharter.client.pod.SonarMarkView;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.theme.MarkerLook;
import io.github.pkeppeler.deepcharter.client.theme.WaypointLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.PlaceColumn;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.client.ui.WaypointRow;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The player's waypoints in the world (#2289), their own wreck's among them (#2262), on foot and in any seat. Each is
 * an icon on its true place, seen through rock, that shows while it is in view, and a column from the player's depth to
 * it ({@link PlaceColumn}). One is followed: it never fades, and while it is out of view it is a line under the
 * objective line, in that line's words and arrow. There is no pointer at the screen's edge.
 *
 * <p>So that many do not fill the screen, far ones fade, only the followed one, the one looked at and a few near ones
 * have their names, and those that would lie on each other show as one that says how many more there are.
 */
public final class WaypointHud {
    private static final Identifier UNDER_ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "waypoints_under");
    private static final Identifier LINE_ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "waypoint_line");
    private static final Identifier MARKERS_ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "waypoints");

    /** Nearer than this across, in blocks, there is no way to turn: the place is under or over the player. */
    private static final int THERE = 3;

    private static final int OPAQUE = 255;

    /** The end of a column has its cap while the piece at it starts within this many GUI pixels of it. */
    private static final int CAP_REACH = 2;

    /** The most GUI pixels between an icon and its name. */
    private static final int LABEL_REACH = 30;

    private static final HudKeepClear.Source LINE_SOURCE = WaypointHud::keepClear;

    /** A waypoint's column, in the pieces that show. */
    private record Column(Entry entry, List<PlaceColumn.Line> lines) {}

    /** All that is drawn of the waypoints on a GUI of one size. */
    private record Frame(
            int width, int height, List<Marker> markers, List<Column> columns, Optional<ObjectiveHud.Placed> line) {}

    /**
     * What was laid out for the frame being drawn, for each of its parts and for the popups that ask where the line is.
     * Empty from the end of a tick until the next frame.
     */
    private static Optional<Frame> drawn = Optional.empty();

    private WaypointHud() {}

    static void init() {
        // keep-clear-ok: the columns and bare icons lie under the HUD, and leave out every part of it and the crosshair
        // hud-top-ok: they stand on their places in the world, and a camera notch hides no more of them than of those
        HudElementRegistry.addFirst(UNDER_ID, WaypointHud::extractUnder);
        // hud-top-ok: the line and the icons place themselves by the keep-clear rects, the margin's strip among them
        HudElementRegistry.addLast(LINE_ID, WaypointHud::extractLine);
        HudKeepClear.register(LINE_SOURCE);
        // Like the objective line, it places itself by the transmission panel and the sidebar, which do not ask it.
        HudKeepClear.yields(LINE_SOURCE);
        // keep-clear-ok: the icons move with the view, so a popup that stepped round them would jump; they step round
        // the HUD
        HudElementRegistry.addLast(MARKERS_ID, WaypointHud::extractMarkers);
        ClientTickEvents.END_CLIENT_TICK.register(client -> drawn = Optional.empty());
    }

    /** A waypoint that is to be drawn. */
    private record Entry(PlaceMarker.Target target, boolean followed) {
        double blocks() {
            return Math.hypot(target.across(), target.rise());
        }
    }

    /**
     * What is drawn of a waypoint.
     *
     * @param target the waypoint
     * @param followed whether it is the followed one
     * @param under whether it is an icon alone, which is drawn under every other part of the HUD
     * @param placed its icon and label
     */
    public record Marker(PlaceMarker.Target target, boolean followed, boolean under, PlaceMarker.Placed placed) {}

    /**
     * Every waypoint while any is to be drawn, the followed one first: the one check over the icons, the columns and
     * the line. Nothing is while a screen is open or the HUD is hidden.
     */
    private static List<Entry> entries(Minecraft client) {
        if (client.player == null || client.gui.screen() != null || client.gui.hud.isHidden()) {
            return List.of();
        }
        List<Entry> entries = new ArrayList<>();
        for (WaypointRow row : ClientWaypoints.rows(client)) {
            if (row.shown()) {
                row.target().ifPresent(target -> entries.add(new Entry(target, row.followed())));
            }
        }
        entries.sort(Comparator.comparing(Entry::followed).reversed());
        return entries;
    }

    private static Optional<Entry> followed(Minecraft client) {
        return entries(client).stream().filter(Entry::followed).findFirst();
    }

    /** A place on the screen that an icon goes on: a waypoint's own, or the near end of its column. */
    private record Anchor(
            Entry entry, PlaceMarker.Target at, HudKeepClear.Rect icon, SonarMarkView.Spot spot, double fromMiddle) {
        /** Whether the two shapes would lie on each other, their wedges and brackets left out. */
        boolean covers(Anchor other) {
            int size = MarkerLook.current().iconPixels();
            return Math.abs(spot.x() - other.spot.x()) < size && Math.abs(spot.y() - other.spot.y()) < size;
        }

        boolean onPlace() {
            return at.equals(entry.target());
        }
    }

    private static Optional<Anchor> anchor(
            Entry entry, PlaceMarker.Target at, Camera camera, int guiWidth, int guiHeight) {
        SonarMarkView.Spot spot = PlaceMarker.project(camera, at, guiWidth, guiHeight);
        return spot.onScreen()
                ? Optional.of(new Anchor(
                        entry,
                        at,
                        PlaceMarker.iconAt(spot, at, entry.followed(), guiWidth, guiHeight),
                        spot,
                        Math.hypot(spot.x() - guiWidth / 2.0, spot.y() - guiHeight / 2.0)))
                : Optional.empty();
    }

    /**
     * Where {@code entry} is in view: on its place, else at the near end of its column. The followed one has the line
     * for that, so it is only ever on its place.
     */
    private static Optional<Anchor> anchor(Entry entry, Camera camera, int guiWidth, int guiHeight) {
        PlaceMarker.Target target = entry.target();
        Optional<Anchor> place = anchor(entry, target, camera, guiWidth, guiHeight);
        if (place.isPresent() || entry.followed() || columnAlpha(entry) == 0) {
            return place;
        }
        return anchor(entry, columnEnd(target), camera, guiWidth, guiHeight);
    }

    /** The near end of {@code target}'s column, as a place of its own. */
    private static PlaceMarker.Target columnEnd(PlaceMarker.Target target) {
        return new PlaceMarker.Target(
                target.name(),
                target.colour(),
                MarkShapes.COLUMN_END,
                PlaceColumn.end(target),
                target.across(),
                target.rise());
    }

    /**
     * Lays out all of it for a GUI {@code guiWidth} x {@code guiHeight} as the camera stands. What the waypoints are
     * and where the HUD's parts are is asked once, as the second takes the most.
     */
    private static Frame layOut(Minecraft client, int guiWidth, int guiHeight) {
        List<Entry> entries = entries(client);
        if (entries.isEmpty()) {
            return new Frame(guiWidth, guiHeight, List.of(), List.of(), Optional.empty());
        }
        List<HudKeepClear.Rect> gauges = PlaceMarker.gauges(client, guiWidth, guiHeight, LINE_SOURCE);
        List<Marker> markers = markers(client, entries, gauges, guiWidth, guiHeight);
        Optional<ObjectiveHud.Placed> line = markers.stream().anyMatch(Marker::followed)
                ? Optional.empty()
                : entries.stream()
                        .filter(Entry::followed)
                        .findFirst()
                        .flatMap(entry -> line(client, entry.target(), guiWidth, guiHeight));
        // A column is not drawn behind the crosshair, a part of the HUD or a name: most are letters alone.
        List<HudKeepClear.Rect> holes = new ArrayList<>(gauges);
        line.ifPresent(placed -> holes.add(placed.box()));
        // It steps aside for the line, so it is not among the gauges.
        SeatedHotbar.drawnName(client, guiWidth, guiHeight).ifPresent(holes::add);
        markers.forEach(marker -> marker.placed().label().ifPresent(holes::add));
        List<Column> columns = entries.stream()
                .filter(entry -> columnAlpha(entry) > 0)
                .map(entry -> new Column(
                        entry,
                        PlaceColumn.lines(
                                client.gameRenderer.mainCamera(), entry.target(), guiWidth, guiHeight, holes)))
                .filter(column -> !column.lines().isEmpty())
                .toList();
        return new Frame(guiWidth, guiHeight, markers, columns, line);
    }

    /** What shows of the waypoints on a GUI {@code guiWidth} x {@code guiHeight} now, the followed one first. */
    // test-seam: the client test reads the icons at sizes the window does not have
    public static List<Marker> markers(Minecraft client, int guiWidth, int guiHeight) {
        return layOut(client, guiWidth, guiHeight).markers();
    }

    private static List<Marker> markers(
            Minecraft client, List<Entry> entries, List<HudKeepClear.Rect> gauges, int guiWidth, int guiHeight) {
        Camera camera = client.gameRenderer.mainCamera();
        List<Anchor> anchors = new ArrayList<>();
        for (Entry entry : entries) {
            anchor(entry, camera, guiWidth, guiHeight).ifPresent(anchors::add);
        }
        if (anchors.isEmpty()) {
            return List.of();
        }
        WaypointLook look = WaypointLook.current();
        Optional<Anchor> lookedAt = anchors.stream()
                .filter(anchor -> !anchor.entry().followed() && anchor.fromMiddle() <= look.lookPixels())
                .min(Comparator.comparingDouble(Anchor::fromMiddle));
        // The end of a column is drawn with it, and has a name only while the player looks at it.
        anchors.removeIf(
                anchor -> !anchor.onPlace() && lookedAt.filter(anchor::equals).isEmpty());
        anchors.sort(Comparator.comparing((Anchor anchor) -> !anchor.entry().followed())
                .thenComparing(anchor -> lookedAt.filter(anchor::equals).isEmpty())
                .thenComparingDouble(anchor -> anchor.entry().blocks()));
        // One that would lie on another is counted there: the first of them is the followed, looked at or nearest one.
        List<Anchor> leaders = new ArrayList<>();
        Map<Anchor, Integer> more = new HashMap<>();
        for (Anchor anchor : anchors) {
            leaders.stream()
                    .filter(leader -> leader.onPlace() && anchor.onPlace() && leader.covers(anchor))
                    .findFirst()
                    .ifPresentOrElse(leader -> more.merge(leader, 1, Integer::sum), () -> leaders.add(anchor));
        }
        List<HudKeepClear.Rect> avoid = PlaceMarker.avoid(gauges, guiWidth, guiHeight);
        List<HudKeepClear.Rect> icons = leaders.stream().map(Anchor::icon).toList();
        List<Marker> markers = new ArrayList<>();
        int labels = 0;
        for (Anchor leader : leaders) {
            Entry entry = leader.entry();
            boolean chosen = entry.followed() || lookedAt.filter(leader::equals).isPresent();
            boolean near = entry.blocks() <= look.labelBlocks()
                    && labels < look.mostLabels()
                    && avoid.stream().noneMatch(leader.icon()::overlaps);
            int alpha = entry.followed() ? OPAQUE : MarkerLook.current().alpha(entry.blocks());
            if (!chosen && !near) {
                // An icon alone lies under the rest of the HUD, so vanilla's hotbar and its lines may be over it.
                if (gauges.stream().noneMatch(leader.icon()::overlaps)) {
                    PlaceMarker.place(
                                    client.font,
                                    camera,
                                    leader.at(),
                                    entry.followed(),
                                    guiWidth,
                                    guiHeight,
                                    gauges,
                                    List.of(),
                                    alpha)
                            .ifPresent(
                                    placed -> markers.add(new Marker(entry.target(), entry.followed(), true, placed)));
                }
                continue;
            }
            // A name goes over no other icon where it has a place by its own. Ringed by icons it goes over one, as a
            // name far from its icon says nothing.
            List<HudKeepClear.Rect> clearOf = new ArrayList<>(avoid);
            icons.stream().filter(icon -> !icon.overlaps(leader.icon())).forEach(clearOf::add);
            List<Component> lines = List.of(
                    named(entry, more.getOrDefault(leader, 0)), entry.target().distance());
            Optional<PlaceMarker.Placed> placed = PlaceMarker.place(
                            client.font,
                            camera,
                            leader.at(),
                            entry.followed(),
                            guiWidth,
                            guiHeight,
                            clearOf,
                            lines,
                            alpha)
                    .filter(WaypointHud::isNamedBeside)
                    .or(() -> PlaceMarker.place(
                                    client.font,
                                    camera,
                                    leader.at(),
                                    entry.followed(),
                                    guiWidth,
                                    guiHeight,
                                    avoid,
                                    lines,
                                    alpha)
                            .filter(WaypointHud::isNamedBeside))
                    // In a corner beside the hotbar there is no room for it at all.
                    .or(() -> PlaceMarker.place(
                            client.font,
                            camera,
                            leader.at(),
                            entry.followed(),
                            guiWidth,
                            guiHeight,
                            avoid,
                            List.of(),
                            alpha));
            if (placed.isEmpty()) {
                continue;
            }
            if (!chosen) {
                labels++;
            }
            avoid.add(placed.get().icon());
            placed.get().label().ifPresent(avoid::add);
            markers.add(new Marker(entry.target(), entry.followed(), false, placed.get()));
        }
        return markers;
    }

    /** Whether the label is near enough to its icon that the two read as one. */
    private static boolean isNamedBeside(PlaceMarker.Placed placed) {
        return placed.label()
                .filter(label -> label.grow(LABEL_REACH).overlaps(placed.icon()))
                .isPresent();
    }

    private static Component named(Entry entry, int more) {
        Component name = entry.target().name();
        return more == 0 ? name : Component.translatable("hud.deepcharter.marker.more", name, more);
    }

    /** The followed waypoint's icon as it draws now; empty while the line shows instead. */
    // test-seam: the client test reads where the followed one is drawn
    public static Optional<PlaceMarker.Placed> followedMarker(Minecraft client, int guiWidth, int guiHeight) {
        return markers(client, guiWidth, guiHeight).stream()
                .filter(Marker::followed)
                .map(Marker::placed)
                .findFirst();
    }

    private static int columnAlpha(Entry entry) {
        if (entry.target().level()) {
            return 0;
        }
        WaypointLook look = WaypointLook.current();
        return entry.followed()
                ? look.columnAlpha()
                : look.columnAlpha(entry.target().across());
    }

    /** What shows of each waypoint's column now, by the waypoint. */
    // test-seam: the client test reads the columns, which reach the screen only as pixels
    public static Map<PlaceMarker.Target, List<PlaceColumn.Line>> columns(
            Minecraft client, int guiWidth, int guiHeight) {
        Map<PlaceMarker.Target, List<PlaceColumn.Line>> columns = new HashMap<>();
        layOut(client, guiWidth, guiHeight)
                .columns()
                .forEach(column -> columns.put(column.entry().target(), column.lines()));
        return columns;
    }

    /** The words of the followed waypoint, whether or not its line shows now. */
    // test-seam: the client test reads the words, which reach the screen only as glyphs
    public static Optional<Component> lineWords(Minecraft client) {
        LocalPlayer player = client.player;
        return player == null ? Optional.empty() : followed(client).map(found -> words(player, found.target()));
    }

    /** The followed waypoint's words, ending with the list's key: "← 30 m Your wrecked Mole, 80 m down [M]". */
    // test-seam: the client test reads the arrow, which reaches the screen only as a glyph
    public static Component words(LocalPlayer player, PlaceMarker.Target target) {
        Component words = whereabouts(player, target);
        return ScannerViewKeys.OPEN.isUnbound()
                ? words
                : Component.translatable(
                        "hud.deepcharter.marker.line.key", words, ScannerViewKeys.OPEN.getTranslatedKeyMessage());
    }

    private static Component whereabouts(LocalPlayer player, PlaceMarker.Target target) {
        Component name = target.level()
                ? target.name()
                : Component.translatable(
                        target.rise() > 0 ? "hud.deepcharter.marker.line.up" : "hud.deepcharter.marker.line.down",
                        target.name(),
                        Math.abs(target.rise()));
        if (target.across() < THERE) {
            if (target.level()) {
                return name;
            }
            return Component.translatable(
                    "hud.deepcharter.marker.line",
                    Component.translatable(
                            target.rise() > 0 ? "hud.deepcharter.marker.above" : "hud.deepcharter.marker.below"),
                    name);
        }
        return Component.translatable(
                "hud.deepcharter.marker.line",
                ObjectiveHud.arrow(
                        player, target.at().x() - player.getX(), target.at().z() - player.getZ(), target.across()),
                name);
    }

    /**
     * The followed waypoint's line on a GUI {@code guiWidth} x {@code guiHeight}, directly under the objective line
     * while there is one; empty while its icon shows, while the objective line itself draws an arrow to the same place,
     * or when nothing has room.
     */
    // test-seam: the client test reads the line at sizes the window does not have
    public static Optional<ObjectiveHud.Placed> line(Minecraft client, int guiWidth, int guiHeight) {
        return layOut(client, guiWidth, guiHeight).line();
    }

    private static Optional<ObjectiveHud.Placed> line(
            Minecraft client, PlaceMarker.Target target, int guiWidth, int guiHeight) {
        LocalPlayer player = client.player;
        if (player == null) {
            return Optional.empty();
        }
        // One arrow to one place: the objective line's words say what to do there, so they stand.
        Optional<ObjectiveHud.Placed> objective = ObjectiveHud.place(client, guiWidth, guiHeight);
        BlockPos place = BlockPos.containing(target.at());
        if (objective.isPresent()
                && ObjectiveHud.arrowTarget(player).filter(place::equals).isPresent()) {
            return Optional.empty();
        }
        List<HudKeepClear.Rect> avoid = HudKeepClear.rectsToPlaceBy(LINE_SOURCE, client, guiWidth, guiHeight);
        objective.ifPresent(found -> avoid.add(found.box()));
        int under = objective
                .map(found -> found.box().bottom() + 1)
                .orElse(HudLook.current().objectiveMargin());
        Component words = words(player, target);
        return ObjectiveHud.layOut(client.font, "waypoint line", words, avoid, under, under, guiWidth, guiHeight);
    }

    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        drawn.filter(frame -> frame.width() == guiWidth && frame.height() == guiHeight)
                .orElseGet(() -> layOut(client, guiWidth, guiHeight))
                .line()
                .ifPresent(line -> into.add(line.box()));
    }

    /** Draws what lies under every other part of the HUD: the columns, and the icons that have no name. */
    private static void extractUnder(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        drawn = Optional.empty();
        Frame frame = layOut(client, graphics.guiWidth(), graphics.guiHeight());
        drawn = Optional.of(frame);
        WaypointLook look = WaypointLook.current();
        Camera camera = client.gameRenderer.mainCamera();
        for (Column column : frame.columns()) {
            int alpha = columnAlpha(column.entry());
            PlaceMarker.Target target = column.entry().target();
            int colour = PlaceMarker.faded(target.colour(), alpha);
            int edge = PlaceMarker.faded(look.columnEdgeColor(), alpha);
            column.lines().forEach(line -> PlaceColumn.draw(graphics, line, colour, edge));
            // The cap, where the end itself shows: it is cut out with the piece it stands on.
            SonarMarkView.Spot end = PlaceMarker.project(camera, columnEnd(target), frame.width(), frame.height());
            PlaceColumn.Line first = column.lines().getFirst();
            if (end.onScreen() && Math.hypot(end.x() - first.x0(), end.y() - first.y0()) <= CAP_REACH) {
                int half = MarkerLook.current().iconPixels() / 2 - 1;
                PlaceMarker.icon(graphics, MarkShapes.COLUMN_END, end.x(), end.y(), half, colour, edge);
            }
        }
        for (Marker marker : frame.markers().reversed()) {
            if (marker.under()) {
                PlaceMarker.draw(graphics, client.font, marker.placed());
            }
        }
    }

    private static void extractMarkers(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        // The first is the most wanted, so it is drawn last, over the rest.
        for (Marker marker : drawn.map(Frame::markers).orElse(List.of()).reversed()) {
            if (!marker.under()) {
                PlaceMarker.draw(graphics, client.font, marker.placed());
            }
        }
    }

    private static void extractLine(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        drawn.flatMap(Frame::line).ifPresent(line -> ObjectiveHud.draw(graphics, client.font, line));
    }
}
