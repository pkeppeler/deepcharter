package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterTuning;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.outpost.RatingAxis;
import io.github.pkeppeler.deepcharter.outpost.RatingTuning;
import io.github.pkeppeler.deepcharter.outpost.Ratings;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitDrain;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.VanillaHudRows;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.transmission.RadioLine;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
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
 * ({@link CockpitHudClientTest#WINDOWS}) but the one with no such room ({@link #NO_ROOM}). The account line and the
 * held item's name step aside where the panel has no other room. Once placed, the panel holds its place while it is
 * clear. The founding's welcome, t01, is the panel a new pilot meets first, and the longest of the opening ones.
 *
 * <p>#1128: every body the game ships lies inside its panel, header and footer too, and the panel leaves clear every
 * part of the HUD drawn in two scenes, on the narrow GUIs: on foot (vanilla's hotbar and status rows, the suit gauge,
 * the objective and waypoint lines, the altimeter) and in the pilot's seat of a Mole with a scanner (the cockpit, the
 * account line, the hotbar, the held item's name). Not drawn in either, so not checked: the sink plate, the pod's
 * status block, the second seat's sonar and the third seat's operator panel, the wreck locator, the block and placement
 * readouts, toasts, the charter sidebar and the top margin; nor vanilla's action bar row, titles, boss bar and chat.
 */
public class TransmissionClearOfCockpitClientTest implements FabricClientGameTest {
    /** High in layer 1, far above the signal decay near its floor. */
    private static final int FEET_Y = TestLayers.worldY(1, 150);
    /** The carved room's half-width, whose chunks' light settles before the pilot is seated. */
    private static final int ROOM_RADIUS = 4;
    /** The narrowest GUI the cockpit is drawn on, which no window in the list gives: 640 x 480 at GUI scale 2. */
    private static final int[] NARROWEST = {320, 240};
    /**
     * What the panel may cover where it has no room clear of the whole HUD, and nothing else anywhere. On 342 x 256
     * (1024 x 768 at GUI scale 3) t01 fits beside the scanner's bezel only by reaching the hotbar.
     */
    private static final Map<List<Integer>, Set<String>> NO_ROOM = Map.of(List.of(342, 256), Set.of("hotbar"));

    private static final String ON_FOOT = "on foot";
    private static final String IN_POD = "in a pod";

    /** A part that a body may cover on a GUI {@code guiWidth} wide, where its panel is taller than the room. */
    private record Allowed(String scene, int guiWidth, String body, String part) {}

    /**
     * Every {@link Allowed}, and nothing else. On foot it is never the suit gauge. One that no body needs any more
     * fails the test.
     */
    private static final Set<Allowed> NO_ROOM_FOR = Stream.of(
                    allowed(ON_FOOT, 320, "t01", "status rows"),
                    allowed(ON_FOOT, 320, "t01_lit", "status rows"),
                    allowed(ON_FOOT, 320, "t01_road", "status rows"),
                    allowed(ON_FOOT, 320, "t01_road_lit", "status rows"),
                    allowed(ON_FOOT, 320, "t08", "status rows"),
                    allowed(ON_FOOT, 320, "t09", "status rows"),
                    allowed(ON_FOOT, 320, "t11", "status rows"),
                    allowed(ON_FOOT, 320, "t15", "status rows"),
                    allowed(ON_FOOT, 320, "t17", "status rows", "hotbar"),
                    allowed(ON_FOOT, 320, "t18", "status rows"),
                    allowed(IN_POD, 320, "t09", "hotbar"),
                    allowed(IN_POD, 320, "t11", "hotbar"),
                    allowed(IN_POD, 320, "t17", "hotbar", "cockpit scanner window", "cockpit scanner bezel"),
                    allowed(IN_POD, 320, "t18", "hotbar"),
                    allowed(ON_FOOT, 427, "t17", "status rows"))
            .flatMap(each -> each)
            .collect(Collectors.toUnmodifiableSet());

    private static Stream<Allowed> allowed(String scene, int guiWidth, String body, String... parts) {
        return Arrays.stream(parts).map(part -> new Allowed(scene, guiWidth, body, part));
    }

    /** Where the block readout shows on {@link #NARROWEST}: the name of a rock and why a hand cannot dig it. */
    private static final HudKeepClear.Rect READOUT = new HudKeepClear.Rect("test part", 68, 142, 184, 22);
    /** Long names of keys, bound meanwhile to the two keys the footer names. */
    private static final String LONG_DISMISS_KEY = "key.keyboard.right.control";

    private static final String LONG_LOG_KEY = "key.keyboard.keypad.enter";
    /** The GUIs every body is laid out on: the narrowest, and the default window's at GUI scale 2. */
    private static final int[][] BODY_GUIS = {NARROWEST, {427, 240}};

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
    /** A second part of the test's own, up beside {@link #extra}. */
    private static volatile HudKeepClear.@Nullable Rect unrelated;
    /** The HUD frames drawn so far, counted by an element the test adds over the rest. */
    private static final AtomicInteger FRAMES = new AtomicInteger();

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        context.runOnClient(client -> HudElementRegistry.addLast(
                Identifier.fromNamespaceAndPath("deepcharter-test", "transmission_frames"),
                (graphics, delta) -> FRAMES.incrementAndGet()));
        HudKeepClear.register((client, guiWidth, guiHeight, into) -> {
            HudKeepClear.Rect part = extra;
            if (part != null) {
                into.add(part);
            }
            HudKeepClear.Rect other = unrelated;
            if (other != null) {
                into.add(other);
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
            Set<Allowed> used = new HashSet<>();
            List<String> bodyProblems = new ArrayList<>(bodyProblems(context, ON_FOOT, onFootParts, used));
            bodyProblems.addAll(gaugeProblems(context));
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
            bodyProblems.addAll(bodyProblems(context, IN_POD, inPodParts, used));
            NO_ROOM_FOR.stream()
                    .filter(allowance -> !used.contains(allowance))
                    .forEach(allowance -> bodyProblems.add("nothing needs any more: " + allowance));
            require(bodyProblems.isEmpty(), "The transmission panel covers the HUD: " + bodyProblems);
            context.runOnClient(client -> TransmissionOverlay.enqueue(new TransmissionPayload(
                    Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t01"), "Clear Crew", "Director")));
            ClientWait.until(context, "a transmission on screen", client -> TransmissionOverlay.active());
            awaitFrame(context);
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
                    unrelated = null;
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
        guiScale(context, 1);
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
            // Where it must cover something, a place as good as a new one is kept: here every place covers the same.
            extra = new HudKeepClear.Rect("test part", 0, 0, width, height);
            HudKeepClear.Rect covering = panel(client, width, height);
            require(covering.equals(moved), "a panel that must cover a part stays at " + moved + ", got " + covering);
            unrelated = corner;
            HudKeepClear.Rect still = panel(client, width, height);
            require(
                    still.equals(moved),
                    "and stays there when an unrelated part appears, at " + moved + ", got " + still);
            unrelated = null;
        });
    }

    /**
     * Every transmission of {@link TransmissionCatalog} and every {@link RadioLine}, one at a time, on the narrow GUIs:
     * each line the panel draws is inside it, and it leaves no part of the HUD under it but what {@link #NO_ROOM_FOR}
     * names. Each body carries the widest charter and Director names and the joiner's line.
     *
     * <p>The window is at GUI scale 1 meanwhile, so neither GUI of {@link #BODY_GUIS} is its own: at its own size the
     * waypoint line answers from the frame last drawn, which had no panel ({@link #awaitFrame}).
     */
    private static List<String> bodyProblems(
            ClientGameTestContext context, String scene, Set<String> parts, Set<Allowed> used) {
        try {
            context.runOnClient(client -> {
                bind(TransmissionDismissKeys.DISMISS, InputConstants.getKey(LONG_DISMISS_KEY));
                bind(TransmissionLogKeys.OPEN, InputConstants.getKey(LONG_LOG_KEY));
            });
            guiScale(context, 1);
            awaitParts(context, scene, parts);
            return context.computeOnClient(client -> overBodies(client, scene, used));
        } finally {
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                bind(TransmissionDismissKeys.DISMISS, TransmissionDismissKeys.DISMISS.getDefaultKey());
                bind(TransmissionLogKeys.OPEN, TransmissionLogKeys.OPEN.getDefaultKey());
            });
            guiScale(context, 2);
        }
    }

    /**
     * The suit gauge is the last thing on foot to be given up: with a part up where the block readout shows under the
     * crosshair, a panel may cover that or vanilla's rows, and never the gauge.
     */
    private static List<String> gaugeProblems(ClientGameTestContext context) {
        guiScale(context, 1);
        try {
            return context.computeOnClient(client -> {
                List<String> problems = new ArrayList<>();
                widestSuitGauge(client);
                extra = READOUT;
                for (Body body : bodies()) {
                    body.show();
                    List<HudKeepClear.Rect> parts = HudKeepClear.rects(client, NARROWEST[0], NARROWEST[1]);
                    HudKeepClear.Rect panel = panel(client, NARROWEST[0], NARROWEST[1]);
                    require(
                            parts.stream().anyMatch(part -> part.what().equals("suit gauge")),
                            "the suit gauge is on screen under " + body.name());
                    parts.stream()
                            .filter(part -> part.what().equals("suit gauge") && panel.overlaps(part))
                            .forEach(part -> problems.add(
                                    "a readout up: " + body.name() + ": the panel " + panel + " covers the " + part));
                }
                return problems;
            });
        } finally {
            context.runOnClient(client -> {
                extra = null;
                TransmissionOverlay.reset();
            });
            guiScale(context, 2);
        }
    }

    private static void guiScale(ClientGameTestContext context, int scale) {
        context.runOnClient(client -> client.options.guiScale().set(scale));
        ClientWait.until(
                context,
                "the GUI at scale " + scale,
                client -> client.getWindow().getGuiScale() == scale);
        awaitFrame(context);
    }

    /**
     * Waits for a HUD frame drawn from now on. The waypoint line answers for a GUI of the last frame's size as that
     * frame laid it out (#2568), and a new GUI scale holds at once, before any frame at it: without this, a panel asked
     * for on the old size is judged against a line laid out before there was one.
     */
    private static void awaitFrame(ClientGameTestContext context) {
        int before = FRAMES.get();
        ClientWait.until(context, "a new HUD frame", client -> FRAMES.get() > before);
    }

    private static void bind(KeyMapping mapping, InputConstants.Key key) {
        mapping.setKey(key);
        KeyMapping.resetMapping();
    }

    private static List<String> overBodies(Minecraft client, String scene, Set<Allowed> used) {
        List<String> problems = new ArrayList<>();
        widestSuitGauge(client);
        for (int[] size : BODY_GUIS) {
            String gui = size[0] + " x " + size[1] + " " + scene;
            for (Body body : bodies()) {
                body.show();
                require(TransmissionOverlay.active(), body.name() + " is on screen");
                String where = gui + ": " + body.name();
                HudKeepClear.Rect panel = panel(client, size[0], size[1]);
                if (panel.x() < 0 || panel.y() < 0 || panel.right() > size[0] || panel.bottom() > size[1]) {
                    problems.add(where + ": the panel " + panel + " leaves the screen");
                }
                List<HudKeepClear.Rect> drawn = TransmissionHud.lineBoxes(client, size[0], size[1]);
                for (int i = 0; i < drawn.size(); i++) {
                    for (int j = i + 1; j < drawn.size(); j++) {
                        if (drawn.get(i).overlaps(drawn.get(j))) {
                            problems.add(where + ": the " + drawn.get(i).what() + " is drawn over the "
                                    + drawn.get(j).what());
                        }
                    }
                }
                for (HudKeepClear.Rect line : drawn) {
                    // Inside the one-pixel border.
                    int past = Math.max(line.right() - (panel.right() - 1), line.bottom() - (panel.bottom() - 1));
                    if (past > 0) {
                        problems.add(where + ": the " + line.what() + " runs " + past + " px past the panel");
                    }
                }
                for (HudKeepClear.Rect part : parts(client, scene, size)) {
                    if (part.what().equals("transmission") || !panel.overlaps(part)) {
                        continue;
                    }
                    Allowed found = new Allowed(scene, size[0], body.name(), part.what());
                    if (NO_ROOM_FOR.contains(found)) {
                        used.add(found);
                    } else {
                        problems.add(where + ": the panel " + panel.width() + " x " + panel.height() + " at "
                                + panel.x() + "," + panel.y() + " covers the " + part.what() + " by "
                                + (Math.min(panel.right(), part.right()) - Math.max(panel.x(), part.x())) + " x "
                                + (Math.min(panel.bottom(), part.bottom()) - Math.max(panel.y(), part.y()))
                                + " px");
                    }
                }
            }
        }
        return problems;
    }

    /** The HUD's parts as registered, and on foot vanilla's hotbar and status rows, which no part registers. */
    private static List<HudKeepClear.Rect> parts(Minecraft client, String scene, int[] size) {
        List<HudKeepClear.Rect> parts = new ArrayList<>(HudKeepClear.rects(client, size[0], size[1]));
        if (scene.equals(ON_FOOT)) {
            VanillaHudRows.rects(size[0], size[1]).stream()
                    .filter(row -> row.what().equals("hotbar") || row.what().equals("status rows"))
                    .forEach(parts::add);
        }
        return parts;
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

    private record Body(String name, Runnable send) {
        /** Puts this body on screen in place of whatever was there. */
        void show() {
            TransmissionOverlay.reset();
            send.run();
            TransmissionOverlay.tick();
        }
    }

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
     * The suit gauge at its widest and tallest: a stock suit that drains where every axis asks the most any depth of
     * the game does. The client's copy alone is set, in the task that reads it, so the server cannot put its own back
     * first. Does nothing in a pod, where there is no gauge.
     */
    private static void widestSuitGauge(Minecraft client) {
        List<Ratings> depths = new ArrayList<>(RatingTuning.DEFAULT.layers());
        depths.add(SuitTuning.DEFAULT.uncharted());
        Ratings worst = new Ratings(
                most(depths, RatingAxis.HEAT),
                most(depths, RatingAxis.PRESSURE),
                most(depths, RatingAxis.FLOODING),
                most(depths, RatingAxis.QUAKE));
        int shortfall = SuitDrain.shortfall(worst, new Ratings(0, 0, 0, 0), true);
        ClientSession.player(client)
                .setAttached(
                        SuitRegistry.SUIT,
                        Versioned.of(new SuitState(599f, true, SuitState.Mode.EXPOSED, 1f, shortfall)));
    }

    private static int most(List<Ratings> depths, RatingAxis axis) {
        return depths.stream().mapToInt(depth -> depth.of(axis)).max().orElseThrow();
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
