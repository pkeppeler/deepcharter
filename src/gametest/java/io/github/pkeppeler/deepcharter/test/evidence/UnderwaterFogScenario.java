package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.UnderwaterFog;
import io.github.pkeppeler.deepcharter.test.support.UnderwaterFogPools;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Evidence for #1187 and #2496: the view of {@code UnderwaterFogClientTest} in each layer ({@code UnderwaterFog.tour})
 * its pool in each surface biome and Topsoil Claims ({@code UnderwaterFogPools.tour}), a pool dug into the surface's
 * own ground, unlit and by a pod's lamp, and a pool with its end wall 25 blocks off in a zone of layers 1 to 3, the
 * ground and the zone pools seen as someone who has just got in sees them.
 */
public class UnderwaterFogScenario extends EvidenceScenario {
    /** Far from the colony and from the pools of {@code UnderwaterFogPools}. */
    private static final int GROUND_X = 14_000;

    /** Mid-chunk, so the pool's walls are in the camera's own chunks. */
    private static final int GROUND_Z = 12_008;
    /** The end wall's distance from the camera, past where the fog of unadjusted eyes ends. */
    private static final int GROUND_LENGTH = 60;
    /** As wide as the pool in the issue's picture, whose end wall fills the middle of the view. */
    private static final int GROUND_HALF_WIDTH = 6;

    private static final int GROUND_DEPTH = 5;
    /** The end wall's distance in the zones' pools. */
    private static final int DEEP_LENGTH = 25;
    /** The biomes whose pool is also shown by a lamp: the surface's and the zone the surface opens into. */
    private static final Set<String> LAMP_BIOMES = Set.of("regolith_plains", "topsoil_claims");

    @Override
    protected String name() {
        return "underwater-fog";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            TestServerContext server = singleplayer.getServer();
            server.runCommand("gamerule advance_time false");
            UnderwaterFog.tour(
                    context,
                    server,
                    layer -> ClientChecks.withHudHidden(context, ParticleStatus.MINIMAL, () -> {
                        // tick-wait: particles spawned before the switch to minimal live on until they expire, and
                        // nothing reports when they have; ClientChecks.skyShot waits as long
                        context.waitTicks(40);
                        screenshot(context, "underwater-layer-" + layer);
                        frame(context);
                    }));
            pools(context, server);
            groundPool(context, server);
            deepPools(context, server);
        }
    }

    private void pools(ClientGameTestContext context, TestServerContext server) {
        List<UnderwaterFogPools.Pool> pools = UnderwaterFogPools.pools(server).stream()
                .filter(pool -> pool.surface() || LAMP_BIOMES.contains(pool.biome()))
                .toList();
        List<UnderwaterFogPools.Pool> lit = pools.stream()
                .filter(pool -> LAMP_BIOMES.contains(pool.biome()))
                .toList();
        ClientChecks.withHudHidden(context, ParticleStatus.MINIMAL, () -> {
            UnderwaterFogPools.tour(context, server, pools, false, pool -> poolStill(context, "pool-" + pool.biome()));
            UnderwaterFogPools.tour(
                    context, server, lit, true, pool -> poolStill(context, "pool-lamp-" + pool.biome()));
        });
    }

    private void groundPool(ClientGameTestContext context, TestServerContext server) {
        server.runCommand(
                "forceload add %d %d %d %d".formatted(GROUND_X - 16, GROUND_Z - 16, GROUND_X + 80, GROUND_Z + 16));
        BlockPos feet = server.computeOnServer(s -> {
            ServerLevel level = s.overworld();
            // The lowest ground over the pool and its walls, so no side of it stands open.
            int top = Integer.MAX_VALUE;
            for (int x = GROUND_X - 3; x <= GROUND_X + GROUND_LENGTH + 1; x++) {
                for (int z = GROUND_Z - GROUND_HALF_WIDTH - 1; z <= GROUND_Z + GROUND_HALF_WIDTH + 1; z++) {
                    // sync-load: the forced load above may still be generating, and the height must be of done ground
                    level.getChunk(x >> 4, z >> 4);
                    top = Math.min(top, level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1);
                }
            }
            BlockPos at = new BlockPos(GROUND_X, top - GROUND_DEPTH + 1, GROUND_Z);
            RoomCarver.carve(
                    level,
                    at.offset(-2, 0, -GROUND_HALF_WIDTH),
                    at.offset(GROUND_LENGTH, GROUND_DEPTH - 1, GROUND_HALF_WIDTH),
                    Blocks.WATER.defaultBlockState());
            return at;
        });
        ClientChecks.withHudHidden(context, ParticleStatus.MINIMAL, () -> {
            for (boolean lamp : new boolean[] {false, true}) {
                shootGroundPool(context, server, feet, lamp);
            }
        });
    }

    private void shootGroundPool(ClientGameTestContext context, TestServerContext server, BlockPos feet, boolean lamp) {
        BlockState light =
                Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 12).setValue(LightBlock.WATERLOGGED, true);
        server.runOnServer(s -> s.overworld()
                .setBlock(feet.offset(1, 1, 0), lamp ? light : Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL));
        // Dry first, then in: the eyes start over, so the water's fog ends about 24 blocks off, as in the issue's
        // picture, taken just after getting in.
        enter(context, server, feet.above(30), 0);
        ClientWait.until(
                context,
                "the eyes out of the water long enough to start over",
                client -> client.player != null && client.player.getWaterVision() == 0f);
        enter(context, server, feet, 0);
        ClientWait.until(
                context,
                "the camera under the water of the ground pool, drawn",
                client -> client.player != null && client.player.isUnderWater() && ClientWait.isWorldDrawn(client));
        // tick-wait: the lightmap and the lamp's light reach the meshes, all still being built 10 ticks in; the fog
        // ends short of the end wall yet
        context.waitTicks(25);
        screenshot(context, lamp ? "ground-pool-lamp" : "ground-pool");
        frame(context);
    }

    /** Layers 1 to 3 under the water of their second zone, whose colours #2496 left as they were. */
    private void deepPools(ClientGameTestContext context, TestServerContext server) {
        ClientChecks.withHudHidden(
                context,
                ParticleStatus.MINIMAL,
                () -> IntStream.rangeClosed(1, 3).forEach(layer -> {
                    BlockPos feet = server.computeOnServer(s -> digDeepPool(s, layer));
                    enter(context, server, feet.above(30), layer);
                    ClientWait.until(
                            context,
                            "the eyes out of the water long enough to start over",
                            client -> client.player != null && client.player.getWaterVision() == 0f);
                    enter(context, server, feet, layer);
                    ClientWait.until(
                            context,
                            "the camera under the water of layer " + layer + ", drawn",
                            client -> client.player != null
                                    && client.player.isUnderWater()
                                    && ClientWait.isWorldDrawn(client));
                    // tick-wait: the meshes are still being built 10 ticks in; the eyes have barely adjusted
                    context.waitTicks(25);
                    screenshot(context, "deep-pool-layer-" + layer);
                    frame(context);
                }));
    }

    private static BlockPos digDeepPool(MinecraftServer server, int layer) {
        ServerLevel level = TestLayers.level(server, layer);
        Zones.Span zone = Zones.span(TestLayers.band(level, layer), 1);
        BlockPos feet = new BlockPos(GROUND_X, (zone.low() + zone.high()) / 2, GROUND_Z);
        Block rock = BuiltInRegistries.BLOCK.getValue(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, layer == 1 ? "packed_shale" : "green_shale"));
        RoomCarver.carve(
                level,
                feet.offset(-3, -4, -GROUND_HALF_WIDTH - 1),
                feet.offset(DEEP_LENGTH + 2, 5, GROUND_HALF_WIDTH + 1),
                rock.defaultBlockState());
        RoomCarver.carve(
                level,
                feet.offset(-2, 0, -GROUND_HALF_WIDTH),
                feet.offset(DEEP_LENGTH, 3, GROUND_HALF_WIDTH),
                Blocks.WATER.defaultBlockState());
        return feet;
    }

    private static void enter(ClientGameTestContext context, TestServerContext server, BlockPos feet, int layer) {
        server.runOnServer(s -> {
            ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SPECTATOR);
            ServerLevel level = layer == 0 ? s.overworld() : TestLayers.level(s, layer);
            player.teleportTo(level, feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, Set.of(), -90f, -8f, true);
        });
        ClientWait.arrived(context, server);
    }

    private void poolStill(ClientGameTestContext context, String name) {
        // tick-wait: the fog, the lightmap and the chunk meshes take the change within these ticks
        context.waitTicks(40);
        screenshot(context, name);
        frame(context);
    }
}
