package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterTuning;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.mixin.ChatComponentTestAccess;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.VanillaHudRows;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for the account line beside chat (#1919). On the smallest window at GUI scale 2 (854x480, a 427x240
 * GUI), with a page of several chat lines on screen, the charter's account line and chat both read in full, on foot
 * and in the pilot's seat, with chat closed and open: the line is drawn whole (name and balance), its box misses the
 * lines chat draws at the width it really wraps to and the open chat's input box, and its ink is on the screen. Then
 * with a balance of $9,999,999, seated and on foot, on that window and on the narrowest GUI (640x480, 320x240): the
 * balance shows in full and the line still misses chat. On each GUI the longest name with that balance and with the
 * most an account holds is placed as well, and must show its balance and miss chat.
 */
public class AccountClearsChatClientTest implements FabricClientGameTest {
    /** High in layer 1, far above the signal decay near its floor. */
    private static final int FEET_Y = TestLayers.worldY(1, 150);

    private static final int ROOM_RADIUS = 4;
    /** The smallest supported window, a 427x240 GUI at scale 2, and the narrowest GUI vanilla makes, 320x240. */
    private static final int[] SMALLEST = {854, 480};

    private static final int[] NARROWEST = {640, 480};
    private static final int GUI_SCALE = 2;

    /** The widest balance the tests of the account line lay out (CockpitHudClientTest's longest money). */
    private static final long RICH = 9_999_999;

    /** Enough crew chat that the page reaches well up the screen, and wraps. */
    private static final List<String> CREW_CHAT = List.of(
            "<Player1> heading down the west shaft, anyone need fuel canisters on the way",
            "<Player2> I'm at the pump",
            "<Player3> ore processor is full again, emptying it now",
            "<Player1> found a seam of copper at about 120 down",
            "<Player2> careful near the lava under it, line the slab first",
            "<Player3> ok",
            "<Player1> hull at 60, coming back up");

    /** The balances {@link #limitProblems} lays out: the widest the tests lay out, and the most an account holds. */
    private static final long[] LIMITS = {RICH, Long.MAX_VALUE};

    /** The chat lines this test needs on screen at once: a page of several lines, not a lone one. */
    private static final int MIN_LINES = 5;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<String> problems = new ArrayList<>();
        UUID[] pod = new UUID[1];
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every cockpit test waits
            window(context, SMALLEST);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL);
                RoomCarver.carve(
                        one, -ROOM_RADIUS, ROOM_RADIUS, FEET_Y - 1, FEET_Y + 8, -ROOM_RADIUS, ROOM_RADIUS, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, ROOM_RADIUS);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(TestLayers.level(server, 1), 0.5, FEET_Y, 2.5, Set.of(), 0f, 25f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity made = TestEntities.create(PodRegistry.POD, one);
                made.setPos(0.5, FEET_Y, -1.5);
                one.addFreshEntity(made);
                // Founds the charter "Scanner Player0", whose account line this is.
                ScannerPods.fit(server, player, made, 1);
                pod[0] = made.getUUID();
            });
            ClientWait.until(
                    context,
                    "the charter's account on the client",
                    client -> ClientCharter.view().isPresent());
            problems.addAll(bothChats(context, singleplayer, "on foot", true));
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (!(TestLayers.level(server, 1).getEntity(pod[0]) instanceof PodEntity seat)
                        || !player.startRiding(seat)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);
            problems.addAll(bothChats(context, singleplayer, "seated", true));
            // A balance too wide for the name beside it at 427 wide: the balance shows in full, still under chat.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                Charter charter = Charters.charterOfOrThrow(server, player.getUUID())
                        .orElseThrow(() -> new AssertionError("no charter"));
                if (Charters.deposit(server, charter.id(), RICH - charter.account())
                        .isPresent()) {
                    throw new AssertionError("the charter could not be funded");
                }
            });
            ClientWait.until(
                    context,
                    "the funded account on the client",
                    client -> ClientCharter.view()
                            .map(charter -> charter.balance() == RICH)
                            .orElse(false));
            problems.addAll(bothWindows(context, singleplayer, "seated rich"));
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().stopRiding());
            ClientWait.until(
                    context,
                    "the pilot out of the seat",
                    client -> ClientSession.player(client).getVehicle() == null);
            problems.addAll(bothWindows(context, singleplayer, "on foot rich"));
            window(context, SMALLEST);
        }
        if (!problems.isEmpty()) {
            throw new AssertionError("the account line and chat do not both read:\n" + String.join("\n", problems));
        }
    }

    /** The window {@code size} at GUI scale 2, once the GUI has its size. */
    private static void window(ClientGameTestContext context, int[] size) {
        context.getInput().resizeWindow(size[0], size[1]);
        context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
        ClientWait.until(
                context,
                "the GUI at scale 2 on " + size[0] + "x" + size[1],
                client -> client.getWindow().getGuiScale() == GUI_SCALE
                        && client.getWindow().getGuiScaledWidth() == size[0] / GUI_SCALE
                        && client.getWindow().getGuiScaledHeight() == size[1] / GUI_SCALE);
    }

    /** {@link #bothChats} on the smallest window and on the narrowest GUI, the balance shown in full on each. */
    private static List<String> bothWindows(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, String pose) {
        List<String> found = new ArrayList<>();
        for (int[] size : List.of(SMALLEST, NARROWEST)) {
            window(context, size);
            found.addAll(bothChats(context, singleplayer, pose + " " + size[0] + "x" + size[1], false));
        }
        return found;
    }

    /**
     * A fresh page of crew chat (closed chat hides a line some seconds after it arrives), then chat closed and open,
     * each with its still. With {@code whole}, the line must show the charter's name and balance, else at least the
     * balance in full.
     */
    private static List<String> bothChats(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, String pose, boolean whole) {
        context.runOnClient(client -> {
            // Founding the charter queued the employer's transmission, step toasts and chat; only crew chat is wanted.
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
        });
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            for (String line : CREW_CHAT) {
                player.sendSystemMessage(Component.literal(line));
            }
        });
        ClientWait.until(
                context,
                "the crew's chat on the client",
                client -> chat(client).deepcharter$allMessages().size() >= CREW_CHAT.size());
        List<String> found = new ArrayList<>();
        String name = "account-clears-chat-" + pose.replace(' ', '-');
        // tick-wait: the chat's lines and the HUD settle on the ticks after the last change
        context.waitTicks(5);
        BufferedImage closed = ScreenInk.shot(context, name);
        found.addAll(context.computeOnClient(client -> problems(client, closed, pose + ", chat closed", false, whole)));
        context.setScreen(() -> new ChatScreen("", false));
        ClientWait.until(context, "chat open", client -> client.gui.screen() instanceof ChatScreen);
        BufferedImage open = ScreenInk.shot(context, name + "-open");
        found.addAll(context.computeOnClient(client -> problems(client, open, pose + ", chat open", true, whole)));
        context.setScreen(() -> null);
        return found;
    }

    private static ChatComponentTestAccess chat(Minecraft client) {
        return (ChatComponentTestAccess) client.gui.hud.getChat();
    }

    /**
     * The account line is drawn whole (or, without {@code whole}, with the balance in full), its box misses the lines
     * chat draws now (and the input box while chat is open), and the line's own colour is on the screen across its
     * box. Then the longest name with the balance the tests lay out and with the most an account holds, placed as
     * this GUI and pose would place them: each shows its balance in full and misses chat a GUI tall and its input box.
     */
    private static List<String> problems(
            Minecraft client, BufferedImage shot, String where, boolean open, boolean whole) {
        List<String> found = new ArrayList<>();
        int guiWidth = client.getWindow().getGuiScaledWidth();
        int guiHeight = client.getWindow().getGuiScaledHeight();
        int scale = client.getWindow().getGuiScale();
        where = where + " (" + guiWidth + "x" + guiHeight + " at GUI scale " + scale + ")";
        AccountHud.Placed line = AccountHud.placed(client, guiWidth, guiHeight).orElse(null);
        if (line == null) {
            found.add(where + ": no account line");
            return found;
        }
        long balance = ClientCharter.view().orElseThrow().balance();
        String shows = shown(line);
        String expected = whole
                ? AccountHud.text().orElseThrow().getString()
                : AccountHud.money(balance).getString();
        if (whole ? !shows.equals(expected) : !shows.contains(expected)) {
            found.add(where + ": the account line shows '" + shows + "', not '" + expected + "'");
        }
        found.addAll(limitProblems(client, guiWidth, guiHeight, where));
        int lines = chat(client).deepcharter$trimmedMessages().size();
        int shown = Math.min(lines, client.gui.hud.getChat().getLinesPerPage());
        if (shown < MIN_LINES) {
            found.add(where + ": chat shows " + shown + " lines, not a page of " + MIN_LINES + " or more");
        }
        HudKeepClear.Rect drawn = VanillaHudRows.chat(
                guiHeight,
                chat(client).deepcharter$width(),
                client.options.chatScale().get(),
                shown,
                lineHeight(client));
        HudKeepClear.Rect box = line.box();
        if (drawn.overlaps(box)) {
            found.add(where + ": the account line " + box + " is on chat " + drawn);
        }
        if (open) {
            HudKeepClear.Rect input = VanillaHudRows.chatInput(guiWidth, guiHeight);
            if (input.overlaps(box)) {
                found.add(where + ": the account line " + box + " is on chat's input box " + input);
            }
        }
        int ink = ScreenInk.count(
                shot, scale, HudLook.current().accountColor(), box.x(), box.y(), box.width(), box.height());
        // At least one lit GUI pixel per column of the text, on average: a line under chat's backdrop or text is
        // darkened or written over and falls well short.
        if (ink < box.width() * scale * scale) {
            found.add(where + ": only " + ink + " screen pixels of the account line's colour in its box " + box);
        }
        return found;
    }

    /** What the placed line reads, its rows joined. */
    private static String shown(AccountHud.Placed placed) {
        return placed.rows().stream().map(Component::getString).collect(Collectors.joining(" / "));
    }

    /** The longest name with each balance in {@link #LIMITS}, placed on this GUI as the pose now places it. */
    private static List<String> limitProblems(Minecraft client, int guiWidth, int guiHeight, String where) {
        List<String> found = new ArrayList<>();
        String name = "W".repeat(CharterTuning.DEFAULT.maxNameLength());
        HudKeepClear.Rect chat = VanillaHudRows.chat(
                guiHeight,
                ChatComponent.getWidth(client.options.chatWidth().get()),
                client.options.chatScale().get(),
                guiHeight,
                lineHeight(client));
        HudKeepClear.Rect input = VanillaHudRows.chatInput(guiWidth, guiHeight);
        for (long balance : LIMITS) {
            String money = AccountHud.money(balance).getString();
            AccountHud.Placed placed = AccountHud.place(
                    client.font,
                    AccountHud.whole(name, balance, 0),
                    AccountHud.money(balance),
                    Optional.empty(),
                    guiWidth,
                    guiHeight,
                    AccountHud.covered(client, guiWidth, guiHeight));
            if (!shown(placed).contains(money)) {
                found.add(where + ": with " + money + " the line shows '" + shown(placed) + "'");
            }
            if (placed.box().overlaps(chat) || placed.box().overlaps(input)) {
                found.add(where + ": with " + money + " the line " + placed.box() + " is on chat " + chat
                        + " or its input box " + input);
            }
        }
        return found;
    }

    /** A chat line's height in chat units, as the 26.3 {@code ChatComponent} works it out from the line spacing. */
    private static int lineHeight(Minecraft client) {
        return (int) (9 * (client.options.chatLineSpacing().get() + 1));
    }
}
