package io.github.pkeppeler.deepcharter.scanner;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * A survey slip (#1653), found in a deep crate. Read (a right click), it marks the nearest find within {@link #REACH}
 * blocks that its reader's slips have not marked yet, so that find shows on the reader's scanner as the find it is, at
 * any tier, until it is dug. The line it sends names the find's kind, its distance and its direction, not which find.
 * It is used up when read; when no find is in reach it says so and is kept.
 */
public final class SurveySlipItem extends Item {
    /** How far, in blocks along each axis, a slip looks for a find. */
    public static final int REACH = 64;

    SurveySlipItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer reader) || !(level instanceof ServerLevel server)) {
            return InteractionResult.SUCCESS;
        }
        if (Versioned.readable(reader, ScannerRegistry.SURVEY_MARKS).isEmpty()) {
            // action-bar: deepcharter.scanner.survey_slip.unreadable
            reader.sendOverlayMessage(Component.translatable("deepcharter.scanner.survey_slip.unreadable"));
            return InteractionResult.FAIL;
        }
        // From the pod a seated reader rides, as the scanner measures, so the slip's metres are the ruler's.
        BlockPos from = reader.getVehicle() instanceof PodEntity pod ? pod.blockPosition() : reader.blockPosition();
        Optional<BlockPos> found = nearestUnmarked(server, from, SurveyMarks.of(reader));
        if (found.isEmpty()) {
            // action-bar: deepcharter.scanner.survey_slip.none
            reader.sendOverlayMessage(Component.translatable("deepcharter.scanner.survey_slip.none", REACH));
            return InteractionResult.FAIL;
        }
        BlockPos at = found.get();
        FindKind kind = FindRegistry.kindOf(server.getBlockState(at).getBlock()).orElseThrow();
        Versioned.modifyOrThrow(
                reader,
                ScannerRegistry.SURVEY_MARKS,
                marks -> pruned(server, marks).with(GlobalPos.of(server.dimension(), at)));
        ItemStack stack = reader.getItemInHand(hand);
        stack.consume(1, reader);
        reader.sendSystemMessage(line(from, at, kind));
        return InteractionResult.SUCCESS;
    }

    /** The line a read slip sends: the kind, how far and which way, as the scanner's ruler reads metres. */
    public static Component line(BlockPos from, BlockPos at, FindKind kind) {
        int dx = at.getX() - from.getX();
        int dz = at.getZ() - from.getZ();
        int dy = at.getY() - from.getY();
        String across = Math.abs(dx) >= Math.abs(dz) ? (dx >= 0 ? "east" : "west") : (dz >= 0 ? "south" : "north");
        int flat = Math.max(Math.abs(dx), Math.abs(dz));
        return Component.translatable(
                "deepcharter.scanner.survey_slip.marked",
                Component.translatable(kind.nameKey()),
                flat,
                Component.translatable("deepcharter.scanner.survey_slip." + across),
                Math.abs(dy),
                Component.translatable(
                        dy <= 0 ? "deepcharter.scanner.survey_slip.down" : "deepcharter.scanner.survey_slip.up"));
    }

    /**
     * The nearest find block within {@link #REACH} of {@code from} in loaded chunks, that {@code marked} does not hold. A
     * section whose palette holds no find is skipped unread, so the look costs little in rock with none.
     */
    static Optional<BlockPos> nearestUnmarked(ServerLevel level, BlockPos from, Set<Long> marked) {
        BlockPos best = null;
        long bestDistance = Long.MAX_VALUE;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int minY = Math.max(level.getMinY(), from.getY() - REACH);
        int maxY = Math.min(level.getMaxY(), from.getY() + REACH);
        for (int cx = (from.getX() - REACH) >> 4; cx <= (from.getX() + REACH) >> 4; cx++) {
            for (int cz = (from.getZ() - REACH) >> 4; cz <= (from.getZ() + REACH) >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (int index = chunk.getSectionIndex(minY); index <= chunk.getSectionIndex(maxY); index++) {
                    LevelChunkSection section = chunk.getSection(index);
                    if (section.hasOnlyAir() || !section.maybeHas(state -> state.is(FindRegistry.FINDS))) {
                        continue;
                    }
                    int sectionY = chunk.getSectionYFromSectionIndex(index) << 4;
                    for (int y = 0; y < 16; y++) {
                        for (int x = 0; x < 16; x++) {
                            for (int z = 0; z < 16; z++) {
                                BlockState state = section.getBlockState(x, y, z);
                                if (!state.is(FindRegistry.FINDS)) {
                                    continue;
                                }
                                pos.set((cx << 4) + x, sectionY + y, (cz << 4) + z);
                                if (Math.abs(pos.getX() - from.getX()) > REACH
                                        || Math.abs(pos.getY() - from.getY()) > REACH
                                        || Math.abs(pos.getZ() - from.getZ()) > REACH
                                        || marked.contains(pos.asLong())) {
                                    continue;
                                }
                                long distance = (long) pos.distManhattan(from);
                                if (distance < bestDistance) {
                                    bestDistance = distance;
                                    best = pos.immutable();
                                }
                            }
                        }
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /** {@code marks} without those of this level whose find has been dug (the block is no longer a find). */
    private static SurveyMarks pruned(ServerLevel level, SurveyMarks marks) {
        List<GlobalPos> kept = new ArrayList<>();
        for (GlobalPos mark : marks.marks()) {
            boolean here = mark.dimension().equals(level.dimension());
            boolean dug = here
                    && level.isLoaded(mark.pos())
                    && !level.getBlockState(mark.pos()).is(FindRegistry.FINDS);
            if (!dug) {
                kept.add(mark);
            }
        }
        return new SurveyMarks(kept);
    }
}
