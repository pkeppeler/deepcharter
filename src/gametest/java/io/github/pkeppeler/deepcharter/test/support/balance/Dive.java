package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.fuel.FuelPrices;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodWaterTuning;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairPrices;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.OreBlocks;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.test.support.balance.ZoneOre.Ware;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import org.jspecify.annotations.Nullable;

/**
 * One dive, from leaving the terminals to being ready to leave them again: down the open shaft, ore off the cave walls
 * and out of the bore until the hold is full, the pod can lift no more or the tank says go home, then up, sold, mended
 * and refuelled. It counts expected ore, so a dive holds fractions of one and the same code gives the same dive always.
 *
 * @param seconds   the whole dive, town included
 * @param toSale    seconds from reaching the layer to the sale
 * @param ores      ores and finds sold
 * @param gross     dollars they sold for
 * @param costs     dollars of fuel, hull repair and charges
 * @param litres    fuel burned
 * @param end       what ended it
 * @param rows      rows of the zone it went down
 * @param wallsLeft ores in sight that it left for the next dive
 */
public record Dive(
        double seconds,
        double toSale,
        double ores,
        double gross,
        double costs,
        double litres,
        End end,
        double rows,
        double wallsLeft) {
    private static final double TICKS_PER_SECOND = 20;
    /** What sends a pilot home. */
    public enum End {
        HOLD_FULL("full hold"),
        TOO_HEAVY("weight"),
        FUEL("fuel"),
        ZONE_DONE("end of the zone");

        private final String words;

        End(String words) {
            this.words = words;
        }

        public String words() {
            return words;
        }
    }

    public double net() {
        return gross - costs;
    }

    /**
     * Rows from where a dive into {@code layer} starts, the colony or the nearest outpost above, to the layer's
     * top.
     */
    static int rowsAbove(int layer) {
        return (outpost(layer) > 0 ? CampaignBands.layer(outpost(layer)).minY() : LayerTuning.DEFAULT.seaLevel())
                - CampaignBands.layer(layer).topExclusive();
    }

    /**
     * The deepest layer above {@code layer} whose floor takes an outpost, 0 for none: then dives start at the
     * colony.
     */
    static int outpost(int layer) {
        for (int above = layer - 1; above >= 1; above--) {
            if (above == 1 || above >= OutpostTuning.DEFAULT.deepFloorsFrom()) {
                return above;
            }
        }
        return 0;
    }

    /** Layer 4, the Drowned Deep: its caverns are under water, which drags a pod's drive. */
    private static boolean flooded(int layer) {
        return layer == 4;
    }

    static double downSeconds(double rows) {
        return rows / (EarlyRunModel.DRIVE_DOWN_SINK * TICKS_PER_SECOND);
    }

    static double upSeconds(PodStats stats, double rows, double mass) {
        return rows / (EarlyRunModel.climbSpeed(stats, (float) mass) * TICKS_PER_SECOND);
    }

    /**
     * @param rowsBefore rows of the layer already open above the pod: the zones above this one and what it dug here
     * @param rowsLeft   rows of the zone still to go down
     * @param walls      ores in sight that the last dive left
     * @param luck       what each ore taken off a wall is; null for the average of the walls
     * @param prices     what everything costs and pays
     */
    static Dive run(
            Pilot pilot,
            Chassis chassis,
            PodStats stats,
            int layer,
            ZoneOre zone,
            double rowsBefore,
            double rowsLeft,
            double walls,
            @Nullable Luck luck,
            Prices prices) {
        double shaft = rowsAbove(layer) + rowsBefore;
        double sale = outpost(layer) > 0 ? OutpostTuning.DEFAULT.sellPercent() / 100.0 : 1;
        List<Ware> picked = zone.picked(pilot.get(Assumption.SEEN_PER_TAKEN));
        double pickedValue = 0;
        double pickedMass = 0;
        for (Ware ware : picked) {
            pickedValue += ware.share() * price(ware, layer, sale, prices);
            pickedMass += ware.share() * ware.mass();
        }
        double boredPerRow = 0;
        double boredValue = 0;
        double boredMass = 0;
        double yield = pilot.get(Assumption.BORE_YIELD) * zone.rockShare() * chassis.slabCells();
        for (Ware ware : zone.inRock()) {
            boredPerRow += yield * ware.share();
            boredValue += yield * ware.share() * price(ware, layer, sale, prices);
            boredMass += yield * ware.share() * ware.mass();
        }
        double litres = EarlyRunModel.driveDownLitres(stats, (int) Math.round(shaft));
        double work = 0;
        double rows = 0;
        double ores = 0;
        double gross = 0;
        double mass = 0;
        double inSight = walls;
        double keep = pilot.get(Assumption.SPARE_TANK) * stats.tankLitres();
        double moving = stats.movingLitresPerSecond() + stats.idleLitresPerSecond();
        double drilling = stats.drillingLitresPerSecond() + stats.idleLitresPerSecond();
        double leastClimb = pilot.get(Assumption.LEAST_CLIMB) * EarlyRunModel.climbSpeed(stats, 0f);
        End end;
        while (true) {
            int depth = (int) Math.round(
                    LayerTuning.DEFAULT.seaLevel() - CampaignBands.layer(layer).topExclusive() + rowsBefore + rows);
            double fly;
            double drill;
            double moreOres;
            double moreValue;
            double moreMass;
            boolean fromWall = inSight >= 1;
            if (fromWall) {
                fly = pilot.get(Assumption.AIM_SECONDS)
                        + pilot.get(Assumption.SEEN_PER_TAKEN)
                                * zone.flownPerOre()
                                / (stats.horizontalSpeed()
                                        * (flooded(layer) ? PodWaterTuning.DEFAULT.driveShare() : 1)
                                        * TICKS_PER_SECOND);
                drill = PodDrill.drillTicks(stats, oreHardness(), depth) / TICKS_PER_SECOND;
                moreOres = 1;
                if (luck == null) {
                    moreValue = pickedValue;
                    moreMass = pickedMass;
                } else {
                    Ware next = luck.next(zone, prices);
                    moreValue = price(next, layer, sale, prices);
                    moreMass = next.mass();
                }
            } else if (rows >= rowsLeft) {
                end = End.ZONE_DONE;
                break;
            } else {
                fly = (1 - zone.rockShare()) / (EarlyRunModel.DRIVE_DOWN_SINK * TICKS_PER_SECOND);
                drill = zone.rockShare() * PodDrill.drillTicks(stats, rockHardness(), depth) / TICKS_PER_SECOND;
                moreOres = boredPerRow;
                moreValue = boredValue;
                moreMass = boredMass;
            }
            if (ores + moreOres > stats.cargoSlots()) {
                end = End.HOLD_FULL;
                break;
            }
            if (EarlyRunModel.climbSpeed(stats, (float) (mass + moreMass)) < leastClimb) {
                end = End.TOO_HEAVY;
                break;
            }
            double burned = litres + fly * moving + drill * drilling;
            double home = upSeconds(stats, shaft + rows + 1, mass + moreMass) * moving;
            if (burned + home + keep > stats.tankLitres()) {
                end = End.FUEL;
                break;
            }
            litres = burned;
            work += fly + drill;
            ores += moreOres;
            gross += moreValue;
            mass += moreMass;
            if (fromWall) {
                inSight--;
            } else {
                rows++;
                inSight += zone.wallPerRow() / pilot.get(Assumption.SEEN_PER_TAKEN);
            }
        }
        double up = upSeconds(stats, shaft + rows, mass);
        litres += up * moving;
        double litrePrice =
                prices.of(FuelPrices.LITRE) * (outpost(layer) > 0 ? OutpostTuning.DEFAULT.fuelPriceFactor() : 1);
        double costs = litres * litrePrice
                + pilot.get(Assumption.HULL_LOST) * prices.of(RepairPrices.HULL_POINT)
                + (zone.companyRock()
                        ? pilot.get(Assumption.CHARGES) * prices.of(Consumable.BLASTING_CHARGE.sale())
                        : 0);
        double town = pilot.get(Assumption.TOWN_SECONDS);
        double inLayer = downSeconds(rowsBefore) + work + up;
        return new Dive(
                downSeconds(shaft) + work + up + town,
                inLayer + town / 2,
                ores,
                gross,
                costs,
                litres,
                end,
                rows,
                inSight);
    }

    private static float oreHardness() {
        return OreBlocks.of(OreType.IRONIUM).defaultDestroyTime();
    }

    /** The hardness of the layers' own rock, one for all of them: a rock that differs has to be told by layer. */
    private static float rockHardness() {
        List<Float> hardness = new ArrayList<>();
        BuiltInRegistries.BLOCK
                .getTagOrEmpty(LayerBlocks.GROUND)
                .forEach(rock -> hardness.add(rock.value().defaultDestroyTime()));
        if (hardness.stream().distinct().count() != 1) {
            throw new IllegalStateException("the layers' rocks no longer share one hardness " + hardness
                    + ": the progression model's bore has to ask for its layer's");
        }
        return hardness.getFirst();
    }

    /**
     * What one ware brings: the terminal's price where the dive ends, or for an ore of a repeatable work order its
     * share of the reward, when that is more. Such an order repeats without end and pays in full at an outpost too. (A)
     * The Personnel Office, which posts them, is awake from a crew's first dive into the layer where its fuse turns
     * up.
     */
    private static double price(Ware ware, int layer, double sale, Prices prices) {
        double best = ware.value() * sale;
        int posted = FuseFinds.where(Building.PERSONNEL_OFFICE)
                .map(FuseFinds.Where::layer)
                .orElse(1);
        for (WorkOrder order : WorkOrder.values()) {
            if (order.repeatable() && order.ore() == ware.ore() && layer >= posted) {
                best = Math.max(best, prices.of(order.pay()) / order.quantity());
            }
        }
        return best;
    }
}
