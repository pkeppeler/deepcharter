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
 * their client lays it out. The merge runs on the caller's thread, so a payload is ready the tick after it is asked.
 */
public final class CrewProbe {
    private final ServerLevel level;
    private final ExploredMap own = new ExploredMap();
    private final Map<UUID, ExploredMap> crew = new LinkedHashMap<>();
    private final CrewFeed feed = new CrewFeed(Runnable::run);

    private final CrewView client = new CrewView();
    private long bytes;
    private int largest;

    public CrewProbe(ServerLevel level) {
        this.level = level;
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

    /** One server tick with the view open at {@code at}, and the client's side of what it sends. */
    public void tick(BlockPos at) {
        tickIn(level.dimension(), at);
    }

    /** As {@link #tick}, with the player in {@code in}. */
    public void tickIn(ResourceKey<Level> in, BlockPos at) {
        feed.keepOnly(crew.keySet());
        Map<UUID, CompletableFuture<Optional<ExploredMap>>> maps = new HashMap<>();
        crew.forEach((id, map) -> maps.put(id, CompletableFuture.completedFuture(Optional.of(map))));
        feed.next(in, at, own, maps).ifPresent(this::receive);
    }

    /** One server tick with the view closed, or in a pod without the part. */
    public void tickHidden() {
        feed.keepOnly(crew.keySet());
        feed.takeBack(own).ifPresent(this::receive);
    }

    /** Whether the client is still to forget something of who has left. */
    public boolean isTakingBack() {
        return feed.isTakingBack();
    }

    /** Puts a cube of damaged bytes in the map of the crewmate {@code of}, round {@code pos}. */
    public void damage(UUID of, BlockPos pos) {
        map(Optional.of(of)).load(level.dimension(), SectionPos.asLong(pos), new byte[] {0, 1, 0, 1, 9}, 0);
    }

    private void receive(CrewCubesPayload payload) {
        client.receive(payload);
        RegistryFriendlyByteBuf wire = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        CrewCubesPayload.CODEC.encode(wire, payload);
        bytes += wire.readableBytes();
        largest = Math.max(largest, wire.readableBytes());
        wire.release();
    }

    /** Ticks until the client has it all, and answers how many ticks that took. */
    public int fill(BlockPos at) {
        for (int tick = 1; tick < 100_000; tick++) {
            tick(at);
            if (client.whole()) {
                return tick;
            }
        }
        throw new IllegalStateException("the crew's map is never whole");
    }

    /** What the client was sent of the block at {@code pos}. */
    public Optional<Reading> at(BlockPos pos) {
        return client.at(pos);
    }

    /** Every block that the client was sent and that no crewmate's map says the same of. */
    public List<BlockPos> unseen() {
        List<BlockPos> unseen = new ArrayList<>();
        client.cubes().forEach(section -> {
            BlockPos corner = SectionPos.of(section).origin();
            for (BlockPos pos : BlockPos.betweenClosed(corner, corner.offset(15, 15, 15))) {
                Optional<Reading> sent = at(pos);
                if (sent.isPresent()
                        && crew.values().stream()
                                .noneMatch(map -> map.at(level.dimension(), pos).equals(sent))) {
                    unseen.add(pos.immutable());
                }
            }
        });
        return unseen;
    }

    public int cubes() {
        return client.cubes().size();
    }

    public long bytes() {
        return bytes;
    }

    public int largest() {
        return largest;
    }

    /** Remembers for the crewmate {@code of} a scan's plane {@code across} by {@code down} round {@code middle}. */
    public void scan(UUID of, BlockPos middle, int across, int down, int gameTime) {
        ExploredMap map = map(Optional.of(of));
        Reading rock = new Reading(Reading.Kind.ROCK, Blocks.STONE.defaultBlockState());
        Reading ore = new Reading(Reading.Kind.ORE, Blocks.GOLD_ORE.defaultBlockState());
        for (BlockPos pos : BlockPos.betweenClosed(
                middle.offset(-across / 2, -down * 3 / 4, 0), middle.offset(across / 2, down / 4, 0))) {
            boolean dug = Math.abs(pos.getX() - middle.getX()) <= 1 && pos.getY() >= middle.getY();
            // One block in twenty is ore, the same one each time it is scanned.
            Reading reading = dug ? Reading.VISITED : Math.floorMod(pos.hashCode() * 31, 20) == 0 ? ore : rock;
            map.remember(level.dimension(), pos, reading, gameTime);
        }
        map.tick(gameTime);
    }

    /** The memory that the maps of the crew take, their overhead included. */
    public long heldBytes() {
        return crew.values().stream().mapToLong(ExploredMap::packedBytes).sum();
    }
}
