package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.colony.plinth.FindSets;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.EchoedBlocks;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.scanner.SurveyMarks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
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
            return level == other.level
                    && along == other.along
                    && pod == other.pod
                    && tier == other.tier
                    && origin.get(across) == other.origin.get(across);
        }
    }

    private static final class Last {
        private Optional<Body> body = Optional.empty();
        private Optional<Pose> pose = Optional.empty();
        private long scannedAt;
        private Optional<Scan> scan = Optional.empty();

        private final ExploredSight sight = new ExploredSight();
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

    private static boolean counts(ServerPlayer player) {
        return !player.isSpectator()
                && (LayerChain.isCampaign(player.level())
                        || LayerChain.bandAt(player.level(), player.getBlockY()).isPresent());
    }

    private static void tick(MinecraftServer server) {
        work = new Work(0, 0);
        int boxes = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Last last = LAST.get(player);
            boxes += last != null && counts(player) && last.scan.orElse(null) instanceof BoxScan ? 1 : 0;
        }
        int boxBudget = Math.max(1, BOX_BUDGET / Math.max(1, boxes));
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ExploredMaps.readable(server, player.getUUID()).ifPresent(map -> {
                long now = player.level().getGameTime();
                if (counts(player)) {
                    Last last = LAST.computeIfAbsent(player, any -> new Last());
                    body(map, player, last, now);
                    // A scan begun now is read from the next tick on, when it is among those the budget is shared by.
                    goOnScanning(map, player, last, boxBudget, now);
                    startScan(player, last, now);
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
        Set<BlockPos> echoes = EchoedBlocks.tallyCells(player.level(), pod);
        last.scan = Optional.of(
                ScannerTuning.DEFAULT.scansAllRound(tier)
                        ? new BoxScan(pose.level(), pose.origin(), tier, echoes)
                        : new SheetScan(
                                pose.level(),
                                pose.origin(),
                                pod.getDirection(),
                                tier,
                                pod.chassis(),
                                SurveyMarks.of(player),
                                FindSets.hasFindPerk(player.level().getServer(), player.getUUID()),
                                echoes));
    }

    /** Whether a pod at {@code pose} is to be scanned, {@code since} ticks after its last scan began. */
    private static boolean isDue(Pose pose, Last last, long since) {
        if (ScannerTuning.DEFAULT.scansAllRound(pose.tier())) {
            // Which way the pod faces is nothing to it.
            boolean stood = last.pose
                    .filter(before -> before.level() == pose.level()
                            && before.pod() == pose.pod()
                            && before.tier() == pose.tier()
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

    /** Reads the next part of the scan under way into the map. */
    private static void goOnScanning(ExploredMap map, ServerPlayer player, Last last, int boxBudget, long now) {
        if (last.scan.isEmpty()) {
            return;
        }
        Scan scan = last.scan.get();
        if (scan.level() != player.level().dimension()) {
            last.scan = Optional.empty();
            return;
        }
        LoadedChunks blocks = new LoadedChunks(player.level());
        work = switch (scan) {
            case SheetScan sheets -> new Work(work.cells() + sheets.goOn(map, blocks, now), work.boxes());
            case BoxScan box -> new Work(work.cells(), work.boxes() + box.goOn(map, blocks, boxBudget, now));
        };
        if (scan.done()) {
            last.scan = Optional.empty();
        }
    }
}
