package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

/**
 * The zones of a layer: equal parts by height, top to bottom, named in the lore canon (section 11). Layers 1 to 3 have
 * three and the Drowned Deep four (#2162), so every rule takes the layer's count ({@link #count}). Each zone is also a
 * biome, {@code deepcharter:<name>}, which the layer's biome source places by the same rule.
 */
public final class Zones {
    /** The most zones a layer has (SPEC section 3: 2 to 4). */
    public static final int MAX_COUNT = 4;

    /** Zone names per layer (index 0 is layer 1), top to bottom. A layer with no entry has no zones yet. */
    private static final List<List<String>> NAMES = List.of(
            List.of("topsoil_claims", "stone_benches", "deep_claim"),
            List.of("upper_levels", "shift_change", "prospectors_run"),
            List.of("garden", "spore_fields", "quiet"),
            List.of("seep", "drowned_road", "black_water", "basin"));

    private Zones() {}

    /**
     * One zone of one layer.
     *
     * @param layer the layer, counted from 1
     * @param index 0 for the top third, 2 for the bottom
     * @param id    the biome of the zone, {@code deepcharter:<name>}
     */
    public record Zone(int layer, int index, Identifier id) {}

    /** Checks at server start that the names cover every layer of the chain, as the overworld lays it out. */
    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(
                server -> requireNamesFor(LayerChain.layerCount(server.overworld())));
    }

    /** A chain with a layer that has no zone names is a bug, found at start-up and not on a tick. */
    public static void requireNamesFor(int layers) {
        if (layers > NAMES.size()) {
            throw new IllegalStateException(
                    "The chain has " + layers + " layers but only " + NAMES.size() + " have zone names");
        }
    }

    /** The zone at {@code y}; empty on the surface and outside the layer's height, so any player Y is safe to ask. */
    public static Optional<Zone> of(Level level, int y) {
        Optional<Band> band = LayerChain.layerAt(level, y);
        if (band.isEmpty()) {
            return Optional.empty();
        }
        return of(band.get().layer(), band.get().minY(), band.get().height(), y);
    }

    /** The zone at {@code y} of a layer of {@code height} blocks from {@code minY}; empty for an unnamed layer or an outside y. */
    public static Optional<Zone> of(int layer, int minY, int height, int y) {
        if (layer < 1 || layer > NAMES.size() || y < minY || y >= minY + height) {
            return Optional.empty();
        }
        int index = index(count(layer), minY, height, y);
        return Optional.of(new Zone(layer, index, biome(layer, index)));
    }

    /** How many zones layer {@code layer} (counted from 1) has; the layer must have zones defined. */
    public static int count(int layer) {
        if (layer < 1 || layer > NAMES.size()) {
            throw new IllegalStateException("Layer " + layer + " has no zones defined");
        }
        return NAMES.get(layer - 1).size();
    }

    /** Which zone of {@code band} holds {@code y}: 0 for the top one. */
    public static int index(Band band, int y) {
        return index(count(band.layer()), band.minY(), band.height(), y);
    }

    /** Which zone of the campaign layer {@code band} holds {@code y}: 0 for the top one. */
    public static int index(CampaignBands.Band band, int y) {
        return index(count(CampaignBands.layerOf(band)), band.minY(), band.height(), y);
    }

    /**
     * Which of {@code zones} equal parts of the {@code height} blocks from {@code minY} holds {@code y}: 0 for the top
     * part, {@code zones - 1} for the bottom.
     */
    public static int index(int zones, int minY, int height, int y) {
        if (y < minY || y >= minY + height) {
            throw new IllegalArgumentException(
                    "y=" + y + " is outside the layer's " + minY + ".." + (minY + height - 1));
        }
        return zones - 1 - (int) ((long) (y - minY) * zones / height);
    }

    /**
     * The heights of one zone, both ends included.
     *
     * @param low  the lowest Y of the zone
     * @param high the highest Y of the zone
     */
    public record Span(int low, int high) {
        public int size() {
            return high - low + 1;
        }
    }

    /** The Y range of zone {@code index} (0 for the top one) of {@code band}. */
    public static Span span(Band band, int index) {
        return span(count(band.layer()), band.minY(), band.height(), index);
    }

    /** The Y range of zone {@code index} (0 for the top one) of the campaign layer {@code band}. */
    public static Span span(CampaignBands.Band band, int index) {
        return span(count(CampaignBands.layerOf(band)), band.minY(), band.height(), index);
    }

    /**
     * The Y range of part {@code index} (0 for the top one) of {@code zones} equal parts of {@code height} blocks from
     * {@code minY}: the Ys for which {@link #index} answers it.
     */
    public static Span span(int zones, int minY, int height, int index) {
        if (index < 0 || index >= zones) {
            throw new IllegalArgumentException("A layer has zones 0 to " + (zones - 1) + ", not " + index);
        }
        int low = minY + Math.ceilDiv((zones - 1 - index) * height, zones);
        int high = index == 0 ? minY + height - 1 : minY + Math.ceilDiv((zones - index) * height, zones) - 1;
        return new Span(low, high);
    }

    /** The biome of a zone; the layer must have zones defined. */
    private static Identifier biome(int layer, int index) {
        count(layer);
        return Identifier.fromNamespaceAndPath(
                DeepCharter.MOD_ID, NAMES.get(layer - 1).get(index));
    }
}
