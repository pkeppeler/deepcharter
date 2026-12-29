package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HardRock;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodSeals;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodWaterTuning;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.OreBlocks;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.test.support.balance.ZoneOre.Ware;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import org.jspecify.annotations.Nullable;

/**
 * One dive, from leaving the terminals to being ready to leave them again: down the open shaft, ore off the cave walls
 * and out of the bore until the hold is full, the pod can lift no more or the tank says go home, then up, sold, mended
 * and refuelled. It counts expected ore, so a dive holds fractions of one and the same code gives the same dive always.
 *
 * <p>The rock strikes on the way ({@link Hazards}). At each step some share of dives has lost enough hull to go home
 * with what is aboard, and some share is a wreck, which the pilot tows home and has restored, hold and all. So every
 * number here is the average over what can happen, but {@code end} and {@code spare}, which are the dive that nothing
 * cut short.
 *
 * @param seconds   the whole dive, town included
 * @param toSale    seconds from reaching the layer to the sale
 * @param ores      ores and finds sold
 * @param gross     dollars they sold for
 * @param costs     dollars of fuel, hull repair, charges, coolant and wrecks brought back
 * @param litres    fuel burned
 * @param end       what ended it
 * @param rows      rows of the zone it went down
 * @param wallsLeft ores in sight that it left for the next dive
 * @param racked    slag bricks at hand for the next dive
 * @param spare     the share of the tank left on landing
 * @param cutShort  the chance that the pilot went home early for the hull's sake
 * @param wreck     the chance that it ended in a wreck
 * @param limpets   limpets that come to a dive that nothing cuts short
 * @param harm      hull points that the rock takes on average from a dive that nothing cuts short
 * @param stores    what the spoil and the slag bricks aboard weigh on average while it digs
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
        double wallsLeft,
        double racked,
        double spare,
        double cutShort,
        double wreck,
        double limpets,
        double harm,
        double stores) {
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

    static final int FLOODED = PodSeals.FLOODED_LAYER;

    /** Layer 4, the Drowned Deep: its caverns are under water, which drags a pod's drive. */
    private static boolean flooded(int layer) {
        return layer == FLOODED;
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
     * @param racked     slag bricks at hand on leaving
     * @param luck       what each ore taken off a wall is; null for the average of the walls
     * @param prices     what everything costs and pays
     * @param ballast    what the pod weighs more than it does
     */
    static Dive run(
            Pilot pilot,
            RealPods.Fit fit,
            int layer,
            ZoneOre zone,
            double rowsBefore,
            double rowsLeft,
            double walls,
            double racked,
            @Nullable Luck luck,
            Prices prices,
            double ballast) {
        Chassis chassis = fit.chassis();
        PodStats stats = fit.stats();
        double shaft = rowsAbove(layer) + rowsBefore;
        double sale = outpost(layer) > 0 ? OutpostTuning.DEFAULT.sellPercent() / 100.0 : 1;
        double oreWeight = stats.oreWeightShare();
        Aboard picked = Aboard.of(zone.picked(pilot.get(Assumption.SEEN_PER_TAKEN)), 1, layer, sale, prices)
                .lighter(oreWeight);
        double yield = pilot.get(Assumption.BORE_YIELD) * zone.rockShare() * chassis.slabCells();
        Aboard bored = Aboard.of(zone.inRock(), yield, layer, sale, prices).lighter(oreWeight);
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
        double waste = 1 - zone.chanceInRock();
        // A slab takes as long as its hardest block, and the pod's own drill says how hard the layer's rock is to it.
        float rockSlab = rockHardness(layer, fit);
        float oreSlab = Math.max(OreBlocks.of(OreType.IRONIUM).defaultDestroyTime(), rockSlab);
        double oreInSlab = 1 - Math.pow(waste, chassis.slabCells());
        Hazards hazards = new Hazards(pilot, fit, racked, ballast);
        double litres = EarlyRunModel.driveDownLitres(stats, (int) Math.round(shaft), (float) hazards.extraMass());
        double turnBack = pilot.get(Assumption.TURN_BACK);
        Sum sum = new Sum(prices, layer, zone.companyRock() ? pilot.get(Assumption.CHARGES) : 0);
        double sealed = 0;
        double cutShort = 0;
        double wreck = 0;
        End end;
        while (true) {
            // A dive counts its last row whole, which can end a little under the layer's floor.
            int depth = Math.min(
                    LayerTuning.DEFAULT.seaLevel() - CampaignBands.layer(layer).minY(),
                    (int) Math.round(LayerTuning.DEFAULT.seaLevel()
                            - CampaignBands.layer(layer).topExclusive()
                            + rowsBefore
                            + rows));
            double fly;
            double drill;
            Aboard more;
            boolean fromWall = inSight >= 1;
            if (fromWall) {
                fly = pilot.get(Assumption.AIM_SECONDS)
                        + pilot.get(Assumption.SEEN_PER_TAKEN)
                                * zone.flownPerOre()
                                / (stats.horizontalSpeed()
                                        * (flooded(layer) ? PodWaterTuning.DEFAULT.driveShare() : 1)
                                        * TICKS_PER_SECOND);
                // The slab with the ore in it, and those of plain rock on the way to it.
                drill = (Math.min(1, zone.slabsPerOre()) * PodDrill.drillTicks(stats, oreSlab, depth)
                                + Math.max(0, zone.slabsPerOre() - 1) * PodDrill.drillTicks(stats, rockSlab, depth))
                        / TICKS_PER_SECOND;
                if (luck == null) {
                    more = new Aboard(1, picked.value(), picked.mass());
                } else {
                    Ware next = luck.next(zone, prices);
                    more = new Aboard(1, price(next, layer, sale, prices), next.mass()).lighter(oreWeight);
                }
            } else if (rows >= rowsLeft) {
                end = End.ZONE_DONE;
                break;
            } else {
                fly = (1 - zone.rockShare()) / (EarlyRunModel.DRIVE_DOWN_SINK * TICKS_PER_SECOND);
                drill = zone.rockShare()
                        * (oreInSlab * PodDrill.drillTicks(stats, oreSlab, depth)
                                + (1 - oreInSlab) * PodDrill.drillTicks(stats, rockSlab, depth))
                        / TICKS_PER_SECOND;
                more = bored;
            }
            double plainHead = drill;
            drill = hazards.drilling(zone, drill);
            double spoil = waste
                    * (fromWall
                            ? zone.slabsPerOre() * chassis.boreWidth() * chassis.boreHeight()
                            : zone.rockShare() * chassis.slabCells());
            Step step = new Step(more.ores(), more.mass() + hazards.spoilMass(spoil), fly * moving + drill * drilling);
            Room room = new Room(
                    stats.cargoSlots() - ores,
                    mass + hazards.extraMass(),
                    leastClimb,
                    stats.tankLitres() - keep - litres,
                    shaft + rows + 1,
                    moving);
            @Nullable End full = room.ends(stats, step, 1);
            // The last ore or row counts for the share of it that still fits: a pilot picks a lighter ore, or stops
            // halfway, and a part that lifts a little more shows.
            double part = full == null ? 1 : room.most(stats, step);
            litres += part * step.litres();
            work += part * (fly + drill);
            hazards.carry(part * (fly + drill));
            ores += part * more.ores();
            gross += part * more.value();
            mass += part * more.mass();
            hazards.spoil(part * spoil);
            if (fromWall) {
                inSight -= part;
                hazards.ore(zone, depth, part);
            } else {
                rows += part;
                inSight += part * zone.wallPerRow() / pilot.get(Assumption.SEEN_PER_TAKEN);
                hazards.row(zone, depth, part);
            }
            hazards.press();
            double pause = hazards.takePause();
            work += pause;
            litres += pause * stats.idleLitresPerSecond();
            double limpets = hazards.limpets(zone, part * drill);
            if (limpets > 0) {
                sealed += limpets;
                Hazards.Shedding each = hazards.shedding();
                work += limpets * each.seconds();
                litres += limpets * each.litres();
            }
            Hazards.Shedding quiet = hazards.listeners(zone, part * plainHead);
            work += quiet.seconds();
            litres += quiet.litres();
            Hazards.Shedding rest = hazards.beats(zone, part * drill);
            work += rest.seconds();
            litres += rest.litres();
            HullChance.Leaving hurt = hazards.hull().turnBack(turnBack);
            double lost = hazards.hull().takeWrecked();
            if (hurt.share() + lost > 0) {
                double up = upSeconds(stats, shaft + rows, mass + hazards.extraMass());
                Load load = new Load(ores, gross, rows, inSight, hazards.quenched(), hazards.rackedAtHome());
                sum.home(hurt.share(), work + up, litres + up * moving, hurt.hullLost(), load);
                // The pilot rides back, and the tow takes the place of the climb.
                sum.home(lost, work + pilot.get(Assumption.TOW_SECONDS), litres, 0, load);
                sum.costs += lost * towedHome(depth, prices);
                cutShort += hurt.share();
                wreck += lost;
            }
            if (full != null) {
                end = full;
                break;
            }
        }
        double up = upSeconds(stats, shaft + rows, mass + hazards.extraMass());
        HullChance.Leaving whole = hazards.hull().leave();
        sum.home(
                whole.share(),
                work + up,
                litres + up * moving,
                whole.hullLost(),
                new Load(ores, gross, rows, inSight, hazards.quenched(), hazards.rackedAtHome()));
        double town = pilot.get(Assumption.TOWN_SECONDS);
        return new Dive(
                downSeconds(shaft) + sum.seconds + town,
                downSeconds(rowsBefore) + sum.seconds + town / 2,
                sum.ores,
                sum.gross,
                sum.costs,
                sum.litres,
                end,
                sum.rows,
                sum.wallsLeft,
                sum.racked,
                1 - (litres + up * moving) / stats.tankLitres(),
                cutShort,
                wreck,
                sealed,
                hazards.harm(),
                hazards.stores());
    }

    /** What an ore off a wall or a row bored puts in the hold, on average, and what it sells for. */
    private record Aboard(double ores, double value, double mass) {
        /** These with {@code share} of their weight on the rotor: the bay bears the rest. */
        private Aboard lighter(double share) {
            return new Aboard(ores, value, mass * share);
        }

        /** {@code wares}, {@code count} of them in all, each by its share. */
        private static Aboard of(List<Ware> wares, double count, int layer, double sale, Prices prices) {
            double ores = 0;
            double value = 0;
            double mass = 0;
            for (Ware ware : wares) {
                ores += count * ware.share();
                value += count * ware.share() * price(ware, layer, sale, prices);
                mass += count * ware.share() * ware.mass();
            }
            return new Aboard(ores, value, mass);
        }
    }

    /** What the next ore or row brings aboard and burns. */
    private record Step(double ores, double mass, double litres) {}

    /**
     * What the pod has room for.
     *
     * @param ores    slots left in the hold
     * @param mass    what it carries
     * @param climb   the least climb its pilot settles for
     * @param litres  what the tank has over its spare
     * @param blocks  the way home
     * @param burning litres a second on it
     */
    private record Room(double ores, double mass, double climb, double litres, double blocks, double burning) {
        /** What stops the pod from taking {@code part} of {@code step}; null for nothing. */
        private @Nullable End ends(PodStats stats, Step step, double part) {
            if (part * step.ores() > ores) {
                return End.HOLD_FULL;
            }
            double loaded = mass + part * step.mass();
            if (EarlyRunModel.climbSpeed(stats, (float) loaded) < climb) {
                return End.TOO_HEAVY;
            }
            return part * step.litres() + upSeconds(stats, blocks, loaded) * burning > litres ? End.FUEL : null;
        }

        /** The largest part of {@code step} that nothing stops, to a thousandth. */
        private double most(PodStats stats, Step step) {
            double fits = 0;
            double not = 1;
            while (not - fits > 0.001) {
                double half = (fits + not) / 2;
                if (ends(stats, step, half) == null) {
                    fits = half;
                } else {
                    not = half;
                }
            }
            return fits;
        }
    }

    /** What a pod comes home with, and what it leaves behind. */
    private record Load(double ores, double gross, double rows, double wallsLeft, double quenched, double racked) {}

    /** The average over the ways one dive can go: each adds what it brought, times its share. */
    private static final class Sum {
        private final Prices prices;
        private final double litrePrice;
        private final double charges;
        private double seconds;
        private double ores;
        private double gross;
        private double costs;
        private double litres;
        private double rows;
        private double wallsLeft;
        private double racked;

        private Sum(Prices prices, int layer, double charges) {
            this.prices = prices;
            this.litrePrice = prices.of(Entries.of("fuel/litre"))
                    * (outpost(layer) > 0 ? OutpostTuning.DEFAULT.fuelPriceFactor() : 1);
            this.charges = charges;
        }

        /** @param hullLost the hull to mend, already summed over the share */
        private void home(double share, double seconds, double litres, double hullLost, Load load) {
            this.seconds += share * seconds;
            this.litres += share * litres;
            ores += share * load.ores();
            gross += share * load.gross();
            rows += share * load.rows();
            wallsLeft += share * load.wallsLeft();
            racked += share * load.racked();
            costs += share * litres * litrePrice
                    + hullLost * prices.of(Entries.of("repair/hull_point"))
                    + share * charges * prices.of(Entries.of("item/blasting_charge"))
                    + share
                            * load.quenched()
                            * prices.of(Entries.of("fuel/coolant_canister"))
                            / PodCoolantTuning.DEFAULT.quenchesPerCanister();
        }
    }

    /**
     * Dollars to bring a wreck that lies {@code depth} metres down back to work, whatever its chassis: the tug that
     * tows it and the restore, which needs no catalyst for a pod the crew had already.
     */
    static double towedHome(int depth, Prices prices) {
        return prices.of(Entries.of("hangar/tug"))
                + HangarPrices.restoringOwn(depth) * prices.times(Entries.of("hangar/restore"));
    }

    /** Dollars of debt for giving up a wreck that lies {@code depth} metres down. */
    static double givenUp(int depth, Prices prices) {
        return HangarPrices.writeOff(depth) * prices.times(Entries.of("hangar/write_off"));
    }

    /**
     * How hard {@code layer}'s own rock is to the drill of {@code fit}. The rocks share one hardness, checked here, and
     * a drill too weak for the layer's rock takes as many times as long as the game says ({@link HardRock}, ADR 0289).
     */
    private static float rockHardness(int layer, RealPods.Fit fit) {
        List<Float> hardness = new ArrayList<>();
        BuiltInRegistries.BLOCK
                .getTagOrEmpty(LayerBlocks.GROUND)
                .forEach(rock -> hardness.add(rock.value().defaultDestroyTime()));
        if (hardness.stream().distinct().count() != 1) {
            throw new IllegalStateException("the layers' rocks no longer share one hardness " + hardness
                    + ": the progression model's bore has to ask for its layer's");
        }
        int drill = PodComponents.effectiveTier(fit.pod(), ComponentTrack.DRILL);
        return hardness.getFirst()
                * HardRock.slows(LayerBlocks.layerGround(layer).defaultBlockState(), drill);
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
                best = Math.max(best, prices.of(Entries.of("order/" + order.getSerializedName())) / order.quantity());
            }
        }
        return best;
    }
}
