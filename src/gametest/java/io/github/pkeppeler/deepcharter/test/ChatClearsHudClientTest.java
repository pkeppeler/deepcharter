package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.requireNavigator;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.pod.SonarHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.LimpetScene;
import io.github.pkeppeler.deepcharter.test.support.ListenerScene;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Chat shares no pixel with any HUD part that registers with {@link HudKeepClear} on its side of the screen (#2731), in
 * the navigator's seat with the widest sonar scope: first and third person, the default window and a 320 x 240 GUI,
 * the Listeners' once-told text alone and as many rows as the game shows by itself, closed and opened with T. The
 * chat is read from what vanilla's own {@code ChatComponent} fills, so a part new to that side of the screen fails
 * here by name until chat is kept clear of it. {@link OperatorSeatClientTest} runs the same cases from the operator's
 * seat.
 */
public class ChatClearsHudClientTest implements FabricClientGameTest {
    /** The default window, and the one that gives a 320 x 240 GUI. */
    private static final int[][] WINDOWS = {{854, 480}, {640, 480}};

    private static final String LISTENERS = "creature.deepcharter.listener_first";
    /** More messages than any page of chat holds. */
    private static final int FULL_CHAT = 40;

    private static final String SUGGESTED = "/deepcharter charter";
    /**
     * The parts left out, each for a reason: both hang in the middle of the screen, not on chat's side, where vanilla's
     * chat draws over them too. The held item's name is over the hotbar and gone in two seconds. The objective line is
     * along the top, where only the opened chat's tallest page reaches, for as long as the player holds chat open.
     */
    private static final Set<String> LEFT_OUT = Set.of("held item name", "objective line");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<String> problems = new ArrayList<>();
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            board(context, two);
            for (CameraType camera : new CameraType[] {CameraType.FIRST_PERSON, CameraType.THIRD_PERSON_BACK}) {
                context.runOnClient(client -> client.options.setCameraType(camera));
                for (int[] window : WINDOWS) {
                    context.getInput().resizeWindow(window[0], window[1]);
                    for (boolean full : new boolean[] {false, true}) {
                        problems.addAll(check(context, "sonar scope", camera, window, full));
                    }
                    clickLands(context);
                }
            }
        } finally {
            context.setScreen(() -> null);
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.FIRST_PERSON);
                client.gui.hud.getChat().clearMessages(false);
            });
            context.getInput().resizeWindow(854, 480);
        }
        require(problems.isEmpty(), "chat covers parts of the HUD:\n  " + String.join("\n  ", problems));
    }

    /** A click on a moved line in the opened chat lands on it: chat's clickable text moved with what it draws. */
    private static void clickLands(ClientGameTestContext context) {
        context.runOnClient(client -> {
            ChatComponent chat = client.gui.hud.getChat();
            chat.clearMessages(false);
            chat.addClientSystemMessage(Component.literal("press here to answer the crew")
                    .withStyle(style -> style.withClickEvent(new ClickEvent.SuggestCommand(SUGGESTED))));
        });
        context.getInput().pressKey(options -> options.keyChat);
        ClientWait.screen(context, ChatScreen.class);
        context.waitTicks(3); // tick-wait: the open chat draws its taller page
        List<HudKeepClear.Rect> fills =
                context.computeOnClient(client -> fills(client, ChatComponent.DisplayMode.FOREGROUND));
        HudKeepClear.Rect row = fills.getFirst();
        require(row.x() > 0, "chat is not moved beside the scope: " + row);
        int[] cursor = context.computeOnClient(client -> new int[] {
            (row.x() + 20) * client.getWindow().getGuiScale(),
            (row.y() + row.height() / 2) * client.getWindow().getGuiScale()
        });
        context.getInput().setCursorPos(cursor[0], cursor[1]);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ClientWait.until(
                context,
                "the line's command in the chat's input box",
                client -> client.gui.screen() instanceof ChatScreen screen
                        && screen.children().stream()
                                .anyMatch(child -> child instanceof EditBox box
                                        && box.getValue().equals(SUGGESTED)));
        // Closing keeps what is typed as a draft, which the next case's open chat would show.
        context.runOnClient(
                client -> Objects.requireNonNull(client.gui.screen(), "the chat is open").children().stream()
                        .filter(EditBox.class::isInstance)
                        .forEach(box -> ((EditBox) box).setValue("")));
        context.setScreen(() -> null);
    }

    private static void board(ClientGameTestContext context, TwoPlayerServer two) {
        two.server().runOnServer(server -> {
            ServerLevel level = ListenerScene.level(server);
            ListenerScene.build(level);
            Vec3 at = ListenerScene.at(0, 0, -5);
            real(two, level).teleportTo(level, at.x, at.y, at.z, Set.of(), 0f, 0f, true);
            two.mock().teleportTo(level, at, 0f, 0f);
        });
        ClientWait.chunksAround(context, ListenerScene.X, ListenerScene.Z, ListenerScene.HALF);
        ClientWait.lightSettled(
                context, two.server(), ListenerScene.LAYER, ListenerScene.X, ListenerScene.Z, ListenerScene.HALF);
        ClientWait.arrived(context, two.server());
        two.server().runOnServer(server -> {
            ServerLevel level = ListenerScene.level(server);
            ServerPlayer real = real(two, level);
            Charters.found(server, two.mock().player().getUUID(), "Lattice Hands")
                    .ifPresent(refusal -> {
                        throw new AssertionError("no charter: " + refusal);
                    });
            LimpetScene.signOn(server, two.mock().player(), real);
            ListenerScene.pod(
                    level,
                    PodRegistry.PROSPECTOR,
                    Map.of(ComponentTrack.HULL, 3, ComponentTrack.SONAR_BURST, 1, ComponentTrack.LISTENER, 1),
                    two.mock().player(),
                    real);
        });
        ClientWait.until(
                context,
                "the sonar scope on the navigator's screen",
                client -> SonarHud.frame(client).isPresent());
        requireNavigator(context);
    }

    private static ServerPlayer real(TwoPlayerServer two, ServerLevel level) {
        return level.getServer().getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
    }

    /** One case, with the part {@code must} up: the chat closed, then opened with T. */
    static List<String> check(
            ClientGameTestContext context, String must, CameraType camera, int[] window, boolean full) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
            // The line that says how to dismount is up for the first seconds in a seat, and is not what is judged here.
            client.gui.hud.setOverlayMessage(Component.empty(), false);
            ChatComponent chat = client.gui.hud.getChat();
            chat.clearMessages(false);
            if (full) {
                for (int line = 0; line < FULL_CHAT; line++) {
                    chat.addClientSystemMessage(Component.literal("Lattice Hands, shift " + line));
                }
            }
            chat.addClientSystemMessage(Component.translatable(LISTENERS));
        });
        context.waitTicks(3); // tick-wait: the GUI takes a new window size, and chat rewraps on the client tick
        String where = camera + ", " + window[0] / 2 + " x " + window[1] / 2 + (full ? ", full chat" : ", one message");
        String shot = "chat-hud-" + must.replace(' ', '-') + "-" + window[0] / 2 + (full ? "-full" : "")
                + (camera.isFirstPerson() ? "" : "-third-person");
        List<HudKeepClear.Rect> parts = context.computeOnClient(ChatClearsHudClientTest::parts);
        require(
                parts.stream().anyMatch(part -> part.what().equals(must)),
                where + ": the " + must + " is not up: " + parts);
        ScreenInk.shot(context, shot);
        List<String> found = new ArrayList<>(
                context.computeOnClient(client -> covered(client, parts, ChatComponent.DisplayMode.BACKGROUND, where)));
        context.getInput().pressKey(options -> options.keyChat);
        ClientWait.screen(context, ChatScreen.class);
        context.waitTicks(3); // tick-wait: the open chat draws its taller page
        ScreenInk.shot(context, shot + "-open");
        found.addAll(context.computeOnClient(
                client -> covered(client, parts, ChatComponent.DisplayMode.FOREGROUND, where + ", chat open")));
        context.setScreen(() -> null);
        return found;
    }

    /** The registered parts that start on chat's side of the screen, as drawn now with no screen open. */
    private static List<HudKeepClear.Rect> parts(Minecraft client) {
        int guiWidth = client.getWindow().getGuiScaledWidth();
        int guiHeight = client.getWindow().getGuiScaledHeight();
        return HudKeepClear.rects(client, guiWidth, guiHeight).stream()
                .filter(part -> part.x() < guiWidth / 2 && !LEFT_OUT.contains(part.what()))
                .toList();
    }

    /** Each of {@code parts} that something chat fills shares a pixel with, with what chat fills there. */
    private static List<String> covered(
            Minecraft client, List<HudKeepClear.Rect> parts, ChatComponent.DisplayMode mode, String where) {
        List<HudKeepClear.Rect> fills = fills(client, mode);
        require(!fills.isEmpty(), where + ": chat drew nothing");
        List<String> found = new ArrayList<>();
        for (HudKeepClear.Rect part : parts) {
            fills.stream()
                    .filter(part::overlaps)
                    .findFirst()
                    .ifPresent(fill -> found.add(where + ": " + fill + " over " + part));
        }
        return found;
    }

    /** What vanilla's chat fills now in {@code mode}: its lines' backdrops and tags. */
    private static List<HudKeepClear.Rect> fills(Minecraft client, ChatComponent.DisplayMode mode) {
        return DrawnText.frame(graphics -> client.gui
                        .hud
                        .getChat()
                        .extractRenderState(graphics, client.font, client.gui.hud.getGuiTicks(), -1, -1, mode, false))
                .fills()
                .stream()
                .map(fill -> new HudKeepClear.Rect(
                        "chat",
                        fill.box().x(),
                        fill.box().y(),
                        fill.box().width(),
                        fill.box().height()))
                .toList();
    }
}
