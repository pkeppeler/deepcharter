package io.github.pkeppeler.deepcharter.outpost;

import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.economy.Income;
import io.github.pkeppeler.deepcharter.economy.Price;
import io.github.pkeppeler.deepcharter.fuel.FuelPrices;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.OreType;
import java.util.OptionalInt;
import net.minecraft.world.level.Level;

/**
 * What a terminal charges and pays depends on where it stands: the colony's own are priced by {@link FuelTuning} and
 * {@link OreType#value()}, and a pump or a sell terminal in a layer, which is an outpost's (SPEC section 11), sells fuel dearer and buys ore
 * for less ({@link OutpostTuning}). The terminals read it on the server and the screens on the client, from the band at the terminal's Y, so both show the
 * price that is charged.
 */
public final class OutpostRates {
    private OutpostRates() {}

    /**
     * The layer that {@code y} in {@code level} is in, or empty on the surface (the colony's level) and in any other
     * dimension.
     */
    public static OptionalInt layerOf(Level level, int y) {
        return LayerChain.layerAt(level, y).stream().mapToInt(Band::layer).findFirst();
    }

    /**
     * True when {@code y} in {@code level} is in a layer of the chain, false on the surface (the colony's level) and in any other
     * dimension. A layer dimension is one layer from its floor to its ceiling; the campaign world's layers are Y bands of one level.
     */
    public static boolean atDepth(Level level, int y) {
        return layerOf(level, y).isPresent();
    }

    /** Dollars one litre costs at a fuel pump at height {@code y} in {@code level}. */
    public static long fuelPricePerLitre(Level level, int y) {
        return fuel(level, y, 1).dollars();
    }

    /** What {@code litres} cost a charter at a fuel pump at height {@code y} in {@code level}. */
    public static Price fuel(Level level, int y, int litres) {
        return FuelPrices.LITRE.price(litres, atDepth(level, y) ? OutpostTuning.DEFAULT.fuelPriceFactor() : 1);
    }

    /** What {@code count} of {@code ware} pay a charter at a sell terminal at height {@code y} in {@code level}. */
    public static Income sale(Level level, int y, Gain.Ware ware, int count) {
        return atDepth(level, y) ? outpostSale(ware, count) : ware.income(count);
    }

    /** A sale at a sell terminal in a layer: each at an outpost's share of its price, rounded down. */
    private static Income outpostSale(Gain.Ware ware, int count) {
        return ware.income(count, OutpostTuning.DEFAULT.sellPercent());
    }

    /**
     * Dollars one {@code ore} sells for at a sell terminal at height {@code y} in {@code level}: a whole number,
     * rounded down.
     */
    public static long orePrice(Level level, int y, OreType ore) {
        return sale(level, y, ore.sale(), 1).dollars();
    }

    /** Dollars one {@code ore} sells for at the colony's ore processor. */
    public static long colonyOrePrice(OreType ore) {
        return ore.value();
    }

    /** Dollars one {@code ore} sells for at a sell terminal in a layer, an outpost's: a whole number, rounded down. */
    public static long outpostOrePrice(OreType ore) {
        return outpostSale(ore.sale(), 1).dollars();
    }

    /**
     * Dollars one find of {@code kind} sells for at a sell terminal at height {@code y} in {@code level}, as ore does
     * (#1659).
     */
    public static long findPrice(Level level, int y, FindKind kind) {
        return sale(level, y, kind.sale(), 1).dollars();
    }

    /** Dollars one find of {@code kind} sells for at the colony's ore processor. */
    public static long colonyFindPrice(FindKind kind) {
        return kind.value();
    }

    /** Dollars one find of {@code kind} sells for at an outpost's sell terminal: a whole number, rounded down. */
    public static long outpostFindPrice(FindKind kind) {
        return outpostSale(kind.sale(), 1).dollars();
    }
}
