package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import io.github.pkeppeler.deepcharter.transmission.RadioLine;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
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
            singleplayer.getServer().runOnServer(server -> WaypointScene.open(WreckMarkerScene.player(server)));
            List<String> onFoot = context.computeOnClient(client -> measure(client, "on foot"));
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
            List<String> inPod = context.computeOnClient(client -> measure(client, "in a pod"));
            DeepCharter.LOGGER.info("MEASURE {} overlaps\n{}", onFoot.size() + inPod.size(), String.join("\n", onFoot) + "\n" + String.join("\n", inPod));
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

    private static List<String> measure(Minecraft client, String scene) {
        List<String> out = new ArrayList<>();
        String name = "\uFF37".repeat(32);
        DeepCharter.LOGGER.info("MEASURE widths {} {} {} {}", client.font.width("@"), client.font.width("W"), client.font.width("\uFF37"), client.font.width("\u6F22"));
        List<Object> bodies = new ArrayList<>(TransmissionCatalog.all());
        bodies.addAll(List.of(RadioLine.values()));
        for (Object body : bodies) {
            for (int[] size : new int[][] {{320, 240}, {427, 240}}) {
                TransmissionOverlay.reset();
                String id;
                if (body instanceof Transmission t) {
                    id = t.id().getPath();
                    TransmissionOverlay.enqueue(new TransmissionPayload(t.id(), name, "W".repeat(16), 99));
                } else {
                    id = "radio " + ((RadioLine) body).getSerializedName();
                    TransmissionOverlay.radio((RadioLine) body);
                }
                TransmissionOverlay.tick();
                List<HudKeepClear.Rect> rects = HudKeepClear.rects(client, size[0], size[1]);
                HudKeepClear.Rect panel = rects.stream().filter(r -> r.what().equals("transmission")).findFirst().orElseThrow();
                String where = scene + " " + size[0] + " " + id + " " + panel.x() + "," + panel.y() + " " + panel.width() + "x" + panel.height();
                DeepCharter.LOGGER.info("MEASURE {} :: {}", where, rects.stream().filter(r -> r != panel).map(HudKeepClear.Rect::what).distinct().toList());
                for (HudKeepClear.Rect part : rects) {
                    if (part != panel && panel.overlaps(part)) {
                        out.add(where + " over " + part);
                    }
                }
            }
        }
        TransmissionOverlay.reset();
        return out;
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
