package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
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
 * there is none, and comes on outward from the breaker when the fuse goes in. It stands the breaker and the fuse box,
 * in a colony built before them too.
 *
 * <p>It keeps no state of its own. Whether a block is lit follows from {@link TownPower}, the block's distance from the
 * breaker and the game time, so a relog, an unloaded chunk or a restart half way through the lighting all end with the
 * town lit: a chunk that loads is drawn again on the next tick.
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

    /** One switched block, in the world, and how far it is from the breaker. */
    private record Light(BlockPos pos, Block block, double distance) {}

    /** The colony's switched blocks, nearest the breaker first. */
    private record Plan(BlockPos breaker, BlockPos fuseRack, int glowLevel, List<Light> lights) {
        double reach() {
            return lights.isEmpty() ? 0 : lights.getLast().distance();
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
    }

    /**
     * How long the light takes to run from the breaker to the farthest block, in ticks. Zero before the colony is
     * built.
     */
    // test-seam: TownPowerTest waits it out
    public static int lightingTicks(MinecraftServer server) {
        return plan(server).map(found -> ticksTo(found.reach())).orElse(0);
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

    /** Whether the power is on and its light has reached the farthest block. It follows from the saved time. */
    public static boolean lit(MinecraftServer server) {
        TownPower power = TownPower.get(server);
        return power.isReadable() && reached(power, server.overworld().getGameTime(), () -> lightingTicks(server));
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
        List<Light> lights = new ArrayList<>();
        for (ColonyLayout.Light light : power.get().lights()) {
            BlockPos pos = centre.offset(light.at());
            lights.add(
                    new Light(pos, BuiltInRegistries.BLOCK.getValue(light.block()), Math.sqrt(pos.distSqr(breaker))));
        }
        lights.sort(Comparator.comparingDouble(Light::distance));
        plan = new Plan(breaker, rack, power.get().glowLevel(), List.copyOf(lights));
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
     * Draws every switched block, the lever and the spare as {@code power} says, loading their chunks. The saved power
     * is not touched.
     */
    // test-seam: ColonyInteriorLightTest lights the real colony without powering its world
    public static void draw(MinecraftServer server, TownPower power) {
        plan(server).ifPresent(found -> {
            ServerLevel level = server.overworld();
            for (Light light : found.lights()) {
                draw(level, found, light, power);
            }
            switches(level, found, power);
        });
    }

    /** Stands the breaker and the fuse box, and draws the power on every switched block of the colony. */
    private static void standAndDraw(MinecraftServer server) {
        plan = null;
        plan(server).ifPresent(found -> {
            ServerLevel level = server.overworld();
            stand(level, found.breaker(), ColonyKit.BREAKER);
            stand(level, found.fuseRack(), ColonyKit.FUSE_RACK);
            TownPower power = TownPower.get(server);
            if (!power.isReadable()) {
                return;
            }
            // Only what is loaded now: the rest is drawn as its chunk loads.
            for (Light light : found.lights()) {
                if (level.isLoaded(light.pos())) {
                    draw(level, found, light, power);
                }
            }
            switches(level, found, power);
        });
    }

    private static void stand(ServerLevel level, BlockPos pos, Block block) {
        if (!level.getBlockState(pos).is(block)) {
            // Facing out of town, so that whoever throws it looks east up the street and sees it light.
            level.setBlock(
                    pos, block.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.WEST), FLAGS);
        }
    }

    private static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        TownPower power = TownPower.get(server);
        Optional<Plan> found = plan(server);
        if (found.isEmpty() || !power.isReadable()) {
            STALE.clear();
            return;
        }
        drawStale(level, found.get(), power);
        if (!power.powered() || power.since().isEmpty()) {
            return;
        }
        long elapsed = level.getGameTime() - power.since().get();
        if (elapsed < 0 || elapsed > ticksTo(found.get().reach()) + 1) {
            return;
        }
        switches(level, found.get(), power);
        @Nullable Light thud = null;
        for (Light light : found.get().lights()) {
            if (ticksTo(light.distance()) > elapsed) {
                break;
            }
            if (level.isLoaded(light.pos())
                    && draw(level, found.get(), light, power)
                    && light.block() != Blocks.LIGHT) {
                thud = light;
            }
        }
        if (thud != null && elapsed % TownPowerTuning.DEFAULT.clunkTicks() == 0) {
            level.playSound(null, thud.pos(), DeepSound.TOWN_LAMPS.event(), SoundSource.BLOCKS, 2.0F, 1.0F);
        }
    }

    private static void drawStale(ServerLevel level, Plan found, TownPower power) {
        if (STALE.isEmpty()) {
            return;
        }
        List<ChunkPos> loaded = STALE.stream()
                .filter(chunk -> level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null)
                .toList();
        // A chunk that is not there any more is drawn when it loads again.
        STALE.clear();
        loaded.forEach(chunk -> drawChunk(level, found, chunk, power));
    }

    /** Draws what stands in {@code chunk} as {@code power} says, as when it loads. */
    // test-seam: TownPowerTest draws one chunk of the real colony, which a server test cannot unload
    public static void drawChunk(MinecraftServer server, ChunkPos chunk, TownPower power) {
        plan(server).ifPresent(found -> drawChunk(server.overworld(), found, chunk, power));
    }

    private static void drawChunk(ServerLevel level, Plan found, ChunkPos chunk, TownPower power) {
        boolean changed = false;
        for (Light light : found.lights()) {
            if (ChunkPos.containing(light.pos()).equals(chunk)) {
                changed |= draw(level, found, light, power);
            }
        }
        if (ChunkPos.containing(found.breaker()).equals(chunk)
                || ChunkPos.containing(found.fuseRack()).equals(chunk)) {
            switches(level, found, power);
        }
        if (changed) {
            LightSync.holdSendUntilLit(level, chunk);
        }
    }

    /** The breaker's lever and the spare in the fuse box. */
    private static void switches(ServerLevel level, Plan found, TownPower power) {
        set(level, found.breaker(), ColonyKit.BREAKER, power.powered());
        set(level, found.fuseRack(), ColonyKit.FUSE_RACK, !power.powered());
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

    /** Puts {@code light} on or out as the power says now. A block something else replaced is left alone. */
    private static boolean draw(ServerLevel level, Plan found, Light light, TownPower power) {
        boolean lit = reached(power, level.getGameTime(), () -> ticksTo(light.distance()));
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
