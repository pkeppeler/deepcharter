package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.CampaignBands.Band;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.StructureKind;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.sound.phonograph.PhonographRegistry;
import io.github.pkeppeler.deepcharter.test.support.BlockSurvey;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for what the campaign world holds besides terrain (#743, ADR 0059): the structure sites of each layer (ADR 0025), the
 * Prospector wreck, the Conduit, the cave stalks and the figure spawns, each in its own band. The zone fill's ore is in
 * {@code OrePlacementTest}. The world is {@code deepcharter:campaign_sample}; the band table is {@link CampaignBands}.
 */
public class CampaignContentTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(CampaignContentTest.class);
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 1000;
    /** A spacing cell of the sample level that no other test draws, away from the Conduit's column. */
    private static final int CELL = 3;

    /** The ordinary wreck's cell: a pod is saved with its chunk, so the test that reads it keeps a cell that no other test generates. */
    private static final int WRECK_CELL = 4;

    private static final int SPACING = LayerTuning.DEFAULT.structureSpacing();
    /** Spacing cells searched for sites: five by five. */
    private static final int CELLS = 5;
    /** The cave stalks are counted within this many chunks of the origin, a square of twice this and one on a side. */
    private static final int STALK_CHUNKS = 5;
    /**
     * The fewest ordinary stalk columns those chunks of layer 1 hold, with a wide margin under what grows (measured at
     * #1453), and far over what grew while the stalks' rows missed most of Topsoil Claims (#1401).
     */
    private static final int MIN_CAVE_STALK_COLUMNS = 100;

    /**
     * What the shipped biomes hold to check: the surface stalks' height range, the cave stalks' layer rows, and a zone fill for each zone of
     * each layer. A feature a PR removes lowers it on purpose.
     */
    private static final int MIN_RANGES_CHECKED = 2
            + IntStream.rangeClosed(1, CampaignBands.LAYERS.size())
                    .map(Zones::count)
                    .sum();
    /**
     * The zone biomes' features that pick layer rows and then check the biome, whose rows are checked against the zones
     * that list them (measured at #1453). A feature a PR removes lowers it on purpose.
     */
    private static final int MIN_ZONE_ROWS_CHECKED = 8;
    /** Placement modifiers that say nothing about the height, so a range check passes them. Any other type fails the check. */
    private static final Set<String> NEUTRAL_MODIFIERS = Set.of(
            "minecraft:count",
            "minecraft:in_square",
            "minecraft:rarity_filter",
            "minecraft:biome",
            "minecraft:offset",
            "minecraft:heightmap",
            "minecraft:environment_scan",
            "minecraft:block_predicate_filter",
            "deepcharter:in_chunk_offset");

    private static final String FIGURE = "deepcharter:lampless_figure";
    /** The test data pack's campaign sample dimension. */
    private static final String DIMENSION = "/data/deepcharter/dimension/campaign_sample.json";

    /** The one feature unbuilt depth carries: its biome is in every column of the campaign world, so the pass runs once for each chunk. */
    private static final String CRUST_PASS = "deepcharter:grained_crust_pass";

    private static final String UNBUILT_BIOME = "deepcharter:unbuilt_depth";
    /** The layers whose zones spawn the lampless figure: the Claim and the Old Workings (CREATURES section 5). */
    private static final int FIGURE_LAYERS = 2;

    /**
     * The layers the world generates from (the biome source's data, which {@code LayerChain.campaignLayers} reads) are the band table
     * {@code bandAt} reads, so the two sources of the campaign layout cannot drift.
     */
    @GameTest(environment = CampaignEnvironments.B, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theGeneratedLayersAreTheBandTable(GameTestHelper helper) {
        List<LayerChain.Band> generated = LayerChain.campaignLayers(helper.getLevel());
        expect(
                helper,
                generated.size() == CampaignBands.LAYERS.size(),
                "the biome source has %d layers, the band table %d",
                generated.size(),
                CampaignBands.LAYERS.size());
        for (LayerChain.Band band : generated) {
            Band table = CampaignBands.layer(band.layer());
            expect(
                    helper,
                    band.minY() == table.minY() && band.height() == table.height(),
                    "layer %d is %d+%d in the biome source, %d+%d in the band table",
                    band.layer(),
                    band.minY(),
                    band.height(),
                    table.minY(),
                    table.height());
        }
        helper.succeed();
    }

    @GameTest(environment = CampaignEnvironments.B, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void structureSitesStayInsideTheirBandsMargins(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos conduit = conduit(helper);
        LayerTuning tuning = LayerTuning.DEFAULT;
        for (int number = 1; number <= CampaignBands.LAYERS.size(); number++) {
            Band band = CampaignBands.layer(number);
            for (StructureKind kind : StructureKind.inLayer(number)) {
                for (int cellX = 0; cellX < CELLS; cellX++) {
                    for (int cellZ = 0; cellZ < CELLS; cellZ++) {
                        StructureSite site = StructureSite.in(
                                level.getSeed(), kind, band.minY(), band.height(), cellX, cellZ, conduit);
                        BoundingBox box = site.bounds();
                        String where = kind + " in cell " + cellX + ", " + cellZ + " at " + box;
                        expect(
                                helper,
                                box.minX() >= cellX * SPACING
                                        && box.maxX() < (cellX + 1) * SPACING
                                        && box.minZ() >= cellZ * SPACING
                                        && box.maxZ() < (cellZ + 1) * SPACING,
                                "%s is out of its cell",
                                where);
                        if (kind == StructureKind.KELLS_SHAFT) {
                            // The shaft runs from the first block above the crust and has no margin of its own.
                            expect(
                                    helper,
                                    site.origin().getY() == band.minY() + CampaignBands.crustRows()
                                            && box.maxY() <= band.maxY() - tuning.structureCeilingMargin(),
                                    "%s is not from the crust to under the ceiling margin",
                                    where);
                            continue;
                        }
                        Zones.Span zone = TestLayers.zoneSpan(band, kind.zone());
                        expect(
                                helper,
                                box.minY() >= band.minY() + tuning.structureFloorMargin()
                                        && box.maxY() <= band.maxY() - tuning.structureCeilingMargin(),
                                "%s is inside the band's floor or ceiling margin",
                                where);
                        expect(
                                helper,
                                box.minY() >= zone.low() && box.maxY() <= zone.high(),
                                "%s leaves its zone %d..%d",
                                where,
                                zone.low(),
                                zone.high());
                    }
                }
            }
        }
        helper.succeed();
    }

    /**
     * A real chunk of the campaign world draws each structure of both layers, in the band of its layer: the blocks of
     * {@code LayerStructuresTest.unmet} stand in the site, judged by the band's own zones.
     */
    @GameTest(environment = CampaignEnvironments.B, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void eachStructureStandsInItsBandOfTheCampaignWorld(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos conduit = conduit(helper);
        Map<StructureSite, Band> sites = new HashMap<>();
        for (int number = 1; number <= CampaignBands.LAYERS.size(); number++) {
            Band band = CampaignBands.layer(number);
            for (StructureKind kind : StructureKind.inLayer(number)) {
                StructureSite site =
                        StructureSite.in(level.getSeed(), kind, band.minY(), band.height(), CELL, CELL, conduit);
                sites.put(site, band);
                for (ChunkPos chunk : LayerStructuresTest.chunksOf(site)) {
                    FarChunks.force(helper, level, chunk.x(), chunk.z());
                }
            }
        }
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            List<String> failing = new ArrayList<>();
            sites.forEach((site, band) -> {
                // The chunk states are read first and without loading: reading a block loads an unloaded chunk.
                String chunks = LayerStructuresTest.chunkStates(level, site);
                if (!LayerStructuresTest.loaded(level, site)) {
                    failing.add(String.format(
                            "%s at %s: chunks not loaded yet: %s",
                            site.kind(), site.origin().toShortString(), chunks));
                    return;
                }
                List<String> unmet = LayerStructuresTest.unmet(
                        level, band.minY(), band.height(), site, LayerStructuresTest.census(level, site));
                if (!unmet.isEmpty()) {
                    failing.add(String.format(
                            "%s at %s: unmet %s; chunks %s",
                            site.kind(), site.origin().toShortString(), unmet, chunks));
                }
            });
            deadline.await(
                    helper,
                    level,
                    failing.isEmpty(),
                    () -> String.format("structures did not settle in %d s: %s", FarChunks.WAIT_SECONDS, failing));
            if (failing.isEmpty()) {
                helper.succeed();
            }
        });
    }

    /**
     * The wreck site nearest the Conduit in layer 2 is PROSPECTOR-0002's: an unowned Prospector at hull 0 stands in its bay, with one lamp
     * burning, and an ordinary wreck site holds an unnamed wreck and no lamp.
     */
    @GameTest(environment = CampaignEnvironments.B, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theProspectorWreckLiesAtTheWreckSiteNearestTheConduit(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos conduit = conduit(helper);
        Band band = CampaignBands.LAYER_2;
        StructureSite famous = LayerStructures.nearest(
                level.getSeed(), StructureKind.WRECK, band.minY(), band.height(), conduit, conduit);
        StructureSite ordinary = StructureSite.in(
                level.getSeed(), StructureKind.WRECK, band.minY(), band.height(), WRECK_CELL, WRECK_CELL, conduit);
        expect(helper, !famous.equals(ordinary), "cell %d is the Prospector's own site", WRECK_CELL);
        expect(
                helper,
                famous.origin().getY()
                        >= TestLayers.zoneSpan(band, StructureKind.WRECK.zone()).low(),
                "the Prospector's site at %s is outside Prospector's Run",
                famous.origin().toShortString());
        for (StructureSite site : List.of(famous, ordinary)) {
            for (ChunkPos chunk : LayerStructuresTest.chunksOf(site)) {
                FarChunks.force(helper, level, chunk.x(), chunk.z());
            }
        }
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            if (!LayerStructuresTest.loaded(level, famous) || !LayerStructuresTest.loaded(level, ordinary)) {
                deadline.await(helper, level, false, () -> "the chunks of the wrecks did not load");
                return;
            }
            List<String> unmet = new ArrayList<>();
            wreckUnmet(level, famous, true, unmet);
            wreckUnmet(level, ordinary, false, unmet);
            deadline.await(
                    helper,
                    level,
                    unmet.isEmpty(),
                    () -> String.format("the wrecks did not settle in %d s: %s", FarChunks.WAIT_SECONDS, unmet));
            if (unmet.isEmpty()) {
                helper.succeed();
            }
        });
    }

    private static void wreckUnmet(ServerLevel level, StructureSite site, boolean famous, List<String> unmet) {
        // entity-query: a test reads the pods of a bay it generated, in a chunk it forced full
        List<PodEntity> pods = level.getEntitiesOfClass(PodEntity.class, new AABB(site.origin()).inflate(3));
        String where = (famous ? "PROSPECTOR-0002's" : "an ordinary") + " bay at "
                + site.origin().toShortString();
        if (pods.size() != 1) {
            unmet.add(where + " holds " + pods.size() + " pods");
            return;
        }
        PodEntity pod = pods.getFirst();
        if (pod.getType() != PodRegistry.PROSPECTOR || !Wrecks.isWreck(pod) || pod.hull() != 0f) {
            unmet.add(where + " holds " + pod.getType() + " with hull " + pod.hull());
        }
        if (!pod.position().equals(Vec3.atBottomCenterOf(site.origin()))) {
            unmet.add(where + " has the pod at " + pod.position());
        }
        if (PodComponents.isFamousProspector(pod) != famous) {
            unmet.add(where + (famous ? " is not the famous Prospector" : " holds the famous Prospector"));
        }
        int lanterns = 0;
        int phonographs = 0;
        BoundingBox box = site.bounds();
        for (BlockPos pos :
                BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
            BlockState state = level.getBlockState(pos);
            if (state.is(LayerBlocks.WRECK_LAMP) && state.getValue(TextureProperties.ACTIVE)) {
                lanterns++;
            }
            if (state.is(PhonographRegistry.WRECK_PHONOGRAPH)) {
                phonographs++;
            }
        }
        if (lanterns != (famous ? 1 : 0)) {
            unmet.add(where + " has " + lanterns + " lit lamps");
        }
        // The cabin phonograph (#861) is the story bay's alone.
        if (phonographs != (famous ? 1 : 0)) {
            unmet.add(where + " has " + phonographs + " cabin phonographs");
        }
    }

    /**
     * The Conduit's casing fills its column without a gap from the last layer's floor up to the top of the colony's stack, and none lies
     * in the unbuilt depth below: the casing is set when a chunk loads (ADR 0016), as it is in the layers today.
     */
    @GameTest(environment = CampaignEnvironments.B, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theConduitIsContinuousFromTheLastLayersFloorUpToTheColony(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ColonySite.Placed colony =
                Colony.placed(level.getServer()).orElseThrow(() -> failure(helper, "the colony was not built"));
        BlockPos centre = ColonyAnchor.CONDUIT.in(colony.anchors());
        int radius = ColonyTuning.DEFAULT.conduitRadius();
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(
                        level,
                        centre.getX() - radius,
                        centre.getZ() - radius,
                        centre.getX() + radius,
                        centre.getZ() + radius),
                () -> theConduitIsContinuous(helper, level, colony, centre, radius));
    }

    private static void theConduitIsContinuous(
            GameTestHelper helper, ServerLevel level, ColonySite.Placed colony, BlockPos centre, int radius) {
        int bottom = CampaignBands.layer(CampaignBands.lastLayer()).minY();
        int top = colony.groundY() + ColonyTuning.DEFAULT.conduitStack();
        List<String> gaps = new ArrayList<>();
        for (int x = centre.getX() - radius; x <= centre.getX() + radius; x++) {
            for (int z = centre.getZ() - radius; z <= centre.getZ() + radius; z++) {
                for (int y = bottom; y <= top; y++) {
                    if (!level.getBlockState(new BlockPos(x, y, z)).is(ColonyBlocks.CONDUIT)) {
                        gaps.add(x + " " + y + " " + z);
                    }
                }
                expect(
                        helper,
                        !level.getBlockState(new BlockPos(x, bottom - 1, z)).is(ColonyBlocks.CONDUIT),
                        "the casing goes below the last layer's floor at %d %d",
                        x,
                        z);
            }
        }
        expect(
                helper,
                gaps.isEmpty(),
                "the casing has %d gaps between %d and %d, the first at %s",
                gaps.size(),
                bottom,
                top,
                gaps.stream().limit(3).toList());
        helper.succeed();
    }

    /**
     * The height range of every placed feature of every biome of the campaign world lies inside the band the biome is
     * in, and a fill names the layer and zone of its own biome. A range anchored to the dimension's bottom or top
     * (rather than absolute) resolves against the whole world, so it is read that way. A zone biome's feature that
     * picks layer rows and checks the biome picks only rows of the zones that list it (#1401, where layer 1's cave
     * stalks picked rows 10 to 150 and Topsoil Claims is 128 to 191): the biome check comes after the floor scan and
     * the offset, so it drops every try at another zone's row, and those rows only thin the feature out.
     */
    @GameTest(environment = CampaignEnvironments.B, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void everyPlacedFeaturesHeightRangeIsInsideItsBand(GameTestHelper helper) throws IOException {
        Map<String, Band> bandOfBiome = new TreeMap<>();
        Map<String, int[]> zoneOfBiome = new TreeMap<>();
        JsonObject source = read(helper, DIMENSION)
                .getAsJsonObject()
                .getAsJsonObject("generator")
                .getAsJsonObject("biome_source");
        source.getAsJsonObject("surface")
                .getAsJsonArray("biomes")
                .forEach(entry ->
                        bandOfBiome.put(entry.getAsJsonObject().get("biome").getAsString(), CampaignBands.SURFACE));
        bandOfBiome.put(UNBUILT_BIOME, CampaignBands.UNBUILT);
        for (int number = 1; number <= CampaignBands.LAYERS.size(); number++) {
            Band band = CampaignBands.layer(number);
            for (int zone = 0; zone < Zones.count(number); zone++) {
                String id = zoneBiomeId(number, zone);
                bandOfBiome.put(id, band);
                zoneOfBiome.put(id, new int[] {number, zone});
            }
        }
        int checked = 0;
        Map<String, ZoneFeature> zoneFeatures = new TreeMap<>();
        for (Map.Entry<String, Band> biome : bandOfBiome.entrySet()) {
            JsonObject json = read(helper, resource("biome", biome.getKey())).getAsJsonObject();
            for (JsonElement step : json.getAsJsonArray("features")) {
                for (JsonElement featureId : step.getAsJsonArray()) {
                    String id = featureId.getAsString();
                    JsonObject placed =
                            read(helper, resource("placed_feature", id)).getAsJsonObject();
                    for (JsonElement modifier : placed.getAsJsonArray("placement")) {
                        checked += checkModifier(helper, id, biome.getValue(), modifier.getAsJsonObject());
                    }
                    int[] home = zoneOfBiome.get(biome.getKey());
                    if (home != null) {
                        Band band = biome.getValue();
                        zoneFeatures
                                .computeIfAbsent(id, key -> new ZoneFeature(placed, new ArrayList<>()))
                                .zones()
                                .add(TestLayers.zoneSpan(band, home[1]));
                    }
                    JsonObject feature = read(
                                    helper,
                                    resource("feature", placed.get("feature").getAsString()))
                            .getAsJsonObject();
                    if (feature.get("type").getAsString().equals("deepcharter:zone_fill")) {
                        expect(helper, feature.has("layer"), "%s names no layer", id);
                        int[] zone = Objects.requireNonNull(
                                home, () -> id + " fills " + biome.getKey() + ", which is no zone biome");
                        expect(
                                helper,
                                feature.get("layer").getAsInt() == zone[0]
                                        && feature.get("zone").getAsInt() == zone[1],
                                "%s is layer %s zone %s but stands in %s, layer %d zone %d",
                                id,
                                feature.get("layer"),
                                feature.get("zone"),
                                biome.getKey(),
                                zone[0],
                                zone[1]);
                        checked++;
                    }
                }
            }
        }
        int zoneRowsChecked = 0;
        for (Map.Entry<String, ZoneFeature> feature : zoneFeatures.entrySet()) {
            zoneRowsChecked += checkZoneRows(helper, feature.getKey(), feature.getValue());
        }
        expect(
                helper,
                zoneRowsChecked >= MIN_ZONE_ROWS_CHECKED,
                "%d zone features had layer rows to check against their zones, expected at least %d",
                zoneRowsChecked,
                MIN_ZONE_ROWS_CHECKED);
        expect(
                helper,
                checked >= MIN_RANGES_CHECKED,
                "%d placed features had a height range or a zone to check, expected at least %d",
                checked,
                MIN_RANGES_CHECKED);
        expect(
                helper,
                read(helper, resource("biome", UNBUILT_BIOME))
                        .getAsJsonObject()
                        .getAsJsonArray("features")
                        .asList()
                        .stream()
                        .flatMap(step -> step.getAsJsonArray().asList().stream())
                        .allMatch(feature -> feature.getAsString().equals(CRUST_PASS)),
                "unbuilt depth places a feature besides the grained crust pass (#216), which every column runs once");
        helper.succeed();
    }

    /**
     * A placed feature that zone biomes list, and the zones of those biomes.
     *
     * @param placed the placed feature's data
     * @param zones the rows of each zone whose biome lists it
     */
    private record ZoneFeature(JsonObject placed, List<Zones.Span> zones) {}

    /**
     * Checks that each layer rows step of a feature that checks the biome picks only rows of the zones whose biomes
     * list it; the number of steps checked.
     */
    private static int checkZoneRows(GameTestHelper helper, String id, ZoneFeature feature) {
        List<Zones.Span> zones = feature.zones();
        List<JsonObject> placement = feature.placed().getAsJsonArray("placement").asList().stream()
                .map(JsonElement::getAsJsonObject)
                .toList();
        if (placement.stream().noneMatch(modifier -> type(modifier).equals("minecraft:biome"))) {
            return 0;
        }
        int checked = 0;
        for (JsonObject modifier : placement) {
            if (!type(modifier).equals("deepcharter:layer_rows")) {
                continue;
            }
            int floor = CampaignBands.layer(modifier.get("layer").getAsInt()).minY();
            int low = floor + modifier.get("min").getAsInt();
            int high = floor + modifier.get("max").getAsInt();
            for (int y = low; y <= high; y++) {
                int row = y;
                expect(
                        helper,
                        zones.stream().anyMatch(span -> row >= span.low() && row <= span.high()),
                        "%s picks y %d..%d, but y %d is in no zone that lists it (%s)",
                        id,
                        low,
                        high,
                        row,
                        zones);
            }
            checked++;
        }
        return checked;
    }

    private static String type(JsonObject modifier) {
        return modifier.get("type").getAsString();
    }

    /** The number of ranges in the band that {@code modifier} gave, checked. */
    private static int checkModifier(GameTestHelper helper, String feature, Band band, JsonObject modifier) {
        String type = modifier.get("type").getAsString();
        int low;
        int high;
        switch (type) {
            case "minecraft:height_range" -> {
                JsonObject height = modifier.getAsJsonObject("height");
                low = anchor(helper, height.getAsJsonObject("min_inclusive"));
                high = anchor(helper, height.getAsJsonObject("max_inclusive"));
            }
            case "deepcharter:layer_rows" -> {
                int layer = modifier.get("layer").getAsInt();
                expect(
                        helper,
                        layer >= 1
                                && layer <= CampaignBands.LAYERS.size()
                                && CampaignBands.layer(layer).equals(band),
                        "%s places rows of layer %d in %s",
                        feature,
                        layer,
                        band.name());
                low = band.minY() + modifier.get("min").getAsInt();
                high = band.minY() + modifier.get("max").getAsInt();
            }
            default -> {
                expect(
                        helper,
                        NEUTRAL_MODIFIERS.contains(type),
                        "%s has a placement modifier %s that is not known",
                        feature,
                        type);
                return 0;
            }
        }
        expect(
                helper,
                low >= band.minY() && high <= band.maxY() && low <= high,
                "%s places %d..%d, outside %s %d..%d",
                feature,
                low,
                high,
                band.name(),
                band.minY(),
                band.maxY());
        return 1;
    }

    /** The Y of a vertical anchor in the campaign world, which spans the whole of the bands. */
    private static int anchor(GameTestHelper helper, JsonObject anchor) {
        if (anchor.has("absolute")) {
            return anchor.get("absolute").getAsInt();
        }
        if (anchor.has("above_bottom")) {
            return CampaignBands.UNBUILT.minY() + anchor.get("above_bottom").getAsInt();
        }
        if (anchor.has("below_top")) {
            return CampaignBands.SURFACE.topExclusive()
                    - 1
                    - anchor.get("below_top").getAsInt();
        }
        throw failure(helper, "a vertical anchor %s is none of absolute, above_bottom and below_top", anchor);
    }

    /**
     * The cave stalks of Topsoil Claims, layer 1's first zone, grow there, and under the surface only there and in the
     * Garden, layer 3's first zone (#972): the range of each biome's feature is its layer's own rows, so the zone's own
     * rows are where they stand (to a block, for the offset a stalk takes; a great stalk by the foot of each trunk).
     * Enough of them grow to be a feature of the zone, not a stray (#1401).
     */
    @GameTest(environment = CampaignEnvironments.B, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void caveStalksGrowInTheFirstZoneOfLayers1And3Only(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FarChunks.whenBlocksLoaded(helper, BlockSurvey.area(level, STALK_CHUNKS), () -> {
            Band layer = CampaignBands.LAYER_1;
            Zones.Span zone = TestLayers.zoneSpan(layer, 0);
            Zones.Span garden = TestLayers.zoneSpan(CampaignBands.LAYER_3, 0);
            TreeSet<Integer> rows = new TreeSet<>();
            Set<BlockPos> blocks = new HashSet<>();
            for (BlockPos stalk : BlockSurvey.find(level, STALK_CHUNKS, ours("fungal_stalk"))) {
                int y = stalk.getY();
                // The surface has stalks of its own (the surface band's features), and so has the Garden.
                if (y >= garden.low() - 1 && y <= garden.high() + 1) {
                    continue;
                }
                if (y < CampaignBands.SURFACE.minY()) {
                    rows.add(y);
                    blocks.add(stalk);
                }
            }
            long columns = blocks.stream()
                    .filter(stalk -> !blocks.contains(stalk.below()))
                    .count();
            Set<BlockPos> great = BlockSurvey.find(level, STALK_CHUNKS, ours("great_stalk")).stream()
                    .filter(block -> block.getY() >= layer.minY() && block.getY() <= layer.maxY())
                    .collect(Collectors.toSet());
            // A great stalk stands where a cave stalk's try found a floor: each trunk block with no trunk under it.
            TreeSet<Integer> greatRows = great.stream()
                    .filter(block -> !great.contains(block.below()))
                    .map(BlockPos::getY)
                    .collect(Collectors.toCollection(TreeSet::new));
            int chunks = (2 * STALK_CHUNKS + 1) * (2 * STALK_CHUNKS + 1);
            LOGGER.info(
                    "[cave-stalks] {} stalk columns, {} blocks and {} great stalk blocks in {} chunks of layer 1, at y {}..{}",
                    columns,
                    blocks.size(),
                    great.size(),
                    chunks,
                    rows.isEmpty() ? "-" : rows.first(),
                    rows.isEmpty() ? "-" : rows.last());
            expect(
                    helper,
                    columns >= MIN_CAVE_STALK_COLUMNS,
                    "%d cave stalk columns grew in %d chunks of layer 1, expected at least %d",
                    columns,
                    chunks,
                    MIN_CAVE_STALK_COLUMNS);
            expect(
                    helper,
                    greatRows.isEmpty() || (greatRows.first() >= zone.low() - 1 && greatRows.last() <= zone.high() + 1),
                    "great stalks in layer 1 stand at %s..%s, outside Topsoil Claims %d..%d",
                    greatRows.isEmpty() ? "-" : greatRows.first(),
                    greatRows.isEmpty() ? "-" : greatRows.last(),
                    zone.low(),
                    zone.high());
            expect(
                    helper,
                    rows.first() >= zone.low() - 1 && rows.last() <= zone.high() + 1,
                    "cave stalks stand at %d..%d, outside Topsoil Claims %d..%d",
                    rows.first(),
                    rows.last(),
                    zone.low(),
                    zone.high());
            helper.succeed();
        });
    }

    private static Block ours(String path) {
        return BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("deepcharter", path));
    }

    /**
     * The lampless figure's natural spawn is part of the biome data of the zones of layers 1 and 2 (the rail-line spawns are the creature
     * feature's own), so it follows the bands: every zone biome of those layers carries it, and the surface, layer 3 (whose creatures are
     * its own, CREATURES section 5) and the unbuilt depth do not.
     */
    @GameTest(environment = CampaignEnvironments.B, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theLamplessFigureSpawnsInTheZonesOfLayers1And2AndNowhereElse(GameTestHelper helper) throws IOException {
        for (int number = 1; number <= CampaignBands.LAYERS.size(); number++) {
            for (int zone = 0; zone < Zones.count(number); zone++) {
                String id = zoneBiomeId(number, zone);
                boolean figure = number <= FIGURE_LAYERS;
                expect(
                        helper,
                        spawnsFigure(helper, id) == figure,
                        "%s %s the lampless figure",
                        id,
                        figure ? "lacks" : "spawns");
            }
        }
        expect(helper, !spawnsFigure(helper, UNBUILT_BIOME), "unbuilt depth spawns the figure");
        expect(helper, !spawnsFigure(helper, "deepcharter:regolith_plains"), "the surface spawns the figure");
        helper.succeed();
    }

    /** The id of the zone biome of {@code zone} in layer {@code number}, found from the zone's own rows. */
    private static String zoneBiomeId(int number, int zone) {
        Band band = CampaignBands.layer(number);
        return Zones.of(
                        number,
                        band.minY(),
                        band.height(),
                        TestLayers.zoneSpan(band, zone).low())
                .orElseThrow()
                .id()
                .toString();
    }

    private static boolean spawnsFigure(GameTestHelper helper, String biome) throws IOException {
        JsonObject attributes =
                read(helper, resource("biome", biome)).getAsJsonObject().getAsJsonObject("attributes");
        JsonObject spawns = attributes.getAsJsonObject("minecraft:gameplay/natural_mob_spawns");
        if (spawns == null) {
            return false;
        }
        JsonObject byCategory = spawns.getAsJsonObject("argument").getAsJsonObject("spawns_by_category");
        for (var category : byCategory.entrySet()) {
            for (JsonElement entry : category.getValue().getAsJsonArray()) {
                if (entry.getAsJsonObject().get("type").getAsString().equals(FIGURE)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static BlockPos conduit(GameTestHelper helper) {
        return Colony.anchor(helper.getLevel().getServer(), ColonyAnchor.CONDUIT)
                .orElseThrow(() -> failure(helper, "the colony was not built"));
    }

    /** The resource path of the data file of {@code id} under {@code worldgen/<folder>}. */
    private static String resource(String folder, String id) {
        return "/data/" + id.replace(':', '/').replaceFirst("/", "/worldgen/" + folder + "/") + ".json";
    }

    private static JsonElement read(GameTestHelper helper, String resource) throws IOException {
        var stream = CampaignContentTest.class.getResourceAsStream(resource);
        if (stream == null) {
            throw failure(helper, "missing resource %s", resource);
        }
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader);
        }
    }
}
