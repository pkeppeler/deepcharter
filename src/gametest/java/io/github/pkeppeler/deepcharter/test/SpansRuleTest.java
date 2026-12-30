package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.gen.SpansRule;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.material.MaterialSystem;
import net.minecraft.world.level.levelgen.material.condition.MaterialCondition;
import net.minecraft.world.level.levelgen.material.rule.BlockRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;

/**
 * The spans rule (#1406, ADR 0239): its order, and the row the surface pass ends at. That the campaign's bands lie
 * where the band table says is {@link CampaignTerrainTest}'s.
 */
public class SpansRuleTest {
    private static final int WORLD_FLOOR = CampaignBands.UNBUILT.minY();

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
     * goes: a column's walk that ends early would answer that from the row it ends at, and one that leaves out the idle
     * rows ({@link SpansRule#idleRows}) from the first of those under the block.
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
        Set<String> referenced = new TreeSet<>();
        expect(
                helper,
                !readsCeiling(helper, registries, json, referenced),
                "the campaign's rule, or one it references (%s), reads the ground's lower side, which the early end"
                        + " and the idle rows change",
                referenced);
        // The campaign references its strata rules, so a scan that follows no reference is broken.
        expect(
                helper,
                referenced.contains("deepcharter:claim_strata"),
                "the scan followed only %s from the campaign's rule",
                referenced);
        helper.succeed();
    }

    /**
     * Whether {@code json}, an encoded rule or condition, holds a {@code ceiling} stone depth. The codec writes a
     * referenced rule or condition as its id, so each id is looked up in both registries and scanned too, once.
     */
    private static boolean readsCeiling(
            GameTestHelper helper, RegistryAccess registries, JsonElement json, Set<String> referenced) {
        if (json.isJsonObject()) {
            return json.getAsJsonObject().asMap().values().stream()
                    .anyMatch(value -> readsCeiling(helper, registries, value, referenced));
        }
        if (json.isJsonArray()) {
            return json.getAsJsonArray().asList().stream()
                    .anyMatch(value -> readsCeiling(helper, registries, value, referenced));
        }
        if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
            return false;
        }
        String text = json.getAsString();
        return text.equals("ceiling")
                || referenceReadsCeiling(
                        helper, registries, text, Registries.MATERIAL_RULE, MaterialRule.DIRECT_CODEC, referenced)
                || referenceReadsCeiling(
                        helper,
                        registries,
                        text,
                        Registries.MATERIAL_CONDITION,
                        MaterialCondition.DIRECT_CODEC,
                        referenced);
    }

    private static <T> boolean referenceReadsCeiling(
            GameTestHelper helper,
            RegistryAccess registries,
            String text,
            ResourceKey<Registry<T>> registry,
            Codec<T> codec,
            Set<String> referenced) {
        Identifier id = Identifier.tryParse(text);
        Optional<T> found = id == null
                ? Optional.empty()
                : registries.lookupOrThrow(registry).getOptional(id);
        return found.isPresent()
                && referenced.add(text)
                && readsCeiling(
                        helper,
                        registries,
                        codec.encodeStart(RegistryOps.create(JsonOps.INSTANCE, registries), found.get())
                                .getOrThrow(message -> failure(helper, "could not encode %s: %s", text, message)),
                        referenced);
    }

    /**
     * Each span lays its own rows down to its floor: asked top down as the pass asks, again from the top, and each row
     * alone, as the first row of a chunk, which no earlier row's span can answer.
     */
    @GameTest
    public void eachSpanLaysItsRowsDownToItsFloor(GameTestHelper helper) {
        BlockState upper = LayerBlocks.HARDPAN.defaultBlockState();
        BlockState lower = LayerBlocks.BREACH_CRUST.defaultBlockState();
        SpansRule spans = new SpansRule(List.of(
                new SpansRule.Span(10, Optional.of(new BlockRule(upper))),
                new SpansRule.Span(5, Optional.empty()),
                new SpansRule.Span(0, Optional.of(new BlockRule(lower)))));
        RuleEvaluator pass = compile(spans);
        for (int column = 0; column < 2; column++) {
            for (int y : new int[] {11, 10, 9, 5, 4, 0, -1}) {
                BlockState expected = y >= 10 ? upper : y >= 0 && y < 5 ? lower : null;
                BlockState walked = pass.tryApply(column, y, 0);
                BlockState alone = compile(spans).tryApply(column, y, 0);
                expect(
                        helper,
                        walked == expected && alone == expected,
                        "row %s of column %s holds %s in the walk and %s alone, not %s",
                        y,
                        column,
                        walked,
                        alone,
                        expected);
            }
        }
        helper.succeed();
    }

    /**
     * The pass leaves out the rows of a span without a rule, but only where every rule under them reads a block's
     * position alone: a stone depth is counted on the way down, over the rows left out too.
     */
    @GameTest
    public void thePassLeavesOutOnlyRowsNothingUnderThemCounts(GameTestHelper helper) {
        MaterialRule crust = new BlockRule(LayerBlocks.BREACH_CRUST.defaultBlockState());
        MaterialRule counting = new SequenceRule(List.of(crust));
        List<SpansRule.Span> spans = List.of(
                new SpansRule.Span(40, Optional.of(counting)),
                new SpansRule.Span(30, Optional.empty()),
                new SpansRule.Span(20, Optional.of(counting)),
                new SpansRule.Span(10, Optional.empty()),
                new SpansRule.Span(0, Optional.of(crust)));
        SpansRule.IdleRows idle = Objects.requireNonNull(SpansRule.idleRows(new SpansRule(spans), -5, 49));
        for (int y = -5; y < 50; y++) {
            boolean expected = y >= 10 && y < 20;
            expect(helper, idle.contains(y) == expected, "row %s left out: %s", y, !expected);
        }
        // Floors far outside the world, as a data pack may write them.
        SpansRule wide = new SpansRule(List.of(
                new SpansRule.Span(Integer.MAX_VALUE, Optional.of(crust)),
                new SpansRule.Span(12, Optional.empty()),
                new SpansRule.Span(10, Optional.of(crust)),
                new SpansRule.Span(Integer.MIN_VALUE, Optional.empty())));
        SpansRule.IdleRows cut = Objects.requireNonNull(SpansRule.idleRows(wide, -5, 49));
        for (int y = -5; y < 50; y++) {
            boolean expected = y < 10 || y >= 12;
            expect(helper, cut.contains(y) == expected, "row %s of the wide spans left out: %s", y, !expected);
        }
        expect(helper, SpansRule.idleRows(crust, -5, 49) == null, "a rule without spans leaves no row out");
        helper.succeed();
    }

    /** A spans rule over block rules, which read nothing of the context. */
    @SuppressWarnings("NullAway")
    private static RuleEvaluator compile(SpansRule rule) {
        return rule.compile(null);
    }

    /** Without its mixin the pass walks every row again: the same world, only slower, so nothing else fails. */
    @GameTest
    public void thePassKeepsToTheRulesRows(GameTestHelper helper) {
        for (String handler : List.of("deepcharter$stopAtTheRulesFloor", "deepcharter$passOverIdleRows")) {
            expect(
                    helper,
                    Arrays.stream(MaterialSystem.class.getDeclaredMethods())
                            .anyMatch(method -> method.getName().endsWith(handler)),
                    "MaterialSystemMixin's %s is not applied to MaterialSystem",
                    handler);
        }
        helper.succeed();
    }
}
