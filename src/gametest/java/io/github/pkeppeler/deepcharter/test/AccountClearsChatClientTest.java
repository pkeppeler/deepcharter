package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.mixin.ChatComponentTestAccess;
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
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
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
 * lines chat draws at the width it really wraps to and the open chat's input box, and its ink is on the screen.
 */
public class AccountClearsChatClientTest implements FabricClientGameTest {
    /** High in layer 1, far above the signal decay near its floor. */
    private static final int FEET_Y = TestLayers.worldY(1, 150);

    private static final int ROOM_RADIUS = 4;
    private static final int WINDOW_WIDTH = 854;
    private static final int WINDOW_HEIGHT = 480;
    private static final int GUI_SCALE = 2;

    /** Enough crew chat that the page reaches well above the account line's old spot, and wraps. */
    private static final List<String> CREW_CHAT = List.of(
            "<Player1> heading down the west shaft, anyone need fuel canisters on the way",
            "<Player2> I'm at the pump",
            "<Player3> ore processor is full again, emptying it now",
            "<Player1> found a seam of copper at about 120 down",
            "<Player2> careful near the lava under it, line the slab first",
            "<Player3> ok",
            "<Player1> hull at 60, coming back up");

    /** The chat lines this test needs on screen at once: a page of several lines, not a lone one. */
    private static final int MIN_LINES = 5;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<String> problems = new ArrayList<>();
        UUID[] pod = new UUID[1];
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every cockpit test waits
            context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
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
            problems.addAll(bothChats(context, singleplayer, "on foot"));
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (!(TestLayers.level(server, 1).getEntity(pod[0]) instanceof PodEntity seat)
                        || !player.startRiding(seat)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);
            problems.addAll(bothChats(context, singleplayer, "seated"));
        }
        if (!problems.isEmpty()) {
            throw new AssertionError("the account line and chat do not both read:\n" + String.join("\n", problems));
        }
    }

    /**
     * A fresh page of crew chat (closed chat hides a line some seconds after it arrives), then chat closed and open,
     * each with its still.
     */
    private static List<String> bothChats(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, String pose) {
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
        found.addAll(context.computeOnClient(client -> problems(client, closed, pose + ", chat closed", false)));
        context.setScreen(() -> new ChatScreen("", false));
        ClientWait.until(context, "chat open", client -> client.gui.screen() instanceof ChatScreen);
        BufferedImage open = ScreenInk.shot(context, name + "-open");
        found.addAll(context.computeOnClient(client -> problems(client, open, pose + ", chat open", true)));
        context.setScreen(() -> null);
        return found;
    }

    private static ChatComponentTestAccess chat(Minecraft client) {
        return (ChatComponentTestAccess) client.gui.hud.getChat();
    }

    /**
     * The account line is drawn whole, its box misses the lines chat draws now (and the input box while chat is open),
     * and the line's own colour is on the screen across its box.
     */
    private static List<String> problems(Minecraft client, BufferedImage shot, String where, boolean open) {
        List<String> found = new ArrayList<>();
        int guiWidth = client.getWindow().getGuiScaledWidth();
        int guiHeight = client.getWindow().getGuiScaledHeight();
        int scale = client.getWindow().getGuiScale();
        where = where + " (" + guiWidth + "x" + guiHeight + " at GUI scale " + scale + ")";
        if (scale != GUI_SCALE || guiWidth != WINDOW_WIDTH / GUI_SCALE || guiHeight != WINDOW_HEIGHT / GUI_SCALE) {
            found.add(where + ": not the smallest window at GUI scale 2");
        }
        AccountHud.Placed line = AccountHud.placed(client, guiWidth, guiHeight).orElse(null);
        if (line == null) {
            found.add(where + ": no account line");
            return found;
        }
        String whole = AccountHud.text().orElseThrow().getString();
        if (!line.text().getString().equals(whole)) {
            found.add(where + ": the account line shows '" + line.text().getString() + "', not the whole '" + whole
                    + "'");
        }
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
        if (drawn.overlaps(line.box())) {
            found.add(where + ": the account line " + line.box() + " is on chat " + drawn);
        }
        if (open) {
            HudKeepClear.Rect input = VanillaHudRows.chatInput(guiWidth, guiHeight);
            if (input.overlaps(line.box())) {
                found.add(where + ": the account line " + line.box() + " is on chat's input box " + input);
            }
        }
        HudKeepClear.Rect box = line.box();
        int ink = ScreenInk.count(
                shot, scale, HudLook.current().accountColor(), box.x(), box.y(), box.width(), box.height());
        // At least one lit GUI pixel per column of the text, on average: a line under chat's backdrop or text is
        // darkened or written over and falls well short.
        if (ink < box.width() * scale * scale) {
            found.add(where + ": only " + ink + " screen pixels of the account line's colour in its box " + box);
        }
        return found;
    }

    /** A chat line's height in chat units, as the 26.3 {@code ChatComponent} works it out from the line spacing. */
    private static int lineHeight(Minecraft client) {
        return (int) (9 * (client.options.chatLineSpacing().get() + 1));
    }
}
