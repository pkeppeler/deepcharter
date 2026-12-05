package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.outpost.PlacementReadoutHud;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.Placements.Readout;
import io.github.pkeppeler.deepcharter.outpost.Placements.Verdict;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene.Scene;
import io.github.pkeppeler.deepcharter.test.support.PlacementStage;
import io.github.pkeppeler.deepcharter.test.support.PlacementStage.Spot;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Evidence scenario "outpost-shell" for #1239 (ADR 0135): the shell's exposure rule as a player reads it.
 *
 * <ol>
 *   <li>A kit hall in layer 1 at the bottom of a shaft taller than a room may be: the pump's unattended line counts
 *       the hatch's gaps.
 *   <li>The hatch closed with slag brick: the line reads SEALED AND QUIET.
 *   <li>A sealed pocket of layer 3's rock: slag brick in hand reads HOLDS HERE, and a plank, which layer 3 does not
 *       hold, SHELTERED.
 *   <li>The pocket opened to a shaft over the span: the plank reads WILL NOT HOLD UNATTENDED.
 *   <li>The same view with an empty hand, which draws no placement readout.
 * </ol>
 */
public class OutpostShellScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 8;
    private static final int TYPING_FRAMES = 45;
    private static final float FACE_NORTH = 180f;
    private static final float LOOK_SLIGHTLY_DOWN = 8f;
    /**
     * The kit's shaft reaches this far over the floor: past a room's span with the hall under it, so the hall is open
     * to the outside.
     */
    private static final int SHAFT_TOP = 46;
    /**
     * The row of the kit hall's ceiling over its floor, and the hatch's reach from the middle: the kit leaves a 5 by 5
     * hole.
     */
    private static final int HATCH_ROW = 6;

    private static final int HATCH = 2;

    @Override
    protected String name() {
        return "outpost-shell";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            Scene scene = singleplayer.getServer().computeOnServer(OutpostScene::stage);
            ClientWait.until(
                    context,
                    "the player in layer 1 on a charter",
                    client -> client.player != null
                            && TestLayers.clientIsIn(client, 1)
                            && ClientCharter.view().isPresent());
            singleplayer.getServer().runOnServer(server -> {
                OutpostScene.build(server, scene);
                ServerLevel one = TestLayers.level(server, 1);
                BlockPos floor = scene.floor();
                // The shaft the pod came down goes on up, as a real one does to the surface.
                RoomCarver.carve(one, floor.offset(-1, HATCH_ROW + 1, -1), floor.offset(2, SHAFT_TOP + 1, 2), stone());
                RoomCarver.carve(one, floor.offset(0, HATCH_ROW, 0), floor.offset(1, SHAFT_TOP, 1), air());
                OutpostScene.standIn(server, scene, 0.5, 0.5, FACE_NORTH, LOOK_SLIGHTLY_DOWN);
            });
            settle(context);
            openPump(context, scene);
            screenshot(context, "shell-1-pump-hatch-open");
            context.setScreen(() -> null);

            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                BlockPos ceiling = scene.floor().above(HATCH_ROW);
                for (BlockPos pos :
                        BlockPos.betweenClosed(ceiling.offset(-HATCH, 0, -HATCH), ceiling.offset(HATCH, 0, HATCH))) {
                    one.setBlock(pos, SlagBrick.BLOCK.defaultBlockState(), 3);
                }
            });
            openPump(context, scene);
            screenshot(context, "shell-2-pump-sealed-and-quiet");
            context.setScreen(() -> null);

            Spot spot = singleplayer.getServer().computeOnServer(server -> PlacementStage.build(server, 3));
            ClientWait.until(context, "the player in layer 3", client -> TestLayers.clientIsIn(client, 3));
            settle(context);
            showReadout(context, singleplayer, new ItemStack(SlagBrick.item()), Verdict.HOLDS_HERE);
            screenshot(context, "shell-3-slag-holds-here");
            showReadout(context, singleplayer, new ItemStack(Items.OAK_PLANKS), Verdict.SHELTERED);
            screenshot(context, "shell-4-plank-sheltered");

            singleplayer.getServer().runOnServer(server -> {
                ServerLevel three = TestLayers.level(server, 3);
                // A shaft up from the pocket's ceiling over the spot, longer than a room may span.
                BlockPos top = spot.placed().above(3);
                RoomCarver.carve(three, top.offset(-1, 0, -1), top.offset(1, SHAFT_TOP, 1), stone());
                RoomCarver.carve(three, top, top.above(SHAFT_TOP - 1), air());
            });
            showReadout(context, singleplayer, new ItemStack(Items.OAK_PLANKS), Verdict.WILL_NOT_HOLD);
            screenshot(context, "shell-5-plank-will-not-hold");

            // The same view with nothing in hand: no placement readout, for comparing what else the HUD draws there.
            singleplayer.getServer().runOnServer(server -> PlacementStage.hold(server, ItemStack.EMPTY));
            ClientWait.until(
                    context,
                    "the placement readout gone",
                    client -> PlacementReadoutHud.shown().isEmpty());
            context.runOnClient(client -> TransmissionOverlay.reset());
            hold(context);
            screenshot(context, "shell-6-empty-hand");
        }
    }

    private static BlockState stone() {
        return Blocks.STONE.defaultBlockState();
    }

    private static BlockState air() {
        return Blocks.AIR.defaultBlockState();
    }

    private void showReadout(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, ItemStack held, Verdict verdict) {
        singleplayer.getServer().runOnServer(server -> PlacementStage.hold(server, held));
        ClientWait.until(
                context,
                held.getHoverName().getString() + " reading " + verdict,
                client -> PlacementReadoutHud.shown()
                        .map(Readout::verdict)
                        .filter(verdict::equals)
                        .isPresent(),
                client -> "the readout shows "
                        + PlacementReadoutHud.shown()
                                .map(readout -> readout.verdict().label().getString()
                                        + readout.reason()
                                                .map(Component::getString)
                                                .orElse(""))
                                .orElse("nothing"));
        // The layer's arrival message would cover the readout.
        context.runOnClient(client -> TransmissionOverlay.reset());
        hold(context);
    }

    private void openPump(ClientGameTestContext context, Scene scene) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.pump())));
        ClientWait.screen(context, FuelPumpScreen.class);
        for (int i = 0; i < TYPING_FRAMES; i++) {
            boolean done = context.computeOnClient(
                    client -> ClientSession.screen(client, Screen.class) instanceof TerminalViewScreen view
                            && view.typewriter().done());
            if (done) {
                break;
            }
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
        hold(context);
    }

    /**
     * Clears the transmissions and toasts, and waits until the client holds the chunks round the player and has drawn
     * what is in view.
     */
    private static void settle(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        BlockPos at =
                context.computeOnClient(client -> ClientSession.player(client).blockPosition());
        ClientWait.chunksAround(context, at.getX(), at.getZ(), 16);
        ClientWait.until(
                context, "every section in view rendered", client -> client.levelRenderer.hasRenderedAllSections());
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
