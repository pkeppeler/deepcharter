package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.XrayMapScene.dig;
import static io.github.pkeppeler.deepcharter.test.support.XrayMapScene.drawn;
import static io.github.pkeppeler.deepcharter.test.support.XrayMapScene.hover;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredXrayProbe;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayFaults;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayModel;
import io.github.pkeppeler.deepcharter.client.theme.XrayLook;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import io.github.pkeppeler.deepcharter.test.support.XrayMapScene;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

/**
 * Client GameTest for the explored mine in 3D (#2292) while the world goes on, after another world: what is dug after
 * another screen lay over it, the resource packs read again, a mate's ground taken away, another level, and at last the
 * connection lost.
 */
public class XrayKeepsUpClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        AtomicBoolean laterHandler = new AtomicBoolean();
        context.runOnClient(client -> ExploredXrayProbe.leaveOver());
        TestSingleplayerContext singleplayer = context.worldBuilder().create();
        try {
            XrayMapScene scene = XrayMapScene.set(context, singleplayer);
            XrayMapScene.fitXray(context, singleplayer);
            ExploredViewScreen map =
                    XrayMapScene.openMap(context, scene.ground().below(20));
            XrayMapScene.show(context, map);
            whatIsDugAfterAnotherScreen(context, singleplayer, map, scene.own().below(20));
            theResourcePacksReadAgain(context, map);
            aMatesGroundTakenAway(context, singleplayer, map, scene);
            anotherLevel(context, singleplayer, map, scene.own().below(30));
            ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> laterHandler.set(true));
            theConnectionLost(context, singleplayer, map);
        } finally {
            context.runOnClient(client -> ExploredXrayProbe.forgetHowItWasLeft());
            // The kick has closed the world already, and the context refuses to do it again.
            if (context.computeOnClient(client -> client.level != null)) {
                singleplayer.close();
            } else {
                context.setScreen(TitleScreen::new);
            }
        }
        require(laterHandler.get(), "a handler after the map's did not run");
    }

    private static void whatIsDugAfterAnotherScreen(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ExploredViewScreen map,
            BlockPos later) {
        context.runOnClient(client -> client.gui.setScreen(new TitleScreen()));
        context.waitTicks(2);
        context.runOnClient(client -> client.gui.setScreen(map));
        drawn(context, map);
        arrives(context, singleplayer, map, later);
    }

    private static void arrives(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ExploredViewScreen map,
            BlockPos middle) {
        require(!hover(context, map, middle).startsWith("Open"), "nothing is dug at " + middle + " yet");
        dig(singleplayer, middle.offset(-8, -1, -1), middle.offset(8, 1, 1));
        ClientWait.until(
                context,
                "what was dug at " + middle,
                client -> map.hover(
                                map.onScreen(middle).left() + 0.5,
                                map.onScreen(middle).top() + 0.5)
                        .filter(line -> line.getString().startsWith("Open"))
                        .isPresent());
        drawn(context, map);
    }

    private static void theResourcePacksReadAgain(ClientGameTestContext context, ExploredViewScreen map) {
        XrayLook before = context.computeOnClient(client -> XrayLook.current());
        CompletableFuture<Void> reload = context.computeOnClient(client -> client.reloadResourcePacks());
        ClientWait.until(
                context, "the resource reload done", client -> reload.isDone() && client.gui.overlay() == null);
        drawn(context, map);
        XrayLook after = context.computeOnClient(client -> XrayLook.current());
        XrayModel model = context.computeOnClient(client -> ExploredXrayProbe.model(map));
        require(after != before && model.look() == after, "the mine should be drawn as the packs have it now");
        require(!model.isRefused(), "the shaders should be there after a reload");
    }

    private static void aMatesGroundTakenAway(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ExploredViewScreen map,
            XrayMapScene scene) {
        BlockPos crews = scene.crews().west(8);
        require(hover(context, map, crews).contains("crew's"), "the mate's tunnel shows at first");
        int before = context.computeOnClient(client -> ExploredXrayProbe.triangles(map));
        singleplayer.getServer().runOnServer(server -> {
            if (Charters.remove(
                            server,
                            WreckMarkerScene.player(server).getUUID(),
                            scene.mate().player().getUUID())
                    .isPresent()) {
                throw new AssertionError("the Director should remove the mate");
            }
        });
        ClientWait.until(
                context,
                "the mate's tunnel gone",
                client -> map.hover(
                                map.onScreen(crews).left() + 0.5,
                                map.onScreen(crews).top() + 0.5)
                        .isEmpty());
        drawn(context, map);
        int after = context.computeOnClient(client -> ExploredXrayProbe.triangles(map));
        require(after < before, "it should be drawn no more: " + before + " triangles, then " + after);
        require(hover(context, map, scene.own()).startsWith("Open"), "the player's own is as it was");
    }

    private static void anotherLevel(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ExploredViewScreen map,
            BlockPos later) {
        context.runOnClient(client -> ExploredXrayProbe.showLevel(Level.NETHER));
        context.waitTicks(3);
        XrayModel model = context.computeOnClient(client -> ExploredXrayProbe.model(map));
        require(XrayFaults.buffers(model) == 0, "the other level's mine should be let go");
        arrives(context, singleplayer, map, later);
    }

    private static void theConnectionLost(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, ExploredViewScreen map) {
        XrayModel model = context.computeOnClient(client -> ExploredXrayProbe.model(map));
        require(XrayFaults.buffers(model) > 0, "the mine should be drawn before");
        singleplayer
                .getServer()
                .runOnServer(server ->
                        WreckMarkerScene.player(server).connection.disconnect(Component.literal("kicked by the test")));
        ClientWait.until(context, "the connection lost", client -> client.level == null);
        context.waitTicks(3);
        require(XrayFaults.buffers(model) == 0, "the buffers should go with the connection");
        List<String> held = context.computeOnClient(client -> XrayFaults.held());
        require(held.isEmpty(), "the drawing still holds " + held);
    }
}
