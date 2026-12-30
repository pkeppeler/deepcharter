package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.pod.LiningKeys;
import io.github.pkeppeler.deepcharter.client.ui.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.creature.scab.ScabWords;
import io.github.pkeppeler.deepcharter.creature.scab.Scabs;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HandbookSheets;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.PodReadout;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "scab-lids" (#931): what a crew reads of the Scabs, in a hall of layer 6 with a pool of lava. A
 * pair comes to a real drill and shuts the shaft; then staged lids: with a low tank, too much ore and a burning hull,
 * along a tunnel, in the middle of a push, from the other seats; the crust on foot; the lining of a mouth, over a
 * crew and in a tunnel too; and the handbook's sheet. The stills with {@code -320} are of a 320 x 240 GUI, the others
 * of 427 x 240.
 */
public class ScabLidsScenario extends EvidenceScenario {
    /** Rows of the shaft's wall that are made whole again: a scene before left lava in it. */
    private static final int DRY = 30;

    @Override
    protected String name() {
        return "scab-lids";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        context.runOnClient(client -> client.options.guiScale().set(2));
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            awaitWorld(context);
            world.getServer().runOnServer(ScabHall::enter);
            ClientWait.arrived(context, world.getServer());
            world.getServer().runOnServer(ScabHall::hall);
            ClientWait.lightSettled(context, world.getServer(), ScabHall.LAYER, ScabHall.X, ScabHall.Z, 24);
            comeAndShut(context, world);
            crowded(context, world);
            tunnel(context, world);
            push(context, world);
            otherSeats(context, world);
            onFoot(context, world);
            mouth(context, world);
            mouthOverACrew(context, world);
            mouthInATunnel(context, world);
            handbook(context);
        }
    }

    /** A real pair: its line while the drill runs, and the first row shut with the lesson in chat. */
    private void comeAndShut(ClientGameTestContext context, TestSingleplayerContext world) {
        ScabHall.board(context, world, BlockPos.ZERO);
        ScabHall.quiet(context);
        context.getInput().holdKey(options -> options.keySprint);
        ScabHall.awaitOnServer(context, world, "a pair on its way", server -> Scabs.outFor(ScabHall.pod(server)));
        context.waitTicks(3); // tick-wait: the line comes and the drill still runs
        frame(context);
        ScabHall.small(this, context, "1-they-come-320", true);
        context.getInput().holdKey(options -> options.keySprint);
        ScabHall.awaitOnServer(
                context,
                world,
                "the lesson",
                server -> ReadMarks.isRead(ScabHall.player(server), ScabWords.FIRST_MARK));
        context.waitTicks(3); // tick-wait: the lesson is in chat
        frame(context);
        ScabHall.small(this, context, "2-first-lid-320", true);
        ScabHall.clean(this, context, "2-first-lid", true);
        context.getInput().releaseKey(options -> options.keySprint);
        world.getServer().runOnServer(server -> ScabHall.scabs(server).forEach(Scab::discard));
    }

    /** Every warning that a lid has to share the plate with. */
    private void crowded(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            PodEntity pod = ScabHall.pod(server);
            BlockPos over = BlockPos.containing(pod.getX() - 2, pod.getY() + 8, pod.getZ() - 2);
            ScabHall.fill(server, over, over.offset(3, 2, 3), ScabHall.crust(true));
            HoldLoads.tooHeavyToClimb(pod);
            pod.setFuel(6f);
            BlockPos beside = BlockPos.containing(pod.getX() - 3, pod.getY() + 1, pod.getZ());
            ScabHall.fill(server, beside, beside, Blocks.LAVA.defaultBlockState());
        });
        ClientWait.until(
                context,
                "a burning hull under a lid",
                client -> ScabHall.hasLine(client, "scab_") && ScabHall.hasLine(client, "burning"));
        ScabHall.clean(this, context, "3-crowded", true);
        ScabHall.small(this, context, "3-crowded-320", true);
        ScabHall.leave(context, world);
    }

    /** A pod in a tunnel, with crust behind it and then to its left. */
    private void tunnel(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            BlockPos low = ScabHall.shaft().offset(-11, -20, -11);
            ScabHall.fill(server, low, low.offset(20, 3, 3), Blocks.AIR.defaultBlockState());
            ScabHall.fill(server, low.offset(6, 0, 0), low.offset(6, 3, 3), ScabHall.crust(true));
        });
        ScabHall.board(context, world, new BlockPos(1, -20, -11));
        for (String side : List.of("behind", "left")) {
            world.getServer().runOnServer(server -> {
                Direction facing = side.equals("behind") ? Direction.EAST : Direction.NORTH;
                ScabHall.pod(server).setYRot(facing.toYRot());
                ScabHall.player(server).setYRot(facing.toYRot());
            });
            ClientWait.until(context, "crust " + side, client -> saysSide(client, side));
            ScabHall.quiet(context);
            ScabHall.clean(this, context, "4-tunnel-" + side, false);
        }
        ScabHall.leave(context, world);
    }

    /** Up into a lid, with the share and the cracks. */
    private void push(ClientGameTestContext context, TestSingleplayerContext world) {
        openShaft(world, 12, 5);
        ScabHall.board(context, world, new BlockPos(0, -20, 8));
        ScabHall.quiet(context);
        context.runOnClient(client -> ClientSession.player(client).setXRot(-60f));
        context.getInput().holdKey(options -> options.keyJump);
        ClientWait.until(
                context, "half a push", client -> ScabHall.vehicle(client).pushing() >= 50);
        ScabHall.clean(this, context, "5-push", false);
        for (int n = 0; n < 60; n++) {
            context.waitTick(); // tick-wait: the recording's pace
            frame(context);
        }
        context.getInput().releaseKey(options -> options.keyJump);
        ScabHall.leave(context, world);
    }

    /** The same lid from the navigator's and the operator's seat, while the pilot pushes. */
    private void otherSeats(ClientGameTestContext context, TestSingleplayerContext world) {
        List<MockPlayer> crew = world.getServer().computeOnServer(ScabHall::crew);
        List<String> seats = List.of("pilot", "second", "third");
        for (int seat = 1; seat < seats.size(); seat++) {
            openShaft(world, 12, 5);
            int mine = seat;
            ScabHall.boardAs(context, world, crew, mine, new BlockPos(0, -20, 8));
            ScabHall.quiet(context);
            world.getServer().runOnServer(server -> crew.getFirst().setInput(Inputs.JUMP));
            ClientWait.until(
                    context, "half a push", client -> ScabHall.vehicle(client).pushing() >= 50);
            ScabHall.clean(this, context, "6-seat-" + seats.get(seat), false);
            world.getServer().runOnServer(server -> crew.getFirst().releaseInput());
            ScabHall.leave(context, world);
        }
        realLidForTheNavigator(context, world, crew);
        // The same push from over the lid, which the cab's roof hides from the pilot: the cracks.
        openShaft(world, 12, 1);
        PodEntity pushed = ScabHall.driven(world, crew.getFirst(), new BlockPos(0, -20, 8));
        world.getServer()
                .runOnServer(server -> ScabHall.player(server)
                        .teleportTo(
                                TestLayers.level(server, ScabHall.LAYER),
                                ScabHall.X + 0.5,
                                ScabHall.FLOOR - 7,
                                ScabHall.Z + 8.5,
                                Set.of(),
                                -45f,
                                60f,
                                true));
        ClientWait.arrived(context, world.getServer());
        ScabHall.quiet(context);
        world.getServer().runOnServer(server -> crew.getFirst().setInput(Inputs.JUMP));
        ScabHall.awaitOnServer(context, world, "half a push", server -> pushed.pushing() >= 60);
        ScabHall.clean(this, context, "5-push-cracks", false);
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
                .runOnServer(server -> ScabHall.fill(
                        server,
                        ScabHall.shaft().below(ScabHall.DEEP),
                        ScabHall.shaft().offset(3, -1, 3),
                        LayerBlocks.SCORIA.defaultBlockState()));
        ScabHall.boardAs(context, world, crew, 1, from);
        ScabHall.quiet(context);
        world.getServer().runOnServer(server -> {
            crew.getFirst().player().setGameMode(GameType.SURVIVAL);
            crew.getFirst().player().setPermanentlyInvulnerable(true);
            crew.getFirst().setInput(Inputs.SPRINT);
        });
        BlockPos low =
                ScabHall.shaft().offset(from).below(ScabTuning.DEFAULT.draw().rows());
        ScabHall.awaitOnServer(
                context,
                world,
                "a row shut",
                server -> BlockPos.betweenClosedStream(low, low.offset(3, 0, 3))
                        .allMatch(cell -> TestLayers.level(server, ScabHall.LAYER)
                                .getBlockState(cell)
                                .is(ScabCrust.BLOCK)));
        ScabHall.clean(this, context, "6-seat-second-told", false);
        world.getServer().runOnServer(server -> {
            crew.getFirst().releaseInput();
            ScabHall.scabs(server).forEach(Scab::discard);
        });
        ScabHall.leave(context, world);
    }

    /** Fresh and cold crust in a wall of the layer's rock. */
    private void onFoot(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            BlockPos wall = ScabHall.shaft().offset(-2, 0, -2);
            ScabHall.fill(server, wall.offset(0, 0, 1), wall.offset(0, 3, 2), ScabHall.crust(true));
            ScabHall.fill(server, wall.offset(0, 0, 4), wall.offset(0, 3, 5), ScabHall.crust(false));
            ScabHall.fill(
                    server,
                    ScabHall.shaft().offset(0, -1, 0),
                    ScabHall.shaft().offset(3, -1, 3),
                    LayerBlocks.SCORIA.defaultBlockState());
            ScabHall.player(server)
                    .teleportTo(
                            TestLayers.level(server, ScabHall.LAYER),
                            ScabHall.X + 5,
                            ScabHall.FLOOR,
                            ScabHall.Z + 1.5,
                            Set.of(),
                            90f,
                            5f,
                            true);
        });
        ClientWait.arrived(context, world.getServer());
        ClientWait.lightSettled(context, world.getServer(), ScabHall.LAYER, ScabHall.X, ScabHall.Z, 8);
        ScabHall.quiet(context);
        ClientWait.until(context, "the wall drawn", ClientWait::isWorldDrawn);
        ScabHall.clean(this, context, "7-crust-on-foot", false);
    }

    /** One press of the lining key at a new bore: at work, and done. */
    private void mouth(ClientGameTestContext context, TestSingleplayerContext world) {
        ScabHall.board(context, world, new BlockPos(13, 0, 0));
        stockBricks(world);
        ScabHall.quiet(context);
        context.runOnClient(client -> ClientSession.player(client).setXRot(35f));
        context.getInput().pressKey(LiningKeys.LINE);
        ClientWait.until(context, "LINING MOUTH", client -> ScabHall.hasLine(client, "lining_mouth"));
        ScabHall.clean(this, context, "8-lining-mouth", false);
        ClientWait.until(context, "the mouth lined", client -> !ScabHall.hasLine(client, "lining_mouth"));
        ScabHall.clean(this, context, "8-mouth-lined", false);
        ScabHall.leave(context, world);
        world.getServer()
                .runOnServer(server -> ScabHall.player(server)
                        .teleportTo(
                                TestLayers.level(server, ScabHall.LAYER),
                                ScabHall.X + 11,
                                ScabHall.FLOOR + 1,
                                ScabHall.Z - 0.5,
                                Set.of(),
                                -55f,
                                30f,
                                true));
        ClientWait.arrived(context, world.getServer());
        ScabHall.quiet(context);
        ScabHall.clean(this, context, "8-mouth-lined-outside", false);
    }

    /** The same press beside a crew's shaft: three bricks, and the line that says why there is no fourth. */
    private void mouthOverACrew(ClientGameTestContext context, TestSingleplayerContext world) {
        MockPlayer below = world.getServer()
                .computeOnServer(server -> ScabHall.crew(server).getFirst());
        world.getServer().runOnServer(server -> {
            ScabHall.fill(
                    server,
                    ScabHall.shaft().offset(-3, -DRY, -1),
                    ScabHall.shaft().offset(-1, -1, 4),
                    LayerBlocks.SCORIA.defaultBlockState());
            ScabHall.fill(
                    server,
                    ScabHall.shaft().below(20),
                    ScabHall.shaft().offset(3, -1, 3),
                    Blocks.AIR.defaultBlockState());
        });
        PodEntity deep = ScabHall.driven(world, below, new BlockPos(0, -20, 0));
        ScabHall.board(context, world, new BlockPos(4, 0, 0));
        stockBricks(world);
        ScabHall.quiet(context);
        context.getInput().pressKey(LiningKeys.LINE);
        ClientWait.until(context, "LINING MOUTH", client -> ScabHall.hasLine(client, "lining_mouth"));
        ClientWait.until(context, "the mouth lined", client -> !ScabHall.hasLine(client, "lining_mouth"));
        if (world.getServer().computeOnServer(server -> below.player().getVehicle() != deep)) {
            throw new AssertionError("the crew below should still be aboard");
        }
        ScabHall.clean(this, context, "8-mouth-over-a-crew", false);
        ScabHall.leave(context, world);
        world.getServer().runOnServer(server -> {
            below.leave();
            deep.discard();
        });
    }

    /** The same press in a tunnel as high as the pod: no brick, and the line that says why. */
    private void mouthInATunnel(ClientGameTestContext context, TestSingleplayerContext world) {
        BlockPos from = new BlockPos(1, -20, -11);
        world.getServer().runOnServer(server -> {
            BlockPos low = ScabHall.shaft().offset(-11, -20, -11);
            ScabHall.fill(server, low, low.offset(20, 3, 3), Blocks.AIR.defaultBlockState());
        });
        ScabHall.board(context, world, from);
        stockBricks(world);
        world.getServer().runOnServer(server -> {
            ScabHall.pod(server).setYRot(Direction.EAST.toYRot());
            ScabHall.player(server).setYRot(Direction.EAST.toYRot());
        });
        ScabHall.quiet(context);
        context.getInput().pressKey(LiningKeys.LINE);
        ClientWait.until(context, "the line of the bricks left off", client -> {
            Component line = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
            return line != null && line.getString().startsWith("Bricks left off: 2.");
        });
        ScabHall.clean(this, context, "8-mouth-in-a-tunnel", false);
        ScabHall.small(this, context, "8-mouth-in-a-tunnel-320", false);
        ScabHall.leave(context, world);
    }

    private static void stockBricks(TestSingleplayerContext world) {
        world.getServer()
                .runOnServer(server ->
                        PodLining.modify(ScabHall.pod(server), state -> LiningStocks.state(0, 20, 0, false, false)));
    }

    private void handbook(ClientGameTestContext context) {
        List<HandbookPage> pages = context.computeOnClient(ShippedHandbook::everyChapterFull);
        context.setScreen(() -> new HandbookScreen(pages, id -> true, id -> {}, List.of()));
        ClientWait.screen(context, HandbookScreen.class);
        context.getInput().resizeWindow(640, 480);
        int first = 0;
        while (!(pages.get(first) instanceof HandbookPage.Chapter text)
                || !text.id().getPath().contains("staying_safe")) {
            first++;
        }
        int at = first;
        HandbookScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HandbookScreen.class));
        context.runOnClient(client -> HandbookSheets.turnTo(screen, at, List.of("When Scabs come")));
        context.waitTicks(20); // tick-wait: the sheet has turned
        resizedStill(context, "9-handbook-320");
        context.setScreen(() -> null);
        context.getInput().resizeWindow(854, 480);
    }

    /**
     * A shaft of a pod's width in whole rock, 20 blocks under the hall's floor, with {@code rows} of hot crust in it.
     */
    private static void openShaft(TestSingleplayerContext world, int up, int rows) {
        world.getServer().runOnServer(server -> {
            BlockPos foot = ScabHall.shaft().offset(0, -20, 8);
            ScabHall.fill(server, foot, foot.offset(3, 17, 3), Blocks.AIR.defaultBlockState());
            ScabHall.fill(server, foot.offset(0, up - rows + 1, 0), foot.offset(3, up, 3), ScabHall.crust(true));
        });
    }

    private static boolean saysSide(Minecraft client, String side) {
        return ClientSession.player(client).getVehicle() instanceof PodEntity pod
                && PodReadout.texts(client, pod).stream()
                        .anyMatch(line -> line.getString().contains("SHUT " + side.toUpperCase(Locale.ROOT)));
    }
}
