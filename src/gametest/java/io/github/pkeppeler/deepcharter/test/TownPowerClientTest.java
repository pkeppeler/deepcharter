package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.beam.FloodlightBeams;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TickTimes;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #2198, the opening's big moment as a player has it: a new world's town is dark, right clicks take
 * the fuse from the box and put it in the breaker, the light runs outward, leaving and rejoining half way through ends
 * with the whole town lit, and the client sees it with no relog of its own. It logs what the lighting costs a tick.
 */
public class TownPowerClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(TownPowerClientTest.class);
    private static final int BASELINE_TICKS = 100;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        TestWorldSave save;
        BlockPos floodlight;
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            save = singleplayer.getWorldSave();
            singleplayer.getServer().runOnServer(TownPowerClientTest::signOnAtTheGate);
            BlockPos breaker = singleplayer
                    .getServer()
                    .computeOnServer(server -> TownLights.breaker(server).orElseThrow());
            BlockPos rack = singleplayer
                    .getServer()
                    .computeOnServer(server -> TownLights.fuseRack(server).orElseThrow());
            awaitTown(context, singleplayer, false);
            floodlight = singleplayer.getServer().computeOnServer(TownPowerClientTest::gateFloodlight);
            require(
                    context.computeOnClient(client -> FloodlightBeams.beamAt(floodlight) == null),
                    "a floodlight with no power throws no beam");
            require(
                    !singleplayer.getServer().computeOnServer(server -> pumpShowsPower(server)),
                    "the pump is dead before the fuse");

            rightClick(context, singleplayer, rack);
            ClientWait.until(
                    context,
                    "the fuse from the box in the player's pack",
                    client -> client.player != null
                            && client.player.getInventory().countItem(TownFuse.ITEM) == 1);
            rightClick(context, singleplayer, breaker);
            ClientWait.until(
                    context,
                    "the breaker's lever up on the client, the fuse gone",
                    client -> client.level != null
                            && client.level.getBlockState(breaker).getValue(TextureProperties.ACTIVE)
                            && client.player != null
                            && client.player.getInventory().countItem(TownFuse.ITEM) == 0);
            // In the session that saw the fuse go in, with no rejoin: the lamp over the gate lights on the client.
            ClientWait.until(
                    context,
                    "the gate's floodlight lit on the client and throwing its beam",
                    client -> client.level != null
                            && client.level.getBlockState(floodlight).getValue(TextureProperties.ACTIVE)
                            && FloodlightBeams.beamAt(floodlight) != null);
            require(
                    singleplayer.getServer().computeOnServer(server -> dark(server) > 0),
                    "the light takes a while: some of the town is still out as the player leaves");
        }
        BlockPos gate = floodlight;
        try (TestSingleplayerContext singleplayer = save.open()) {
            awaitTown(context, singleplayer, true);
            require(
                    singleplayer.getServer().computeOnServer(server -> pumpShowsPower(server)),
                    "the pump is live after the fuse");
            BlockPos pump = singleplayer
                    .getServer()
                    .computeOnServer(server ->
                            Colony.anchor(server, ColonyAnchor.FUEL_PUMP).orElseThrow());
            ClientWait.until(
                    context,
                    "the client sees the pump lit",
                    client -> client.level != null
                            && client.level.getBlockState(pump).getValue(TextureProperties.ACTIVE));
            ClientWait.until(
                    context, "the gate's floodlight throwing its beam", client -> FloodlightBeams.beamAt(gate) != null);
            // Power off again, as a new world is, for a measured lighting.
            // world-data: the test's own world, saved and reopened with the power off; no other test sees it
            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getDataStorage().set(TownPower.TYPE, new TownPower()));
        }
        try (TestSingleplayerContext singleplayer = save.open()) {
            awaitTown(context, singleplayer, false);
            singleplayer.getServer().runOnServer(server -> TickTimes.restart());
            context.waitTicks(BASELINE_TICKS); // tick-wait: a sample of ticks with nothing lighting
            double quiet = singleplayer.getServer().computeOnServer(server -> TickTimes.peakMillis());
            int ticks = singleplayer.getServer().computeOnServer(server -> {
                TickTimes.restart();
                require(Terminals.powerOn(player(server)), "the power goes on");
                return TownLights.lightingTicks(server);
            });
            require(ticks > 40 && ticks < 200, "the town lights over a few seconds, not " + ticks + " ticks");
            awaitTown(context, singleplayer, true);
            double lighting = singleplayer.getServer().computeOnServer(server -> TickTimes.peakMillis());
            LOGGER.info(
                    "Town lighting: {} lights over {} ticks; longest server tick {} ms quiet, {} ms lighting",
                    singleplayer
                            .getServer()
                            .computeOnServer(server -> townLights(server).size()),
                    ticks,
                    quiet,
                    lighting);
        }
    }

    private static void signOnAtTheGate(MinecraftServer server) {
        require(Charters.found(server, player(server).getUUID(), "Gate Crew").isEmpty(), "founding succeeds");
    }

    /** Stands west of {@code target}, where its front is, aims at it and presses the use key, as a player does. */
    private static void rightClick(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos target) {
        Vec3 feet = new Vec3(target.getX() - 0.5, target.getY(), target.getZ() + 0.5);
        Aim aim = Aim.from(feet.add(0, 1.62, 0), Vec3.atCenterOf(target));
        singleplayer
                .getServer()
                .runOnServer(server -> player(server)
                        .teleportTo(
                                server.overworld(), feet.x, feet.y, feet.z, Set.of(), aim.yaw(), aim.pitch(), true));
        ClientWait.until(
                context,
                "the crosshair on " + target.toShortString(),
                client -> client.hitResult instanceof BlockHitResult hit
                        && hit.getBlockPos().equals(target));
        context.getInput().pressKey(options -> options.keyUse);
    }

    private static void awaitTown(ClientGameTestContext context, TestSingleplayerContext singleplayer, boolean lit) {
        ClientWait.until(
                context,
                "every switched block of the town " + (lit ? "lit" : "out"),
                () -> singleplayer
                        .getServer()
                        .computeOnServer(server -> Colony.placed(server).isPresent()
                                && dark(server) == (lit ? 0 : townLights(server).size())),
                () -> singleplayer
                        .getServer()
                        .computeOnServer(server ->
                                dark(server) + " of " + townLights(server).size() + " out"));
    }

    private static ColonyLayout.Power lights(MinecraftServer server) {
        return ColonyLayout.read(server).power().orElseThrow();
    }

    /** The switched blocks the town's own power lights: a building with a fuse of its own keeps its own dark. */
    private static List<ColonyLayout.Light> townLights(MinecraftServer server) {
        return lights(server).lights().stream()
                .filter(light -> light.building().isEmpty())
                .toList();
    }

    /** How many of the town's switched blocks are out. It loads their chunks, so it sees the whole pad. */
    private static int dark(MinecraftServer server) {
        ServerLevel level = server.overworld();
        BlockPos centre = Colony.placed(server).orElseThrow().center();
        int dark = 0;
        for (ColonyLayout.Light light : townLights(server)) {
            BlockState state = level.getBlockState(centre.offset(light.at()));
            boolean on = BuiltInRegistries.BLOCK.getValue(light.block()) == Blocks.LIGHT
                    ? state.is(Blocks.LIGHT)
                    : state.getValue(TextureProperties.ACTIVE);
            dark += on ? 0 : 1;
        }
        return dark;
    }

    /** The floodlight over one of the gate's posts, the switched floodlight nearest the breaker. */
    private static BlockPos gateFloodlight(MinecraftServer server) {
        BlockPos centre = Colony.placed(server).orElseThrow().center();
        BlockPos breaker = TownLights.breaker(server).orElseThrow();
        return lights(server).lights().stream()
                .filter(light -> light.block().getPath().equals("floodlight"))
                .map(light -> centre.offset(light.at()))
                .min(Comparator.comparingDouble(pos -> pos.distSqr(breaker)))
                .orElseThrow();
    }

    private static boolean pumpShowsPower(MinecraftServer server) {
        BlockPos pump = Colony.anchor(server, ColonyAnchor.FUEL_PUMP).orElseThrow();
        return server.overworld().getBlockState(pump).getValue(TextureProperties.ACTIVE);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
