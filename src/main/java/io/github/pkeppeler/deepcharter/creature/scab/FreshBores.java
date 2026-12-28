package io.github.pkeppeler.deepcharter.creature.scab;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

/**
 * The rows that crewed pods have bored in the Magma Belt in the last few minutes (#931): the wounds the Scabs close.
 * Only the drill opens one, so a cave is never closed. Held in memory: after a restart nothing closes until a drill
 * works again. Server thread only.
 */
public final class FreshBores {
    /** The biomes the Scabs live in: the zones of layer 6. */
    public static final TagKey<Biome> MAGMA_BELT =
            TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "magma_belt"));

    /**
     * One row of a bore: the cells the drill took in one bite.
     *
     * @param axis    the way the bore runs through it
     * @param cells   its cells, all in one plane across {@code axis}
     * @param boredAt the level's game time when it was bored
     */
    public record Row(Direction.Axis axis, List<BlockPos> cells, long boredAt) {
        public Row {
            cells = List.copyOf(cells);
            if (cells.isEmpty()) {
                throw new IllegalArgumentException("a bored row has cells");
            }
        }

        /** Where the row lies along its bore: the block its cells share. */
        public int at() {
            return cells.getFirst().get(axis);
        }
    }

    private static final Map<ResourceKey<Level>, Map<UUID, Deque<Row>>> ROWS = new HashMap<>();

    private FreshBores() {}

    static void init() {
        PodEvents.BORED.register(FreshBores::bored);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ROWS.clear());
    }

    /** The rows that {@code pod} bored in {@code level} and that still count as fresh, the newest first. */
    public static List<Row> of(ServerLevel level, UUID pod) {
        Map<UUID, Deque<Row>> pods = ROWS.getOrDefault(level.dimension(), Map.of());
        Deque<Row> rows = pods.get(pod);
        if (rows == null) {
            return List.of();
        }
        rows.removeIf(row -> !isFresh(level, row));
        return new ArrayList<>(rows);
    }

    static boolean isFresh(ServerLevel level, Row row) {
        return level.getGameTime() - row.boredAt()
                <= ScabTuning.DEFAULT.place().boreTicks();
    }

    private static void bored(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level) || !(pod.getControllingPassenger() instanceof ServerPlayer)) {
            return;
        }
        Row row = row(pod, level.getGameTime());
        BlockPos first = row.cells().getFirst();
        // The stored biome: the blended one would let a bore of the layer above count.
        if (!level.getNoiseBiome(first.getX() >> 2, first.getY() >> 2, first.getZ() >> 2)
                .is(MAGMA_BELT)) {
            return;
        }
        Deque<Row> rows = ROWS.computeIfAbsent(level.dimension(), key -> new HashMap<>())
                .computeIfAbsent(pod.getUUID(), key -> new ArrayDeque<>());
        rows.addFirst(row);
        while (rows.size() > ScabTuning.DEFAULT.place().mostRows()
                || !rows.isEmpty() && !isFresh(level, rows.getLast())) {
            rows.removeLast();
        }
    }

    /** The row that {@code pod}, which has not moved since, has just bored. */
    private static Row row(PodEntity pod, long now) {
        PodFootprint foot = PodFootprint.of(pod);
        Direction way = pod.drillDirection();
        List<BlockPos> cells = new ArrayList<>();
        BlockPos low;
        BlockPos high;
        if (way == Direction.DOWN) {
            low = new BlockPos(foot.lowX(), foot.feetY() - 1, foot.lowZ());
            high = low.offset(foot.width() - 1, 0, foot.width() - 1);
        } else {
            BlockPos[] face = foot.faceAhead(way);
            low = face[0];
            high = face[1];
        }
        for (BlockPos cell : BlockPos.betweenClosed(low, high)) {
            cells.add(cell.immutable());
        }
        return new Row(way.getAxis(), cells, now);
    }
}
