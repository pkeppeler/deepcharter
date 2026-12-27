package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.terminal.TerminalActivity;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws the town's power on its blocks: every lamp, glowing panel, lit sign and dim glow the layout names is out while
 * there is none, and comes on outward from the breaker when the fuse goes in. A {@link Building}'s blocks also wait for
 * its own fuse, and come on outward from its own breaker. It stands the gate breaker and the fuse box, and each
 * building's breaker, shutter and terminal, in a colony built before them too.
 *
 * <p>It keeps no state of its own. Whether a block is lit follows from {@link TownPower} and {@link BuildingPower}, the
 * block's distance from the breaker and the game time, so a relog, an unloaded chunk or a restart half way through the
 * lighting all end with the town lit: a chunk that loads is drawn again on the next tick.
 */
public final class TownLights {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** Columns east along the road a breaker or fuse box may stand, when something a player built is in the way. */
    private static final int ROOM_ALONG = 24;

    /**
     * The rows it may stand in, from the layout's row on the road's south verge: that verge, then the north one across
     * the road's five blocks. The row one north of the layout's holds a breaker stood before #2253.
     */
    private static final int[] ROWS = {0, 1, 2, -1, -7, -8, -9, -10};

    /** How far from the layout's cell a building's breaker may stand, and its terminal inside its room. */
    private static final int SITE_REACH = 4;

    private static final int ROOM_REACH = 2;

    private static final Logger LOGGER = LoggerFactory.getLogger(TownLights.class);

    /**
     * One switched block, in the world, and how far it is from the breaker that lights it: the gate's, or its
     * building's own.
     */
    private record Light(BlockPos pos, Block block, Optional<Building> building, double distance) {}

    /** A building's parts in the world. */
    record Site(BlockPos breaker, Direction facing, List<BlockPos> door, Optional<BlockPos> terminal) {}

    /** The colony's switched blocks, nearest their breaker first. */
    private record Plan(
            BlockPos breaker, BlockPos fuseRack, int glowLevel, List<Light> lights, Map<Building, Site> sites) {
        /** The distance to the farthest block {@code of} lights: the town's own, or a building's. */
        double reach(Optional<Building> of) {
            return lights.stream()
                    .filter(light -> light.building().equals(of))
                    .mapToDouble(Light::distance)
                    .max()
                    .orElse(0);
        }
    }

    /** The saved state the drawing follows. */
    private record State(TownPower town, BuildingPower buildings) {
        static State of(MinecraftServer server) {
            return new State(TownPower.get(server), BuildingPower.get(server));
        }
    }

    /** Read from the layout once per server: it is data, and the colony never moves. */
    private static @Nullable Plan plan;

    /** True once a layout with no town to power has been read, so it is not read again every tick. */
    private static boolean unpowerable;

    private static final Set<ChunkPos> STALE = new LinkedHashSet<>();

    private TownLights() {}

    static void init() {
        ColonyEvents.BUILT.register((server, colony) -> standAndDraw(server));
        ServerLifecycleEvents.SERVER_STARTED.register(TownLights::standAndDraw);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            plan = null;
            unpowerable = false;
            STALE.clear();
        });
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, newChunk) -> {
            if (level.dimension() == Level.OVERWORLD) {
                STALE.add(chunk.getPos());
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(TownLights::tick);
        TerminalEvents.POWERED.register((server, player) -> slam(server));
        BuildingEvents.WOKE.register((server, building, player) -> slam(server, building, player));
    }

    /**
     * How long the light takes to run from the gate breaker to the farthest block of the town, in ticks. Zero before
     * the colony is built.
     */
    // test-seam: TownPowerTest waits it out
    public static int lightingTicks(MinecraftServer server) {
        return plan(server).map(found -> ticksTo(found.reach(Optional.empty()))).orElse(0);
    }

    /** Where the breaker stands, or empty before the colony is built. */
    // test-seam: M2SliceScenario and the TownPower tests stand at it
    public static Optional<BlockPos> breaker(MinecraftServer server) {
        return plan(server).map(Plan::breaker);
    }

    /** Where the fuse box stands, or empty before the colony is built. */
    // test-seam: TownPowerTest takes the fuse there
    public static Optional<BlockPos> fuseRack(MinecraftServer server) {
        return plan(server).map(Plan::fuseRack);
    }

    /** Where {@code building}'s breaker stands, or empty before the colony is built or where its layout names none. */
    // const-param: every building has a breaker; the objective line points at the Pay Office's so far
    public static Optional<BlockPos> breaker(MinecraftServer server, Building building) {
        return site(server, building).map(Site::breaker);
    }

    static Optional<Site> site(MinecraftServer server, Building building) {
        return plan(server).map(found -> found.sites().get(building));
    }

    /** The building whose breaker stands at {@code pos}. */
    static Optional<Building> buildingWithBreaker(MinecraftServer server, BlockPos pos) {
        return siteWhere(server, site -> site.breaker().equals(pos));
    }

    /** The building whose doorway holds {@code pos}. */
    static Optional<Building> buildingWithDoor(MinecraftServer server, BlockPos pos) {
        return siteWhere(server, site -> site.door().contains(pos));
    }

    private static Optional<Building> siteWhere(MinecraftServer server, Predicate<Site> matches) {
        return plan(server)
                .flatMap(found -> found.sites().entrySet().stream()
                        .filter(entry -> matches.test(entry.getValue()))
                        .map(Map.Entry::getKey)
                        .findFirst());
    }

    /** Forgets the plan, so the next ask reads which buildings stand again. */
    // test-seam: BuildingTest plans a colony saved before a building
    public static void replan() {
        plan = null;
        unpowerable = false;
    }

    /** Plans the colony from {@code power} in place of the world's layout, until the next {@link #replan()}. */
    // test-seam: BuildingTest plans a layout that marks no house as standing before
    public static void replan(MinecraftServer server, ColonyLayout.Power power) {
        replan();
        Colony.placed(server).ifPresent(colony -> plan = planned(server, colony.center(), power));
    }

    /** Whether the power is on and its light has reached the farthest block. It follows from the saved time. */
    public static boolean lit(MinecraftServer server) {
        TownPower power = TownPower.get(server);
        return power.isReadable() && reached(power, server.overworld().getGameTime(), () -> lightingTicks(server));
    }

    /** Whether {@code light} is on at game time {@code now}. */
    private static boolean reached(Plan found, State state, long now, Light light) {
        if (light.building().isEmpty()) {
            return reached(state.town(), now, () -> ticksTo(light.distance()));
        }
        Building building = light.building().get();
        Site site = Objects.requireNonNull(found.sites().get(building), "a building's light has its site");
        return state.town().powered() && awakeFor(state, now, building, rollTicks(site) + ticksTo(light.distance()));
    }

    /** Whether the shutter has left the doorway's cell {@code cell}, counted from the bottom. */
    private static boolean rolledUp(State state, long now, Building building, int cell) {
        return awakeFor(state, now, building, liftTick(cell));
    }

    /** Whether {@code building} is awake and its fuse went in {@code ticks} ago, or before a time was saved. */
    private static boolean awakeFor(State state, long now, Building building, int ticks) {
        return state.buildings().awake(building)
                && state.buildings()
                        .since(building)
                        .map(since -> now - since >= ticks)
                        .orElse(true);
    }

    /** The tick after the fuse at which the shutter leaves {@code cell}. */
    private static int liftTick(int cell) {
        return TownPowerTuning.DEFAULT.shutterDelayTicks() + cell * TownPowerTuning.DEFAULT.shutterStepTicks();
    }

    /** How long {@code site}'s shutter takes to roll up, after which its building's lamps start. */
    private static int rollTicks(Site site) {
        return liftTick(site.door().size());
    }

    /** Whether the power is on and its light has run for {@code ticks}, at game time {@code now}. */
    private static boolean reached(TownPower power, long now, IntSupplier ticks) {
        return power.powered()
                && power.since().map(since -> now - since >= ticks.getAsInt()).orElse(true);
    }

    private static int ticksTo(double distance) {
        return (int) Math.ceil(distance * 20 / TownPowerTuning.DEFAULT.blocksPerSecond());
    }

    private static Optional<Plan> plan(MinecraftServer server) {
        if (plan != null || unpowerable) {
            return Optional.ofNullable(plan);
        }
        Optional<ColonySite.Placed> colony = Colony.placed(server);
        if (colony.isEmpty()) {
            return Optional.empty();
        }
        Optional<ColonyLayout.Power> power = ColonyLayout.read(server).power();
        if (power.isEmpty()) {
            unpowerable = true;
            return Optional.empty();
        }
        Plan built = planned(server, colony.get().center(), power.get());
        plan = built;
        return Optional.of(built);
    }

    /** The colony at {@code centre}, as {@code power} lays it out. */
    private static Plan planned(MinecraftServer server, BlockPos centre, ColonyLayout.Power power) {
        ServerLevel level = server.overworld();
        BlockPos breaker = place(level, centre.offset(power.breaker()), ColonyKit.BREAKER, null);
        BlockPos rack = place(level, centre.offset(power.fuseRack()), ColonyKit.FUSE_RACK, breaker);
        Map<Building, Site> sites = new EnumMap<>(Building.class);
        power.buildings()
                .forEach((id, at) -> Building.byId(id)
                        .filter(building -> Buildings.stands(server, building))
                        .ifPresent(building -> sites.put(building, site(level, building, centre, at))));
        List<Light> lights = new ArrayList<>();
        for (ColonyLayout.Light light : power.lights()) {
            BlockPos pos = centre.offset(light.at());
            // A block of a building this list does not hold, or with no breaker, is the town's. So is one of a building
            // that does not stand here, where its house was there before it had a breaker. A new house is not built:
            // nothing is drawn where it would be.
            Optional<Building> named = light.building().flatMap(Building::byId);
            boolean newHouse = light.building()
                    .map(power.buildings()::get)
                    .map(at -> !at.houseBefore())
                    .orElse(true);
            if (named.isPresent() && newHouse && !Buildings.stands(server, named.get())) {
                continue;
            }
            Optional<Building> building = named.filter(sites::containsKey);
            BlockPos from = building.map(sites::get).map(Site::breaker).orElse(breaker);
            lights.add(new Light(
                    // registry-lookup: the layout file names the lamp; an unknown id is air here, and no lamp is drawn
                    pos, BuiltInRegistries.BLOCK.getValue(light.block()), building, Math.sqrt(pos.distSqr(from))));
        }
        // Drawn only where the lamp still stands: a new colony has none there.
        for (ColonyLayout.Light light : power.retired()) {
            BlockPos pos = centre.offset(light.at());
            lights.add(new Light(
                    pos,
                    // registry-lookup: the layout file names the lamp; an unknown id is air here, and no lamp is drawn
                    BuiltInRegistries.BLOCK.getValue(light.block()),
                    Optional.empty(),
                    Math.sqrt(pos.distSqr(breaker))));
        }
        lights.sort(Comparator.comparingDouble(Light::distance));
        return new Plan(breaker, rack, power.glowLevel(), List.copyOf(lights), sites);
    }

    /** A building's parts in the world: where the layout says, or the nearest cell that takes them. */
    private static Site site(ServerLevel level, Building building, BlockPos centre, ColonyLayout.Site at) {
        List<BlockPos> door = at.door().stream().map(centre::offset).toList();
        BlockPos breaker = siteCell(
                        centre.offset(at.breaker()),
                        door.getFirst(),
                        at.facing(),
                        true,
                        SITE_REACH,
                        pos -> level.getBlockState(pos).is(ColonyKit.BREAKER),
                        pos -> takes(level, pos, at.facing()))
                .orElseGet(() -> noCell(building, "breaker", centre.offset(at.breaker())));
        Optional<BlockPos> terminal = at.terminal()
                .map(centre::offset)
                .map(wanted -> siteCell(
                                wanted,
                                door.getFirst(),
                                at.facing(),
                                false,
                                ROOM_REACH,
                                pos -> building.terminal()
                                        .filter(type -> level.getBlockState(pos).is(type.block()))
                                        .isPresent(),
                                pos -> takes(level, pos, at.facing()) && takes(level, pos.above(), at.facing()))
                        .orElseGet(() -> noCell(building, "terminal", wanted)));
        return new Site(breaker, at.facing(), door, terminal);
    }

    /** Whether {@code pos} holds only what may be replaced, stands on something and has room in front of it. */
    private static boolean takes(ServerLevel level, BlockPos pos, Direction facing) {
        return level.getBlockState(pos).canBeReplaced()
                && !level.getBlockState(pos.below()).canBeReplaced()
                && level.getBlockState(pos.relative(facing)).canBeReplaced();
    }

    private static BlockPos noCell(Building building, String part, BlockPos wanted) {
        LOGGER.warn(
                "The {} has no free cell for its {} by {}: clear one and restart",
                building.id(),
                part,
                wanted.toShortString());
        return wanted;
    }

    /**
     * Where a building's breaker or terminal stands, or can: the cell within {@code reach} of {@code wanted} on its
     * row, nearest first, on the right side of the door, that holds it already, else the nearest that is free. Nothing
     * is ever replaced, as at the gate.
     */
    // test-seam: BuildingTest blocks the wanted cell
    public static Optional<BlockPos> siteCell(
            BlockPos wanted,
            BlockPos door,
            Direction facing,
            boolean outside,
            int reach,
            Predicate<BlockPos> stands,
            Predicate<BlockPos> free) {
        List<BlockPos> cells = BlockPos.betweenClosedStream(
                        wanted.offset(-reach, 0, -reach), wanted.offset(reach, 0, reach))
                .map(BlockPos::immutable)
                .filter(pos -> {
                    int out = (pos.getX() - door.getX()) * facing.getStepX()
                            + (pos.getZ() - door.getZ()) * facing.getStepZ();
                    return outside ? out > 0 : out < 0;
                })
                .sorted(Comparator.comparingDouble(pos -> pos.distSqr(wanted)))
                .toList();
        return cells.stream()
                .filter(stands)
                .findFirst()
                .or(() -> cells.stream().filter(free).findFirst());
    }

    private static BlockPos place(ServerLevel level, BlockPos wanted, Block block, @Nullable BlockPos taken) {
        return standingPlace(
                wanted,
                taken,
                pos -> level.getBlockState(pos).is(block),
                pos -> level.getBlockState(pos).canBeReplaced());
    }

    /**
     * Where a breaker or fuse box stands, or can: the first place along either verge of the road that already holds it,
     * else the first that is free with room in front for a player to stand, else the same one level up. Its front is
     * west. Nothing is ever replaced: in a colony built before the breaker, a player may have built at the gate since.
     *
     * @param taken  where the other one stands, or null
     * @param stands whether the block is at a position already
     * @param free   whether a cell holds only what may be replaced
     */
    // test-seam: TownPowerTest blocks every near place
    public static BlockPos standingPlace(
            BlockPos wanted, @Nullable BlockPos taken, Predicate<BlockPos> stands, Predicate<BlockPos> free) {
        List<BlockPos> verges = new ArrayList<>();
        for (int east = 0; east < ROOM_ALONG; east++) {
            for (int row : ROWS) {
                verges.add(wanted.offset(east, 0, row));
            }
        }
        for (BlockPos at : verges) {
            if (stands.test(at)) {
                return at;
            }
        }
        for (int up = 0; ; up++) {
            for (BlockPos verge : verges) {
                BlockPos at = verge.above(up);
                BlockPos front = at.west();
                if (!Objects.equals(at, taken)
                        && !Objects.equals(front, taken)
                        && free.test(at)
                        && free.test(front)
                        && free.test(front.above())) {
                    return at;
                }
            }
        }
    }

    /**
     * Draws every switched block, the levers, the spare and the shutters as the saved state says, loading their chunks.
     * The saved state is not touched.
     */
    // test-seam: ColonyInteriorLightTest lights the real colony without powering its world
    public static void draw(MinecraftServer server, TownPower power) {
        draw(server, power, BuildingPower.get(server));
    }

    /** As {@link #draw(MinecraftServer, TownPower)}, with the buildings as {@code buildings} says. */
    // test-seam: ColonyInteriorLightTest and the BuildingTest draw a woken building on data of their own
    public static void draw(MinecraftServer server, TownPower power, BuildingPower buildings) {
        State state = new State(power, buildings);
        plan(server).ifPresent(found -> {
            ServerLevel level = server.overworld();
            switches(level, found, state);
            for (Light light : found.lights()) {
                draw(level, found, light, state);
            }
        });
    }

    /**
     * Draws the town again as the saved state says, where it is loaded, at the end of this tick; the rest is drawn as
     * it loads. For a change of the saved state that no light runs outward from (#2345).
     */
    public static void redraw(MinecraftServer server) {
        plan(server).ifPresent(found -> {
            STALE.add(ChunkPos.containing(found.breaker()));
            found.lights().forEach(light -> STALE.add(ChunkPos.containing(light.pos())));
        });
    }

    /** Stands the breakers, the fuse box and the buildings' terminals, and draws the power on the whole colony. */
    private static void standAndDraw(MinecraftServer server) {
        plan = null;
        plan(server).ifPresent(found -> {
            ServerLevel level = server.overworld();
            // The gate's face out of town, so that whoever throws one looks east up the street and sees it light.
            stand(level, found.breaker(), ColonyKit.BREAKER, Direction.WEST);
            stand(level, found.fuseRack(), ColonyKit.FUSE_RACK, Direction.WEST);
            found.sites().forEach((building, site) -> {
                stand(level, site.breaker(), ColonyKit.BREAKER, site.facing());
                standTerminal(level, building, site);
            });
            State state = State.of(server);
            if (!state.town().isReadable()) {
                return;
            }
            // Only what is loaded now: the rest is drawn as its chunk loads.
            switches(level, found, state);
            for (Light light : found.lights()) {
                if (LoadedBlocks.isLoaded(level, light.pos())) {
                    draw(level, found, light, state);
                }
            }
        });
    }

    private static void stand(ServerLevel level, BlockPos pos, Block block, Direction facing) {
        if (!level.getBlockState(pos).is(block) && level.getBlockState(pos).canBeReplaced()) {
            level.setBlock(pos, block.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, facing), FLAGS);
        }
    }

    /**
     * A building's own terminal, on its cell inside, facing its door. A cell that holds something a player built keeps
     * it, and the building then has no terminal: nothing is ever replaced.
     */
    private static void standTerminal(ServerLevel level, Building building, Site site) {
        if (site.terminal().isEmpty() || building.terminal().isEmpty()) {
            return;
        }
        BlockPos pos = site.terminal().get();
        Block block = building.terminal().get().block();
        if (level.getBlockState(pos).canBeReplaced()
                && level.getBlockState(pos.above()).canBeReplaced()) {
            TerminalBlock.place(
                    level,
                    pos,
                    block.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, site.facing()),
                    FLAGS);
        }
    }

    private static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        State state = State.of(server);
        Optional<Plan> found = plan(server);
        if (found.isEmpty() || !state.town().isReadable()) {
            STALE.clear();
            return;
        }
        drawStale(level, found.get(), state);
        if (!state.town().powered()) {
            return;
        }
        sweep(level, found.get(), state, Optional.empty(), state.town().since());
        if (!state.buildings().isReadable()) {
            return;
        }
        for (Building building : found.get().sites().keySet()) {
            if (state.buildings().awake(building)) {
                sweep(
                        level,
                        found.get(),
                        state,
                        Optional.of(building),
                        state.buildings().since(building));
            }
        }
    }

    /** One tick of the light running outward, from the gate's breaker or a building's, from the time it went in. */
    private static void sweep(ServerLevel level, Plan found, State state, Optional<Building> of, Optional<Long> since) {
        if (since.isEmpty()) {
            return;
        }
        long elapsed = level.getGameTime() - since.get();
        int roll = of.map(found.sites()::get).map(TownLights::rollTicks).orElse(0);
        if (elapsed < 0 || elapsed > roll + ticksTo(found.reach(of)) + 1) {
            return;
        }
        switches(level, found, state);
        of.map(found.sites()::get).ifPresent(site -> {
            for (int cell = 0; cell < site.door().size(); cell++) {
                if (elapsed == liftTick(cell)) {
                    level.playSound(null, site.door().get(cell), DeepSound.TOWN_SHUTTER.event(), SoundSource.BLOCKS);
                }
            }
        });
        @Nullable Light thud = null;
        for (Light light : found.lights()) {
            if (!light.building().equals(of) || roll + ticksTo(light.distance()) > elapsed) {
                continue;
            }
            if (LoadedBlocks.isLoaded(level, light.pos())
                    && draw(level, found, light, state)
                    && light.block() != Blocks.LIGHT) {
                thud = light;
            }
        }
        if (thud != null && elapsed % TownPowerTuning.DEFAULT.clunkTicks() == 0) {
            level.playSound(null, thud.pos(), DeepSound.TOWN_LAMPS.event(), SoundSource.BLOCKS, 2.0F, 1.0F);
        }
    }

    private static void drawStale(ServerLevel level, Plan found, State state) {
        if (STALE.isEmpty()) {
            return;
        }
        List<ChunkPos> loaded = STALE.stream()
                .filter(chunk -> LoadedBlocks.isLoaded(level, chunk.x(), chunk.z()))
                .toList();
        // A chunk that is not there any more is drawn when it loads again. One on its way may have had its load event
        // already, so it stays.
        STALE.removeIf(chunk -> !LoadedBlocks.isOnItsWay(level, chunk.x(), chunk.z()));
        loaded.forEach(chunk -> drawChunk(level, found, chunk, state));
    }

    /** Draws what stands in {@code chunk} as the saved state says, as when it loads. */
    // test-seam: TownPowerTest draws one chunk of the real colony, which a server test cannot unload
    public static void drawChunk(MinecraftServer server, ChunkPos chunk, TownPower power) {
        State state = new State(power, BuildingPower.get(server));
        plan(server).ifPresent(found -> drawChunk(server.overworld(), found, chunk, state));
    }

    private static void drawChunk(ServerLevel level, Plan found, ChunkPos chunk, State state) {
        boolean changed = false;
        for (Light light : found.lights()) {
            if (ChunkPos.containing(light.pos()).equals(chunk)) {
                changed |= draw(level, found, light, state);
            }
        }
        boolean switched = Stream.concat(
                        Stream.of(found.breaker(), found.fuseRack()),
                        found.sites().values().stream()
                                .flatMap(site -> Stream.concat(Stream.of(site.breaker()), site.door().stream())))
                .anyMatch(pos -> ChunkPos.containing(pos).equals(chunk));
        if (switched) {
            switches(level, found, state);
        }
        if (changed) {
            LightSync.holdSendUntilLit(level, chunk);
        }
    }

    /** The breakers' levers, the spare in the fuse box and each building's shutter. */
    private static void switches(ServerLevel level, Plan found, State state) {
        set(level, found.breaker(), ColonyKit.BREAKER, state.town().powered());
        set(level, found.fuseRack(), ColonyKit.FUSE_RACK, !state.town().powered());
        if (!state.buildings().isReadable()) {
            return;
        }
        found.sites().forEach((building, site) -> {
            set(level, site.breaker(), ColonyKit.BREAKER, state.buildings().awake(building));
            for (int cell = 0; cell < site.door().size(); cell++) {
                boolean up = rolledUp(state, level.getGameTime(), building, cell);
                shutter(level, site.door().get(cell), site.facing(), !up);
            }
        });
    }

    /** Fills or clears one cell of a doorway. Only air takes a shutter, and only a shutter is taken away. */
    private static void shutter(ServerLevel level, BlockPos pos, Direction facing, boolean shut) {
        if (!LoadedBlocks.isLoaded(level, pos)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (shut && state.isAir()) {
            level.setBlock(
                    pos,
                    ColonyKit.SHUTTER.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, facing),
                    FLAGS);
        } else if (!shut && state.is(ColonyKit.SHUTTER)) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
        }
    }

    private static void set(ServerLevel level, BlockPos pos, Block block, boolean active) {
        if (!LoadedBlocks.isLoaded(level, pos)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (state.is(block) && state.getValue(TextureProperties.ACTIVE) != active) {
            level.setBlock(pos, state.setValue(TextureProperties.ACTIVE, active), FLAGS);
        }
    }

    /** Puts {@code light} on or out as the saved state says now. A block something else replaced is left alone. */
    private static boolean draw(ServerLevel level, Plan found, Light light, State saved) {
        if (light.building().isPresent() && !saved.buildings().isReadable()) {
            return false;
        }
        boolean lit = reached(found, saved, level.getGameTime(), light);
        BlockState state = level.getBlockState(light.pos());
        BlockState right = state;
        if (light.block() == Blocks.LIGHT) {
            // The dim glow is a block of light only: out, it is air.
            if (lit && state.isAir()) {
                right = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, found.glowLevel());
            } else if (!lit && state.is(Blocks.LIGHT) && state.getValue(LightBlock.LEVEL) == found.glowLevel()) {
                right = Blocks.AIR.defaultBlockState();
            }
        } else if (state.is(light.block()) && state.hasProperty(TextureProperties.ACTIVE)) {
            right = state.setValue(TextureProperties.ACTIVE, lit);
        }
        return right != state && level.setBlock(light.pos(), right, FLAGS);
    }

    /** The moment a building wakes: its breaker slams, its terminal lights and every player online reads of it. */
    private static void slam(MinecraftServer server, Building building, ServerPlayer player) {
        site(server, building).ifPresent(found -> {
            ServerLevel level = server.overworld();
            level.playSound(
                    null,
                    found.breaker(),
                    DeepSound.TOWN_BREAKER.event(),
                    SoundSource.BLOCKS,
                    TownPowerTuning.DEFAULT.breakerVolume(),
                    1.0F);
            // Its own terminal lights up.
            found.terminal().ifPresent(pos -> TerminalActivity.sync(level, pos));
        });
        server.getPlayerList()
                .broadcastSystemMessage(Component.translatable(building.wokeLineKey(), player.getDisplayName()), false);
    }

    private static void slam(MinecraftServer server) {
        plan(server).ifPresent(found -> {
            server.overworld()
                    .playSound(
                            null,
                            found.breaker(),
                            DeepSound.TOWN_BREAKER.event(),
                            SoundSource.BLOCKS,
                            TownPowerTuning.DEFAULT.breakerVolume(),
                            1.0F);
        });
    }
}
