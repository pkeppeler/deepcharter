package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.colony.mixin.TickClockAccessor;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.surface.SalvageLots;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * Builds the colony once, at world spawn, the first time a server starts with this mod: a flattened pad of
 * {@link ColonyTuning#padSize()} blocks a side with the company town on it, placed from the structure pieces of the
 * {@link ColonyLayout} (ADR 0030, tools/colony/town.py): the square with the Host, the Works and its headframe, the hangar, the
 * Continuity Office, the chapel, the bunkhouse, the offices and the Lamp and Pick, with its phonograph ({@link ColonyPhonograph}). North is -Z.
 *
 * <p>The pad is centred on the world spawn, or on the nearest dry ground if the spawn is in water ({@link #findDryGround}).
 * The pad's ground is the plain's: the surface's regolith, with the packed regolith and rock of its layers scattered on the pad's
 * rim. The land around it is graded to the pad over {@link ColonyTuning#edgeMargin()} blocks ({@link ColonyEdge}), in the same build.
 * Where the ground along a road out of town rises past the pad's level, the road holds the level as a cutting through
 * it until the ground meets it ({@link ColonyRoadCut}), graded in the same once, so a pod drives out of town.
 * Building clears a volume of the pad's size and {@link ColonyTuning#clearHeight()} blocks high: whatever stood there is lost,
 * block displays included, so a build that stopped half way and is built again does not double them.
 *
 * <p>It records the pad's centre and ground before the first block ({@link ColonySite#begin}) and marks the colony finished
 * after the last, so a build that stops half way is built again over the same pad, at the recorded ground. It then sets
 * the world spawn to the Continuity Office, facing its door, and the respawn radius to 0. Vanilla would still put a
 * player on the office roof: {@link ColonySpawns} puts them on its floor.
 *
 * <p>West of the pad it builds the Haul Road (#2200), where the layout has one, and off to one side of it the crashed
 * lander (#471).
 */
public final class ColonyBuilder {
    /** A block set without neighbour updates. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /**
     * What fills the gap under the pad down to the ground: a block a player can dig out, so its drop is obtainable (ADR
     * 0093).
     */
    public static final Block FILL = Blocks.DIRT;

    /** How many blocks under the surface the packed regolith goes before the rock. */
    private static final int LAYER_PACKED = 2;

    /** How many columns of a road's line the cut's plan loads at a time as it reads outward: four chunks. */
    private static final int ROAD_SCAN_STRETCH = 64;

    private final ServerLevel level;
    private final BlockPos centre;
    /** How long grading the edge took, for the log: it loads the margin's chunks. */
    private long gradingNanos;
    /** How long the Haul Road took, for the log: it loads and generates its chunks. */
    private long haulRoadNanos;
    /** How long the crash site took, for the log: it loads and generates its chunks. */
    private long crashNanos;

    /**
     * The road columns the build gave a block, and those it left as they were (fluid, or ground not the surface's), for
     * the log.
     */
    private int roadLaid;

    private int roadSkipped;

    /** Each road cut the build made, for the log. */
    private final List<String> roadCuts = new ArrayList<>();

    private ColonyBuilder(ServerLevel level, BlockPos centre) {
        this.level = level;
        this.centre = centre;
    }

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(ColonyBuilder::buildIfNeeded);
    }

    /**
     * Builds the colony if the world has none finished and its data is readable. Returns whether it built one. A second call,
     * as on a restart, changes nothing.
     */
    public static boolean buildIfNeeded(MinecraftServer server) {
        Optional<ColonySite> site = Colony.readable(server);
        if (site.isEmpty() || site.get().isBuilt()) {
            return false;
        }
        ServerLevel overworld = server.overworld();
        long began = System.nanoTime();
        ColonySite.Placed started = site.get().started().orElseGet(() -> begin(server, overworld, site.get()));
        ColonyBuilder builder = new ColonyBuilder(overworld, started.center());
        // Every attempt starts a build: the displays that an earlier one left in chunks that are not loaded discard
        // themselves when they load.
        ColonyDisplays.readable(server).ifPresent(displays -> displays.beginBuild(started.center()));
        builder.build(site.get(), started);
        site.get()
                .finish(ColonyLayout.read(server)
                        .power()
                        .map(power ->
                                power.buildings().keySet().stream().sorted().toList())
                        .orElse(List.of()));
        ColonySite.Placed placed = site.get().placed().orElseThrow();
        BlockPos office = ColonyAnchor.CONTINUITY_OFFICE.in(placed.anchors());
        server.setRespawnData(
                LevelData.RespawnData.of(Level.OVERWORLD, office, ColonySpawns.OFFICE_DOOR.toYRot(), 0.0F));
        // Players spawn within this many blocks of the world spawn: 0 keeps vanilla's own uses of it at the office.
        server.getGameRules().set(GameRules.RESPAWN_RADIUS, 0, server);
        DeepCharter.LOGGER.info(
                "Built the colony at {} in {} ms, {} ms of it grading the land round the pad, {} ms the Haul Road and {} ms the crashed lander; its roads laid {} blocks and"
                        + " skipped {} columns of fluid or ground not the surface's; road cuts: {}",
                placed.center().toShortString(),
                (System.nanoTime() - began) / 1_000_000,
                builder.gradingNanos / 1_000_000,
                builder.haulRoadNanos / 1_000_000,
                builder.crashNanos / 1_000_000,
                builder.roadLaid,
                builder.roadSkipped,
                builder.roadCuts.isEmpty() ? "none" : builder.roadCuts);
        ColonyEvents.BUILT.invoker().onBuilt(server, placed);
        return true;
    }

    /** Chooses the pad and records it, before any block is set. */
    private static ColonySite.Placed begin(MinecraftServer server, ServerLevel overworld, ColonySite site) {
        // The server's own answer is the default until the first tick; the saved world data is the spawn the
        // world chose.
        LevelData.RespawnData spawn = server.getWorldData().overworldData().getRespawnData();
        BlockPos wanted = new BlockPos(spawn.pos().getX(), 0, spawn.pos().getZ());
        BlockPos centre = findDryGround(overworld, wanted).orElseGet(() -> {
            DeepCharter.LOGGER.error(
                    "No dry ground within {} blocks of the world spawn {} {}: building the colony at the spawn anyway, on water",
                    ColonyTuning.DEFAULT.searchRings() * ColonyTuning.DEFAULT.searchStepChunks() * 16,
                    wanted.getX(),
                    wanted.getZ());
            return wanted;
        });
        long played = overworld.getGameTime();
        if (played > ColonyTuning.DEFAULT.freshWorldTicks()) {
            DeepCharter.LOGGER.warn(
                    "Building the colony in a world that has run for {} ticks: it replaces everything in the {} x {} x {} blocks at {} {}, and levels the ground for the Haul Road far to its west and for the crashed lander in the salvage yard",
                    played,
                    ColonyTuning.DEFAULT.padSize(),
                    ColonyTuning.DEFAULT.padSize(),
                    ColonyTuning.DEFAULT.clearHeight(),
                    centre.getX(),
                    centre.getZ());
        }
        loadPadChunks(overworld, centre);
        BlockPos ground = centre.atY(new ColonyBuilder(overworld, centre).groundAt(centre.getX(), centre.getZ()));
        ColonySite.Placed started =
                new ColonySite.Placed(ground, ColonyLayout.read(server).anchorsAt(ground), false, false, List.of());
        site.begin(started);
        ColonyEvents.BEGUN.invoker().onBegun(server, started);
        return started;
    }

    /**
     * The centre of dry ground nearest to {@code from}, searched in a square spiral in steps of
     * {@link ColonyTuning#searchStepChunks()} chunks up to {@link ColonyTuning#searchRings()} steps out. A centre is dry when
     * its middle, its corners and the middles of its sides have no fluid at the surface. Empty when none is found.
     */
    public static Optional<BlockPos> findDryGround(ServerLevel level, BlockPos from) {
        int step = ColonyTuning.DEFAULT.searchStepChunks() * 16;
        for (int ring = 0; ring <= ColonyTuning.DEFAULT.searchRings(); ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) == ring
                            && isDry(level, from.getX() + dx * step, from.getZ() + dz * step)) {
                        return Optional.of(new BlockPos(from.getX() + dx * step, 0, from.getZ() + dz * step));
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static boolean isDry(ServerLevel level, int x, int z) {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        for (int dx = -half; dx <= half; dx += half) {
            for (int dz = -half; dz <= half; dz += half) {
                // The height of a chunk that is not loaded reads as the floor, so load it first.
                level.getChunk((x + dx) >> 4, (z + dz) >> 4);
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x + dx, z + dz) - 1;
                if (!level.getFluidState(new BlockPos(x + dx, top, z + dz)).isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void loadPadChunks(ServerLevel level, BlockPos centre) {
        forEachPadChunk(level, centre, chunk -> {});
    }

    /**
     * Loads every chunk the box from {@code minX}, {@code minZ} to {@code maxX}, {@code maxZ} touches (block
     * coordinates, inclusive). Each gets the ticket {@code getChunk} would give it before the first is waited for, so
     * the worker threads generate them side by side, where {@code getChunk} alone generates one at a time while the
     * server thread waits (#1297). On the server thread, {@code getChunkFuture} waits for its chunk too.
     */
    private static void loadChunks(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        ticketChunks(level, minX, minZ, maxX, maxZ);
        ChunkPos.rangeClosed(new ChunkPos(minX >> 4, minZ >> 4), new ChunkPos(maxX >> 4, maxZ >> 4))
                .forEach(chunk -> {
                    level.getChunk(chunk.x(), chunk.z());
                    stillBuilding(level.getServer());
                });
    }

    /** The first half of {@link #loadChunks}: asks for the box's chunks and waits for none. */
    private static void ticketChunks(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        ChunkPos.rangeClosed(new ChunkPos(minX >> 4, minZ >> 4), new ChunkPos(maxX >> 4, maxZ >> 4))
                .forEach(chunk -> level.getChunkSource()
                        .addTicket(new Ticket(TicketType.UNKNOWN, ChunkLevel.byStatus(FullChunkStatus.FULL)), chunk));
    }

    /**
     * Tells a dedicated server's watchdog that the build is going on: it stops the server when one tick takes its
     * {@code max-tick-time}, 60 seconds as shipped, and a slow machine takes longer than that to generate the chunks. A
     * build that hangs on one chunk is still stopped.
     */
    private static void stillBuilding(MinecraftServer server) {
        ((TickClockAccessor) server).deepcharter$setNextTickTimeNanos(Util.getNanos());
    }

    private static void forEachPadChunk(ServerLevel level, BlockPos centre, Consumer<LevelChunk> action) {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        for (int chunkX = (centre.getX() - half) >> 4; chunkX <= (centre.getX() + half - 1) >> 4; chunkX++) {
            for (int chunkZ = (centre.getZ() - half) >> 4; chunkZ <= (centre.getZ() + half - 1) >> 4; chunkZ++) {
                action.accept(level.getChunk(chunkX, chunkZ));
                stillBuilding(level.getServer());
            }
        }
    }

    private void build(ColonySite site, ColonySite.Placed started) {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        loadPadChunks(level, centre);
        ColonyLayout layout = ColonyLayout.read(level.getServer());
        Map<ColonyAnchor, BlockPos> anchors = layout.anchorsAt(centre);
        if (!anchors.equals(started.anchors())) {
            throw new IllegalStateException(
                    "the colony's layout changed since its build began: " + started.anchors() + " became " + anchors
                            + ". A world whose colony build stopped under an older layout cannot finish it: start a new world, or delete the world's data/deepcharter/colony.dat so the colony is placed again");
        }
        Optional<HaulRoadPlan> haul = haulRoadPlan(layout);
        // The Haul Road paves its own side of the pad and is level its whole length, so that side's road is left out.
        List<ColonyRoad> roads = layout.roads().stream()
                .filter(road ->
                        haul.filter(plan -> plan.road().out() == road.out()).isEmpty())
                .toList();
        if (!started.edgeGraded()) {
            // Once: the grade reads the natural ground, which a second grade would find already graded.
            long began = System.nanoTime();
            ColonyEdge.Margins margins = gradeEdges();
            // The road cuts read the graded ground, so they are part of the same once.
            for (ColonyRoad road : roads) {
                cut(road, margins.of(road.out()).width())
                        .ifPresent(cut ->
                                roadCuts.add(road.out() + " " + cut.length() + " long, " + cut.depth() + " deep"));
            }
            gradingNanos = System.nanoTime() - began;
            crashSitePlan(layout).ifPresent(plan -> chooseCrashSite(plan, margins, haul));
            site.gradedEdge();
        }
        flatten(
                centre.getX() - half,
                centre.getZ() - half,
                centre.getX() + half - 1,
                centre.getZ() + half - 1,
                centre.getY());
        layout.pieces().forEach(piece -> piece.place(level, centre));
        terminals(layout, anchors);
        for (ColonyRoad road : roads) {
            RoadLaid laid = layRoad(level, centre, road);
            roadLaid += laid.laid();
            roadSkipped += laid.skipped();
        }
        set(ColonyPhonograph.position(anchors), ColonyPhonograph.state());
        long beganRoad = System.nanoTime();
        haul.ifPresent(this::haulRoad);
        haulRoadNanos = System.nanoTime() - beganRoad;
        long beganCrash = System.nanoTime();
        crashSitePlan(layout).ifPresent(this::buildCrashSite);
        crashNanos = System.nanoTime() - beganCrash;
        // The pad's chunks are loaded already, so the Conduit's overworld part is set now and not when they load.
        forEachPadChunk(level, centre, chunk -> Conduit.place(level, chunk, started, LayerChain.SURFACE));
    }

    /** The Haul Road this build makes, if any. */
    // test-seam: test/mixin/ColonyRoadSkipMixin leaves it out of client GameTest worlds
    private static Optional<HaulRoadPlan> haulRoadPlan(ColonyLayout layout) {
        return layout.haulRoad();
    }

    /** The crash site this build makes, if any. */
    // test-seam: test/mixin/ColonyRoadSkipMixin leaves it out of client GameTest worlds, as the Haul Road
    private static Optional<CrashSitePlan> crashSitePlan(ColonyLayout layout) {
        return layout.crashSite();
    }

    /**
     * Chooses where the crashed lander and the mast lie (#471), clear of the land just graded round the pad, and saves
     * it. A level with no yard (a superflat) has none.
     */
    private void chooseCrashSite(CrashSitePlan plan, ColonyEdge.Margins margins, Optional<HaulRoadPlan> haul) {
        if (!SalvageLots.hasYard(level)) {
            return;
        }
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        int minX = centre.getX() - half - margins.west().width();
        int minZ = centre.getZ() - half - margins.north().width();
        int road = centre.getZ()
                + haul.map(HaulRoadPlan::road)
                        .map(line -> (line.low() + line.high()) / 2)
                        .orElse(0);
        BoundingBox graded = new BoundingBox(minX, 0, minZ, minX + margins.sizeX() - 1, 0, minZ + margins.sizeZ() - 1);
        Optional<CrashSite> chosen = CrashSite.choose(
                plan,
                level.dimension(),
                centre,
                graded,
                road,
                (x, z) -> graded.intersects(x, z, x, z) ? groundAt(x, z) : generatedGround(x, z));
        if (chosen.isEmpty()) {
            DeepCharter.LOGGER.error("No place in the salvage yard for the crashed lander: the pad is at {}", centre);
        }
        chosen.ifPresent(CrashSiteData.get(level.getServer())::choose);
    }

    /**
     * Levels the crash site's ground, once, and sets its pieces down. Building it again, after a build that stopped
     * half way, sets the same blocks.
     */
    private void buildCrashSite(CrashSitePlan plan) {
        CrashSiteData data = CrashSiteData.get(level.getServer());
        if (data.site().isEmpty()) {
            return;
        }
        CrashSite site = data.site().orElseThrow();
        if (!data.levelled()) {
            levelAreas(site.areas(), site.foot().getY());
            data.levelledLand();
        }
        setDown(plan, site);
        DeepCharter.LOGGER.info("The crashed lander lies at {}", site.foot().toShortString());
    }

    private void setDown(CrashSitePlan plan, CrashSite site) {
        plan.pieces().forEach(piece -> piece.place(level, site.foot(), site.mirror()));
    }

    /** Levels the ground of {@code site} and sets the wreck down there, for a pad centred at {@code centre}. */
    // test-seam: CrashedLanderTest builds one in the sample world; the flat test world has no yard for one
    public static void crash(ServerLevel level, BlockPos centre, CrashSitePlan plan, CrashSite site) {
        ColonyBuilder builder = new ColonyBuilder(level, centre);
        builder.levelAreas(site.areas(), site.foot().getY());
        builder.setDown(plan, site);
    }

    /** The Y of the ground the generator makes at X and Z, read without generating the chunk. */
    private int generatedGround(int x, int z) {
        return level.getChunkSource()
                        .getGenerator()
                        .getBaseHeight(
                                x,
                                z,
                                Heightmap.Types.WORLD_SURFACE_WG,
                                level,
                                level.getChunkSource().randomState())
                - 1;
    }

    /**
     * The Haul Road (#2200): the ground under its stops and along it levelled to the pad's height, its paving laid, the
     * old shaft dug and its vein filled, its pieces placed and the road head's terminal stood. Building it again, after
     * a build that stopped half way, sets the same blocks.
     */
    private void haulRoad(HaulRoadPlan plan) {
        HaulRoad stops = plan.stopsAt(centre);
        HaulRoadData data = HaulRoadData.get(level.getServer());
        if (!data.graded()) {
            // Once, as the pad's edge: a second grade would read the first build's own blocks as ground.
            levelAreas(plan.areas().stream().map(box -> box.at(centre)).toList(), centre.getY());
            data.gradedLand();
        }
        RoadLaid laid = layRoad(level, centre, plan.road());
        roadLaid += laid.laid();
        roadSkipped += laid.skipped();
        BlockPos.betweenClosedStream(stops.pit()).forEach(pos -> set(pos, Blocks.AIR.defaultBlockState()));
        BlockState ore = OreRegistry.block(OreType.IRONIUM).defaultBlockState();
        BlockPos.betweenClosedStream(stops.veinBox()).forEach(pos -> set(pos, ore));
        // The pieces after the pit, whose ladder and lamp stand in it.
        plan.pieces().forEach(piece -> piece.place(level, centre));
        setTerminal(
                stops.terminal().pos(),
                ContractTerminal.TYPE
                        .block()
                        .defaultBlockState()
                        .setValue(
                                BlockStateProperties.HORIZONTAL_FACING,
                                stops.terminal().facing()));
        data.built(stops);
    }

    /**
     * Levels every column of {@code areas} to {@code y} and slopes the land round them to meet it, a block a
     * column at the steepest, as far as {@link ColonyTuning#haulRoadBank()} blocks out. The pad itself is left alone. A
     * column that holds fluid is left as it is. The height is absolute, so doing it again changes nothing.
     */
    private void levelAreas(List<BoundingBox> areas, int y) {
        int bank = ColonyTuning.DEFAULT.haulRoadBank();
        BoundingBox all = BoundingBox.encapsulatingBoxes(areas).orElseThrow();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Every stretch of the road is asked for first, so the worker threads generate them side by side. Each is only
        // as wide as the areas it reaches: one width for the whole road would generate chunks that nothing changes.
        List<BoundingBox> stretches = new ArrayList<>();
        for (int from = all.minX() - bank; from <= all.maxX() + bank; from += ROAD_SCAN_STRETCH) {
            int low = from;
            int to = Math.min(from + ROAD_SCAN_STRETCH - 1, all.maxX() + bank);
            BoundingBox.encapsulatingBoxes(areas.stream()
                            .filter(area -> area.maxX() + bank >= low && area.minX() - bank <= to)
                            .toList())
                    .ifPresent(near ->
                            stretches.add(new BoundingBox(low, y, near.minZ() - bank, to, y, near.maxZ() + bank)));
        }
        stretches.forEach(box -> ticketChunks(level, box.minX() - 1, box.minZ() - 1, box.maxX() + 1, box.maxZ() + 1));
        for (BoundingBox box : stretches) {
            loadChunks(level, box.minX() - 1, box.minZ() - 1, box.maxX() + 1, box.maxZ() + 1);
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    levelColumn(pos, areas, y, x, z);
                }
            }
        }
    }

    /** One column of {@link #levelAreas}. */
    private void levelColumn(BlockPos.MutableBlockPos pos, List<BoundingBox> areas, int y, int x, int z) {
        int bank = ColonyTuning.DEFAULT.haulRoadBank();
        int apart = apart(areas, x, z);
        if (apart > bank || onPad(x, z)) {
            return;
        }
        int natural = groundAt(x, z);
        int target = Math.clamp(natural, y - apart, y + apart);
        // Off an area, a column already within reach keeps what stands on it.
        if (apart > 0 && target == natural) {
            return;
        }
        int surface = Math.min(level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), level.getMaxY() + 1);
        if (!holdsFluid(x, z, natural + 1, surface - 1)) {
            blendColumn(pos, x, z, natural, target, surface, distanceFromPad(x, z));
        }
    }

    /** How many blocks the column at {@code x}, {@code z} is from the nearest area, along the longer side: 0 in one. */
    static int apart(List<BoundingBox> areas, int x, int z) {
        int least = Integer.MAX_VALUE;
        for (BoundingBox area : areas) {
            int across = Math.max(Math.max(area.minX() - x, x - area.maxX()), 0);
            int along = Math.max(Math.max(area.minZ() - z, z - area.maxZ()), 0);
            least = Math.min(least, Math.max(across, along));
        }
        return least;
    }

    /**
     * Every registered terminal type that has an anchor stands on the ground there, both halves, facing as the layout
     * says.
     */
    private void terminals(ColonyLayout layout, Map<ColonyAnchor, BlockPos> anchors) {
        for (TerminalType type : TerminalTypes.all()) {
            ColonyAnchor.forTerminal(type)
                    .ifPresent(anchor -> setTerminal(
                            anchor.in(anchors),
                            type.block()
                                    .defaultBlockState()
                                    .setValue(BlockStateProperties.HORIZONTAL_FACING, layout.facing(anchor))));
        }
    }

    /** Levels {@code areas} as the Haul Road's build does, round a pad centred at {@code centre}. */
    // test-seam: HaulRoadTest shapes a rise, a dip and a stalk first; the flat test world's road has none to level
    public static void level(ServerLevel level, BlockPos centre, List<BoundingBox> areas) {
        new ColonyBuilder(level, centre).levelAreas(areas, centre.getY());
    }

    /** The columns of a road {@link #layRoad} gave a block, and those it left as they were. */
    public record RoadLaid(int laid, int skipped) {}

    /**
     * Lays {@code road} past the pad's edge of the colony whose pad is centred at {@code centre} (#1908, ADR 0146):
     * each column {@link ColonyRoad#kind} gives a plate or a bed has its ground block replaced, so the road lies on the
     * graded ground, or on the natural ground past the margin, and never floats. A column whose surface is fluid, or
     * whose ground is not the surface's own (a crate, a stalk's footing, anything a player or a feature put there), is
     * left as it is and counted as skipped. Laying it again (a build that stopped half way) sets the same blocks.
     */
    public static RoadLaid layRoad(ServerLevel level, BlockPos centre, ColonyRoad road) {
        int pad = ColonyTuning.DEFAULT.padSize();
        long seed = level.getSeed();
        int nearX = centre.getX() + road.x(pad, 1, road.low() - 1);
        int nearZ = centre.getZ() + road.z(pad, 1, road.low() - 1);
        int farX = centre.getX() + road.x(pad, road.length(), road.high() + 1);
        int farZ = centre.getZ() + road.z(pad, road.length(), road.high() + 1);
        loadChunks(level, Math.min(nearX, farX), Math.min(nearZ, farZ), Math.max(nearX, farX), Math.max(nearZ, farZ));
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int laid = 0;
        int skipped = 0;
        for (int beyond = 1; beyond <= road.length(); beyond++) {
            for (int at = road.low() - 1; at <= road.high() + 1; at++) {
                int x = centre.getX() + road.x(pad, beyond, at);
                int z = centre.getZ() + road.z(pad, beyond, at);
                @Nullable
                BlockState block = switch (road.kind(seed, x, z, beyond, at)) {
                    case PLATE -> ColonyKit.CONCRETE_FOOTING.defaultBlockState();
                    case BED -> SurfaceBlocks.REGOLITH_PACKED.defaultBlockState();
                    case NONE -> null;
                };
                if (block == null) {
                    continue;
                }
                if (placeRoadBlock(level, pos, x, z, block)) {
                    laid++;
                } else {
                    skipped++;
                }
            }
        }
        return new RoadLaid(laid, skipped);
    }

    /**
     * Replaces the ground block of the column at {@code x}, {@code z} with {@code block}, unless it holds fluid or its
     * ground is not the surface's own ({@link #isRoadGround}). Whether it did.
     */
    private static boolean placeRoadBlock(
            ServerLevel level, BlockPos.MutableBlockPos pos, int x, int z, BlockState block) {
        pos.set(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, z);
        if (!level.getFluidState(pos).isEmpty() || !isRoadGround(level.getBlockState(pos))) {
            return false;
        }
        if (!level.getBlockState(pos).equals(block)) {
            level.setBlock(pos, block, FLAGS);
        }
        return true;
    }

    /** Whether a road may replace this ground block: the surface's own, or the road's, laid by an earlier try. */
    private static boolean isRoadGround(BlockState state) {
        return state.is(SurfaceBlocks.REGOLITH)
                || state.is(SurfaceBlocks.REGOLITH_PACKED)
                || state.is(SurfaceBlocks.REGOLITH_ROCK)
                || state.is(SurfaceBlocks.OCHRE_REGOLITH)
                || state.is(SurfaceBlocks.BASALT_OUTCROP)
                || state.is(ColonyKit.CONCRETE_FOOTING);
    }

    /** The Y of the ground at X and Z: the highest block that is not air, water, foliage or a tree. */
    private int groundAt(int x, int z) {
        BlockPos.MutableBlockPos pos =
                new BlockPos.MutableBlockPos(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), z);
        while (pos.getY() > level.getMinY() && !isGround(level.getBlockState(pos))) {
            pos.move(Direction.DOWN);
        }
        return pos.getY();
    }

    private static boolean isGround(BlockState state) {
        return !state.isAir()
                && state.getFluidState().isEmpty()
                && !state.canBeReplaced()
                && !state.is(BlockTags.LEAVES)
                && !state.is(BlockTags.LOGS);
    }

    /** The natural ground height of a column, which loads its chunk. */
    private int naturalGround(int x, int z) {
        level.getChunk(x >> 4, z >> 4);
        return groundAt(x, z);
    }

    /**
     * Grades the land around the pad to the pad's ground: each column of the margins is cut or filled to the height {@link ColonyEdge}
     * gives it, topped with the surface block it had (the plain's regolith, the mesa's ochre, the basalt) and scattered with the
     * packed regolith and rock of the layers under it, thickest by the pad. Whatever stood above the new ground, trees included,
     * goes. A column that holds fluid is left as it is, and any fluid that would border the air of a cleared cell is sealed with rock
     * first, with no update, so nothing flows into the cut.
     */
    private ColonyEdge.Margins gradeEdges() {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        int minX = centre.getX() - half;
        int minZ = centre.getZ() - half;
        // Every grade reads the least margin, so it is loaded early; the final grid's box below covers the rest.
        int least = ColonyTuning.DEFAULT.edgeMargin();
        loadChunks(level, minX - least, minZ - least, minX + 2 * half - 1 + least, minZ + 2 * half - 1 + least);
        ColonyEdge.Margins margins = ColonyEdge.margins(
                centre.getY(), minX, minZ, minX + 2 * half - 1, minZ + 2 * half - 1, this::naturalGround);
        int originX = minX - margins.west().width();
        int originZ = minZ - margins.north().width();
        int sizeX = margins.sizeX();
        int sizeZ = margins.sizeZ();
        loadChunks(level, originX - 1, originZ - 1, originX + sizeX, originZ + sizeZ);
        int[][] natural = new int[sizeX][sizeZ];
        for (int i = 0; i < sizeX; i++) {
            for (int j = 0; j < sizeZ; j++) {
                natural[i][j] = naturalGround(originX + i, originZ + j);
            }
        }
        Grade grade = new Grade(
                originX,
                originZ,
                ColonyEdge.heights(natural, margins, originX, originZ, centre.getY()),
                new int[sizeX][sizeZ],
                new boolean[sizeX][sizeZ]);
        for (int i = 0; i < sizeX; i++) {
            for (int j = 0; j < sizeZ; j++) {
                if (!onPad(originX + i, originZ + j)) {
                    grade.surface()[i][j] = Math.min(
                            level.getHeight(Heightmap.Types.WORLD_SURFACE, originX + i, originZ + j),
                            level.getMaxY() + 1);
                    grade.wet()[i][j] =
                            holdsFluid(originX + i, originZ + j, natural[i][j] + 1, grade.surface()[i][j] - 1);
                }
            }
        }
        sealFluid(grade, half);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < sizeX; i++) {
            for (int j = 0; j < sizeZ; j++) {
                int x = originX + i;
                int z = originZ + j;
                if (!onPad(x, z) && !grade.wet()[i][j]) {
                    blendColumn(
                            pos,
                            x,
                            z,
                            natural[i][j],
                            grade.ground()[i][j],
                            grade.surface()[i][j],
                            distanceFromPad(x, z));
                }
            }
        }
        return margins;
    }

    /**
     * Cuts the road through the rise in front of it, on the ground as graded (#1915, ADR 0153): the colony whose pad is
     * centred at {@code centre}, a road leaving across a margin {@code margin} blocks wide. The road's columns take the
     * level {@link ColonyRoadCut} plans, and the columns round them are cut or filled to within a block a column of it,
     * each topped and filled as the grade does ({@link #blendColumn}). A column that holds fluid is left as it is, and
     * fluid that would border a cleared cell is sealed with rock first. The road's own columns along the cut get the
     * road's packed regolith bed, and past the road's length a stray plate now and then, so the cut reads as the road's
     * to its end; {@link #layRoad} lays the plates over the bed afterwards. The plan, or empty where the road needs
     * none.
     */
    // test-seam: ColonyRoadTest cuts a hill it shapes west of a pad that is not there; the flat test world's colony has
    // nothing to cut, so the build path never reaches a cut there
    public static Optional<ColonyRoadCut> cutRoad(ServerLevel level, BlockPos centre, ColonyRoad road, int margin) {
        return new ColonyBuilder(level, centre).cut(road, margin);
    }

    private Optional<ColonyRoadCut> cut(ColonyRoad road, int margin) {
        int pad = ColonyTuning.DEFAULT.padSize();
        int[] loadedTo = {0};
        Optional<ColonyRoadCut> planned = ColonyRoadCut.plan(road, centre.getY(), margin, (beyond, at) -> {
            if (beyond > loadedTo[0]) {
                // The plan reads the road's line outward until the ground meets it: a stretch of chunks at a time.
                loadedTo[0] = beyond + ROAD_SCAN_STRETCH - 1;
                loadRoadColumns(road, beyond, loadedTo[0], road.low(), road.high());
            }
            return groundAt(centre.getX() + road.x(pad, beyond, at), centre.getZ() + road.z(pad, beyond, at));
        });
        if (planned.isEmpty()) {
            return planned;
        }
        ColonyRoadCut cut = planned.get();
        int[] box = loadRoadColumns(road, 1, cut.reach(), cut.lowAt(), cut.highAt());
        int originX = box[0];
        int originZ = box[1];
        int sizeX = box[2] - originX + 1;
        int sizeZ = box[3] - originZ + 1;
        int[][] natural = new int[sizeX][sizeZ];
        Grade grade =
                new Grade(originX, originZ, new int[sizeX][sizeZ], new int[sizeX][sizeZ], new boolean[sizeX][sizeZ]);
        for (int beyond = 1; beyond <= cut.reach(); beyond++) {
            for (int at = cut.lowAt(); at <= cut.highAt(); at++) {
                int x = centre.getX() + road.x(pad, beyond, at);
                int z = centre.getZ() + road.z(pad, beyond, at);
                int i = x - originX;
                int j = z - originZ;
                natural[i][j] = groundAt(x, z);
                grade.ground()[i][j] = cut.height(beyond, at, natural[i][j]);
                // A column the cut leaves as it is clears nothing, whatever stands on it.
                grade.surface()[i][j] = grade.ground()[i][j] == natural[i][j]
                        ? natural[i][j] + 1
                        : Math.min(level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), level.getMaxY() + 1);
                grade.wet()[i][j] = holdsFluid(x, z, natural[i][j] + 1, grade.surface()[i][j] - 1);
            }
        }
        sealFluid(grade, pad / 2);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < sizeX; i++) {
            for (int j = 0; j < sizeZ; j++) {
                if (!grade.wet()[i][j] && grade.ground()[i][j] != natural[i][j]) {
                    int x = originX + i;
                    int z = originZ + j;
                    blendColumn(
                            pos,
                            x,
                            z,
                            natural[i][j],
                            grade.ground()[i][j],
                            grade.surface()[i][j],
                            distanceFromPad(x, z));
                }
            }
        }
        long seed = level.getSeed();
        for (int beyond = 1; beyond <= cut.length(); beyond++) {
            for (int at = road.low(); at <= road.high(); at++) {
                int x = centre.getX() + road.x(pad, beyond, at);
                int z = centre.getZ() + road.z(pad, beyond, at);
                boolean stray = beyond > road.length() && ColonyRoad.strayPlate(seed, x, z);
                placeRoadBlock(
                        level,
                        pos,
                        x,
                        z,
                        (stray ? ColonyKit.CONCRETE_FOOTING : SurfaceBlocks.REGOLITH_PACKED).defaultBlockState());
            }
        }
        return planned;
    }

    /**
     * Loads the chunks of a road's columns from {@code fromBeyond} to {@code toBeyond} past the pad's edge and from
     * {@code lowAt} to {@code highAt} across it, and returns their box in world columns: min X, min Z, max X, max Z.
     */
    private int[] loadRoadColumns(ColonyRoad road, int fromBeyond, int toBeyond, int lowAt, int highAt) {
        int pad = ColonyTuning.DEFAULT.padSize();
        int nearX = centre.getX() + road.x(pad, fromBeyond, lowAt);
        int nearZ = centre.getZ() + road.z(pad, fromBeyond, lowAt);
        int farX = centre.getX() + road.x(pad, toBeyond, highAt);
        int farZ = centre.getZ() + road.z(pad, toBeyond, highAt);
        int[] box = {Math.min(nearX, farX), Math.min(nearZ, farZ), Math.max(nearX, farX), Math.max(nearZ, farZ)};
        // One more each way: the fluid seal reads the neighbours of the box's edge.
        loadChunks(level, box[0] - 1, box[1] - 1, box[2] + 1, box[3] + 1);
        return box;
    }

    /** The land around the pad as read before it is graded: the grade's heights, the first free block over each column, and whether it holds fluid. */
    @SuppressWarnings("ArrayRecordComponent") // grids read in place, never compared or hashed
    private record Grade(int originX, int originZ, int[][] ground, int[][] surface, boolean[][] wet) {
        /** The blocks of a column that the grade turns to air, from its lowest to its highest, or null where it clears none. */
        int @Nullable [] cleared(int x, int z) {
            int i = x - originX;
            int j = z - originZ;
            if (i < 0
                    || j < 0
                    || i >= ground.length
                    || j >= ground[0].length
                    || wet[i][j]
                    || surface[i][j] - 1 < ground[i][j] + 1) {
                return null;
            }
            return new int[] {ground[i][j] + 1, surface[i][j] - 1};
        }
    }

    private boolean onPad(int x, int z) {
        return distanceFromPad(x, z) <= 0;
    }

    /** The blocks from the pad's edge, along the longer side of the offset: 0 or less on the pad. */
    private int distanceFromPad(int x, int z) {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        return Math.max(
                Math.max(centre.getX() - half - x, x - (centre.getX() + half - 1)),
                Math.max(centre.getZ() - half - z, z - (centre.getZ() + half - 1)));
    }

    private boolean holdsFluid(int x, int z, int from, int to) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = from; y <= to; y++) {
            if (!level.getBlockState(pos.set(x, y, z)).getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Replaces with rock every fluid block that borders a block the grade or the pad's clearing turns to air. Reads the land before anything is cleared. */
    private void sealFluid(Grade grade, int half) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int padTop = Math.min(centre.getY() + ColonyTuning.DEFAULT.clearHeight(), level.getMaxY());
        for (int i = 0; i < grade.ground().length; i++) {
            for (int j = 0; j < grade.ground()[0].length; j++) {
                int x = grade.originX() + i;
                int z = grade.originZ() + j;
                int @Nullable [] cleared = onPad(x, z) ? padClearedAtEdge(x, z, half, padTop) : grade.cleared(x, z);
                if (cleared != null) {
                    for (Direction side : Direction.Plane.HORIZONTAL) {
                        int @Nullable [] next = onPad(x + side.getStepX(), z + side.getStepZ())
                                ? new int[] {centre.getY() + 1, padTop}
                                : grade.cleared(x + side.getStepX(), z + side.getStepZ());
                        for (int y = cleared[0]; y <= cleared[1]; y++) {
                            pos.set(x + side.getStepX(), y, z + side.getStepZ());
                            if ((next == null || y < next[0] || y > next[1])
                                    && !level.getBlockState(pos).getFluidState().isEmpty()) {
                                set(pos, SurfaceBlocks.REGOLITH_ROCK.defaultBlockState());
                            }
                        }
                    }
                }
            }
        }
    }

    /** The cleared blocks of a pad column on the pad's edge, null inside it: only its outward neighbours can hold fluid that the clearing exposes. */
    private int @Nullable [] padClearedAtEdge(int x, int z, int half, int padTop) {
        boolean edge = x == centre.getX() - half
                || x == centre.getX() + half - 1
                || z == centre.getZ() - half
                || z == centre.getZ() + half - 1;
        return edge ? new int[] {centre.getY() + 1, padTop} : null;
    }

    private void blendColumn(
            BlockPos.MutableBlockPos pos, int x, int z, int natural, int ground, int surface, int outside) {
        BlockState top = scatter(x, z, outside, naturalSurface(level.getBlockState(pos.set(x, natural, z))));
        for (int y = ground + 1; y < surface; y++) {
            set(pos.set(x, y, z), Blocks.AIR.defaultBlockState());
        }
        for (int y = natural + 1; y < ground; y++) {
            set(pos.set(x, y, z), underSurface(ground - y));
        }
        if (ground != natural) {
            for (int y = ground - 1; y >= ground - LAYER_PACKED; y--) {
                set(pos.set(x, y, z), underSurface(ground - y));
            }
        }
        set(pos.set(x, ground, z), top);
    }

    /** The block that tops a column the build grades: its own, when it is one of the surface's, and the plain's regolith when it is not. */
    private static BlockState naturalSurface(BlockState natural) {
        return natural.is(SurfaceBlocks.OCHRE_REGOLITH) || natural.is(SurfaceBlocks.BASALT_OUTCROP)
                ? natural
                : SurfaceBlocks.REGOLITH.defaultBlockState();
    }

    /** The packed regolith just under the surface and the rock under that, as the surface's material rule lays them. */
    private static BlockState underSurface(int depth) {
        return (depth <= LAYER_PACKED ? SurfaceBlocks.REGOLITH_PACKED : SurfaceBlocks.REGOLITH_ROCK)
                .defaultBlockState();
    }

    /**
     * The surface block of a column {@code outside} blocks from the pad's edge (0 or less on the pad's own rim): the given one, or
     * on a share of columns, falling off with the distance, the packed regolith or the rock of the layers under it.
     */
    private static BlockState scatter(int x, int z, int outside, BlockState surface) {
        int margin = ColonyTuning.DEFAULT.edgeMargin();
        int rock = ColonyTuning.DEFAULT.scatterPercent() * Math.max(margin - Math.max(outside, 0), 0) / margin;
        int roll = noise(x, z) % 100;
        if (roll < rock) {
            return SurfaceBlocks.REGOLITH_ROCK.defaultBlockState();
        }
        return roll < rock * ColonyTuning.DEFAULT.scatterPackedFactor()
                ? SurfaceBlocks.REGOLITH_PACKED.defaultBlockState()
                : surface;
    }

    /** Cuts the terrain above {@code ground} away, fills hollows below it, and lays the pad's surface, the plain's regolith. */
    private void flatten(int minX, int minZ, int maxX, int maxZ, int ground) {
        int top = Math.min(ground + ColonyTuning.DEFAULT.clearHeight(), level.getMaxY());
        int bottom = Math.max(ground - ColonyTuning.DEFAULT.fillDepth(), level.getMinY());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // entity-query: clears the displays that are loaded at once; the rest are of an earlier build and discard
        // themselves on load (ColonyDisplays)
        level.getEntitiesOfClass(Display.BlockDisplay.class, new AABB(minX, ground, minZ, maxX + 1, top + 1, maxZ + 1))
                .forEach(Entity::discard);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = ground + 1; y <= top; y++) {
                    set(pos.set(x, y, z), Blocks.AIR.defaultBlockState());
                }
                int fromEdge = Math.min(Math.min(x - minX, maxX - x), Math.min(z - minZ, maxZ - z));
                set(
                        pos.set(x, ground, z),
                        fromEdge < ColonyTuning.DEFAULT.rimWidth()
                                ? scatter(x, z, 0, SurfaceBlocks.REGOLITH.defaultBlockState())
                                : SurfaceBlocks.REGOLITH.defaultBlockState());
                for (int y = ground - 1; y >= bottom && !isGround(level.getBlockState(pos.set(x, y, z))); y--) {
                    set(pos, FILL.defaultBlockState());
                }
            }
        }
    }

    /** The same small number for the same X and Z in every world, so ruins look worn at random but build the same every time. */
    private static int noise(int x, int z) {
        return ((x * 73856093) ^ (z * 19349663)) >>> 8 & 0xFFFF;
    }

    private void setTerminal(BlockPos pos, BlockState lower) {
        if (!level.getBlockState(pos).equals(lower)
                || !level.getBlockState(pos.above()).is(lower.getBlock())) {
            TerminalBlock.place(level, pos, lower, FLAGS);
        }
    }

    private void set(BlockPos pos, BlockState state) {
        if (!level.getBlockState(pos).equals(state)) {
            level.setBlock(pos, state, FLAGS);
        }
    }
}
