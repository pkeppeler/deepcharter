package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.sound.AirDuck;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListener;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.LairData;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientTestWatchdog;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The Great Listener (#929) in a campaign world, from a crew's arrival to a restart: its lair is chosen and laid with
 * nobody asking, a hand on the Nervium wakes it, a click of the mouse sets a charge on a node, and a server that stops
 * while that burns counts it and has it awake again when it starts.
 */
public class GreatListenerClientTest implements FabricClientGameTest {
    private static final Duration LIMIT = Duration.ofMinutes(4);
    private static final int LAYER = 5;
    /** Chunks from the origin at which the crew arrives: nobody has been there. */
    private static final int FAR = 120;
    /** Clearings that the crew tries before the test gives up: two in three make a lair. */
    private static final int TRIES = 6;

    private static final int LOOKS = 400;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        ClientTestWatchdog.shared().arm(getClass().getSimpleName(), LIMIT);
        TestWorldSave save;
        CharterId charter;
        try (TestSingleplayerContext world = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(settings -> settings.setSeed("deepcharter-great-listener"))
                .create()) {
            TestServerContext server = world.getServer();
            ClientWait.until(context, "the player in the world", client -> client.player != null);
            charter = server.computeOnServer(running -> {
                ServerPlayer player = player(running);
                player.setGameMode(GameType.SURVIVAL);
                player.setPermanentlyInvulnerable(true);
                Charters.found(running, player.getUUID(), "Great Listener Test");
                return Charters.readableCharterOf(running, player.getUUID())
                        .orElseThrow()
                        .id();
            });
            LairData.Lair lair = aCrewArrivesAndTheLairIsLaid(context, server);
            aHandOnTheNerviumWakesIt(context, server, lair);
            aClickSetsACharge(context, server, lair);
            server.runOnServer(running -> {
                // As one who left in a pod on low ground, before the floor was laid through where it stands.
                PodEntity pod = TestEntities.create(PodRegistry.POD, running.overworld());
                pod.setPos(Vec3.atBottomCenterOf(lair.middle().pos().offset(3, -1, 3)));
                running.overworld().addFreshEntity(pod);
                ClientChecks.require(player(running).startRiding(pod), "the player should sit down in the pod");
            });
            save = world.getWorldSave();
        }
        try (TestSingleplayerContext world = save.open()) {
            ClientWait.until(context, "the player in the reopened world", client -> client.player != null);
            world.getServer().runOnServer(running -> {
                LairData.Lair lair = LairData.lair(running).orElseThrow();
                ServerLevel level = running.overworld();
                PodEntity pod = TestEntities.vehicle(player(running), PodEntity.class);
                ClientChecks.require(
                        pod.getY() >= lair.middle().pos().getY(),
                        "who left in a pod in the floor should come back over it, not at " + pod.position());
                float driven = GreatListenerData.of(running, charter).driven();
                ClientChecks.require(
                        driven == 0.25f, "the charge that burned as the server stopped is a blow, not " + driven);
                ClientChecks.require(!GreatListener.rouse(level, lair), "it should be awake in the reopened world");
                ClientChecks.require(
                        level.getBlockState(lair.nervium()).is(LayerBlocks.NERVIUM_NODE), "its lair is as it was");
            });
        }
    }

    private static LairData.Lair aCrewArrivesAndTheLairIsLaid(ClientGameTestContext context, TestServerContext server) {
        List<BlockPos> places = server.computeOnServer(GreatListenerClientTest::overClearings);
        for (BlockPos place : places) {
            server.runOnServer(running -> to(running, Vec3.atCenterOf(place), 0, 0));
            ClientWait.arrived(context, server);
            for (int look = 0; look < LOOKS; look += 20) {
                context.waitTicks(20);
                if (server.computeOnServer(running -> LairData.lair(running).isPresent())) {
                    return server.computeOnServer(
                            running -> LairData.lair(running).orElseThrow());
                }
            }
        }
        throw new AssertionError("no lair was laid by any of " + places);
    }

    /** In the rock over the middle of the first few clearings of the Halls far from the colony. */
    private static List<BlockPos> overClearings(MinecraftServer server) {
        ServerLevel level = server.overworld();
        Zones.Span halls = Zones.span(TestLayers.band(level, LAYER), 1);
        return ChunkPos.rangeClosed(new ChunkPos(FAR, FAR), new ChunkPos(FAR + 24, FAR + 24))
                .filter(chunk -> CrystalSpireFeature.clearing(level.getSeed(), chunk)
                        && CrystalSpireFeature.clearing(level.getSeed(), new ChunkPos(chunk.x() + 1, chunk.z() + 1)))
                .sorted(Comparator.comparingInt(chunk -> chunk.x() + chunk.z()))
                .limit(TRIES)
                .map(chunk -> new BlockPos(chunk.getMinBlockX() + 16, halls.high() + 30, chunk.getMinBlockZ() + 16))
                .toList();
    }

    private static void aHandOnTheNerviumWakesIt(
            ClientGameTestContext context, TestServerContext server, LairData.Lair lair) {
        server.runOnServer(running -> {
            to(running, Vec3.atBottomCenterOf(lair.middle().pos()), 0, 0);
            ServerLevel level = running.overworld();
            BlockPos node = lair.nervium();
            level.getBlockState(node)
                    .useWithoutItem(
                            level,
                            player(running),
                            new BlockHitResult(Vec3.atCenterOf(node), Direction.UP, node, false));
            ClientChecks.require(!GreatListener.rouse(level, lair), "a hand on the Nervium should wake it");
            // It is heard all through the rest: legs stay down while it sounds.
            Vec3 decoy = Vec3.atBottomCenterOf(lair.middle().pos()).add(16, 0, 0);
            DrawSources.addDecoy(level, decoy, 40, level.getGameTime() + 12_000);
        });
        ClientWait.arrived(context, server);
        ClientWait.until(
                context,
                "its nodes are lit",
                () -> server.computeOnServer(running -> nodes(running, lair).size() >= 2),
                () -> server.computeOnServer(running -> "open: " + nodes(running, lair)));
    }

    /** With the mouse, as a player does it: the charge goes on the node, and leaves the hand. */
    private static void aClickSetsACharge(ClientGameTestContext context, TestServerContext server, LairData.Lair lair) {
        server.runOnServer(running -> {
            ServerPlayer player = player(running);
            Vec3 middle = Vec3.atBottomCenterOf(lair.middle().pos());
            // The one farthest from the decoy, which no leg strikes near.
            Vec3 node = nodes(running, lair).stream()
                    .min(Comparator.comparingDouble(at -> at.x))
                    .orElseThrow();
            Vec3 in = middle.subtract(node).multiply(1, 0, 1).normalize();
            Vec3 feet = new Vec3(node.x, node.y - 2.5, node.z).add(in.scale(2.5));
            Aim aim = Aim.from(feet.add(0, player.getEyeHeight(), 0), node);
            to(running, feet, aim.yaw(), aim.pitch());
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RepairRegistry.item(Consumable.DYNAMITE)));
        });
        ClientWait.arrived(context, server);
        ClientWait.until(
                context,
                "the charge in the client's hand",
                client -> client.player != null
                        && client.player.getMainHandItem().is(RepairRegistry.item(Consumable.DYNAMITE)));
        context.takeScreenshot("great-listener-node");
        airRunsOut(context, server);
        context.getInput().pressKey(options -> options.keyUse);
        ClientWait.until(
                context,
                "the charge is set, and the server stops while it burns",
                () -> server.computeOnServer(
                        running -> player(running).getMainHandItem().isEmpty()),
                () -> "still in the hand");
    }

    /** With little air left the fight's sounds start lower, and as loud as ever once there is more. */
    private static void airRunsOut(ClientGameTestContext context, TestServerContext server) {
        for (boolean low : List.of(true, false)) {
            server.runOnServer(running -> SuitScenes.setReserve(
                    player(running), low ? 1 : SuitTuning.DEFAULT.capacities().getFirst(), true));
            ClientWait.until(
                    context,
                    low ? "the fight is quieter for a suit that runs out" : "and as loud as ever for a full one",
                    client -> (AirDuck.share(DeepSound.CREATURE_GREAT_LISTENER_STRIKE
                                            .event()
                                            .location())
                                    < 1)
                            == low);
        }
    }

    private static List<Vec3> nodes(MinecraftServer server, LairData.Lair lair) {
        return GreatListener.openNodes(server.overworld(), lair);
    }

    private static void to(MinecraftServer server, Vec3 at, float yaw, float pitch) {
        player(server).teleportTo(server.overworld(), at.x, at.y, at.z, Set.of(), yaw, pitch, true);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
