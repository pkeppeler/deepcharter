package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest for the crust warning on the pod HUD (#378): a pod 7 slabs above the crust with a hull the crust would end shows the warning with
 * the slabs, the hull and the price. A breach brace with no ore says so; with ore it burns one ore into 12 hull, the hull outlasts the crust and the lines go.
 */
public class PodBraceClientTest implements FabricClientGameTest {
    private static final int FEET_Y = TestLayers.worldY(1, 10);
    private static final float HULL = 20f;
    private static final int ORE = 3;
    /** Far enough from the pod that the client drops it. */
    private static final int FAR = 2000;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        TestWorldSave save;
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            save = singleplayer.getWorldSave();
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                // An open room: the pod settles on its floor, where the brace can work (it waits for a pod at rest).
                RoomCarver.carve(one, -3, 3, FEET_Y - 1, FEET_Y + 6, -3, 3, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, 3);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, 0, FEET_Y, 0, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(0, FEET_Y, 0);
                pod.setHull(HULL);
                one.addFreshEntity(pod);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the pod in layer 1",
                    client -> client.player != null
                            && client.player.getVehicle() instanceof PodEntity pod
                            && TestLayers.clientIsIn(client, 1)
                            && Math.round(pod.hull()) == Math.round(HULL));
            List<Component> lines = crustLines(context);
            if (lines.size() != 1) {
                throw new AssertionError("A hull of " + HULL
                        + " 7 slabs above the crust shows the crust warning and no brace line: " + lines);
            }
            TranslatableContents contents =
                    (TranslatableContents) lines.getFirst().getContents();
            if (!contents.getKey().equals("hud.deepcharter.pod.crust_ahead")
                    || !Arrays.equals(contents.getArgs(), new Object[] {7, 20, 24})) {
                throw new AssertionError("The warning reads CRUST 7 DOWN, hull 20, price 24: " + contents.getKey() + " "
                        + Arrays.toString(contents.getArgs()));
            }

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                ScannerPods.fit(server, player, TestEntities.vehicle(player, PodEntity.class), ComponentTrack.BRACE, 1);
            });
            ClientWait.until(
                    context,
                    "the brace with no ore to burn",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && PodStatusHud.crustLines(pod, true).lines().stream()
                                    .map(PodBraceClientTest::key)
                                    .toList()
                                    .equals(List.of(
                                            "hud.deepcharter.pod.crust_ahead", "hud.deepcharter.pod.brace_dry")));

            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod =
                        TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
                for (int i = 0; i < ORE; i++) {
                    pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
                }
            });
            // One ore of 12 hull takes 20 to 32, over the crust's 24 and the reserve of 4: the brace burns one
            // and stops.
            ClientWait.until(
                    context,
                    "the brace burning one ore",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && Math.round(pod.hull()) == 32
                            && pod.cargoUsed() == ORE - 1);
            ClientWait.until(
                    context,
                    "no warning and no brace line once the hull outlasts the crust",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && PodStatusHud.crustLines(pod, true).lines().isEmpty());

            singleplayer
                    .getServer()
                    .runOnServer(server -> TestEntities.vehicle(
                                    server.getPlayerList().getPlayers().getFirst(), PodEntity.class)
                            .setHull(100f));
            ClientWait.until(
                    context,
                    "no warning for a full hull",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && PodStatusHud.crustLines(pod, true).lines().isEmpty());

            // A bay of dear ore only, which the client can know of from the pod's synced state alone.
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod =
                        TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
                pod.setHull(HULL);
                pod.cargo().takeAll(pod, HoldReason.DUMPED);
                pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
            });
            awaitDear(context, "the brace with dear ore only");
        }

        try (TestSingleplayerContext reopened = save.open()) {
            awaitDear(context, "the brace with dear ore only after a login");

            // Away, until the client drops the pod, and back beside it: the pod comes back into view, then is boarded.
            UUID podId = reopened.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
                player.stopRiding();
                player.setGameMode(GameType.CREATIVE);
                player.teleportTo(FAR, FEET_Y, FAR);
                return pod.getUUID();
            });
            ClientWait.arrived(context, reopened.getServer());
            ClientWait.until(context, "the pod out of the client's view", client -> clientPod(client, podId) == null);
            reopened.getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().teleportTo(0, FEET_Y, 0));
            ClientWait.arrived(context, reopened.getServer());
            // This case and the login one cover the sync to a client that newly tracks the pod, so it is read at once.
            ClientWait.until(context, "the pod back in view", client -> clientPod(client, podId) != null);
            context.runOnClient(client -> {
                PodEntity pod = Objects.requireNonNull(clientPod(client, podId), "the pod the client just had");
                if (!dear(pod)) {
                    throw new AssertionError("a pod back in view says its bay holds only dear ore: "
                            + PodStatusHud.crustLines(pod, true).lines());
                }
            });

            reopened.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.require(player.level(), podId, PodEntity.class);
                player.setGameMode(GameType.SURVIVAL);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not board the pod again");
                }
            });
            awaitDear(context, "the brace with dear ore only after boarding");
        }
    }

    private static void awaitDear(ClientGameTestContext context, String what) {
        ClientWait.until(
                context,
                what,
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod && dear(pod));
    }

    private static @Nullable PodEntity clientPod(Minecraft client, UUID id) {
        for (Entity entity :
                Objects.requireNonNull(client.level, "the client has no level").entitiesForRendering()) {
            if (entity instanceof PodEntity pod && pod.getUUID().equals(id)) {
                return pod;
            }
        }
        return null;
    }

    private static boolean dear(PodEntity pod) {
        return PodStatusHud.crustLines(pod, true).lines().stream()
                .map(PodBraceClientTest::key)
                .toList()
                .contains("hud.deepcharter.pod.brace_dear");
    }

    private static String key(Component line) {
        return line.getContents() instanceof TranslatableContents contents ? contents.getKey() : line.getString();
    }

    private static List<Component> crustLines(ClientGameTestContext context) {
        return context.computeOnClient(client -> PodStatusHud.crustLines(
                        TestEntities.vehicle(ClientSession.player(client), PodEntity.class), true)
                .lines());
    }
}
