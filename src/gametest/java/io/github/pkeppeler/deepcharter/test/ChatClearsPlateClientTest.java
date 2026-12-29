package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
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
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for chat beside the cockpit's readout plate (#1888). A pilot whose pod has a dry coolant rack sits
 * in lava: the plate lights COOLANT DRY and, at the same moment, the first lava burn's line arrives in chat. On the
 * smallest window at GUI scale 2, and on each window and scale below, chat as it really wraps and draws (the width
 * vanilla's {@code ChatComponent} reads, the lines it holds) stays clear of the plate, so the warning reads in full.
 * Then every plate the readout can show, on every common window at every GUI scale, leaves chat a width clear of it.
 */
public class ChatClearsPlateClientTest implements FabricClientGameTest {
    /** High in layer 1, far above the signal decay near its floor. */
    private static final int FEET_Y = TestLayers.worldY(1, 150);

    private static final int ROOM_RADIUS = 4;
    private static final String DRY = "hud.deepcharter.pod.coolant_dry";
    private static final String LOW = "hud.deepcharter.pod.coolant_low";
    private static final String FIRST_BURN = "deepcharter.layer.first_lava_burn_coolant";

    /** The windows driven for real, each at a GUI scale of 2 or more, the smallest supported first. */
    private static final int[][] WINDOWS = {{854, 480, 2}, {1280, 720, 3}, {1708, 960, 4}, {1280, 720, 2}};

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<String> problems = new ArrayList<>();
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every cockpit test waits
            context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
            context.runOnClient(client -> client.options.guiScale().set(WINDOWS[0][2]));
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL);
                RoomCarver.carve(
                        one, -ROOM_RADIUS, ROOM_RADIUS, FEET_Y - 1, FEET_Y + 8, -ROOM_RADIUS, ROOM_RADIUS, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, ROOM_RADIUS);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(TestLayers.level(server, 1), 0.5, FEET_Y, 0.5, Set.of(), 0f, 25f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(0.5, FEET_Y, 0.5);
                one.addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, ComponentTrack.COOLANT, 1);
                PodCoolant.setQuenches(pod, 0);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);
            context.runOnClient(client -> {
                // Founding the charter queued the employer's transmission and step toasts; only chat is wanted here.
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
                chat(client).deepcharter$allMessages().clear();
                client.gui.hud.getChat().rescaleChat();
            });
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        one.setBlock(new BlockPos(x, FEET_Y, z), Blocks.LAVA.defaultBlockState(), 3);
                    }
                }
            });
            ClientWait.until(
                    context,
                    "COOLANT DRY on the plate and the first burn's line in chat",
                    client -> showsDry(client) && chatHasFirstBurn(client));
            problems.addAll(context.computeOnClient(client -> rackSaidTwice(client, "in lava")));
            for (int width : new int[] {640, 854}) {
                context.getInput().resizeWindow(width, 480);
                context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
                ScreenInk.shot(context, "coolant-empty-rack-" + width / 2);
            }
            for (int[] window : WINDOWS) {
                context.getInput().resizeWindow(window[0], window[1]);
                context.runOnClient(client -> client.options.guiScale().set(window[2]));
                ClientWait.until(
                        context,
                        "the GUI at scale " + window[2] + " on " + window[0] + "x" + window[1],
                        client -> client.getWindow().getGuiScale() == window[2]
                                && client.getWindow().getWidth() == window[0]
                                && CockpitHud.showsReadout(client));
                // tick-wait: ChatKeepsClear rewraps chat on the client tick after the GUI changes
                context.waitTicks(2);
                if (window == WINDOWS[0]) {
                    ScreenInk.shot(context, "chat-clears-plate");
                }
                problems.addAll(context.computeOnClient(client -> liveProblems(client, window)));
            }
            problems.addAll(context.computeOnClient(ChatClearsPlateClientTest::everyPlateProblems));
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        one.setBlock(new BlockPos(x, FEET_Y, z), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            });
            ClientWait.until(context, "the hull out of the lava", client -> !showsDry(client));
            problems.addAll(context.computeOnClient(client -> rackSaidTwice(client, "out of the lava")));
            context.getInput().resizeWindow(854, 480);
            context.runOnClient(client -> client.options.guiScale().set(2));
        }
        if (!problems.isEmpty()) {
            throw new AssertionError("the readout plate and chat:\n" + String.join("\n", problems));
        }
    }

    private static ChatComponentTestAccess chat(Minecraft client) {
        return (ChatComponentTestAccess) client.gui.hud.getChat();
    }

    /** The empty rack is said once (#2770): what to do while lava burns the hull, and the count otherwise. */
    private static List<String> rackSaidTwice(Minecraft client, String when) {
        LocalPlayer player = ClientSession.player(client);
        List<String> said = PodStatusHud.readout(player, TestEntities.vehicle(player, PodEntity.class)).stream()
                .map(line ->
                        line.text().getContents() instanceof TranslatableContents contents ? contents.getKey() : "")
                .filter(key -> key.equals(DRY) || key.equals(LOW))
                .toList();
        List<String> wanted = List.of(when.equals("in lava") ? DRY : LOW);
        return said.equals(wanted) ? List.of() : List.of(when + " the empty rack reads " + said + ", not " + wanted);
    }

    private static boolean showsDry(Minecraft client) {
        return ClientSession.player(client).getVehicle() instanceof PodEntity pod
                && PodStatusHud.readout(ClientSession.player(client), pod).stream()
                        .anyMatch(line -> line.text().getContents() instanceof TranslatableContents contents
                                && contents.getKey().equals(DRY));
    }

    private static boolean chatHasFirstBurn(Minecraft client) {
        return chat(client).deepcharter$allMessages().stream()
                .anyMatch(message -> message.content().getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals(FIRST_BURN));
    }

    /**
     * On this window: COOLANT DRY is on the plate, chat holds the burn's line, and the box chat draws its lines in, at
     * the width it really wraps and draws at, misses the plate. On the smallest window, chat had to narrow to miss it.
     */
    private static List<String> liveProblems(Minecraft client, int[] window) {
        boolean smallest = window == WINDOWS[0];
        List<String> found = new ArrayList<>();
        int guiWidth = client.getWindow().getGuiScaledWidth();
        int guiHeight = client.getWindow().getGuiScaledHeight();
        String where =
                window[0] + "x" + window[1] + " at GUI scale " + window[2] + " (" + guiWidth + "x" + guiHeight + ")";
        if (!showsDry(client)) {
            found.add(where + ": the plate no longer shows COOLANT DRY");
        }
        HudKeepClear.Rect plate = CockpitHud.plate(client, guiWidth, guiHeight).orElse(null);
        List<?> lines = chat(client).deepcharter$trimmedMessages();
        if (plate == null || lines.isEmpty()) {
            found.add(where + ": no plate (" + plate + ") or no chat line (" + lines.size() + ")");
            return found;
        }
        int width = chat(client).deepcharter$width();
        int shown = Math.min(lines.size(), client.gui.hud.getChat().getLinesPerPage());
        HudKeepClear.Rect drawn =
                VanillaHudRows.chat(guiHeight, width, client.options.chatScale().get(), shown, lineHeight(client));
        if (drawn.overlaps(plate)) {
            found.add(where + ": chat " + drawn + " (" + shown + " lines at " + width + " wide) covers " + plate);
        }
        int vanilla = ChatComponent.getWidth(client.options.chatWidth().get());
        if (smallest && width >= vanilla) {
            found.add(where + ": chat kept its full " + vanilla + " width beside the plate " + plate);
        }
        return found;
    }

    /**
     * Every plate the readout can show ({@link CockpitHudClientTest#plateCases}: each warning alone, and every warning
     * a pilot can have at once), hung where it hangs on the GUI of every common window at every scale the Ribbon fits:
     * chat at the width {@link ChatKeepsClear} leaves it, a full page tall, misses the plate.
     */
    private static List<String> everyPlateProblems(Minecraft client) {
        List<String> found = new ArrayList<>();
        CockpitLook look = CockpitLook.current();
        double scale = client.options.chatScale().get();
        int vanilla = ChatComponent.getWidth(client.options.chatWidth().get());
        int page = client.gui.hud.getChat().getLinesPerPage();
        for (int[] window : CockpitHudClientTest.WINDOWS) {
            for (int requested : CockpitHudClientTest.GUI_SCALES) {
                int[] gui = CockpitHudClientTest.guiSize(window[0], window[1], requested);
                if (!look.fits(gui[0], gui[1])) {
                    continue;
                }
                for (List<CockpitHud.Row> rows : CockpitHudClientTest.plateCases()) {
                    List<CockpitHud.Row> shown =
                            CockpitHud.plateRows(client.font, look.ribbon(), look, rows, List.of(), gui[0], gui[1]);
                    HudKeepClear.Rect plate = CockpitHud.plateBox(
                                    client.font, look.ribbon(), look, shown, gui[0], gui[1])
                            .rect("plate");
                    int width = Math.min(vanilla, ChatKeepsClear.cap(plate, gui[1], client.options));
                    HudKeepClear.Rect drawn = VanillaHudRows.chat(gui[1], width, scale, page, lineHeight(client));
                    if (drawn.overlaps(plate)) {
                        found.add(gui[0] + "x" + gui[1] + ": chat " + drawn + " covers the plate " + plate + " of "
                                + shown.size() + " rows");
                    }
                }
            }
        }
        return found;
    }

    /** A chat line's height in chat units, as the 26.3 {@code ChatComponent} works it out from the line spacing. */
    private static int lineHeight(Minecraft client) {
        return (int) (9 * (client.options.chatLineSpacing().get() + 1));
    }
}
