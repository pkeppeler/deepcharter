package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterTuning;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.transmission.RadioLine;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest for #1476: the transmission panel, shown to a seated pilot, covers no part of the HUD that is drawn,
 * the cockpit's gauge titles first, on the GUI of every common window at every GUI scale
 * ({@link CockpitHudClientTest#WINDOWS}) but the two with no such room ({@link #NO_ROOM}). The account line and the
 * held item's name step aside where the panel has no other room. Once placed, the panel holds its place while it is
 * clear. The founding's welcome, t01, is the panel a new pilot meets first, and the longest of the opening ones.
 *
 * <p>#1128: every body the game ships, on foot and seated, leaves every part of the HUD clear on the narrow GUIs.
 */
public class TransmissionClearOfCockpitClientTest implements FabricClientGameTest {
    /** High in layer 1, far above the signal decay near its floor. */
    private static final int FEET_Y = TestLayers.worldY(1, 150);
    /** The carved room's half-width, whose chunks' light settles before the pilot is seated. */
    private static final int ROOM_RADIUS = 4;
    /** The narrowest GUI the cockpit is drawn on, which no window in the list gives: 640 x 480 at GUI scale 2. */
    private static final int[] NARROWEST = {320, 240};
    /**
     * What the panel may cover on the two GUIs with no room clear of the whole HUD, and nothing else anywhere. On 320
     * x 240 t01 is taller than the room under the gauge titles beside the scanner's bezel, and narrowed to fit there it
     * is taller than the screen: it covers the scanner and the hotbar's left slots and leaves every reading clear. On
     * 342 x 256 (1024 x 768 at GUI scale 3) it fits beside the bezel only by reaching the hotbar.
     */
    private static final Map<List<Integer>, Set<String>> NO_ROOM = Map.of(
            List.of(NARROWEST[0], NARROWEST[1]),
            Set.of("cockpit scanner window", "cockpit scanner bezel", "hotbar"),
            List.of(342, 256),
            Set.of("hotbar"));
    /** The GUIs every body is laid out on: the narrowest, and the default window's at GUI scale 2. */
    private static final int[][] BODY_GUIS = {NARROWEST, {427, 240}};

    private static final String ON_FOOT = "on foot";
    private static final String IN_POD = "in a pod";
    /** The longest a Minecraft player name can be, which the Director's is. */
    private static final int MAX_PLAYER_NAME = 16;
    /** A two-digit count of earlier transmissions, for the joiner's line under the text. */
    private static final int FILED = 99;
    /** The side of the test's own part, which comes up beside the panel or under it. */
    private static final int EXTRA = 4;
    /** More than the panel's clearGap, so the corner part is clear of the panel by any gap the theme sets. */
    private static final int GAP_ROOM = 8;
    /** The test's own part of the HUD, while it is up; a source the test registers adds it. */
    private static volatile HudKeepClear.@Nullable Rect extra;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        HudKeepClear.register((client, guiWidth, guiHeight, into) -> {
            HudKeepClear.Rect part = extra;
            if (part != null) {
                into.add(part);
            }
        });
        try (var _ = QuietTransmissions.shown();
                TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every cockpit test waits
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL);
                RoomCarver.carve(
                        one, -ROOM_RADIUS, ROOM_RADIUS, FEET_Y, FEET_Y + 8, -ROOM_RADIUS, ROOM_RADIUS, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, ROOM_RADIUS);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(one, 0.5, FEET_Y, 0.5, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            // A followed waypoint behind the player, under the longest name, has a line of its own.
            WaypointScene.give(
                    context,
                    singleplayer,
                    List.of(new WaypointScene.Place(
                            "W".repeat(Waypoint.MAX_NAME), WaypointMark.RING, new BlockPos(0, FEET_Y, -200))));
            WaypointScene.follow(context, singleplayer, 1);
            ClientWait.until(
                    context,
                    "the objective line",
                    client -> ObjectiveHud.shown(client).isPresent());
            Set<String> onFootParts = Set.of("suit gauge", "objective line", "waypoint line");
            List<String> bodyProblems = new ArrayList<>(bodyProblems(context, ON_FOOT, onFootParts));
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(0.5, FEET_Y, 0.5);
                one.addFreshEntity(pod);
                // A scanner hangs the bezel under the band, the most of the cockpit a panel has to clear.
                ScannerPods.fit(server, player, pod, 1);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);
            Set<String> inPodParts = Set.of(
                    "cockpit ribbon",
                    "cockpit fuel title",
                    "cockpit hull title",
                    "cockpit cargo title",
                    "cockpit depth title",
                    "cockpit heat title",
                    "cockpit readout plate",
                    "cockpit scanner window");
            bodyProblems.addAll(bodyProblems(context, IN_POD, inPodParts));
            require(bodyProblems.isEmpty(), "The transmission panel covers the HUD: " + bodyProblems);
            context.runOnClient(client -> TransmissionOverlay.enqueue(new TransmissionPayload(
                    Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t01"), "Clear Crew", "Director")));
            ClientWait.until(context, "a transmission on screen", client -> TransmissionOverlay.active());
            List<String> problems = context.computeOnClient(TransmissionClearOfCockpitClientTest::coverProblems);
            if (!problems.isEmpty()) {
                context.runOnClient(client -> TransmissionOverlay.reset());
                throw new AssertionError("The transmission panel covers the HUD: " + problems);
            }
            try {
                thePanelHoldsItsPlaceWhileItIsClear(context);
            } finally {
                context.runOnClient(client -> {
                    extra = null;
                    client.options.guiScale().set(2);
                    TransmissionOverlay.reset();
                });
            }
        }
    }

    /**
     * A part that comes up elsewhere leaves the panel where it is, one that comes up under it moves it, and the panel
     * stays where it went once that part is gone: it is never moved, and its text never rewrapped, while it is read
     * and its place is clear. At GUI scale 1, where there is room to move.
     */
    private static void thePanelHoldsItsPlaceWhileItIsClear(ClientGameTestContext context) {
        context.runOnClient(client -> client.options.guiScale().set(1));
        ClientWait.until(
                context, "the GUI at scale 1", client -> client.getWindow().getGuiScale() == 1);
        context.runOnClient(client -> {
            int width = client.getWindow().getGuiScaledWidth();
            int height = client.getWindow().getGuiScaledHeight();
            HudKeepClear.Rect before = panel(client, width, height);
            HudKeepClear.Rect corner = new HudKeepClear.Rect("test part", 0, height - EXTRA, EXTRA, EXTRA);
            require(!corner.overlaps(before.grow(GAP_ROOM)), "the corner part " + corner + " is clear of " + before);
            extra = corner;
            HudKeepClear.Rect beside = panel(client, width, height);
            require(
                    beside.equals(before),
                    "a part that comes up clear of the panel leaves it at " + before + ", got " + beside);
            HudKeepClear.Rect under = new HudKeepClear.Rect(
                    "test part",
                    before.x() + before.width() / 2 - EXTRA / 2,
                    before.y() + before.height() / 2 - EXTRA / 2,
                    EXTRA,
                    EXTRA);
            extra = under;
            HudKeepClear.Rect moved = panel(client, width, height);
            require(
                    !moved.overlaps(under),
                    "a part that comes up under the panel moves it clear, but it is at " + moved + " over " + under);
            extra = null;
            HudKeepClear.Rect after = panel(client, width, height);
            require(
                    after.equals(moved),
                    "once the part under it is gone the panel stays at " + moved + " while it is clear, got " + after);
        });
    }

    /**
     * Every transmission of {@link TransmissionCatalog} and every {@link RadioLine}, one at a time, on the narrow GUIs:
     * the panel leaves no part of the HUD under it but what {@link #noRoom} names. The HUD's parts are those registered
     * with {@link HudKeepClear}, so a new one joins by registering itself. Each body carries the widest charter and
     * Director names and the joiner's line.
     *
     * <p>The window is at GUI scale 1 meanwhile, so neither GUI of {@link #BODY_GUIS} is its own: at its own size the
     * waypoint line answers from the frame last drawn, which had no panel.
     */
    private static List<String> bodyProblems(ClientGameTestContext context, String scene, Set<String> parts) {
        context.runOnClient(client -> client.options.guiScale().set(1));
        ClientWait.until(
                context, "the GUI at scale 1", client -> client.getWindow().getGuiScale() == 1);
        awaitParts(context, scene, parts);
        List<String> problems = context.computeOnClient(client -> overBodies(client, scene));
        context.runOnClient(client -> client.options.guiScale().set(2));
        ClientWait.until(
                context, "the GUI at scale 2", client -> client.getWindow().getGuiScale() == 2);
        return problems;
    }

    private static List<String> overBodies(Minecraft client, String scene) {
        List<String> problems = new ArrayList<>();
        widestSuitGauge(client);
        for (int[] size : BODY_GUIS) {
            String gui = size[0] + " x " + size[1] + " " + scene;
            for (Body body : bodies()) {
                TransmissionOverlay.reset();
                body.send().run();
                TransmissionOverlay.tick();
                require(TransmissionOverlay.active(), body.name() + " is on screen");
                HudKeepClear.Rect panel = panel(client, size[0], size[1]);
                if (panel.x() < 0 || panel.y() < 0 || panel.right() > size[0] || panel.bottom() > size[1]) {
                    problems.add(gui + ": " + body.name() + ": the panel " + panel + " leaves the screen");
                }
                for (HudKeepClear.Rect part : HudKeepClear.rects(client, size[0], size[1])) {
                    if (!part.what().equals("transmission")
                            && panel.overlaps(part)
                            && !noRoom(scene, size).contains(part.what())) {
                        problems.add(gui + ": " + body.name() + ": the panel covers the " + part.what() + " by "
                                + (Math.min(panel.right(), part.right()) - Math.max(panel.x(), part.x())) + " x "
                                + (Math.min(panel.bottom(), part.bottom()) - Math.max(panel.y(), part.y()))
                                + " px");
                    }
                }
            }
        }
        TransmissionOverlay.reset();
        return problems;
    }

    /**
     * Waits, with no panel up, for each of {@code parts} to be on screen at every GUI of {@link #BODY_GUIS}: without
     * them the check over the bodies would prove nothing.
     */
    private static void awaitParts(ClientGameTestContext context, String scene, Set<String> parts) {
        ClientWait.until(context, parts + " " + scene, client -> {
            widestSuitGauge(client);
            TransmissionOverlay.reset();
            return Arrays.stream(BODY_GUIS)
                    .allMatch(size -> HudKeepClear.rects(client, size[0], size[1]).stream()
                            .map(HudKeepClear.Rect::what)
                            .collect(Collectors.toSet())
                            .containsAll(parts));
        });
    }

    private record Body(String name, Runnable send) {}

    private static List<Body> bodies() {
        // No name may hold a space, so none can wrap early.
        String charter = "\uFF37".repeat(CharterTuning.DEFAULT.maxNameLength());
        String director = "W".repeat(MAX_PLAYER_NAME);
        return Stream.concat(
                        TransmissionCatalog.all().stream()
                                .map(transmission -> new Body(
                                        transmission.id().getPath(),
                                        () -> TransmissionOverlay.enqueue(
                                                new TransmissionPayload(transmission.id(), charter, director, FILED)))),
                        Arrays.stream(RadioLine.values())
                                .map(line -> new Body(
                                        "radio " + line.getSerializedName(), () -> TransmissionOverlay.radio(line))))
                .toList();
    }

    /**
     * The suit gauge at its widest and tallest: a suit that drains, short by the most on every axis. The client's copy
     * alone is set, in the task that reads it, so the server cannot put its own back first. Does nothing in a pod,
     * where there is no gauge.
     */
    private static void widestSuitGauge(Minecraft client) {
        ClientSession.player(client)
                .setAttached(
                        SuitRegistry.SUIT, Versioned.of(new SuitState(599f, true, SuitState.Mode.EXPOSED, 1f, -1)));
    }

    /**
     * What a body may cover: nothing but the hotbar's left slots in a pod on the narrowest GUI, where the longest (t17
     * with the joiner's line) has no room above them.
     */
    private static Set<String> noRoom(String scene, int[] size) {
        return scene.equals(IN_POD) && Arrays.equals(size, NARROWEST) ? Set.of("hotbar") : Set.of();
    }

    /** The panel as the HUD lists it for popups to keep clear of, which is where it is drawn. */
    private static HudKeepClear.Rect panel(Minecraft client, int width, int height) {
        return HudKeepClear.rects(client, width, height).stream()
                .filter(rect -> rect.what().equals("transmission"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no transmission panel on " + width + " x " + height));
    }

    /** Every GUI a common window gives at each GUI scale, and the narrowest the cockpit is drawn on. */
    private static Set<List<Integer>> guis() {
        Set<List<Integer>> guis = new LinkedHashSet<>();
        guis.add(List.of(NARROWEST[0], NARROWEST[1]));
        for (int[] window : CockpitHudClientTest.WINDOWS) {
            for (int requested : CockpitHudClientTest.GUI_SCALES) {
                int[] gui = CockpitHudClientTest.guiSize(window[0], window[1], requested);
                guis.add(List.of(gui[0], gui[1]));
            }
        }
        return guis;
    }

    /**
     * On every GUI the cockpit is drawn on, the panel is on the screen and covers no part of the HUD that is drawn, the
     * account line and the cockpit included, but what {@link #NO_ROOM} names. The first ask on each GUI is a fresh
     * placement, whose time, less a second ask that finds it held, is logged for the PR.
     */
    private static List<String> coverProblems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        require(
                ClientCharter.view().isPresent(),
                "the pilot is on a charter, so there is an account line to keep clear");
        int window = client.getWindow().getGuiScaledWidth() * 10_000
                + client.getWindow().getGuiScaledHeight();
        long slowest = 0;
        long total = 0;
        int placed = 0;
        for (List<Integer> gui : guis()) {
            int width = gui.get(0);
            int height = gui.get(1);
            String where = width + " x " + height;
            // The first ask places the panel; the second finds it held. Their difference is the placement alone.
            long start = System.nanoTime();
            HudKeepClear.Rect panel = panel(client, width, height);
            long first = System.nanoTime() - start;
            start = System.nanoTime();
            panel(client, width, height);
            long took = Math.max(0, first - (System.nanoTime() - start));
            if (width * 10_000 + height != window) {
                slowest = Math.max(slowest, took);
                total += took;
                placed++;
            }
            List<HudKeepClear.Rect> cockpit = CockpitHud.covers(client, width, height);
            if (cockpit.isEmpty()) {
                continue;
            }
            require(
                    cockpit.stream().anyMatch(rect -> rect.what().endsWith(" title")),
                    "the pilot's cockpit shows its gauge titles on " + where);
            if (panel.x() < 0 || panel.y() < 0 || panel.right() > width || panel.bottom() > height) {
                problems.add(where + ": the panel " + panel + " leaves the screen");
            }
            Set<String> mayCover = NO_ROOM.getOrDefault(gui, Set.of());
            for (HudKeepClear.Rect part : HudKeepClear.rects(client, width, height)) {
                if (!part.what().equals("transmission") && panel.overlaps(part) && !mayCover.contains(part.what())) {
                    problems.add(where + ": the panel " + panel + " covers the " + part.what() + " " + part);
                }
            }
            // The account line steps aside rather than show cut at the panel's edge.
            AccountHud.placed(client, width, height)
                    .map(AccountHud.Placed::box)
                    .filter(panel::overlaps)
                    .ifPresent(line -> problems.add(where + ": the account line " + line + " is drawn under " + panel));
        }
        require(
                !CockpitHud.covers(client, NARROWEST[0], NARROWEST[1]).isEmpty(),
                "the cockpit should be drawn on the narrowest GUI, 320 x 240");
        DeepCharter.LOGGER.info(
                "TRANSMISSION-PLACE: {} fresh placements, slowest {} us, mean {} us",
                placed,
                slowest / 1_000,
                placed == 0 ? 0 : total / placed / 1_000);
        return problems;
    }
}
