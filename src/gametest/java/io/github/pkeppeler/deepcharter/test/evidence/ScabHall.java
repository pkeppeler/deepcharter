package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrustBlock;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.PodReadout;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * What the scenarios of the Scabs (#931) share: a hall of layer 6 with a pool of still lava, whole rock under it to
 * bore in, and a lit Hauler for the player to sit in.
 */
final class ScabHall {
    static final int LAYER = 6;
    static final int X = 1000;
    static final int Z = 1000;
    static final int FLOOR = CampaignBands.LAYER_6.maxY() - 100;
    static final int DEEP = 48;
    /** Client ticks for the action bar's last line to fade. */
    static final int LINE_TICKS = 70;

    private ScabHall() {}

    static void enter(MinecraftServer server) {
        // A test's world has no mobs and no difficulty.
        server.getGameRules().set(GameRules.SPAWN_MOBS, true, server);
        server.setDifficulty(Difficulty.NORMAL, true);
        ServerPlayer player = player(server);
        Charters.found(server, player.getUUID(), "Pell, Orrin and Dace");
        player.setGameMode(GameType.SURVIVAL);
        player.setPermanentlyInvulnerable(true);
        player.teleportTo(TestLayers.level(server, LAYER), X + 8, FLOOR, Z + 2, Set.of(), -90f, 10f, true);
    }

    /**
     * The hall with its pool, on whole rock, and lamps in its roof: the layer's own light shows little of a black
     * shell.
     */
    static void hall(MinecraftServer server) {
        ServerLevel level = TestLayers.level(server, LAYER);
        BlockPos shaft = shaft();
        RoomCarver.carve(
                level, shaft.offset(-12, -DEEP, -12), shaft.offset(24, 8, 20), LayerBlocks.SCORIA.defaultBlockState());
        RoomCarver.carve(level, shaft.offset(-1, 0, -2), shaft.offset(23, 6, 5), Blocks.AIR.defaultBlockState());
        RoomCarver.carve(level, shaft.offset(18, -1, 0), shaft.offset(21, -1, 3), Blocks.LAVA.defaultBlockState());
        for (int x = 2; x < 23; x += 5) {
            level.setBlockAndUpdate(shaft.offset(x, 7, 1), ColonyBlocks.COMPANY_LAMP.defaultBlockState());
        }
    }

    static BlockPos shaft() {
        return new BlockPos(X, FLOOR, Z);
    }

    static BlockState crust(boolean fresh) {
        return ScabCrust.BLOCK.defaultBlockState().setValue(ScabCrustBlock.FRESH, fresh);
    }

    static void fill(MinecraftServer server, BlockPos from, BlockPos to, BlockState state) {
        ServerLevel level = TestLayers.level(server, LAYER);
        for (BlockPos cell : BlockPos.betweenClosed(from, to)) {
            level.setBlockAndUpdate(cell, state);
        }
    }

    // seats-pod: the caller settles the light of what it has dug first
    static void board(ClientGameTestContext context, TestSingleplayerContext world, BlockPos from) {
        boardAs(context, world, List.of(), 0, from);
    }

    /** Puts the player in seat {@code seat} of a lit Hauler with its feet at {@code from}, counted from the shaft. */
    // seats-pod: the caller settles the light of what it has dug first
    static void boardAs(
            ClientGameTestContext context,
            TestSingleplayerContext world,
            List<MockPlayer> crew,
            int seat,
            BlockPos from) {
        world.getServer().runOnServer(server -> {
            BlockPos at = shaft().offset(from);
            player(server)
                    .teleportTo(
                            TestLayers.level(server, LAYER),
                            at.getX() + 2,
                            at.getY(),
                            at.getZ() + 2,
                            Set.of(),
                            -90f,
                            10f,
                            true);
        });
        ClientWait.arrived(context, world.getServer());
        int id = world.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            PodEntity pod = TestEntities.create(PodRegistry.HAULER, player.level());
            pod.setPos(player.position());
            pod.setYRot(-90f);
            player.level().addFreshEntity(pod);
            ScannerPods.fit(server, player, pod, ComponentTrack.DRILL, 5);
            ScannerPods.fit(server, player, pod, ComponentTrack.LIGHTS, 2);
            pod.setFuel(60f);
            List<ServerPlayer> order =
                    new ArrayList<>(crew.stream().map(MockPlayer::player).toList());
            order.add(Math.min(seat, order.size()), player);
            for (ServerPlayer rider : order) {
                if (!rider.startRiding(pod)) {
                    throw new AssertionError(rider.getScoreboardName() + " should board the pod");
                }
            }
            return pod.getId();
        });
        ClientWait.until(
                context,
                "the player aboard",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod && pod.getId() == id);
        ClientWait.until(context, "the world drawn", ClientWait::isWorldDrawn);
    }

    /** A lit Hauler with its feet at {@code from}, counted from the shaft, and {@code pilot} at its controls. */
    // seats-pod: the caller settles the light of what it has dug first
    static PodEntity driven(TestSingleplayerContext world, MockPlayer pilot, BlockPos from) {
        return world.getServer().computeOnServer(server -> {
            BlockPos at = shaft().offset(from);
            PodEntity pod = TestEntities.create(PodRegistry.HAULER, TestLayers.level(server, LAYER));
            pod.setPos(at.getX() + 2, at.getY(), at.getZ() + 2);
            pod.level().addFreshEntity(pod);
            ScannerPods.fit(server, player(server), pod, ComponentTrack.DRILL, 5);
            ScannerPods.fit(server, player(server), pod, ComponentTrack.LIGHTS, 2);
            pod.setFuel(60f);
            pilot.player().setGameMode(GameType.SURVIVAL);
            pilot.player().setPermanentlyInvulnerable(true);
            if (!pilot.player().startRiding(pod)) {
                throw new AssertionError("the pilot should board the pod");
            }
            return pod;
        });
    }

    /**
     * Stands the player on foot at {@code at}, counted from the shaft, on a block of rock {@code high} over the
     * floor.
     */
    static void stand(
            ClientGameTestContext context,
            TestSingleplayerContext world,
            BlockPos at,
            int high,
            float yaw,
            float pitch) {
        world.getServer().runOnServer(server -> {
            BlockPos foot = shaft().offset(at);
            if (high > 0) {
                fill(server, foot, foot.above(high - 1), LayerBlocks.SCORIA.defaultBlockState());
            }
            player(server)
                    .teleportTo(
                            TestLayers.level(server, LAYER),
                            foot.getX() + 0.5,
                            foot.getY() + high,
                            foot.getZ() + 0.5,
                            Set.of(),
                            yaw,
                            pitch,
                            true);
        });
        ClientWait.arrived(context, world.getServer());
        ClientWait.until(context, "the world drawn", ClientWait::isWorldDrawn);
    }

    /** The Scabs of the hall and of what is bored under it. */
    static List<Scab> scabs(MinecraftServer server) {
        return TestLayers.level(server, LAYER)
                .getEntities(
                        Scab.TYPE,
                        AABB.encapsulatingFullBlocks(shaft().offset(-12, -DEEP, -12), shaft().offset(24, 8, 14)),
                        Scab::isAlive);
    }

    /** How many cells of the shaft hold crust. */
    static long crusted(MinecraftServer server) {
        ServerLevel level = TestLayers.level(server, LAYER);
        return BlockPos.betweenClosedStream(shaft().below(DEEP), shaft().offset(3, 0, 3))
                .filter(cell -> level.getBlockState(cell).is(ScabCrust.BLOCK))
                .count();
    }

    /** Shoots a frame every other tick, which plays half as fast again as the game, until {@code met} on the server. */
    static void film(
            EvidenceScenario scenario,
            ClientGameTestContext context,
            TestSingleplayerContext world,
            String what,
            Predicate<MinecraftServer> met) {
        for (int shot = 0; shot < 600; shot++) {
            world.getServer().runOnServer(ScabHall::mend);
            if (world.getServer().computeOnServer(met::test)) {
                return;
            }
            context.waitTicks(2); // tick-wait: the recording's pace
            scenario.frame(context);
        }
        throw new AssertionError("no " + what);
    }

    /** Films {@code shots} frames, whatever happens. */
    static void film(EvidenceScenario scenario, ClientGameTestContext context, int shots) {
        for (int shot = 0; shot < shots; shot++) {
            context.waitTicks(2); // tick-wait: the recording's pace
            scenario.frame(context);
        }
    }

    /** Mends every pod in the hall and the player's suit: what the layer does to them is no part of this. */
    private static void mend(MinecraftServer server) {
        TestLayers.level(server, LAYER)
                .getEntitiesOfClass(PodEntity.class, AABB.ofSize(Vec3.atCenterOf(shaft()), 100, 2 * DEEP, 100))
                .forEach(pod -> pod.setHull(pod.maxHull()));
        player(server).setAttached(SuitRegistry.SUIT, Versioned.of(SuitState.full()));
    }

    static void leave(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            PodEntity pod = pod(server);
            pod.ejectPassengers();
            pod.discard();
        });
        ClientWait.until(
                context,
                "the player on foot",
                client -> ClientSession.player(client).getVehicle() == null);
    }

    static List<MockPlayer> crew(MinecraftServer server) {
        ServerPlayer player = player(server);
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        List<MockPlayer> crew = new ArrayList<>();
        for (String name : List.of("MockOne", "MockTwo")) {
            MockPlayer mock = MockPlayers.join(server, name, player.level(), player.position());
            UUID id = mock.player().getUUID();
            if (Charters.apply(server, id, charter).isPresent()
                    || Charters.approve(server, player.getUUID(), id).isPresent()) {
                throw new AssertionError(name + " should join the charter");
            }
            crew.add(mock);
        }
        return crew;
    }

    /** Clears what is no part of the readout: transmissions, slips, old chat and the action bar. */
    static void quiet(ClientGameTestContext context) {
        context.waitTicks(LINE_TICKS); // tick-wait: the action bar's last line fades
        context.runOnClient(client -> {
            if (ObjectiveHud.shown(client).isPresent()) {
                ObjectiveHud.toggle();
            }
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
        });
    }

    static void small(EvidenceScenario scenario, ClientGameTestContext context, String name, boolean chat) {
        context.getInput().resizeWindow(640, 480);
        clean(scenario, context, name, chat);
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(2); // tick-wait: the GUI takes the window's size on the next frame
    }

    /** A still of the window as it is, with chat open or not. */
    static void clean(EvidenceScenario scenario, ClientGameTestContext context, String name, boolean chat) {
        if (chat) {
            context.setScreen(() -> new ChatScreen("", false));
        }
        context.waitTicks(3); // tick-wait: the GUI lays itself out anew
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        context.waitTick(); // tick-wait: and is drawn without them
        scenario.resizedStill(context, name);
        if (chat) {
            context.setScreen(() -> null);
        }
    }

    static void awaitOnServer(
            ClientGameTestContext context, TestSingleplayerContext world, String what, Predicate<MinecraftServer> met) {
        for (int tick = 0; tick < 1200; tick++) {
            world.getServer().runOnServer(ScabHall::mend);
            if (world.getServer().computeOnServer(met::test)) {
                return;
            }
            context.waitTick(); // tick-wait: polls the server
        }
        throw new AssertionError("no " + what);
    }

    static boolean hasLine(Minecraft client, String start) {
        return ClientSession.player(client).getVehicle() instanceof PodEntity pod
                && PodReadout.texts(client, pod).stream()
                        .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                                && contents.getKey().startsWith("hud.deepcharter.pod." + start));
    }

    static PodEntity vehicle(Minecraft client) {
        return TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
    }

    static PodEntity pod(MinecraftServer server) {
        return TestEntities.vehicle(player(server), PodEntity.class);
    }

    static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> !player.getScoreboardName().startsWith("Mock"))
                .findFirst()
                .orElseThrow();
    }
}
