package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "transmission-clear-of-cockpit" (#1476): a seated pilot's cockpit, with a scanner, and the
 * founding's welcome transmission, t01, fully typed on the same screen. Stills at GUI scale 2 (427 x 240, the default
 * window's) and GUI scale 1 (854 x 480): the panel sits clear of the gauge titles, the band and the scanner's bezel.
 * The GIF is the panel's first two seconds at GUI scale 2.
 */
public class TransmissionClearOfCockpitScenario extends EvidenceScenario {
    private static final int X = 7600;
    private static final int Z = 5400;
    private static final int FLOOR_Y = LAYER_ROOM_Y;
    /** Two seconds of the panel typing out. */
    private static final int FRAMES = 40;

    @Override
    protected String name() {
        return "transmission-clear-of-cockpit";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every scenario waits
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                RoomCarver.carve(
                        one,
                        new BlockPos(X - 4, FLOOR_Y - 2, Z - 4),
                        new BlockPos(X + 4, FLOOR_Y, Z + 4),
                        Blocks.STONE.defaultBlockState());
                RoomCarver.carve(
                        one,
                        new BlockPos(X - 3, FLOOR_Y + 1, Z - 3),
                        new BlockPos(X + 3, FLOOR_Y + 6, Z + 3),
                        Blocks.AIR.defaultBlockState());
                one.setBlock(new BlockPos(X + 4, FLOOR_Y + 4, Z), Blocks.GLOWSTONE.defaultBlockState(), 3);
                one.setBlock(new BlockPos(X - 4, FLOOR_Y + 4, Z), Blocks.GLOWSTONE.defaultBlockState(), 3);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, X + 0.5, FLOOR_Y + 1, Z + 0.5, Set.of(), 0, 0, true);
            });
            ClientWait.until(
                    context,
                    "the player in layer 1",
                    client -> client.player != null && TestLayers.clientIsIn(client, 1));
            ClientWait.arrived(context, singleplayer.getServer());
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, 4);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(X + 0.5, FLOOR_Y + 1, Z + 0.5);
                one.addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, 1);
                pod.setFuel(64f);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);
            ClientWait.until(
                    context, "every section in view rendered", client -> client.levelRenderer.hasRenderedAllSections());
            // The stills show the cockpit and the panel, not the rider's arm or the dismount hint.
            EvidencePins.handsHidden = true;
            try {
                context.runOnClient(client -> {
                    client.gui.toastManager().clear();
                    client.gui.hud.setOverlayMessage(Component.empty(), false);
                    TransmissionOverlay.reset();
                    TransmissionOverlay.enqueue(new TransmissionPayload(
                            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t01"), "Clear Crew", "Director"));
                });
                // The GIF: the panel arrives and types beside the cockpit, at GUI scale 2.
                tickFrames(context, FRAMES);
                ClientWait.until(context, "t01 typed out", client -> TransmissionOverlay.typed());
                for (int scale : new int[] {2, 1}) {
                    context.runOnClient(client -> {
                        client.options.guiScale().set(scale);
                        // A finishing directive's toast would cover the corner the stills are about.
                        client.gui.toastManager().clear();
                    });
                    context.waitTicks(2); // tick-wait: the frame after the scale change lays the GUI out again
                    screenshot(context, "transmission-clear-of-cockpit-gui" + scale);
                }
                context.runOnClient(client -> client.options.guiScale().set(2));
            } finally {
                EvidencePins.reset();
            }
        }
    }
}
