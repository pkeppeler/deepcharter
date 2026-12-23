package io.github.pkeppeler.deepcharter.terminal;

import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Keeps each terminal block's {@link TextureProperties#ACTIVE} equal to whether its type is online, so the lit screen shows on a
 * working terminal and the dark one on a dead one (lore: by morning every terminal was dark except the contract
 * terminal).
 *
 * <p>A terminal is set right when it is placed ({@link TerminalBlock}), at every loaded terminal when the power goes
 * on, and when its chunk loads, which mends a world saved before the state existed and a terminal that was unloaded
 * when the power went on. It is purely a look: nothing reads it to decide what a terminal does. These are gameplay and
 * load paths, so unreadable power data leaves the block as it is and never throws.
 */
public final class TerminalActivity {
    /**
     * The terminal block entities in loaded chunks of every level, so the power reaches each of them. Server thread
     * only.
     */
    private static final Set<TerminalBlockEntity> LOADED = Collections.newSetFromMap(new IdentityHashMap<>());

    private TerminalActivity() {}

    static void init() {
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, newlyGenerated) -> sync(level, chunk));
        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register((blockEntity, level) -> {
            if (blockEntity instanceof TerminalBlockEntity terminal) {
                LOADED.add(terminal);
            }
        });
        ServerBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register((blockEntity, level) -> {
            if (blockEntity instanceof TerminalBlockEntity terminal) {
                LOADED.remove(terminal);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> LOADED.clear());
        TerminalEvents.POWERED.register((server, player) -> syncLoaded());
    }

    /**
     * Sets the terminal at {@code pos}, both its halves, to show whether its type is online. A block that is no terminal is left
     * alone.
     */
    public static void sync(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        syncBlock(level, pos);
        if (state.getBlock() instanceof TerminalBlock) {
            syncBlock(level, TerminalBlock.otherHalf(state, pos));
        }
    }

    private static void syncBlock(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        BlockState right = corrected(level.getServer(), pos, state);
        if (right != state) {
            level.setBlock(pos, right, Block.UPDATE_ALL);
        }
    }

    /** {@link #sync(ServerLevel, BlockPos)} for every loaded terminal, wherever it stands. */
    public static void syncLoaded() {
        for (TerminalBlockEntity terminal : List.copyOf(LOADED)) {
            if (!terminal.isRemoved() && terminal.getLevel() instanceof ServerLevel level) {
                sync(level, terminal.getBlockPos());
            }
        }
    }

    /**
     * {@link #sync(ServerLevel, BlockPos)} for every terminal in a chunk that is loading. It finds them by their blocks, not their
     * block entities, and skips a section whose palette holds no terminal. It sets the chunk's blocks directly, as
     * {@code colony/Conduit} does: the chunk is not in the level's view yet, and reading it through the level would wait on its own
     * load.
     */
    public static void sync(ServerLevel level, LevelChunk chunk) {
        LevelChunkSection[] sections = chunk.getSections();
        for (int index = 0; index < sections.length; index++) {
            LevelChunkSection section = sections[index];
            if (section.hasOnlyAir() || !section.maybeHas(state -> state.getBlock() instanceof TerminalBlock)) {
                continue;
            }
            int baseY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
            for (int y = 0; y < SectionPos.SECTION_SIZE; y++) {
                for (int z = 0; z < SectionPos.SECTION_SIZE; z++) {
                    for (int x = 0; x < SectionPos.SECTION_SIZE; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        BlockPos at = chunk.getPos().getBlockAt(x, baseY + y, z);
                        BlockState right = corrected(level.getServer(), at, state);
                        if (right != state) {
                            chunk.setBlockState(at, right, 0);
                        }
                        mendUpperHalf(level, chunk, at, right);
                    }
                }
            }
        }
    }

    /**
     * A lower half with room over it and no upper half gets one: a terminal saved when it was one block, or set by a command or a
     * structure, would otherwise lose itself to the first neighbour update from above.
     */
    private static void mendUpperHalf(ServerLevel level, LevelChunk chunk, BlockPos at, BlockState state) {
        if (!(state.getBlock() instanceof TerminalBlock)
                || state.getValue(TerminalBlock.HALF) != DoubleBlockHalf.LOWER) {
            return;
        }
        BlockPos above = at.above();
        if (above.getY() <= level.getMaxY() && chunk.getBlockState(above).canBeReplaced()) {
            BlockState upper =
                    corrected(level.getServer(), above, state.setValue(TerminalBlock.HALF, DoubleBlockHalf.UPPER));
            chunk.setBlockState(above, upper, 0);
        }
    }

    /**
     * {@code state} with {@link TextureProperties#ACTIVE} set to whether its type is online; {@code state} itself when it is
     * already right, is no terminal, or its power data is unreadable.
     */
    static BlockState corrected(MinecraftServer server, BlockPos pos, BlockState state) {
        Optional<TerminalType> type = TerminalTypes.of(state.getBlock());
        if (type.isEmpty()) {
            return state;
        }
        boolean needsPower = Terminals.needsPower(server, type.get(), pos);
        if (needsPower && !TownPower.get(server).isReadable()) {
            return state;
        }
        if (!Buildings.readableFor(server, type.get())) {
            return state;
        }
        // A terminal inside a shut building is dark with it.
        boolean online = (!needsPower || TownPower.get(server).powered()) && Buildings.serves(server, type.get());
        return state.setValue(TextureProperties.ACTIVE, online);
    }
}
