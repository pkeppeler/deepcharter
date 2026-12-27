package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.colony.plinth.FindSets;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.EchoedBlocks;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.scanner.SurveyMarks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * Fills each player's {@link ExploredMap} from play, in four ways and no other: what the scanner of the pod they ride
 * shows, the blocks they (or their pod) stand in, the blocks they dig by hand, and the surfaces of open space they can
 * see ({@link ExploredSight}). Every crew member sees the scan, so
 * each remembers it. Only the surface and the layers count, and a spectator, who flies through rock, remembers nothing.
 */
final class ExploredRecorder {
    /** A pod is scanned again at least this often, for what changed round it. */
    static final int RESCAN_TICKS = 20;

    /**
     * A pod that has moved this share of its scan's width is scanned at once. A wide scan costs the most and a few
     * blocks of travel uncover little of it, so it can wait for {@link #RESCAN_TICKS}; tier 1's cannot.
     */
    private static final int MOVED_SHARE = 8;

    /** A pod that scans all round and has not moved since is scanned again this often. */
    private static final int BOX_RESCAN_TICKS = 100;

    /**
     * What all the scans all round the pods together may spend in one tick, in the units of {@link BoxScan#READ_COST},
     * about 1 ms. One pod's box, 800 to 900 cubes, takes 7 seconds the first time and 1.5 once it is known. Five pods
     * at once cost the server the same, and each waits five times as long.
     */
    private static final int BOX_BUDGET = 30;

    /** Kept off the faces of a body, so it stands in no block it only touches. */
    private static final double SKIN = 1.0e-3;

    /** The furthest fall in one tick whose blocks between are filled in; a teleport goes further. */
    private static final int MAX_FALL = 8;

    /** Where each player was when their map was last written; weak, so a player who left is dropped. */
    private static final Map<ServerPlayer, Last> LAST = new WeakHashMap<>();

    /** What this tick's scans have cost so far. */
    private static Work work = new Work(0, 0);

    /** What the last tick's scans all round spent over the budget. */
    private static int boxDebt;

    private static long boxTurns;

    private ExploredRecorder() {}

    /** The {@code cells} of sheets read in one tick, and what the scans all round spent of {@link #BOX_BUDGET}. */
    record Work(int cells, int boxes) {}

    /** What the last tick's scans cost. */
    // test-seam: the test of five pods with the best scanner holds each tick to its limits
    static Work work() {
        return work;
    }

    /** The blocks a body stands in, corner to corner. */
    private record Body(ResourceKey<Level> level, BlockPos min, BlockPos max) {
        /** This and the column it fell or rose through since {@code before}, or this alone after any other move. */
        Body since(Body before) {
            boolean column = level == before.level
                    && min.getX() == before.min.getX()
                    && min.getZ() == before.min.getZ()
                    && max.getX() == before.max.getX()
                    && max.getZ() == before.max.getZ()
                    && Math.abs(min.getY() - before.min.getY()) <= MAX_FALL;
            return column ? new Body(level, BlockPos.min(min, before.min), BlockPos.max(max, before.max)) : this;
        }
    }

    /** Where a pod was scanned, and by which scanner. */
    private record Pose(ResourceKey<Level> level, BlockPos origin, Direction.Axis along, int pod, int tier) {
        /** Whether a scan here shows the same plane as one at {@code other}. */
        boolean samePlane(Pose other) {
            Direction.Axis across = along == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
            return sameScanner(other.level, other.pod, other.tier)
                    && along == other.along
                    && origin.get(across) == other.origin.get(across);
        }

        /** Whether this scan was by the scanner of {@code tier} in the pod {@code pod} in {@code level}. */
        boolean sameScanner(ResourceKey<Level> level, int pod, int tier) {
            return this.level == level && this.pod == pod && this.tier == tier;
        }
    }

    private static final class Last {
        private Optional<Body> body = Optional.empty();
        private Optional<Pose> pose = Optional.empty();
        private long scannedAt;
        private Optional<Scan> scan = Optional.empty();

        /** When their scan all round was last read, as a count of all such turns. */
        private long boxTurn;

        private final ExploredSight sight = new ExploredSight();
    }

    // test-seam: the test of a pilot who gets out asks whether their scan went on
    static boolean isScanning(ServerPlayer player) {
        Last last = LAST.get(player);
        return last != null && last.scan.isPresent();
    }

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(ExploredRecorder::tick);
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, entity) -> {
            if (player instanceof ServerPlayer digger && counts(digger)) {
                ExploredMaps.readable(digger.level().getServer(), digger.getUUID())
                        .ifPresent(map -> stoodIn(map, new LoadedChunks(digger.level()), pos, level.getGameTime()));
            }
        });
    }

    /** Whether {@code player} is where the map goes, and not a spectator. */
    static boolean counts(ServerPlayer player) {
        return !player.isSpectator()
                && (LayerChain.isCampaign(player.level())
                        || LayerChain.bandAt(player.level(), player.getBlockY()).isPresent());
    }

    private static void tick(MinecraftServer server) {
        work = new Work(0, 0);
        scanBoxes(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ExploredMaps.readable(server, player.getUUID()).ifPresent(map -> {
                long now = player.level().getGameTime();
                if (counts(player)) {
                    Last last = LAST.computeIfAbsent(player, any -> new Last());
                    body(map, player, last, now);
                    scanSheets(map, player, last, now);
                    startScan(player, last, now);
                    // light-stops: the server's recorder tick is the only way here, so a test
                    // meets it by watching the map across ticks
                    last.sight.look(map, player, now);
                }
                map.tick(now);
                ExploredMaps.send(player);
            });
        }
    }

    private static void body(ExploredMap map, ServerPlayer player, Last last, long now) {
        Entity body = player.getVehicle() instanceof PodEntity pod ? pod : player;
        AABB box = body.getBoundingBox().deflate(SKIN);
        Body at = new Body(
                player.level().dimension(),
                BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ));
        if (last.body.equals(Optional.of(at))) {
            return;
        }
        Body filled = last.body.map(at::since).orElse(at);
        last.body = Optional.of(at);
        LoadedChunks blocks = new LoadedChunks(player.level());
        for (BlockPos pos : BlockPos.betweenClosed(filled.min(), filled.max())) {
            stoodIn(map, blocks, pos, now);
        }
    }

    /**
     * Remembers {@code pos} as space the player has been in, or the lava it is. A solid block a body
     * overlaps (a slab) is left out, and so is the open air over the ground, unless the player remembers a block there
     * that is now gone.
     */
    private static void stoodIn(ExploredMap map, LoadedChunks blocks, BlockPos pos, long now) {
        BlockState state = blocks.getBlockState(pos);
        ResourceKey<Level> level = blocks.level().dimension();
        if (state.getFluidState().is(FluidTags.LAVA)) {
            map.remember(level, pos, Reading.LAVA, now);
        } else if (Reading.isOpen(state)
                && (!blocks.isSky(pos) || map.at(level, pos).isPresent())) {
            map.remember(level, pos, Reading.VISITED, now);
        }
    }

    private static void startScan(ServerPlayer player, Last last, long now) {
        if (last.scan.isPresent() || !(player.getVehicle() instanceof PodEntity pod)) {
            return;
        }
        int tier = PodComponents.effectiveTier(pod, ComponentTrack.SCANNER);
        long since = Math.abs(now - last.scannedAt);
        if (tier == 0 || since < ScannerTuning.DEFAULT.rescanTicks()) {
            return;
        }
        Pose pose = new Pose(
                player.level().dimension(),
                pod.blockPosition(),
                pod.getDirection().getAxis(),
                pod.getId(),
                tier);
        if (!isDue(pose, last, since)) {
            return;
        }
        last.pose = Optional.of(pose);
        last.scannedAt = now;
        last.scan = Optional.of(
                ScannerTuning.DEFAULT.scansAllRound(tier)
                        ? new BoxScan(pose.level(), pose.origin(), tier)
                        : new SheetScan(
                                pose.origin(),
                                pod.getDirection(),
                                tier,
                                pod.chassis(),
                                SurveyMarks.of(player),
                                FindSets.hasFindPerk(player.level().getServer(), player.getUUID()),
                                EchoedBlocks.tallyCells(player.level(), pod)));
    }

    /** Whether a pod at {@code pose} is to be scanned, {@code since} ticks after its last scan began. */
    private static boolean isDue(Pose pose, Last last, long since) {
        if (ScannerTuning.DEFAULT.scansAllRound(pose.tier())) {
            // Which way the pod faces is nothing to it.
            boolean stood = last.pose
                    .filter(before -> before.sameScanner(pose.level(), pose.pod(), pose.tier())
                            && before.origin().equals(pose.origin()))
                    .isPresent();
            return since >= (stood ? BOX_RESCAN_TICKS : RESCAN_TICKS);
        }
        boolean covered = last.pose
                .filter(pose::samePlane)
                .filter(before -> before.origin().distManhattan(pose.origin()) * MOVED_SHARE
                        < ScannerTuning.DEFAULT.area(pose.tier()).columns())
                .isPresent();
        return !covered || since >= RESCAN_TICKS;
    }

    /**
     * The scan on its way into the map of {@code player}, or empty. One is dropped when they no longer ride the pod it
     * was begun in, with the scanner it was begun with: what changes round that pod is no longer theirs to see.
     */
    private static Optional<Scan> underWay(ServerPlayer player, Last last) {
        if (last.scan.isEmpty()) {
            return last.scan;
        }
        boolean aboard = player.getVehicle() instanceof PodEntity pod
                && last.pose
                        .filter(pose -> pose.sameScanner(
                                player.level().dimension(),
                                pod.getId(),
                                PodComponents.effectiveTier(pod, ComponentTrack.SCANNER)))
                        .isPresent();
        if (!aboard) {
            last.scan = Optional.empty();
            last.pose = Optional.empty();
        }
        return last.scan;
    }

    /** Reads the next columns of the sheets under way into the map. */
    private static void scanSheets(ExploredMap map, ServerPlayer player, Last last, long now) {
        if (underWay(player, last).orElse(null) instanceof SheetScan sheets) {
            work = new Work(work.cells() + sheets.goOn(map, new LoadedChunks(player.level()), now), work.boxes());
            if (sheets.done()) {
                last.scan = Optional.empty();
            }
        }
    }

    /** A player whose pod scans all round, and what it needs. */
    private record Turn(ServerPlayer player, PodEntity pod, ExploredMap map, Last last, BoxScan box) {}

    /**
     * Reads the next cubes of every scan all round under way, no more than {@link #BOX_BUDGET} for all of them. Those
     * read the longest ago go first, so with more of them than the budget reaches each still gets its turn. The last
     * may spend a little over, to finish a cube, and the next tick has that much less.
     */
    private static void scanBoxes(MinecraftServer server) {
        List<Turn> turns = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Last last = LAST.get(player);
            if (last != null
                    && counts(player)
                    && underWay(player, last).orElse(null) instanceof BoxScan box
                    && player.getVehicle() instanceof PodEntity pod) {
                ExploredMaps.readable(server, player.getUUID())
                        .ifPresent(map -> turns.add(new Turn(player, pod, map, last, box)));
            }
        }
        turns.sort(Comparator.comparingLong(turn -> turn.last().boxTurn));
        int left = BOX_BUDGET - boxDebt;
        int share = Math.max(1, BOX_BUDGET / Math.max(1, turns.size()));
        int spent = 0;
        for (Turn turn : turns) {
            if (spent >= left) {
                break;
            }
            ServerLevel level = turn.player().level();
            // A box takes seconds, in which a Tally walks on.
            Set<BlockPos> echoes = EchoedBlocks.tallyCells(level, turn.pod());
            spent += turn.box()
                    .goOn(
                            turn.map(),
                            new LoadedChunks(level),
                            echoes,
                            Math.min(share, left - spent),
                            level.getGameTime());
            turn.last().boxTurn = ++boxTurns;
            if (turn.box().done()) {
                turn.last().scan = Optional.empty();
            }
        }
        boxDebt = Math.max(0, spent - left);
        work = new Work(work.cells(), spent);
    }
}
