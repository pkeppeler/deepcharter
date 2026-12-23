package io.github.pkeppeler.deepcharter.colony;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * Where the colony puts a player on foot whom vanilla sends to the world spawn (#2223, ADR 0205). Vanilla takes only
 * the spawn's column there and puts the player on the highest block of it, the office roof. These answer the floor, and
 * vanilla's own search stands before the colony is built, when its data is unreadable, when the world spawn has been
 * moved off the office, and when the office has no room.
 */
public final class ColonySpawns {
    /** Where a player who has never been on the server arrives. #2201 moves this, and the respawn stays. */
    private static final ColonyAnchor FIRST_ARRIVAL = ColonyAnchor.CONTINUITY_OFFICE;

    /** The side of the office its door on the square is on, which a player put in the office faces. */
    public static final Direction OFFICE_DOOR = Direction.WEST;

    /** A player stands on a shape no taller than this: a carpet, a few layers of snow, a bottom slab. */
    private static final double LOW = 0.5;

    /**
     * The order spots are filled: across the spot, then behind it, then before it. Both keep inside the office's walls.
     */
    private static final int[] ASIDE = {0, -1, 1, -2, 2};

    private static final int[] BEHIND = {0, 1, 2, -1, -2};

    /** A spot stays spoken for this long, which covers a joining player until they stand in it. */
    private static final int PROMISE_TICKS = 200;

    /** Spots handed out, with the server tick each was. */
    private static final Map<BlockPos, Integer> PROMISED = new HashMap<>();

    private ColonySpawns() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> PROMISED.clear());
    }

    /** Forgets the spots handed out, so a test starts with an empty office. */
    // test-seam: the GameTests put player after player in one office within the time a spot stays spoken for
    public static void forgetPromises() {
        PROMISED.clear();
    }

    /** Where a new player whose world spawn is {@code worldSpawn} arrives. */
    public static CompletableFuture<Vec3> firstArrival(
            ServerLevel level, BlockPos worldSpawn, Supplier<CompletableFuture<Vec3>> vanilla) {
        return search(level, worldSpawn, FIRST_ARRIVAL, vanilla);
    }

    /**
     * Where a player who has no respawn point of their own comes back. It runs the server's tasks while the chunk
     * loads, as vanilla's own search does at a respawn.
     */
    public static Vec3 comeBack(ServerLevel level, BlockPos worldSpawn, Supplier<Vec3> vanilla) {
        CompletableFuture<Vec3> at = search(
                level,
                worldSpawn,
                ColonyAnchor.CONTINUITY_OFFICE,
                () -> CompletableFuture.completedFuture(vanilla.get()));
        level.getServer().managedBlock(at::isDone);
        return at.join();
    }

    /**
     * The floor by {@code anchor}, once its chunk has loaded: as vanilla's search, this never loads a chunk on the
     * server thread itself, because a player joining must not stall the tick for those online.
     */
    private static CompletableFuture<Vec3> search(
            ServerLevel level, BlockPos worldSpawn, ColonyAnchor anchor, Supplier<CompletableFuture<Vec3>> vanilla) {
        Optional<ColonySite.Placed> colony = place(level, worldSpawn);
        if (colony.isEmpty()) {
            return vanilla.get();
        }
        BlockPos wanted = anchor.in(colony.get().anchors());
        return level.getChunkSource()
                .addTicketAndLoadWithRadius(TicketType.SPAWN_SEARCH, ChunkPos.containing(wanted), 1)
                .thenComposeAsync(
                        loaded -> roomAt(level, wanted)
                                .map(CompletableFuture::completedFuture)
                                .orElseGet(vanilla),
                        level.getServer());
    }

    /** The colony whose office is the world spawn {@code worldSpawn} in {@code level}. */
    private static Optional<ColonySite.Placed> place(ServerLevel level, BlockPos worldSpawn) {
        if (level.dimension() != Level.OVERWORLD) {
            return Optional.empty();
        }
        return Colony.placed(level.getServer())
                .filter(colony ->
                        ColonyAnchor.CONTINUITY_OFFICE.in(colony.anchors()).equals(worldSpawn));
    }

    /**
     * A spot by {@code wanted} on its floor where a player can stand: the first that nobody stands in or has been
     * handed, so that nobody arrives inside another's head, and the first at all when every one is taken.
     */
    private static Optional<Vec3> roomAt(ServerLevel level, BlockPos wanted) {
        int now = level.getServer().getTickCount();
        PROMISED.values().removeIf(at -> now - at >= PROMISE_TICKS);
        Optional<Vec3> shared = Optional.empty();
        for (int back : BEHIND) {
            for (int aside : ASIDE) {
                BlockPos pos =
                        wanted.relative(OFFICE_DOOR.getOpposite(), back).relative(OFFICE_DOOR.getClockWise(), aside);
                Optional<Vec3> feet = feetAt(level, pos);
                if (feet.isEmpty()) {
                    continue;
                }
                if (!PROMISED.containsKey(pos) && !occupied(level, feet.get())) {
                    PROMISED.put(pos, now);
                    return feet;
                }
                shared = shared.or(() -> feet);
            }
        }
        return shared;
    }

    /** Whether {@code feet} are on the floor where the spots by {@code office} are. */
    public static boolean atSpot(BlockPos office, Vec3 feet) {
        double up = feet.y - office.getY();
        return Math.abs(feet.x - office.getX() - 0.5) <= 2
                && Math.abs(feet.z - office.getZ() - 0.5) <= 2
                && up >= 0
                && up <= LOW;
    }

    /** Whether another player stands inside {@code player}. */
    public static boolean sharesSpot(ServerLevel level, ServerPlayer player) {
        return anyoneIn(level, player.getBoundingBox(), player);
    }

    private static boolean occupied(ServerLevel level, Vec3 feet) {
        return anyoneIn(level, EntityTypes.PLAYER.getDimensions().makeBoundingBox(feet), null);
    }

    private static boolean anyoneIn(ServerLevel level, AABB box, @Nullable ServerPlayer except) {
        return level.players().stream()
                .anyMatch(player -> player != except
                        && player.isAlive()
                        && !player.isSpectator()
                        && player.getBoundingBox().intersects(box));
    }

    /** Where the feet of a player standing in {@code pos} are, or empty where none can stand unharmed. */
    private static Optional<Vec3> feetAt(ServerLevel level, BlockPos pos) {
        BlockPos floor = pos.below();
        if (!level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
                || harms(level.getBlockState(pos))
                || harms(level.getBlockState(pos.above()))) {
            return Optional.empty();
        }
        VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
        double height = shape.isEmpty() ? 0 : shape.max(Direction.Axis.Y);
        Vec3 feet = Vec3.atBottomCenterOf(pos).add(0, height, 0);
        boolean fits = height <= LOW
                && level.noCollision(null, EntityTypes.PLAYER.getDimensions().makeBoundingBox(feet), true);
        return fits ? Optional.of(feet) : Optional.empty();
    }

    /** What has no collision to speak of and still hurts or holds a player in it. */
    private static boolean harms(BlockState state) {
        return state.is(BlockTags.FIRE)
                || state.is(BlockTags.CAMPFIRES)
                || state.is(Blocks.COBWEB)
                || state.is(Blocks.POWDER_SNOW);
    }
}
