package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.Gain;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import net.minecraft.resources.Identifier;

/**
 * Every ore the mod adds. Value and reference mass are the original game's (dollars, and ore mass in its own unit) up
 * to Einsteinium; {@link #mass()} is the mass in pod units. Cicatrium is not in the original and its numbers are
 * invented: it is layer 2's dearest ore (#1445, user decision), and the Prospector restore takes Einsteinium (#1679).
 * Cobaltium, Fermium, Mendelevium, layer 4's Nobelium and Lawrencium (#2162) and layer 5's Emerald and Ruby (#2563) are
 * the ladder past Einsteinium (#1685, ADR 0143): two sale ores a layer, each price about 1.6 times the one below. The
 * declaration order is the network and save ordinal, so a new ore goes last; a list a player reads by price uses
 * {@link #byPrice()}.
 */
public enum OreType {
    IRONIUM("ironium", 30, 1),
    BRONZIUM("bronzium", 60, 1),
    SILVERIUM("silverium", 100, 1),
    GOLDIUM("goldium", 250, 2),
    PLATINIUM("platinium", 750, 3),
    EINSTEINIUM("einsteinium", 2000, 4),
    CICATRIUM("cicatrium", 2500, 2),
    COBALTIUM("cobaltium", 1200, 3),
    FERMIUM("fermium", 3200, 4),
    MENDELEVIUM("mendelevium", 5000, 5),
    NOBELIUM("nobelium", 8000, 5),
    LAWRENCIUM("lawrencium", 12500, 6),
    EMERALD("emerald", 20000, 6),
    RUBY("ruby", 32000, 7),
    RUTHERFORDIUM("rutherfordium", 50000, 8),
    DUBNIUM("dubnium", 80000, 9);

    /** Read from the values, so a price change reorders it; a tie keeps the declaration order. */
    private static final List<OreType> BY_PRICE = Arrays.stream(values())
            .sorted(Comparator.comparingInt(OreType::value).reversed())
            .toList();

    private final String name;
    private final int referenceMass;
    private final Gain.Ware sale;

    OreType(String name, int value, int referenceMass) {
        this.name = name;
        this.referenceMass = referenceMass;
        this.sale = Economy.ware("ore/" + name, value);
    }

    /** Every ore by {@link #value()}, dearest first. */
    public static List<OreType> byPrice() {
        return BY_PRICE;
    }

    /** What a terminal pays for one, in dollars. */
    public int value() {
        return (int) sale.dollars();
    }

    /** What selling it pays a charter. */
    public Gain.Ware sale() {
        return sale;
    }

    /** Mass of one in pod units, the unit of engine power: what it adds to a pod's cargo mass and to a carrier's load. */
    public float mass() {
        return referenceMass * OreTuning.DEFAULT.massScale();
    }

    /** The id of the ore item. */
    public Identifier itemId() {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name);
    }

    /** The id of the ore block, which the drill turns into the ore item. */
    public Identifier blockId() {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name + "_ore");
    }
}
