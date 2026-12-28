package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabLid;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.PodReadout;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for the readout of a shut bore (#931): a pilot under crust reads how far up it is, how many rows, and
 * what to press; after a few lids only the first of these; and nothing once it is gone. Every form fits the narrowest
 * GUI.
 */
public class ScabLidClientTest implements FabricClientGameTest {
    private static final String KEY = "hud.deepcharter.pod.scab_";
    private static final int CLEAR = 60;
    /** Blocks over the pod's feet to the crust. */
    private static final int UP = 9;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(ScabLidClientTest::board);
            ClientWait.until(
                    context,
                    "the pilot in the pod, on the client",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
            require(context.computeOnClient(ScabLidClientTest::keys).isEmpty(), "an open sky shuts nothing");

            singleplayer.getServer().runOnServer(server -> lid(server, true));
            awaitKeys(context, List.of("scab_shut_hot", "scab_fix_up"));
            PodReadout.expectClear(context);
            context.takeScreenshot("scab-lid-first");

            singleplayer
                    .getServer()
                    .runOnServer(server -> Stream.of(1, 2, 3, 4)
                            .forEach(lid -> ReadMarks.mark(
                                    pilot(server),
                                    Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/scab_lid_" + lid))));
            awaitKeys(context, List.of("scab_shut_hot"));

            singleplayer.getServer().runOnServer(server -> lid(server, false));
            awaitKeys(context, List.of());
            everyFormFits(context);
        }
    }

    private static void awaitKeys(ClientGameTestContext context, List<String> keys) {
        ClientWait.until(
                context,
                "the readout with " + keys,
                client -> keys(client).equals(keys),
                client -> "it has " + keys(client) + ", the pod at "
                        + TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                                .position() + ", crust over it "
                        + ScabLid.over(TestEntities.vehicle(ClientSession.player(client), PodEntity.class)));
    }

    private static List<String> keys(Minecraft client) {
        PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
        return PodReadout.texts(client, pod).stream()
                .map(line -> line.getContents() instanceof TranslatableContents contents ? contents.getKey() : "")
                .filter(key -> key.startsWith(KEY))
                .map(key -> key.substring("hud.deepcharter.pod.".length()))
                .toList();
    }

    private static void everyFormFits(ClientGameTestContext context) {
        context.getInput().resizeWindow(640, 480);
        try {
            context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
            List<String> over = context.computeOnClient(client -> {
                int room = client.getWindow().getGuiScaledWidth()
                        - HudLook.current().podStatusMargin();
                int far = ScabTuning.DEFAULT.place().boreBlocks();
                int rows = ScabTuning.DEFAULT.draw().rows();
                return Stream.of(
                                new ScabLid(Direction.UP, far, rows, true),
                                new ScabLid(Direction.UP, far, rows, false),
                                new ScabLid(Direction.EAST, far, rows, true))
                        .flatMap(lid -> PodStatusHud.lidLines(lid, true).stream())
                        .filter(line -> client.font.width(line) > room)
                        .map(line -> line.getString())
                        .toList();
            });
            require(over.isEmpty(), "every line of a lid fits the 320 wide GUI: " + over);
        } finally {
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(2); // tick-wait: the GUI takes the window's size on the next frame
        }
    }

    private static ServerPlayer pilot(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static void board(MinecraftServer server) {
        ServerPlayer player = pilot(server);
        PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
        // Over the colony's roofs and the stalks, which would end the look up.
        pod.setNoGravity(true);
        pod.setPos(player.position().add(0, CLEAR, 0));
        player.level().addFreshEntity(pod);
        require(player.startRiding(pod), "the player boards");
    }

    /** Lays a plate of crust two rows thick over the pod, or takes it away. */
    private static void lid(MinecraftServer server, boolean there) {
        BlockPos middle = TestEntities.vehicle(pilot(server), PodEntity.class)
                .blockPosition()
                .above(UP);
        for (BlockPos cell : BlockPos.betweenClosed(middle.offset(-3, 0, -3), middle.offset(3, 1, 3))) {
            pilot(server).level().setBlockAndUpdate(cell, (there ? ScabCrust.BLOCK : Blocks.AIR).defaultBlockState());
        }
    }
}
