package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.Pods;
import java.util.Optional;
import java.util.OptionalInt;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/**
 * Sets the Badger's wreck on its shrine (#2164, {@link BadgerShrine}) when the shrine's chunk first loads, as the
 * Prospector's wrecks are set in their scars: an unowned Badger at hull 0, which any charter may tow home and restore
 * (ADR 0027). The shrine is a worldgen feature, which runs off the server thread; the pod is made here, on it.
 *
 * <p>The pod stands where the feature laid the clearing: its floor is the row over the offering, which the feature
 * set in the clearing's floor, with a prayer card on the floor beside it. A chunk generated before this build
 * holds no shrine, so it gets no pod here either. The crew's Notes are set beside it at the same time: N14, their
 * letter of resignation, at the pod's nose, and N15, Ines's last note, among the kneeling shapes (docs/lore/notes.md).
 *
 * <p>Nothing here records that the wreck was placed: it is placed once because a chunk is newly generated once. A
 * crash between the chunk's save and its entities' save, or a pod the world refuses, loses only this one: {@code
 * wreck/ShrineWreck} sets the next when a charter that is due one comes near, as it does once this one is gone.
 */
public final class BadgerWreck {
    /** The Badger crew's letter of resignation, set at the pod's nose. */
    public static final int RESIGNATION = 14;

    /** Ines's last note, set among the kneeling shapes in front of the wreck. */
    public static final int LAST_NOTE = 15;

    /** Blocks from the shrine's middle corner to each side of its clearing. */
    private static final int CLEARING = 4;

    private BadgerWreck() {}

    static void init() {
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, newlyGenerated) -> {
            if (newlyGenerated && BadgerShrine.isSite(level.getSeed(), chunk.getPos())) {
                place(level, chunk);
            }
        });
    }

    /** A pod that cannot be made is logged and the shrine stays without one: a chunk callback never throws. */
    private static void place(ServerLevel level, LevelChunk chunk) {
        try {
            Optional<Band> band = band(level);
            if (band.isEmpty()) {
                DeepCharter.LOGGER.warn(
                        "The Badger's shrine chunk {} loaded in {}, which holds no layer {}, so it gets no wreck",
                        chunk.getPos(),
                        level.dimension().identifier(),
                        BadgerShrine.LAYER);
                return;
            }
            OptionalInt floor = floor(chunk, band.get());
            if (floor.isEmpty()) {
                DeepCharter.LOGGER.error(
                        "The Badger's shrine chunk {} of {} has no offering, so it gets no wreck",
                        chunk.getPos(),
                        level.dimension().identifier());
                return;
            }
            ChunkPos at = chunk.getPos();
            Optional<PodEntity> placed =
                    Pods.spawn(level, PodRegistry.BADGER, EntitySpawnReason.STRUCTURE, PodReason.FOUND, pod -> {
                        // Into the chunk itself: it is not full yet, so a write through the level would wait on its
                        // own load.
                        chunk.setBlockState(
                                BadgerShrine.at(at, 2, floor.getAsInt(), 2),
                                NoteBlock.stateOf(RESIGNATION),
                                Block.UPDATE_SKIP_ON_PLACE);
                        chunk.setBlockState(
                                BadgerShrine.at(at, -3, floor.getAsInt(), 3),
                                NoteBlock.stateOf(LAST_NOTE),
                                Block.UPDATE_SKIP_ON_PLACE);
                        // The chunk may be sent at once, before the light round the Notes is worked out.
                        LightSync.holdSendUntilLit(level, at);
                        pod.setPos(Vec3.atLowerCornerOf(BadgerShrine.at(at, 0, floor.getAsInt(), 0)));
                        pod.setHull(0f);
                    });
            placed.ifPresentOrElse(
                    pod -> DeepCharter.LOGGER.info(
                            "Set the Badger's wreck {} on its shrine at {} in {}",
                            pod.getUUID(),
                            pod.blockPosition().toShortString(),
                            level.dimension().identifier()),
                    () -> DeepCharter.LOGGER.error(
                            "Could not place the Badger in chunk {}: it was not made, or the world refused it", at));
        } catch (RuntimeException e) {
            DeepCharter.LOGGER.error(
                    "The Badger's wreck in chunk {} of {} failed; the shrine stays without a pod",
                    chunk.getPos(),
                    level.dimension().identifier(),
                    e);
        }
    }

    /** The clearing's floor in {@code chunk}: the row over the offering, read in the Quiet's rows of {@code band}. */
    public static OptionalInt floor(LevelChunk chunk, Band band) {
        Zones.Span quiet = Zones.span(band, BadgerShrine.ZONE);
        ChunkPos pos = chunk.getPos();
        for (int y = quiet.low(); y <= quiet.high(); y++) {
            BlockPos at = BadgerShrine.at(pos, BadgerShrine.OFFERING_U, y, BadgerShrine.OFFERING_V);
            // The card beside it tells the offering from a block of the same ore the fill left in the column.
            if (chunk.getBlockState(at).equals(BadgerShrine.offering())
                    && chunk.getBlockState(at.offset(-1, 1, 0)).is(LayerBlocks.PRAYER_CARD)) {
                return OptionalInt.of(y + 1);
            }
        }
        return OptionalInt.empty();
    }

    /** The rows of the Quiet in {@code level}, which the shrine is in; empty for a level without the layer. */
    public static Optional<Zones.Span> quiet(ServerLevel level) {
        return band(level).map(band -> Zones.span(band, BadgerShrine.ZONE));
    }

    private static Optional<Band> band(ServerLevel level) {
        return LayerStructures.layerBands(level).stream()
                .filter(found -> found.layer() == BadgerShrine.LAYER)
                .findFirst();
    }

    /**
     * The clearing's floor by what is left of the shrine in {@code level}: the row that holds the most of its kneeling
     * shapes and cards. Unlike {@link #floor} it needs no offering, which the first crew takes. Empty when none of them
     * is left, or in a world whose Quiet was generated before the shrine. The chunk must be loaded.
     */
    public static Optional<Integer> laidFloor(ServerLevel level, Zones.Span quiet) {
        ChunkPos chunk = BadgerShrine.chunk(level.getSeed());
        Optional<Integer> floor = Optional.empty();
        int most = 0;
        for (int y = quiet.low(); y <= quiet.high(); y++) {
            int marks = 0;
            for (BlockPos at : BlockPos.betweenClosed(
                    BadgerShrine.at(chunk, -CLEARING, y, -CLEARING),
                    BadgerShrine.at(chunk, CLEARING - 1, y, CLEARING - 1))) {
                BlockState state = level.getBlockState(at);
                marks += state.is(LayerBlocks.KNEELING_SHAPE) || state.is(LayerBlocks.PRAYER_CARD) ? 1 : 0;
            }
            if (marks > most) {
                most = marks;
                floor = Optional.of(y);
            }
        }
        return floor;
    }
}
