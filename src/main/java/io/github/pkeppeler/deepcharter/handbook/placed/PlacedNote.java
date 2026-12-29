package io.github.pkeppeler.deepcharter.handbook.placed;

import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Mole0117Block;
import io.github.pkeppeler.deepcharter.layer.Zones;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.resources.Identifier;

/**
 * The Notes that the server sets while people play (#2760, ADR 0326), each in one zone of the script
 * (docs/lore/notes.md). The rest are in structures, which set their own.
 */
public enum PlacedNote {
    /** The Garden's Personnel memo. */
    MEMO(12, 3, 0, 44, By.LAMP),
    /** Roz's page in the Spore Fields. */
    SPORES(13, 3, 1, 24, By.LAMP),
    /** The hymn sheet, beside a pod of Convoy Nine. */
    HYMN(17, ConvoyNine.LAYER, ConvoyNine.ROAD_ZONE, 40, By.CONVOY),
    /** Hal's log, in MOLE-0117. */
    MOLE(Mole0117Block.LOG, ConvoyNine.LAYER, 2, 32, By.MOLE),
    /** Roz's page in the Basin. */
    BASIN(19, ConvoyNine.LAYER, ConvoyNine.BASIN_ZONE, 36, By.LAMP),
    /** Roz's page in the Singing Halls. */
    HALLS(20, 5, 1, 64, By.LAMP),
    /** The Switchboard's template printout. */
    PRINTOUT(21, 5, 2, 64, By.LAMP);

    /** What a Note lies by, and is found by. */
    enum By {
        /** A miner's lamp that is still lit. */
        LAMP,
        /** A drowned pod of the convoy, in its lamps; a lamp of its own where there is none. */
        CONVOY,
        /** It is in the Mole. */
        MOLE
    }

    private final int number;
    private final int layer;
    private final int zone;
    private final int sight;
    private final By by;

    PlacedNote(int number, int layer, int zone, int sight, By by) {
        this.number = number;
        this.layer = layer;
        this.zone = zone;
        this.sight = sight;
        this.by = by;
    }

    /** Its number in the script. */
    public int number() {
        return number;
    }

    public Identifier id() {
        return Notes.id(number);
    }

    /** Its layer, counted from 1. */
    public int layer() {
        return layer;
    }

    /** The rows of its zone in {@code band}, which is its layer's. */
    public Zones.Span rows(Band band) {
        return Zones.span(band, zone);
    }

    /**
     * Blocks past which nobody sees anything come there: a little past the end of the zone's fog, or, in the Lattice,
     * whose air is clear, as far off as a lamp is still a speck.
     */
    int sight() {
        return sight;
    }

    By by() {
        return by;
    }

    static Optional<PlacedNote> byNumber(int number) {
        return Arrays.stream(values()).filter(note -> note.number == number).findFirst();
    }
}
