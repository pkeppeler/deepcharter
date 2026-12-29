package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.pod.Chassis;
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
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for the names over a pod's riders (#713), read from the state that the game's renderer draws by: from
 * a seat the player sees no name over who shares their pod and still the one over another pod's rider; from the chase
 * camera, and on foot, both. In a shaft of the pod's own width the chase view of a Crawler's front row stands at the
 * eyes, not against the hull's back, and there the crew's names are gone too.
 */
public class CrewNamesClientTest implements FabricClientGameTest {
    private static final String MATE = "MockMate";
    private static final String STRANGER = "MockStranger";
    /** Blocks from which a name shows, with some to spare. */
    private static final double NEAR = 32;
    /** Where the player's pod stands from the player. */
    private static final BlockPos ASIDE = new BlockPos(4, 0, 0);
    /** Rows of shaft over the pod's feet. */
    private static final int WALL_ROWS = 6;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<MockPlayer> mocks = new ArrayList<>();
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity own = pod(player, PodRegistry.typeOf(Chassis.CRAWLER), ASIDE);
                PodEntity other = pod(player, PodRegistry.PROSPECTOR, ASIDE.offset(0, 0, 8));
                mocks.add(board(server, MATE, own));
                mocks.add(board(server, STRANGER, other));
                require(player.startRiding(own), "the player could not board");
            });
            ClientWait.until(
                    context,
                    "the player beside the mate, and the stranger aboard",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && pod.getPassengers().size() == 2
                            && find(client, STRANGER).isPassenger()
                            // The camera follows a frame later; a name is drawn from near alone.
                            && drawn(client, STRANGER).distanceToCameraSq < NEAR * NEAR);
            context.runOnClient(client -> {
                expectNames(client, "from the seat", false, true);
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            });
            context.waitTick();
            context.runOnClient(client -> {
                expectNames(client, "from the chase camera", true, true);
            });
            singleplayer.getServer().runOnServer(CrewNamesClientTest::wallIn);
            ClientWait.until(
                    context,
                    "the chase view at the eyes in the pod's own shaft",
                    client -> !client.gameRenderer.mainCamera().isDetached());
            context.runOnClient(client -> {
                require(!named(client, MATE), "from the eyes in a shaft the mate's name shows");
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

    /** Stands stone round the player's pod as a shaft of its own bore does. */
    private static void wallIn(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        Entity pod = TestEntities.vehicle(player);
        BlockPos middle = BlockPos.containing(pod.position());
        int half = Mth.ceil(pod.getBbWidth()) / 2;
        for (BlockPos at :
                BlockPos.betweenClosed(middle.offset(-half - 1, 0, -half - 1), middle.offset(half, WALL_ROWS, half))) {
            boolean inside = at.getX() >= middle.getX() - half
                    && at.getX() < middle.getX() + half
                    && at.getZ() >= middle.getZ() - half
                    && at.getZ() < middle.getZ() + half;
            if (!inside) {
                player.level().setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
            }
        }
    }

    /** A pod {@code away} from the player's block, on a corner of four blocks, as the drill centres one 4 wide. */
    private static PodEntity pod(ServerPlayer player, EntityType<PodEntity> type, BlockPos away) {
        PodEntity pod = TestEntities.create(type, player.level());
        pod.setPos(Vec3.atLowerCornerOf(player.blockPosition().offset(away)));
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
        return drawn(client, name).nameTag != null;
    }

    private static EntityRenderState drawn(Minecraft client, String name) {
        return client.getEntityRenderDispatcher().extractEntity(find(client, name), 1f);
    }
}
