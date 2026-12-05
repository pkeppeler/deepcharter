package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "chat-clears-plate" (#1888): at 854x480 and GUI scale 2, a pod with a dry tier 1 coolant rack in
 * the heat shield scenarios' stone room has lava poured round it. The plate lights HULL BURNING and COOLANT DRY, and
 * the first lava burn's line arrives in chat at the same moment; the still shows both, chat wrapped short of the plate.
 * Then a burst of four crew lines on top of it ({@code -burst}), and chat open with its input box ({@code -open}).
 */
public class ChatClearsPlateScenario extends EvidenceScenario {
    private static final int X = PodHeatShieldScenario.X;
    private static final int Z = PodHeatShieldScenario.Z;
    private static final int FLOOR_Y = PodHeatShieldScenario.FLOOR_Y;
    private static final float LOOK_DOWN = 25f;
    /** Client ticks for vanilla's dismount hint in the action bar to fade, so the still shows chat and the plate. */
    private static final int HINT_FADE_TICKS = 70;
    /** Lines a crew sends while the pilot burns, long and short. */
    private static final String[] CREW_CHAT = {
        "<Player1> you're in lava, get up off the floor",
        "<Player2> no coolant? load it at the pump next time, it's cheap",
        "<Player1> ok",
        "<Player3> I'm at the hangar with the tug if the hull goes, say where you are",
    };

    @Override
    protected String name() {
        return "chat-clears-plate";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        context.getInput().resizeWindow(854, 480);
        context.runOnClient(client -> client.options.guiScale().set(2));
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                PodHeatShieldScenario.carveRoom(one, FLOOR_Y);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, X, FLOOR_Y, Z, Set.of(), 0, LOOK_DOWN, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, 6);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(X, FLOOR_Y, Z);
                one.addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, ComponentTrack.COOLANT, 1);
                PodCoolant.setQuenches(pod, 0);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                ClientSession.player(client).setXRot(LOOK_DOWN);
            });
            tickFrames(context, HINT_FADE_TICKS);
            // Founding the charter queued the employer's transmission, step toasts and chat; only the burn's line is
            // wanted here.
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
                client.gui.hud.getChat().clearMessages(false);
            });
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                for (int x = X - 2; x <= X + 1; x++) {
                    for (int z = Z - 2; z <= Z + 1; z++) {
                        one.setBlock(new BlockPos(x, FLOOR_Y, z), Blocks.LAVA.defaultBlockState(), 3);
                    }
                }
            });
            ClientWait.until(context, "COOLANT DRY on the plate", ChatClearsPlateScenario::showsDry);
            tickFrames(context, 5);
            screenshot(context, "chat-clears-plate");

            // A burst of crew chat on top of the burn's line: chat grows up the screen, still short of the plate.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                for (String line : CREW_CHAT) {
                    player.sendSystemMessage(Component.literal(line));
                }
            });
            tickFrames(context, 5);
            screenshot(context, "chat-clears-plate-burst");

            // Chat open, its input box along the bottom: the same narrower wrap, and the plate over none of it.
            context.setScreen(() -> new ChatScreen("", false));
            tickFrames(context, 5);
            screenshot(context, "chat-clears-plate-open");
            context.setScreen(() -> null);
        }
    }

    private static boolean showsDry(Minecraft client) {
        return ClientSession.player(client).getVehicle() instanceof PodEntity pod
                && PodStatusHud.readout(ClientSession.player(client), pod).stream()
                        .anyMatch(line -> line.text().getContents() instanceof TranslatableContents contents
                                && contents.getKey().equals("hud.deepcharter.pod.coolant_dry"));
    }
}
