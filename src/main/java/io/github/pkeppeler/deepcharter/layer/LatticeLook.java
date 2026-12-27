package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.layer.CampaignBands.Band;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * How the rock and the crystal of layer 5 look at a place (#2563, the user's pick): each zone has a look of its own,
 * told by the block's place alone, as {@link RockTint} tells the colour. So the zones need no block and no state of
 * their own, and the client, the scanner and the map all ask here.
 *
 * <p>The rock changes look over the same rows as the tint. There the line between two looks winds up and down through
 * the contact, a few blocks at a time, so it is no straight row and no scatter of single blocks that would read as ore.
 * Crystal changes at the zone's edge itself: a geode, a spire and a point each lie in one zone, so none has two looks.
 *
 * <p>Anywhere else, and as an item, everything has the {@link #HOME} look: a wall that somebody built in town is one
 * look from foot to top.
 */
public enum LatticeLook {
    /** Dark fine-grained rock with pale lines through it, and grey-violet crystal. */
    GEODE_FIELDS,
    /** Pale ice-blue crystal, in plain rock. */
    SINGING_HALLS,
    /** Dark chipped rock. */
    SWITCHBOARD;

    /** The look outside layer 5. */
    public static final LatticeLook HOME = SINGING_HALLS;

    private static final Band BAND = CampaignBands.LAYER_5;
    /**
     * Every look by its zone, top first, and the rows of the contact under each but the last: held here, since a mesh
     * asks for them once a block.
     */
    private static final LatticeLook[] ZONES = values();

    private static final RockTint.Rows[] CONTACTS = IntStream.range(0, ZONES.length - 1)
            .mapToObj(zone -> RockTint.contactRows(CampaignBands.LAYERS.indexOf(BAND) + 1, zone))
            .toArray(RockTint.Rows[]::new);

    /** Blocks between two places where the height of a contact's line is drawn; between them it runs smooth. */
    private static final int WINDS = 9;

    /** Whether anything at height {@code y} may look other than {@link #HOME}. */
    public static boolean hasLooks(int y) {
        return y >= BAND.minY() && y <= BAND.maxY();
    }

    /** The look of {@code state} at {@code pos}: {@link #HOME} for a block that has one look. */
    public static LatticeLook of(BlockState state, BlockPos pos) {
        if (!hasLooks(pos.getY())) {
            return HOME;
        }
        if (RockTint.rockOf(state) == LayerBlocks.HORNFELS) {
            return ofRock(pos.getX(), pos.getY(), pos.getZ());
        }
        return isCrystal(state.getBlock()) ? ofCrystal(pos.getY()) : HOME;
    }

    /** Whether {@code state} is something in the layer's rock that draws the rock round itself, as an ore does. */
    public static boolean sitsInRock(BlockState state) {
        return state.getBlock() != LayerBlocks.HORNFELS && RockTint.rockOf(state) == LayerBlocks.HORNFELS;
    }

    private static boolean isCrystal(Block block) {
        return block == LayerBlocks.LATTICE_CRYSTAL || block == LayerBlocks.CRYSTAL_CLUSTER;
    }

    /** The look of the layer's rock, and of the rock an ore sits in, in the layer's rows. */
    private static LatticeLook ofRock(int x, int y, int z) {
        for (int zone = 0; zone < CONTACTS.length; zone++) {
            RockTint.Rows rows = CONTACTS[zone];
            // Quick for all but the contact's own rows.
            if (y >= rows.low() && (y > rows.high() || y >= rows.low() + line(x, z, zone, rows.size()))) {
                return ZONES[zone];
            }
        }
        return SWITCHBOARD;
    }

    private static LatticeLook ofCrystal(int y) {
        return ZONES[Zones.index(ZONES.length, BAND.minY(), BAND.height(), y)];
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
