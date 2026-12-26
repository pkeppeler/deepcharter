package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.layer.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtTextField;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TerminalTestTypes;
import java.util.Objects;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest for #59 and #2198: a terminal with no power opens no screen, the fuse's power brings its online
 * screen, the server refuses an open request from too far, and a feature's own screen is updated in place by an action.
 */
public class TerminalFrameworkClientTest implements FabricClientGameTest {
    private static final int FAR_BLOCKS = 20;
    private static final int REFUSAL_TICKS = 20;

    /** The terminals the test places, as absolute positions. */
    private record Scene(BlockPos pump, BlockPos farPump, BlockPos open) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            Scene scene = singleplayer.getServer().computeOnServer(TerminalFrameworkClientTest::setUp);

            deadTerminalOpensNoScreen(context, singleplayer, scene);
            onlineScreenOpensWithPower(context, singleplayer, scene);
            farRequestIsRefused(context, scene);
            customScreenUpdatesInPlace(context, scene);
            anAnswerNeverOpensAPage(context, scene);
            aRefusalThatEndsThePageClosesIt(context, singleplayer, scene);
        }
    }

    /** The player founds a charter and has a pump and a test terminal beside them and a second pump far away. */
    private static Scene setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        require(
                Charters.found(server, player.getUUID(), "Terminal Test Charter")
                        .isEmpty(),
                "founding should succeed");
        BlockPos here = player.blockPosition();
        Scene scene = new Scene(
                here.relative(Direction.EAST, 2),
                here.relative(Direction.EAST, FAR_BLOCKS),
                here.relative(Direction.WEST, 2));
        server.overworld()
                .setBlock(scene.pump(), TerminalTypes.FUEL_PUMP.block().defaultBlockState(), 3);
        server.overworld().setBlock(scene.open(), TerminalTestTypes.OPEN.block().defaultBlockState(), 3);
        server.overworld()
                .setBlock(scene.farPump(), TerminalTypes.FUEL_PUMP.block().defaultBlockState(), 3);
        return scene;
    }

    private static void request(ClientGameTestContext context, BlockPos pos) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(pos)));
    }

    private static void farRequestIsRefused(ClientGameTestContext context, Scene scene) {
        request(context, scene.farPump());
        context.waitTicks(REFUSAL_TICKS);
        require(
                context.computeOnClient(client -> client.gui.screen() == null),
                "an open request from " + FAR_BLOCKS + " blocks away must not open a screen");
    }

    private static void deadTerminalOpensNoScreen(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Scene scene) {
        request(context, scene.pump());
        context.waitTicks(REFUSAL_TICKS);
        require(
                context.computeOnClient(client -> client.gui.screen() == null),
                "a terminal with no power must not open a screen");
        Optional<TerminalRefusal> refusal = singleplayer
                .getServer()
                .computeOnServer(server ->
                        Terminals.open(server.getPlayerList().getPlayers().getFirst(), scene.pump()));
        require(
                refusal.equals(Optional.of(TerminalRefusal.NO_POWER)),
                "the server should say there is no power, got " + refusal);
    }

    private static void onlineScreenOpensWithPower(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Scene scene) {
        require(
                singleplayer
                        .getServer()
                        .computeOnServer(server -> Terminals.powerOn(
                                server.getPlayerList().getPlayers().getFirst())),
                "the power should go on");
        request(context, scene.pump());
        ClientWait.screen(context, FuelPumpScreen.class);
        FuelPumpScreen screen = context.computeOnClient(client -> ClientSession.screen(client, FuelPumpScreen.class));
        ClientWait.until(
                context,
                "the fuel pump screen finished typing",
                client -> screen.typewriter().done(),
                client -> "typewriter text '" + screen.typewriter().text() + "'");
        require(
                screen.typewriter().text().contains("ONLINE"),
                "the online text says so, got '" + screen.typewriter().text() + "'");
        context.waitTicks(5);
        context.setScreen(() -> null);
    }

    /** A feature's own online screen keeps its text field when the server answers an action: it is updated, not replaced. */
    private static void customScreenUpdatesInPlace(ClientGameTestContext context, Scene scene) {
        TerminalScreens.register(TerminalTestTypes.OPEN, InPlaceScreen::new);
        request(context, scene.open());
        ClientWait.screen(context, InPlaceScreen.class);
        InPlaceScreen screen = context.computeOnClient(client -> ClientSession.screen(client, InPlaceScreen.class));
        require(
                screen.view().type().equals(TerminalTestTypes.OPEN.id()),
                "a terminal that needs no power opens online, got "
                        + screen.view().type());
        context.runOnClient(client -> screen.field().setValue("RIGGS"));
        context.runOnClient(client -> ClientPlayNetworking.send(
                new TerminalActionPayload(scene.open(), Optional.empty(), TerminalTestTypes.PING, new CompoundTag())));
        ClientWait.until(
                context,
                "one in-place update",
                client -> screen.updates() == 1,
                client -> "updates " + screen.updates());
        require(
                context.computeOnClient(client -> client.gui.screen() == screen),
                "the action's answer must not replace the screen");
        require(
                screen.field().getValue().equals("RIGGS"),
                "the text field keeps its text, got '" + screen.field().getValue() + "'");
        context.setScreen(() -> null);
    }

    /** The player closed the page before the answer came: it stays closed, and the action bar says why (#2431). */
    private static void anAnswerNeverOpensAPage(ClientGameTestContext context, Scene scene) {
        int pings = TerminalTestTypes.pings();
        context.runOnClient(client -> client.gui.hud.setOverlayMessage(Component.empty(), false));
        // The pump sells whole litres only, so this is refused by its handler.
        context.runOnClient(client -> ClientPlayNetworking.send(
                new TerminalActionPayload(scene.pump(), Optional.empty(), FuelPump.BUY, new CompoundTag())));
        awaitBar(context, "message.deepcharter.fuel.bad_amount");
        // One that works, answered as late: the same.
        context.runOnClient(client -> ClientPlayNetworking.send(
                new TerminalActionPayload(scene.open(), Optional.empty(), TerminalTestTypes.PING, new CompoundTag())));
        ClientWait.until(context, "the ping run", () -> TerminalTestTypes.pings() > pings, () -> "no ping");
        context.waitTicks(REFUSAL_TICKS);
        require(
                context.computeOnClient(client -> client.gui.screen() == null),
                "the answer to a press must not open the page it came from again");
    }

    /** The terminal is gone at the press: its page closes, and the action bar, now in view, says why (#2431). */
    private static void aRefusalThatEndsThePageClosesIt(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Scene scene) {
        request(context, scene.pump());
        ClientWait.screen(context, FuelPumpScreen.class);
        singleplayer
                .getServer()
                .runOnServer(server -> server.overworld().setBlock(scene.pump(), Blocks.AIR.defaultBlockState(), 3));
        context.runOnClient(client -> ClientPlayNetworking.send(
                new TerminalActionPayload(scene.pump(), Optional.empty(), FuelPump.FILL, new CompoundTag())));
        ClientWait.until(context, "the page closed", client -> client.gui.screen() == null);
        awaitBar(context, TerminalRefusal.NO_SUCH_TERMINAL.translationKey());
    }

    private static void awaitBar(ClientGameTestContext context, String key) {
        ClientWait.until(
                context,
                "the action bar saying " + key,
                client -> Component.translatable(key).getString().equals(bar(client)),
                client -> "the bar says '" + bar(client) + "'");
    }

    private static String bar(Minecraft client) {
        Component line = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
        return line == null ? "" : line.getString();
    }

    /** A screen with a text field, standing in for a feature's own online screen. */
    private static final class InPlaceScreen extends TerminalViewScreen {
        private @Nullable CrtTextField field;
        private int updates;
        private final Typewriter typewriter = typewriter(Component.literal("IN PLACE"), (index, letter) -> {});

        private InPlaceScreen(TerminalView view) {
            super(Component.literal("IN PLACE"), view, 24);
        }

        @Override
        public Typewriter typewriter() {
            return typewriter;
        }

        @Override
        protected void layout() {
            String typed = field == null ? "" : field.getValue();
            field = addRenderableWidget(new CrtTextField(font, 30, 30, width - 60, 14, Component.literal("NAME")));
            field.setValue(typed);
        }

        @Override
        protected void update(TerminalView newer) {
            super.update(newer);
            updates++;
        }

        CrtTextField field() {
            return Objects.requireNonNull(field, "<built by layout() in init()>");
        }

        int updates() {
            return updates;
        }
    }
}
