package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.gen.SpansRule;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.material.rule.BlockRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;

/**
 * The spans rule (#1406, ADR 0239): its order, and the row the surface pass ends at. That it lays what the same tree of
 * {@code y_above} conditions lays is {@link StrataPrefillTest}'s: {@code campaign_sample} keeps the conditions, and it
 * must hold the campaign's blocks.
 */
public class SpansRuleTest {
    private static final int WORLD_FLOOR = -2032;

    @GameTest
    public void spansRunTopFirst(GameTestHelper helper) {
        expect(helper, parse("-64", "-256").isSuccess(), "spans that run top first must parse");
        expect(helper, parse("-256", "-64").isError(), "spans that run bottom first must be refused");
        expect(helper, parse("-64", "-64").isError(), "two spans with one floor must be refused");
        helper.succeed();
    }

    private static DataResult<?> parse(String first, String second) {
        return SpansRule.CODEC
                .codec()
                .parse(
                        JsonOps.INSTANCE,
                        JsonParser.parseString(
                                "{\"spans\": [{\"min_y\": %s}, {\"min_y\": %s}]}".formatted(first, second)));
    }

    @GameTest
    public void onlyASettingsOwnSpansRuleEndsThePass(GameTestHelper helper) {
        MaterialRule crust = new BlockRule(LayerBlocks.BREACH_CRUST.defaultBlockState());
        SpansRule spans = new SpansRule(
                List.of(new SpansRule.Span(-64, Optional.of(crust)), new SpansRule.Span(-512, Optional.of(crust))));
        expect(helper, SpansRule.floorOf(spans, WORLD_FLOOR) == -512, "the pass must end at the last span's floor");
        expect(helper, SpansRule.floorOf(spans, -100) == -100, "the pass must never go under the world");
        expect(helper, SpansRule.floorOf(crust, WORLD_FLOOR) == WORLD_FLOOR, "another rule takes the whole world");
        expect(
                helper,
                SpansRule.floorOf(new SequenceRule(List.of(spans, crust)), WORLD_FLOOR) == WORLD_FLOOR,
                "a sequence with more than the spans takes the whole world");
        helper.succeed();
    }

    /**
     * The pass ends where the last layer does, and nothing in the campaign's rule reads how far down the solid ground
     * goes: a column's walk that ends early would answer that from the row it ends at.
     */
    @GameTest
    public void theCampaignsPassEndsAtItsLastLayerAndReadsNoCeiling(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        MaterialRule rule = registries
                .lookupOrThrow(Registries.NOISE_SETTINGS)
                .getValueOrThrow(ResourceKey.create(
                        Registries.NOISE_SETTINGS, Identifier.fromNamespaceAndPath("deepcharter", "campaign")))
                .materialRule()
                .value();
        int floor = CampaignBands.layer(CampaignBands.lastLayer()).minY();
        expect(
                helper,
                SpansRule.floorOf(rule, WORLD_FLOOR) == floor,
                "the campaign's surface pass ends at %s, not at its last layer's floor %s",
                SpansRule.floorOf(rule, WORLD_FLOOR),
                floor);
        JsonElement json = MaterialRule.DIRECT_CODEC
                .encodeStart(RegistryOps.create(JsonOps.INSTANCE, registries), rule)
                .getOrThrow(message -> failure(helper, "could not encode the campaign's rule: %s", message));
        expect(
                helper,
                !json.toString().contains("\"ceiling\""),
                "the campaign's rule reads the ground's lower side, which the early end changes: %s",
                json);
        helper.succeed();
    }
}
