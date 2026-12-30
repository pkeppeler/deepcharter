package io.github.pkeppeler.deepcharter.layer;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

/**
 * A place that each world has one of and that is wider than a chunk (#2717, #2813). Its sites follow from the world
 * seed; which of them holds it is settled once by {@link FixedSites}.
 */
public enum FixedPlace {
    /** Checkpoint's hall in layer 6 ({@link Checkpoint}). */
    CHECKPOINT(
            Checkpoint.LAYER,
            Checkpoint.ZONE,
            Checkpoint.FLOOR,
            Checkpoint.SALT,
            Checkpoint.HALF_LENGTH + Checkpoint.SHELL,
            Checkpoint.HALF_WIDTH + Checkpoint.SHELL,
            "checkpoint_sites"),
    /** The great furnace of layer 7's Old Furnaces, with the seated figure. Its floor is the lower hearths'. */
    GREAT_FURNACE(7, 1, 5, 2813_004L, 29, 29, "great_furnace_sites"),
    /** The bay on the Floor of Bones where Survey One's Behemoth came to rest: empty until its wreck is built. */
    SURVEY_BAY(7, 3, 14, 2813_005L, 26, 17, "survey_bay_sites");

    private final int layer;
    private final int zone;
    private final int floor;
    private final long salt;
    private final int reachX;
    private final int reachZ;
    private final String file;

    FixedPlace(int layer, int zone, int floor, long salt, int reachX, int reachZ, String file) {
        this.layer = layer;
        this.zone = zone;
        this.floor = floor;
        this.salt = salt;
        this.reachX = reachX;
        this.reachZ = reachZ;
        this.file = file;
    }

    public int layer() {
        return layer;
    }

    /** Blocks from its middle to the outside of its rock, east and west. */
    public int reachX() {
        return reachX;
    }

    /** Blocks from its middle to the outside of its rock, north and south. */
    public int reachZ() {
        return reachZ;
    }

    /** The name of the record that a world keeps its site in. */
    String file() {
        return file;
    }

    /** The sites that {@code seed} gives it in {@code band}, its layer's, nearest ring first. */
    public List<BlockPos> sites(long seed, LayerChain.Band band) {
        return Checkpoint.rings(seed, salt).stream()
                .map(column -> at(band, column.getX(), column.getZ()))
                .toList();
    }

    /** Its middle, at its lowest open row, over this column. */
    BlockPos at(LayerChain.Band band, int x, int z) {
        return new BlockPos(x, Zones.span(band, zone).low() + floor, z);
    }

    /** Every chunk that it draws a part of round {@code middle}. */
    public List<ChunkPos> chunks(BlockPos middle) {
        List<ChunkPos> chunks = new ArrayList<>();
        for (int x = (middle.getX() - reachX) >> 4; x <= (middle.getX() + reachX) >> 4; x++) {
            for (int z = (middle.getZ() - reachZ) >> 4; z <= (middle.getZ() + reachZ) >> 4; z++) {
                chunks.add(new ChunkPos(x, z));
            }
        }
        return chunks;
    }
}
