package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.hangar.WreckMarkerHud;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.PlaceColumn;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.client.waypoint.ClientWaypoints;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointHud;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointHud.Marker;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.VanillaHudRows;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene.Place;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Show;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for the player's own waypoints in the world (#2289): the icon on the true place, the column between
 * the player's depth and it, who has a name, several at one spot, the line of the followed one, and that nothing of
 * them covers the crosshair, a gauge or each other, on foot and in each pod, at the window's own GUI and the smallest.
 */
public class WaypointHudClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(WaypointHudClientTest.class);
    private static final int COST_ROUNDS = 300;
    private static final int NARROW_WIDTH = 320;
    private static final int NARROW_HEIGHT = 240;
    /** The most GUI pixels between an icon and its name, so the two read as one thing. */
    private static final int LABEL_REACH = 30;

    private static final float SOUTH = 0f;
    private static final float NORTH = 180f;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(context, "the world", client -> client.player != null && client.level != null);
            BlockPos ground = WreckMarkerScene.platform(context, singleplayer);
            theColumnIsBetweenThePlayersDepthAndThePlace(context, singleplayer, ground);
            onlyTheFollowedOneHasALine(context, singleplayer, ground);
            severalAtOneSpotAreOne(context, singleplayer, ground);
            manyCoverNothing(context, singleplayer, ground);
            aNewWreckTakesTheLine(context, singleplayer, ground);
        }
    }

    private static void look(ClientGameTestContext context, float yaw, float pitch) {
        context.runOnClient(client -> {
            // A quest popup takes the line's room at the smallest GUI while it shows.
            client.gui.toastManager().clear();
            ClientSession.player(client).setYRot(yaw);
            ClientSession.player(client).setXRot(pitch);
        });
        context.waitTicks(3); // tick-wait: the camera turns
    }

    private static int[] gui(Minecraft client) {
        return new int[] {
            client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()
        };
    }

    private static List<int[]> sizes(Minecraft client) {
        return List.of(gui(client), new int[] {NARROW_WIDTH, NARROW_HEIGHT});
    }

    private static Optional<Marker> marker(Minecraft client, String name) {
        int[] size = gui(client);
        return WaypointHud.markers(client, size[0], size[1]).stream()
                .filter(marker -> marker.target().name().getString().equals(name))
                .findFirst();
    }

    private static Optional<List<PlaceColumn.Line>> column(Minecraft client, String name) {
        int[] size = gui(client);
        return WaypointHud.columns(client, size[0], size[1]).entrySet().stream()
                .filter(entry -> entry.getKey().name().getString().equals(name))
                .map(Map.Entry::getValue)
                .findFirst();
    }

    private static double length(List<PlaceColumn.Line> lines) {
        return lines.stream()
                .mapToDouble(line -> Math.hypot(line.x1() - line.x0(), line.y1() - line.y0()))
                .sum();
    }

    private static void theColumnIsBetweenThePlayersDepthAndThePlace(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        WaypointScene.give(
                context,
                singleplayer,
                List.of(
                        new Place("Shallow", WaypointMark.RING, ground.offset(-12, -6, 40)),
                        new Place("Deep", WaypointMark.SQUARE, ground.offset(12, -18, 40)),
                        new Place("Level", WaypointMark.PLUS, ground.offset(0, 0, 40)),
                        new Place("Above", WaypointMark.BARS, ground.offset(-22, 14, 40)),
                        new Place("Far across", WaypointMark.FRAME, ground.offset(30, -60, 300)),
                        new Place("Behind", WaypointMark.CIRCLE, ground.offset(0, -10, -40))));
        look(context, SOUTH, 10f);
        context.runOnClient(client -> {
            int middle = gui(client)[1] / 2;
            for (String name : List.of("Shallow", "Deep", "Level", "Above", "Far across")) {
                require(marker(client, name).isPresent(), name + " is in view, so its icon is drawn");
            }
            require(marker(client, "Behind").isEmpty(), "nothing at the screen's edge points at one behind");
            require(column(client, "Behind").isEmpty(), "one behind has no column in view");
            require(column(client, "Level").isEmpty(), "a place level with the player has no column");
            require(
                    column(client, "Far across").isEmpty(),
                    "one far across that is not followed has faded to its icon");
            List<PlaceColumn.Line> shallow = column(client, "Shallow").orElseThrow();
            List<PlaceColumn.Line> deep = column(client, "Deep").orElseThrow();
            require(
                    length(deep) > 2 * length(shallow),
                    "the deeper, the longer: " + length(deep) + " and " + length(shallow));
            double top = deep.getFirst().y0();
            require(
                    Math.abs(top - shallow.getFirst().y0()) < 3 && top < middle,
                    "both columns start at the player's own depth, near the horizon: " + top);
            HudKeepClear.Rect icon =
                    marker(client, "Deep").orElseThrow().placed().icon();
            PlaceColumn.Line last = deep.getLast();
            require(
                    icon.grow(1).overlaps(new HudKeepClear.Rect("end", (int) last.x1(), (int) last.y1(), 1, 1)),
                    "the column ends at the icon " + icon + ", it ends at " + last);
            List<PlaceColumn.Line> above = column(client, "Above").orElseThrow();
            require(above.getLast().y1() < above.getFirst().y0(), "the column to one above goes up: " + above);
        });
        // Each is named while the player looks at it, and only then: they are too far off to be named otherwise.
        float toDeep = (float) -Math.toDegrees(Math.atan2(12, 40));
        look(context, toDeep, 20f);
        context.runOnClient(client -> {
            Marker deep = marker(client, "Deep").orElseThrow();
            require(
                    deep.placed().lines().stream()
                            .map(Component::getString)
                            .toList()
                            .equals(List.of("Deep", "42 m across, 18 m down")),
                    "the one looked at says its name and where it is: "
                            + deep.placed().lines());
            require(
                    deep.placed().target().equals(deep.target())
                            && !deep.placed().tracked(),
                    "beside the crosshair it keeps its own shape, by which it is told from the others");
            require(
                    marker(client, "Shallow")
                            .map(found -> found.placed().lines().isEmpty())
                            .orElse(true),
                    "another does not");
        });
        context.takeScreenshot("waypoint-looked-at");
        // Level with it now, with no column left. In creative the player hovers where they are put.
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = WreckMarkerScene.player(server);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        });
        WreckMarkerScene.face(context, singleplayer, ground.above(14), SOUTH, 0f);
        context.waitTicks(5); // tick-wait: the camera follows
        context.runOnClient(
                client -> require(column(client, "Above").isEmpty(), "at its own depth the column is gone"));
        WreckMarkerScene.face(context, singleplayer, ground, SOUTH, 0f);
        context.waitTicks(5); // tick-wait: the teleport's own facing arrives before the next look
    }

    private static void onlyTheFollowedOneHasALine(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        look(context, NORTH, 0f);
        context.runOnClient(client -> require(
                WaypointHud.line(client, NARROW_WIDTH, NARROW_HEIGHT).isEmpty(),
                "none is followed, so there is no line"));
        BlockPos level = ground.offset(0, 0, 40);
        WaypointScene.follow(context, singleplayer, 3);
        requireWords(context, "↓ 40 m Level");
        WreckMarkerScene.objectiveAt(context, singleplayer, "Meet there", level);
        context.runOnClient(client -> sizes(client)
                .forEach(size -> require(
                        WaypointHud.line(client, size[0], size[1]).isEmpty(),
                        "the objective line has the arrow to it already")));
        WreckMarkerScene.objectiveAt(context, singleplayer, "Meet elsewhere", level.east(20));
        requireWords(context, "↓ 40 m Level");
        WaypointScene.follow(context, singleplayer, 5);
        requireWords(context, "↓ 301 m Far across, 60 m down");
        look(context, SOUTH, 10f);
        context.runOnClient(client -> {
            for (int[] size : sizes(client)) {
                require(
                        WaypointHud.line(client, size[0], size[1]).isEmpty(),
                        "in view, its icon takes the line's place");
            }
            Marker far = marker(client, "Far across").orElseThrow();
            require(far.followed() && far.placed().alpha() == 255, "the followed one does not fade");
            require(far.placed().tracked(), "and has its brackets");
            require(!far.placed().lines().isEmpty(), "and has its name");
            require(column(client, "Far across").isPresent(), "and its column");
        });
        ClientChecks.withHudHidden(
                context,
                () -> context.runOnClient(client -> sizes(client)
                        .forEach(size -> require(
                                WaypointHud.markers(client, size[0], size[1]).isEmpty()
                                        && WaypointHud.columns(client, size[0], size[1])
                                                .isEmpty()
                                        && WaypointHud.line(client, size[0], size[1])
                                                .isEmpty(),
                                "a hidden HUD has none of them"))));
        WaypointScene.ask(context, singleplayer, new Show(5, false));
        context.runOnClient(client -> require(
                marker(client, "Far across").isEmpty()
                        && column(client, "Far across").isEmpty(),
                "a hidden one has no icon and no column"));
        look(context, NORTH, 0f);
        context.runOnClient(client ->
                require(WaypointHud.line(client, NARROW_WIDTH, NARROW_HEIGHT).isEmpty(), "and is followed no longer"));
    }

    private static void requireWords(ClientGameTestContext context, String start) {
        context.runOnClient(client -> {
            for (int[] size : sizes(client)) {
                ObjectiveHud.Placed line = WaypointHud.line(client, size[0], size[1])
                        .orElseThrow(() -> new AssertionError("no line for " + start + " at " + size[0] + "x" + size[1]
                                + ", looking " + ClientSession.player(client).getYRot() + ", icons "
                                + WaypointHud.markers(client, size[0], size[1])
                                + ", the HUD has " + HudKeepClear.rects(client, size[0], size[1])));
                ObjectiveHud.place(client, size[0], size[1])
                        .ifPresent(objective -> require(
                                line.box().y() >= objective.box().bottom(), line + " is under " + objective.box()));
                requireClear(line.box(), gauges(client, size), "the line");
            }
            // The words, read off the target the line is for.
            String words = WaypointHud.lineWords(client).orElseThrow().getString();
            require(words.equals(start + " [M]"), "the line says " + start + ", got " + words);
        });
    }

    private static void severalAtOneSpotAreOne(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        BlockPos spot = ground.offset(4, 0, 16);
        WaypointScene.give(
                context,
                singleplayer,
                List.of(
                        new Place("Camp", WaypointMark.CIRCLE, spot),
                        new Place("Crate", WaypointMark.PLUS, spot),
                        new Place("Lamp", WaypointMark.BARS, spot)));
        look(context, SOUTH, 10f);
        requireOne(context, "Camp +2");
        WaypointScene.follow(context, singleplayer, 3);
        requireOne(context, "Lamp +2");
    }

    private static void requireOne(ClientGameTestContext context, String named) {
        context.runOnClient(client -> {
            int[] size = gui(client);
            List<Marker> markers = WaypointHud.markers(client, size[0], size[1]);
            require(
                    markers.size() == 1
                            && markers.getFirst()
                                    .placed()
                                    .lines()
                                    .getFirst()
                                    .getString()
                                    .equals(named),
                    "one icon that says " + named + ", got "
                            + markers.stream()
                                    .map(marker -> marker.placed().lines())
                                    .toList());
        });
    }

    /** As many as there can be, from every side, on foot and in each pod: nothing covers anything it must not. */
    private static void manyCoverNothing(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        List<Place> places = new ArrayList<>();
        WaypointMark[] marks = WaypointMark.values();
        for (int i = 0; i < 32; i++) {
            double way = Math.toRadians(i * 53);
            int across = 6 + i * 9;
            places.add(new Place(
                    "A long name for a dig " + i,
                    marks[i % marks.length],
                    ground.offset((int) (Math.sin(way) * across), (i * 7 % 11 - 7) * across / 12, (int)
                            (Math.cos(way) * across))));
        }
        WaypointScene.give(context, singleplayer, places);
        WaypointScene.follow(context, singleplayer, 9);
        lookAllRound(context, "on foot");
        context.takeScreenshot("waypoints-many");
        for (EntityType<? extends PodEntity> type :
                List.of(PodRegistry.POD, PodRegistry.PROSPECTOR, PodRegistry.BADGER)) {
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = WreckMarkerScene.player(server);
                PodEntity pod = TestEntities.create(type, player.level());
                pod.setPos(ground.getX() + 0.5, ground.getY(), ground.getZ() + 0.5);
                player.level().addFreshEntity(pod); // arrived-ok: the player stands there already
                player.startRiding(pod);
            });
            ClientWait.until(
                    context, "the cockpit", client -> CockpitHud.seated(client).isPresent());
            String where = "in a " + EntityType.getKey(type).getPath();
            lookAllRound(context, where);
            logCost(context, where);
            context.takeScreenshot("waypoints-many-" + EntityType.getKey(type).getPath());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = WreckMarkerScene.player(server);
                PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
                player.stopRiding();
                pod.discard();
                player.teleportTo(ground.getX() + 0.5, ground.getY(), ground.getZ() + 0.5);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(5); // tick-wait: as above
        }
    }

    /** Logs what laying them all out takes a frame. No limit is held: the machine under a software renderer sets it. */
    private static void logCost(ClientGameTestContext context, String where) {
        look(context, SOUTH, 20f);
        context.runOnClient(client -> {
            int[] size = gui(client);
            long start = System.nanoTime();
            for (int i = 0; i < COST_ROUNDS; i++) {
                // One of the three lays out all of it, as a frame does once.
                WaypointHud.markers(client, size[0], size[1]);
            }
            LOGGER.info(
                    "[waypoint-cost] {} of {} waypoints in view {}: {} ms a frame",
                    WaypointHud.markers(client, size[0], size[1]).size(),
                    ClientWaypoints.rows(client).size(),
                    where,
                    "%.3f".formatted((System.nanoTime() - start) / 1e6 / COST_ROUNDS));
        });
    }

    private static void lookAllRound(ClientGameTestContext context, String where) {
        for (float yaw = -180; yaw < 180; yaw += 60) {
            for (float pitch : new float[] {-30f, 5f, 40f, 85f}) {
                look(context, yaw, pitch);
                String at = where + ", yaw " + yaw + " pitch " + pitch;
                context.runOnClient(client -> sizes(client).forEach(size -> requireNothingCovered(client, size, at)));
            }
        }
    }

    private static void requireNothingCovered(Minecraft client, int[] size, String when) {
        String at = when + " at " + size[0] + "x" + size[1];
        List<HudKeepClear.Rect> gauges = gauges(client, size);
        List<HudKeepClear.Rect> overColumns = new ArrayList<>(gauges);
        HudKeepClear.rects(client, size[0], size[1]).stream()
                .filter(rect -> rect.what().equals("held item name"))
                .forEach(overColumns::add);
        require(
                overColumns.size() > gauges.size()
                        || CockpitHud.seated(client, size[0], size[1]).isEmpty(),
                at + ": a seated player holds an item, so its name is there to keep clear of");
        List<HudKeepClear.Rect> mine = new ArrayList<>();
        for (Marker marker : WaypointHud.markers(client, size[0], size[1])) {
            PlaceMarker.Placed placed = marker.placed();
            List<HudKeepClear.Rect> parts = new ArrayList<>(List.of(placed.icon()));
            placed.label().ifPresent(parts::add);
            for (HudKeepClear.Rect part : parts) {
                requireClear(part, gauges, at);
                if (!marker.under()) {
                    // An icon alone is drawn under vanilla's lines, not over them.
                    requireClear(part, vanillaLines(size), at);
                }
                if (!marker.under()) {
                    requireClear(part, mine, at);
                }
                require(
                        part.x() >= 0 && part.y() >= 0 && part.right() <= size[0] && part.bottom() <= size[1],
                        at + ": " + part + " runs off the screen");
            }
            // An icon alone may lie under a name that has no other place by its own icon.
            if (!marker.under()) {
                mine.addAll(parts);
            }
            placed.label()
                    .ifPresent(label -> require(
                            label.grow(LABEL_REACH).overlaps(placed.icon()),
                            at + ": the name at " + label + " strays from its icon " + placed.icon()));
        }
        for (List<PlaceColumn.Line> lines :
                WaypointHud.columns(client, size[0], size[1]).values()) {
            for (PlaceColumn.Line line : lines) {
                HudKeepClear.Rect dot = new HudKeepClear.Rect(
                        "column", (int) ((line.x0() + line.x1()) / 2), (int) ((line.y0() + line.y1()) / 2), 1, 1);
                WaypointHud.markers(client, size[0], size[1]).stream()
                        .flatMap(marker -> marker.placed().label().stream())
                        .forEach(label -> require(
                                !label.grow(-1).overlaps(dot), at + ": the column " + line + " runs through " + label));
                // The middle of each piece: its ends touch what it was cut at.
                HudKeepClear.Rect middle = new HudKeepClear.Rect(
                        "column", (int) ((line.x0() + line.x1()) / 2), (int) ((line.y0() + line.y1()) / 2), 1, 1);
                overColumns.forEach(gauge -> require(
                        !gauge.grow(-1).overlaps(middle), at + ": the column " + line + " runs through " + gauge));
            }
        }
    }

    private static List<HudKeepClear.Rect> gauges(Minecraft client, int[] size) {
        List<HudKeepClear.Rect> gauges = new ArrayList<>();
        gauges.add(AccountHud.crosshair(size[0], size[1]));
        gauges.addAll(CockpitHud.covers(client, size[0], size[1]));
        AccountHud.placed(client, size[0], size[1]).ifPresent(line -> gauges.add(line.box()));
        ObjectiveHud.place(client, size[0], size[1]).ifPresent(line -> gauges.add(line.box()));
        return gauges;
    }

    /** The hotbar with the rows over it, and the action bar, whose lines all fit 316 pixels. */
    private static List<HudKeepClear.Rect> vanillaLines(int[] size) {
        return VanillaHudRows.rects(size[0], size[1]).stream()
                .filter(row -> List.of("hotbar", "status rows", "held item name", "action bar")
                        .contains(row.what()))
                .map(row -> {
                    int width = Math.min(row.width(), NARROW_WIDTH);
                    return new HudKeepClear.Rect(row.what(), (size[0] - width) / 2, row.y(), width, row.height());
                })
                .toList();
    }

    private static void requireClear(HudKeepClear.Rect rect, List<HudKeepClear.Rect> others, String at) {
        others.forEach(other -> require(!rect.overlaps(other), at + ": " + rect + " covers " + other));
    }

    private static void aNewWreckTakesTheLine(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        WaypointScene.give(
                context, singleplayer, List.of(new Place("Before", WaypointMark.RING, ground.offset(0, 0, 60))));
        WaypointScene.follow(context, singleplayer, 1);
        WreckMarkerScene.wreck(singleplayer, ground, 20, 40);
        look(context, NORTH, 0f);
        ClientWait.until(
                context,
                "the line of the wreck",
                client -> WreckMarkerHud.target(client).isPresent()
                        && WaypointHud.lineWords(client)
                                .filter(words -> words.getString().contains("Your wrecked Mole"))
                                .isPresent());
        WaypointScene.follow(context, singleplayer, 1);
        context.waitTicks(25); // tick-wait: the server looks at the wreck again meanwhile
        context.runOnClient(client -> require(
                WaypointHud.lineWords(client).orElseThrow().getString().contains("Before"),
                "the one followed after the wreck keeps the line"));
    }
}
