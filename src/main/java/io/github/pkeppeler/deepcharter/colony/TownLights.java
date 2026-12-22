package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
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
     * the road's five blocks.
     */
    private static final int[] ROWS = {0, 1, 2, -7, -8, -9};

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
        boolean readable() {
            return town.isReadable() && buildings.isReadable();
        }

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
    // test-seam: BuildingTest stands at it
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

    /** Whether the power is on and its light has reached the farthest block. It follows from the saved time. */
    public static boolean lit(MinecraftServer server) {
        TownPower power = TownPower.get(server);
        return power.isReadable() && reached(power, server.overworld().getGameTime(), () -> lightingTicks(server));
    }

    /** Whether {@code light} is on at game time {@code now}. */
    private static boolean reached(State state, long now, Light light) {
        if (light.building().isEmpty()) {
            return reached(state.town(), now, () -> ticksTo(light.distance()));
        }
        Building building = light.building().get();
        return state.town().powered()
                && state.buildings().awake(building)
                && state.buildings()
                        .since(building)
                        .map(since -> now - since >= ticksTo(light.distance()))
                        .orElse(true);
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
        BlockPos centre = colony.get().center();
        ServerLevel level = server.overworld();
        BlockPos breaker = place(level, centre.offset(power.get().breaker()), ColonyKit.BREAKER, null);
        BlockPos rack = place(level, centre.offset(power.get().fuseRack()), ColonyKit.FUSE_RACK, breaker);
        Map<Building, Site> sites = new EnumMap<>(Building.class);
        power.get()
                .buildings()
                .forEach((id, at) -> Building.byId(id)
                        .ifPresent(building -> sites.put(
                                building,
                                new Site(
                                        centre.offset(at.breaker()),
                                        at.facing(),
                                        at.door().stream().map(centre::offset).toList(),
                                        at.terminal().map(centre::offset)))));
        List<Light> lights = new ArrayList<>();
        for (ColonyLayout.Light light : power.get().lights()) {
            BlockPos pos = centre.offset(light.at());
            // A block of a building this list does not hold, or with no breaker, is the town's.
            Optional<Building> building =
                    light.building().flatMap(Building::byId).filter(sites::containsKey);
            BlockPos from = building.flatMap(found -> Optional.ofNullable(sites.get(found)))
                    .map(Site::breaker)
                    .orElse(breaker);
            lights.add(new Light(
                    pos, BuiltInRegistries.BLOCK.getValue(light.block()), building, Math.sqrt(pos.distSqr(from))));
        }
        lights.sort(Comparator.comparingDouble(Light::distance));
        plan = new Plan(breaker, rack, power.get().glowLevel(), List.copyOf(lights), sites);
        return Optional.of(plan);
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

    /** Stands the breakers, the fuse box and the buildings' terminals, and draws the power on the whole colony. */
    private static void standAndDraw(MinecraftServer server) {
        plan = null;
        plan(server).ifPresent(found -> {
            ServerLevel level = server.overworld();
            stand(level, found.breaker(), ColonyKit.BREAKER, Direction.WEST);
            stand(level, found.fuseRack(), ColonyKit.FUSE_RACK, Direction.WEST);
            found.sites().forEach((building, site) -> {
                stand(level, site.breaker(), ColonyKit.BREAKER, site.facing());
                standTerminal(level, building, site);
            });
            State state = State.of(server);
            if (!state.readable()) {
                return;
            }
            // Only what is loaded now: the rest is drawn as its chunk loads.
            switches(level, found, state);
            for (Light light : found.lights()) {
                if (level.isLoaded(light.pos())) {
                    draw(level, found, light, state);
                }
            }
        });
    }

    private static void stand(ServerLevel level, BlockPos pos, Block block, Direction facing) {
        if (!level.getBlockState(pos).is(block) && level.getBlockState(pos).canBeReplaced()) {
            // The gate's face out of town, so that whoever throws one looks east up the street and sees it light.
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
        if (found.isEmpty() || !state.readable()) {
            STALE.clear();
            return;
        }
        drawStale(level, found.get(), state);
        if (!state.town().powered()) {
            return;
        }
        sweep(level, found.get(), state, Optional.empty(), state.town().since());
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
        if (elapsed < 0 || elapsed > ticksTo(found.reach(of)) + 1) {
            return;
        }
        switches(level, found, state);
        @Nullable Light thud = null;
        for (Light light : found.lights()) {
            if (!light.building().equals(of) || ticksTo(light.distance()) > elapsed) {
                continue;
            }
            if (level.isLoaded(light.pos()) && draw(level, found, light, state) && light.block() != Blocks.LIGHT) {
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
                .filter(chunk -> level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null)
                .toList();
        // A chunk that is not there any more is drawn when it loads again.
        STALE.clear();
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
        found.sites().forEach((building, site) -> {
            boolean awake = state.buildings().awake(building);
            set(level, site.breaker(), ColonyKit.BREAKER, awake);
            site.door().forEach(pos -> shutter(level, pos, site.facing(), !awake));
        });
    }

    /** Fills or clears one cell of a doorway. Only air takes a shutter, and only a shutter is taken away. */
    private static void shutter(ServerLevel level, BlockPos pos, Direction facing, boolean shut) {
        if (!level.isLoaded(pos)) {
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
        if (!level.isLoaded(pos)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (state.is(block) && state.getValue(TextureProperties.ACTIVE) != active) {
            level.setBlock(pos, state.setValue(TextureProperties.ACTIVE, active), FLAGS);
        }
    }

    /** Puts {@code light} on or out as the saved state says now. A block something else replaced is left alone. */
    private static boolean draw(ServerLevel level, Plan found, Light light, State saved) {
        boolean lit = reached(saved, level.getGameTime(), light);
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

    /** The moment a building wakes: its breaker slams, its shutter goes up and every player online reads of it. */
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
            found.door().forEach(pos -> shutter(level, pos, found.facing(), false));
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
