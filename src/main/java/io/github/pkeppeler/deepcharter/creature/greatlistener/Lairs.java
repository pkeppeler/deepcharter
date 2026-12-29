package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredMaps;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Chooses the Great Listener's lair and lays its floor (#929), once in a world, as the first crew comes into the
 * Lattice. It takes the nearest clearing of the Halls to them that makes a lair, that nobody has explored, built in or
 * left a pod in, that nobody can see now, and whose chunks are all there to read. Nothing is generated for it, so it
 * holds for worlds whose Halls exist already, and it loads nothing. One that is too far off for their first ping to be
 * answered from it is taken only where there is none nearer: a host's long view distance reaches much farther.
 *
 * <p>So one near enough that somebody has only seen goes before a farther one that nobody has. Where every clearing
 * within reach has been explored, less is asked, a step at a time ({@link Known}). Only that: a way that somebody has
 * gone under its floor, a block somebody placed, a pod or a witness bars it at every step.
 */
public final class Lairs {
    static final int LAYER = 5;
    static final int HALLS = 1;

    /** What the layer is made of. Anything else was put there by somebody. */
    // test-seam: a test holds that nothing an outpost is made of is in it
    public static final TagKey<Block> GROUND =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "listener_ground"));

    /** Chunks a side of a cell that holds one clearing. */
    private static final int CELL = 6;

    /** What anybody's map knows of a clearing, the least first. */
    private enum Known {
        /** Nobody has seen anything of it. */
        UNSEEN,
        /** Somebody has seen it, and nobody has been near it. */
        SEEN,
        /** Somebody has been near it, or in it. */
        TROD
    }

    /** What keeps a clearing's floor from coming just now. */
    // test-seam: a test tells one from another
    public enum By {
        /** Ground that is not there to read. */
        UNREAD,
        POD,
        WITNESS
    }

    /** That, and where. */
    // test-seam: as above
    public record Bar(By by, String where) {}

    /** The choice of a level, while its world has no lair. Server thread only. */
    private static final Map<ServerLevel, Choice> CHOICES = new HashMap<>();

    /** Who has come into the game in this tick. Server thread only. */
    private static final List<ServerPlayer> BACK = new ArrayList<>();

    private Lairs() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            CHOICES.clear();
            BACK.clear();
        });
        // Even one who came and went between two looks. As they are taken off the server's list, on its thread: the
        // event of a connection that breaks comes on the network's, while they are still on the list.
        ServerPlayerEvents.LEAVE.register(
                player -> CHOICES.values().forEach(choice -> choice.unread.add(player.getUUID())));
        // At the end of the tick: the pod that they left in is only there by then.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> BACK.add(handler.getPlayer()));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!BACK.isEmpty()) {
                LairData.lair(server).ifPresent(lair -> BACK.forEach(player -> standUp(player, lair)));
                BACK.clear();
            }
        });
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            if (level.getServer().getTickCount()
                            % GreatListenerTuning.DEFAULT.lair().lookTicks()
                    == 0) {
                tend(level);
            }
        });
    }

    /** The choice of {@code level}, as the world's own is kept. */
    // test-seam: a test holds that whoever leaves meanwhile is still asked
    public static Choice choice(ServerLevel level) {
        return CHOICES.computeIfAbsent(level, Choice::new);
    }

    private static void tend(ServerLevel level) {
        // The world itself: a campaign is its overworld, and any other level of that type is a test's.
        if (level.dimension() != Level.OVERWORLD || !LayerChain.isCampaign(level)) {
            return;
        }
        List<ServerPlayer> crew = level.players().stream()
                .filter(player -> !player.isSpectator()
                        && !player.isCreative()
                        && LayerChain.layerAt(level, player.getBlockY())
                                .filter(band -> band.layer() == LAYER)
                                .isPresent())
                .toList();
        if (crew.isEmpty()) {
            return;
        }
        LairData.lair(level.getServer()).ifPresent(lair -> mend(level, lair));
        if (LairData.isWanted(level.getServer())) {
            choice(level).find(crew).ifPresent(found -> settle(level, found.plan()));
        }
    }

    /** Sets the Nervium's node again where a command or a hand in creative has taken it: it is the world's only one. */
    // test-seam: a test takes the node of a lair that is no world's
    public static void mend(ServerLevel level, LairData.Lair lair) {
        if (lair.middle().dimension().equals(level.dimension())
                && new LoadedBlocks(level).canChange(lair.nervium())
                && !level.getBlockState(lair.nervium()).is(LayerBlocks.NERVIUM_NODE)) {
            level.setBlock(lair.nervium(), LayerBlocks.NERVIUM_NODE.defaultBlockState(), Block.UPDATE_ALL);
            DeepCharter.LOGGER.warn(
                    "The Nervium's node at {} was gone and is set again",
                    lair.nervium().toShortString());
        }
    }

    /**
     * Whoever left the game on low ground in the hall, before its floor was laid there, comes back standing on it: the
     * game itself pushes nobody up out of a block, and they would choke. A pod that they left in comes up with them.
     */
    // test-seam: a test has a lair of its own, which is no world's
    public static void standUp(ServerPlayer player, LairData.Lair lair) {
        Entity body = player.getRootVehicle();
        BlockPos middle = lair.middle().pos();
        double radius = GreatListenerTuning.DEFAULT.lair().radius();
        if (!player.isSpectator()
                && player.level().dimension().equals(lair.middle().dimension())
                && Math.hypot(body.getX() - middle.getX() - 0.5, body.getZ() - middle.getZ() - 0.5) <= radius + 1
                && body.getY() < middle.getY()
                && body.getY() >= middle.getY() - 2
                && !player.level().noBlockCollision(body, body.getBoundingBox())) {
            Vec3 over = new Vec3(body.getX(), middle.getY(), body.getZ());
            Stream.concat(
                            Stream.of(over),
                            BlockPos.betweenClosedStream(
                                            middle.offset((int) -radius, 0, (int) -radius),
                                            middle.offset((int) radius, 0, (int) radius))
                                    .map(Vec3::atBottomCenterOf)
                                    .filter(at -> at.closerThan(Vec3.atBottomCenterOf(middle), radius))
                                    .sorted(Comparator.comparingDouble(over::distanceToSqr)))
                    .filter(at -> {
                        AABB box = body.getBoundingBox().move(at.subtract(body.position()));
                        return player.level().noBlockCollision(body, box)
                                && !player.level().containsAnyLiquid(box);
                    })
                    .findFirst()
                    .ifPresent(at -> body.teleportTo(at.x, at.y, at.z));
        }
    }

    /** Whether {@code at} is of the floor that was laid in {@code lair}: no blast opens that. */
    static boolean isFloor(LairData.Lair lair, BlockPos at) {
        BlockPos middle = lair.middle().pos();
        return at.getY() == middle.getY() - 1
                && Math.hypot(at.getX() - middle.getX(), at.getZ() - middle.getZ())
                        <= GreatListenerTuning.DEFAULT.lair().radius() + 1;
    }

    /** Whether {@code at} is in {@code lair}: over its floor and under its roof. */
    static boolean isIn(LairData.Lair lair, Vec3 at) {
        BlockPos middle = lair.middle().pos();
        GreatListenerTuning.Lair tuning = GreatListenerTuning.DEFAULT.lair();
        return Math.hypot(at.x - middle.getX() - 0.5, at.z - middle.getZ() - 0.5) <= tuning.radius()
                && at.y >= middle.getY() - 1
                && at.y <= middle.getY() + tuning.height();
    }

    /** A clearing, by its low corner chunk, and the lair it makes. */
    private record Found(ChunkPos corner, LairGround.Plan plan) {}

    /** One level's search for its lair, a map or a clearing at a time. */
    public static final class Choice {
        private final ServerLevel level;
        /** Why each clearing makes no lair, by its corner chunk. */
        private final Map<Long, String> passed = new HashMap<>();

        private @Nullable CompletableFuture<Set<UUID>> everybody;
        /** Whose saved maps are still to be read. */
        private final Set<UUID> unread = new LinkedHashSet<>();

        private @Nullable CompletableFuture<ExploredMaps.Trail> reading;
        /** What those who are offline have seen of the Halls, by its cubes, and where they have been. */
        private final Set<Long> seen = new HashSet<>();

        private final Set<Long> been = new HashSet<>();
        /** The very blocks that those who are offline have been in, or dug. */
        private final Set<Long> visited = new LongOpenHashSet();

        /** What somebody's map was found to know of each clearing that makes a lair, by its corner chunk. */
        private final Map<Long, Known> known = new HashMap<>();
        /** The most that anybody may know of the clearing, wherever it is. */
        private Known most = Known.UNSEEN;
        /** Looks in a row that found every clearing there is to read passed over. */
        private int idle;
        /** Looks in a row in which one within a ping's answer was only in sight, or on its way in. */
        private int waited;
        /** Those that were, at the last look. */
        private Set<ChunkPos> waitedFor = Set.of();
        /** What barred each clearing that this look has asked of: it is not asked twice in one. */
        private final Map<ChunkPos, Optional<Bar>> bars = new HashMap<>();

        private boolean gaveUp;

        // test-seam: a test runs one of its own in the level all tests share
        public Choice(ServerLevel level) {
            this.level = level;
        }

        /** One look: the corner chunk of the clearing whose lair would be laid now, had a crew of the world looked. */
        // test-seam: a test holds what is chosen without a lair being laid
        public Optional<ChunkPos> look(List<ServerPlayer> crew) {
            return find(crew).map(Found::corner);
        }

        /** One look: a clearing whose lair may be laid now, in this tick, when this look finds it. */
        private Optional<Found> find(List<ServerPlayer> crew) {
            if (!knowsTheMaps()) {
                return Optional.empty();
            }
            bars.clear();
            List<ChunkPos> all = nearest(crew);
            List<ChunkPos> near =
                    all.stream().filter(corner -> isAnswered(corner, crew)).toList();
            Optional<ChunkPos> next = free(near, Known.UNSEEN);
            Set<ChunkPos> soon = next.isEmpty() ? soon(near, Known.SEEN, crew) : Set.of();
            // For others than at the last look the wait starts anew.
            waited = soon.isEmpty() ? 0 : Collections.disjoint(soon, waitedFor) ? 1 : waited + 1;
            waitedFor = soon;
            boolean waiting =
                    waited > 0 && waited <= GreatListenerTuning.DEFAULT.lair().patientLooks();
            if (next.isEmpty() && !waiting) {
                next = free(near, Known.SEEN).or(() -> free(all, most));
            }
            if (next.isEmpty()) {
                // Or what is waited for could be passed over for less before the wait is over.
                if (!waiting) {
                    askLess(all, crew);
                }
                return Optional.empty();
            }
            idle = 0;
            ChunkPos corner = next.get();
            return switch (Lairs.look(level, corner)) {
                case LairGround.Look.No no -> pass(corner, no.why());
                case LairGround.Look.Fits fits -> {
                    if (isPassed(fits.plan())) {
                        yield pass(corner, "somebody has been under its floor");
                    }
                    Known now = known(fits.plan());
                    Known was = known.put(corner.pack(), now);
                    if (now.compareTo(was == null ? Known.UNSEEN : was) > 0) {
                        // It waits for its turn, among those that somebody knows as well.
                        log(corner, "explored");
                        yield Optional.empty();
                    }
                    yield Optional.of(new Found(corner, fits.plan()));
                }
            };
        }

        /** The first of {@code corners} that may be looked at now, of those that nobody knows better than that. */
        private Optional<ChunkPos> free(List<ChunkPos> corners, Known atMost) {
            return left(corners, atMost).filter(corner -> bar(corner).isEmpty()).findFirst();
        }

        /** Those of {@code corners} that are only in somebody's sight, or on their way in. */
        private Set<ChunkPos> soon(List<ChunkPos> corners, Known atMost, List<ServerPlayer> crew) {
            return left(corners, atMost)
                    .filter(corner -> bar(corner)
                            .filter(bar -> bar.by() == By.WITNESS || (bar.by() == By.UNREAD && isInView(corner, crew)))
                            .isPresent())
                    .collect(Collectors.toUnmodifiableSet());
        }

        private Optional<Bar> bar(ChunkPos corner) {
            return bars.computeIfAbsent(corner, asked -> barred(level, asked));
        }

        private Stream<ChunkPos> left(List<ChunkPos> corners, Known atMost) {
            return corners.stream()
                    .filter(corner -> !passed.containsKey(corner.pack())
                            && known.getOrDefault(corner.pack(), Known.UNSEEN).compareTo(atMost) <= 0);
        }

        /** Whether the first ping of one of {@code crew} would be answered from there, wherever they land. */
        private static boolean isAnswered(ChunkPos corner, List<ServerPlayer> crew) {
            double most = GreatListenerTuning.DEFAULT.nearBlocks();
            return crew.stream()
                    .anyMatch(player ->
                            middle(corner).distSqr(player.blockPosition().atY(0)) <= most * most);
        }

        /**
         * Whether anybody has been right under a cell that would be laid, whatever is asked: by a shaft that they dug,
         * or a well that they fell or flew through. It may be their way home, and a pod climbs through open space
         * alone. Whoever has only walked in the hall on ground two rows under the floor or more bars it too, and for
         * good: a hall that nobody has walked is worth going further for. The floor's own row does not count.
         */
        private boolean isPassed(LairGround.Plan plan) {
            Set<Long> under = new HashSet<>();
            for (BlockPos cell : plan.floor()) {
                for (int down = 1; down <= GreatListenerTuning.DEFAULT.lair().belowRows(); down++) {
                    under.add(cell.below(down).asLong());
                }
            }
            return under.stream().anyMatch(visited::contains) || ExploredMaps.anyoneHasBeenAt(level, under);
        }

        private Optional<Found> pass(ChunkPos corner, String why) {
            passed.put(corner.pack(), why);
            log(corner, why);
            return Optional.empty();
        }

        private static void log(ChunkPos corner, String why) {
            DeepCharter.LOGGER.info("No lair for the Great Listener in the clearing at chunk {}: {}", corner, why);
        }

        /** Whether the saved maps have been read, one a look, those of whoever has left since too. */
        private boolean knowsTheMaps() {
            Set<UUID> now = level.getServer().getPlayerList().getPlayers().stream()
                    .map(ServerPlayer::getUUID)
                    .collect(Collectors.toUnmodifiableSet());
            if (everybody == null) {
                everybody = ExploredMaps.everybody(level.getServer());
            }
            if (!everybody.isDone()
                    || (reading != null && !reading.isDone())
                    || ExploredMaps.isReading(level.getServer())) {
                return false;
            }
            unread.addAll(everybody.join());
            everybody = CompletableFuture.completedFuture(Set.of());
            if (reading != null) {
                seen.addAll(reading.join().seen());
                been.addAll(reading.join().been());
                visited.addAll(reading.join().at());
                reading = null;
            }
            // Whoever is in play is asked for what they know now, and stays to be read once they have left.
            Optional<UUID> offline =
                    unread.stream().filter(id -> !now.contains(id)).findFirst();
            if (offline.isEmpty()) {
                return true;
            }
            UUID next = offline.get();
            unread.remove(next);
            Zones.Span halls = halls(level);
            reading = ExploredMaps.trail(
                    level,
                    next,
                    halls.low()
                            - LairGround.UNDER
                            - GreatListenerTuning.DEFAULT.lair().belowRows(),
                    halls.high() + LairGround.OVER);
            return false;
        }

        private Known known(LairGround.Plan plan) {
            AABB volume = volume(plan);
            Set<Long> round = ExploredMaps.cubes(
                    volume.inflate(GreatListenerTuning.DEFAULT.lair().awayBlocks()));
            if (!Collections.disjoint(been, round) || ExploredMaps.anyoneHasBeenIn(level, round)) {
                return Known.TROD;
            }
            Set<Long> cubes = ExploredMaps.cubes(volume);
            return !Collections.disjoint(seen, cubes) || ExploredMaps.anyoneSees(level, cubes)
                    ? Known.SEEN
                    : Known.UNSEEN;
        }

        /**
         * Nothing is left to choose now. Once that has held for a while and it is somebody's map that bars a clearing,
         * less is asked of the maps; when that is no help either, the log says so once. It does not hold while there is
         * one that is only in sight, or on its way in.
         */
        private void askLess(List<ChunkPos> all, List<ServerPlayer> crew) {
            boolean some = all.stream()
                    .anyMatch(corner -> passed.containsKey(corner.pack()) || known.containsKey(corner.pack()));
            if (!some
                    || !soon(all, most, crew).isEmpty()
                    || ++idle < GreatListenerTuning.DEFAULT.lair().patientLooks()) {
                return;
            }
            idle = 0;
            if (known.values().stream().anyMatch(one -> one.compareTo(most) > 0)) {
                most = Known.values()[most.ordinal() + 1];
                DeepCharter.LOGGER.info("Every clearing in reach is explored: the lair may be in one that is {}", most);
            } else if (!gaveUp) {
                gaveUp = true;
                DeepCharter.LOGGER.warn(
                        "No clearing that is loaded makes a lair for the Great Listener. The {} looked at: {}",
                        passed.size(),
                        passed.values());
            }
        }

        /** Whether the server sends the clearing to one of {@code crew}, and so loads it. */
        private boolean isInView(ChunkPos corner, List<ServerPlayer> crew) {
            int view = level.getServer().getPlayerList().getViewDistance() - 2;
            return crew.stream()
                    .anyMatch(player ->
                            player.chunkPosition().getChessboardDistance(new ChunkPos(corner.x() + 1, corner.z() + 1))
                                    <= view);
        }

        /** The clearings round {@code crew}, the nearest first. */
        private List<ChunkPos> nearest(List<ServerPlayer> crew) {
            int reach = GreatListenerTuning.DEFAULT.lair().cells() * CELL;
            return crew.stream()
                    .flatMap(player -> corners(level, player.chunkPosition(), reach)
                            .map(corner -> Map.entry(
                                    corner,
                                    middle(corner)
                                            .distSqr(player.blockPosition().atY(0)))))
                    .sorted(Map.Entry.comparingByValue(Comparator.naturalOrder()))
                    .map(Map.Entry::getKey)
                    .distinct()
                    .toList();
        }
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
    public static Optional<Bar> barred(ServerLevel level, ChunkPos corner) {
        BlockPos middle = middle(corner);
        int radius = GreatListenerTuning.DEFAULT.lair().radius();
        Optional<ChunkPos> missing = ChunkPos.rangeClosed(
                        ChunkPos.containing(middle.offset(-radius, 0, -radius)),
                        ChunkPos.containing(middle.offset(radius, 0, radius)))
                .filter(chunk ->
                        !LoadedBlocks.isLoaded(level, chunk.x(), chunk.z()) || !level.areEntitiesLoaded(chunk.pack()))
                .findFirst();
        if (missing.isPresent()) {
            return Optional.of(new Bar(By.UNREAD, "chunk " + missing.get()));
        }
        Zones.Span halls = halls(level);
        // To over the roof, and down through the layer: a pod in the wells under it may have come by way of them.
        AABB whole = new AABB(middle.atY(halls.low()))
                .inflate(radius, 0, radius)
                .expandTowards(0, halls.size() + LairGround.OVER, 0)
                .expandTowards(0, band(level).minY() - halls.low(), 0);
        // entity-query: every chunk of the box has its entities, as asked above
        List<PodEntity> pods = level.getEntitiesOfClass(PodEntity.class, whole);
        if (!pods.isEmpty()) {
            return Optional.of(new Bar(By.POD, pods.getFirst().blockPosition().toShortString()));
        }
        return witness(level, middle, halls)
                .map(player -> new Bar(By.WITNESS, player.blockPosition().toShortString()));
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
        // The world has its crates in the Halls' caves: nobody has placed one.
        return !state.isAir()
                && state.getFluidState().isEmpty()
                && !state.is(GROUND)
                && !state.is(LayerBlocks.CAVE_CRATE);
    }

    private static Zones.Span halls(ServerLevel level) {
        return Zones.span(band(level), HALLS);
    }

    private static Band band(ServerLevel level) {
        return LayerChain.campaignLayers(level).stream()
                .filter(one -> one.layer() == LAYER)
                .findFirst()
                .orElseThrow();
    }

    private static AABB volume(LairGround.Plan plan) {
        GreatListenerTuning.Lair tuning = GreatListenerTuning.DEFAULT.lair();
        return new AABB(plan.middle())
                .inflate(tuning.radius(), 0, tuning.radius())
                .expandTowards(0, tuning.height(), 0)
                .expandTowards(0, -LairGround.UNDER, 0);
    }

    /** Lays the lair that the clearing whose low corner chunk is {@code corner} makes; empty when it makes none. */
    // test-seam: a test lays one where it reads the ground, without a world's one lair being set
    public static Optional<LairData.Lair> lay(ServerLevel level, ChunkPos corner) {
        return look(level, corner) instanceof LairGround.Look.Fits fits
                ? Optional.of(lay(level, fits.plan()))
                : Optional.empty();
    }

    /**
     * Lays the floor and sets the Nervium on it, all in the tick in which the ground was read: no stop of the server
     * leaves half of it, and no crew has dug or built there since.
     */
    private static LairData.Lair lay(ServerLevel level, LairGround.Plan plan) {
        for (BlockPos at : plan.floor()) {
            level.setBlock(at, LairGround.skin(at), Block.UPDATE_ALL);
        }
        level.setBlock(plan.nervium(), LayerBlocks.NERVIUM_NODE.defaultBlockState(), Block.UPDATE_ALL);
        int radius = GreatListenerTuning.DEFAULT.lair().radius();
        LightSync.holdSendUntilLit(
                level, plan.middle().offset(-radius, -1, -radius), plan.middle().offset(radius, 0, radius));
        return new LairData.Lair(GlobalPos.of(level.dimension(), plan.middle()), plan.feet(), plan.nervium());
    }

    /** Lays the world's one lair. */
    private static void settle(ServerLevel level, LairGround.Plan plan) {
        LairData.set(level.getServer(), lay(level, plan));
        CHOICES.remove(level);
        DeepCharter.LOGGER.info(
                "The Great Listener's lair is at {}, on a floor of {} cells",
                plan.middle().toShortString(),
                plan.floor().size());
    }
}
