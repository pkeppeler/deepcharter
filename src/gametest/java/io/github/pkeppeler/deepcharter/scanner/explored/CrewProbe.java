package io.github.pkeppeler.deepcharter.scanner.explored;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/**
 * A crew's explored maps with no players and no running clock, and what one of them is sent of the others' (#2290), as
 * their client lays it out. The merge runs where {@code worker} says, on the caller's thread unless a test times it.
 */
public final class CrewProbe {
    private final ServerLevel level;
    private final ExploredMap own = new ExploredMap();
    private final Map<UUID, ExploredMap> crew = new LinkedHashMap<>();
    private final CrewFeed feed;

    /** The client's side: the readings by number, and the cells of each cube. */
    private final List<Reading> readings = new ArrayList<>();

    private final Map<Long, short[]> cubes = new HashMap<>();
    private boolean whole;
    private long bytes;
    private int largest;
    private int payloads;
    private long slowestNanos;
    private final long pause;

    /** With the merge on {@code worker}, looked at every {@code pause} nanoseconds. */
    public CrewProbe(ServerLevel level, Executor worker, long pause) {
        this.pause = pause;
        this.level = level;
        this.feed = new CrewFeed(worker);
    }

    public CrewProbe(ServerLevel level) {
        this(level, Runnable::run, 0);
    }

    /** One more crewmate, with an empty map. */
    public UUID join() {
        UUID id = UUID.randomUUID();
        crew.put(id, new ExploredMap());
        return id;
    }

    public void leave(UUID id) {
        crew.remove(id);
    }

    private ExploredMap map(Optional<UUID> of) {
        return of.map(crew::get).orElse(own);
    }

    /** Puts {@code reading} in the map of the crewmate {@code of}, or with none in the player's own. */
    public void remember(Optional<UUID> of, BlockPos pos, Reading reading) {
        map(of).remember(level.dimension(), pos, reading, 0);
    }

    /**
     * Gives the crewmate {@code of} a made-up mine of {@code count} cubes, {@code place} a place of its own: in each a
     * scanned plane of rock with some ore, and a tunnel, which packs to what a scan's cubes do (ADR 0219).
     */
    public void mine(Optional<UUID> of, int count, int place) {
        ExploredMap map = map(of);
        BlockPos far = new BlockPos(0, 0, 0);
        List<Reading> kinds = List.of(
                Reading.VISITED,
                new Reading(Reading.Kind.ROCK, Blocks.STONE.defaultBlockState()),
                new Reading(Reading.Kind.ROCK, Blocks.DEEPSLATE.defaultBlockState()),
                new Reading(Reading.Kind.ORE, Blocks.GOLD_ORE.defaultBlockState()),
                new Reading(Reading.Kind.ORE, Blocks.IRON_ORE.defaultBlockState()));
        // Numbers 1 to 5, which the packed cubes name.
        kinds.forEach(kind -> map.remember(Level.NETHER, far, kind, 0));
        byte[][] variants = new byte[64][];
        for (int variant = 0; variant < variants.length; variant++) {
            variants[variant] = cube(variant);
        }
        for (int i = 0; i < count; i++) {
            long section = SectionPos.asLong(place * 64 + i % 32, -(i / 32 % 100), i / 3200);
            map.load(level.dimension(), section, variants[(i * 31 + place) % variants.length], i);
        }
    }

    private static byte[] cube(int variant) {
        RandomSource random = RandomSource.create(variant);
        short[] cells = new short[ExploredSection.BLOCKS];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                boolean tunnel = (x >= 6 && x <= 8) || y == variant % 16;
                int roll = random.nextInt(100);
                int number = tunnel ? 1 : roll < 3 ? 4 : roll < 6 ? 5 : roll < 16 ? 3 : 2;
                cells[ExploredSection.index(x, y, 8)] = (short) number;
            }
        }
        return ExploredSection.pack(cells);
    }

    /** One server tick, and the client's side of what it sends. */
    public void tick(BlockPos at) {
        Map<UUID, CompletableFuture<Optional<ExploredMap>>> maps = new HashMap<>();
        crew.forEach((id, map) -> maps.put(id, CompletableFuture.completedFuture(Optional.of(map))));
        ResourceKey<Level> in = level.dimension();
        long start = System.nanoTime();
        Optional<CrewCubesPayload> sent = feed.next(in, at, own, maps);
        slowestNanos = Math.max(slowestNanos, System.nanoTime() - start);
        sent.ifPresent(this::receive);
    }

    private void receive(CrewCubesPayload payload) {
        if (payload.afresh()) {
            readings.clear();
            cubes.clear();
        }
        readings.addAll(payload.readings());
        payload.cubes().forEach(cube -> cubes.put(cube.section(), ExploredSection.unpack(cube.packed())));
        whole = !payload.more();
        RegistryFriendlyByteBuf wire = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        CrewCubesPayload.CODEC.encode(wire, payload);
        bytes += wire.readableBytes();
        largest = Math.max(largest, wire.readableBytes());
        payloads++;
        wire.release();
    }

    /** Ticks until the client has it all, and answers how many ticks that took. */
    public int fill(BlockPos at) {
        whole = false;
        for (int tick = 1; tick < 1_000_000; tick++) {
            tick(at);
            if (whole) {
                return tick;
            }
            // Nothing to do here while another thread has the batch.
            LockSupport.parkNanos(pause);
        }
        throw new IllegalStateException("the crew's map is never whole");
    }

    /** What the client was sent of the block at {@code pos}. */
    public Optional<Reading> at(BlockPos pos) {
        short[] cells = cubes.get(SectionPos.asLong(pos));
        int number = cells == null ? 0 : cells[ExploredSection.index(pos.getX(), pos.getY(), pos.getZ())];
        return number == 0 ? Optional.empty() : Optional.of(readings.get(number - 1));
    }

    /** Every block that the client was sent and that no crewmate's map says the same of. */
    public List<BlockPos> unseen() {
        List<BlockPos> unseen = new ArrayList<>();
        cubes.keySet().forEach(section -> {
            BlockPos corner = SectionPos.of(section).origin();
            for (BlockPos pos : BlockPos.betweenClosed(corner, corner.offset(15, 15, 15))) {
                Optional<Reading> sent = at(pos);
                if (sent.isPresent()
                        && crew.values().stream()
                                .noneMatch(
                                        map -> map.at(level.dimension(), pos).equals(sent))) {
                    unseen.add(pos.immutable());
                }
            }
        });
        return unseen;
    }

    public int cubes() {
        return cubes.size();
    }

    public long bytes() {
        return bytes;
    }

    public int largest() {
        return largest;
    }

    public int payloads() {
        return payloads;
    }

    /** The longest the server's own thread was held in one tick, in milliseconds. */
    public double slowestMillis() {
        return slowestNanos / 1.0e6;
    }

    /** The memory that the maps of the crew take, their overhead included. */
    public long heldBytes() {
        return crew.values().stream().mapToLong(ExploredMap::packedBytes).sum();
    }
}
