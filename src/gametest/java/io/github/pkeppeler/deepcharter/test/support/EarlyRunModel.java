package io.github.pkeppeler.deepcharter.test.support;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodLinerTuning;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodRockBite;
import io.github.pkeppeler.deepcharter.pod.PodRockBiteTuning;
import io.github.pkeppeler.deepcharter.pod.PodSounderTuning;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import net.minecraft.world.level.block.Blocks;

/**
 * What a run of a Mole earns, worked out from the data the game runs on (issue 201): the ore chances of a zone, the ore values,
 * the pod's stats and the fuel price. It counts the expected ore of a bore, not a sampled one, so it never flakes.
 *
 * <p>A run is a vertical bore of {@code n} slabs from the bottom of an old shaft, and the climb back up. {@code n} is the most
 * slabs that the tank pays for. Its assumptions are the ones marked (A) below.
 *
 * <p>A run starts at one of two places ({@link Start}). A layer 1 run starts at the surface, with fuel bought and ore sold at the colony.
 * A layer 2 run ({@link #layerTwoRun}) starts at the charter's outpost on the layer 1 floor (#320): the pod is already at the
 * bottom of the shaft with a full tank, it climbs only the slabs it bored, and the outpost pays the fuel and the ore at its own prices.
 */
public final class EarlyRunModel {
    /** (A) The share of the expected ore that a player really gets: bore steps that miss a vein, a company rock to go round, a dead end. */
    public static final double YIELD = 0.7;

    /** (A) Blocks per tick that a pilot braking down a shaft holds the pod at: under the 0.7 landing speed, with room for the pilot's overshoot. */
    public static final double DRIVE_DOWN_SINK = 0.6;

    /**
     * (A) The share of a tank that one pricing run burns. The prices are counted in runs, and a run was a whole tank at
     * the original's burn rates. Issue 963 slowed the burn to a seventh so that a first tank lasts minutes of play, and
     * left the drill and the ore alone, so what a run earns for the minute it takes is as it was: a run stays the trip
     * a seventh of the tank paid for, and "runs to afford" keeps its meaning. A pilot who burns the whole tank makes
     * seven runs of ore, but the bay is full long before, so the model keeps the old run. Issue 1596 made a tank last
     * 70% as long (the burn is 1 / 0.7 times higher), so the same run now takes 1 / 0.7 times the share of the tank.
     */
    public static final double PRICING_RUN_TANK_SHARE = 1.0 / 7.0 / 0.7;

    /**
     * (A) The tank litres the economy was priced on, by tank tier: the ladder before #1596 flattened it (see
     * {@link UpgradeTuning}). A run is a share of the tank, so the smaller tanks would shorten every tier's pricing run
     * and make every part dearer in runs; #1596 asked for less fuel, not dearer parts, so a tier's run is still priced
     * on its old tank. {@link #pricingTankLitres} reads the tier off the live ladder, so a retuned ladder still prices
     * each tier here.
     */
    private static final float[] PRICING_TANK_LITRES_BY_TIER = {10f, 15f, 25f, 40f, 60f, 100f, 150f};

    private static final int TICKS_PER_SECOND = 20;

    /** Where a run starts and ends: the surface (the colony's terminals, the whole shaft to climb) or the outpost at the bottom of the shaft. */
    private enum Start {
        SURFACE,
        OUTPOST;

        /** The dollars a litre costs where the run refuels. */
        long pricePerLitre() {
            long colony = FuelTuning.DEFAULT.pricePerLitre();
            return this == OUTPOST ? colony * OutpostTuning.DEFAULT.fuelPriceFactor() : colony;
        }

        /** The share of the colony's price that ore sells for where the run sells. */
        double sellShare() {
            return this == OUTPOST ? OutpostTuning.DEFAULT.sellPercent() / 100.0 : 1.0;
        }
    }

    private EarlyRunModel() {}

    /**
     * The ore of a zone: the chance of each ore for one stone block, Cicatrium apart. Cicatrium sells (it is the
     * dearest ore, #1445), but a run finds it once in many, so it is kept out of a run's income and the price bands
     * measure the steady haul; {@code EconomyAffordabilityTest} caps what it adds in expectation.
     */
    public record Zone(Map<OreType, Double> chances, double cicatriumChance) {
        /** The zone's fill, read from the same JSON that the world generator reads. */
        public static Zone load(String name) {
            Map<OreType, Double> chances = new EnumMap<>(OreType.class);
            double cicatriumChance = 0;
            for (JsonElement entry : json("/data/deepcharter/worldgen/feature/fill_" + name + ".json")
                    .getAsJsonArray("ores")) {
                String block = entry.getAsJsonObject().get("block").getAsString();
                double chance = entry.getAsJsonObject().get("chance").getAsDouble();
                for (OreType type : OreType.values()) {
                    if (type.blockId().toString().equals(block)) {
                        if (type == OreType.CICATRIUM) {
                            cicatriumChance = chance;
                        } else {
                            chances.put(type, chance);
                        }
                    }
                }
            }
            return new Zone(chances, cicatriumChance);
        }

        public double oreChance() {
            return chances.values().stream().mapToDouble(Double::doubleValue).sum();
        }

        double valuePerBlock() {
            return chances.entrySet().stream()
                    .mapToDouble(entry -> entry.getValue() * entry.getKey().value())
                    .sum();
        }
    }

    /**
     * One run: how deep it bores, the fuel it burns, the ore it brings and what that is worth, before and after fuel, and the
     * Cicatrium it finds (in expectation, so a fraction), which is not in its income.
     */
    public record Run(int slabs, double litres, double ores, double gross, double net, double cicatrium) {
        /** Runs to earn {@code price}, rounded up. */
        public int toAfford(long price) {
            return (int) Math.ceil(price / net);
        }
    }

    /**
     * The litres to bore {@code blocks} slabs straight down from the surface in one go, with no climb back: the cost of a first
     * descent that cannot refuel at the pump. The way back down an open shaft is a braked drive instead (see {@link #driveDownLitres}).
     */
    public static double boreLitres(Zone zone, PodStats stats, int blocks) {
        double litres = 0;
        for (int slab = 1; slab <= blocks; slab++) {
            litres += slabSeconds(Chassis.MOLE, zone, stats, slab - 0.5)
                    * (stats.drillingLitresPerSecond() + stats.idleLitresPerSecond());
        }
        return litres;
    }

    /**
     * The litres to drive down {@code blocks} of open shaft with the rotor braking (#319). (A) The pilot holds the sink at
     * {@link #DRIVE_DOWN_SINK}, under the hard landing speed. Holding a speed takes the rotor for the share of ticks in which gravity
     * is paid back ({@code gravity / thrustAcceleration}); those ticks burn the moving rate and the others the idle rate.
     */
    public static double driveDownLitres(PodStats stats, int blocks) {
        return driveDownLitres(stats, blocks, 0f);
    }

    /**
     * As {@link #driveDownLitres(PodStats, int)} for a pod that carries {@code extraMass} (a spoil hopper's bay and a brick rack, see
     * {@link #hopperMass}). Mass cuts lift, and lift scales the rotor's thrust, so holding the sink takes the rotor for a larger share of the ticks.
     */
    public static double driveDownLitres(PodStats stats, int blocks, float extraMass) {
        double seconds = blocks / (DRIVE_DOWN_SINK * TICKS_PER_SECOND);
        double thrustShare =
                PodTuning.DEFAULT.movement().gravity() / (stats.thrustAcceleration() * liftShare(stats, extraMass));
        return seconds
                * (thrustShare * stats.movingLitresPerSecond() + (1 - thrustShare) * stats.idleLitresPerSecond());
    }

    /** (A) The mass of a full spoil bay and a full brick rack: what a pod with a hopper adds to the cargo mass at worst. */
    public static float hopperMass() {
        PodLiningTuning tuning = PodLiningTuning.DEFAULT;
        return tuning.spoilCapacity() * tuning.spoilMass() + tuning.brickCapacity() * tuning.brickMass();
    }

    /** The share of the engine's power that is lift once {@code extraMass} is aboard (ore is not counted: a run that climbs home climbs light). */
    public static double liftShare(PodStats stats, float extraMass) {
        return Math.max(0, stats.enginePower() - extraMass) / stats.enginePower();
    }

    /**
     * Blocks per tick the rotor climbs at, as {@code PodMovement} works it out: each tick adds the thrust and takes gravity, and drag keeps a
     * share, so the speed settles where the two balance, and the rotor's own cap ({@code maxClimbSpeed}) limits it.
     */
    public static double climbSpeed(PodStats stats, float extraMass) {
        PodTuning.Movement movement = PodTuning.DEFAULT.movement();
        double thrust = stats.thrustAcceleration() * liftShare(stats, extraMass);
        double settled = (thrust - movement.gravity()) * movement.verticalDrag() / (1 - movement.verticalDrag());
        return Math.max(0, Math.min(stats.maxClimbSpeed(), settled));
    }

    /** Blocks of layer 1, which a run in layer 2 climbs through twice (the shaft is already bored). */
    public static int layerOneBlocks() {
        return CampaignBands.layer(1).height();
    }

    /** Blocks of layer 2, which a run in layer 3 drives down and climbs back from the outpost on the layer 1 floor. */
    public static int layerTwoBlocks() {
        return CampaignBands.layer(2).height();
    }

    /** The zone names of {@code layer}, top to bottom: the names of their fill files ({@code fill_<name>.json}). */
    public static List<String> zoneNames(int layer) {
        List<String> names = new ArrayList<>();
        int zones = Zones.count(layer);
        for (int index = 0; index < zones; index++) {
            // A layer of one block a zone from y=0: its top block is the top zone.
            names.add(Zones.of(layer, 0, zones, zones - 1 - index)
                    .orElseThrow(() -> new IllegalStateException("layer " + layer + " has no zone names"))
                    .id()
                    .getPath());
        }
        return names;
    }

    /** Every ore that a zone of layers 1 to {@code deepest} places, by its fill JSON, Cicatrium included. */
    public static Set<OreType> oresOfLayers(int deepest) {
        Set<OreType> ores = EnumSet.noneOf(OreType.class);
        for (int layer = 1; layer <= deepest; layer++) {
            for (String name : zoneNames(layer)) {
                Zone zone = Zone.load(name);
                ores.addAll(zone.chances().keySet());
                if (zone.cicatriumChance() > 0) {
                    ores.add(OreType.CICATRIUM);
                }
            }
        }
        return ores;
    }

    /** The stats of a Mole with the given part tiers (0 for stock), as PodComponents would scale them. */
    public static PodStats mole(int drillTier, int tankTier, int bayTier) {
        UpgradeTuning parts = UpgradeTuning.DEFAULT;
        PodStats stock = PodStats.base();
        return stock.withTicksPerHardness(stock.ticksPerHardness() / parts.ratio(ComponentTrack.DRILL, drillTier))
                .withTankLitres(stock.tankLitres() * parts.ratio(ComponentTrack.FUEL_TANK, tankTier))
                .withCargoSlots(Math.round(stock.cargoSlots() * parts.ratio(ComponentTrack.CARGO_BAY, bayTier)));
    }

    /** The stats of a pod with a liner of {@code tier} (1 or more) fitted: its drill is slower by the tier's share (#339). */
    public static PodStats withLiner(PodStats stats, int tier) {
        return stats.withTicksPerHardness(PodLinerTuning.DEFAULT.tier(tier).slowedDrill(stats.ticksPerHardness()));
    }

    /** The stats of a pod with a seep sounder of {@code tier} (1 or more) fitted: its drill is slower by the tier's share (#373). */
    public static PodStats withSounder(PodStats stats, int tier) {
        return stats.withTicksPerHardness(PodSounderTuning.DEFAULT.tier(tier).slowedDrill(stats.ticksPerHardness()));
    }

    /**
     * A run in {@code zone} below {@code shaftBlocks} of open shaft, from the surface with a full tank. (A) The pod drives down the shaft
     * braked ({@link #driveDownLitres}), the bore goes straight down from its bottom; it
     * climbs back at the rotor's top climb speed; fuel is bought at the surface at {@link FuelTuning}'s price.
     */
    public static Run run(Zone zone, PodStats stats, int shaftBlocks) {
        return run(zone, stats, shaftBlocks, 0f);
    }

    /** As {@link #run(Zone, PodStats, int)} for a pod that carries {@code extraMass}: it slows the climb if the lift falls far enough, and costs rotor fuel on the way down. */
    public static Run run(Zone zone, PodStats stats, int shaftBlocks, float extraMass) {
        return run(Chassis.MOLE, zone, stats, shaftBlocks, extraMass);
    }

    /** As {@link #run(Zone, PodStats, int, float)} for a pod of {@code chassis}: each slab it bores has the chassis' {@link Chassis#slabCells} cells, and so that many chances of ore. */
    public static Run run(Chassis chassis, Zone zone, PodStats stats, int shaftBlocks, float extraMass) {
        return run(Start.SURFACE, chassis, zone, stats, shaftBlocks, shaftBlocks, extraMass);
    }

    /**
     * A run in layer 2, below layer 1's open shaft, that starts at the charter's outpost on the layer 1 floor (#320). (A) The pod is at the
     * bottom of the shaft with a full tank, which it bought at the outpost's pump at the end of its last run; it bores straight down
     * from there, climbs back only the slabs it bored (the crossing puts it in the outpost's hall), and sells to the outpost's terminal. Fuel
     * costs {@link OutpostTuning#fuelPriceFactor} times the colony's price and ore pays {@link OutpostTuning#sellPercent} percent of its value.
     * The first descent of the shaft is not part of it: the pod makes that once, from the surface (see {@link #driveDownLitres}).
     */
    public static Run layerTwoRun(Zone zone, PodStats stats) {
        return layerTwoRun(zone, stats, 0f);
    }

    /** As {@link #layerTwoRun(Zone, PodStats)} for a pod that carries {@code extraMass} (a spoil hopper's bay and a brick rack, see {@link #hopperMass}). */
    public static Run layerTwoRun(Zone zone, PodStats stats, float extraMass) {
        return layerTwoRun(Chassis.MOLE, zone, stats, extraMass);
    }

    /** As {@link #layerTwoRun(Zone, PodStats, float)} for a pod of {@code chassis}. */
    public static Run layerTwoRun(Chassis chassis, Zone zone, PodStats stats, float extraMass) {
        return run(Start.OUTPOST, chassis, zone, stats, layerOneBlocks(), 0, extraMass);
    }

    /**
     * A run in layer 3 (#1685) from the charter's outpost on the layer 1 floor, as {@link #layerTwoRun} starts. (A) The
     * pod drives down layer 2's open shaft braked ({@link #driveDownLitres}), bores straight down into layer 3 from its
     * bottom, climbs back the shaft and the slabs it bored, and buys fuel and sells ore at the outpost's prices. No
     * outpost stands deeper yet (the deeper floors wait for the rating rules), so this is the run that funds layer 3's
     * prices.
     */
    public static Run layerThreeRun(Chassis chassis, Zone zone, PodStats stats, float extraMass) {
        return run(
                Start.OUTPOST, chassis, zone, stats, layerOneBlocks() + layerTwoBlocks(), layerTwoBlocks(), extraMass);
    }

    /**
     * The tank a pricing run of {@code stats} is counted on: the old litres of the tank tier whose capacity it has on
     * the stock Mole's ladder, or its own capacity when it has none of them (a reserve tank on top, or another
     * chassis's tank).
     */
    private static double pricingTankLitres(PodStats stats) {
        float stock = PodStats.base().tankLitres();
        for (int tier = 0; tier < PRICING_TANK_LITRES_BY_TIER.length; tier++) {
            float ladder = stock * UpgradeTuning.DEFAULT.ratio(ComponentTrack.FUEL_TANK, tier);
            if (Math.abs(stats.tankLitres() - ladder) < 1e-3) {
                return PRICING_TANK_LITRES_BY_TIER[tier];
            }
        }
        return stats.tankLitres();
    }

    /**
     * A run whose bore starts {@code depthBlocks} under the surface, at the foot of {@code shaftBlocks} of open shaft
     * that it drives down and climbs back up from where it starts.
     */
    private static Run run(
            Start start,
            Chassis chassis,
            Zone zone,
            PodStats stats,
            int depthBlocks,
            int shaftBlocks,
            float extraMass) {
        int cells = chassis.slabCells();
        double oreChance = zone.oreChance();
        double climbSecondsPerBlock = 1 / (climbSpeed(stats, extraMass) * 20);
        double driveDown = shaftBlocks > 0 ? driveDownLitres(stats, shaftBlocks, extraMass) : 0;
        int slabs = 0;
        double litres = 0;
        for (int next = 1; ; next++) {
            double drillSeconds = slabSeconds(chassis, zone, stats, depthBlocks + next / 2.0);
            double climbBlocks = shaftBlocks + next;
            double climbSeconds = climbBlocks * climbSecondsPerBlock;
            double used = driveDown
                    + drillSeconds * next * stats.drillingLitresPerSecond()
                    + climbSeconds * stats.movingLitresPerSecond()
                    + (drillSeconds * next + climbSeconds) * stats.idleLitresPerSecond();
            if (used > pricingTankLitres(stats) * PRICING_RUN_TANK_SHARE) {
                break;
            }
            slabs = next;
            litres = used;
        }
        double ores = slabs * cells * oreChance * YIELD;
        double averageOre = zone.valuePerBlock() / oreChance;
        double gross = averageOre * Math.min(ores, stats.cargoSlots()) * start.sellShare();
        double cicatrium = slabs * cells * zone.cicatriumChance() * YIELD;
        return new Run(slabs, litres, ores, gross, gross - litres * start.pricePerLitre(), cicatrium);
    }

    /**
     * The seconds {@code run} takes, a Mole's, from {@link #run(Zone, PodStats, int)} with the same arguments (#536): the braked drive down the shaft,
     * the bore of each slab, and the climb. (A) It leaves out the walk to the pump and the processor, which a run of any pod pays alike.
     */
    public static double runSeconds(Zone zone, PodStats stats, int shaftBlocks, Run run) {
        double drive = shaftBlocks / (DRIVE_DOWN_SINK * TICKS_PER_SECOND);
        double bore = slabSeconds(Chassis.MOLE, zone, stats, shaftBlocks + run.slabs() / 2.0) * run.slabs();
        double climb = (shaftBlocks + run.slabs()) / (climbSpeed(stats, 0f) * TICKS_PER_SECOND);
        return drive + bore + climb;
    }

    /** The seconds {@code run} takes, from {@link #layerTwoRun(Zone, PodStats)} with the same stats (#320): the bore of each slab and the climb of those slabs, no drive down the shaft. */
    public static double layerTwoRunSeconds(Zone zone, PodStats stats, Run run) {
        double bore = slabSeconds(Chassis.MOLE, zone, stats, layerOneBlocks() + run.slabs() / 2.0) * run.slabs();
        double climb = run.slabs() / (climbSpeed(stats, 0f) * TICKS_PER_SECOND);
        return bore + climb;
    }

    /**
     * The seconds {@code run} takes, from {@link #layerThreeRun} with the same arguments (#2208): the braked drive down
     * layer 2's shaft, the bore of each slab, and the climb back up both.
     */
    public static double layerThreeRunSeconds(Chassis chassis, Zone zone, PodStats stats, Run run) {
        double drive = layerTwoBlocks() / (DRIVE_DOWN_SINK * TICKS_PER_SECOND);
        double depth = layerOneBlocks() + layerTwoBlocks() + run.slabs() / 2.0;
        double bore = slabSeconds(chassis, zone, stats, depth) * run.slabs();
        double climb = (layerTwoBlocks() + run.slabs()) / (climbSpeed(stats, 0f) * TICKS_PER_SECOND);
        return drive + bore + climb;
    }

    /**
     * The spoil a run brings home in a hopper pod (#470): one for each block of waste rock bored, and no more than the bay holds. (A) Every
     * block that is not ore is waste rock (stone and dirt, the tag {@code waste_rock}), and {@link #YIELD} of the bored blocks count, as it does for ore.
     */
    public static int spoil(Chassis chassis, Zone zone, Run run) {
        double wasteBlocks = run.slabs() * chassis.slabCells() * (1 - zone.oreChance()) * YIELD;
        return (int) Math.min(PodLiningTuning.DEFAULT.spoilCapacity(), Math.floor(wasteBlocks));
    }

    /** Seconds to drill one slab at {@code depthBlocks} below the surface. A slab with ore in it takes as long as its hardest block; the zone fill replaces vanilla stone. */
    private static double slabSeconds(Chassis chassis, Zone zone, PodStats stats, double depthBlocks) {
        float stoneHardness = Blocks.STONE.defaultDestroyTime();
        float oreHardness = zone.chances().keySet().stream()
                .map(type -> OreBlocks.of(type).defaultDestroyTime())
                .max(Float::compare)
                .orElseThrow();
        double slabHasOre = 1 - Math.pow(1 - zone.oreChance(), chassis.slabCells());
        int depthMetres = (int) Math.round(depthBlocks);
        double stoneTicks = PodDrill.drillTicks(stats, stoneHardness, depthMetres);
        double oreTicks = PodDrill.drillTicks(stats, oreHardness, depthMetres);
        return (stoneTicks * (1 - slabHasOre) + oreTicks * slabHasOre) / 20;
    }

    /**
     * One Company rock slab bored by a drill that bites it (#526): the seconds it takes, the litres it burns (the drilling rate times the bite's multiplier, and the
     * idle rate), the hull the cutter's heat costs (no radiator), and what those cost in dollars at the pump and at the repair station.
     */
    public record Bite(double seconds, double litres, double hull, double dollars) {}

    /** (A) The drill's own stats and a slab {@code depthBlocks} below the surface; the heat is repaired at the station's price. */
    public static Bite biteSlab(PodStats stats, double depthBlocks) {
        PodRockBiteTuning bite = PodRockBiteTuning.DEFAULT;
        int depthMetres = (int) Math.round(depthBlocks);
        double seconds = PodRockBite.drillTicks(stats, depthMetres) / (double) TICKS_PER_SECOND;
        double litres =
                seconds * (stats.drillingLitresPerSecond() * bite.fuelMultiplier() + stats.idleLitresPerSecond());
        double hull = seconds * bite.heatHullPerSecond();
        double dollars = litres * FuelTuning.DEFAULT.pricePerLitre() + hull * RepairTuning.DEFAULT.repairCostPerHp();
        return new Bite(seconds, litres, hull, dollars);
    }

    /** The chance that one block of the zone is Company rock, read from the same JSON that the world generator reads (0 for a zone with none). */
    public static double companyRockChance(String zoneName) {
        return hazardChance(zoneName, "deepcharter:company_rock").orElse(0);
    }

    /** The chance that one block of the zone is the hazard {@code blockId}, read from the same JSON that the world generator reads; empty when the zone has no entry for it. */
    public static OptionalDouble hazardChance(String zoneName, String blockId) {
        for (JsonElement entry : json("/data/deepcharter/worldgen/feature/fill_" + zoneName + ".json")
                .getAsJsonArray("hazards")) {
            if (entry.getAsJsonObject().get("block").getAsString().equals(blockId)) {
                return OptionalDouble.of(entry.getAsJsonObject().get("chance").getAsDouble());
            }
        }
        return OptionalDouble.empty();
    }

    /**
     * The chance that one block of the zone is {@code blockId} from its ore list (an ore, a find or buried scrap), read
     * from the same JSON that the world generator reads; 0 for a zone with no entry for it.
     */
    public static double placedChance(String zoneName, String blockId) {
        for (JsonElement entry : json("/data/deepcharter/worldgen/feature/fill_" + zoneName + ".json")
                .getAsJsonArray("ores")) {
            if (entry.getAsJsonObject().get("block").getAsString().equals(blockId)) {
                return entry.getAsJsonObject().get("chance").getAsDouble();
            }
        }
        return 0;
    }

    /** The ids of the ore blocks (finds included) the shipped fill of zone {@code zoneName} places. */
    public static Set<String> placedOres(String zoneName) {
        Set<String> placed = new LinkedHashSet<>();
        for (JsonElement entry : json("/data/deepcharter/worldgen/feature/fill_" + zoneName + ".json")
                .getAsJsonArray("ores")) {
            placed.add(entry.getAsJsonObject().get("block").getAsString());
        }
        return placed;
    }

    private static JsonObject json(String resource) {
        InputStream stream = EarlyRunModel.class.getResourceAsStream(resource);
        if (stream == null) {
            throw new IllegalStateException("no resource " + resource);
        }
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(resource, e);
        }
    }
}
