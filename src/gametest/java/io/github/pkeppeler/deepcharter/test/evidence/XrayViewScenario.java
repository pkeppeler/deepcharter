package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredXrayProbe;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMine;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.CrewMapScene;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.MineTour;
import io.github.pkeppeler.deepcharter.test.support.MineTour.Leg;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.test.support.XrayMapScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "map-xray" for #2292: a mine dug on a real seed, two shafts with side tunnels through the great
 * hollow at the top of layer 1, and a crewmate's tunnel beside it, in the map's 3D view: whole, close, with each ore
 * choice, in the smallest window, and turned and zoomed by the mouse. Then what the player's map is given by hand, gas,
 * lava and two finds under a tunnel; the ore button's hint; a machine that cannot draw it; and the part in the shop.
 */
public class XrayViewScenario extends EvidenceScenario {
    private static final String SEED = "deepcharter-design-tour";
    /** The first shaft, away from the colony, and the second one's way from it. */
    private static final int X = 400;

    private static final int Z = 400;
    private static final int EAST = 34;
    private static final int NORTH = 22;
    /** How far down the crewmate's tunnel lies under the ground. */
    private static final int MATE_DOWN = 120;

    private static final int TURN_FRAMES = 72;
    /** Half a degree each. */
    private static final int TURN_PIXELS = 10;

    private static final int ZOOM_STEPS = 6;
    /** More steps of the wheel than there are to the farthest. */
    private static final int WHOLE_WAY = 40;

    /** Degrees from the first look past the steepest one, at which the view stops. */
    private static final int STRAIGHT_DOWN = 90;

    private static final int GAS_POCKETS = 14;
    private static final int FUNDS = 60_000;

    @Override
    protected String name() {
        return "map-xray";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (MineTour tour = new MineTour();
                TestSingleplayerContext singleplayer = context.worldBuilder()
                        .setUseConsistentSettings(false)
                        .adjustSettings(state -> state.setSeed(SEED))
                        .create()) {
            awaitWorld(context);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.CREATIVE);
                player.teleportTo(server.overworld(), X + 0.5, SKY_SLAB_Y, Z + 0.5, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            int ground = singleplayer
                    .getServer()
                    .computeOnServer(server -> MineTour.board(
                            server.overworld(),
                            server.getPlayerList().getPlayers().getFirst(),
                            X,
                            Z,
                            ScannerPods.mapParts(true)));
            WaypointScene.fit(singleplayer, ComponentTrack.MAP_XRAY);
            tour.go(
                    context,
                    singleplayer,
                    List.of(
                            Leg.head(X + EAST, ground, Z - NORTH),
                            new Leg(X + EAST, ground - 160, Z - NORTH, 2),
                            new Leg(X + EAST + 24, ground - 160, Z - NORTH, 2),
                            Leg.head(X, ground, Z),
                            new Leg(X, ground - 100, Z, 2),
                            new Leg(X - 30, ground - 100, Z, 2),
                            new Leg(X, ground - 100, Z, 2),
                            new Leg(X, ground - 150, Z, 2)));
            BlockPos mates = new BlockPos(X - 24, ground - MATE_DOWN, Z + 16);
            MockPlayer mate = CrewMapScene.mate(context, singleplayer, "Riggs", mates);
            CrewMapScene.dug(
                    singleplayer,
                    mate,
                    List.<BlockPos[]>of(
                            new BlockPos[] {mates.offset(-1, 0, -1), mates.offset(1, 70, 1)},
                            new BlockPos[] {mates.offset(-1, 0, -30), mates.offset(1, 2, 1)}));
            BlockPos vein = new BlockPos(X - 30, ground - 100, Z);
            WaypointScene.give(
                    context, singleplayer, List.of(new WaypointScene.Place("Gold", WaypointMark.DIAMOND, vein)));
            signs(singleplayer, vein);
            pictures(context, ground, vein);
            terminal(context, singleplayer);
        }
    }

    /** Gives the player's map gas and a pool of lava under the tunnel's end at {@code end}, and a find on each side. */
    private static void signs(TestSingleplayerContext singleplayer, BlockPos end) {
        Reading gas = new Reading(Reading.Kind.GAS, Blocks.AIR.defaultBlockState());
        Reading find = new Reading(
                Reading.Kind.FIND, FindBlocks.of(FindKind.FOSSILS).in(LayerBlocks.GREEN_SHALE.defaultBlockState()));
        for (int i = 0; i < GAS_POCKETS; i++) {
            BlockPos pocket = end.offset(4 + 5 * (i % 4), -5 - 4 * (i / 4), -6 + 3 * (i % 5));
            XrayMapScene.see(singleplayer, pocket, pocket, gas);
        }
        XrayMapScene.see(singleplayer, end.offset(-14, -8, -4), end.offset(-4, -6, 4), ExploredProbe.lava());
        for (BlockPos at : List.of(end.offset(-8, 7, 5), end.offset(12, -9, 9))) {
            XrayMapScene.see(singleplayer, at, at, find);
        }
    }

    /** The upgrade terminal at the smallest GUI, on the x-ray's row. */
    private void terminal(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos terminal = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity mapped = TestEntities.vehicle(player, PodEntity.class);
            CharterId charter = PodComponents.registration(mapped).orElseThrow().owner();
            PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
            pod.setPos(mapped.position());
            mapped.discard();
            player.level().addFreshEntity(pod); // arrived-ok: it stands where the player is
            for (ComponentTrack part : List.of(ComponentTrack.MAP_MEMORY, ComponentTrack.MAP_ABOVE)) {
                ScannerPods.fit(server, player, pod, part, 1);
            }
            TestMoney.deposit(server, charter, FUNDS).ifPresent(why -> {
                throw new AssertionError(why);
            });
            TownPowers.switchOn(server);
            BlockPos beside = pod.blockPosition().east(3);
            TerminalBlock.place(
                    player.level(),
                    beside,
                    TerminalTypes.UPGRADE_TERMINAL.block().defaultBlockState(),
                    3);
            return beside;
        });
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(5);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(terminal)));
        ClientWait.screen(context, UpgradeScreen.class);
        UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
        ClientWait.until(
                context,
                "the upgrade screen finished typing",
                client -> screen.typewriter().done());
        context.runOnClient(client -> UpgradeShown.reveal(screen, ComponentTrack.MAP_XRAY));
        context.clickScreenButton("MAP X-RAY  T0");
        ClientWait.until(
                context, "the x-ray's track chosen", client -> UpgradeShown.isChosen(screen, ComponentTrack.MAP_XRAY));
        shot(context, "11-in-the-shop");
        context.setScreen(() -> null);
    }

    private void pictures(ClientGameTestContext context, int ground, BlockPos vein) {
        context.getInput().resizeWindow(1280, 720);
        context.waitTicks(5);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ExploredViewScreen map = XrayMapScene.current(context);
        ClientWait.until(context, "the map whole", client -> !map.loading());
        look(context, map, new BlockPos(X, ground - 90, Z), 4);
        shot(context, "01-the-flat-views");
        XrayMapScene.show(context, map);
        shot(context, "02-in-3d");
        look(context, map, new BlockPos(X, ground - 100, Z), 7);
        shot(context, "03-close");
        RealInput.key(context, InputConstants.KEY_O, 0);
        shot(context, "04-close-no-ore");
        RealInput.key(context, InputConstants.KEY_O, 0);
        shot(context, "05-close-all-ore");
        RealInput.key(context, InputConstants.KEY_O, 0);
        look(context, map, vein.below(4), 9);
        shot(context, "07-gas-lava-finds-near");
        look(context, map, new BlockPos(X, ground - 90, Z), 3);
        shot(context, "08-gas-lava-finds-far");
        ClientChecks.Box ore =
                context.computeOnClient(client -> ClientChecks.Box.of(ClientChecks.button(map, "O ORE: BY TUNNELS")));
        ClientCursor.moveTo(context, ore.x() + ore.width() / 2.0, ore.y() + ore.height() / 2.0);
        shot(context, "09-the-ore-buttons-hint");
        ClientCursor.moveTo(context, 0, 0);
        context.getInput().resizeWindow(640, 480);
        shot(context, "06-smallest-window");
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(5);
        look(context, map, new BlockPos(X, ground - 90, Z), 5);
        int[] middle = context.computeOnClient(client -> map.middle());
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        context.getInput().setCursorPos(middle[0] * scale, middle[1] * scale);
        context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        for (int i = 0; i < TURN_FRAMES; i++) {
            context.getInput().moveCursor(TURN_PIXELS * scale, 0);
            context.waitTick();
            frame(context);
        }
        context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        for (int i = 0; i < ZOOM_STEPS; i++) {
            context.getInput().scroll(1);
            for (int hold = 0; hold < 4; hold++) {
                context.waitTick();
                frame(context);
            }
        }
        moreOfTheWhole(context, map, vein);
        context.runOnClient(client -> ExploredXrayProbe.refuse(map));
        shot(context, "10-cannot-be-drawn");
        XrayMapScene.closeMap(context);
    }

    /** The gap under the pod from close, a waypoint under the pointer, and a larger mine, made up, from far out. */
    private void moreOfTheWhole(ClientGameTestContext context, ExploredViewScreen map, BlockPos vein) {
        context.runOnClient(client -> map.show3d(false));
        context.getInput().resizeWindow(1280, 720);
        context.waitTicks(5);
        BlockPos pod =
                context.computeOnClient(client -> TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                        .blockPosition());
        context.runOnClient(client -> map.show3d(true));
        look(context, map, pod.below(12), 7);
        shot(context, "12-the-gap-from-roof-to-floor");
        look(context, map, vein, 5);
        ScreenRectangle at = context.computeOnClient(client -> map.onScreen(vein));
        ClientCursor.moveTo(context, at.left() + 0.5, at.top() + 0.5);
        shot(context, "13-a-waypoint-under-the-pointer");
        ClientCursor.moveTo(context, 0, 0);
        XrayMine mine = XrayMine.of(4, 2, 3, false);
        context.runOnClient(client ->
                ExploredXrayProbe.learn(Objects.requireNonNull(client.level).dimension(), mine));
        look(context, map, new BlockPos(X, -XrayMine.DEPTH / 2, 100), 0);
        XrayMapScene.drawn(context, map);
        shot(context, "14-a-larger-mine-from-far-out");
        context.runOnClient(client -> {
            int[] middle = map.middle();
            for (int i = 0; i < WHOLE_WAY; i++) {
                map.mouseScrolled(middle[0], middle[1], 0, -1);
            }
        });
        shot(context, "15-from-the-farthest");
        context.getInput().resizeWindow(640, 480);
        look(context, map, pod, 4);
        context.runOnClient(client -> ExploredXrayProbe.tilt(map, STRAIGHT_DOWN));
        shot(context, "16-almost-straight-down");
    }

    /** Puts {@code middle} in the middle, at a step of the flat views' zoom, and shows 3D again if it was shown. */
    private static void look(ClientGameTestContext context, ExploredViewScreen map, BlockPos middle, int zoom) {
        context.runOnClient(client -> {
            boolean in3d = ExploredXrayProbe.triangles(map) > 0;
            map.show3d(false);
            map.enlarge(1);
            map.zoomTo(zoom);
            map.moveTo(middle);
            map.show3d(in3d);
        });
    }

    private void shot(ClientGameTestContext context, String name) {
        context.waitTicks(10);
        int[] window = context.computeOnClient(client ->
                new int[] {client.getWindow().getWidth(), client.getWindow().getHeight()});
        context.takeScreenshot(
                TestScreenshotOptions.of(name).withSize(window[0], window[1]).withDestinationDir(screenshotsDir()));
    }
}
