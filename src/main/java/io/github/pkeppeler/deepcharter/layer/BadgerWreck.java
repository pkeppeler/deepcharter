package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Sets the Badger's wreck on its shrine (#2164, {@link BadgerShrine}) when the shrine's chunk first loads, as the
 * Prospector's wrecks are set in their scars: an unowned Badger at hull 0, which any charter may tow home and restore
 * (ADR 0027). The shrine is a worldgen feature, which runs off the server thread; the pod is made here, on it.
 *
 * <p>The pod stands where the feature laid the clearing: its floor is the row over the offering, which the feature
 * set in the clearing's floor, with a prayer card on the floor beside it. A chunk generated before this build
 * holds no shrine, so it gets no pod either. The crew's Notes are set beside it at the same time: N14, their letter of
 * resignation, at the pod's nose, and N15, Ines's last note, among the kneeling shapes (docs/lore/notes.md).
 *
 * <p>Nothing records that the wreck was placed: it is placed once because a chunk is newly generated once. A crash
 * between the chunk's save and its entities' save, or a pod the world refuses, loses the wreck for good, as a
 * Prospector wreck site's does ({@link ProspectorWrecks}). This is accepted rather than kept in saved data: the loss
 * needs a crash in that window, and the error is logged.
 */
public final class BadgerWreck {
    /** The Badger crew's letter of resignation, set at the pod's nose. */
    public static final int RESIGNATION = 14;

    /** Ines's last note, set among the kneeling shapes in front of the wreck. */
    public static final int LAST_NOTE = 15;

    /** Whether a world's Badger is somewhere else than on its shrine for good, as the feature that moved it says. */
    private static Predicate<MinecraftServer> handedOut = server -> false;

    private BadgerWreck() {}

    /** Sets what says that a world's Badger has been handed out, so that none is to be found at the shrine. */
    public static void handedOutWhen(Predicate<MinecraftServer> test) {
        handedOut = test;
    }

    static boolean isHandedOut(MinecraftServer server) {
        return handedOut.test(server);
    }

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
            Optional<Band> band = LayerStructures.layerBands(level).stream()
                    .filter(found -> found.layer() == BadgerShrine.LAYER)
                    .findFirst();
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

    /**
     * Takes the wreck off its shrine for a crew that has its Badger already, in a world started late (#2345): the
     * world has one. Does nothing while the shrine's chunk is not loaded, so it is asked again and again. The Notes
     * and the offering stay, and so does a wreck that somebody has on a cable.
     */
    public static void takeAway(ServerLevel level) {
        ChunkPos at = BadgerShrine.chunk(level.getSeed());
        if (!LoadedBlocks.isLoaded(level, at.getMiddleBlockPosition(0))) {
            return;
        }
        AABB column = new AABB(
                at.getMinBlockX(),
                level.getMinY(),
                at.getMinBlockZ(),
                at.getMaxBlockX() + 1,
                level.getMaxY(),
                at.getMaxBlockZ() + 1);
        // entity-query: one that is not there yet is taken at a later look
        for (PodEntity pod : level.getEntitiesOfClass(PodEntity.class, column)) {
            if (pod.chassis().equals(Chassis.BADGER)
                    && pod.hull() <= 0
                    && !PodTowing.isTowed(pod)
                    && PodComponents.registration(pod).isEmpty()) {
                Pods.remove(pod, PodReason.TAKEN_BACK);
                DeepCharter.LOGGER.info("Took the Badger's wreck {} off its shrine: a crew has it", pod.getUUID());
            }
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
}
