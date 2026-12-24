package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.suit.SuitGaugeHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.suit.SuitTrack;
import io.github.pkeppeler.deepcharter.suit.SuitTracks;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.RepairStationClientTest;
import io.github.pkeppeler.deepcharter.test.RepairStationClientTest.Scene;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScreenScroll;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes.Pocket;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "m2-suit-tracks" for #1064: the suit tracks as a player meets them. The Company Store (#2205)
 * lists a row for each track, buying heat tier 1 moves its row on to tier 2 and takes the price from the account, and
 * in the unbuilt depth (where layers 3 and down will ask something) a stock suit lasts 0:33 and reads how far each
 * axis is short, while a suit with every track at tier 3 lasts 2:24.
 */
public class SuitTracksScenario extends EvidenceScenario {
    private static final int OUTSIDE_X = 8000;
    private static final float FACE_NORTH = 180f;
    private static final float LOOK_SLIGHTLY_DOWN = 8f;
    private static final int SETTLE_RADIUS = 16;
    /** The top of the Store's one list, which opens with the three suit tracks (#2205). */
    private static final int FIRST_LIST_ROW = 0;
    /** How many seconds of the gauge a still tries to catch: the first can pass while the world draws. */
    private static final int ATTEMPTS = 6;

    @Override
    protected String name() {
        return "m2-suit-tracks";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            Scene scene = singleplayer.getServer().computeOnServer(RepairStationClientTest::setUp);
            singleplayer
                    .getServer()
                    .runOnServer(
                            server -> markBonusesFired(server, scene.charter().id()));
            ClientWait.until(
                    context,
                    "the charter's balance",
                    client -> client.player != null && ClientCharter.view().isPresent());
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.store())));
            ClientWait.screen(context, RepairStationScreen.class);
            typeOut(context);
            scrollSuitRowsIntoView(context);
            still(context, "suit-tracks-1-store-rows");

            long before = context.computeOnClient(client -> balance());
            RepairStationClientTest.clickRow(
                    context,
                    context.computeOnClient(client -> row(client, SuitTrack.HEAT)
                            .orElseThrow(() -> new AssertionError("no button sells a heat tier"))
                            .getString()));
            // The row and the account line reach the client apart; the still shows both.
            ClientWait.until(
                    context,
                    "the heat row moved on to tier 2 and the price taken",
                    client -> balance() < before
                            && row(client, SuitTrack.HEAT)
                                    .filter(line -> line.getContents() instanceof TranslatableContents sold
                                            && sold.getArgs()[1].equals(2))
                                    .isPresent());
            scrollSuitRowsIntoView(context);
            still(context, "suit-tracks-2-heat-tier-1-bought");
            context.setScreen(() -> null);

            // A stock suit in the unbuilt depth: 180 suit-seconds at 5.5 a second is 0:33, short 5 on heat
            // and pressure.
            singleplayer.getServer().runOnServer(server -> {
                first(server).setPermanentlyInvulnerable(true);
                SuitScenes.setTracks(first(server), SuitTracks.STOCK);
                stand(server);
            });
            stillReading(context, singleplayer, "SUIT 0:33", 185.5f, "suit-tracks-3-stock-suit-unbuilt-depth");

            // Every track at tier 3: 360 suit-seconds at 2.5 a second is 2:24.
            singleplayer
                    .getServer()
                    .runOnServer(server -> SuitScenes.setTracks(first(server), new SuitTracks(3, 3, 3)));
            stillReading(context, singleplayer, "SUIT 2:24", 362.5f, "suit-tracks-4-all-tier-3-unbuilt-depth");
        }
    }

    private static ServerPlayer first(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static void stand(MinecraftServer server) {
        ServerLevel level = TestLayers.level(server, 1);
        Pocket pocket = SuitScenes.unbuilt(level, OUTSIDE_X);
        Vec3 stand = pocket.stand();
        first(server).teleportTo(level, stand.x, stand.y, stand.z, Set.of(), FACE_NORTH, LOOK_SLIGHTLY_DOWN, true);
    }

    /**
     * Takes {@code still} on the second the gauge reads {@code label}: the reserve is set a little over what the label needs so that the
     * next real second brings it to the label, and the still waits for it. A second later the label moves on, so the wait is retried.
     * Fails rather than take a still that reads anything else.
     */
    private void stillReading(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            String label,
            float reserve,
            String still) {
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            singleplayer.getServer().runOnServer(server -> SuitScenes.setReserve(first(server), reserve, true));
            ClientWait.until(
                    context,
                    "the gauge reading " + label + " for the still " + still,
                    client -> shown(client).equals(label),
                    client -> "the gauge showing " + shown(client));
            settle(context);
            if (context.computeOnClient(SuitTracksScenario::shown).equals(label)) {
                screenshot(context, still);
                return;
            }
        }
        throw new AssertionError("still " + still + " wants the gauge reading " + label + ", it shows "
                + context.computeOnClient(SuitTracksScenario::shown));
    }

    private static String shown(Minecraft client) {
        return SuitGaugeHud.gauge(client)
                .map(gauge -> gauge.label().getString())
                .orElse("no gauge");
    }

    private static long balance() {
        return ClientCharter.view().orElseThrow().balance();
    }

    /** The label of the shown button that sells a tier of {@code track}, whatever the line says and costs. */
    private static Optional<Component> row(Minecraft client, SuitTrack track) {
        String name = "hud.deepcharter.suit.track." + track.id();
        return ClientChecks.buttons(ClientSession.screen(client, RepairStationScreen.class)).stream()
                .map(Button::getMessage)
                .filter(label -> label.getContents() instanceof TranslatableContents line
                        && line.getKey().equals("screen.deepcharter.repair.suit")
                        && line.getArgs()[0] instanceof Component named
                        && named.getContents() instanceof TranslatableContents key
                        && key.getKey().equals(name))
                .findFirst();
    }

    private static void scrollSuitRowsIntoView(ClientGameTestContext context) {
        context.runOnClient(client -> {
            RepairStationScreen screen = ClientSession.screen(client, RepairStationScreen.class);
            ScreenScroll.scrollTo(screen, FIRST_LIST_ROW);
        });
    }

    private static void settle(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        BlockPos at =
                context.computeOnClient(client -> ClientSession.player(client).blockPosition());
        ClientWait.chunksAround(context, at.getX(), at.getZ(), SETTLE_RADIUS);
        ClientWait.worldDrawn(context);
        // The player stands on a section border: the pocket's west half is another section, which worldDrawn can miss.
        BlockPos westWall = at.offset(-3, 1, -3);
        ClientWait.until(
                context,
                "the west half of the pocket drawn",
                client -> client.levelRenderer.isSectionCompiledAndVisible(
                        westWall,
                        Util.toMillis(client.options.chunkSectionFadeInTime().get())));
    }
}
