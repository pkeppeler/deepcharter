package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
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
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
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

/**
 * Client GameTest for #1476: the transmission panel, shown to a seated pilot, covers none of the cockpit, its gauge
 * titles first, on the GUI of every common window at every GUI scale ({@link CockpitHudClientTest#WINDOWS}), and on
 * the narrowest GUI none of it but the scanner. The founding's welcome, t01, is the panel a new pilot meets first, and
 * the longest of the opening ones.
 */
public class TransmissionClearOfCockpitClientTest implements FabricClientGameTest {
    /** High in layer 1, far above the signal decay near its floor. */
    private static final int FEET_Y = TestLayers.worldY(1, 150);
    /** The carved room's half-width, whose chunks' light settles before the pilot is seated. */
    private static final int ROOM_RADIUS = 4;
    /** The narrowest GUI the cockpit is drawn on, which no window in the list gives: 640 x 480 at GUI scale 2. */
    private static final int[] NARROWEST = {320, 240};
    /**
     * What the panel may cover on {@link #NARROWEST} alone: t01 is taller than the room under the gauge titles beside
     * the scanner's bezel, and narrowed to fit there it is taller than the screen, so it covers the scanner and leaves
     * every reading clear.
     */
    private static final Set<String> SCANNER = Set.of("cockpit scanner window", "cockpit scanner bezel");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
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
            context.runOnClient(client -> TransmissionOverlay.enqueue(new TransmissionPayload(
                    Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t01"), "Clear Crew", "Director")));
            ClientWait.until(context, "a transmission on screen", client -> TransmissionOverlay.active());
            List<String> problems = context.computeOnClient(TransmissionClearOfCockpitClientTest::coverProblems);
            context.runOnClient(client -> TransmissionOverlay.reset());
            if (!problems.isEmpty()) {
                throw new AssertionError("The transmission panel covers the cockpit: " + problems);
            }
        }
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

    private static List<String> coverProblems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        for (List<Integer> gui : guis()) {
            int width = gui.get(0);
            int height = gui.get(1);
            String where = width + " x " + height;
            List<HudKeepClear.Rect> cockpit = CockpitHud.covers(client, width, height);
            if (cockpit.isEmpty()) {
                continue;
            }
            require(
                    cockpit.stream().anyMatch(rect -> rect.what().endsWith(" title")),
                    "the pilot's cockpit shows its gauge titles on " + where);
            HudKeepClear.Rect panel = HudKeepClear.rects(client, width, height).stream()
                    .filter(rect -> rect.what().equals("transmission"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no transmission panel on " + where));
            if (panel.x() < 0 || panel.y() < 0 || panel.right() > width || panel.bottom() > height) {
                problems.add(where + ": the panel " + panel + " leaves the screen");
            }
            boolean narrowest = width == NARROWEST[0] && height == NARROWEST[1];
            for (HudKeepClear.Rect part : cockpit) {
                if (panel.overlaps(part) && !(narrowest && SCANNER.contains(part.what()))) {
                    problems.add(where + ": the panel " + panel + " covers the " + part.what() + " " + part);
                }
            }
        }
        require(
                !CockpitHud.covers(client, NARROWEST[0], NARROWEST[1]).isEmpty(),
                "the cockpit should be drawn on the narrowest GUI, 320 x 240");
        return problems;
    }
}
