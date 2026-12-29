package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.test.support.Payloads;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterTuning;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.suit.SuitGaugeHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.PlacementStage;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;

/**
 * Evidence scenario "transmission-clear-of-cockpit" (#1476): a seated pilot's cockpit, with a scanner, and the
 * founding's welcome transmission, t01, fully typed on the same screen. Stills at GUI scale 2 (427 x 240, the default
 * window's) and GUI scale 1 (854 x 480): the panel sits clear of the gauge titles, the band and the scanner's bezel.
 * The GIF is the panel's first two seconds at GUI scale 2.
 *
 * <p>Stills for #1128, at 427 x 240 and 320 x 240: t15, the longest header, in the pilot's seat, then t01_road and
 * t17 on foot under water in the unbuilt depth, between the suit gauge and vanilla's hearts and food. Then both of
 * those in the client test's worst case, and t01_road
 * with the block readout up.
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
            ClientWait.worldDrawn(context);
            // The stills show the cockpit and the panel, not the rider's arm or the dismount hint.
            EvidencePins.handsHidden = true;
            try {
                context.runOnClient(client -> {
                    client.gui.toastManager().clear();
                    client.gui.hud.setOverlayMessage(Component.empty(), false);
                    TransmissionOverlay.reset();
                    TransmissionOverlay.enqueue(Payloads.transmission(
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
                panelStills(context, "t15", "in-pod");
                singleplayer.getServer().runOnServer(server -> {
                    server.getPlayerList().getPlayers().getFirst().stopRiding();
                    PlacementStage.buildUnbuilt(server);
                });
                ClientWait.arrived(context, singleplayer.getServer());
                // A wide room: with no block in reach, no block readout takes the room under the panel.
                singleplayer.getServer().runOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    BlockPos feet = player.blockPosition();
                    RoomCarver.carve(
                            player.level(),
                            feet.offset(-8, 0, -8),
                            feet.offset(8, 7, 8),
                            Blocks.AIR.defaultBlockState());
                });
                // Under water: flooding drains only then, so the gauge is at its widest.
                singleplayer.getServer().runOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    player.level().setBlock(player.blockPosition(), Blocks.WATER.defaultBlockState(), 3);
                    player.level().setBlock(player.blockPosition().above(), Blocks.WATER.defaultBlockState(), 3);
                });
                ClientWait.until(
                        context,
                        "the gauge of a wet suit",
                        client -> SuitGaugeHud.gauge(client)
                                .filter(gauge -> gauge.axes().getString().contains("FLOOD"))
                                .isPresent());
                ClientWait.until(
                        context,
                        "no block in reach",
                        client -> client.hitResult != null && client.hitResult.getType() == HitResult.Type.MISS);
                context.waitTicks(5); // tick-wait: the readout of the block that was there goes
                refill(singleplayer);
                panelStills(context, "t01_road", "on-foot");
                refill(singleplayer);
                panelStills(context, "t17", "on-foot");
                worstCaseStills(context, singleplayer);
                readoutStills(context, singleplayer);
            } finally {
                EvidencePins.reset();
            }
        }
    }

    /**
     * t01_road and t17 as the client test's worst case has them: the longest key names, the widest names and the
     * joiner's line.
     */
    private void worstCaseStills(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        context.runOnClient(client -> {
            bind(TransmissionDismissKeys.DISMISS, InputConstants.getKey("key.keyboard.right.control"));
            bind(TransmissionLogKeys.OPEN, InputConstants.getKey("key.keyboard.keypad.enter"));
        });
        try {
            for (String transmission : List.of("t01_road", "t17")) {
                refill(singleplayer);
                panelStills(
                        context,
                        Payloads.transmission(
                                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, transmission),
                                "\uFF37".repeat(CharterTuning.DEFAULT.maxNameLength()),
                                "W".repeat(16),
                                99),
                        "worst");
            }
        } finally {
            context.runOnClient(client -> {
                bind(TransmissionDismissKeys.DISMISS, TransmissionDismissKeys.DISMISS.getDefaultKey());
                bind(TransmissionLogKeys.OPEN, TransmissionLogKeys.OPEN.getDefaultKey());
            });
        }
    }

    /** t01_road with the block readout up, over a rock the hand cannot dig: what takes the room under the panel. */
    private void readoutStills(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            BlockPos ahead = BlockPos.containing(
                    player.getEyePosition().add(player.getLookAngle().scale(2)));
            player.level().setBlock(ahead, Blocks.STONE.defaultBlockState(), 3);
        });
        ClientWait.until(
                context,
                "a block in reach",
                client -> client.hitResult != null && client.hitResult.getType() == HitResult.Type.BLOCK);
        context.waitTicks(5); // tick-wait: its readout comes up
        refill(singleplayer);
        panelStills(context, "t01_road", "readout");
    }

    private static void bind(KeyMapping mapping, InputConstants.Key key) {
        mapping.setKey(key);
        KeyMapping.resetMapping();
    }

    private static void refill(TestSingleplayerContext singleplayer) {
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .setAttached(SuitRegistry.SUIT, Versioned.of(SuitState.full())));
    }

    /** {@code transmission} fully typed at GUI scale 2 in the default window and in one of 640 x 480 (320 x 240). */
    private void panelStills(ClientGameTestContext context, String transmission, String where) {
        panelStills(
                context,
                Payloads.transmission(
                        Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, transmission), "Clear Crew", "Director"),
                where);
    }

    private void panelStills(ClientGameTestContext context, TransmissionPayload payload, String where) {
        String transmission = payload.transmission().getPath();
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            client.gui.hud.setOverlayMessage(Component.empty(), false);
            TransmissionOverlay.reset();
            TransmissionOverlay.enqueue(payload);
        });
        ClientWait.until(context, transmission + " typed out", client -> TransmissionOverlay.typed());
        for (int[] window : new int[][] {{854, 480}, {640, 480}}) {
            context.getInput().resizeWindow(window[0], window[1]);
            context.waitTicks(2); // tick-wait: the frame after the resize lays the GUI out again
            resizedStill(context, "transmission-" + transmission + "-" + where + "-" + window[0] / 2);
        }
        context.getInput().resizeWindow(854, 480);
        context.runOnClient(client -> TransmissionOverlay.reset());
    }
}
