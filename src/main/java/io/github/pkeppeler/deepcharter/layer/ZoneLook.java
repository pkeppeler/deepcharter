package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.layer.CampaignBands.Band;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * How the rock and the crystal of layer 5 (#2563, the user's pick) and the rock of layer 6 (#2717) look at a place: each
 * zone has a look of its own, told by the block's place alone, as {@link RockTint} tells the colour. So the zones need
 * no block and no state of their own, and the client, the scanner and the map all ask here.
 *
 * <p>The rock changes look over the same rows as the tint. There the line between two looks winds up and down through
 * the contact, a few blocks at a time, so it is no straight row and no scatter of single blocks that would read as ore.
 * Crystal changes at the zone's edge itself: a geode, a spire and a point each lie in one zone, so none has two looks.
 *
 * <p>Anywhere else, and as an item, everything has the look its blockstate calls home: a wall that somebody built in
 * town is one look from foot to top.
 */
public enum ZoneLook {
    /** Dark fine-grained rock with pale lines through it, and grey-violet crystal. */
    GEODE_FIELDS,
    /** Pale ice-blue crystal, in plain rock. */
    SINGING_HALLS,
    /** Dark chipped rock. */
    SWITCHBOARD,
    /** Cold ash in thin beds, with cinders dropped into it. */
    CINDER_CRUST,
    /** The scoria as its ores were approved on. */
    ARTERIES,
    /** Plain close-grained stone. */
    CHECKPOINT;

    /** The look of a block that has one look, and of any block outside the rows of its layer. */
    public static final ZoneLook HOME = SINGING_HALLS;

    /**
     * A layer whose zones look unlike: its rock, the look that the rock's own textures are, and every look by its zone,
     * top first, with the rows of the contact under each but the last. Held here, since a mesh asks once a block.
     */
    public record Layer(Block rock, ZoneLook home, Band band, List<ZoneLook> zones, List<RockTint.Rows> contacts) {
        private Layer(Block rock, ZoneLook home, Band band, List<ZoneLook> zones) {
            this(
                    rock,
                    home,
                    band,
                    zones,
                    IntStream.range(0, zones.size() - 1)
                            .mapToObj(zone -> RockTint.contactRows(CampaignBands.LAYERS.indexOf(band) + 1, zone))
                            .toList());
        }

        private boolean holds(int y) {
            return y >= band.minY() && y <= band.maxY();
        }

        /** The look of the layer's rock, and of the rock an ore sits in, in the layer's rows. */
        private ZoneLook ofRock(int x, int y, int z) {
            for (int zone = 0; zone < contacts.size(); zone++) {
                RockTint.Rows rows = contacts.get(zone);
                // Quick for all but the contact's own rows.
                if (y >= rows.low() && (y > rows.high() || y >= rows.low() + line(x, z, zone, rows.size()))) {
                    return zones.get(zone);
                }
            }
            return zones.getLast();
        }

        private ZoneLook ofCrystal(int y) {
            return zones.get(Zones.index(zones.size(), band.minY(), band.height(), y));
        }
    }

    private static final Layer LATTICE = new Layer(
            LayerBlocks.HORNFELS,
            SINGING_HALLS,
            CampaignBands.LAYER_5,
            List.of(GEODE_FIELDS, SINGING_HALLS, SWITCHBOARD));
    private static final Layer MAGMA_BELT = new Layer(
            LayerBlocks.SCORIA, ARTERIES, CampaignBands.LAYER_6, List.of(CINDER_CRUST, ARTERIES, CHECKPOINT));

    /** Every layer whose zones look unlike. */
    public static final List<Layer> LAYERS = List.of(LATTICE, MAGMA_BELT);

    /** Blocks between two places where the height of a contact's line is drawn; between them it runs smooth. */
    private static final int WINDS = 9;

    /** Whether anything at height {@code y} may look other than {@link #HOME}. */
    public static boolean hasLooks(int y) {
        return LATTICE.holds(y) || MAGMA_BELT.holds(y);
    }

    /** The look of {@code state} at {@code pos}: {@link #HOME} for a block that has one look. */
    public static ZoneLook of(BlockState state, BlockPos pos) {
        int y = pos.getY();
        if (!hasLooks(y)) {
            return HOME;
        }
        Layer layer = LATTICE.holds(y) ? LATTICE : MAGMA_BELT;
        if (RockTint.rockOf(state) == layer.rock()) {
            return layer.ofRock(pos.getX(), y, pos.getZ());
        }
        return layer == LATTICE && isCrystal(state.getBlock()) ? layer.ofCrystal(y) : HOME;
    }

    /** The layer in whose rock {@code state} sits, drawing the rock round itself, as an ore does. */
    public static Optional<Layer> sitsIn(BlockState state) {
        Block rock = RockTint.rockOf(state);
        return LAYERS.stream()
                .filter(layer -> layer.rock() == rock && state.getBlock() != rock)
                .findFirst();
    }

    private static boolean isCrystal(Block block) {
        return block == LayerBlocks.LATTICE_CRYSTAL || block == LayerBlocks.CRYSTAL_CLUSTER;
    }

    /** How many rows over the contact's foot its line runs at a column, 0 to {@code rows}. */
    private static int line(int x, int z, int contact, int rows) {
        int cellX = Math.floorDiv(x, WINDS);
        int cellZ = Math.floorDiv(z, WINDS);
        double wayX = smooth(Math.floorMod(x, WINDS) / (double) WINDS);
        double wayZ = smooth(Math.floorMod(z, WINDS) / (double) WINDS);
        double near = mix(height(cellX, cellZ, contact), height(cellX + 1, cellZ, contact), wayX);
        double far = mix(height(cellX, cellZ + 1, contact), height(cellX + 1, cellZ + 1, contact), wayX);
        return (int) Math.round(mix(near, far, wayZ) * rows);
    }

    private static double smooth(double way) {
        return way * way * (3 - 2 * way);
    }

    private static double mix(double from, double to, double way) {
        return from + (to - from) * way;
    }

    /** A share from 0 to 1 that is the same for one place, always. */
    private static double height(int cellX, int cellZ, int contact) {
        int hash = cellX * 0x1F1F1F1F ^ cellZ * 0x5F356495 ^ contact * 0x2C1B3C6D;
        hash = (hash ^ hash >>> 15) * 0x2C1B3C6D;
        hash = (hash ^ hash >>> 12) * 0x297A2D39;
        return ((hash ^ hash >>> 15) & 0xFFFF) / (double) 0xFFFF;
    }
}
