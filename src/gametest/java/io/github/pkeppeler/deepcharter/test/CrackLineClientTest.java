package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.LiningStrain;
import io.github.pkeppeler.deepcharter.pod.LiningStrainTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFitter;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OddPods;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for #715: what the readout says of a cracked brick to each who reads it, beside a real one in layer
 * 5. The pilot reads the key, a pod without power says nothing, the operator alone aboard is told to mend it on foot,
 * and with a pilot again, to tell the pilot. In the fitter's seat (#713) they read their own key, and under a watch
 * that the brick is seen to.
 */
public class CrackLineClientTest implements FabricClientGameTest {
    private static final int LAYER = 5;
    private static final int X = 4500;
    private static final int Z = 5000;
    private static final int FLOOR_Y = TestLayers.worldY(LAYER, 60);
    private static final int RADIUS = 7;
    private static final LiningStrainTuning TUNING = LiningStrainTuning.DEFAULT;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        MockPlayer[] mate = {null};
        PodEntity[] made = {null};
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel level = TestLayers.level(server, LAYER);
                BlockPos feet = new BlockPos(X, FLOOR_Y, Z);
                RoomCarver.carve(
                        level,
                        feet.offset(-RADIUS, -3, -RADIUS),
                        feet.offset(RADIUS, 8, RADIUS),
                        Blocks.STONE.defaultBlockState());
                RoomCarver.carve(
                        level,
                        feet.offset(-RADIUS + 1, 0, -RADIUS + 1),
                        feet.offset(RADIUS - 1, 7, RADIUS - 1),
                        Blocks.AIR.defaultBlockState());
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.setPermanentlyInvulnerable(true);
                player.teleportTo(level, X, FLOOR_Y, Z, Set.of(), 0f, 0f, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), LAYER, X, Z, RADIUS);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel level = TestLayers.level(server, LAYER);
                PodEntity pod = TestEntities.create(OddPods.CREWED_TYPE, level);
                pod.setPos(X, FLOOR_Y, Z);
                level.addFreshEntity(pod);
                wall(level, PodFootprint.of(pod));
                made[0] = pod;
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), LAYER, X, Z, RADIUS);
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = Objects.requireNonNull(made[0]);
                PodFuel.fillTank(pod);
                PodLining.modify(pod, state -> LiningStocks.state(0, 12, 0, false, false));
                pod.setAttached(
                        LiningStrain.STATE,
                        Versioned.of(new LiningStrain.State(
                                1 - (double) TUNING.lookTicks() / TUNING.limitTicks(LAYER, 0), Optional.empty())));
                require(server.getPlayerList().getPlayers().getFirst().startRiding(pod), "the pilot should board");
            });
            ClientWait.until(
                    context,
                    "the pilot in the Badger",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
            reads(context, "a pilot with brick", (pod, player) -> pod.getControllingPassenger() == player, "");

            onPod(singleplayer, pod -> pod.setFuel(0f));
            ClientWait.until(context, "a pod without power", client -> !PodEvents.isPowered(pod(client)));
            context.runOnClient(client -> {
                require(LiningStrain.sign(pod(client)).isPresent(), "the crack should still be at work");
                require(said(client).isEmpty(), "without power the readout says " + said(client));
            });

            onPod(singleplayer, pod -> {
                PodFuel.fillTank(pod);
                PodSeats.Swap swap =
                        PodSeats.swap(pod, (ServerPlayer) pod.getPassengers().getFirst(), PodSeat.OPERATOR);
                require(swap == PodSeats.Swap.TO_LAUNCHER, "the pilot should take the operator's seat, not " + swap);
            });
            reads(
                    context,
                    "the operator alone aboard",
                    (pod, player) -> PodSeat.isOperator(pod, player)
                            && pod.getPassengers().size() == 1,
                    "_alone");

            onPod(singleplayer, pod -> {
                ServerLevel level = (ServerLevel) pod.level();
                mate[0] = MockPlayers.join(level.getServer(), "MockPilot", level, pod.position());
                mate[0].player().setPermanentlyInvulnerable(true);
                require(mate[0].player().startRiding(pod), "the second pilot should board");
            });
            reads(
                    context,
                    "the operator with a pilot aboard",
                    (pod, player) -> PodSeat.isOperator(pod, player) && pod.getControllingPassenger() != null,
                    "_seen");

            onPod(singleplayer, pod -> {
                ServerPlayer player = ((ServerLevel) pod.level())
                        .getServer()
                        .getPlayerList()
                        .getPlayers()
                        .getFirst();
                PodSeats.swap(pod, player, PodSeat.FITTER);
                require(PodSeat.isFitter(pod, player), "the operator should take the fitter's seat");
            });
            reads(context, "the fitter with a pilot aboard", PodSeat::isFitter, "");
            context.runOnClient(client -> {
                // A real watch would mend the brick in under half a second, so this one is the client's alone.
                pod(client)
                        .setAttached(
                                PodFitter.STATE,
                                Versioned.of(new PodFitter.State(
                                        Optional.of(ClientSession.player(client).getUUID()),
                                        0,
                                        false,
                                        false,
                                        0,
                                        false,
                                        0)));
                List<String> said = said(client);
                require(
                        said.equals(List.of("lining_cracks_watch")) || said.equals(List.of("lining_weeps_watch")),
                        "under a watch the readout says " + said);
            });
            singleplayer.getServer().runOnServer(server -> mate[0].leave());
        }
    }

    /** Slag brick along the pod's east side, with lava behind it. */
    private static void wall(ServerLevel level, PodFootprint foot) {
        int x = foot.lowX() + foot.width();
        for (int y = foot.feetY(); y < foot.feetY() + foot.height(); y++) {
            for (int z = foot.lowZ() - 1; z <= foot.lowZ() + foot.width(); z++) {
                level.setBlock(new BlockPos(x, y, z), SlagBrick.BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        BlockPos lava = new BlockPos(x + 1, foot.feetY() + 1, foot.lowZ());
        RoomCarver.carve(
                level, lava.offset(0, -1, -2), lava.offset(1, 2, foot.width() + 1), Blocks.STONE.defaultBlockState());
        level.setBlock(lava, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    /** Once the crack is open and the client {@code sits} so, its one line ends in {@code ending}. */
    private static void reads(
            ClientGameTestContext context, String who, BiPredicate<PodEntity, LocalPlayer> sits, String ending) {
        ClientWait.until(
                context,
                "an open crack beside " + who,
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        && sits.test(pod, ClientSession.player(client))
                        && LiningStrain.sign(pod)
                                .filter(sign -> sign.phase() != LiningStrain.Phase.HAIRLINE)
                                .isPresent());
        context.runOnClient(client -> {
            List<String> said = said(client);
            require(
                    said.equals(List.of("lining_cracks" + ending)) || said.equals(List.of("lining_weeps" + ending)),
                    who + " reads " + said + ", not the line that ends in '" + ending + "'");
        });
    }

    /** The lines of the crack in the readout, by their keys. */
    private static List<String> said(Minecraft client) {
        return PodStatusHud.readout(ClientSession.player(client), pod(client)).stream()
                .map(line -> line.text().getContents())
                .filter(TranslatableContents.class::isInstance)
                .map(text -> ((TranslatableContents) text).getKey().replace("hud.deepcharter.pod.", ""))
                .filter(key -> key.startsWith("lining_cracks") || key.startsWith("lining_weeps"))
                .toList();
    }

    private static PodEntity pod(Minecraft client) {
        return TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
    }

    /** Runs {@code change} on the server's pod, with its hull whole again: the spits go on all the while. */
    private static void onPod(TestSingleplayerContext singleplayer, Consumer<PodEntity> change) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            pod.setHull(pod.maxHull());
            change.accept(pod);
        });
    }
}
