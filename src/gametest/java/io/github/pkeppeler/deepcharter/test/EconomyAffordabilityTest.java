package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.PartAxis;
import io.github.pkeppeler.deepcharter.pod.PodBrace;
import io.github.pkeppeler.deepcharter.pod.PodBraceTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodRockBiteTuning;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.suit.SuitTrack;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Zone;
import io.github.pkeppeler.deepcharter.test.support.balance.Dive;
import io.github.pkeppeler.deepcharter.test.support.balance.Dives;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for what prices must keep between themselves (#201), and for what is bought again and again as a
 * share of the dive it is used on ({@link Dives}). When a player can afford each part, suit tier and chassis is not
 * here: the progression model gives it in minutes, in {@code balance/snapshot.txt} (ADR 0222). No world is built.
 */
public class EconomyAffordabilityTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(EconomyAffordabilityTest.class);

    /**
     * Cicatrium is the dearest ore (#1445, user decision). What a layer 2 run finds of it in the deepest zone, sold, is
     * at most this share of the run's other income (38% at $2,500, so a seller reaches that zone's bands up to a
     * quarter sooner, accepted as the windfall's intent). Half is room for a retune and still a stop for a price that
     * makes the rare find the reason to dig (mechanics.md, Ore prices and their order).
     */
    private static final double CICATRIUM_SALE_SHARE = 0.5;
    /**
     * A straight layer 1 shaft, paid in blasting charges, costs this many first dives at most (#509, #1458).
     */
    private static final double STRAIGHT_SHAFT_DIVES = 0.84;
    /** The outpost kit's ore is worth at most this share of a layer 2 dive. */
    private static final double OUTPOST_KIT_SHARE_MAX = 0.42;
    /** Mending a stock hull from nothing costs at most this share of a first dive. */
    private static final double FULL_REPAIR_SHARE_MAX = 0.28;
    /** MK 3 nanobots cost at most this share of a layer 3 dive. */
    private static final double MK3_SHARE_MAX = 0.83;
    /**
     * What each repair station item costs, in dives of the layer where it starts to matter: a stock Mole's first dive
     * for layer 1 and a tier 2 Mole's for layer 2 ({@link Dives}). (A) Carried over from the bands in runs (ADR 0222).
     */
    private record Target(boolean layerTwo, double minDives, double maxDives) {}

    private static final Map<Consumable, Target> ITEM_TARGETS = Map.ofEntries(
            Map.entry(Consumable.RESERVE_FUEL_TANK, new Target(false, 0.07, 0.28)),
            Map.entry(Consumable.DYNAMITE, new Target(false, 0.07, 0.28)),
            Map.entry(Consumable.QUANTUM_TELEPORTER, new Target(true, 0.64, 0.85)),
            Map.entry(Consumable.PLASTIC_EXPLOSIVES, new Target(true, 0.106, 0.42)),
            Map.entry(Consumable.BLASTING_CHARGE, new Target(false, 0.07, 0.28)),
            // A layer 2 and 3 tool (#526), so it is held to layer 2.
            Map.entry(Consumable.SHAPED_CHARGE, new Target(true, 0.1, 0.42)),
            Map.entry(Consumable.HULL_NANOBOTS, new Target(true, 0.106, 0.42)),
            // The stronger nanobots (#1671): MK 2 for the hulls of layers 2 and 3; MK 3 for the big hulls
            // of the Prospector era.
            Map.entry(Consumable.HULL_NANOBOTS_MK2, new Target(true, 0.42, 0.85)),
            Map.entry(Consumable.HULL_NANOBOTS_MK3, new Target(true, 1.06, 1.49)),
            Map.entry(Consumable.MATTER_TRANSMITTER, new Target(true, 1.49, 1.70)),
            // The thrown kit (#985) is a round and not a tool.
            Map.entry(Consumable.THROWN_FLARE, new Target(false, 0.014, 0.042)),
            Map.entry(Consumable.THROWN_DECOY, new Target(false, 0.042, 0.084)),
            Map.entry(Consumable.THROWN_CHARGE, new Target(false, 0.098, 0.153)),
            Map.entry(Consumable.TETHER, new Target(false, 0.07, 0.28)),
            Map.entry(Consumable.TOW_CABLE, new Target(false, 0.07, 0.28)),
            // The can alone (#2275): a tool, and under the Reserve Fuel Tank it must not outdo.
            Map.entry(Consumable.FUEL_CAN, new Target(false, 0.05, 0.14)),
            // On foot (#987): the driver is about a sixth of a layer 2 dive.
            Map.entry(Consumable.BOLT_DRIVER, new Target(true, 0.106, 0.42)),
            Map.entry(Consumable.BOLT, new Target(true, 0.0085, 0.106)),
            // A layer 3 item (#1194): a minute of suit.
            Map.entry(Consumable.AIR_CANISTER, new Target(true, 0.106, 0.21)),
            // The hand tools below layer 1 (#1647, ADR 0131): very dear, so the Mole stays the way down.
            // (A) Twice the tier 3 pod drill, whose price #2267 raised, is nearly five dives, and the rock drill at
            // $16,000 is 9.2.
            Map.entry(Consumable.HAND_DRILL, new Target(true, 1.91, 5)),
            Map.entry(Consumable.ROCK_DRILL, new Target(true, 9, 14.4)));

    /** #2195: the handbook says any four ores pay for the first scanner, so four of the cheapest must. */
    @GameTest
    public void anyFourOresPayForTheScanner(GameTestHelper helper) {
        long cheapest = Arrays.stream(OreType.values())
                .mapToLong(OutpostRates::colonyOrePrice)
                .min()
                .orElseThrow();
        long scanner = UpgradeTuning.DEFAULT.price(ComponentTrack.SCANNER, 1);
        if (scanner > 4 * cheapest) {
            throw failure(helper, "the scanner costs $%d, more than four ores of $%d", scanner, cheapest);
        }
        helper.succeed();
    }

    /**
     * The spoil hopper (#313) is the first lava counterplay. It carries a full bay and rack, which cut lift (W2):
     * with no ore aboard the climb must come out as it does without them.
     */
    @GameTest
    public void aFullHopperBayDoesNotSlowTheClimb(GameTestHelper helper) {
        float mass = EarlyRunModel.hopperMass();
        PodStats stock = PodStats.base();
        LOGGER.info(
                "[economy] spoil hopper: a full bay and rack weigh {} of {} engine power", mass, stock.enginePower());
        if (EarlyRunModel.climbSpeed(stock, mass) != stock.maxClimbSpeed()) {
            throw failure(
                    helper,
                    "a full bay and rack of mass %.1f slow the climb to %.3f from the rotor's %.3f",
                    mass,
                    EarlyRunModel.climbSpeed(stock, mass),
                    stock.maxClimbSpeed());
        }
        helper.succeed();
    }

    /** A track's tiers climb in price: each tier costs more than the one below it, so the order they are bought in is the order they are priced in. */
    @GameTest
    public void everySuitTierCostsMoreThanTheOneBelow(GameTestHelper helper) {
        for (SuitTrack track : SuitTrack.values()) {
            for (int tier = 2; tier <= track.maxTier(); tier++) {
                if (track.price(tier) <= track.price(tier - 1)) {
                    throw failure(
                            helper,
                            "suit %s tier %d costs $%d, not more than tier %d's $%d",
                            track,
                            tier,
                            track.price(tier),
                            tier - 1,
                            track.price(tier - 1));
                }
            }
        }
        helper.succeed();
    }

    /**
     * The breach brace (#378) burns ore for hull, and never at a dearer rate than Hull Nanobots charge for the same hull: its cap is the nanobots' price a hull times
     * the hull of one patch. The cheapest ore is a discount inside that, and an ore above the cap is refused (PodBraceTest pins the refusal on a pod).
     */
    @GameTest
    public void theBraceNeverCostsMoreAHullThanNanobotsAndTheCheapestOreIsADiscount(GameTestHelper helper) {
        float hullPerOre = PodBraceTuning.DEFAULT.hullPerOre();
        float nanobotsPerHull = (float) Consumable.HULL_NANOBOTS.price() / RepairTuning.DEFAULT.nanobotHp();
        int cheapest =
                Arrays.stream(OreType.values()).mapToInt(OreType::value).min().orElseThrow();
        LOGGER.info(
                "[economy] brace: cheapest ore ${} for {} hull is ${} a hull; nanobots ${} a hull; the cap is ${} an ore",
                cheapest,
                hullPerOre,
                cheapest / hullPerOre,
                nanobotsPerHull,
                PodBrace.oreValueCap());
        if (!(cheapest / hullPerOre > 0f && cheapest / hullPerOre < nanobotsPerHull)) {
            throw failure(
                    helper,
                    "the cheapest ore patches at $%.2f a hull, which must be under the nanobots' $%.2f",
                    cheapest / hullPerOre,
                    nanobotsPerHull);
        }
        if (Math.abs(PodBrace.oreValueCap() / hullPerOre - nanobotsPerHull) > 0.001f) {
            throw failure(
                    helper,
                    "the cap is the nanobots' rate: $%.2f an ore for %s hull, not $%.2f a hull",
                    PodBrace.oreValueCap(),
                    hullPerOre,
                    nanobotsPerHull);
        }
        for (OreType ore : OreType.values()) {
            boolean allowed = ore.value() <= PodBrace.oreValueCap();
            if (allowed != (ore.value() / hullPerOre <= nanobotsPerHull)) {
                throw failure(
                        helper,
                        "%s at $%d is %s by the cap but costs $%.2f a hull against the nanobots' $%.2f",
                        ore,
                        ore.value(),
                        allowed ? "allowed" : "refused",
                        ore.value() / hullPerOre,
                        nanobotsPerHull);
            }
        }
        helper.succeed();
    }

    /** A coolant canister (#1666) costs this share of a first dive, at least and at most: a round. */
    private static final double CANISTER_SHARE_MIN = 0.042;

    private static final double CANISTER_SHARE_MAX = 0.098;
    /** A full tier 2 rack, the best a Mole takes, costs at most this share of a layer 2 dive, refilled each dive. */
    private static final double MOLE_RACK_SHARE_MAX = 0.149;

    /** Lava defence never eats the dive it protects (#1666). */
    @GameTest
    public void coolantCanistersAreAShareOfTheDiveTheyProtect(GameTestHelper helper) {
        long canister = PodCoolantTuning.DEFAULT.canisterPrice();
        long rack = canister * PodCoolantTuning.DEFAULT.tier(2).canisters();
        double canisterShare = canister / Dives.first().net();
        double rackShare = rack / Dives.of(2).net();
        LOGGER.info(
                "[economy] a canister is {} of a first dive, a Mole's rack {} of a layer 2 dive",
                canisterShare,
                rackShare);
        if (canisterShare < CANISTER_SHARE_MIN
                || canisterShare > CANISTER_SHARE_MAX
                || rackShare > MOLE_RACK_SHARE_MAX) {
            throw failure(
                    helper,
                    "a canister $%d is %.3f of a first dive (%.3f to %.3f), a Mole's rack $%d %.3f of a layer 2 dive (at"
                            + " most %.3f)",
                    canister,
                    canisterShare,
                    CANISTER_SHARE_MIN,
                    CANISTER_SHARE_MAX,
                    rack,
                    rackShare,
                    MOLE_RACK_SHARE_MAX);
        }
        helper.succeed();
    }

    /**
     * Tank refills that a one-way bore of all of layer 1 takes, for a Mole whose tank is of tier 0 to 6, in the deepest
     * zone (it changes drill time per slab through the ore's hardness, so it is the dearest). Literals: a change to the
     * tank ladder, the burn rates (#963 cut them to about a seventh and #1596 raised them by 1 / 0.7, so a bore is 29 L
     * and the tank ladder of 10, 13, 17, 22, 30, 45 and 65 L buys it in 3 refills or fewer), the drill or layer 1's
     * height moves them.
     */
    private static final int[] BORE_TANKS_BY_TANK_TIER = {3, 3, 2, 2, 1, 1, 1};

    private static final int BORE_LITRES = 29;
    /** Litres (in tenths) of a braked drive down layer 1's 192 blocks at 0.6 blocks per tick: 16 s, the rotor on half of it. */
    private static final int DRIVE_DOWN_DECILITRES = 4;
    /** The terminal sink speed of a pod in blocks per tick: gravity 0.08 times drag 0.98 over the 0.02 the drag removes. */
    private static final double FREE_FALL_TERMINAL_SINK = 3.92;

    @GameTest
    public void aOneWayBoreOfLayerOneTakesTheTanksThatTheLadderGives(GameTestHelper helper) {
        Zone zone = Zone.load("deep_claim");
        double litres = EarlyRunModel.boreLitres(zone, PodStats.base(), EarlyRunModel.layerOneBlocks());
        LOGGER.info("[fuel] one-way bore of layer 1: {} L", litres);
        if (BORE_TANKS_BY_TANK_TIER.length != ComponentTrack.FUEL_TANK.maxTier() + 1) {
            throw failure(
                    helper,
                    "the test pins %d tank tiers, the track has %d",
                    BORE_TANKS_BY_TANK_TIER.length,
                    ComponentTrack.FUEL_TANK.maxTier() + 1);
        }
        if (Math.round(litres) != BORE_LITRES) {
            throw failure(helper, "a one-way bore of layer 1 burns %.1f L, expected %d", litres, BORE_LITRES);
        }
        for (int tier = 0; tier < BORE_TANKS_BY_TANK_TIER.length; tier++) {
            // The refill counts are mostly 1 now that a tank is minutes of play (#963), so they pin little: each tier's
            // price must also buy a bigger tank.
            if (tier > 0
                    && !(EarlyRunModel.mole(0, tier, 0).tankLitres()
                            > EarlyRunModel.mole(0, tier - 1, 0).tankLitres())) {
                throw failure(helper, "tank tier %d must hold more than tier %d", tier, tier - 1);
            }
            int tanks = (int) Math.ceil(litres / EarlyRunModel.mole(0, tier, 0).tankLitres());
            LOGGER.info("[fuel] tank tier {}: {} tanks", tier, tanks);
            if (tanks != BORE_TANKS_BY_TANK_TIER[tier]) {
                throw failure(
                        helper,
                        "a tier %d tank needs %d refills for the bore, expected %d",
                        tier,
                        tanks,
                        BORE_TANKS_BY_TANK_TIER[tier]);
            }
        }
        helper.succeed();
    }

    @GameTest
    public void aStockMoleDrivesDownItsOwnShaftBrakedButCannotFallDownIt(GameTestHelper helper) {
        PodStats stock = PodStats.base();
        double litres = EarlyRunModel.driveDownLitres(stock, EarlyRunModel.layerOneBlocks());
        LOGGER.info("[fuel] a braked drive down layer 1's shaft burns {} L of a {} L tank", litres, stock.tankLitres());
        if (Math.round(litres * 10) != DRIVE_DOWN_DECILITRES) {
            throw failure(
                    helper,
                    "a braked drive down the shaft burns %.2f L, expected %.1f",
                    litres,
                    DRIVE_DOWN_DECILITRES / 10.0);
        }
        if (EarlyRunModel.DRIVE_DOWN_SINK > stock.hardLandingSpeed()
                || HardLanding.hullDamage(stock, FREE_FALL_TERMINAL_SINK, 1f) < stock.maxHull()) {
            throw failure(
                    helper,
                    "a braked drive at %s should land softly and a free fall at %s should wreck a stock hull",
                    EarlyRunModel.DRIVE_DOWN_SINK,
                    FREE_FALL_TERMINAL_SINK);
        }
        helper.succeed();
    }

    /**
     * The ore in the outpost kit's recipe (four Bronzium, two Ironium) is worth less than half a layer 2 dive, so a
     * charter builds its outpost on the first one.
     */
    @GameTest
    public void theOutpostKitsOreCostsLessThanHalfALayerTwoDive(GameTestHelper helper) {
        long ore = 4L * OreType.BRONZIUM.value() + 2L * OreType.IRONIUM.value();
        double dive = Dives.of(2).net();
        LOGGER.info("[economy] outpost kit: ${} of ore against a layer 2 dive of ${}", ore, Math.round(dive));
        if (ore > OUTPOST_KIT_SHARE_MAX * dive) {
            throw failure(
                    helper,
                    "the outpost kit's ore is worth $%d, more than %.2f of a layer 2 dive of $%.0f",
                    ore,
                    OUTPOST_KIT_SHARE_MAX,
                    dive);
        }
        helper.succeed();
    }

    /**
     * Each tier costs at least twice the one below. Two tracks miss it from tier 1 to 2, and are only asked to cost
     * more: tier 1 is what it cost before it was crafted (#2195), and the heat shield's $750 to $1,250 and the coolant
     * system's $400 to $500 were set when tier 1 was not sold.
     */
    @GameTest
    public void everyTierCostsMoreThanTheOneBelow(GameTestHelper helper) {
        for (ComponentTrack track : ComponentTrack.values()) {
            for (int tier = 2; tier <= track.maxTier(); tier++) {
                long below = UpgradeTuning.DEFAULT.price(track, tier - 1);
                long price = UpgradeTuning.DEFAULT.price(track, tier);
                boolean closeStep =
                        tier == 2 && (track == ComponentTrack.HEAT_SHIELD || track == ComponentTrack.COOLANT);
                if (closeStep ? price <= below : price < 2 * below) {
                    throw failure(
                            helper,
                            "%s tier %d costs $%d, not enough over the $%d of tier %d",
                            track.id(),
                            tier,
                            price,
                            below,
                            tier - 1);
                }
            }
        }
        helper.succeed();
    }

    /**
     * #1679: the Prospector restore takes Einsteinium, not Cicatrium, and no advance. A Mole crew mines too little of
     * it in layer 2 (Prospector's Run is the only zone that holds it), so each wreck site's locker holds the restore's
     * Einsteinium (LootTableDropsTest). This pins the price.
     */
    @GameTest
    public void theProspectorRestoreTakesOneEinsteiniumAndNoCicatrium(GameTestHelper helper) {
        HangarTuning.RestoreCost cost = HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR);
        HangarTuning.Catalyst catalyst =
                cost.catalyst().orElseThrow(() -> failure(helper, "the Prospector restore takes no catalyst"));
        // The repair station sells more (CatalystShop): above the ore's sale value, so selling the locker's Einsteinium
        // and buying it back loses money.
        if (catalyst.shopPrice() <= catalyst.ore().value()) {
            throw failure(
                    helper,
                    "the station sells %s for $%d, not above its $%d sale value",
                    catalyst.ore().itemId(),
                    catalyst.shopPrice(),
                    catalyst.ore().value());
        }
        if (catalyst.ore() != OreType.EINSTEINIUM || catalyst.count() != 1 || cost.money() != 2_500) {
            throw failure(
                    helper,
                    "the Prospector restore costs $%d and %d %s, the user set $2,500 and 1 Einsteinium",
                    cost.money(),
                    catalyst.count(),
                    catalyst.ore().itemId());
        }
        helper.succeed();
    }

    /**
     * #1445: Cicatrium sells for more than any other ore of the layers above layer 3 (#1685 put dearer ores in layer
     * 3), and one find is worth at least the Prospector restore's money, so a crew that digs one up has a windfall to
     * spend; but it is rare enough that its expected sale stays a minor share of a run's income.
     */
    @GameTest
    public void cicatriumIsLayerTwosDearestOreAndStillNotAnIncomeStream(GameTestHelper helper) {
        Zone deepest = Zone.load("prospectors_run");
        // Its share of what the zone's rock is worth, block for block: no dive is needed to say it.
        double sold = deepest.cicatriumChance() * OreType.CICATRIUM.value();
        double others = deepest.valuePerBlock();
        LOGGER.info("[economy] Cicatrium is {} of what the other ore of prospectors_run is worth", sold / others);
        for (OreType ore : EarlyRunModel.oresOfLayers(2)) {
            if (ore != OreType.CICATRIUM && ore.value() >= OreType.CICATRIUM.value()) {
                throw failure(
                        helper,
                        "%s, a layer 1 or 2 ore, sells for $%d, at or above Cicatrium's $%d: the user made Cicatrium the"
                                + " dearest ore above layer 3",
                        ore.itemId(),
                        ore.value(),
                        OreType.CICATRIUM.value());
            }
        }
        long restore = HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR).money();
        if (OreType.CICATRIUM.value() < restore) {
            throw failure(
                    helper,
                    "Cicatrium sells for $%d, under the Prospector restore's $%d: one find should pay for it",
                    OreType.CICATRIUM.value(),
                    restore);
        }
        if (sold > CICATRIUM_SALE_SHARE * others) {
            throw failure(
                    helper,
                    "Cicatrium sells for $%d, so it is worth %.0f%% of the other ore of its deepest zone, over %.0f%%",
                    OreType.CICATRIUM.value(),
                    100 * sold / others,
                    CICATRIUM_SALE_SHARE * 100);
        }
        helper.succeed();
    }

    @GameTest
    public void mendingAStockHullCostsUnderAThirdOfAFirstDive(GameTestHelper helper) {
        double dive = Dives.first().net();
        long full = Math.round(PodStats.base().maxHull()) * RepairTuning.DEFAULT.repairCostPerHp();
        LOGGER.info("[economy] full repair of the stock hull: ${} against a first dive of ${}", full, Math.round(dive));
        if (full > FULL_REPAIR_SHARE_MAX * dive) {
            throw failure(
                    helper,
                    "a full repair of the stock hull costs $%d, more than %.2f of the $%.0f of a first dive",
                    full,
                    FULL_REPAIR_SHARE_MAX,
                    dive);
        }
        helper.succeed();
    }

    @GameTest
    public void theFoundersHandsRewardIsWhatTheTenBronziumFetch(GameTestHelper helper) {
        WorkOrder order = WorkOrder.FOUNDERS_HANDS;
        long sold = (long) order.quantity() * OreType.BRONZIUM.value();
        if (order.reward() != sold) {
            throw failure(
                    helper,
                    "the order pays $%d, but its %d bronzium sell for $%d",
                    order.reward(),
                    order.quantity(),
                    sold);
        }
        helper.succeed();
    }

    @GameTest
    public void everyRepairItemIsAffordableForTheLayerItMattersIn(GameTestHelper helper) {
        if (ITEM_TARGETS.size() != Consumable.values().length) {
            throw failure(
                    helper,
                    "the test has targets for %d items, the shop sells %d",
                    ITEM_TARGETS.size(),
                    Consumable.values().length);
        }
        Dive layerOne = Dives.first();
        Dive layerTwo = Dives.of(2);
        for (Consumable item : Consumable.values()) {
            Target target = Objects.requireNonNull(ITEM_TARGETS.get(item), () -> "no target for " + item);
            Dive dive = target.layerTwo() ? layerTwo : layerOne;
            double dives = item.price() / dive.net();
            LOGGER.info("[economy] {} ${}: {} dives of ${}", item, item.price(), dives, Math.round(dive.net()));
            if (dives > target.maxDives() || dives < target.minDives()) {
                throw failure(
                        helper,
                        "%s costs $%d, which is %.3f dives of $%.0f; %.3f to %.3f are allowed",
                        item,
                        item.price(),
                        dives,
                        dive.net(),
                        target.minDives(),
                        target.maxDives());
            }
        }
        helper.succeed();
    }

    /**
     * (A) A hand drill costs at least twice the Mole's tier 3 pod drill, and the rock drill more than its tier 4: a
     * hand going deeper is never the cheap way down (#1647).
     */
    @GameTest
    public void theHandDrillsCostMoreThanThePodDrillsThatDoTheSameJob(GameTestHelper helper) {
        long tierThree = UpgradeTuning.DEFAULT.price(ComponentTrack.DRILL, 3);
        long tierFour = UpgradeTuning.DEFAULT.price(ComponentTrack.DRILL, 4);
        if (Consumable.HAND_DRILL.price() < 2 * tierThree || Consumable.ROCK_DRILL.price() <= tierFour) {
            throw failure(
                    helper,
                    "the hand drill costs $%d (tier 3 pod drill $%d) and the rock drill $%d (tier 4 $%d)",
                    Consumable.HAND_DRILL.price(),
                    tierThree,
                    Consumable.ROCK_DRILL.price(),
                    tierFour);
        }
        helper.succeed();
    }

    /**
     * Each nanobot tier (#1671) is the better buy on the hull it serves: MK 2 on a tier 2 hull (a layer 2 Mole's) costs
     * less a hull point than MK 1, and MK 3 on a tier 3 hull less than MK 2. MK 3 is also paid in well under one
     * layer 3 dive of a Prospector, the pod that fits a tier 3 hull.
     */
    @GameTest
    public void theNanobotTiersCostLessAHullPointOnTheHullsTheyServe(GameTestHelper helper) {
        RepairTuning tuning = RepairTuning.DEFAULT;
        float tierThreeHull = PodComponents.axisAt(ComponentTrack.HULL, PartAxis.MAX_HULL, 3);
        double mkOne = Consumable.HULL_NANOBOTS.price() / (double) tuning.nanobotHp();
        double mkTwo = Consumable.HULL_NANOBOTS_MK2.price() / (double) tuning.nanobotMk2Hp();
        double mkThree = Consumable.HULL_NANOBOTS_MK3.price() / (double) (tuning.nanobotMk3Share() * tierThreeHull);
        double dives = Consumable.HULL_NANOBOTS_MK3.price() / Dives.of(3).net();
        LOGGER.info(
                "[economy] nanobots a hull point: MK 1 ${}, MK 2 ${}, MK 3 on a {} hull ${}; MK 3 is {} layer 3 dives",
                mkOne,
                mkTwo,
                tierThreeHull,
                mkThree,
                dives);
        if (!(mkTwo < mkOne && mkThree < mkTwo) || dives > MK3_SHARE_MAX) {
            throw failure(
                    helper,
                    "nanobots a hull point should fall with the tier: MK 1 $%.2f, MK 2 $%.2f, MK 3 $%.2f on %.0f hull;"
                            + " MK 3 is %.2f layer 3 dives (at most %.2f)",
                    mkOne,
                    mkTwo,
                    mkThree,
                    tierThreeHull,
                    dives,
                    MK3_SHARE_MAX);
        }
        helper.succeed();
    }

    @GameTest
    public void theDearerItemOfEachPairCostsMore(GameTestHelper helper) {
        if (Consumable.DYNAMITE.price() >= Consumable.PLASTIC_EXPLOSIVES.price()) {
            throw failure(
                    helper,
                    "the plastic explosives outdo the dynamite, so they must cost more than its $%d, not $%d",
                    Consumable.DYNAMITE.price(),
                    Consumable.PLASTIC_EXPLOSIVES.price());
        }
        if (Consumable.QUANTUM_TELEPORTER.price() >= Consumable.MATTER_TRANSMITTER.price()) {
            throw failure(
                    helper,
                    "the transmitter must cost more than the teleporter's $%d, not $%d",
                    Consumable.QUANTUM_TELEPORTER.price(),
                    Consumable.MATTER_TRANSMITTER.price());
        }
        helper.succeed();
    }

    /**
     * The blasting charge (#509) is the price of a straight shaft. A straight layer 1 bore needs one charge for each
     * refused stretch of 2 rows the drill meets, less those that a charge already blasted: a charge clears {@code
     * chargeDepth} rows, so after one the next {@code chargeDepth / 2 - 1} stretches cost nothing. The bore bot
     * measured 5.0 a bore at 2 rows and 4.5 at 4 (#1458), against the 5.4 and 5.0 counted here, which reach the crust
     * as no measured bore did. The whole shaft must cost less than one first dive: a shaft is a one-off the charter
     * keeps, but a price that no dive could pay for would make the answer a joke.
     */
    @GameTest
    public void aStraightLayerOneShaftCostsLessThanOneDiveInCharges(GameTestHelper helper) {
        int height = EarlyRunModel.layerOneBlocks();
        double slabCells = Chassis.MOLE.slabCells();
        double refusedSlabs = 0;
        for (int zone = 0; zone < Zones.count(1); zone++) {
            String name = zone == 0 ? "topsoil_claims" : zone == 1 ? "stone_benches" : "deep_claim";
            Zones.Span span = Zones.span(Zones.count(1), 0, height, zone);
            // Layer 1's crust (3 blocks) is bored by hand through the breach, not blasted.
            int blocks = span.size() - (zone == Zones.count(1) - 1 ? 3 : 0);
            double slabs = blocks / 2.0;
            double refused = 1 - Math.pow(1 - EarlyRunModel.companyRockChance(name), slabCells);
            // A renewal count: each charge also clears the stretches under the refused one.
            refusedSlabs += slabs * refused / (1 + (RepairTuning.DEFAULT.chargeDepth() / 2.0 - 1) * refused);
        }
        double cost = refusedSlabs * Consumable.BLASTING_CHARGE.price();
        double dive = Dives.first().net();
        LOGGER.info(
                "[economy] straight layer 1 shaft: {} refused slabs, ${} in blasting charges, {} first dives of ${}",
                refusedSlabs,
                Math.round(cost),
                cost / dive,
                Math.round(dive));
        if (refusedSlabs < 1) {
            throw failure(
                    helper,
                    "a layer 1 shaft meets %.2f refused slabs, so the charge has nothing to answer",
                    refusedSlabs);
        }
        if (cost > STRAIGHT_SHAFT_DIVES * dive) {
            throw failure(
                    helper,
                    "a straight layer 1 shaft needs about %.1f charges at $%d, $%.0f, more than %.2f of a first dive of $%.0f",
                    refusedSlabs,
                    Consumable.BLASTING_CHARGE.price(),
                    cost,
                    STRAIGHT_SHAFT_DIVES,
                    dive);
        }
        helper.succeed();
    }

    /**
     * The shaped charge (#526) is the dearer rung: it must cost more than the two blasting charges that clear a short stretch and less than the three that clear a thick one, so
     * it is the buy for a thick stretch and never for a short one.
     */
    @GameTest
    public void theShapedChargeCostsMoreThanTwoBlastingChargesAndLessThanThree(GameTestHelper helper) {
        long blasting = Consumable.BLASTING_CHARGE.price();
        long shaped = Consumable.SHAPED_CHARGE.price();
        if (shaped <= 2 * blasting || shaped >= 3 * blasting) {
            throw failure(
                    helper,
                    "the shaped charge costs $%d, it must be over two blasting charges ($%d) and under three ($%d)",
                    shaped,
                    2 * blasting,
                    3 * blasting);
        }
        if (RepairTuning.DEFAULT.shapedDepth() < 3 * RepairTuning.DEFAULT.chargeDepth()) {
            throw failure(
                    helper,
                    "a shaped charge reaches %d rows, it must reach the 3 x %d that three blasting charges do",
                    RepairTuning.DEFAULT.shapedDepth(),
                    RepairTuning.DEFAULT.chargeDepth());
        }
        helper.succeed();
    }

    /**
     * The drill that bites Company rock (#526) is slow and no cheaper per slab than a blasting charge: the tier buys freedom from carrying charges, not a discount, so charges stay the
     * cheaper, quicker answer for a few slabs. A bitten slab at layer 2 depth, in fuel and hull repair, must cost between one and two times a blasting charge's share of a slab (its price
     * over the rows it clears), and take at least five times as long as a stone slab. The tier's price is in the log: it is the Prospector's best drill, which a pilot buys for its speed.
     */
    @GameTest
    public void aBittenCompanyRockSlabCostsOneToTwoBlastingChargeSlabsAndTakesMuchLongerThanStone(
            GameTestHelper helper) {
        int tier = PodRockBiteTuning.DEFAULT.minTier();
        PodStats drill = EarlyRunModel.mole(tier, 0, 0);
        double depth = EarlyRunModel.layerOneBlocks() + 50;
        EarlyRunModel.Bite bite = EarlyRunModel.biteSlab(drill, depth);
        double chargePerSlab = (double) Consumable.BLASTING_CHARGE.price() / RepairTuning.DEFAULT.chargeDepth();
        double stoneSeconds =
                PodDrill.drillTicks(drill, Blocks.STONE.defaultDestroyTime(), (int) Math.round(depth)) / 20.0;
        long price = UpgradeTuning.DEFAULT.price(ComponentTrack.DRILL, tier);
        LOGGER.info(
                "[economy] bitten slab at depth {}: {} s, {} L, {} hull, ${} against ${} a slab of a blasting charge and {} s of stone; the tier {} drill costs ${}",
                depth,
                bite.seconds(),
                bite.litres(),
                bite.hull(),
                bite.dollars(),
                chargePerSlab,
                stoneSeconds,
                tier,
                price);
        if (bite.dollars() < chargePerSlab || bite.dollars() > 2 * chargePerSlab) {
            throw failure(
                    helper,
                    "a bitten slab costs $%.2f, it must be between one and two times a blasting charge's $%.2f a slab",
                    bite.dollars(),
                    chargePerSlab);
        }
        if (bite.seconds() < 5 * stoneSeconds) {
            throw failure(
                    helper,
                    "a bitten slab takes %.1f s, it must take at least five times a stone slab's %.1f s",
                    bite.seconds(),
                    stoneSeconds);
        }
        helper.succeed();
    }

    @GameTest
    public void theNanobotsCostMoreThanMendingTheSameHullAtTheStation(GameTestHelper helper) {
        long atStation = Math.round(RepairTuning.DEFAULT.nanobotHp()) * RepairTuning.DEFAULT.repairCostPerHp();
        if (Consumable.HULL_NANOBOTS.price() <= atStation) {
            throw failure(
                    helper,
                    "the nanobots cost $%d, no more than the $%d that the station charges for their %.0f HP",
                    Consumable.HULL_NANOBOTS.price(),
                    atStation,
                    RepairTuning.DEFAULT.nanobotHp());
        }
        helper.succeed();
    }
}
