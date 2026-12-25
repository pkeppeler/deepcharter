package io.github.pkeppeler.deepcharter.surface;

import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * How the crashed lander and the mast come apart (#471). A player who breaks one block takes the panel round it, so a
 * hull of hundreds of blocks is some dozens of breaks. At the end of the tick, what is then joined to no block that
 * stands on the ground comes down, from the top over about a second, the crates of the cargo bay with it. Each block
 * that a hand takes or that comes down rolls its own loot table once.
 *
 * <p>Every block that comes down has a scheduled tick of its own, set all at once. The chunk saves those, so a stop or
 * an unload half way finishes the fall when the chunk next ticks; and a block that is gone by then, by a hand or a
 * blast, has nothing left to tick.
 */
final class LanderFall {
    /** A panel is the blocks of the same kind joined to the one broken, this many blocks from it each way. */
    static final int PANEL_REACH = 2;

    /** More than the lander and the mast hold together: a search that reaches it stops and lets everything stand. */
    private static final int MOST_BLOCKS = 4096;

    /** Ticks each row of blocks goes after the one over it: the lander's 28 rows take a little over a second. */
    private static final double TICKS_A_ROW = 0.8;

    /** A part of at least this many blocks comes down with a crash; a rail or a plate only breaks. */
    private static final int CRASH_BLOCKS = 60;

    /** One in this many of the blocks that come down throws debris, and one in {@link #HEARD_EVERY} sounds its break. */
    private static final int SHOWN_EVERY = 3;

    private static final int HEARD_EVERY = 48;

    /** One in this many is seen to fall: all of them would be a thousand entities at once. */
    private static final int FALLS_EVERY = 5;

    /** A block this near the ground throws up dust as it goes. */
    private static final int DUST_REACH = 4;

    /** One in this many of the blocks a panel takes shows and sounds its break. */
    private static final int PANEL_SHOWN_EVERY = 8;

    /** The crash carries over the yard: {@code 16 x} this many blocks. */
    private static final float CRASH_VOLUME = 4;

    /** Where a block went this tick, by level. */
    private static final Map<ResourceKey<Level>, Set<BlockPos>> DISTURBED = new HashMap<>();

    private LanderFall() {}

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(LanderFall::settle);
        // A break can land between the last tick and the stop. What it lets go of is scheduled, and saved with the
        // world.
        ServerLifecycleEvents.SERVER_STOPPING.register(LanderFall::settle);
    }

    /** A block of the wreck went from {@code pos}: what it held up is looked at when the tick ends. */
    static void disturbed(ServerLevel level, BlockPos pos) {
        DISTURBED
                .computeIfAbsent(level.dimension(), key -> new LinkedHashSet<>())
                .add(pos.immutable());
    }

    /** Breaks the rest of the panel round {@code pos}, which the player's own break takes. */
    static void takePanel(ServerLevel level, BlockPos pos, BlockState state, boolean drops) {
        Set<BlockPos> panel = new LinkedHashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        panel.add(pos.immutable());
        queue.add(pos.immutable());
        while (!queue.isEmpty()) {
            for (BlockPos next : around(queue.poll())) {
                if (pos.distChessboard(next) <= PANEL_REACH
                        && level.getBlockState(next).is(state.getBlock())
                        && panel.add(next)) {
                    queue.add(next);
                }
            }
        }
        panel.remove(pos);
        take(level, panel, drops);
    }

    private static void settle(MinecraftServer server) {
        if (DISTURBED.isEmpty()) {
            return;
        }
        Map<ResourceKey<Level>, Set<BlockPos>> now = Map.copyOf(DISTURBED);
        DISTURBED.clear();
        now.forEach((dimension, gone) -> {
            ServerLevel level = server.getLevel(dimension);
            if (level != null) {
                fall(level, gone);
            }
        });
    }

    private static void fall(ServerLevel level, Set<BlockPos> gone) {
        Set<BlockPos> seen = new HashSet<>();
        for (BlockPos from : gone) {
            for (BlockPos next : around(from)) {
                if (LanderBlocks.is(level.getBlockState(next)) && !seen.contains(next)) {
                    List<BlockPos> part = joined(level, next, seen);
                    if (part.size() < MOST_BLOCKS && part.stream().noneMatch(pos -> stands(level, pos))) {
                        letGo(level, part);
                    }
                }
            }
        }
    }

    /**
     * Every block of the wreck joined to {@code start} by a face, an edge or a corner, with the crates among them. A
     * chunk of it that is not loaded is loaded: what is cut from the ground at one end comes down whole.
     */
    private static List<BlockPos> joined(ServerLevel level, BlockPos start, Set<BlockPos> seen) {
        List<BlockPos> part = new ArrayList<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        seen.add(start);
        queue.add(start);
        while (!queue.isEmpty() && part.size() < MOST_BLOCKS) {
            BlockPos pos = queue.poll();
            part.add(pos);
            for (BlockPos next : around(pos)) {
                if (partOfTheWreck(level.getBlockState(next)) && seen.add(next)) {
                    queue.add(next);
                }
            }
        }
        return part;
    }

    private static boolean partOfTheWreck(BlockState state) {
        return LanderBlocks.is(state) || state.is(SurfaceBlocks.SALVAGE_CRATE);
    }

    /** Whether {@code pos} stands on something that is not the wreck. */
    private static boolean stands(ServerLevel level, BlockPos pos) {
        BlockPos below = pos.below();
        BlockState under = level.getBlockState(below);
        return !partOfTheWreck(under) && under.isFaceSturdy(level, below, Direction.UP);
    }

    /**
     * Schedules every block of {@code part} to come down, the highest first. A block that is coming down already keeps
     * its time, so a second break into a part that is falling neither holds it up nor drops anything twice.
     */
    private static void letGo(ServerLevel level, List<BlockPos> part) {
        int top = part.stream().mapToInt(BlockPos::getY).max().orElseThrow();
        boolean falling = false;
        for (BlockPos pos : part) {
            Block block = level.getBlockState(pos).getBlock();
            falling |= level.getBlockTicks().hasScheduledTick(pos, block);
            level.scheduleTick(pos, block, 1 + (int) ((top - pos.getY()) * TICKS_A_ROW));
            // A scheduled tick alone does not have its chunk saved.
            level.getChunkAt(pos).markUnsaved();
        }
        if (part.size() >= CRASH_BLOCKS && !falling) {
            BlockPos middle = part.get(part.size() / 2);
            level.playSound(null, middle, DeepSound.LANDER_FALL.event(), SoundSource.BLOCKS, CRASH_VOLUME, 1);
        }
    }

    /**
     * The scheduled tick of a block that comes down: its salvage drops from where it was, and it is gone, thrown as
     * debris or seen to fall. What falls lands as nothing: it sets no block, drops no item and hurts no one.
     */
    static void comeDown(ServerLevel level, BlockPos pos, BlockState state) {
        Block.dropResources(state, level, pos);
        RandomSource random = level.getRandom();
        if (random.nextInt(FALLS_EVERY) == 0) {
            FallingBlockEntity falling = FallingBlockEntity.fall(level, pos, state);
            falling.disableDrop();
            falling.dropItem = false;
        } else {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            if (random.nextInt(HEARD_EVERY) == 0) {
                level.levelEvent(BREAK_EVENT, pos, Block.getId(state));
            } else if (random.nextInt(SHOWN_EVERY) == 0) {
                scatter(level, new BlockParticleOption(ParticleTypes.BLOCK, state), pos, 8);
            }
        }
        raiseDust(level, pos);
    }

    /** Dust off the ground under {@code pos}, if it is near and nothing of the wreck is between. */
    private static void raiseDust(ServerLevel level, BlockPos pos) {
        BlockPos.MutableBlockPos under = pos.mutable();
        for (int down = 0; down < DUST_REACH; down++) {
            BlockState ground = level.getBlockState(under.move(Direction.DOWN));
            if (ground.isAir()) {
                continue;
            }
            if (!partOfTheWreck(ground)) {
                scatter(level, new BlockParticleOption(ParticleTypes.DUST_PILLAR, ground), under.above(), 6);
                scatter(level, ParticleTypes.CLOUD, under.above(), 3);
            }
            return;
        }
    }

    private static void scatter(ServerLevel level, ParticleOptions debris, BlockPos pos, int count) {
        level.sendParticles(
                debris, true, false, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, count, 0.4, 0.4, 0.4, 0.1);
    }

    /** Breaks the blocks of a panel at once, the first of them with the sound and debris of a break. */
    private static void take(ServerLevel level, Set<BlockPos> panel, boolean drops) {
        int shown = 0;
        for (BlockPos pos : panel) {
            BlockState state = level.getBlockState(pos);
            if (drops) {
                Block.dropResources(state, level, pos);
            }
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            if (shown++ % PANEL_SHOWN_EVERY == 0) {
                level.levelEvent(BREAK_EVENT, pos, Block.getId(state));
            }
        }
    }

    /** The level event of a block breaking: its particles and its sound. */
    private static final int BREAK_EVENT = 2001;

    /** The 26 cells round {@code pos}: a strut joins the next at a corner. */
    private static List<BlockPos> around(BlockPos pos) {
        List<BlockPos> cells = new ArrayList<>(26);
        for (BlockPos next : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
            if (!next.equals(pos)) {
                cells.add(next.immutable());
            }
        }
        return cells;
    }
}
