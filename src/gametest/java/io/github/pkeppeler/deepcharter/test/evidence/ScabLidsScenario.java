package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.LiningKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrustBlock;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.creature.scab.ScabWords;
import io.github.pkeppeler.deepcharter.creature.scab.Scabs;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.PodReadout;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;

/**
 * Evidence scenario "scab-lids" (#931): what a crew reads of the Scabs, in a hall of layer 6 with a pool of lava. A
 * pair comes to a real drill and shuts the shaft; then staged lids: with a low tank, too much ore and a burning hull,
 * along a tunnel, in the middle of a push, from the other seats; the crust on foot; the lining of a mouth; and the
 * handbook's pages. The stills with {@code -320} are of a 320 x 240 GUI, the others of 427 x 240.
 */
public class ScabLidsScenario extends EvidenceScenario {
    private static final int LAYER = 6;
    private static final int X = 1000;
    private static final int Z = 1000;
    private static final int FLOOR = CampaignBands.LAYER_6.maxY() - 100;
    private static final int DEEP = 48;
    /** Client ticks for the action bar's last line to fade. */
    private static final int LINE_TICKS = 70;

    @Override
    protected String name() {
        return "scab-lids";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        context.runOnClient(client -> client.options.guiScale().set(2));
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            awaitWorld(context);
            world.getServer().runOnServer(ScabLidsScenario::enter);
            ClientWait.arrived(context, world.getServer());
            world.getServer().runOnServer(ScabLidsScenario::hall);
            ClientWait.lightSettled(context, world.getServer(), LAYER, X, Z, 24);
            comeAndShut(context, world);
            crowded(context, world);
            tunnel(context, world);
            push(context, world);
            otherSeats(context, world);
            onFoot(context, world);
            mouth(context, world);
            handbook(context);
        }
    }

    private static void enter(MinecraftServer server) {
        // A test's world has no mobs and no difficulty.
        server.getGameRules().set(GameRules.SPAWN_MOBS, true, server);
        server.setDifficulty(Difficulty.NORMAL, true);
        ServerPlayer player = player(server);
        Charters.found(server, player.getUUID(), "Pell, Orrin and Dace");
        player.setGameMode(GameType.SURVIVAL);
        player.setPermanentlyInvulnerable(true);
        player.teleportTo(TestLayers.level(server, LAYER), X + 8, FLOOR, Z + 2, Set.of(), -90f, 10f, true);
    }

    /** The hall with its pool, on whole rock. */
    private static void hall(MinecraftServer server) {
        ServerLevel level = TestLayers.level(server, LAYER);
        BlockPos shaft = shaft();
        RoomCarver.carve(
                level, shaft.offset(-12, -DEEP, -12), shaft.offset(24, 8, 14), LayerBlocks.SCORIA.defaultBlockState());
        RoomCarver.carve(level, shaft.offset(-1, 0, -2), shaft.offset(23, 6, 5), Blocks.AIR.defaultBlockState());
        RoomCarver.carve(level, shaft.offset(18, -1, 0), shaft.offset(21, -1, 3), Blocks.LAVA.defaultBlockState());
    }

    private static BlockPos shaft() {
        return new BlockPos(X, FLOOR, Z);
    }

    /** A real pair: its line while the drill runs, and the first row shut with the lesson in chat. */
    private void comeAndShut(ClientGameTestContext context, TestSingleplayerContext world) {
        board(context, world, BlockPos.ZERO);
        quiet(context);
        context.getInput().holdKey(options -> options.keySprint);
        awaitOnServer(context, world, "a pair on its way", server -> Scabs.outFor(pod(server)));
        context.waitTicks(3); // tick-wait: the line comes and the drill still runs
        frame(context);
        small(context, "1-they-come-320", true);
        context.getInput().holdKey(options -> options.keySprint);
        awaitOnServer(context, world, "the lesson", server -> ReadMarks.isRead(player(server), ScabWords.FIRST_MARK));
        context.waitTicks(3); // tick-wait: the lesson is in chat
        frame(context);
        small(context, "2-first-lid-320", true);
        still(context, "2-first-lid", true);
        context.getInput().releaseKey(options -> options.keySprint);
        world.getServer()
                .runOnServer(server -> pod(server)
                        .level()
                        .getEntitiesOfClass(
                                Scab.class, pod(server).getBoundingBox().inflate(100))
                        .forEach(Scab::discard));
    }

    /** Every warning that a lid has to share the plate with. */
    private void crowded(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            PodEntity pod = pod(server);
            BlockPos over = BlockPos.containing(pod.getX() - 2, pod.getY() + 8, pod.getZ() - 2);
            fill(server, over, over.offset(3, 2, 3), crust(true));
            while (!PodLoad.of(pod).cannotClimb()) {
                pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM));
            }
            pod.setFuel(6f);
            BlockPos beside = BlockPos.containing(pod.getX() - 3, pod.getY() + 1, pod.getZ());
            fill(server, beside, beside, Blocks.LAVA.defaultBlockState());
        });
        ClientWait.until(
                context,
                "a burning hull under a lid",
                client -> hasLine(client, "scab_") && hasLine(client, "burning"));
        still(context, "3-crowded", true);
        small(context, "3-crowded-320", true);
        leave(context, world);
    }

    /** A pod in a tunnel, with crust behind it and then to its left. */
    private void tunnel(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            BlockPos low = shaft().offset(-11, -20, -11);
            fill(server, low, low.offset(20, 3, 3), Blocks.AIR.defaultBlockState());
            fill(server, low.offset(6, 0, 0), low.offset(6, 3, 3), crust(true));
        });
        board(context, world, new BlockPos(1, -20, -11));
        for (String side : List.of("behind", "left")) {
            world.getServer().runOnServer(server -> {
                Direction facing = side.equals("behind") ? Direction.EAST : Direction.NORTH;
                pod(server).setYRot(facing.toYRot());
                player(server).setYRot(facing.toYRot());
            });
            ClientWait.until(context, "crust " + side, client -> saysSide(client, side));
            quiet(context);
            still(context, "4-tunnel-" + side, false);
        }
        leave(context, world);
    }

    /** Up into a lid, with the share and the cracks. */
    private void push(ClientGameTestContext context, TestSingleplayerContext world) {
        openShaft(world, 12, 5);
        board(context, world, new BlockPos(0, -20, 8));
        quiet(context);
        context.runOnClient(client -> ClientSession.player(client).setXRot(-60f));
        context.getInput().holdKey(options -> options.keyJump);
        ClientWait.until(context, "half a push", client -> vehicle(client).pushing() >= 50);
        still(context, "5-push", false);
        for (int n = 0; n < 60; n++) {
            context.waitTick(); // tick-wait: the recording's pace
            frame(context);
        }
        context.getInput().releaseKey(options -> options.keyJump);
        leave(context, world);
    }

    /** The same lid from the navigator's and the operator's seat, while the pilot pushes. */
    private void otherSeats(ClientGameTestContext context, TestSingleplayerContext world) {
        List<MockPlayer> crew = world.getServer().computeOnServer(ScabLidsScenario::crew);
        List<String> seats = List.of("pilot", "second", "third");
        for (int seat = 1; seat < seats.size(); seat++) {
            openShaft(world, 12, 5);
            int mine = seat;
            boardAs(context, world, crew, mine, new BlockPos(0, -20, 8));
            quiet(context);
            world.getServer().runOnServer(server -> crew.getFirst().setInput(Inputs.JUMP));
            ClientWait.until(context, "half a push", client -> vehicle(client).pushing() >= 50);
            still(context, "6-seat-" + seats.get(seat), false);
            world.getServer().runOnServer(server -> crew.getFirst().releaseInput());
            leave(context, world);
        }
        realLidForTheNavigator(context, world, crew);
        // The same push from over the lid, which the cab's roof hides from the pilot: the cracks.
        openShaft(world, 12, 1);
        PodEntity pushed = pushedBy(world, crew.getFirst());
        world.getServer()
                .runOnServer(server -> player(server)
                        .teleportTo(
                                TestLayers.level(server, LAYER),
                                X + 0.5,
                                FLOOR - 7,
                                Z + 8.5,
                                Set.of(),
                                -45f,
                                60f,
                                true));
        ClientWait.arrived(context, world.getServer());
        quiet(context);
        world.getServer().runOnServer(server -> crew.getFirst().setInput(Inputs.JUMP));
        awaitOnServer(context, world, "half a push", server -> pushed.pushing() >= 60);
        still(context, "5-push-cracks", false);
        world.getServer().runOnServer(server -> {
            crew.forEach(MockPlayer::leave);
            pushed.discard();
        });
    }

    /** A real pair shuts the shaft of a pod whose navigator the player is: the one line that seat gets. */
    private void realLidForTheNavigator(
            ClientGameTestContext context, TestSingleplayerContext world, List<MockPlayer> crew) {
        BlockPos from = new BlockPos(8, 0, 0);
        // The five rows of the first lid lie near enough to be on this pod's way home, and a sixth never comes.
        world.getServer()
                .runOnServer(server -> fill(
                        server, shaft().below(DEEP), shaft().offset(3, -1, 3), LayerBlocks.SCORIA.defaultBlockState()));
        boardAs(context, world, crew, 1, from);
        quiet(context);
        world.getServer().runOnServer(server -> {
            crew.getFirst().player().setGameMode(GameType.SURVIVAL);
            crew.getFirst().player().setPermanentlyInvulnerable(true);
            crew.getFirst().setInput(Inputs.SPRINT);
        });
        BlockPos low = shaft().offset(from).below(ScabTuning.DEFAULT.draw().rows());
        awaitOnServer(
                context,
                world,
                "a row shut",
                server -> BlockPos.betweenClosedStream(low, low.offset(3, 0, 3))
                        .allMatch(cell -> TestLayers.level(server, LAYER)
                                .getBlockState(cell)
                                .is(ScabCrust.BLOCK)));
        still(context, "6-seat-second-told", false);
        world.getServer().runOnServer(server -> {
            crew.getFirst().releaseInput();
            pod(server)
                    .level()
                    .getEntitiesOfClass(Scab.class, pod(server).getBoundingBox().inflate(100))
                    .forEach(Scab::discard);
        });
        leave(context, world);
    }

    /** Fresh and cold crust in a wall of the layer's rock. */
    private void onFoot(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            BlockPos wall = shaft().offset(-2, 0, -2);
            fill(server, wall.offset(0, 0, 1), wall.offset(0, 3, 2), crust(true));
            fill(server, wall.offset(0, 0, 4), wall.offset(0, 3, 5), crust(false));
            fill(server, shaft().offset(0, -1, 0), shaft().offset(3, -1, 3), LayerBlocks.SCORIA.defaultBlockState());
            player(server).teleportTo(TestLayers.level(server, LAYER), X + 5, FLOOR, Z + 1.5, Set.of(), 90f, 5f, true);
        });
        ClientWait.arrived(context, world.getServer());
        ClientWait.lightSettled(context, world.getServer(), LAYER, X, Z, 8);
        quiet(context);
        ClientWait.until(context, "the wall drawn", ClientWait::isWorldDrawn);
        still(context, "7-crust-on-foot", false);
    }

    /** One press of the lining key at a new bore: at work, and done. */
    private void mouth(ClientGameTestContext context, TestSingleplayerContext world) {
        board(context, world, new BlockPos(13, 0, 0));
        world.getServer()
                .runOnServer(
                        server -> PodLining.modify(pod(server), state -> LiningStocks.state(0, 20, 0, false, false)));
        quiet(context);
        context.runOnClient(client -> ClientSession.player(client).setXRot(35f));
        context.getInput().pressKey(LiningKeys.LINE);
        ClientWait.until(context, "LINING MOUTH", client -> hasLine(client, "lining_mouth"));
        still(context, "8-lining-mouth", false);
        ClientWait.until(context, "the mouth lined", client -> !hasLine(client, "lining_mouth"));
        still(context, "8-mouth-lined", false);
        leave(context, world);
        world.getServer()
                .runOnServer(server -> player(server)
                        .teleportTo(
                                TestLayers.level(server, LAYER),
                                X + 11,
                                FLOOR + 1,
                                Z - 0.5,
                                Set.of(),
                                -55f,
                                30f,
                                true));
        ClientWait.arrived(context, world.getServer());
        quiet(context);
        still(context, "8-mouth-lined-outside", false);
    }

    private void handbook(ClientGameTestContext context) {
        List<HandbookPage> pages = context.computeOnClient(ShippedHandbook::everyChapterFull);
        context.setScreen(() -> new HandbookScreen(pages, id -> true, id -> {}, List.of()));
        ClientWait.screen(context, HandbookScreen.class);
        context.getInput().resizeWindow(640, 480);
        int first = 0;
        while (!(pages.get(first) instanceof HandbookPage.ChapterText text)
                || !text.id().getPath().contains("staying_safe")) {
            first++;
        }
        int at = first;
        HandbookScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HandbookScreen.class));
        context.runOnClient(client -> screen.goTo(at));
        for (int turn = 1; turn <= 11; turn++) {
            context.waitTicks(20); // tick-wait: the page has turned
            if (turn >= 6) {
                resizedStill(context, "9-handbook-320-" + turn);
            }
            context.runOnClient(client -> screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0)));
        }
        context.setScreen(() -> null);
        context.getInput().resizeWindow(854, 480);
    }

    /**
     * A shaft of a pod's width in whole rock, 20 blocks under the hall's floor, with {@code rows} of hot crust in it.
     */
    private static void openShaft(TestSingleplayerContext world, int up, int rows) {
        world.getServer().runOnServer(server -> {
            BlockPos foot = shaft().offset(0, -20, 8);
            fill(server, foot, foot.offset(3, 17, 3), Blocks.AIR.defaultBlockState());
            fill(server, foot.offset(0, up - rows + 1, 0), foot.offset(3, up, 3), crust(true));
        });
    }

    private static BlockState crust(boolean fresh) {
        return ScabCrust.BLOCK.defaultBlockState().setValue(ScabCrustBlock.FRESH, fresh);
    }

    private static void fill(MinecraftServer server, BlockPos from, BlockPos to, BlockState state) {
        ServerLevel level = TestLayers.level(server, LAYER);
        for (BlockPos cell : BlockPos.betweenClosed(from, to)) {
            level.setBlockAndUpdate(cell, state);
        }
    }

    private static void board(ClientGameTestContext context, TestSingleplayerContext world, BlockPos from) {
        boardAs(context, world, List.of(), 0, from);
    }

    /** Puts the player in seat {@code seat} of a lit Hauler with its feet at {@code from}, counted from the shaft. */
    private static void boardAs(
            ClientGameTestContext context,
            TestSingleplayerContext world,
            List<MockPlayer> crew,
            int seat,
            BlockPos from) {
        world.getServer().runOnServer(server -> {
            BlockPos at = shaft().offset(from);
            player(server)
                    .teleportTo(
                            TestLayers.level(server, LAYER),
                            at.getX() + 2,
                            at.getY(),
                            at.getZ() + 2,
                            Set.of(),
                            -90f,
                            10f,
                            true);
        });
        ClientWait.arrived(context, world.getServer());
        int id = world.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            PodEntity pod = TestEntities.create(PodRegistry.HAULER, player.level());
            pod.setPos(player.position());
            pod.setYRot(-90f);
            player.level().addFreshEntity(pod);
            ScannerPods.fit(server, player, pod, ComponentTrack.DRILL, 5);
            ScannerPods.fit(server, player, pod, ComponentTrack.LIGHTS, 2);
            pod.setFuel(60f);
            List<ServerPlayer> order =
                    new ArrayList<>(crew.stream().map(MockPlayer::player).toList());
            order.add(Math.min(seat, order.size()), player);
            for (ServerPlayer rider : order) {
                if (!rider.startRiding(pod)) {
                    throw new AssertionError(rider.getScoreboardName() + " should board the pod");
                }
            }
            return pod.getId();
        });
        ClientWait.until(
                context,
                "the player aboard",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod && pod.getId() == id);
        ClientWait.until(context, "the world drawn", ClientWait::isWorldDrawn);
    }

    /** A lit Hauler at the foot of {@link #openShaft}, with {@code pilot} at its controls. */
    private static PodEntity pushedBy(TestSingleplayerContext world, MockPlayer pilot) {
        return world.getServer().computeOnServer(server -> {
            BlockPos at = shaft().offset(0, -20, 8);
            PodEntity pod = TestEntities.create(PodRegistry.HAULER, TestLayers.level(server, LAYER));
            pod.setPos(at.getX() + 2, at.getY(), at.getZ() + 2);
            pod.level().addFreshEntity(pod);
            ScannerPods.fit(server, player(server), pod, ComponentTrack.LIGHTS, 2);
            pod.setFuel(60f);
            if (!pilot.player().startRiding(pod)) {
                throw new AssertionError("the pilot should board the pod");
            }
            return pod;
        });
    }

    private static void leave(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            PodEntity pod = pod(server);
            pod.ejectPassengers();
            pod.discard();
        });
        ClientWait.until(
                context,
                "the player on foot",
                client -> ClientSession.player(client).getVehicle() == null);
    }

    private static List<MockPlayer> crew(MinecraftServer server) {
        ServerPlayer player = player(server);
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        List<MockPlayer> crew = new ArrayList<>();
        for (String name : List.of("MockOne", "MockTwo")) {
            MockPlayer mock = MockPlayers.join(server, name, player.level(), player.position());
            UUID id = mock.player().getUUID();
            if (Charters.apply(server, id, charter).isPresent()
                    || Charters.approve(server, player.getUUID(), id).isPresent()) {
                throw new AssertionError(name + " should join the charter");
            }
            crew.add(mock);
        }
        return crew;
    }

    /** Clears what is no part of the readout: transmissions, slips, old chat and the action bar. */
    private static void quiet(ClientGameTestContext context) {
        context.waitTicks(LINE_TICKS); // tick-wait: the action bar's last line fades
        context.runOnClient(client -> {
            if (ObjectiveHud.shown(client).isPresent()) {
                ObjectiveHud.toggle();
            }
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
        });
    }

    private void small(ClientGameTestContext context, String name, boolean chat) {
        context.getInput().resizeWindow(640, 480);
        still(context, name, chat);
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(2); // tick-wait: the GUI takes the window's size on the next frame
    }

    /** A still of the window as it is, with chat open or not. */
    private void still(ClientGameTestContext context, String name, boolean chat) {
        if (chat) {
            context.setScreen(() -> new ChatScreen("", false));
        }
        context.waitTicks(3); // tick-wait: the GUI lays itself out anew
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        context.waitTick(); // tick-wait: and is drawn without them
        resizedStill(context, name);
        if (chat) {
            context.setScreen(() -> null);
        }
    }

    private static void awaitOnServer(
            ClientGameTestContext context, TestSingleplayerContext world, String what, Predicate<MinecraftServer> met) {
        for (int tick = 0; tick < 1200; tick++) {
            if (world.getServer().computeOnServer(met::test)) {
                return;
            }
            context.waitTick(); // tick-wait: polls the server
        }
        throw new AssertionError("no " + what);
    }

    private static boolean hasLine(Minecraft client, String start) {
        return ClientSession.player(client).getVehicle() instanceof PodEntity pod
                && PodReadout.texts(client, pod).stream()
                        .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                                && contents.getKey().startsWith("hud.deepcharter.pod." + start));
    }

    private static boolean saysSide(Minecraft client, String side) {
        return ClientSession.player(client).getVehicle() instanceof PodEntity pod
                && PodReadout.texts(client, pod).stream()
                        .anyMatch(line -> line.getString().contains("SHUT " + side.toUpperCase(Locale.ROOT)));
    }

    private static PodEntity vehicle(Minecraft client) {
        return TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
    }

    private static PodEntity pod(MinecraftServer server) {
        return TestEntities.vehicle(player(server), PodEntity.class);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> !player.getScoreboardName().startsWith("Mock"))
                .findFirst()
                .orElseThrow();
    }
}
