package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * One of the first tow's old Company shafts (#2204, ADR 0214): a 3 x 3 shaft under the striped yard, railed and lamped
 * at its mouth, down to a lamplit chamber in the Stone Benches where the wreck lies. It is cut when a charter takes the
 * job, once in a world, a few rows a tick. It exists only where layer 1 is a band of the same world as the town.
 *
 * <p>A shaft is cut only through ground: {@link #clear} refuses a place holding anything a player or the world built.
 * Its walls, floor and roof are then solid, so no lava, water or gas runs in.
 *
 * @param spot  which of the yard's shafts this is
 * @param level the level it is cut in
 * @param mouth the pad's ground block in the middle of the mouth
 * @param floor the chamber's first row of air, in its middle
 */
public record TowJobSite(int spot, ServerLevel level, BlockPos mouth, BlockPos floor) {
    /** Blocks from the shaft's middle to its wall. */
    public static final int SHAFT_HALF = 1;

    /** Blocks from the chamber's middle to its wall, west to east and north to south. */
    public static final int CHAMBER_HALF_EAST = 3;

    public static final int CHAMBER_HALF_SOUTH = 2;

    /** Rows of air in the chamber. */
    public static final int HEIGHT = 4;

    /** Where the wreck lies from the chamber's middle: clear of the tug that comes down the shaft. */
    private static final int WRECK_WEST = 2;

    /** Rows under the pad's ground that must be solid: a hole dug in the yard shows in them. */
    private static final int CRUST_ROWS = 8;

    private static final TagKey<Block> NATURAL_ROCK = tag("natural_rock");
    private static final TagKey<Block> WASTE_ROCK = tag("waste_rock");
    private static final TagKey<Block> WILD = tag("wild");

    private static @Nullable Function<MinecraftServer, Optional<Ground>> standIn;

    /**
     * Where the shafts go in a world: the level, the band of layer 1 in it, and the Y of the pad's ground over it.
     */
    public record Ground(ServerLevel level, int bandTop, int groundY) {}

    /**
     * Lays the shafts in {@code ground} in a world whose layers are not one dimension, where a player is offered none.
     * For the server GameTests, whose world keeps layer 1 apart.
     */
    // test-seam: the GameTest server's overworld is not the campaign world, and the console's tests need a shaft
    public static void standIn(Function<MinecraftServer, Optional<Ground>> ground) {
        standIn = ground;
    }

    private static TagKey<Block> tag(String path) {
        return TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
    }

    /** Where the shafts go; empty where there are none. */
    static Optional<Ground> layerOne(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        List<Band> bands = LayerChain.campaignLayersIn(overworld);
        if (bands.isEmpty()) {
            return standIn == null ? Optional.empty() : standIn.apply(server);
        }
        return Colony.placed(server)
                .map(colony -> new Ground(
                        overworld, bands.getFirst().maxY(), colony.center().getY()));
    }

    /** Every shaft of this world, cut or not; empty before the colony's pad is chosen or where there are none. */
    public static List<TowJobSite> all(MinecraftServer server) {
        HangarTuning tuning = HangarTuning.DEFAULT;
        Optional<Ground> ground = layerOne(server);
        Optional<BlockPos> centre = Colony.placed(server).map(colony -> colony.center());
        if (ground.isEmpty() || centre.isEmpty()) {
            return List.of();
        }
        List<TowJobSite> sites = new ArrayList<>();
        for (int column = 0; column < tuning.jobSpotColumns(); column++) {
            for (int row = 0; row < tuning.jobSpotRows(); row++) {
                int x = centre.get().getX() + tuning.jobSpotEast() + column * tuning.jobSpotStepEast();
                int z = centre.get().getZ() + tuning.jobSpotSouth() + row * tuning.jobSpotStepSouth();
                sites.add(new TowJobSite(
                        sites.size(),
                        ground.get().level(),
                        new BlockPos(x, ground.get().groundY(), z),
                        new BlockPos(x, ground.get().bandTop() - tuning.jobRowsDown(), z)));
            }
        }
        return sites;
    }

    static Optional<TowJobSite> of(MinecraftServer server, int spot) {
        List<TowJobSite> sites = all(server);
        return spot >= 0 && spot < sites.size() ? Optional.of(sites.get(spot)) : Optional.empty();
    }

    /** Where the wreck lies. */
    public Vec3 wreckPos() {
        return Vec3.atBottomCenterOf(floor.offset(-WRECK_WEST, 0, 0));
    }

    /** True for a block the ground itself holds: rock, ore, soil, the crust between layers, gas or fluid. */
    private static boolean isNatural(BlockState state) {
        return state.is(NATURAL_ROCK)
                || state.is(WASTE_ROCK)
                || state.is(WILD)
                || state.is(SurfaceBlocks.REGOLITH)
                || state.is(SurfaceBlocks.REGOLITH_PACKED)
                || state.is(SurfaceBlocks.REGOLITH_ROCK)
                || state.is(SurfaceBlocks.OCHRE_REGOLITH)
                || !state.getFluidState().isEmpty();
    }

    /**
     * True when the shaft may be cut here: every cell of the mouth, the shaft, the chamber and their shell is ground or
     * air, the pad under the mouth is whole, nothing stands on it, and no entity is in the way. A player's block, a
     * block entity, a structure's piece, a plinth, a hole dug in the yard and anything alive each refuse it.
     */
    public boolean clear() {
        // entity-query: the yard and what is under it are in chunks that tick entities: the console's caller checks
        if (!level.getEntitiesOfClass(Entity.class, column()).isEmpty()
                || !level.getEntitiesOfClass(Entity.class, chamber()).isEmpty()) {
            return false;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -SHAFT_HALF - 1; dx <= SHAFT_HALF + 1; dx++) {
            for (int dz = -SHAFT_HALF - 1; dz <= SHAFT_HALF + 1; dz++) {
                for (int up = 1; up <= 3; up++) {
                    BlockState state =
                            level.getBlockState(pos.set(mouth.getX() + dx, mouth.getY() + up, mouth.getZ() + dz));
                    if (!state.isAir()) {
                        return false;
                    }
                }
                for (int down = 0; down < CRUST_ROWS; down++) {
                    BlockState state =
                            level.getBlockState(pos.set(mouth.getX() + dx, mouth.getY() - down, mouth.getZ() + dz));
                    if (state.isAir() || !isNatural(state)) {
                        return false;
                    }
                }
            }
        }
        for (int y = floor.getY() - 1; y <= mouth.getY() - CRUST_ROWS; y++) {
            boolean chamber = y <= floor.getY() + HEIGHT;
            int halfEast = halfEast(chamber) + 1;
            int halfSouth = halfSouth(chamber) + 1;
            for (int dx = -halfEast; dx <= halfEast; dx++) {
                for (int dz = -halfSouth; dz <= halfSouth; dz++) {
                    pos.set(mouth.getX() + dx, y, mouth.getZ() + dz);
                    BlockState state = level.getBlockState(pos);
                    if (state.hasBlockEntity() || (!state.isAir() && !isNatural(state))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    // The shaft from under the chamber to the air over its mouth, shell included.
    private AABB column() {
        return new AABB(mouth.offset(-SHAFT_HALF - 1, 0, -SHAFT_HALF - 1))
                .minmax(new AABB(new BlockPos(mouth.getX() + SHAFT_HALF + 1, bottom(), mouth.getZ() + SHAFT_HALF + 1)))
                .expandTowards(0, 3, 0);
    }

    private AABB chamber() {
        return new AABB(floor.offset(-CHAMBER_HALF_EAST - 1, -1, -CHAMBER_HALF_SOUTH - 1))
                .minmax(new AABB(floor.offset(CHAMBER_HALF_EAST + 1, HEIGHT, CHAMBER_HALF_SOUTH + 1)));
    }

    // Blocks from the middle to the wall, of the chamber or of the shaft over it.
    private static int halfEast(boolean chamber) {
        return chamber ? CHAMBER_HALF_EAST : SHAFT_HALF;
    }

    private static int halfSouth(boolean chamber) {
        return chamber ? CHAMBER_HALF_SOUTH : SHAFT_HALF;
    }

    // A body a cut must wait for: one that would fall or be shut in. A dropped item is neither.
    private static boolean isBody(Entity entity) {
        return entity.isPickable() && !entity.isSpectator();
    }

    /**
     * True when the shaft's chunks tick their entities and have them loaded. Until then a query can miss what is
     * there, as on the first ticks after a restart, so nothing is cut or laid.
     */
    boolean ticking() {
        for (int dx = -CHAMBER_HALF_EAST - 1; dx <= CHAMBER_HALF_EAST + 1; dx += CHAMBER_HALF_EAST + 1) {
            for (int dz = -CHAMBER_HALF_SOUTH - 1; dz <= CHAMBER_HALF_SOUTH + 1; dz += CHAMBER_HALF_SOUTH + 1) {
                BlockPos at = floor.offset(dx, 0, dz);
                if (!level.isPositionEntityTicking(at) || !level.areEntitiesLoaded(ChunkPos.pack(at))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** True while a body is anywhere in the shaft or chamber: the cut does not begin under or around them. */
    boolean occupied() {
        // entity-query: the caller has checked that these chunks tick entities
        return !level.getEntitiesOfClass(Entity.class, column().deflate(1, 0, 1), TowJobSite::isBody)
                        .isEmpty()
                || !level.getEntitiesOfClass(Entity.class, chamber().deflate(1, 0, 1), TowJobSite::isBody)
                        .isEmpty();
    }

    /** True while a body stands in or on what the row at {@code y} takes away. */
    boolean occupied(int y) {
        boolean chamber = y - 1 <= floor.getY() + HEIGHT;
        int halfEast = halfEast(chamber);
        int halfSouth = halfSouth(chamber);
        AABB row = new AABB(
                floor.getX() - halfEast,
                y,
                floor.getZ() - halfSouth,
                floor.getX() + halfEast + 1,
                y + 2.5,
                floor.getZ() + halfSouth + 1);
        // entity-query: the caller has checked that these chunks tick entities
        return !level.getEntitiesOfClass(Entity.class, row, TowJobSite::isBody).isEmpty();
    }

    /** The lowest row the cut writes. The cut goes down from {@code mouth.getY()} to it. */
    public int bottom() {
        return floor.getY() - 1;
    }

    /** The rail and the corner lamps, two high, laid first so that nobody walks or hops into the hole. */
    public void cutMouth() {
        int ring = SHAFT_HALF + 1;
        for (int up = 1; up <= 2; up++) {
            for (int i = -SHAFT_HALF; i <= SHAFT_HALF; i++) {
                rail(mouth.offset(i, up, -ring), Direction.SOUTH);
                rail(mouth.offset(i, up, ring), Direction.NORTH);
                rail(mouth.offset(-ring, up, i), Direction.EAST);
                rail(mouth.offset(ring, up, i), Direction.WEST);
            }
            for (int dx = -ring; dx <= ring; dx += 2 * ring) {
                for (int dz = -ring; dz <= ring; dz += 2 * ring) {
                    set(mouth.offset(dx, up, dz), ColonyBlocks.COMPANY_LAMP.defaultBlockState());
                }
            }
        }
    }

    private void rail(BlockPos pos, Direction toHole) {
        set(pos, ColonyKit.RAILING.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, toHole));
    }

    /** The sign over the north rail, put up once the shaft is cut. */
    void sign() {
        CompoundTag saved = new CompoundTag();
        saved.put(
                "text",
                ComponentSerialization.CODEC
                        .encodeStart(
                                level.registryAccess().createSerializationContext(NbtOps.INSTANCE),
                                Component.translatable("sign.deepcharter.old_shaft", Depth.of(level, floor.getY())))
                        .getOrThrow());
        saved.putString("billboard", "vertical");
        Entity display = EntityType.create(
                        EntityTypes.TEXT_DISPLAY,
                        TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved),
                        level,
                        EntitySpawnReason.STRUCTURE)
                .orElse(null);
        if (display == null) {
            DeepCharter.LOGGER.error("Could not make the sign of the shaft at {}", mouth.toShortString());
            return;
        }
        display.setPos(Vec3.atBottomCenterOf(mouth.offset(0, 3, -SHAFT_HALF - 1)));
        level.addFreshEntity(display);
    }

    /**
     * Cuts the row at {@code y}: air inside the shaft or chamber, and rock in any cell of the shell round it that is
     * air, fluid or gas and holds no entity.
     */
    public void cutRow(int y) {
        boolean chamber = y <= floor.getY() + HEIGHT;
        boolean solid = y < floor.getY() || y == floor.getY() + HEIGHT;
        int halfEast = halfEast(chamber);
        int halfSouth = halfSouth(chamber);
        for (int dx = -halfEast - 1; dx <= halfEast + 1; dx++) {
            for (int dz = -halfSouth - 1; dz <= halfSouth + 1; dz++) {
                BlockPos pos = new BlockPos(floor.getX() + dx, y, floor.getZ() + dz);
                boolean inShaft = Math.abs(dx) <= SHAFT_HALF && Math.abs(dz) <= SHAFT_HALF;
                boolean hollow = (inShaft && y >= floor.getY())
                        || (!solid && Math.abs(dx) <= halfEast && Math.abs(dz) <= halfSouth);
                boolean lamp =
                        y == floor.getY() && Math.abs(dx) == CHAMBER_HALF_EAST && Math.abs(dz) == CHAMBER_HALF_SOUTH;
                if (lamp) {
                    set(pos, ColonyBlocks.COMPANY_LAMP.defaultBlockState());
                } else if (hollow) {
                    set(pos, Blocks.AIR.defaultBlockState());
                } else {
                    seal(pos);
                }
            }
        }
    }

    /** Rock where a cell of the shell is air, fluid or gas, unless a body is standing in it. */
    private void seal(BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        boolean open = state.isAir() || !state.getFluidState().isEmpty() || state.is(HazardBlocks.GAS_POCKET);
        // entity-query: the cell of a shaft being cut round the console's player: a miss leaves rock, nobody in it
        if (!open
                || !level.getEntitiesOfClass(Entity.class, new AABB(pos), TowJobSite::isBody)
                        .isEmpty()) {
            return;
        }
        set(
                pos,
                LayerBlocks.layerGroundOf(level, pos.getY())
                        .orElse(Blocks.STONE)
                        .defaultBlockState());
    }

    // A block somebody put in the way since the check is broken, with its drops and contents, never just replaced.
    private void set(BlockPos pos, BlockState state) {
        BlockState old = level.getBlockState(pos);
        if (old.equals(state)) {
            return;
        }
        if (old.hasBlockEntity() || (!old.isAir() && !isNatural(old))) {
            level.destroyBlock(pos, true);
        }
        level.setBlock(pos, state, Block.UPDATE_CLIENTS);
    }
}
