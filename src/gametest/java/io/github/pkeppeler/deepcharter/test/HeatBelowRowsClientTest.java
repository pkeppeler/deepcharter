package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HardRockTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.suit.HeatBelow;
import io.github.pkeppeler.deepcharter.test.mixin.ChatComponentTestAccess;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.TierRefusal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for #2804: the two lines over the breach to layer 6 stand whole in the closed chat of the smallest
 * GUI, 320 x 240, whatever the pod and the suit lack. Every pair of their endings is put in chat and its rows counted.
 */
public class HeatBelowRowsClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getServer().runOnServer(HeatBelowRowsClientTest::seatInAHauler);
            ClientWait.until(
                    context,
                    "the pilot in the Hauler",
                    client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
            context.getInput().resizeWindow(640, 480);
            ClientWait.until(
                    context,
                    "the 320 x 240 GUI",
                    client -> client.getWindow().getGuiScaledWidth() == 320
                            && client.getWindow().getGuiScaledHeight() == 240);
            // Chat narrows to clear the cockpit's plate, as the pilot over the last crust has it.
            ClientWait.until(
                    context,
                    "chat narrowed by the plate",
                    client -> ((ChatComponentTestAccess) client.gui.hud.getChat()).deepcharter$width() < 200);
            context.waitTicks(100); // tick-wait: what the boarding brings is said and gone before chat is counted
            context.runOnClient(HeatBelowRowsClientTest::everyPairFits);
            // The longest pair for a pod that lacks both parts, as it stands on screen.
            context.runOnClient(client -> say(client, needsBoth(), suit(0)));
            context.waitTicks(5); // tick-wait: the lines are drawn on the next frames
            context.takeScreenshot("over-the-breach-320x240");
        }
    }

    // seats-pod: seats the pilot in a pod on the surface, where no seat waits on the light
    private static void seatInAHauler(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        player.setPermanentlyInvulnerable(true);
        PodEntity hauler = TestEntities.create(PodRegistry.HAULER, player.level());
        hauler.setPos(player.position().add(0, 1, 0));
        player.level().addFreshEntity(hauler); // arrived-ok: beside the player, where they have stood since they joined
        for (ComponentTrack track : ComponentTrack.values()) {
            if (hauler.chassis().takes(track)) {
                ScannerPods.fit(server, player, hauler, track, Math.min(track.maxTier(), 3));
            }
        }
        hauler.setFuel(100f);
        hauler.setHull(hauler.maxHull());
        require(player.startRiding(hauler), "the pilot could not board");
    }

    private static void everyPairFits(Minecraft client) {
        int radiator = ComponentTrack.RADIATOR.maxTier();
        int drill = HardRockTuning.DEFAULT.scoriaTier();
        Component roomier = TierRefusal.chassisName(
                Chassis.smallestTaking(ComponentTrack.RADIATOR, radiator).orElseThrow());
        Map<String, Component> pods = new LinkedHashMap<>();
        pods.put("no pod", pod("no_pod", radiator, drill));
        pods.put("needs both", needsBoth());
        pods.put("needs the drill", pod("needs", drill, line("drill")));
        pods.put("needs the radiator", pod("needs", radiator, line("radiator")));
        pods.put("fitted", pod("fitted"));
        pods.put("too small", pod("too_small", radiator, roomier));
        pods.put("too small, no drill", pod("too_small_drill", radiator, roomier, drill));
        Map<String, Component> suits = new LinkedHashMap<>();
        suits.put("suit fitted", line("suit_fitted", HeatBelow.heat()));
        suits.put("suit short", suit(0));
        int page = client.gui.hud.getChat().getLinesPerPage();
        require(page == 10, "the closed chat shows ten rows, not " + page);
        List<String> over = new ArrayList<>();
        pods.forEach((podName, pod) -> suits.forEach((suitName, suit) -> {
            int rows = say(client, pod, suit);
            if (rows > page) {
                over.add(podName + " with " + suitName + ": " + rows + " rows");
            }
        }));
        require(over.isEmpty(), "rows off the screen: " + over);
    }

    /** Puts the two lines in an empty chat and answers how many rows they take. */
    private static int say(Minecraft client, Component pod, Component suit) {
        ChatComponent chat = client.gui.hud.getChat();
        chat.clearMessages(false);
        chat.addClientSystemMessage(pod);
        chat.addClientSystemMessage(suit);
        return ((ChatComponentTestAccess) chat).deepcharter$trimmedMessages().size();
    }

    private static Component needsBoth() {
        return pod("needs_both", ComponentTrack.RADIATOR.maxTier(), HardRockTuning.DEFAULT.scoriaTier());
    }

    private static Component pod(String ending, Object... with) {
        return line("pod", HeatBelow.lavaTimes(), line(ending, with));
    }

    private static Component suit(int held) {
        return line("suit", HeatBelow.heat(), held, Component.translatable("hud.deepcharter.suit.track.heat"));
    }

    private static Component line(String name, Object... with) {
        return Component.translatable("deepcharter.suit.heat_below." + name, with);
    }
}
