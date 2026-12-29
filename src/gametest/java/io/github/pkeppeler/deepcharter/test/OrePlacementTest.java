package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.CaveCrateBlock;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.BuriedScrap;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.GasHazard;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreTuning;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.Arrival;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.FarChunks.At;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OreBlocks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for #63: ore and hazards placed per zone, the gas formula and blast, and what hands and drills
 * cannot break. The placement tests generate real chunks of both layers and count.
 */
public class OrePlacementTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(OrePlacementTest.class);

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 1000;
    private static final int Z = 3000;

    /**
     * The layers the census counts: every built layer of the campaign (#1881 review), layers 1 and 2 against the
     * original's rows and the rest against their fill tables, so a new layer's fill is counted as soon as its band is.
     */
    private static final int SAMPLED_LAYERS = CampaignBands.lastLayer();

    /** Zone names top to bottom through the sampled layers: the zones in order. */
    private static final String[] ZONE_NAMES = zoneNames(SAMPLED_LAYERS).toArray(String[]::new);

    /** The zones of layers 1 and 2, which the original's rows ({@link #ROWS}) cover. */
    private static final int ROW_ZONES = 6;

    /**
     * The original's rows for each zone, inclusive (REFERENCE.md section 4): layer 1 is rows 6 to 65 and layer 2 rows 65
     * to 134, each in thirds.
     */
    private static final int[][] ROWS = {{6, 25}, {26, 45}, {46, 65}, {65, 88}, {89, 111}, {112, 134}};

    /**
     * A drill slab is 4 blocks where the original's tile is one, so every chance is the original's times 1/4, which
     * keeps the chance that a slab holds ore (or a hazard) near the original's chance for a tile.
     */
    private static final double SLAB_SCALE = 0.25;

    /**
     * Cicatrium is invented, so it is not in the original's rows: none above layer 2's middle zone, rarer than
     * platinium below.
     */
    private static final double[] CICATRIUM = {0, 0, 0, 0, 0.0002, 0.0006};

    /** Layer 1 leaves the original's rows for these ores, so each zone pays better than the one above (ADR 0251). */
    private static final List<Map<OreType, Double>> DEEPER_PAYS_BETTER = List.of(
            Map.of(OreType.IRONIUM, 0.022, OreType.BRONZIUM, 0.025, OreType.SILVERIUM, 0.003, OreType.GOLDIUM, 0.00025),
            Map.of(
                    OreType.IRONIUM,
                    0.0115,
                    OreType.BRONZIUM,
                    0.0185,
                    OreType.SILVERIUM,
                    0.0155,
                    OreType.GOLDIUM,
                    0.0023),
            Map.of(OreType.IRONIUM, 0.006, OreType.BRONZIUM, 0.011, OreType.SILVERIUM, 0.03, OreType.GOLDIUM, 0.0031));

    private static final int SIDE = 6;
    private static final int FIRST_CHUNK = 400;

    /**
     * Blocks counted in one zone: every block of its rows, and the ones its fill decided (the layer's rock, our ore,
     * our hazards and lava sources) with what each of those is.
     */
    private record Census(int blocks, int candidates, Map<Block, Integer> found, List<String> mislayered) {
        int of(Block block) {
            return found.getOrDefault(block, 0);
        }
    }

    /**
     * A census counted once per batch: a second test that arrives while it is counting waits for it instead of counting
     * too.
     */
    private static final class CachedCensus {
        Census @Nullable [] value;
        boolean pending;
    }

    private static final CachedCensus CENSUS = new CachedCensus();

    private static final String CAMPAIGN = "deepcharter:campaign_sample";

    /**
     * The tables in the campaign world (#743): the zone fill runs in each layer's band, so each of its six zones holds
     * the ore of the same rows.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = CAMPAIGN, maxTicks = MAX_TICKS)
    public void oreAndHazardFrequenciesMatchTheTablesPerZone(GameTestHelper helper) {
        sample(helper, sample -> {
            expectTables(helper, sample);
            helper.succeed();
        });
    }

    private static void expectTables(GameTestHelper helper, Census[] sample) {
        for (int zone = 0; zone < ROW_ZONES; zone++) {
            Census counted = sample[zone];
            double oreTotal = 0;
            for (Block block : placedBlocks()) {
                double expected = oreChance(block, zone);
                oreTotal += expected;
                expectFrequency(helper, zone, counted, block, expected);
            }
            String name = ZONE_NAMES[zone];
            // Buried scrap (#1959) is on the fill's ore list, so a block it takes rolls no hazard.
            double scrap = EarlyRunModel.placedChance(name, BuriedScrap.ID.toString());
            expectFrequency(helper, zone, counted, BuriedScrap.BLOCK, scrap);
            double bare = 1 - oreTotal - scrap;
            double gas =
                    EarlyRunModel.hazardChance(name, "deepcharter:gas_pocket").orElse(0);
            expectFrequency(
                    helper, zone, counted, HazardBlocks.COMPANY_ROCK, bare * EarlyRunModel.companyRockChance(name));
            expectFrequency(helper, zone, counted, Blocks.LAVA, bare * lavaChance(helper, name, zone));
            expectFrequency(helper, zone, counted, HazardBlocks.GAS_POCKET, bare * gas);
        }
        // The layers past the original's rows (#1881 review): each ore at its fill's chance, in the world. Hazards are
        // left out here: layer 3's lining turns rock beside the caverns into columns after the fill.
        for (int zone = ROW_ZONES; zone < ZONE_NAMES.length; zone++) {
            EarlyRunModel.Zone table = EarlyRunModel.Zone.load(ZONE_NAMES[zone]);
            for (OreType type : OreType.values()) {
                double chance = type == OreType.CICATRIUM
                        ? table.cicatriumChance()
                        : table.chances().getOrDefault(type, 0.0);
                expectFrequency(helper, zone, sample[zone], OreBlocks.of(type), chance);
            }
        }
    }

    /** A zone holds at most this many sale ores (#1685, ADR 0143), Cicatrium counted. */
    private static final int WINDOW_MAX = 7;

    /** From this zone down (Shift Change, the first with enough of the ladder above it), a zone holds at least this. */
    private static final int WINDOW_MIN = 6;

    private static final int WINDOW_MIN_FROM_ZONE = 4;

    /**
     * The sliding window, measured (#1685): each sampled zone places the sale ores its fill names and no other, six or
     * seven of them from Shift Change down, at most seven anywhere. The ladder ores of a zone are a run of the price
     * ladder with no gap, and its cheapest is never cheaper than the zone above's, so the cheapest ores thin out with
     * depth.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = CAMPAIGN, maxTicks = MAX_TICKS)
    public void eachZoneHoldsASlidingWindowOfSaleOres(GameTestHelper helper) {
        sample(helper, sample -> {
            int cheapestAbove = 0;
            for (int zone = 0; zone < ZONE_NAMES.length; zone++) {
                String name = ZONE_NAMES[zone];
                EarlyRunModel.Zone table = EarlyRunModel.Zone.load(name);
                List<OreType> placed = new ArrayList<>();
                for (OreType type : OreType.values()) {
                    boolean named = table.chances().containsKey(type)
                            || (type == OreType.CICATRIUM && table.cicatriumChance() > 0);
                    int count = sample[zone].of(OreBlocks.of(type));
                    if (named != (count > 0)) {
                        throw failure(
                                helper,
                                "%s has %d of %s, but its fill %s it",
                                name,
                                count,
                                type.itemId(),
                                named ? "names" : "does not name");
                    }
                    if (count > 0) {
                        placed.add(type);
                    }
                }
                LOGGER.info("{} places {} sale ores: {}", name, placed.size(), placed);
                if (placed.size() > WINDOW_MAX || (zone >= WINDOW_MIN_FROM_ZONE && placed.size() < WINDOW_MIN)) {
                    throw failure(
                            helper,
                            "%s places %d sale ores %s; a zone holds at most %d, and from %s down at least %d",
                            name,
                            placed.size(),
                            placed,
                            WINDOW_MAX,
                            ZONE_NAMES[WINDOW_MIN_FROM_ZONE],
                            WINDOW_MIN);
                }
                List<Integer> indices = placed.stream()
                        .filter(LADDER::contains)
                        .map(LADDER::indexOf)
                        .sorted()
                        .toList();
                int cheapest = indices.getFirst();
                if (indices.getLast() - cheapest != indices.size() - 1) {
                    throw failure(helper, "%s skips a rung of the ladder: %s", name, placed);
                }
                if (cheapest < cheapestAbove) {
                    throw failure(
                            helper,
                            "%s places %s, cheaper than the cheapest ore of the zone above it",
                            name,
                            LADDER.get(cheapest).itemId());
                }
                cheapestAbove = cheapest;
            }
            helper.succeed();
        });
    }

    /** The first layer whose cheapest ore takes the chance of the one that left (#2717, ADR 0310). */
    private static final int FIRST_HANDED_ON = CampaignBands.LAYERS.indexOf(CampaignBands.LAYER_6) + 1;

    /**
     * Each new ore of the ladder (#1685, ADR 0143) takes its chance in a zone's fill from its neighbours there: the
     * geometric mean of the ore below it and the original's ore above it, or half the one below where nothing above it
     * places, so a dearer ore is always the rarer. Layers 1 and 2 are also held to the original's rows by {@link
     * #ladderChance}; this covers every fill, layer 3's too, from the tables alone. From layer 6 down Einsteinium
     * leaves (#2717, ADR 0310): the cheapest ore of a zone takes the chance the cheapest of the zone above has. No
     * layer above that drops an ore of its window this way.
     */
    @GameTest
    public void everyNewOreTakesItsChanceFromItsNeighbours(GameTestHelper helper) {
        double handedOn = 0;
        int zonesAbove = zoneNames(FIRST_HANDED_ON - 1).size();
        List<String> names = zoneNames(SAMPLED_LAYERS);
        for (String name : names) {
            Map<OreType, Double> chances = EarlyRunModel.Zone.load(name).chances();
            OreType cheapest =
                    LADDER.stream().filter(chances::containsKey).findFirst().orElseThrow();
            double most = Objects.requireNonNull(chances.get(cheapest));
            boolean handsOn = names.indexOf(name) >= zonesAbove;
            if (handsOn && Math.abs(most - handedOn) > 1e-3 * handedOn) {
                throw failure(
                        helper,
                        "%s gives %s, its cheapest ore, a chance of %s; the cheapest of the zone above has %s",
                        name,
                        cheapest.itemId(),
                        most,
                        handedOn);
            }
            handedOn = most;
            for (int index = 1; index < LADDER.size(); index++) {
                OreType type = LADDER.get(index);
                Double chance = chances.get(type);
                if (ORIGINAL_TIER.containsKey(type) || chance == null || (handsOn && type == cheapest)) {
                    continue;
                }
                double below = chances.getOrDefault(LADDER.get(index - 1), 0.0);
                double above = 0;
                for (int next = index + 1; next < LADDER.size(); next++) {
                    if (ORIGINAL_TIER.containsKey(LADDER.get(next))) {
                        above = chances.getOrDefault(LADDER.get(next), 0.0);
                        break;
                    }
                }
                double expected = above > 0 ? Math.sqrt(below * above) : below / 2;
                if (below == 0 || Math.abs(chance - expected) > 1e-3 * expected) {
                    throw failure(
                            helper,
                            "%s gives %s a chance of %s; from its neighbours (%s below, %s above) it is %s",
                            name,
                            type.itemId(),
                            chance,
                            below,
                            above,
                            expected);
                }
            }
        }
        helper.succeed();
    }

    /**
     * The layers that have no find kind yet, each with why: their zones hold no finds. A layer that gains a kind fails
     * until it is taken off.
     */
    private static final Map<Integer, String> LAYERS_WITHOUT_FINDS = Map.of(
            4,
            "layer 4's find kind (#1659: each layer brings its own) has no issue yet; #2162 builds the band",
            5,
            "layer 5's find kind (#1659: each layer brings its own) has no issue yet; #2563 builds the band",
            6,
            "layer 6's find kind (#1659: each layer brings its own) has no issue yet; #2717 builds the band");

    /** A zone holds at least this many deep crates (#1653) in the sampled chunks: a crate cave holds 2 or 3. */
    private static final int MIN_CRATES_PER_ZONE = 4;

    /**
     * #1653: crate caves place in every zone of every built layer, measured in the world, and each crate rolls the
     * table of the layer it stands in.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = CAMPAIGN, maxTicks = MAX_TICKS)
    public void crateCavesPlaceInEveryZoneWithTheirLayersCrates(GameTestHelper helper) {
        sample(helper, sample -> {
            List<String> few = new ArrayList<>();
            for (int zone = 0; zone < ZONE_NAMES.length; zone++) {
                int crates = sample[zone].of(LayerBlocks.CAVE_CRATE);
                LOGGER.info("[crates] {}: {} deep crates in {} chunks", ZONE_NAMES[zone], crates, SIDE * SIDE);
                if (crates < MIN_CRATES_PER_ZONE) {
                    few.add(ZONE_NAMES[zone] + " " + crates);
                }
            }
            if (!few.isEmpty()) {
                throw failure(
                        helper,
                        "crate caves place in every zone, at least %d deep crates in %d chunks: %s",
                        MIN_CRATES_PER_ZONE,
                        SIDE * SIDE,
                        String.join(", ", few));
            }
            List<String> mislayered = Arrays.stream(sample)
                    .flatMap(census -> census.mislayered().stream())
                    .distinct()
                    .toList();
            if (!mislayered.isEmpty()) {
                throw failure(helper, "deep crates name another layer than their own at %s", mislayered);
            }
            helper.succeed();
        });
    }

    /**
     * A zone holds between these many finds (#1659) in what one run's tier 2 scanner sweeps: "about one a run". Tight
     * enough that halving or doubling a zone's find chance fails.
     */
    private static final double FINDS_PER_REACH_MIN = 0.7;

    private static final double FINDS_PER_REACH_MAX = 1.5;

    /** The most of a run's reach its 2 x 2 bore may take: the share of evenly spread finds crossed (mechanics.md). */
    private static final double BORE_SHARE_MAX = 0.10;

    /** The pod's bore: its 2 x 2 footprint, one slab a row. */
    private static final int BORE_FOOTPRINT = 4;

    /**
     * #1659: about one find within scanner reach per run, in every zone, measured in the world. A run's reach is the
     * plane a tier 2 scanner (the one that first glints at a find) sweeps as the pod bores the run's slabs: its columns
     * times its rows plus the slabs, of which only the zone's solid share holds rock (cave and shaft air hold no
     * finds). The run is the one that prices the layer's find ({@code FindsTest}). Each zone places finds of its
     * layer's kind and no other. The test also logs how many finds a run's own straight bore crosses, the share a
     * pilot meets without a detour.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = CAMPAIGN, maxTicks = MAX_TICKS)
    public void eachZoneHoldsAboutOneFindPerRunsScannerReach(GameTestHelper helper) {
        sample(helper, sample -> {
            ScanArea area = ScannerTuning.DEFAULT.area(ScannerTuning.DEFAULT.findGlintTier());
            List<String> off = new ArrayList<>();
            for (int zone = 0; zone < ZONE_NAMES.length; zone++) {
                int layer = layerOfZone(zone);
                Census counted = sample[zone];
                int finds = 0;
                for (FindKind kind : FindKind.values()) {
                    int count = counted.of(FindBlocks.of(kind));
                    if (FindBlocks.layerOf(kind) != layer && count > 0) {
                        throw failure(
                                helper,
                                "%s holds %d %s finds, a kind of layer %d",
                                ZONE_NAMES[zone],
                                count,
                                kind,
                                FindBlocks.layerOf(kind));
                    }
                    finds += count;
                }
                if (LAYERS_WITHOUT_FINDS.containsKey(layer)) {
                    int of = layer;
                    if (finds > 0
                            || Arrays.stream(FindKind.values()).anyMatch(kind -> FindBlocks.layerOf(kind) == of)) {
                        off.add("%s: layer %d has a find kind now, so take it off LAYERS_WITHOUT_FINDS"
                                .formatted(ZONE_NAMES[zone], layer));
                    }
                    continue;
                }
                int slabs = FindsTest.runAt(layer).slabs();
                double reach = (double) area.columns() * (area.rows() + slabs);
                double solid = (double) counted.candidates() / counted.blocks();
                // Finds per block of the zone, air counted: the plane's solid share is already in it.
                double perBlock = (double) finds / counted.blocks();
                double perReach = reach * perBlock;
                double perBore = BORE_FOOTPRINT * slabs * perBlock;
                // perBore / perReach, as cells: a zone with no finds still has a share.
                double boreShare = BORE_FOOTPRINT * slabs / reach;
                LOGGER.info(
                        "[finds] {}: {} finds in {} blocks ({} solid), {} in a run's reach of {} cells, {} in its bore"
                                + " ({} of the reach's)",
                        ZONE_NAMES[zone],
                        finds,
                        counted.blocks(),
                        String.format("%.2f", solid),
                        String.format("%.2f", perReach),
                        Math.round(reach),
                        String.format("%.3f", perBore),
                        String.format("%.3f", boreShare));
                if (boreShare > BORE_SHARE_MAX) {
                    off.add("%s: a run's bore crosses %.3f of its reach's finds, over %.2f"
                            .formatted(ZONE_NAMES[zone], boreShare, BORE_SHARE_MAX));
                }
                if (perReach < FINDS_PER_REACH_MIN || perReach > FINDS_PER_REACH_MAX) {
                    off.add("%s %.2f (%d finds in %d blocks, %.2f solid)"
                            .formatted(ZONE_NAMES[zone], perReach, finds, counted.blocks(), solid));
                }
            }
            if (!off.isEmpty()) {
                throw failure(
                        helper,
                        "finds in a run's scanner reach, %.1f to %.1f is about one, and its bore's share: %s",
                        FINDS_PER_REACH_MIN,
                        FINDS_PER_REACH_MAX,
                        String.join("; ", off));
            }
            helper.succeed();
        });
    }

    /**
     * Zones whose lava may be less than the zone above it, by zone name, each with its reason. A name that is no longer
     * an exception fails too.
     */
    private static final Map<String, String> LAVA_DEPTH_EXCEPTIONS = Map.of();

    /** The layer, from 1, of the zone at {@code position} in {@link #ZONE_NAMES}. */
    private static int layerOfZone(int position) {
        int layer = 1;
        for (int left = position; left >= Zones.count(layer); layer++) {
            left -= Zones.count(layer);
        }
        return layer;
    }

    /** Zone names top to bottom through {@code layers} layers of the chain. */
    private static List<String> zoneNames(int layers) {
        List<String> names = new ArrayList<>();
        for (int layer = 1; layer <= layers; layer++) {
            int zones = Zones.count(layer);
            for (int index = 0; index < zones; index++) {
                // A layer of one block a zone from y=0: its top block is the top zone.
                names.add(Zones.of(layer, 0, zones, zones - 1 - index)
                        .orElseThrow(() -> new IllegalStateException("a layer of the chain has no zone names"))
                        .id()
                        .getPath());
            }
        }
        return names;
    }

    /**
     * The lava chance of the zone at {@code position} in {@link #zoneNames}, from the shipped fill JSON. The two top zones
     * may have no entry (0); a deeper zone without one fails, so a renamed or dropped entry cannot pass as 0.
     */
    private static double lavaChance(GameTestHelper helper, String name, int position) {
        OptionalDouble lava = EarlyRunModel.hazardChance(name, "minecraft:lava");
        if (lava.isEmpty() && position >= 2) {
            throw failure(helper, "no minecraft:lava entry in fill_%s.json", name);
        }
        return lava.orElse(0);
    }

    /**
     * Lava rarity rises with depth (#232, #717): every zone, top to bottom through the chain, has at least the lava of
     * the one above.
     */
    @GameTest
    public void lavaNeverFallsWithDepth(GameTestHelper helper) {
        List<String> names =
                zoneNames(LayerChain.count(helper.getLevel().getServer().registryAccess()));
        double above = 0;
        String aboveName = "";
        List<String> excepted = new ArrayList<>();
        for (int position = 0; position < names.size(); position++) {
            String name = names.get(position);
            double lava = lavaChance(helper, name, position);
            LOGGER.info("{} lava chance {}", name, lava);
            if (position < 2 && lava != 0) {
                throw failure(helper, "%s must have no lava", name);
            }
            if (lava < above) {
                if (LAVA_DEPTH_EXCEPTIONS.containsKey(name)) {
                    excepted.add(name);
                } else {
                    throw failure(
                            helper,
                            "%s has lava chance %s, less than %s above it (%s); lava rises with depth, or list the zone"
                                    + " in LAVA_DEPTH_EXCEPTIONS with its reason",
                            name,
                            lava,
                            aboveName,
                            above);
                }
            }
            above = lava;
            aboveName = name;
        }
        for (String name : LAVA_DEPTH_EXCEPTIONS.keySet()) {
            if (!excepted.contains(name)) {
                throw failure(helper, "%s is listed in LAVA_DEPTH_EXCEPTIONS but its lava does not fall", name);
            }
        }
        helper.succeed();
    }

    @GameTest(environment = CampaignEnvironments.C, dimension = CAMPAIGN, maxTicks = MAX_TICKS)
    public void hazardsStartWhereTheIssueSaysAndCicatriumIsDeep(GameTestHelper helper) {
        sample(helper, sample -> {
            for (int zone = 0; zone < ROW_ZONES; zone++) {
                boolean rock = zone >= 1;
                boolean lavaAndGas = zone >= 2;
                expectPresence(helper, zone, sample[zone], HazardBlocks.COMPANY_ROCK, rock);
                expectPresence(helper, zone, sample[zone], Blocks.LAVA, lavaAndGas);
                expectPresence(helper, zone, sample[zone], HazardBlocks.GAS_POCKET, lavaAndGas);
                expectPresence(helper, zone, sample[zone], OreBlocks.of(OreType.CICATRIUM), zone >= 4);
            }
            for (int zone = 4; zone < 6; zone++) {
                int cicatrium = sample[zone].of(OreBlocks.of(OreType.CICATRIUM));
                int platinium = sample[zone].of(OreBlocks.of(OreType.PLATINIUM));
                if (cicatrium >= platinium) {
                    throw failure(
                            helper,
                            "%s has %d cicatrium and %d platinium: cicatrium is the rarer",
                            ZONE_NAMES[zone],
                            cicatrium,
                            platinium);
                }
            }
            helper.succeed();
        });
    }

    @GameTest
    public void gasDamageIsDepthTimesRadiator(GameTestHelper helper) {
        float perMetre = OreTuning.DEFAULT.gasDamagePerMetre();
        // #1604: the depth is in metres now; a blast at a given depth costs what it did when it was read in feet.
        if (Math.abs(perMetre - 0.05f * 3.28f) > 1e-4f) {
            throw failure(helper, "a blast costs 0.164 hull a metre (0.05 a foot), got %s", perMetre);
        }
        for (int depth : new int[] {0, 1, 100, 433, 1500, 6000}) {
            for (float radiator : new float[] {0f, 0.5f, 1f, 2.5f}) {
                float expected = depth * radiator * perMetre;
                float actual = GasHazard.damage(depth, radiator);
                if (Math.abs(actual - expected) > 1e-3f * Math.max(1f, expected)) {
                    throw failure(
                            helper,
                            "damage(%d m, radiator %s) is %s, expected depth x radiator x %s = %s",
                            depth,
                            radiator,
                            actual,
                            perMetre,
                            expected);
                }
            }
        }
        if (GasHazard.damage(-50, 1f) != 0f) {
            throw failure(helper, "gas above sea level hurts: %s", GasHazard.damage(-50, 1f));
        }
        for (float bad : new float[] {-1f, Float.NaN, Float.POSITIVE_INFINITY}) {
            try {
                GasHazard.damage(100, bad);
            } catch (IllegalArgumentException expected) {
                continue;
            }
            throw failure(helper, "a radiator factor of %s was accepted", bad);
        }
        helper.succeed();
    }

    @GameTest
    public void aGasBlastClearsOnlyNaturalRock(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos centre = TestLayers.pos(1, 7000, 60, Z);
        stoneCube(level, centre, 3);
        Map<BlockPos, Block> kept = new LinkedHashMap<>();
        Map<BlockPos, Block> cleared = new LinkedHashMap<>();
        kept.put(centre.east(), Blocks.OAK_PLANKS);
        kept.put(centre.above(), Blocks.STONE_BRICKS);
        kept.put(centre.below(), Blocks.GOLD_BLOCK);
        kept.put(centre.west(), HazardBlocks.COMPANY_ROCK);
        kept.put(centre.south(), Blocks.LAVA);
        kept.put(centre.east().north().below(), Blocks.DIRT);
        cleared.put(centre.east().above(), OreBlocks.of(OreType.IRONIUM));
        cleared.put(centre.west().above(), HazardBlocks.GAS_POCKET);
        cleared.put(centre.north(), Blocks.STONE);
        cleared.put(centre.east().south().above(), Blocks.DEEPSLATE);
        for (Map.Entry<BlockPos, Block> entry : kept.entrySet()) {
            level.setBlock(entry.getKey(), entry.getValue().defaultBlockState(), 2);
        }
        for (Map.Entry<BlockPos, Block> entry : cleared.entrySet()) {
            level.setBlock(entry.getKey(), entry.getValue().defaultBlockState(), 2);
        }
        level.setBlock(centre, HazardBlocks.GAS_POCKET.defaultBlockState(), 2);
        level.destroyBlock(centre, false);
        GasHazard.vent(level, centre);

        for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-3, -3, -3), centre.offset(3, 3, 3))) {
            BlockState state = level.getBlockState(pos);
            boolean inside = Math.abs(pos.getX() - centre.getX()) <= 1
                    && Math.abs(pos.getY() - centre.getY()) <= 1
                    && Math.abs(pos.getZ() - centre.getZ()) <= 1;
            Block wasKept = kept.get(pos);
            if (wasKept != null) {
                if (!state.is(wasKept)) {
                    throw failure(
                            helper,
                            "the blast removed %s at %s, which is not natural rock",
                            wasKept,
                            pos.toShortString());
                }
            } else if (inside && !state.isAir()) {
                throw failure(
                        helper, "the blast left %s at %s inside the 3 x 3 x 3", state.getBlock(), pos.toShortString());
            } else if (!inside && !state.is(Blocks.STONE)) {
                throw failure(
                        helper,
                        "the blast reached %s, outside the 3 x 3 x 3: found %s",
                        pos.toShortString(),
                        state.getBlock());
            }
        }
        helper.succeed();
    }

    @GameTest
    public void theBlastIsNaturalRockByTagAndCompanyRockIsNot(GameTestHelper helper) {
        BlockState[] natural = {
            Blocks.STONE.defaultBlockState(),
            Blocks.DEEPSLATE.defaultBlockState(),
            OreBlocks.of(OreType.EINSTEINIUM).defaultBlockState(),
            HazardBlocks.GAS_POCKET.defaultBlockState()
        };
        BlockState[] other = {
            Blocks.OAK_PLANKS.defaultBlockState(),
            Blocks.STONE_BRICKS.defaultBlockState(),
            HazardBlocks.COMPANY_ROCK.defaultBlockState(),
            Blocks.LAVA.defaultBlockState(),
            Blocks.AIR.defaultBlockState()
        };
        for (BlockState state : natural) {
            if (!state.is(HazardBlocks.NATURAL_ROCK)) {
                throw failure(helper, "%s should be natural rock", state.getBlock());
            }
        }
        for (BlockState state : other) {
            if (state.is(HazardBlocks.NATURAL_ROCK)) {
                throw failure(helper, "%s should not be natural rock", state.getBlock());
            }
        }
        helper.succeed();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aGasBlastCostsAPodDepthTimesRadiator(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos centre = TestLayers.pos(1, 7100, 60, Z);
        FarChunks.awaitEntityTicking(helper, level, centre, () -> {
            stoneCube(level, centre, 3);
            PodEntity near = pod(level, Vec3.atBottomCenterOf(centre.above()));
            PodEntity far = pod(level, Vec3.atBottomCenterOf(centre.offset(10, 1, 0)));
            float before = near.hull();
            level.setBlock(centre, HazardBlocks.GAS_POCKET.defaultBlockState(), 2);
            // A second pocket in the blast: the blast is one event, so it is one payment.
            level.setBlock(centre.east(), HazardBlocks.GAS_POCKET.defaultBlockState(), 2);
            level.destroyBlock(centre, false);
            GasHazard.vent(level, centre);

            float damage = GasHazard.damage(Depth.of(level, centre.getY()), 1f);
            if (damage <= 0f || damage >= before) {
                throw failure(helper, "the test depth gives a damage of %s on a hull of %s", damage, before);
            }
            if (Math.abs(near.hull() - (before - damage)) > 1e-3f) {
                throw failure(
                        helper,
                        "the pod's hull is %s after the blast, expected %s - %s = %s",
                        near.hull(),
                        before,
                        damage,
                        before - damage);
            }
            if (far.hull() != before) {
                throw failure(helper, "a pod 10 blocks away was hurt: hull %s", far.hull());
            }
            near.discard();
            far.discard();
            helper.succeed();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aTierTwoRadiatorTakesThreeQuartersOfAGasBlast(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos centre = TestLayers.pos(1, 7800, 60, Z);
        FarChunks.awaitEntityTicking(helper, level, centre, () -> {
            MinecraftServer server = level.getServer();
            UUID founder = UUID.randomUUID();
            Optional<CharterRefusal> refusal = Charters.found(server, founder, "Radiator gas");
            if (refusal.isPresent()) {
                throw failure(helper, "the charter was refused for founder %s: %s", founder, refusal);
            }
            CharterId charter =
                    Charters.charterOfOrThrow(server, founder).orElseThrow().id();
            stoneCube(level, centre, 3);
            PodEntity cooled = pod(level, Vec3.atBottomCenterOf(centre.above()));
            PodComponents.register(cooled, charter);
            PodComponents.install(cooled, ComponentItems.mint(server, ComponentTrack.RADIATOR, 2, charter));
            float cooledLoss = ventLoss(level, centre, cooled);
            cooled.discard();
            stoneCube(level, centre, 3);
            PodEntity stock = pod(level, Vec3.atBottomCenterOf(centre.above()));
            float stockLoss = ventLoss(level, centre, stock);
            stock.discard();

            float base = GasHazard.damage(Depth.of(level, centre.getY()), 1f);
            if (Math.abs(stockLoss - base) > 1e-3f) {
                throw failure(helper, "the stock pod lost %s, expected the base %s", stockLoss, base);
            }
            if (Math.abs(cooledLoss - UpgradeTuning.DEFAULT.ratio(ComponentTrack.RADIATOR, 2) * base) > 1e-3f) {
                throw failure(
                        helper, "the tier 2 radiator pod lost %s, expected the tier 2 ratio x %s", cooledLoss, base);
            }
            helper.succeed();
        });
    }

    /** The hull {@code pod} loses when a pocket at {@code centre} is mined. */
    private static float ventLoss(ServerLevel level, BlockPos centre, PodEntity pod) {
        float before = pod.hull();
        level.setBlock(centre, HazardBlocks.GAS_POCKET.defaultBlockState(), 2);
        level.destroyBlock(centre, false);
        GasHazard.vent(level, centre);
        return before - pod.hull();
    }

    /** The drill removes the pocket like any block, so nothing in {@code PodDrill} knows about gas. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodDrillingIntoGasPaysTheBlast(GameTestHelper helper) {
        int x = 9000;
        int floor = TestLayers.worldY(1, 60);
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor);
        BlockPos gas = new BlockPos(x - 1, floor - 1, Z - 1);
        level.setBlock(gas, HazardBlocks.GAS_POCKET.defaultBlockState(), 2);
        Rig rig = Rig.await(helper, level, new Vec3(x, floor, Z), "gas-driller");
        float[] before = {Float.NaN};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            if (Float.isNaN(before[0])) {
                before[0] = rig.pod.get().hull();
            }
            if (level.getBlockState(gas).isAir()) {
                rig.pilot.releaseInput();
                float damage = GasHazard.damage(Depth.of(level, gas.getY()), 1f);
                if (damage <= 0f) {
                    throw failure(helper, "the test depth gives no gas damage");
                }
                if (Math.abs(rig.pod.get().hull() - (before[0] - damage)) > 1e-3f) {
                    throw failure(
                            helper,
                            "the drilled pod has hull %s, expected %s - %s",
                            rig.pod.get().hull(),
                            before[0],
                            damage);
                }
                rig.pod.get().discard();
                helper.succeed();
            }
        });
    }

    /** SPEC section 9 and the note from #54: a mod ore in layer 2 is deep rock like any other. */
    @GameTest
    public void bareHandsCannotBreakAModOreInLayerTwo(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        MockPlayer mock = MockPlayers.join(helper, "ore-hands");
        ServerLevel one = TestLayers.level(helper, 1);
        ServerLevel two = TestLayers.level(helper, 2);
        BlockPos pos = TestLayers.pos(2, 7200, 80, Z);
        BlockPos pos1 = TestLayers.pos(1, 7200, 80, Z);
        Block ironium = OreBlocks.of(OreType.IRONIUM);
        mock.teleportTo(two, Vec3.atBottomCenterOf(pos.above(4)), 0, 0);
        mock.player().setGameMode(GameType.SURVIVAL);
        two.setBlock(pos, ironium.defaultBlockState(), 3);
        if (mock.player().gameMode.destroyBlock(pos) || !two.getBlockState(pos).is(ironium)) {
            throw failure(helper, "a survival player broke ironium ore with a bare hand in layer_2");
        }
        for (OreType type : OreType.values()) {
            BlockPos other = pos.east(1 + type.ordinal());
            two.setBlock(other, OreBlocks.of(type).defaultBlockState(), 3);
            if (mock.player().gameMode.destroyBlock(other)
                    || !two.getBlockState(other).is(OreBlocks.of(type))) {
                throw failure(helper, "a survival player broke %s with a bare hand in layer_2", type.blockId());
            }
        }
        mock.player().setGameMode(GameType.ADVENTURE);
        if (mock.player().gameMode.destroyBlock(pos) || !two.getBlockState(pos).is(ironium)) {
            throw failure(helper, "an adventure player broke ironium ore with a bare hand in layer_2");
        }
        mock.teleportTo(one, Vec3.atBottomCenterOf(pos1.above(4)), 0, 0);
        mock.player().setGameMode(GameType.SURVIVAL);
        one.setBlock(pos1, ironium.defaultBlockState(), 3);
        if (!mock.player().gameMode.destroyBlock(pos1)) {
            throw failure(helper, "a survival player could not break ironium ore with a bare hand in layer_1");
        }
        helper.succeed();
    }

    @GameTest
    public void bareHandsCannotBreakCompanyRockInAnyLayer(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        MockPlayer mock = MockPlayers.join(helper, "company-hands");
        for (int layer = 1; layer <= 2; layer++) {
            BlockPos pos = TestLayers.pos(layer, 7300, 80, Z);
            ServerLevel level = TestLayers.level(helper, layer);
            mock.teleportTo(level, Vec3.atBottomCenterOf(pos.above(4)), 0, 0);
            level.setBlock(pos, HazardBlocks.COMPANY_ROCK.defaultBlockState(), 3);
            for (GameType mode : new GameType[] {GameType.SURVIVAL, GameType.ADVENTURE}) {
                mock.player().setGameMode(mode);
                if (mock.player().gameMode.destroyBlock(pos)
                        || !level.getBlockState(pos).is(HazardBlocks.COMPANY_ROCK)) {
                    throw failure(helper, "a %s player broke company rock with a bare hand in layer_%d", mode, layer);
                }
            }
            if (!level.getBlockState(pos).is(HazardBlocks.UNDIGGABLE)) {
                throw failure(helper, "company rock is not in the undiggable tag");
            }
        }
        helper.succeed();
    }

    /**
     * Company rock is the undiggable tag's one block, and a drill refuses anything in the tag whatever its hardness: the
     * test data pack tags coarse dirt too, which is soft, so only the tag can be what stops the drill.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodDrillCannotBoreCompanyRockOrAnyUndiggableBlock(GameTestHelper helper) {
        int floor = TestLayers.worldY(1, 60);
        Block[] blockers = {HazardBlocks.COMPANY_ROCK, Blocks.COARSE_DIRT};
        ServerLevel level = TestLayers.level(helper, 1);
        Rig[] refused = new Rig[blockers.length];
        BlockPos[] blocked = new BlockPos[blockers.length];
        for (int i = 0; i < blockers.length; i++) {
            int x = 9100 + 32 * i;
            room(level, x, floor);
            blocked[i] = new BlockPos(x - 1, floor - 1, Z - 1);
            level.setBlock(blocked[i], blockers[i].defaultBlockState(), 2);
            refused[i] = Rig.await(helper, level, new Vec3(x, floor, Z), "undiggable-" + i);
        }
        int controlX = 9100 + 32 * blockers.length;
        room(level, controlX, floor);
        Rig control = Rig.await(helper, level, new Vec3(controlX, floor, Z), "undiggable-control");
        boolean[] controlDrilled = {false};
        TestTicks.each(helper, () -> {
            if (!control.pod.isPresent()) {
                return;
            }
            for (Rig rig : refused) {
                if (!rig.pod.isPresent()) {
                    return;
                }
            }
            controlDrilled[0] |= control.pod.get().drilling();
            for (int i = 0; i < blockers.length; i++) {
                if (refused[i].pod.get().drilling()
                        || !level.getBlockState(blocked[i]).is(blockers[i])) {
                    throw failure(helper, "the drill started on, or removed, %s", blockers[i]);
                }
            }
            if (control.pod.get().tickCount < 120) {
                return;
            }
            if (!controlDrilled[0]) {
                throw failure(helper, "the control pod never drilled the plain stone, so the test proved nothing");
            }
            for (int i = 0; i < blockers.length; i++) {
                if (!refused[i].pod.get().onGround()) {
                    throw failure(
                            helper,
                            "pod %d is not standing on the floor of its room: %s",
                            i,
                            refused[i].pod.get().position());
                }
                // The pod's whole 2 x 2 slab is refused, so the plain stone beside the blocker stays too.
                for (int dx = 0; dx <= 1; dx++) {
                    for (int dz = 0; dz <= 1; dz++) {
                        BlockPos cell = blocked[i].offset(dx, 0, dz);
                        if (level.getBlockState(cell).isAir()) {
                            throw failure(helper, "the drill bored %s next to %s", cell.toShortString(), blockers[i]);
                        }
                    }
                }
            }
            for (Rig rig : refused) {
                rig.pod.get().discard();
            }
            control.pod.get().discard();
            helper.succeed();
        });
    }

    /**
     * Gas vents when it is mined (see {@code GasHazard}): by hand here, by a drill in {@code
     * aPodDrillingIntoGasPaysTheBlast}.
     */
    @GameTest
    public void handBreakingAGasPocketVentsIt(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos centre = TestLayers.pos(1, 7400, 60, Z);
        stoneCube(level, centre, 3);
        MockPlayer mock = MockPlayers.join(helper, "gas-hands");
        mock.teleportTo(level, Vec3.atBottomCenterOf(centre.above(6)), 0, 0);
        mock.player().setGameMode(GameType.SURVIVAL);
        level.setBlock(centre, HazardBlocks.GAS_POCKET.defaultBlockState(), 2);
        if (!mock.player().gameMode.destroyBlock(centre)) {
            throw failure(helper, "a survival player could not break a gas pocket with a bare hand in layer_1");
        }
        for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-3, -3, -3), centre.offset(3, 3, 3))) {
            boolean inside = Math.abs(pos.getX() - centre.getX()) <= 1
                    && Math.abs(pos.getY() - centre.getY()) <= 1
                    && Math.abs(pos.getZ() - centre.getZ()) <= 1;
            if (inside != level.getBlockState(pos).isAir()) {
                throw failure(
                        helper,
                        "after a hand break %s is %s, expected %s",
                        pos.toShortString(),
                        level.getBlockState(pos).getBlock(),
                        inside ? "air" : "stone");
            }
        }
        helper.succeed();
    }

    /** A pocket that is removed by anything but mining (a command, carving, fluid, a moved block) is only removed. */
    @GameTest
    public void removingAGasPocketWithoutMiningItDoesNotVent(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos centre = TestLayers.pos(1, 7500, 60, Z);
        int[] flags = {Block.UPDATE_ALL, Block.UPDATE_ALL | Block.UPDATE_MOVE_BY_PISTON, Block.UPDATE_CLIENTS};
        for (int flag : flags) {
            stoneCube(level, centre, 3);
            level.setBlock(centre, HazardBlocks.GAS_POCKET.defaultBlockState(), 2);
            // room-carver: replaces a gas pocket in a stone cube to test its venting: not a room
            level.setBlock(centre, Blocks.AIR.defaultBlockState(), flag);
            expectCubeIsStoneAroundAir(helper, level, centre, "setBlock with flags " + flag);
        }
        stoneCube(level, centre, 3);
        level.setBlock(centre, HazardBlocks.GAS_POCKET.defaultBlockState(), 2);
        level.setBlock(centre, Blocks.WATER.defaultBlockState(), 3);
        expectCubeIsStoneAroundAir(helper, level, centre, "fluid replacing it");
        stoneCube(level, centre, 3);
        level.setBlock(centre, HazardBlocks.GAS_POCKET.defaultBlockState(), 2);
        level.destroyBlock(centre, false);
        expectCubeIsStoneAroundAir(helper, level, centre, "destroyBlock");
        helper.succeed();
    }

    @GameTest
    public void aPistonMovingAGasPocketDoesNotVentIt(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        ServerLevel level = helper.getLevel();
        BlockPos gas = helper.absolutePos(new BlockPos(1, 4, 1));
        stoneCube(level, gas, 3);
        // room-carver: one block beside a gas pocket in the overworld test structure, not layer rock
        level.setBlock(gas.east(), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(gas, HazardBlocks.GAS_POCKET.defaultBlockState(), 2);
        level.setBlock(
                gas.west(), Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST), 2);
        level.setBlock(gas.west().above(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        helper.runAfterDelay(15, () -> {
            if (!level.getBlockState(gas.east()).is(HazardBlocks.GAS_POCKET)) {
                throw failure(
                        helper,
                        "the piston did not move the gas pocket (found %s), so the test proved nothing",
                        level.getBlockState(gas.east()).getBlock());
            }
            for (BlockPos near : new BlockPos[] {
                gas.above(), gas.below(), gas.north(), gas.south(), gas.above().north()
            }) {
                if (!level.getBlockState(near).is(Blocks.STONE)) {
                    throw failure(helper, "the moved gas pocket blasted %s", near.toShortString());
                }
            }
            helper.succeed();
        });
    }

    private static void expectCubeIsStoneAroundAir(
            GameTestHelper helper, ServerLevel level, BlockPos centre, String what) {
        for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-3, -3, -3), centre.offset(3, 3, 3))) {
            boolean isCentre = pos.equals(centre);
            BlockState state = level.getBlockState(pos);
            boolean right = isCentre ? !state.is(Blocks.STONE) : state.is(Blocks.STONE);
            if (!right) {
                throw failure(
                        helper, "%s: %s is %s, so the pocket vented", what, pos.toShortString(), state.getBlock());
            }
        }
    }

    // Sampling and counting.

    private static Block[] placedBlocks() {
        OreType[] types = OreType.values();
        Block[] blocks = new Block[types.length];
        for (int i = 0; i < types.length; i++) {
            blocks[i] = OreBlocks.of(types[i]);
        }
        return blocks;
    }

    /**
     * Counts the blocks of {@link #SIDE} x {@link #SIDE} chunks of each layer's band, once for all the tests of the class, and runs
     * {@code then} with the result. The chunks load on the worker threads and the count takes one chunk a tick, so the server keeps
     * ticking for the tests beside this one (#1016).
     */
    private static void sample(GameTestHelper helper, Consumer<Census[]> then) {
        cached(
                helper,
                CENSUS,
                layer -> {
                    CampaignBands.Band band = CampaignBands.layer(layer);
                    return new Rows(helper.getLevel(), band.minY(), band.height());
                },
                then);
    }

    private static void cached(
            GameTestHelper helper, CachedCensus cache, IntFunction<Rows> rowsOf, Consumer<Census[]> then) {
        if (cache.value != null) {
            then.accept(cache.value);
            return;
        }
        if (cache.pending) {
            // A tick body, not a sequence step: a sequence swallows a failure and polls on, so a dead owner would hide
            // for the whole maxTicks.
            FarChunks.Deadline deadline = FarChunks.deadline();
            boolean[] done = {false};
            TestTicks.each(helper, () -> {
                if (done[0]) {
                    return;
                }
                Census[] value = cache.value;
                deadline.await(
                        helper,
                        helper.getLevel(),
                        value != null,
                        () -> "the census owner never finished; see its failure");
                if (value != null) {
                    done[0] = true;
                    then.accept(value);
                }
            });
            return;
        }
        cache.pending = true;
        count(helper, rowsOf, result -> {
            cache.value = result;
            then.accept(result);
        });
    }

    /** The rows of one layer: the level that holds it and the Ys it spans in that level. */
    private record Rows(ServerLevel level, int minY, int height) {}

    private static void count(GameTestHelper helper, IntFunction<Rows> rowsOf, Consumer<Census[]> then) {
        Rows[] rows = new Rows[SAMPLED_LAYERS];
        List<Map<Block, Integer>[]> found = new ArrayList<>();
        for (int layer = 0; layer < SAMPLED_LAYERS; layer++) {
            rows[layer] = rowsOf.apply(layer + 1);
            found.add(newCounters(Zones.count(layer + 1)));
        }
        List<FarChunks.At> chunks = new ArrayList<>();
        for (Rows layer : rows) {
            for (int cx = FIRST_CHUNK; cx < FIRST_CHUNK + SIDE; cx++) {
                for (int cz = FIRST_CHUNK; cz < FIRST_CHUNK + SIDE; cz++) {
                    chunks.add(new FarChunks.At(layer.level(), cx, cz));
                }
            }
        }
        Census[] result = new Census[ZONE_NAMES.length];
        int[][] blocks = new int[SAMPLED_LAYERS][Zones.MAX_COUNT];
        int[][] candidates = new int[SAMPLED_LAYERS][Zones.MAX_COUNT];
        // Deep crates (#1653) whose state names another layer than the one they stand in, by layer: none should.
        List<List<String>> mislayered = new ArrayList<>();
        for (int layer = 0; layer < SAMPLED_LAYERS; layer++) {
            mislayered.add(new ArrayList<>());
        }
        int[] next = {0};
        long[] start = {0};
        FarChunks.whenBlocksLoaded(helper, chunks, () -> {
            start[0] = System.nanoTime();
            helper.startSequence()
                    .thenWaitUntil(() -> {
                        At at = chunks.get(next[0]);
                        int layer = next[0] / (SIDE * SIDE);
                        countChunk(
                                rows[layer],
                                layer + 1,
                                at,
                                blocks[layer],
                                candidates[layer],
                                found.get(layer),
                                mislayered.get(layer));
                        if (++next[0] < chunks.size()) {
                            throw helper.assertionException("counted %s of %s chunks", next[0], chunks.size());
                        }
                    })
                    .thenExecute(() -> {
                        LOGGER.info(
                                "Sampled {} chunks of {} layers, one a tick, in {} ms",
                                chunks.size(),
                                SAMPLED_LAYERS,
                                Math.round((System.nanoTime() - start[0]) / 1e6));
                        int first = 0;
                        for (int layer = 0; layer < SAMPLED_LAYERS; layer++) {
                            int zones = Zones.count(layer + 1);
                            for (int index = 0; index < zones; index++) {
                                // Zone 0 of a layer is its top one.
                                result[first + index] = new Census(
                                        blocks[layer][index],
                                        candidates[layer][index],
                                        found.get(layer)[index],
                                        List.copyOf(mislayered.get(layer)));
                            }
                            first += zones;
                        }
                        then.accept(result);
                    });
        });
    }

    private static void countChunk(
            Rows rows,
            int layer,
            FarChunks.At at,
            int[] blocks,
            int[] candidates,
            Map<Block, Integer>[] found,
            List<String> mislayered) {
        ServerLevel level = rows.level();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = at.chunkX() << 4; x < (at.chunkX() << 4) + 16; x++) {
            for (int z = at.chunkZ() << 4; z < (at.chunkZ() << 4) + 16; z++) {
                for (int y = rows.minY(); y < rows.minY() + rows.height(); y++) {
                    BlockState state = level.getBlockState(pos.set(x, y, z));
                    int zone = Zones.index(Zones.count(layer), rows.minY(), rows.height(), y);
                    blocks[zone]++;
                    if (state.is(LayerBlocks.CAVE_CRATE) && state.getValue(CaveCrateBlock.LAYER) != layer) {
                        mislayered.add(pos.toShortString());
                    }
                    if (isCandidate(state)) {
                        candidates[zone]++;
                        found[zone].merge(state.getBlock(), 1, Integer::sum);
                    }
                }
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<Block, Integer>[] newCounters(int count) {
        Map<Block, Integer>[] counters = new Map[count];
        for (int i = 0; i < count; i++) {
            counters[i] = new LinkedHashMap<>();
        }
        return counters;
    }

    /**
     * Blocks that a zone fill may have decided: the layer's rock, what it puts in it, and lava sources (flowing lava is
     * not its).
     */
    private static boolean isCandidate(BlockState state) {
        if (state.is(Blocks.LAVA)) {
            return state.getFluidState().isSource();
        }
        // Columnar basalt is layer 3's rock that its lining turned (#972) after the fill rolled it.
        return state.is(LayerBlocks.GROUND)
                || state.is(FindRegistry.FINDS)
                || state.is(BuriedScrap.BLOCK)
                || state.is(LayerBlocks.COLUMNAR_BASALT)
                || state.is(LayerBlocks.CAVE_CRATE)
                || state.is(HazardBlocks.COMPANY_ROCK)
                || state.is(HazardBlocks.GAS_POCKET)
                || OreRegistry.typeOf(state.getBlock()).isPresent();
    }

    /**
     * What a zone's table gives this ore. But for {@link #DEEPER_PAYS_BETTER} it is the original's chance for this ore
     * on one tile, averaged over the zone's rows, given the tile is solid (REFERENCE.md
     * section 4): 20% of tiles are ore, 80% of those of the base tier {@code 6 + random(row / 65 + 2)}, 16% one tier up and
     * 4% two up (a quarter of those become artifacts below row 80, which have no block here). Times {@link #SLAB_SCALE}.
     */
    private static double oreChance(Block block, int zone) {
        OreType type = OreRegistry.typeOf(block).orElseThrow();
        if (type == OreType.CICATRIUM) {
            return CICATRIUM[zone];
        }
        if (zone < DEEPER_PAYS_BETTER.size()) {
            Double chance = DEEPER_PAYS_BETTER.get(zone).get(type);
            if (chance != null) {
                return chance;
            }
        }
        return ladderChance(LADDER.indexOf(type), zone);
    }

    /**
     * The sale ores by price, Cicatrium apart (#1685, ADR 0143). The original's ores (up to Einsteinium) keep its
     * tiers; an ore it does not have takes its chance from its neighbours ({@link #ladderChance}).
     */
    private static final List<OreType> LADDER = OreType.byPrice().reversed().stream()
            .filter(type -> type != OreType.CICATRIUM)
            .toList();

    /** The original's tier of each of its ores: Ironium is tier 6, as its generator counts them. */
    private static final Map<OreType, Integer> ORIGINAL_TIER = Map.of(
            OreType.IRONIUM, 6,
            OreType.BRONZIUM, 7,
            OreType.SILVERIUM, 8,
            OreType.GOLDIUM, 9,
            OreType.PLATINIUM, 10,
            OreType.EINSTEINIUM, 11);

    /**
     * The sliding window (#1685, ADR 0143): the cheapest ore of the ladder each zone of layers 1 and 2 still places, by
     * its index in {@link #LADDER}. Prospector's Run drops Ironium, so the zone holds seven sale ores.
     */
    private static final int[] CHEAPEST = {0, 0, 0, 0, 0, 1};

    /** The zone, in {@link #ZONE_NAMES}, where each new ore first places: its home zone (ADR 0143). */
    private static final Map<OreType, Integer> FIRST_ZONE =
            Map.of(OreType.COBALTIUM, 4, OreType.FERMIUM, 7, OreType.MENDELEVIUM, 8);

    /**
     * The chance of the ore at {@code index} of {@link #LADDER} in a zone of layers 1 and 2. Below the zone's window it
     * is none. An ore of the original takes the original's chance over the zone's rows; a new ore takes the geometric
     * mean of the ore below it and the original's ore above it, or half the one below where nothing above it places
     * there.
     */
    private static double ladderChance(int index, int zone) {
        OreType type = LADDER.get(index);
        if (index < CHEAPEST[zone] || zone < FIRST_ZONE.getOrDefault(type, 0)) {
            return 0;
        }
        Integer tier = ORIGINAL_TIER.get(type);
        if (tier != null) {
            return originalChance(tier, zone);
        }
        double below = ladderChance(index - 1, zone);
        for (int above = index + 1; above < LADDER.size(); above++) {
            Integer aboveTier = ORIGINAL_TIER.get(LADDER.get(above));
            if (aboveTier != null) {
                double chance = originalChance(aboveTier, zone);
                return chance > 0 ? Math.sqrt(below * chance) : below / 2;
            }
        }
        return below / 2;
    }

    /** The original's chance for its ore of {@code tier} on one tile of the zone, as {@link #oreChance} says. */
    private static double originalChance(int tier, int zone) {
        double sum = 0;
        int rows = 0;
        for (int row = ROWS[zone][0]; row <= ROWS[zone][1]; row++) {
            int n = row / 65 + 2;
            double artifacts = row > 80 ? 0.25 : 0;
            sum += 0.2
                    * (0.8 * share(tier, 6, n) + 0.16 * share(tier, 7, n) + 0.04 * (1 - artifacts) * share(tier, 8, n));
            rows++;
        }
        return SLAB_SCALE * sum / rows;
    }

    /** Chance that {@code 'first' + random(n)} is {@code tier}. */
    private static double share(int tier, int first, int n) {
        return tier >= first && tier < first + n ? 1.0 / n : 0;
    }

    /**
     * Each block is an independent roll, so a count is binomial: it must be within five standard deviations of
     * {@code candidates x chance}, plus one block for a chance so small that the count is mostly 0 or 1. Five sigma is a
     * failure about once in two million per check, and the zone tables have about a hundred of them. A chance of 0
     * must give a count of 0.
     */
    private static void expectFrequency(GameTestHelper helper, int zone, Census counted, Block block, double chance) {
        int n = counted.candidates();
        int actual = counted.of(block);
        double expected = n * chance;
        double tolerance = chance == 0 ? 0 : 5 * Math.sqrt(n * chance * (1 - chance)) + 1;
        LOGGER.info(
                "{} {}: {} of {} blocks ({} %), expected {} ({} %), tolerance {}",
                ZONE_NAMES[zone],
                block.getName().getString(),
                actual,
                n,
                String.format("%.4f", 100.0 * actual / n),
                Math.round(expected),
                String.format("%.4f", 100 * chance),
                Math.round(tolerance));
        if (Math.abs(actual - expected) > tolerance) {
            throw failure(
                    helper,
                    "%s has %d of %s in %d blocks, expected %.0f +- %.0f",
                    ZONE_NAMES[zone],
                    actual,
                    block,
                    n,
                    expected,
                    tolerance);
        }
    }

    private static void expectPresence(GameTestHelper helper, int zone, Census counted, Block block, boolean present) {
        int actual = counted.of(block);
        if (present != (actual > 0)) {
            throw failure(
                    helper, "%s has %d of %s, expected %s", ZONE_NAMES[zone], actual, block, present ? "some" : "none");
        }
    }

    // World building.

    /** A cube of stone, {@code radius} blocks out from {@code centre} on every axis. */
    private static void stoneCube(ServerLevel level, BlockPos centre, int radius) {
        for (BlockPos pos : BlockPos.betweenClosed(
                centre.offset(-radius, -radius, -radius), centre.offset(radius, radius, radius))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
        }
    }

    /** Stone up to and including y=floor-1 under a 9 x 9 around (x, Z), and air for 10 blocks above it. */
    private static void room(ServerLevel level, int x, int floor) {
        RoomCarver.carve(level, x - 4, x + 4, floor - 8, floor - 1, Z - 4, Z + 4, Blocks.STONE);
        RoomCarver.carve(level, x - 4, x + 4, floor, floor + 10, Z - 4, Z + 4, Blocks.AIR);
    }

    private static PodEntity pod(ServerLevel level, Vec3 at) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }

    /** A mock pilot, and the pod it sits in once the far chunk ticks entities. */
    private static final class Rig {
        private final MockPlayer pilot;
        private final Arrival<PodEntity> pod = new Arrival<>("pod", "the far chunk ticks");

        private Rig(MockPlayer pilot) {
            this.pilot = pilot;
        }

        /** Must be called from the test method; the pod sprints (bores down) from the moment it exists. */
        static Rig await(GameTestHelper helper, ServerLevel level, Vec3 at, String name) {
            MockPlayer pilot = MockPlayers.join(helper, name);
            pilot.teleportTo(level, at, 0f, 0f);
            Rig rig = new Rig(pilot);
            FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(at), () -> {
                PodEntity pod = OrePlacementTest.pod(level, at);
                if (!pilot.player().startRiding(pod)) {
                    throw failure(helper, "the pilot could not mount the pod");
                }
                pilot.setInput(SPRINT);
                rig.pod.set(pod);
            });
            return rig;
        }
    }
}
