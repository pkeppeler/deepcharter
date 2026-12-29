package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import io.github.pkeppeler.deepcharter.client.pod.FitterHud;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.pod.SlagSlotHud;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFitter;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodPress;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.test.mixin.ChatComponentTestAccess;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OddPods;
import io.github.pkeppeler.deepcharter.test.support.PressButton;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/**
 * The fitter's seat as its rider sees it (#713), on the four-seat chassis of the test mod: the pod screen's button
 * takes it and gives it up, the panel fits and says what the fitter is at, the lining key starts the watch, and the
 * readout tells who minds the pod that lava is being covered.
 */
public class FitterSeatClientTest implements FabricClientGameTest {
    /** The default window (a 427 x 240 GUI) and the game's smallest GUI (320 x 240), each at GUI scale 2. */
    private static final int[][] WINDOWS = {{854, 480}, {640, 480}};

    private static final int GUI_SCALE = 2;
    private static final String FITTER = "TAKE PRESS";
    private static final String CONTROLS = "TAKE CONTROLS";

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.arrived(context, singleplayer.getServer());
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            int id = FittedPods.stage(context, singleplayer, OddPods.CREWED_TYPE);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = PodScreenLayoutClientTest.pod(player, id);
                PodLining.modify(pod, state -> LiningStocks.state(40, 12, 0, false, false));
                require(player.startRiding(pod, true, false), "the player should board");
            });
            awaitSeat(context, PodSeat.PILOT);
            try {
                for (int[] window : WINDOWS) {
                    context.getInput().resizeWindow(window[0], window[1]);
                    context.waitTicks(2); // tick-wait: the GUI takes the new window size on the next frame
                    takeAndLeaveTheSeat(context, window[0]);
                    aStackOnTheCursorComesBack(context, singleplayer);
                }
            } finally {
                context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
            }
            context.waitTicks(2); // tick-wait: the GUI takes the new window size on the next frame
            theRackShowsNoKeyWhileAnotherIsOnWatch(context);
            theWatchAndThePress(context, singleplayer, id);
            chatStandsBesideThePanel(context, singleplayer);
        }
    }

    /**
     * With a pilot aboard, chat is moved right of the fitter's panel as of the operator's (#2731), and stays readable.
     * In a pod with no scanner and no wreck locator, as {@link OperatorSeatClientTest}'s: those hang at the right, and
     * an opened chat's page reaches them from every seat.
     */
    // seats-pod: places a pod on the open ground beside the player, for a world where nothing is carved
    private static void chatStandsBesideThePanel(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        MockPlayer[] pilot = {null};
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerLevel level = player.level();
            player.stopRiding();
            PodEntity pod = TestEntities.create(OddPods.CREWED_TYPE, level);
            pod.setPos(player.position().add(8, 0, 0));
            level.addFreshEntity(pod);
            PodFuel.fillTank(pod);
            PodLining.modify(pod, state -> LiningStocks.state(0, 12, 0, false, false));
            pilot[0] = MockPlayers.join(server, "MockPilot", level, pod.position());
            require(pilot[0].player().startRiding(pod, true, false), "the pilot should board");
            require(player.startRiding(pod, true, false), "the player should board");
            PodSeats.swap(pod, player, PodSeat.FITTER);
        });
        ClientWait.until(
                context,
                "the fitter with a pilot aboard",
                client -> FitterHud.shown(client) && pod(client).getControllingPassenger() != null);
        try {
            List<String> problems = new ArrayList<>();
            for (int[] window : WINDOWS) {
                context.getInput().resizeWindow(window[0], window[1]);
                for (boolean full : new boolean[] {false, true}) {
                    problems.addAll(ChatClearsHudFirstPersonClientTest.check(
                            context, "fitter panel", CameraType.FIRST_PERSON, window, full));
                    context.runOnClient(client -> {
                        require(panel(client).contains("R: cover lava"), "the key hint is up, not " + panel(client));
                        require(panel(client).contains("E: seats"), "a pod with no press: " + panel(client));
                        int wraps = ((ChatComponentTestAccess) client.gui.hud.getChat()).deepcharter$width();
                        require(
                                ChatKeepsClear.shift() > 0
                                        && wraps >= ChatClearsHudFirstPersonClientTest.needed(client),
                                "at " + window[0] / 2 + " chat is moved by " + ChatKeepsClear.shift() + " and wraps to "
                                        + wraps);
                    });
                }
            }
            require(problems.isEmpty(), "chat covers parts of the HUD:\n  " + String.join("\n  ", problems));
        } finally {
            context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
            singleplayer.getServer().runOnServer(server -> pilot[0].leave());
        }
    }

    private static void takeAndLeaveTheSeat(ClientGameTestContext context, int width) {
        PodScreen screen = open(context);
        context.takeScreenshot("fitter-seat-screen-" + width);
        click(context, screen, FITTER);
        awaitSeat(context, PodSeat.FITTER);
        ClientWait.until(context, "the screen closed on the seat's view", client -> client.gui.screen() == null);
        ClientWait.until(context, "the fitter's panel", FitterHud::shown);
        context.runOnClient(FitterSeatClientTest::expectThePanelFits);
        expectPanel(context, "BRICK: 12 OF 48, PACK 0", "SPOIL: 40 OF 64", "LAVA WATCH OFF", "E: brick press, seats");
        context.takeScreenshot("fitter-seat-panel-" + width);
        // Alone aboard the fitter minds the pod too, so both lines about lava over it are theirs.
        context.runOnClient(client -> {
            pod(client)
                    .setAttached(
                            PodFitter.STATE,
                            Versioned.of(new PodFitter.State(
                                    Optional.of(ClientSession.player(client).getUUID()), 0, false, true, 0, true, 0)));
            require(panel(client).contains("LAVA ABOVE: LEFT OPEN"), "the panel says " + panel(client));
            require(readout(client).contains("LAVA ABOVE: NOT COVERED"), "the readout says " + readout(client));
            expectThePanelFits(client);
            pod(client).setAttached(PodFitter.STATE, Versioned.of(PodFitter.State.NONE));
        });
        click(context, open(context), CONTROLS);
        awaitSeat(context, PodSeat.PILOT);
        context.runOnClient(client -> require(!FitterHud.shown(client), "the pilot has no fitter's panel"));
        if (context.computeOnClient(client -> client.gui.screen() != null)) {
            context.setScreen(() -> null);
        }
    }

    private static void theWatchAndThePress(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, int id) {
        PodScreen screen = open(context);
        PressButton.hover(context, screen);
        require(
                tip(context, screen).contains("stands still"),
                "a pilot's press needs the pod still: " + tip(context, screen));
        click(context, screen, FITTER);
        awaitSeat(context, PodSeat.FITTER);

        RealInput.key(context, InputConstants.KEY_R, 0);
        ClientWait.until(
                context,
                "the watch on",
                client -> PodFitter.of(pod(client)).by().isPresent());
        expectPanel(context, "WATCHING FOR LAVA");

        PodScreen fitting = open(context);
        PressButton.hover(context, fitting);
        require(tip(context, fitting).contains("drives too"), "a fitter's does not: " + tip(context, fitting));
        PressButton.click(context, fitting);
        ClientWait.until(
                context, "a batch under way", client -> PodPress.of(pod(client)).working());
        context.setScreen(() -> null);
        ClientWait.until(
                context, "the panel counting it", client -> panel(client).contains("PRESSING BRICK"));

        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = PodScreenLayoutClientTest.pod(player, id);
            PodFootprint foot = PodFootprint.of(pod);
            for (int z = 0; z < foot.width(); z++) {
                BlockPos beside = new BlockPos(foot.lowX() - 1, foot.feetY() - 1, foot.lowZ() + z);
                pod.level().setBlockAndUpdate(beside, Blocks.LAVA.defaultBlockState());
            }
        });
        String covers = "FITTER COVERS LAVA";
        ClientWait.until(
                context,
                "the panel and the readout saying that lava is covered, and the batch over",
                client -> panel(client).contains("COVERING LAVA")
                        && !PodPress.of(pod(client)).working()
                        && readout(client).contains(covers),
                FitterSeatClientTest::panel);
        context.takeScreenshot("fitter-covers-lava");
        ClientWait.until(
                context,
                "the lava covered",
                client -> panel(client).contains("WATCHING FOR LAVA"),
                FitterSeatClientTest::panel);
        require(
                context.computeOnClient(FitterSeatClientTest::readout).contains("FITTER ON LAVA WATCH"),
                "the readout says that the watch is still on");
        RealInput.key(context, InputConstants.KEY_R, 0);
        ClientWait.until(
                context,
                "the watch off",
                client -> PodFitter.of(pod(client)).by().isEmpty());
        require(
                !context.computeOnClient(FitterSeatClientTest::readout).contains("FITTER"),
                "and no more once it is off");
    }

    /** A press of the button with a stack on the cursor: the screen closes, and the stack is back in the pack. */
    private static void aStackOnTheCursorComesBack(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        PodScreen screen = open(context);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.containerMenu.setCarried(new ItemStack(Items.STICK, 5));
        });
        ClientWait.until(
                context,
                "the sticks on the cursor",
                client -> screen.getMenu().getCarried().is(Items.STICK));
        click(context, screen, FITTER);
        awaitSeat(context, PodSeat.FITTER);
        ClientWait.until(
                context,
                "the sticks back in the pack",
                client -> client.gui.screen() == null
                        && ClientSession.player(client).getInventory().countItem(Items.STICK) == 5);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            int slot = player.getInventory().findSlotMatchingItem(new ItemStack(Items.STICK));
            player.getInventory().setItem(slot, ItemStack.EMPTY);
        });
        click(context, open(context), CONTROLS);
        awaitSeat(context, PodSeat.PILOT);
    }

    /** The lining key beside the rack is the pilot's, but not while a fitter is on watch: their press is refused. */
    private static void theRackShowsNoKeyWhileAnotherIsOnWatch(ClientGameTestContext context) {
        context.runOnClient(client -> {
            PodEntity pod = pod(client);
            require(rackKey(client), "a pilot's rack shows the lining key");
            pod.setAttached(
                    PodFitter.STATE,
                    Versioned.of(new PodFitter.State(Optional.of(UUID.randomUUID()), 0, false, false, 0, false, 0)));
            require(!rackKey(client), "and not while the fitter is on watch");
            pod.setAttached(PodFitter.STATE, Versioned.of(PodFitter.State.NONE));
        });
    }

    private static boolean rackKey(Minecraft client) {
        return SlagSlotHud.reading(client).orElseThrow().key().isPresent();
    }

    private static String readout(Minecraft client) {
        return PodStatusHud.readout(ClientSession.player(client), pod(client)).stream()
                .map(line -> line.text().getString())
                .collect(Collectors.joining(" / "));
    }

    private static PodScreen open(ClientGameTestContext context) {
        context.getInput().pressKey(options -> options.keyInventory);
        ClientWait.screen(context, PodScreen.class);
        PodScreen screen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
        ClientWait.until(
                context,
                "the pod's numbers on its screen",
                client -> screen.getMenu().tankTenths() > 0);
        return screen;
    }

    /** Clicks the button that says {@code label} with the real cursor. */
    private static void click(ClientGameTestContext context, PodScreen screen, String label) {
        double[] at = context.computeOnClient(client -> {
            AbstractWidget button = ClientChecks.visibleWidgets(screen).stream()
                    .filter(widget -> widget.getMessage().getString().equals(label))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no button says " + label));
            double scale = client.getWindow().getGuiScale();
            return new double[] {
                (button.getX() + button.getWidth() / 2.0) * scale, (button.getY() + button.getHeight() / 2.0) * scale
            };
        });
        context.getInput().setCursorPos(at[0], at[1]);
        context.waitTick();
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
    }

    private static String tip(ClientGameTestContext context, PodScreen screen) {
        return context.computeOnClient(client -> String.join(
                " ",
                DrawnText.atCursor(screen).stream().map(DrawnText.Drawn::text).toList()));
    }

    private static void awaitSeat(ClientGameTestContext context, PodSeat seat) {
        ClientWait.until(
                context,
                "the player in the " + seat + " seat",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && PodSeat.find(pod, client.player).equals(Optional.of(seat)));
    }

    private static PodEntity pod(Minecraft client) {
        return TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
    }

    private static List<DrawnText.Drawn> drawn(Minecraft client) {
        return DrawnText.of(graphics -> FitterHud.extract(graphics, client.getDeltaTracker()));
    }

    private static String panel(Minecraft client) {
        return String.join(
                " / ", drawn(client).stream().map(DrawnText.Drawn::text).toList());
    }

    private static void expectPanel(ClientGameTestContext context, String... lines) {
        ClientWait.until(
                context,
                "the panel saying " + List.of(lines),
                client -> List.of(lines).stream().allMatch(panel(client)::contains),
                FitterSeatClientTest::panel);
    }

    private static void expectThePanelFits(Minecraft client) {
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        String where = " at " + width + " x " + height;
        HudKeepClear.Rect rect =
                FitterHud.Layout.of(client.font, SonarLook.current(), height).box(client.font);
        Box box = new Box(rect.x(), rect.y(), rect.width(), rect.height());
        require(
                box.x() >= 0 && box.y() >= 0 && box.right() <= width && box.bottom() <= height,
                "the panel " + box + " lies on the screen" + where);
        List<DrawnText.Drawn> drawn = drawn(client);
        require(drawn.size() == 6, "a title and five lines, not " + panel(client));
        for (DrawnText.Drawn line : drawn) {
            require(
                    line.box().x() >= box.x()
                            && line.box().y() >= box.y()
                            && line.box().right() <= box.right()
                            && line.box().bottom() <= box.bottom(),
                    "'" + line.text() + "' " + line.box() + " lies inside the panel " + box + where);
        }
        for (HudKeepClear.Rect other : HudKeepClear.rects(client, width, height)) {
            require(
                    other.what().equals(rect.what())
                            || !ClientChecks.overlaps(
                                    box, new Box(other.x(), other.y(), other.width(), other.height())),
                    "the panel " + box + " covers the " + other + where);
        }
    }
}
