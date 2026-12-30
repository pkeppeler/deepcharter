package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.OperatorHud;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.pod.SonarHud;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear.Rect;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.test.mixin.ChatComponentTestAccess;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.DrawnText.Drawn;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest on a real dedicated server (#2164): two mock players take a Badger's pilot's and navigator's seats
 * and the real client boards third, so it is the operator. The operator's panel shows, and the sonar scope does not;
 * every line it draws lies inside its box, and the
 * box stays on the screen and clear of every other part of the HUD, at the default GUI and the game's smallest, and
 * chat stays clear of it as it does of the sonar scope ({@link ChatClearsHudFirstPersonClientTest}).
 */
public class OperatorSeatClientTest implements FabricClientGameTest {
    private static final String CRACK_ABOARD = "deepcharter.pod.lining.crack_aboard";
    private static final Logger LOGGER = LoggerFactory.getLogger(OperatorSeatClientTest.class);
    private static final String NAVIGATOR = "MockNavigator";
    /**
     * The windows the panel is checked at, each at GUI scale 2: the default (a 427 x 240 GUI) and the game's
     * smallest GUI (320 x 240).
     */
    private static final int[][] WINDOWS = {{854, 480}, {640, 480}};

    private static final int GUI_SCALE = 2;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            two.server().runOnServer(server -> SonarHudClientTest.buildSite(server.overworld(), two));
            ClientWait.chunksAround(
                    context, SonarHudClientTest.X, SonarHudClientTest.Z, SonarHudClientTest.SITE_RADIUS);
            ClientWait.lightSettled(
                    context,
                    two.server(),
                    TestLayers.SURFACE,
                    SonarHudClientTest.X,
                    SonarHudClientTest.Z,
                    SonarHudClientTest.SITE_RADIUS);
            MockPlayer[] navigator = {null};
            try {
                int podId = two.server().computeOnServer(server -> {
                    navigator[0] = MockPlayers.join(
                            server,
                            NAVIGATOR,
                            server.overworld(),
                            two.mock().player().position());
                    return board(server.overworld(), two, navigator[0]);
                });
                ClientWait.until(
                        context,
                        "the client riding the Badger as its operator, third aboard",
                        client -> client.player != null
                                && client.player.getVehicle() instanceof PodEntity pod
                                && pod.getId() == podId
                                && pod.getPassengers().size() == 3
                                && PodSeat.isOperator(pod, client.player));
                ClientWait.until(context, "the operator's panel", OperatorHud::shown);
                context.runOnClient(client -> require(
                        SonarHud.frame(client).isEmpty(), "the operator sees no sonar scope: that is the navigator's"));
                context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
                try {
                    for (int[] window : WINDOWS) {
                        context.getInput().resizeWindow(window[0], window[1]);
                        context.waitTicks(2); // tick-wait: the GUI takes the new window size on the next frame
                        context.runOnClient(client -> expectThePanelFits(client, GUI_SCALE));
                    }
                    context.takeScreenshot("operator-seat-panel");
                    List<String> problems = new ArrayList<>();
                    for (int[] window : WINDOWS) {
                        context.getInput().resizeWindow(window[0], window[1]);
                        for (boolean full : new boolean[] {false, true}) {
                            problems.addAll(ChatClearsHudFirstPersonClientTest.check(
                                    context, "operator panel", CameraType.FIRST_PERSON, window, full));
                        }
                    }
                    require(problems.isEmpty(), "chat covers parts of the HUD:\n  " + String.join("\n  ", problems));
                    hintLeavesTheCrosshair(context);
                    theActionBarLineStaysPutWhileItsChatGoes(context);
                    theActionBarStepsAsideForNoRowNobodyDraws(context);
                    alone(context, two, navigator[0]);
                } finally {
                    context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
                }
            } finally {
                two.server().runOnServer(server -> {
                    if (navigator[0] != null) {
                        navigator[0].leave();
                    }
                });
            }
        }
    }

    /** The Listeners' hint takes no more than half the page beside the panel at 320 x 240. */
    private static void hintLeavesTheCrosshair(ClientGameTestContext context) {
        context.getInput().resizeWindow(WINDOWS[1][0], WINDOWS[1][1]);
        onlyTheHint(context);
        int rows = context.computeOnClient(client -> ((ChatComponentTestAccess) client.gui.hud.getChat())
                .deepcharter$trimmedMessages()
                .size());
        ScreenInk.shot(context, "chat-hud-operator-hint");
        require(rows <= 5, "the hint takes " + rows + " rows beside the operator's panel");
    }

    private static void onlyTheHint(ClientGameTestContext context) {
        context.runOnClient(client -> ChatClearsHudFirstPersonClientTest.showHint(client, false));
        context.waitTicks(3); // tick-wait: the GUI takes a new window size, and chat rewraps on the client tick
    }

    /**
     * The operator alone aboard has the panel at the left and the pod's plate at the right. Chat never lies over the
     * plate, calm or lit with a long warning, and never wraps under the readable width: where both cannot be had, the
     * panel gives way. A chat scrolled back stays there when the warning rewraps it.
     */
    private static void alone(ClientGameTestContext context, TwoPlayerServer two, MockPlayer navigator) {
        two.server().runOnServer(server -> {
            navigator.player().stopRiding();
            two.mock().player().stopRiding();
        });
        // A third rider is the operator only by the order aboard: alone, they take the seat as any rider does, at rest.
        ClientWait.until(
                context,
                "the pod at rest with the real player alone at its controls",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && pod.getPassengers().size() == 1
                        && PodSeat.find(pod, client.player).equals(Optional.of(PodSeat.PILOT)));
        two.server().runOnServer(server -> {
            ServerPlayer real = real(server, two);
            PodEntity pod = TestEntities.vehicle(real, PodEntity.class);
            require(pod.onGround(), "the pod is not at rest");
            PodSeats.Swap swap = PodSeats.swap(pod, real, PodSeat.OPERATOR);
            require(swap == PodSeats.Swap.TO_LAUNCHER, "the lone rider could not take the operator's seat: " + swap);
        });
        ClientWait.until(
                context,
                "the operator alone aboard",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && pod.getPassengers().size() == 1
                        && PodSeat.isOperator(pod, client.player)
                        && PodSeat.showsPodStatus(pod, client.player));
        for (int[] window : WINDOWS) {
            aloneAt(context, window, "calm");
        }
        theActionBarStepsAsideForMovedChat(context);
        context.getInput().resizeWindow(WINDOWS[1][0], WINDOWS[1][1]);
        context.runOnClient(client -> {
            ChatComponent chat = client.gui.hud.getChat();
            chat.clearMessages(false);
            ChatClearsHudFirstPersonClientTest.fill(chat);
        });
        ChatClearsHudFirstPersonClientTest.openChat(context);
        context.runOnClient(client -> client.gui.hud.getChat().scrollChat(5));
        String inView = context.computeOnClient(OperatorSeatClientTest::lowestInView);
        context.runOnClient(
                client -> client.gui.hud.getChat().addClientSystemMessage(Component.literal("news from below")));
        int calm = context.computeOnClient(OperatorSeatClientTest::chatWidth);

        two.server().runOnServer(server -> {
            ServerPlayer real = real(server, two);
            real.setPermanentlyInvulnerable(true);
            PodEntity pod = TestEntities.vehicle(real, PodEntity.class);
            ScannerPods.fit(server, real, pod, ComponentTrack.COOLANT, 1);
            PodCoolant.setQuenches(pod, 0);
            BlockPos at = pod.blockPosition();
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    pod.level().setBlock(at.offset(x, 0, z), Blocks.LAVA.defaultBlockState(), 3);
                }
            }
        });
        ClientWait.until(
                context,
                "COOLANT DRY on the plate",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && PodStatusHud.coolantBurnLine(pod)
                                .filter(line -> line.getContents() instanceof TranslatableContents contents
                                        && contents.getKey().equals("hud.deepcharter.pod.coolant_dry"))
                                .isPresent());
        ClientWait.until(context, "chat rewrapped for the warning", client -> chatWidth(client) != calm);
        String stillInView = context.computeOnClient(OperatorSeatClientTest::lowestInView);
        require(stillInView.equals(inView), "the rewrap scrolled chat from '" + inView + "' to '" + stillInView + "'");
        require(
                context.computeOnClient(client ->
                        ((ChatComponentTestAccess) client.gui.hud.getChat()).deepcharter$newMessageSinceScroll()),
                "the rewrap forgot that a message arrived under the scrolled chat");
        context.setScreen(() -> null);
        for (int[] window : WINDOWS) {
            aloneAt(context, window, "dry");
        }
        context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
    }

    /**
     * Three rows of chat stand where the action bar's line does: the line steps aside from them (#2770), moved beside
     * the sonar scope at the default window, and in vanilla's place on the smallest GUI, which has no room to move
     * them. The line is the one an operator reads when a lining brick cracks.
     */
    private static void theActionBarStepsAsideForMovedChat(ClientGameTestContext context) {
        List<String> over = new ArrayList<>();
        for (int[] window : WINDOWS) {
            context.getInput().resizeWindow(window[0], window[1]);
            onlyTheHint(context);
            context.runOnClient(client -> {
                sayThreeRows(client, client.gui.hud.getChat()::addClientSystemMessage);
                sayCrack(client);
            });
            context.waitTicks(2); // tick-wait: chat takes its place on the client tick
            ScreenInk.shot(context, "chat-action-bar-" + window[0] / 2);
            context.runOnClient(client -> {
                require(
                        window != WINDOWS[0] || ChatKeepsClear.shift() > 0,
                        "chat is not moved beside the scope at the default window");
                Rect chat = ChatKeepsClear.showing(client, client.getWindow().getGuiScaledHeight())
                        .orElseThrow();
                List<Rect> drawn = lineRows(client);
                require(!drawn.isEmpty(), "the line is drawn");
                for (Rect box : drawn) {
                    if (box.overlaps(chat)) {
                        over.add("the line " + box + " is over chat " + chat + " on a " + window[0] / 2 + " wide GUI");
                    }
                }
            });
        }
        clearLineAndChat(context);
        require(over.isEmpty(), String.join("\n", over));
    }

    /**
     * An operator beside a pilot has no readout, so chat is the only thing the line steps aside from. Its rows run out
     * while the line is up: the line stays where it was put (#2770), also when the same words were sent again while
     * chat still covered its place. Sent once more with chat gone, it is a new line and goes to vanilla's place.
     */
    private static void theActionBarLineStaysPutWhileItsChatGoes(ClientGameTestContext context) {
        context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
        onlyTheHint(context);
        context.runOnClient(client -> sayThreeRows(client, client.gui.hud.getChat()::addClientSystemMessage));
        context.waitTicks(180); // tick-wait: closed chat shows a line for 200 ticks
        context.runOnClient(OperatorSeatClientTest::sayCrack);
        context.waitTicks(5); // tick-wait: the line is up and moved before the same words come again
        context.runOnClient(OperatorSeatClientTest::sayCrack);
        List<Integer> tops = new ArrayList<>();
        boolean outlivedChat = false;
        for (int tick = 0; tick < 30; tick++) {
            context.waitTicks(1); // tick-wait: one look at the line for each tick it is up
            Optional<Integer> top = context.computeOnClient(
                    client -> lineRows(client).stream().map(Rect::y).findFirst());
            top.ifPresent(tops::add);
            outlivedChat |= top.isPresent()
                    && context.computeOnClient(client -> ChatKeepsClear.showing(
                                    client, client.getWindow().getGuiScaledHeight())
                            .isEmpty());
        }
        context.runOnClient(OperatorSeatClientTest::sayCrack);
        context.waitTicks(1); // tick-wait: the line sent anew is drawn on the next frame
        Optional<Integer> anew = context.computeOnClient(
                client -> lineRows(client).stream().map(Rect::y).findFirst());
        int vanilla = context.computeOnClient(client -> client.getWindow().getGuiScaledHeight()) - 72;
        clearLineAndChat(context);
        require(outlivedChat, "the line did not outlive the chat rows, tops " + tops);
        require(
                tops.getFirst() < vanilla,
                "the line never stepped aside: " + tops.getFirst() + ", not above " + vanilla);
        require(tops.stream().distinct().count() == 1, "the line moved while it was up: " + tops);
        require(
                anew.equals(Optional.of(vanilla)),
                "a line sent anew with nothing in its way is at " + anew + ", not " + vanilla);
    }

    /** With chat set to hidden, the line steps aside only for rows that are still drawn (#2770). */
    private static void theActionBarStepsAsideForNoRowNobodyDraws(ClientGameTestContext context) {
        context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
        onlyTheHint(context);
        context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
        try {
            context.runOnClient(client -> {
                sayThreeRows(client, client.gui.hud.getChat()::addServerSystemMessage);
                sayCrack(client);
            });
            context.waitTicks(2); // tick-wait: chat takes its place on the client tick
            context.runOnClient(client -> {
                boolean drawn =
                        DrawnText.of(graphics -> client.gui.hud.extractRenderState(graphics, client.getDeltaTracker()))
                                .stream()
                                .anyMatch(text -> text.text().contains("of what the crew said"));
                boolean stepsAsideForThem = ChatKeepsClear.showing(
                                client, client.getWindow().getGuiScaledHeight())
                        .isPresent();
                LOGGER.info("[hidden-chat] server rows drawn: {}, counted: {}", drawn, stepsAsideForThem);
                require(
                        drawn == stepsAsideForThem,
                        "hidden chat's rows: drawn " + drawn + ", counted as in the line's way " + stepsAsideForThem);
            });
        } finally {
            context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
            clearLineAndChat(context);
        }
    }

    /** Chat holds three rows alone, each put there by {@code say}. */
    private static void sayThreeRows(Minecraft client, Consumer<Component> say) {
        client.gui.hud.getChat().clearMessages(false);
        for (int row = 0; row < 3; row++) {
            say.accept(Component.literal("row " + row + " of what the crew said"));
        }
    }

    /** The action bar gets the cracked lining's line, a new object each time. */
    private static void sayCrack(Minecraft client) {
        client.gui.hud.setOverlayMessage(Component.translatable(CRACK_ABOARD), false);
    }

    private static void clearLineAndChat(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.gui.hud.setOverlayMessage(Component.empty(), false);
            client.gui.hud.getChat().clearMessages(false);
        });
    }

    /** The rows of the action bar's line as the HUD draws them now. */
    private static List<Rect> lineRows(Minecraft client) {
        String line = Component.translatable(CRACK_ABOARD).getString();
        return DrawnText.of(graphics -> client.gui.hud.extractRenderState(graphics, client.getDeltaTracker())).stream()
                .filter(text -> line.contains(text.text()) && text.text().contains(" "))
                .map(text -> new Rect(
                        "line",
                        text.box().x(),
                        text.box().y(),
                        text.box().width(),
                        text.box().height()))
                .toList();
    }

    private static ServerPlayer real(MinecraftServer server, TwoPlayerServer two) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> player.getVehicle() instanceof PodEntity
                        && player != two.mock().player())
                .findFirst()
                .orElseThrow();
    }

    /** The message of the lowest line in view: a scrolled chat keeps it, whatever arrives under it. */
    private static String lowestInView(Minecraft client) {
        ChatComponentTestAccess chat = (ChatComponentTestAccess) client.gui.hud.getChat();
        return chat.deepcharter$trimmedMessages()
                .get(chat.deepcharter$chatScrollbarPos())
                .parent()
                .content()
                .getString();
    }

    private static int chatWidth(Minecraft client) {
        return ((ChatComponentTestAccess) client.gui.hud.getChat()).deepcharter$width();
    }

    private static void aloneAt(ClientGameTestContext context, int[] window, String state) {
        context.getInput().resizeWindow(window[0], window[1]);
        onlyTheHint(context);
        String where = "a lone operator, " + window[0] / 2 + " x " + window[1] / 2 + ", " + state + " plate";
        ScreenInk.shot(context, "chat-hud-alone-" + window[0] / 2 + "-" + state);
        context.runOnClient(client -> {
            ChatClearsHudFirstPersonClientTest.requireClearOfPlate(client, ChatComponent.DisplayMode.BACKGROUND, where);
            Optional<Rect> plate = CockpitHud.plate(
                    client,
                    client.getWindow().getGuiScaledWidth(),
                    client.getWindow().getGuiScaledHeight());
            require(!state.equals("dry") || plate.isPresent(), where + ": no plate is up");
            int needed = ChatClearsHudFirstPersonClientTest.needed(client);
            // A long warning can leave less than the readable width beside itself: there chat is as narrow as the plate
            // makes it without the panel, and is not moved.
            int besidePlate = plate.map(found ->
                            ChatKeepsClear.cap(found, client.getWindow().getGuiScaledHeight(), client.options))
                    .orElse(Integer.MAX_VALUE);
            LOGGER.info(
                    "[chat-beside] {}: moved {}, wraps to {}, the plate alone allows {}",
                    where,
                    ChatKeepsClear.shift(),
                    chatWidth(client),
                    besidePlate);
            require(chatWidth(client) >= Math.min(needed, besidePlate), where + ": chat wraps to " + chatWidth(client));
            require(
                    besidePlate >= needed || ChatKeepsClear.shift() == 0,
                    where + ": chat is moved into the little room the plate leaves");
        });
    }

    // seats-pod: adds the Badger and seats the two mocks and the real player, in that order
    private static int board(ServerLevel level, TwoPlayerServer two, MockPlayer navigator) {
        ServerPlayer real = level.getServer().getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player() && player != navigator.player())
                .findFirst()
                .orElseThrow();
        PodEntity pod = TestEntities.create(PodRegistry.BADGER, level);
        pod.setPos(new Vec3(SonarHudClientTest.X, real.getY(), SonarHudClientTest.Z));
        pod.setYRot(0f);
        pod.setFuel(100f);
        level.addFreshEntity(pod);
        require(
                two.mock().player().startRiding(pod) && navigator.player().startRiding(pod) && real.startRiding(pod),
                "all three players should board the Badger");
        return pod.getId();
    }

    private static void expectThePanelFits(Minecraft client, int scale) {
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        OperatorHud.Layout layout = OperatorHud.Layout.of(client.font, SonarLook.current(), height);
        String where = "at GUI scale " + scale + " (" + width + " x " + height + ")";
        Rect rect = layout.box(client.font);
        Box box = new Box(rect.x(), rect.y(), rect.width(), rect.height());
        LOGGER.info(
                "[operator-panel] {}: {} x {}, {}% of the GUI's width and {}% of its area",
                where,
                box.width(),
                box.height(),
                Math.round(100.0 * box.width() / width),
                Math.round(100.0 * box.width() * box.height() / (width * height)));
        require(
                box.x() >= 0 && box.y() >= 0 && box.right() <= width && box.bottom() <= height,
                "the operator's panel " + box + " lies on the screen " + where);
        List<Drawn> drawn = DrawnText.of(graphics -> OperatorHud.extract(graphics, client.getDeltaTracker()));
        require(drawn.size() == 3, "with every seat held the panel draws its title and two lines " + where);
        for (Drawn line : drawn) {
            require(
                    line.box().x() >= box.x()
                            && line.box().y() >= box.y()
                            && line.box().right() <= box.right()
                            && line.box().bottom() <= box.bottom(),
                    "the line '" + line.shortText() + "' " + line.box() + " lies inside the panel " + box + " "
                            + where);
        }
        for (Rect other : HudKeepClear.rects(client, width, height)) {
            if (other.what().equals(rect.what())) {
                continue;
            }
            require(
                    !ClientChecks.overlaps(box, new Box(other.x(), other.y(), other.width(), other.height())),
                    "the operator's panel " + box + " covers the " + other + " " + where);
        }
    }
}
