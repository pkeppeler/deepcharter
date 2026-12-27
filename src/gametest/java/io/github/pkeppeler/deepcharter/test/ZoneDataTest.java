package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.BandBiomeSource;
import io.github.pkeppeler.deepcharter.ore.ZoneFillFeature;
import io.github.pkeppeler.deepcharter.surface.GiantFungusFeature;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.locale.Language;
import net.minecraft.resources.RegistryOps;

/**
 * Data that names a zone is checked against its layer's own count when it loads (#2162): layers 1 to 3 have three
 * zones and layer 4 has four, so zone 3 is the Basin in layer 4 and a mistake in any other layer. A giant fungus, a
 * zone fill and a transmission's zone trigger refuse a zone their layer lacks, and the band biome source refuses a
 * layer with a biome too many or too few. Run red: before the one check each of them took any zone under the most a
 * layer has, and the fungus threw mid-generation instead.
 */
public class ZoneDataTest {
    /** The explored map draws a zone's name from its biome's lang key: with none it draws the key. */
    @GameTest
    public void everyZoneOfEveryBuiltLayerHasAName(GameTestHelper helper) {
        List<String> unnamed = new ArrayList<>();
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            CampaignBands.Band band = CampaignBands.LAYERS.get(layer - 1);
            int count = Zones.count(layer);
            for (int index = 0; index < count; index++) {
                int y = Zones.span(count, band.minY(), band.height(), index).low();
                String key = Zones.of(layer, band.minY(), band.height(), y)
                        .orElseThrow()
                        .id()
                        .toLanguageKey("biome");
                if (!Language.getInstance().has(key)) {
                    unnamed.add(key);
                }
            }
        }
        expect(helper, unnamed.isEmpty(), "zones with no name: %s", unnamed);
        helper.succeed();
    }

    @GameTest
    public void dataNamingAZoneIsCheckedAgainstItsLayersCount(GameTestHelper helper) throws IOException {
        JsonObject fungus = read("/data/deepcharter/worldgen/feature/giant_fungus_spore_fields.json");
        fungus.remove("type");
        expect(
                helper,
                GiantFungusFeature.CODEC.codec().parse(JsonOps.INSTANCE, fungus).isSuccess(),
                "the shipped fungus of the Spore Fields does not load");
        fungus.addProperty("zone", 3);
        expect(
                helper,
                GiantFungusFeature.CODEC.codec().parse(JsonOps.INSTANCE, fungus).isError(),
                "a fungus in layer 3's zone 3 loads, and layer 3 has three zones");
        fungus.addProperty("layer", 4);
        expect(
                helper,
                GiantFungusFeature.CODEC.codec().parse(JsonOps.INSTANCE, fungus).isSuccess(),
                "a fungus in layer 4's zone 3, the Basin, does not load");

        JsonObject fill = new JsonObject();
        fill.addProperty("layer", 2);
        fill.addProperty("zone", 3);
        fill.add("ores", new JsonArray());
        fill.add("hazards", new JsonArray());
        expect(
                helper,
                ZoneFillFeature.CODEC.codec().parse(JsonOps.INSTANCE, fill).isError(),
                "a fill of layer 2's zone 3 loads");
        fill.addProperty("layer", 9);
        fill.addProperty("zone", 0);
        expect(
                helper,
                ZoneFillFeature.CODEC.codec().parse(JsonOps.INSTANCE, fill).isError(),
                "a fill of layer 9, which has no zones named, loads");

        boolean refused = false;
        try {
            new Transmission.Trigger.Zone(2, 3, false);
        } catch (IllegalArgumentException expected) {
            refused = true;
        }
        expect(helper, refused, "a transmission triggers on layer 2's zone 3, which never exists");
        new Transmission.Trigger.Zone(4, 3, false);

        RegistryOps<com.google.gson.JsonElement> ops =
                RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess());
        JsonObject source = read("/data/minecraft/dimension/overworld.json")
                .getAsJsonObject("generator")
                .getAsJsonObject("biome_source");
        expect(
                helper,
                BandBiomeSource.CODEC.codec().parse(ops, source).isSuccess(),
                "the shipped campaign's biome source does not load");
        JsonArray layers = source.getAsJsonArray("layers");
        JsonArray fourth = layers.get(3).getAsJsonObject().getAsJsonArray("biomes");
        fourth.remove(fourth.size() - 1);
        expect(
                helper,
                BandBiomeSource.CODEC.codec().parse(ops, source).isError(),
                "a campaign whose layer 4 has three biomes, one short of its zones, loads");
        helper.succeed();
    }

    private static JsonObject read(String resource) throws IOException {
        try (InputStream in = ZoneDataTest.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException(resource + " is not on the classpath");
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
    }
}
