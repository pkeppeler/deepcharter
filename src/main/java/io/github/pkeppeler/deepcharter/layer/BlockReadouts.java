package io.github.pkeppeler.deepcharter.layer;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * What the readout above the hotbar says about the block looked at (#859): the block's name and, for some blocks, a
 * short hint on how to deal with them. The client draws it ({@code BlockReadoutHud}); this class only decides the
 * words, from the block state and its place in the level, so a server GameTest can check them.
 *
 * <p>Two rules keep it from telling more than the eye sees. It reads only the block whose face the hit landed on, never anything behind it;
 * and a block that is drawn as another ({@link #disguise}) reads as that one, hint and all, so the readout never gives away what the world
 * hides.
 *
 * <p>A feature adds its words from its own init, on {@link #SHARED}: {@link #addHint} for a hint that depends on the state or the place (the
 * depth of a rock, a block state's property), {@link #disguise} for a block that must read as another. The first provider that answers wins,
 * in the order they were added.
 */
public final class BlockReadouts {
    /** The readouts of the game: every feature's providers register here from its init. */
    public static final BlockReadouts SHARED = new BlockReadouts();

    /**
     * What the readout shows.
     *
     * @param name the block's name
     * @param hint a second, short line on how to deal with it, if there is one
     */
    public record Readout(Component name, Optional<Component> hint) {}

    /** Answers a hint for a block, or empty when it has none for it. */
    @FunctionalInterface
    public interface HintProvider {
        /**
         * The hint for {@code state} at {@code pos}, if this provider has one.
         *
         * @param state the block as it reads (the one it is disguised as, if any)
         * @param level the level the block is in, for a hint that depends on depth or surroundings
         * @param pos where the block is
         * @param viewer who looks, for a hint that depends on their game mode or what they hold
         */
        Optional<Component> hint(BlockState state, Level level, BlockPos pos, Player viewer);
    }

    /** Names what stands before the block, and is no block; empty where nothing does. */
    @FunctionalInterface
    public interface Before {
        Optional<Component> name(Level level, HitResult hit, Player viewer);
    }

    private final List<Before> before = new CopyOnWriteArrayList<>();
    private final List<HintProvider> hints = new CopyOnWriteArrayList<>();
    private final Map<Block, Function<BlockState, Component>> names = new ConcurrentHashMap<>();
    private final Map<Block, Block> disguises = new ConcurrentHashMap<>();

    /** Adds a hint provider, behind every provider added before it. */
    public void addHint(HintProvider provider) {
        hints.add(provider);
    }

    /** Adds what may stand before a block: its name is read in place of the block's, with no hint. */
    public void addBefore(Before provider) {
        before.add(provider);
    }

    /** Makes {@code block} read by the name that {@code name} gives its state, for states that differ to the eye. */
    public void name(Block block, Function<BlockState, Component> name) {
        if (names.putIfAbsent(block, name) != null) {
            throw new IllegalStateException(block + " already has a name for each state");
        }
    }

    /** Makes {@code real} read as {@code shownAs}: its name and its hint are those of the block it is drawn as. */
    public void disguise(Block real, Block shownAs) {
        if (disguises.putIfAbsent(real, shownAs) != null) {
            throw new IllegalStateException(real + " is already disguised");
        }
    }

    /**
     * The readout for what a crosshair hit: what stands before it, if anything does; empty for a miss or an entity, and
     * otherwise the readout of the one block hit. The hit's position is the only one read.
     */
    public Optional<Readout> resolve(Level level, HitResult hit, Player viewer) {
        for (Before provider : before) {
            Optional<Component> name = provider.name(level, hit, viewer);
            if (name.isPresent()) {
                return Optional.of(new Readout(name.get(), Optional.empty()));
            }
        }
        if (!(hit instanceof BlockHitResult blockHit) || blockHit.getType() != HitResult.Type.BLOCK) {
            return Optional.empty();
        }
        BlockPos pos = blockHit.getBlockPos();
        return readout(level.getBlockState(pos), level, pos, viewer);
    }

    /** The block {@code state} is drawn as: the one it is disguised as, or itself. */
    public BlockState shown(BlockState state) {
        Block shown = disguises.get(state.getBlock());
        return shown == null ? state : shown.defaultBlockState();
    }

    /** The readout of the block {@code state} at {@code pos} in {@code level} as {@code viewer} sees it; empty for air and fluid. */
    public Optional<Readout> readout(BlockState state, Level level, BlockPos pos, Player viewer) {
        if (state.isAir() || state.getBlock() instanceof LiquidBlock) {
            return Optional.empty();
        }
        BlockState shownState = shown(state);
        Optional<Component> hint = hints.stream()
                .flatMap(provider -> provider.hint(shownState, level, pos, viewer).stream())
                .findFirst();
        return Optional.of(new Readout(
                names.getOrDefault(
                                shownState.getBlock(), named -> named.getBlock().getName())
                        .apply(shownState),
                hint));
    }
}
