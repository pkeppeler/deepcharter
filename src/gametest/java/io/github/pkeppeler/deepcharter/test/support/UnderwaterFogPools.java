package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.BandBiomeSource;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A long, narrow pool in rock for a biome that states a water fog colour (#2496), with the camera under its water
 * between two walls about two blocks off, looking along it to water past the fog's end. The surface's pool is open to
 * the night sky; the others are closed rock, in layer 1. One pool stands for every biome of its kind: each biome is
 * painted over the camera in turn. {@code UnderwaterFogClientTest} asserts the far water of the surface's pools is no
 * brighter than the walls and the {@code underwater-fog} scenario shows the pools, so the two cannot drift.
 */
public final class UnderwaterFogPools {
    /** Far from the colony and from every other test's site. */
    private static final int SURFACE_X = 12_000;

    private static final int CAVE_X = 13_000;
    private static final int Z = 12_000;
    /** Three quarters up the surface band, above its terrain, so the pool is open to the sky. */
    private static final int SURFACE_Y = CampaignBands.SURFACE.minY() + CampaignBands.SURFACE.height() * 3 / 4;

    /** Long enough that the far end is past the longest water fog, and inside {@link #RENDER_DISTANCE}. */
    private static final int LENGTH = 106;

    private static final int RENDER_DISTANCE = 8;
    /** Water over the camera's feet: the pool of the issue, four blocks deep at the surface. */
    private static final int ABOVE = 3;

    /** Half of the box of biome painted round the camera, well past the camera's biome blend. */
    private static final int PAINT = 16;

    /** A pod's stock lamp is one of these light blocks; this level is in the middle of its tiers. */
    private static final int LAMP = 12;

    private static final Identifier UNBUILT = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "unbuilt_depth");

    private UnderwaterFogPools() {}

    /**
     * One biome at one pool.
     *
     * @param biome the biome's path in the mod's namespace
     * @param surface whether it is a surface biome, whose pool is open to the night sky
     * @param fog its water fog colour, {@code 0xRRGGBB}
     */
    public record Pool(String biome, boolean surface, int fog) {}

    /** What a tour does at each pool, once the camera sits under its water. */
    @FunctionalInterface
    public interface AtPool {
        void at(Pool pool);
    }

    /** The luminance, 0 to 255, of {@code rgb}, {@code 0xRRGGBB}. */
    public static double luminance(int rgb) {
        return 0.2126 * ((rgb >> 16) & 0xFF) + 0.7152 * ((rgb >> 8) & 0xFF) + 0.0722 * (rgb & 0xFF);
    }

    /** Every biome of the mod with a water fog colour, the surface's first, then by name. */
    public static List<Pool> pools(TestServerContext server) {
        return server.computeOnServer(UnderwaterFogPools::pools);
    }

    private static List<Pool> pools(MinecraftServer server) {
        BandBiomeSource source = (BandBiomeSource)
                server.overworld().getChunkSource().getGenerator().getBiomeSource();
        Set<Identifier> under = source.layers().stream()
                .flatMap(layer -> layer.biomes().stream())
                .map(UnderwaterFogPools::id)
                .collect(Collectors.toSet());
        under.add(UNBUILT);
        List<Pool> pools = new ArrayList<>();
        server.registryAccess()
                .lookupOrThrow(Registries.BIOME)
                .listElements()
                .filter(holder -> holder.key().identifier().getNamespace().equals(DeepCharter.MOD_ID))
                .forEach(holder -> {
                    Biome biome = holder.value();
                    if (biome.getAttributes().contains(EnvironmentAttributes.WATER_FOG_COLOR)) {
                        Vector3fc colour = biome.getAttributes()
                                .applyModifier(EnvironmentAttributes.WATER_FOG_COLOR, new Vector3f());
                        pools.add(new Pool(
                                holder.key().identifier().getPath(),
                                !under.contains(holder.key().identifier()),
                                (Math.round(colour.x() * 255) << 16)
                                        | (Math.round(colour.y() * 255) << 8)
                                        | Math.round(colour.z() * 255)));
                    }
                });
        pools.sort(Comparator.comparing((Pool pool) -> !pool.surface()).thenComparing(Pool::biome));
        return pools;
    }

    private static Identifier id(Holder<Biome> biome) {
        return biome.unwrapKey().orElseThrow().identifier();
    }

    /** Stands the camera in the pool of each of {@code pools}, with a pod's lamp by it if {@code lamp}. */
    public static void tour(
            ClientGameTestContext context, TestServerContext server, List<Pool> pools, boolean lamp, AtPool atPool) {
        BlockPos surface = new BlockPos(SURFACE_X, SURFACE_Y, Z);
        BlockPos cave = server.computeOnServer(s -> {
            var level = TestLayers.level(s, 1);
            Zones.Span zone = Zones.span(TestLayers.band(level, 1), 1);
            return new BlockPos(CAVE_X, (zone.low() + zone.high()) / 2, Z);
        });
        ClientChecks.withRenderDistance(context, RENDER_DISTANCE, () -> {
            for (BlockPos feet : new BlockPos[] {surface, cave}) {
                boolean open = feet == surface;
                List<Pool> here =
                        pools.stream().filter(pool -> pool.surface() == open).toList();
                if (here.isEmpty()) {
                    continue;
                }
                dig(server, feet, open, lamp);
                CavernSky.stand(
                        context,
                        server,
                        MinecraftServer::overworld,
                        feet,
                        new CavernSky.View("underwater-pool", 0, -90, 0));
                for (Pool pool : here) {
                    paint(context, server, feet, pool);
                    atPool.at(pool);
                }
            }
        });
    }

    /** The darkest rock of the ground there, so a colour that passes beside it passes beside the others. */
    private static void dig(TestServerContext server, BlockPos feet, boolean open, boolean lamp) {
        server.runOnServer(s -> {
            Block rock = BuiltInRegistries.BLOCK.getValue(
                    Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, open ? "regolith" : "packed_shale"));
            RoomCarver.carve(
                    s.overworld(),
                    feet.offset(-3, -4, -3),
                    feet.offset(LENGTH + 2, ABOVE, 3),
                    rock.defaultBlockState());
            RoomCarver.carve(
                    s.overworld(),
                    feet.offset(0, -1, -1),
                    feet.offset(LENGTH, open ? ABOVE : ABOVE - 1, 1),
                    Blocks.WATER.defaultBlockState());
            BlockState light = Blocks.LIGHT
                    .defaultBlockState()
                    .setValue(LightBlock.LEVEL, LAMP)
                    .setValue(LightBlock.WATERLOGGED, true);
            s.overworld()
                    .setBlock(feet.offset(1, 1, 0), lamp ? light : Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        });
    }

    private static void paint(ClientGameTestContext context, TestServerContext server, BlockPos feet, Pool pool) {
        server.runCommand("fillbiome %d %d %d %d %d %d %s:%s"
                .formatted(
                        feet.getX() - PAINT,
                        feet.getY() - PAINT,
                        feet.getZ() - PAINT,
                        feet.getX() + PAINT - 1,
                        feet.getY() + PAINT - 1,
                        feet.getZ() + PAINT - 1,
                        DeepCharter.MOD_ID,
                        pool.biome()));
        ClientWait.until(
                context,
                "the camera under the water of a pool painted " + pool.biome(),
                client -> client.player != null
                        && client.level != null
                        && client.player.isUnderWater()
                        && client.level
                                .getBiome(client.player.blockPosition())
                                .unwrapKey()
                                .orElseThrow()
                                .identifier()
                                .equals(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, pool.biome())));
    }

    /**
     * The median colour, {@code 0xRRGGBB}, of the middle of a still, which is the water far off, and of a patch of each
     * side wall.
     *
     * @param far the middle of the picture
     * @param left a wall about two blocks off, to the camera's left
     * @param right the other
     */
    public record Sample(int far, int left, int right) {
        /** Half the side of a patch, in pixels. */
        private static final int HALF = 20;

        /** How far a wall's patch is left and right of the middle, as a share of the picture's width. */
        private static final double ASIDE = 300.0 / 854;

        /** A channel of the middle may differ from the biome's colour by this much (the render rounds). */
        private static final int FOG_TOLERANCE = 3;

        public static Sample read(Path shot) {
            BufferedImage image;
            try {
                image = ImageIO.read(shot.toFile());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            int x = image.getWidth() / 2;
            int y = image.getHeight() / 2;
            int aside = (int) (image.getWidth() * ASIDE);
            return new Sample(patch(image, x, y), patch(image, x - aside, y), patch(image, x + aside, y));
        }

        private static int patch(BufferedImage image, int cx, int cy) {
            int[][] channels = new int[3][4 * HALF * HALF];
            int i = 0;
            for (int y = cy - HALF; y < cy + HALF; y++) {
                for (int x = cx - HALF; x < cx + HALF; x++) {
                    int rgb = image.getRGB(x, y);
                    for (int c = 0; c < 3; c++) {
                        channels[c][i] = channel(rgb, c);
                    }
                    i++;
                }
            }
            int median = 0;
            for (int[] channel : channels) {
                Arrays.sort(channel);
                median = median << 8 | channel[channel.length / 2];
            }
            return median;
        }

        /** Channel {@code c} (0 red, 1 green, 2 blue) of {@code rgb}. */
        private static int channel(int rgb, int c) {
            return (rgb >> (16 - 8 * c)) & 0xFF;
        }

        /** Whether the middle is {@code fog}: no wall is in the way of the water far off. */
        public boolean showsFog(int fog) {
            return IntStream.range(0, 3).allMatch(c -> Math.abs(channel(far, c) - channel(fog, c)) <= FOG_TOLERANCE);
        }

        /** How much brighter, in luminance, the middle is than the darker wall. */
        public double farOverNear() {
            return luminance(far) - Math.min(luminance(left), luminance(right));
        }

        @Override
        public String toString() {
            return "far #%06x (luminance %.1f), walls #%06x (%.1f) and #%06x (%.1f)"
                    .formatted(far, luminance(far), left, luminance(left), right, luminance(right));
        }
    }
}
