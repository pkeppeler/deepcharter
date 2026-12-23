package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.outpost.OutpostTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.OreBlocks;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.test.support.balance.ZoneOre.Ware;
import java.util.List;
import net.minecraft.world.level.block.Blocks;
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
    /** The share of its best climb that a loaded pod must keep: a pilot takes no ore that nearly grounds them. */
    private static final double LEAST_CLIMB = 0.5;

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
            @Nullable Luck luck) {
        double shaft = rowsAbove(layer) + rowsBefore;
        double sale = outpost(layer) > 0 ? OutpostTuning.DEFAULT.sellPercent() / 100.0 : 1;
        List<Ware> picked = zone.picked(pilot.get(Assumption.SEEN_PER_TAKEN));
        double pickedValue = 0;
        double pickedMass = 0;
        for (Ware ware : picked) {
            pickedValue += ware.share() * price(ware, layer, sale);
            pickedMass += ware.share() * ware.mass();
        }
        double boredPerRow = 0;
        double boredValue = 0;
        double boredMass = 0;
        double yield = pilot.get(Assumption.BORE_YIELD) * zone.rockShare() * chassis.slabCells();
        for (Ware ware : zone.inRock()) {
            boredPerRow += yield * ware.share();
            boredValue += yield * ware.share() * price(ware, layer, sale);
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
        double leastClimb = LEAST_CLIMB * EarlyRunModel.climbSpeed(stats, 0f);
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
                                / (stats.horizontalSpeed() * TICKS_PER_SECOND);
                drill = PodDrill.drillTicks(stats, oreHardness(), depth) / TICKS_PER_SECOND;
                moreOres = 1;
                if (luck == null) {
                    moreValue = pickedValue;
                    moreMass = pickedMass;
                } else {
                    Ware next = luck.next(zone);
                    moreValue = price(next, layer, sale);
                    moreMass = next.mass();
                }
            } else if (rows >= rowsLeft) {
                end = End.ZONE_DONE;
                break;
            } else {
                fly = (1 - zone.rockShare()) / (EarlyRunModel.DRIVE_DOWN_SINK * TICKS_PER_SECOND);
                drill = zone.rockShare()
                        * PodDrill.drillTicks(stats, Blocks.STONE.defaultDestroyTime(), depth)
                        / TICKS_PER_SECOND;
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
        long litrePrice =
                FuelTuning.DEFAULT.pricePerLitre() * (outpost(layer) > 0 ? OutpostTuning.DEFAULT.fuelPriceFactor() : 1);
        double costs = litres * litrePrice
                + pilot.get(Assumption.HULL_LOST) * RepairTuning.DEFAULT.repairCostPerHp()
                + (zone.companyRock() ? pilot.get(Assumption.CHARGES) * Consumable.BLASTING_CHARGE.price() : 0);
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
        return OreBlocks.of(WorkOrder.MORALE_INITIATIVE.ore()).defaultDestroyTime();
    }

    /**
     * What one ware brings: the terminal's price where the dive ends, or for Silverium its share of the Morale
     * Initiative's reward once the Personnel Office posts the order, which repeats without end and pays in full at an
     * outpost too. (A) The office is awake from a crew's first dive into the layer where its fuse turns up.
     */
    private static double price(Ware ware, int layer, double sale) {
        WorkOrder order = WorkOrder.MORALE_INITIATIVE;
        return ware.silver()
                        && order.repeatable()
                        && layer
                                >= FuseFinds.where(Building.PERSONNEL_OFFICE)
                                        .map(FuseFinds.Where::layer)
                                        .orElse(1)
                ? order.reward() / (double) order.quantity()
                : ware.value() * sale;
    }
}
