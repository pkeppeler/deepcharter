package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredMaps;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Chooses the Great Listener's lair and lays its floor (#929), once in a world, as the first crew comes into the
 * Lattice. It takes the nearest clearing of the Halls to them that makes a lair, that nobody has explored, built in or
 * left a pod in, that nobody can see now, and whose chunks are all there to read. Nothing is generated for it, so it
 * holds for worlds whose Halls exist already, and it loads nothing.
 */
public final class Lairs {
    private static final int LAYER = 5;
    private static final int HALLS = 1;

    /** What the layer is made of. Anything else was put there by somebody. */
    private static final TagKey<Block> GROUND =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "listener_ground"));

    /** Chunks a side of a cell that holds one clearing. */
    private static final int CELL = 6;

    /** Why each clearing makes no lair, by its corner chunk: what is asked of the ground does not change by itself. */
    private static final Map<Long, String> PASSED = new HashMap<>();

    /** A lair that waits for the maps of those who are offline to say that nobody has been there. */
    private record Asked(ServerLevel level, ChunkPos corner, CompletableFuture<Boolean> explored) {}

    private static @Nullable Asked asked;

    private Lairs() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            PASSED.clear();
            asked = null;
        });
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            if (level.getServer().getTickCount()
                            % GreatListenerTuning.DEFAULT.lair().lookTicks()
                    == 0) {
                choose(level);
            }
        });
    }

    private static void choose(ServerLevel level) {
        List<ServerPlayer> crew = level.players().stream()
                .filter(player -> !player.isSpectator()
                        && LayerChain.layerAt(level, player.getBlockY())
                                .filter(band -> band.layer() == LAYER)
                                .isPresent())
                .toList();
        if (crew.isEmpty() || !LayerChain.isCampaign(level) || !LairData.isWanted(level.getServer())) {
            return;
        }
        Asked waiting = asked;
        if (waiting != null) {
            if (waiting.explored().isDone()) {
                asked = null;
                // A map that cannot be read says nothing, and must not keep a world without its lair.
                if (waiting.explored().exceptionally(failed -> false).join()) {
                    PASSED.put(waiting.corner().pack(), "explored");
                } else if (barred(waiting.level(), waiting.corner()).isEmpty()) {
                    settle(waiting.level(), waiting.corner());
                }
            }
            return;
        }
        next(level, crew).ifPresent(corner -> {
            LairGround.Look look = look(level, corner);
            switch (look) {
                case LairGround.Look.No no -> PASSED.put(corner.pack(), no.why());
                case LairGround.Look.Fits fits ->
                    asked = new Asked(level, corner, ExploredMaps.anyoneKnows(level, volume(fits.plan())));
            }
        });
    }

    /** The nearest clearing to any of {@code crew} that has not been passed over and may be laid now. */
    private static Optional<ChunkPos> next(ServerLevel level, List<ServerPlayer> crew) {
        int reach = GreatListenerTuning.DEFAULT.lair().cells() * CELL;
        return crew.stream()
                .flatMap(player -> corners(level, player.chunkPosition(), reach)
                        .map(corner -> Map.entry(
                                corner,
                                middle(corner).distSqr(player.blockPosition().atY(0)))))
                .filter(found -> !PASSED.containsKey(found.getKey().pack()))
                .sorted(Map.Entry.comparingByValue(Comparator.naturalOrder()))
                .map(Map.Entry::getKey)
                .filter(corner -> barred(level, corner).isEmpty())
                .findFirst();
    }

    /** The low corner chunk of each clearing within {@code reach} chunks of {@code from}. */
    private static Stream<ChunkPos> corners(ServerLevel level, ChunkPos from, int reach) {
        long seed = level.getSeed();
        return ChunkPos.rangeClosed(from, reach)
                .filter(chunk -> CrystalSpireFeature.clearing(seed, chunk)
                        && CrystalSpireFeature.clearing(seed, new ChunkPos(chunk.x() + 1, chunk.z() + 1)));
    }

    /** The middle column of the clearing whose low corner chunk is {@code corner}. */
    static BlockPos middle(ChunkPos corner) {
        return new BlockPos(corner.getMinBlockX() + 16, 0, corner.getMinBlockZ() + 16);
    }

    /** What bars the clearing's floor from coming now: ground that is not there to read, a pod on it, or a witness. */
    // test-seam: a test asks it of one clearing, with somebody put where they see it or do not
    public static Optional<String> barred(ServerLevel level, ChunkPos corner) {
        BlockPos middle = middle(corner);
        int radius = GreatListenerTuning.DEFAULT.lair().radius();
        Optional<ChunkPos> missing = ChunkPos.rangeClosed(
                        ChunkPos.containing(middle.offset(-radius, 0, -radius)),
                        ChunkPos.containing(middle.offset(radius, 0, radius)))
                .filter(chunk ->
                        !LoadedBlocks.isLoaded(level, chunk.x(), chunk.z()) || !level.areEntitiesLoaded(chunk.pack()))
                .findFirst();
        if (missing.isPresent()) {
            return Optional.of("not loaded: " + missing.get());
        }
        Zones.Span halls = halls(level);
        AABB whole =
                new AABB(middle.atY(halls.low())).inflate(radius, 0, radius).expandTowards(0, halls.size(), 0);
        // entity-query: every chunk of the box has its entities, as asked above
        List<PodEntity> pods = level.getEntitiesOfClass(PodEntity.class, whole);
        if (!pods.isEmpty()) {
            return Optional.of("a pod at " + pods.getFirst().blockPosition().toShortString());
        }
        return witness(level, middle, halls)
                .map(player -> "seen from " + player.blockPosition().toShortString());
    }

    /** Whoever could see the floor of the clearing come, at any height it may be laid at. */
    private static Optional<ServerPlayer> witness(ServerLevel level, BlockPos middle, Zones.Span halls) {
        GreatListenerTuning.Lair tuning = GreatListenerTuning.DEFAULT.lair();
        LoadedBlocks blocks = new LoadedBlocks(level);
        for (ServerPlayer player : level.players()) {
            Vec3 eye = player.getEyePosition();
            double across = Math.hypot(eye.x - middle.getX(), eye.z - middle.getZ());
            if (player.isSpectator() || across > tuning.unseenBlocks() + tuning.radius()) {
                continue;
            }
            if (across <= tuning.radius() && eye.y >= halls.low() - halls.size() && eye.y <= halls.high()) {
                return Optional.of(player);
            }
            for (int up = 0; up <= halls.size() / 2; up += 6) {
                for (int turn = 0; turn < 8; turn++) {
                    double out = turn % 2 == 0 ? tuning.radius() : tuning.radius() / 2.0;
                    Vec3 to = Vec3.atCenterOf(middle.atY(halls.low() + up))
                            .add(out * Math.sin(turn * Math.PI / 4), 0, out * Math.cos(turn * Math.PI / 4));
                    if (eye.distanceTo(to) <= tuning.unseenBlocks() && !isHidden(blocks, eye, to)) {
                        return Optional.of(player);
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static boolean isHidden(LoadedBlocks blocks, Vec3 eye, Vec3 to) {
        return BlockGetter.traverseBlocks(
                eye,
                to,
                blocks,
                (in, cell) -> in.getBlockState(cell).canOcclude() ? Boolean.TRUE : null,
                in -> Boolean.FALSE);
    }

    /** What the clearing makes of a lair. Its chunks are loaded. */
    static LairGround.Look look(ServerLevel level, ChunkPos corner) {
        return LairGround.look(new LoadedBlocks(level), middle(corner), halls(level), Lairs::isBuilt);
    }

    private static boolean isBuilt(BlockState state) {
        return !state.isAir() && state.getFluidState().isEmpty() && !state.is(GROUND);
    }

    private static Zones.Span halls(ServerLevel level) {
        Band band = LayerChain.campaignLayers(level).stream()
                .filter(one -> one.layer() == LAYER)
                .findFirst()
                .orElseThrow();
        return Zones.span(band, HALLS);
    }

    private static AABB volume(LairGround.Plan plan) {
        GreatListenerTuning.Lair tuning = GreatListenerTuning.DEFAULT.lair();
        return new AABB(plan.middle())
                .inflate(tuning.radius(), 0, tuning.radius())
                .expandTowards(0, tuning.height(), 0);
    }

    /**
     * Lays the floor of the clearing whose low corner chunk is {@code corner} and sets the Nervium on it, all in one
     * tick, so that no stop of the server leaves half of it. Empty when it makes no lair: it is read again here, for a
     * crew may have dug or built since it was asked about.
     */
    // test-seam: a test lays one where it reads the ground, without a world's one lair being set
    public static Optional<LairData.Lair> lay(ServerLevel level, ChunkPos corner) {
        if (!(look(level, corner) instanceof LairGround.Look.Fits fits)) {
            return Optional.empty();
        }
        LairGround.Plan plan = fits.plan();
        for (BlockPos at : plan.floor()) {
            level.setBlock(at, LairGround.skin(at), Block.UPDATE_ALL);
        }
        level.setBlock(plan.nervium(), LayerBlocks.NERVIUM_NODE.defaultBlockState(), Block.UPDATE_ALL);
        DeepCharter.LOGGER.info(
                "A lair's floor is laid at {} in {}, {} cells",
                plan.middle().toShortString(),
                level.dimension().identifier(),
                plan.floor().size());
        return Optional.of(
                new LairData.Lair(GlobalPos.of(level.dimension(), plan.middle()), plan.feet(), plan.nervium()));
    }

    /** Lays the world's one lair at {@code corner}, or passes it over when it makes none any more. */
    private static void settle(ServerLevel level, ChunkPos corner) {
        Optional<LairData.Lair> lair = lay(level, corner);
        if (lair.isEmpty()) {
            PASSED.put(corner.pack(), "changed");
            return;
        }
        LairData.set(level.getServer(), lair.get());
        DeepCharter.LOGGER.info(
                "The Great Listener's lair is at {}; nearer clearings passed over: {}",
                lair.get().middle().pos().toShortString(),
                PASSED.isEmpty() ? "none" : passed());
    }

    private static String passed() {
        Map<String, Integer> counts = new TreeMap<>();
        PASSED.values().forEach(why -> counts.merge(why, 1, Integer::sum));
        return counts.toString();
    }
}
