package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.requireNavigator;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.SonarHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.mixin.ChatComponentTestAccess;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.LimpetScene;
import io.github.pkeppeler.deepcharter.test.support.ListenerScene;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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

    private static final Logger LOGGER = LoggerFactory.getLogger(ChatClearsHudClientTest.class);

    private static final String SUGGESTED = "/deepcharter charter";
    private static final String PRESS = "answer the crew here";
    /** Chat's own width and scale settings: the narrowest, under and over the hint's readable width, and half size. */
    private static final double[][] CHAT_SETTINGS = {{40, 1.0}, {152, 1.0}, {208, 1.0}, {152, 0.5}};
    /**
     * The parts that share rows with vanilla's chat and do not move it, each with why. Any other registered part found
     * there fails the test until chat is moved beside it ({@link HudKeepClear#register(HudKeepClear.Source,
     * HudKeepClear.Source)}) or a reason is written here.
     */
    private static final Map<String, String> NOT_BESIDE = Map.of(
            "held item name",
                    "centred over the hotbar, where vanilla's chat draws over it too, and gone in two seconds",
            "objective line", "centred along the top, where only the opened chat's tallest page reaches, as on main");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<String> problems = new ArrayList<>();
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            board(context, two);
            problems.addAll(chatSettings(context));
            keepsItsPlaceWithoutPower(context, two);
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
            pilotGetsOff(context, two);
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
            chat.addClientSystemMessage(Component.literal(PRESS)
                    .withStyle(style -> style.withClickEvent(new ClickEvent.SuggestCommand(SUGGESTED))));
        });
        context.getInput().pressKey(options -> options.keyChat);
        ClientWait.screen(context, ChatScreen.class);
        context.waitTicks(3); // tick-wait: the open chat draws its taller page
        List<HudKeepClear.Rect> fills =
                context.computeOnClient(client -> fills(client, ChatComponent.DisplayMode.FOREGROUND));
        HudKeepClear.Rect row = fills.getFirst();
        require(row.x() > 0, "chat is not moved beside the scope: " + row);
        int[] cursor = context.computeOnClient(client -> {
            // A few pixels short of the text's right end, where the text would not be had it not moved.
            int textWidth = client.font.width(PRESS);
            int at = row.x() + 4 + textWidth - 3;
            require(at > 4 + textWidth, "the click at " + at + " is not past where unmoved text ends, " + textWidth);
            return new int[] {
                at * client.getWindow().getGuiScale(),
                (row.y() + row.height() / 2) * client.getWindow().getGuiScale()
            };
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
        List<String> found = new ArrayList<>(context.computeOnClient(client -> unlisted(client, where)));
        found.addAll(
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
                .filter(part -> part.x() < guiWidth / 2 && !NOT_BESIDE.containsKey(part.what()))
                .toList();
    }

    /** Each of {@code parts} that something chat fills shares a pixel with, with what chat fills there. */
    private static List<String> covered(
            Minecraft client, List<HudKeepClear.Rect> parts, ChatComponent.DisplayMode mode, String where) {
        List<HudKeepClear.Rect> fills = fills(client, mode);
        require(!fills.isEmpty(), where + ": chat drew nothing");
        List<String> found = new ArrayList<>();
        int bound = furthestRight(
                client, fills.stream().mapToInt(HudKeepClear.Rect::x).min().orElseThrow());
        fills.stream()
                .filter(fill -> fill.right() > bound)
                .findFirst()
                .ifPresent(fill -> found.add(where + ": " + fill + " reaches past " + bound));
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

    /**
     * How far right chat may reach, drawn from {@code left}: in vanilla's place, where vanilla's would end; moved,
     * there or at the end of the readable width, the further, and on the screen.
     */
    private static int furthestRight(Minecraft client, int left) {
        double scale = client.options.chatScale().get();
        int width = ChatComponent.getWidth(client.options.chatWidth().get());
        if (left == 0) {
            return across(width, scale);
        }
        return Math.min(
                Math.max(across(width, scale), left + across(needed(client), scale)),
                client.getWindow().getGuiScaledWidth());
    }

    /** The width of the backdrop of chat wrapped to {@code width} at {@code scale}, as vanilla fills it. */
    private static int across(int width, double scale) {
        return (int) Math.ceil(scale * (Math.ceil(width / scale) + 12));
    }

    /** The narrowest chat moved beside a panel may wrap, in GUI pixels. */
    static int needed(Minecraft client) {
        return Math.min(ChatComponent.getWidth(client.options.chatWidth().get()), (int)
                Math.round(CockpitLook.current().chatReadable()
                        * client.options.chatScale().get()));
    }

    /** The registered parts in the rows of chat's tallest page that neither move chat nor are listed. */
    private static List<String> unlisted(Minecraft client, String where) {
        int guiWidth = client.getWindow().getGuiScaledWidth();
        int guiHeight = client.getWindow().getGuiScaledHeight();
        double scale = client.options.chatScale().get();
        int page = (int) Math.ceil(scale
                * ChatComponent.getHeight(Math.max(
                        client.options.chatHeightFocused().get(),
                        client.options.chatHeightUnfocused().get())));
        HudKeepClear.Rect column = new HudKeepClear.Rect(
                "chat",
                0,
                ChatKeepsClear.bottom(guiHeight) - page,
                across(ChatComponent.getWidth(client.options.chatWidth().get()), scale),
                page);
        Set<String> beside = HudKeepClear.besideChat(client, guiWidth, guiHeight).stream()
                .map(HudKeepClear.Rect::what)
                .collect(Collectors.toSet());
        return HudKeepClear.rects(client, guiWidth, guiHeight).stream()
                .filter(column::overlaps)
                .filter(part -> !beside.contains(part.what()) && !NOT_BESIDE.containsKey(part.what()))
                .map(part -> where + ": " + part + " shares chat's rows and does not move it")
                .toList();
    }

    /** The hint alone on the closed page, with the player's own narrow, wide and half size chat. */
    private static List<String> chatSettings(ClientGameTestContext context) {
        List<String> found = new ArrayList<>();
        double[] before = context.computeOnClient(client -> new double[] {
            client.options.chatWidth().get(), client.options.chatScale().get()
        });
        try {
            for (int[] window : WINDOWS) {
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
                        chat.addClientSystemMessage(Component.translatable(LISTENERS));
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
                .split(Component.translatable(LISTENERS), (int) Math.floor(width / scale))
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
        List<String> found =
                new ArrayList<>(covered(client, parts(client), ChatComponent.DisplayMode.BACKGROUND, where));
        if (ChatKeepsClear.width(width) < needed(client)) {
            found.add(where + ": chat wraps to " + ChatKeepsClear.width(width) + ", under " + needed(client));
        }
        if (rows > page && rowsOnMain <= page) {
            found.add(where + ": the hint takes " + rows + " rows of a page of " + page);
        }
        return found;
    }

    /** A pod that runs out of power turns the scope's title into its widest; chat stays where it was. */
    private static void keepsItsPlaceWithoutPower(ClientGameTestContext context, TwoPlayerServer two) {
        context.getInput().resizeWindow(WINDOWS[1][0], WINDOWS[1][1]);
        context.waitTicks(3); // tick-wait: as in check()
        int powered = context.computeOnClient(client -> ChatKeepsClear.shift());
        require(powered > 0, "chat is not moved beside the scope");
        two.server().runOnServer(server -> pod(two, ListenerScene.level(server)).setFuel(0f));
        ClientWait.until(
                context,
                "the listener off for want of power",
                client -> !PodListening.powered(TestEntities.vehicle(ClientSession.player(client), PodEntity.class)));
        context.waitTicks(3); // tick-wait: chat takes its place on the client tick
        int unpowered = context.computeOnClient(client -> ChatKeepsClear.shift());
        ScreenInk.shot(context, "chat-without-power");
        require(unpowered == powered, "chat moved from " + powered + " to " + unpowered + " as the power went");
        two.server().runOnServer(server -> {
            PodEntity pod = pod(two, ListenerScene.level(server));
            pod.setFuel(100f);
            pod.setStranded(false);
        });
        ClientWait.until(
                context,
                "the listener on again",
                client -> PodListening.powered(TestEntities.vehicle(ClientSession.player(client), PodEntity.class)));
    }

    private static PodEntity pod(TwoPlayerServer two, ServerLevel level) {
        return TestEntities.vehicle(real(two, level), PodEntity.class);
    }

    /**
     * The pilot gets off and the navigator, alone, is the pilot (there is no navigator alone): the scope goes, and chat
     * is back in vanilla's place, clear of the plate.
     */
    private static void pilotGetsOff(ClientGameTestContext context, TwoPlayerServer two) {
        two.server().runOnServer(server -> two.mock().player().stopRiding());
        ClientWait.until(
                context, "the scope gone", client -> SonarHud.frame(client).isEmpty());
        for (int[] window : WINDOWS) {
            context.getInput().resizeWindow(window[0], window[1]);
            context.runOnClient(client -> {
                client.gui.hud.getChat().clearMessages(false);
                client.gui.hud.getChat().addClientSystemMessage(Component.translatable(LISTENERS));
            });
            context.waitTicks(3); // tick-wait: as in check()
            context.runOnClient(client -> {
                require(ChatKeepsClear.shift() == 0, "chat stayed moved by " + ChatKeepsClear.shift());
                requireClearOfPlate(client, ChatComponent.DisplayMode.BACKGROUND, "the pilot's seat");
            });
        }
    }

    /** No pixel of chat in {@code mode} on the pod's plate, where one is up. */
    static void requireClearOfPlate(Minecraft client, ChatComponent.DisplayMode mode, String where) {
        int guiWidth = client.getWindow().getGuiScaledWidth();
        int guiHeight = client.getWindow().getGuiScaledHeight();
        CockpitHud.plate(client, guiWidth, guiHeight)
                .ifPresent(plate -> fills(client, mode).stream()
                        .filter(plate::overlaps)
                        .findFirst()
                        .ifPresent(fill -> {
                            throw new AssertionError(where + ": " + fill + " over " + plate);
                        }));
    }
}
