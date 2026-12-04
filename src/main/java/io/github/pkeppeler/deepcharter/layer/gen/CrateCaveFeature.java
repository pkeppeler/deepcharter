package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.CaveCrateBlock;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * A crate cave (#1653): a small cave in the solid rock of a layer, away from every shaft, cave and the Conduit, with deep
 * crates ({@link CaveCrateBlock}) on its floor that roll the crate table of {@code layer}. It carves only where all of
 * its box and a block round it are the layer's natural rock, so it never opens onto a shaft or another cave, and stays
 * hidden until a pod bores to it; the scanner glints at its crates from the tier that glints at a find.
 *
 * <p>It reads and writes only its own chunk (ADR 0088): the cave's centre is moved in from the chunk's sides so its box
 * and the rock round it fit inside.
 *
 * @param layer     the layer, counted from 1, whose crate table its crates roll
 * @param minCrates the fewest crates on its floor
 * @param maxCrates the most
 */
public record CrateCaveFeature(int layer, int minCrates, int maxCrates) implements Feature {
    /** Half the cave's width along x and z, before a random block more. */
    private static final int HALF_WIDTH = 3;

    /** Half its height. */
    private static final int HALF_HEIGHT = 2;

    /** How far, in blocks across, a crate cave keeps from the Conduit's line. */
    static final int CONDUIT_CLEARANCE = 24;

    public static final MapCodec<CrateCaveFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Codec.intRange(1, 3).fieldOf("layer").forGetter(CrateCaveFeature::layer),
                    Codec.intRange(1, 6).fieldOf("min_crates").forGetter(CrateCaveFeature::minCrates),
                    Codec.intRange(1, 6).fieldOf("max_crates").forGetter(CrateCaveFeature::maxCrates))
            .apply(instance, CrateCaveFeature::new));

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "crate_cave"),
                CODEC);
    }

    @Override
    public MapCodec<CrateCaveFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        ChunkAccess chunk = level.getChunk(origin);
        ChunkPos chunkPos = chunk.getPos();
        int rx = HALF_WIDTH + random.nextInt(2);
        int rz = HALF_WIDTH + random.nextInt(2);
        int ry = HALF_HEIGHT;
        int cx = Math.clamp(origin.getX(), chunkPos.getMinBlockX() + rx + 1, chunkPos.getMaxBlockX() - rx - 1);
        int cz = Math.clamp(origin.getZ(), chunkPos.getMinBlockZ() + rz + 1, chunkPos.getMaxBlockZ() - rz - 1);
        int cy = origin.getY();
        if (cy - ry - 1 < chunk.getMinY() || cy + ry + 1 >= chunk.getMinY() + chunk.getHeight()) {
            return false;
        }
        if (nearConduit(level, cx, cz)) {
            return false;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -rx - 1; dx <= rx + 1; dx++) {
            for (int dy = -ry - 1; dy <= ry + 1; dy++) {
                for (int dz = -rz - 1; dz <= rz + 1; dz++) {
                    if (!chunk.getBlockState(pos.set(cx + dx, cy + dy, cz + dz)).is(HazardBlocks.NATURAL_ROCK)) {
                        return false;
                    }
                }
            }
        }
        List<BlockPos> carved = new ArrayList<>();
        for (int dx = -rx; dx <= rx; dx++) {
            for (int dy = -ry; dy <= ry; dy++) {
                for (int dz = -rz; dz <= rz; dz++) {
                    double shape =
                            (double) dx * dx / (rx * rx) + (double) dy * dy / (ry * ry) + (double) dz * dz / (rz * rz);
                    if (shape <= 1.0) {
                        chunk.setBlockState(
                                pos.set(cx + dx, cy + dy, cz + dz),
                                Blocks.AIR.defaultBlockState(),
                                Block.UPDATE_CLIENTS);
                        carved.add(pos.immutable());
                    }
                }
            }
        }
        // The floor: carved cells on rock, where a crate stands.
        List<BlockPos> floor = new ArrayList<>(
                carved.stream().filter(at -> !carved.contains(at.below())).toList());
        int crates = Math.min(floor.size(), random.nextIntBetweenInclusive(minCrates, Math.max(minCrates, maxCrates)));
        for (int i = 0; i < crates; i++) {
            BlockPos at = floor.remove(random.nextInt(floor.size()));
            Direction facing = Direction.Plane.HORIZONTAL.getRandomDirection(random);
            chunk.setBlockState(at, LayerBlocks.CAVE_CRATE.in(layer, facing), Block.UPDATE_CLIENTS);
        }
        return true;
    }

    /** Whether {@code (x, z)} is within {@link #CONDUIT_CLEARANCE} of the Conduit's line, when the colony has a site. */
    private static boolean nearConduit(WorldGenLevel level, int x, int z) {
        MinecraftServer server = level.getServer();
        if (server == null) {
            return false;
        }
        Optional<BlockPos> conduit = Colony.plannedAnchor(server, ColonyAnchor.CONDUIT);
        return conduit.isPresent()
                && Math.abs(conduit.get().getX() - x) <= CONDUIT_CLEARANCE
                && Math.abs(conduit.get().getZ() - z) <= CONDUIT_CLEARANCE;
    }
}
