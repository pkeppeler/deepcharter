package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import io.github.pkeppeler.deepcharter.client.pod.SonarHud;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;

/**
 * The cases of {@link ChatClearsHudFirstPersonClientTest} in third person, and chat back in vanilla's place once the
 * scope goes. A class of its own because each view takes a good half of a client shard (#2780).
 */
public class ChatClearsHudThirdPersonClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        ChatClearsHudFirstPersonClientTest.checkView(
                context, CameraType.THIRD_PERSON_BACK, two -> pilotGetsOff(context, two));
    }

    /**
     * The pilot gets off and the navigator, alone, is the pilot (there is no navigator alone): the scope goes, and chat
     * is back in vanilla's place, clear of the plate.
     */
    private static void pilotGetsOff(ClientGameTestContext context, TwoPlayerServer two) {
        two.server().runOnServer(server -> two.mock().player().stopRiding());
        ClientWait.until(
                context, "the scope gone", client -> SonarHud.frame(client).isEmpty());
        for (int[] window : ChatClearsHudFirstPersonClientTest.WINDOWS) {
            context.getInput().resizeWindow(window[0], window[1]);
            context.runOnClient(client -> {
                client.gui.hud.getChat().clearMessages(false);
                client.gui
                        .hud
                        .getChat()
                        .addClientSystemMessage(Component.translatable(ChatClearsHudFirstPersonClientTest.LISTENERS));
            });
            context.waitTicks(3); // tick-wait: as in check()
            context.runOnClient(client -> {
                require(ChatKeepsClear.shift() == 0, "chat stayed moved by " + ChatKeepsClear.shift());
                ChatClearsHudFirstPersonClientTest.requireClearOfPlate(
                        client, ChatComponent.DisplayMode.BACKGROUND, "the pilot's seat");
            });
        }
    }
}
