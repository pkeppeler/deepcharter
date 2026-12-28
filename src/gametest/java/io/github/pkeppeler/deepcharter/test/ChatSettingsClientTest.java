package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.test.mixin.ChatComponentTestAccess;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ListenerScene;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Chat beside the sonar scope (#2731) under what {@link ChatClearsHudClientTest} leaves at its default: the player's
 * own narrow, wide and half size chat, where the Listeners' hint still fits the closed page, and a pod that runs out of
 * power, where chat stays where it was.
 */
public class ChatSettingsClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatSettingsClientTest.class);
    /** Chat's own width and scale settings: the narrowest, under and over the hint's readable width, and half size. */
    private static final double[][] CHAT_SETTINGS = {{40, 1.0}, {152, 1.0}, {208, 1.0}, {152, 0.5}};

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<String> problems = new ArrayList<>();
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            ChatClearsHudClientTest.board(context, two);
            problems.addAll(chatSettings(context));
            problems.addAll(movesOnlyOnceOpened(context));
            keepsItsPlaceWithoutPower(context, two);
        } finally {
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            context.getInput().resizeWindow(854, 480);
        }
        require(problems.isEmpty(), "chat beside the scope:\n  " + String.join("\n  ", problems));
    }

    /** The hint alone on the closed page, with the player's own narrow, wide and half size chat. */
    private static List<String> chatSettings(ClientGameTestContext context) {
        List<String> found = new ArrayList<>();
        double[] before = context.computeOnClient(client -> new double[] {
            client.options.chatWidth().get(), client.options.chatScale().get()
        });
        try {
            for (int[] window : ChatClearsHudClientTest.WINDOWS) {
                context.getInput().resizeWindow(window[0], window[1]);
                for (double[] setting : CHAT_SETTINGS) {
                    context.runOnClient(client -> {
                        TransmissionOverlay.reset();
                        client.gui.toastManager().clear();
                        client.gui.hud.setOverlayMessage(Component.empty(), false);
                        client.options.chatScale().set(setting[1]);
                        // Half a pixel over, so that vanilla's floor gives the width asked for.
                        client.options.chatWidth().set((setting[0] + 0.5 - 40) / 280.0);
                        ChatComponent chat = client.gui.hud.getChat();
                        chat.clearMessages(false);
                        chat.addClientSystemMessage(Component.translatable(ChatClearsHudClientTest.LISTENERS));
                    });
                    context.waitTicks(3); // tick-wait: as in check()
                    String where = "chat " + (int) setting[0] + " wide at scale " + setting[1] + ", " + window[0] / 2
                            + " x " + window[1] / 2;
                    ScreenInk.shot(
                            context,
                            "chat-setting-" + window[0] / 2 + "-" + (int) setting[0] + "-" + (int) (setting[1] * 100));
                    found.addAll(context.computeOnClient(client -> settingProblems(client, where)));
                }
            }
        } finally {
            context.runOnClient(client -> {
                client.options.chatWidth().set(before[0]);
                client.options.chatScale().set(before[1]);
            });
        }
        return found;
    }

    private static List<String> settingProblems(Minecraft client, String where) {
        double scale = client.options.chatScale().get();
        int width = ChatComponent.getWidth(client.options.chatWidth().get());
        ChatComponent chat = client.gui.hud.getChat();
        int rows =
                ((ChatComponentTestAccess) chat).deepcharter$trimmedMessages().size();
        int page = chat.getLinesPerPage();
        int rowsOnMain = client.font
                .split(Component.translatable(ChatClearsHudClientTest.LISTENERS), (int) Math.floor(width / scale))
                .size();
        LOGGER.info(
                "[chat-beside] {}: moved {}, wraps to {} of {}, hint {} rows of {} (vanilla's place: {})",
                where,
                ChatKeepsClear.shift(),
                ChatKeepsClear.width(width),
                width,
                rows,
                page,
                rowsOnMain);
        List<String> found = new ArrayList<>(ChatClearsHudClientTest.covered(
                client, ChatClearsHudClientTest.parts(client), ChatComponent.DisplayMode.BACKGROUND, where));
        if (ChatKeepsClear.width(width) < ChatClearsHudClientTest.needed(client)) {
            found.add(where + ": chat wraps to " + ChatKeepsClear.width(width) + ", under "
                    + ChatClearsHudClientTest.needed(client));
        }
        if (rows > page && rowsOnMain <= page) {
            found.add(where + ": the hint takes " + rows + " rows of a page of " + page);
        }
        return found;
    }

    /** A pod that runs out of power turns the scope's title into its widest; chat stays where it was. */
    private static void keepsItsPlaceWithoutPower(ClientGameTestContext context, TwoPlayerServer two) {
        context.getInput().resizeWindow(ChatClearsHudClientTest.WINDOWS[1][0], ChatClearsHudClientTest.WINDOWS[1][1]);
        context.waitTicks(3); // tick-wait: as in check()
        int powered = context.computeOnClient(client -> ChatKeepsClear.shift());
        require(powered > 0, "chat is not moved beside the scope");
        two.server()
                .runOnServer(server -> ChatClearsHudClientTest.pod(two, ListenerScene.level(server))
                        .setFuel(0f));
        ClientWait.until(
                context,
                "the listener off for want of power",
                client -> !PodListening.powered(TestEntities.vehicle(ClientSession.player(client), PodEntity.class)));
        context.waitTicks(3); // tick-wait: chat takes its place on the client tick
        int unpowered = context.computeOnClient(client -> ChatKeepsClear.shift());
        ScreenInk.shot(context, "chat-without-power");
        require(unpowered == powered, "chat moved from " + powered + " to " + unpowered + " as the power went");
        two.server().runOnServer(server -> {
            PodEntity pod = ChatClearsHudClientTest.pod(two, ListenerScene.level(server));
            pod.setFuel(100f);
            pod.setStranded(false);
        });
        ClientWait.until(
                context,
                "the listener on again",
                client -> PodListening.powered(TestEntities.vehicle(ClientSession.player(client), PodEntity.class)));
    }

    /**
     * At GUI scale 1 the default window is high enough that the closed page lies under the scope and only the opened
     * one reaches it: closed chat stays in vanilla's place, and opening it moves it clear.
     */
    private static List<String> movesOnlyOnceOpened(ClientGameTestContext context) {
        context.getInput().resizeWindow(854, 480);
        int scale = context.computeOnClient(client -> client.options.guiScale().get());
        try {
            context.runOnClient(client -> {
                client.options.guiScale().set(1);
                client.gui.hud.getChat().clearMessages(false);
                for (int line = 0; line < 40; line++) {
                    client.gui.hud.getChat().addClientSystemMessage(Component.literal("shift " + line));
                }
            });
            ClientWait.until(
                    context, "GUI scale 1", client -> client.getWindow().getGuiScale() == 1);
            context.waitTicks(3); // tick-wait: chat takes its place on the client tick
            int closed = context.computeOnClient(client -> ChatKeepsClear.shift());
            require(closed == 0, "closed chat under the scope's rows moved by " + closed);
            List<HudKeepClear.Rect> parts = context.computeOnClient(ChatClearsHudClientTest::parts);
            context.getInput().pressKey(options -> options.keyChat);
            ClientWait.screen(context, ChatScreen.class);
            context.waitTicks(3); // tick-wait: as above
            int opened = context.computeOnClient(client -> ChatKeepsClear.shift());
            require(opened > 0, "the opened chat reaches the scope and did not move");
            ScreenInk.shot(context, "chat-opened-moves");
            List<String> found = context.computeOnClient(client -> ChatClearsHudClientTest.covered(
                    client, parts, ChatComponent.DisplayMode.FOREGROUND, "GUI scale 1, chat opened"));
            context.setScreen(() -> null);
            return found;
        } finally {
            context.runOnClient(client -> client.options.guiScale().set(scale));
        }
    }
}
