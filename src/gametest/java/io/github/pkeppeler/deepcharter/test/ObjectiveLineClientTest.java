package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;

/**
 * Client GameTest for #2202: the objective line reaches a new player on foot, stays clear of the HUD at the narrowest
 * GUI and of the cockpit in a seat, and the dismiss key hides it and shows it again.
 */
public class ObjectiveLineClientTest implements FabricClientGameTest {
    private static final int NARROW_WIDTH = 320;
    private static final int NARROW_HEIGHT = 240;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context,
                    "the objective line of a new player",
                    client -> ObjectiveHud.shown(client).isPresent());
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.runOnClient(client -> requirePlaced(client, "on foot"));
            context.runOnClient(client -> require(
                    ShippedHandbook.pages(client).stream().noneMatch(HandbookPage.ChapterText.class::isInstance),
                    "a new player's book holds no chapter page"));

            context.getInput().pressKey(TransmissionDismissKeys.DISMISS);
            context.waitTicks(2); // tick-wait: the key is consumed on the next client tick
            context.runOnClient(client -> require(ObjectiveHud.shown(client).isEmpty(), "Z hides the line"));
            context.getInput().pressKey(TransmissionDismissKeys.DISMISS);
            context.waitTicks(2); // tick-wait: the key is consumed on the next client tick
            context.runOnClient(client -> require(ObjectiveHud.shown(client).isPresent(), "Z shows it again"));

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                var pod = PodRegistry.POD.create(player.level(), EntitySpawnReason.COMMAND);
                if (pod == null) {
                    throw new AssertionError("no pod");
                }
                pod.setPos(player.getX(), player.getY(), player.getZ());
                player.level().addFreshEntity(pod);
                player.startRiding(pod);
            });
            ClientWait.until(
                    context,
                    "the player to be seated",
                    client -> CockpitHud.seated(client).isPresent());
            context.runOnClient(client -> requirePlaced(client, "seated"));
        }
    }

    /** The line has a box on the narrowest GUI, above the middle of the screen and clear of the cockpit. */
    private static void requirePlaced(Minecraft client, String when) {
        ClientSession.player(client);
        ObjectiveHud.Placed placed = ObjectiveHud.place(client, NARROW_WIDTH, NARROW_HEIGHT)
                .orElseThrow(() -> new AssertionError(when + ": the line has no room on a narrow GUI"));
        HudKeepClear.Rect box = placed.box();
        require(box.x() >= 0 && box.right() <= NARROW_WIDTH, when + ": the line is inside the GUI: " + box);
        CockpitHud.covers(client, NARROW_WIDTH, NARROW_HEIGHT)
                .forEach(rect -> require(!rect.overlaps(box), when + ": the line " + box + " covers " + rect));
    }
}
