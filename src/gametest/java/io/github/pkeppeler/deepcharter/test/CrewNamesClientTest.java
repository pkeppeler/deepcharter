package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for the names over a pod's riders (#713), read from the state that the game's renderer draws by: from
 * a seat the player sees no name over who shares their pod and still the one over another pod's rider; from the chase
 * camera, and on foot, both.
 */
public class CrewNamesClientTest implements FabricClientGameTest {
    private static final String MATE = "MockMate";
    private static final String STRANGER = "MockStranger";

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<MockPlayer> mocks = new ArrayList<>();
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity own = pod(player, new Vec3(3, 0, 0));
                PodEntity other = pod(player, new Vec3(3, 0, 8));
                mocks.add(board(server, MATE, own));
                mocks.add(board(server, STRANGER, other));
                require(player.startRiding(own), "the player could not board");
            });
            ClientWait.until(
                    context,
                    "the player beside the mate, and the stranger aboard",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && pod.getPassengers().size() == 2
                            && find(client, STRANGER).isPassenger());
            context.runOnClient(client -> {
                expectNames(client, "from the seat", false, true);
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            });
            context.waitTick();
            context.runOnClient(client -> {
                expectNames(client, "from the chase camera", true, true);
                client.options.setCameraType(CameraType.FIRST_PERSON);
            });
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().stopRiding());
            ClientWait.until(
                    context,
                    "the player on foot",
                    client -> ClientSession.player(client).getVehicle() == null);
            context.runOnClient(client -> expectNames(client, "on foot", true, true));
            singleplayer.getServer().runOnServer(server -> mocks.forEach(MockPlayer::leave));
        } finally {
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        }
    }

    private static PodEntity pod(ServerPlayer player, Vec3 away) {
        PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, player.level());
        pod.setPos(player.position().add(away));
        player.level().addFreshEntity(pod); // arrived-ok: the player stands on the pad, whose chunks are forced
        return pod;
    }

    private static MockPlayer board(MinecraftServer server, String name, PodEntity pod) {
        MockPlayer mock = MockPlayers.join(server, name, (ServerLevel) pod.level(), pod.position());
        require(mock.player().startRiding(pod), name + " could not board");
        return mock;
    }

    private static Player find(Minecraft client, String name) {
        return ClientLight.clientLevel(client).players().stream()
                .filter(player -> player.getScoreboardName().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError(name + " is not on the client"));
    }

    private static void expectNames(Minecraft client, String where, boolean mate, boolean stranger) {
        require(named(client, MATE) == mate, where + " the mate's name shows: " + !mate);
        require(named(client, STRANGER) == stranger, where + " the stranger's name shows: " + !stranger);
    }

    private static boolean named(Minecraft client, String name) {
        EntityRenderState state = client.getEntityRenderDispatcher().extractEntity(find(client, name), 1f);
        return state.nameTag != null;
    }
}
