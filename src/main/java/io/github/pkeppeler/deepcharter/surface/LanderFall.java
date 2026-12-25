package io.github.pkeppeler.deepcharter.surface;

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
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * How the crashed lander and the mast come apart (#471). A player who breaks one block takes the panel round it, so a
 * hull of hundreds of blocks is some dozens of breaks. What then joins nothing that stands on the ground falls at the
 * end of the tick, the crates of the cargo bay with it, so no piece is left in the air. Each block that goes, by hand
 * or by falling, rolls its own loot table once, so no way of taking the wreck apart gives more than another.
 */
final class LanderFall {
    /** A panel is the blocks of the same kind joined to the one broken, this many blocks from it each way. */
    static final int PANEL_REACH = 2;

    /** More than the lander and the mast hold together: a search that reaches it stops and lets everything stand. */
    private static final int MOST_BLOCKS = 4096;

    /** One in this many of the blocks that fall shows and sounds its break: all of them would be a wall of noise. */
    private static final int SHOWN_EVERY = 8;

    /** Where a block went this tick, by level. */
    private static final Map<ResourceKey<Level>, Set<BlockPos>> DISTURBED = new HashMap<>();

    private LanderFall() {}

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(LanderFall::settle);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> DISTURBED.clear());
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
                        && level.isLoaded(next)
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
        // What fell held up nothing more: a whole joined part falls at once.
        DISTURBED.clear();
    }

    private static void fall(ServerLevel level, Set<BlockPos> gone) {
        Set<BlockPos> seen = new HashSet<>();
        for (BlockPos from : gone) {
            for (BlockPos next : around(from)) {
                if (level.isLoaded(next) && LanderBlocks.is(level.getBlockState(next)) && !seen.contains(next)) {
                    List<BlockPos> part = joined(level, next, seen);
                    if (part.size() < MOST_BLOCKS
                            && part.stream().noneMatch(pos -> !level.isLoaded(pos) || stands(level, pos))) {
                        take(level, part, true);
                    }
                }
            }
        }
    }

    /**
     * Every block of the wreck joined to {@code start} by a face, an edge or a corner, with the crates among them. A
     * cell in a chunk that is not loaded is joined too, which keeps the part standing.
     */
    private static List<BlockPos> joined(ServerLevel level, BlockPos start, Set<BlockPos> seen) {
        List<BlockPos> part = new ArrayList<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        seen.add(start);
        queue.add(start);
        while (!queue.isEmpty() && part.size() < MOST_BLOCKS) {
            BlockPos pos = queue.poll();
            part.add(pos);
            if (!level.isLoaded(pos)) {
                continue;
            }
            for (BlockPos next : around(pos)) {
                if ((!level.isLoaded(next) || partOfTheWreck(level.getBlockState(next))) && seen.add(next)) {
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

    private static void take(ServerLevel level, Iterable<BlockPos> cells, boolean drops) {
        int shown = 0;
        for (BlockPos pos : cells) {
            BlockState state = level.getBlockState(pos);
            if (drops) {
                Block.dropResources(state, level, pos);
            }
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            if (shown++ % SHOWN_EVERY == 0) {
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
