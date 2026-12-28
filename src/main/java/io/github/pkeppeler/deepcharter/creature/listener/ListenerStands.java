package io.github.pkeppeler.deepcharter.creature.listener;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.phys.Vec3;

/**
 * Where Listeners stand (#928): layer 5 is cut into cells, and the world's seed and the cell say whether one stands in
 * it and where, on a floor beside crystal. So nothing is saved, and a crew that comes back finds the same ones.
 */
final class ListenerStands {
    /** What the ground of the layer is made of. Anything else near a place was put there by somebody. */
    private static final TagKey<Block> GROUND =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "listener_ground"));

    /** Separates this draw from any other that hashes the seed. */
    private static final long DOMAIN = 0x4C_4953_5445_4EL;

    /** Rows of a floor's surroundings that are searched for crystal: from one under it to as high as one stands. */
    private static final int CRYSTAL_ROWS = 2;

    private ListenerStands() {}

    /** The cell of the band that holds {@code at}, as a packed position in cells. */
    static long cell(BlockPos at) {
        int side = ListenerTuning.DEFAULT.stands().cellBlocks();
        return BlockPos.asLong(
                Math.floorDiv(at.getX(), side), Math.floorDiv(at.getY(), side), Math.floorDiv(at.getZ(), side));
    }

    /** The middle of {@code cell}. */
    static Vec3 middle(long cell) {
        double side = ListenerTuning.DEFAULT.stands().cellBlocks();
        return new Vec3(
                (BlockPos.getX(cell) + 0.5) * side,
                (BlockPos.getY(cell) + 0.5) * side,
                (BlockPos.getZ(cell) + 0.5) * side);
    }

    /**
     * Whether every chunk that {@code cell} lies in is there to read, and those as far past it as what is built is
     * looked for: a block in a chunk that is not loaded reads as air.
     */
    static boolean isLoaded(ServerLevel level, long cell) {
        int side = ListenerTuning.DEFAULT.stands().cellBlocks();
        int past = Math.max(
                ListenerTuning.DEFAULT.stands().builtBlocks(),
                ListenerTuning.DEFAULT.stands().crystalBlocks());
        int x = BlockPos.getX(cell) * side;
        int z = BlockPos.getZ(cell) * side;
        return ChunkPos.rangeClosed(
                        ChunkPos.containing(new BlockPos(x - past, 0, z - past)),
                        ChunkPos.containing(new BlockPos(x + side - 1 + past, 0, z + side - 1 + past)))
                .allMatch(chunk -> LoadedBlocks.isLoaded(level, chunk.x(), chunk.z()));
    }

    /** The one place in {@code cell} where one stands, or empty when none does. */
    static Optional<BlockPos> find(ServerLevel level, long cell) {
        ListenerTuning.Stands tuning = ListenerTuning.DEFAULT.stands();
        RandomSource random = RandomSource.create(
                RandomSupport.mixStafford13(level.getSeed() ^ DOMAIN) ^ RandomSupport.mixStafford13(cell));
        Optional<Band> band = LayerChain.layerAt(level, (int) Math.floor(middle(cell).y));
        if (band.isEmpty()
                || random.nextDouble()
                        >= tuning.chance()
                                .get(Math.min(
                                        Zones.index(band.get(), (int) Math.floor(middle(cell).y)),
                                        tuning.chance().size() - 1))) {
            return Optional.empty();
        }
        LoadedBlocks blocks = new LoadedBlocks(level);
        int side = tuning.cellBlocks();
        BlockPos low = new BlockPos(BlockPos.getX(cell) * side, BlockPos.getY(cell) * side, BlockPos.getZ(cell) * side);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int n = 0; n < tuning.tries(); n++) {
            at.setWithOffset(low, random.nextInt(side), random.nextInt(side), random.nextInt(side));
            // From a place in the open, down to its floor.
            if (!blocks.getBlockState(at).isAir()) {
                continue;
            }
            while (at.getY() > low.getY() && blocks.getBlockState(at.below()).isAir()) {
                at.move(Direction.DOWN);
            }
            if (fits(level, blocks, at)) {
                return Optional.of(at.immutable());
            }
        }
        return Optional.empty();
    }

    /** Whether one stands at {@code at}: on a floor of the layer's, beside crystal, clear of what anybody built. */
    static boolean fits(ServerLevel level, LoadedBlocks blocks, BlockPos at) {
        BlockPos under = at.below();
        return level.getBiome(at).is(Rings.LATTICE)
                && blocks.getBlockState(at).isAir()
                && blocks.getBlockState(at.above()).isAir()
                && blocks.getBlockState(under).isFaceSturdy(blocks, under, Direction.UP)
                && !clearing(level, at)
                && besideCrystal(blocks, at)
                && !built(blocks, at);
    }

    /** The clearings of the Singing Halls stay empty for what needs the room (#929). */
    private static boolean clearing(ServerLevel level, BlockPos at) {
        return LayerChain.layerAt(level, at.getY())
                        .filter(band -> Zones.index(band, at.getY()) == 1)
                        .isPresent()
                && CrystalSpireFeature.clearing(level.getSeed(), ChunkPos.containing(at));
    }

    private static boolean besideCrystal(BlockGetter blocks, BlockPos at) {
        int across = ListenerTuning.DEFAULT.stands().crystalBlocks();
        for (BlockPos cell :
                BlockPos.betweenClosed(at.offset(-across, -1, -across), at.offset(across, CRYSTAL_ROWS, across))) {
            if (blocks.getBlockState(cell).is(PodDrill.RINGING)) {
                return true;
            }
        }
        return false;
    }

    private static boolean built(BlockGetter blocks, BlockPos at) {
        int near = ListenerTuning.DEFAULT.stands().builtBlocks();
        for (BlockPos cell : BlockPos.betweenClosed(at.offset(-near, -near, -near), at.offset(near, near, near))) {
            BlockState state = blocks.getBlockState(cell);
            if (!state.isAir() && state.getFluidState().isEmpty() && !state.is(GROUND)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether anybody could see one appear at {@code at}: within {@code unseenBlocks} with nothing that hides it in
     * the way. Crystal hides nothing, for light passes it.
     */
    static boolean inSight(ServerLevel level, BlockPos at) {
        double far = ListenerTuning.DEFAULT.stands().unseenBlocks();
        LoadedBlocks blocks = new LoadedBlocks(level);
        for (ServerPlayer player : level.players()) {
            Vec3 eye = player.getEyePosition();
            if (eye.distanceToSqr(Vec3.atCenterOf(at)) > far * far) {
                continue;
            }
            for (double up : new double[] {0.3, 1.8}) {
                if (!hidden(blocks, eye, Vec3.atBottomCenterOf(at).add(0, up, 0))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hidden(LoadedBlocks blocks, Vec3 eye, Vec3 to) {
        return BlockGetter.traverseBlocks(
                eye,
                to,
                blocks,
                (in, cell) -> in.getBlockState(cell).canOcclude() ? Boolean.TRUE : null,
                in -> Boolean.FALSE);
    }
}
