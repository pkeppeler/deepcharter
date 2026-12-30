package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.gen.SpansRule;
import io.github.pkeppeler.deepcharter.layer.gen.StrataPrefill;
import io.github.pkeppeler.deepcharter.layer.gen.StrataRule;
import io.github.pkeppeler.deepcharter.surface.SurfaceWrites;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestLevels;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;

/**
 * The campaign's noise fill writes the strata rock of layers 1 and 3 to 6 in advance ({@link StrataPrefill}, #1472,
 * #2162), and the world must not show it. {@code campaign_full} is the shipped generator, which prefills; {@code
 * campaign_sample} has settings of its own (air under the last layer), so it never does. A chunk of each at the same
 * position must hold the same block at every row from layer 6's floor to 32 rows into the surface, where a guess left
 * in place or written outside its band would show, and most of layer 1's material writes must find their block already
 * there (SurfaceWrites skips those). The surface pass leaves out the layers whose strata stay put (#2775), so the full
 * world's pass writes far less than the sample's. Run red: a prefill that also writes the 16 rows under the band fails
 * the comparison, and so does leaving out layer 1, whose contacts move; a prefill that never runs fails the count.
 */
public class StrataPrefillTest {
    private static final String FULL = "campaign_full";
    private static final String SAMPLE = "campaign_sample";
    private static final List<ChunkPos> CHUNKS =
            List.of(new ChunkPos(1_000_300, 1_000_300), new ChunkPos(-1_000_311, 1_000_297));

    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD, maxTicks = 2400)
    public void thePrefilledStrataLeaveTheWorldAsTheFillWithoutThem(GameTestHelper helper) {
        ServerLevel full = level(helper, FULL);
        ServerLevel sample = level(helper, SAMPLE);
        expect(helper, StrataPrefill.of(settings(full)) != null, "the shipped campaign generator does not prefill");
        expect(helper, StrataPrefill.of(settings(sample)) == null, "campaign_sample prefills, so it is no control");
        int top = CampaignBands.SURFACE.minY() + 32;
        int bottom = CampaignBands.LAYER_6.minY();
        for (ChunkPos pos : CHUNKS) {
            // sync-load: the case counts the writes of one chunk's generation (SurfaceWrites.watch), which must
            // run on this thread inside the watch; the test has the sync-chunk-load batch to itself
            LevelChunk control;
            long writtenWithout;
            SurfaceWrites.watch(pos);
            try {
                // sync-load: generated inside a watch, as the prefilled chunk below
                control = sample.getChunk(pos.x(), pos.z());
                writtenWithout = SurfaceWrites.watchedWrites();
            } finally {
                SurfaceWrites.watch(null);
            }
            LevelChunk prefilled;
            SurfaceWrites.watch(pos);
            try {
                // sync-load: this load is the generation the watch counts, so it runs here, in the
                // sync-chunk-load batch
                prefilled = full.getChunk(pos.x(), pos.z());
                // Layer 1 holds about 49,000 blocks a chunk, most of them rock the guess gets right.
                long skipped = SurfaceWrites.watchedSkips();
                expect(
                        helper,
                        skipped > 20_000,
                        "only %s of layer 1's writes in %s found their block there",
                        skipped,
                        pos);
                // Layers 1 and 3 to 6 are most of the sample's writes, and only layer 1 is left of them.
                long written = SurfaceWrites.watchedWrites();
                expect(
                        helper,
                        written * 2 < writtenWithout,
                        "the pass over %s wrote %s blocks, against %s without a prefill",
                        pos,
                        written,
                        writtenWithout);
            } finally {
                SurfaceWrites.watch(null);
            }
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = bottom; y < top; y++) {
                        at.set(pos.getBlockX(x), y, pos.getBlockZ(z));
                        expect(
                                helper,
                                prefilled.getBlockState(at) == control.getBlockState(at),
                                "%s: %s with the prefill, %s without",
                                at.immutable(),
                                prefilled.getBlockState(at),
                                control.getBlockState(at));
                    }
                }
            }
        }
        helper.succeed();
    }

    /**
     * What the prefill takes out of the surface pass is what the fill has laid already: each span taken out holds
     * strata that lay the fill's block in every column, whatever the noise and the surface depth there. Layer 1's
     * contacts move with both, so its span stays.
     */
    @GameTest
    public void thePassLeavesOutOnlyStrataThatStayPut(GameTestHelper helper) {
        Holder<NoiseGeneratorSettings> settings = settings(level(helper, FULL));
        StrataPrefill prefill = Objects.requireNonNull(StrataPrefill.of(settings));
        MaterialRule whole = settings.value().materialRule().value();
        List<SpansRule.Span> all = spans(helper, whole);
        List<SpansRule.Span> left = spans(helper, prefill.leftOf(whole));
        expect(helper, left.size() == all.size(), "%s spans are left of %s", left.size(), all.size());
        MaterialRule other = new SpansRule(all);
        expect(helper, prefill.leftOf(other) == other, "a rule that is not the settings' own must pass whole");
        Set<CampaignBands.Band> leftOut = new LinkedHashSet<>();
        for (int i = 0; i < all.size(); i++) {
            SpansRule.Span span = all.get(i);
            if (left.get(i).equals(span)) {
                continue;
            }
            expect(
                    helper,
                    left.get(i).equals(new SpansRule.Span(span.minY(), Optional.empty())),
                    "the span down to %s became %s",
                    span.minY(),
                    left.get(i));
            int over = all.get(i - 1).minY();
            CampaignBands.LAYERS.stream()
                    .filter(band -> band.minY() <= span.minY() && over - 1 <= band.maxY())
                    .forEach(leftOut::add);
            expectLaidByTheFill(helper, prefill, strata(helper, span), span.minY(), over);
        }
        List<CampaignBands.Band> expected =
                List.of(CampaignBands.LAYER_3, CampaignBands.LAYER_4, CampaignBands.LAYER_5, CampaignBands.LAYER_6);
        expect(helper, List.copyOf(leftOut).equals(expected), "the pass leaves out the strata of %s", leftOut);
        helper.succeed();
    }

    private static void expectLaidByTheFill(
            GameTestHelper helper, StrataPrefill prefill, StrataRule strata, int from, int over) {
        // A column where the noise and the surface depth would each move a contact that can move.
        RuleEvaluator moved = strata.evaluator(() -> 1.0, () -> 5);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = from; y < over; y++) {
                    BlockState laid = moved.tryApply(x, y, z);
                    BlockState filled = prefill.at(x, y, z);
                    expect(
                            helper,
                            laid == filled,
                            "the pass would lay %s at %s %s %s, over the fill's %s",
                            laid,
                            x,
                            y,
                            z,
                            filled);
                }
            }
        }
    }

    private static List<SpansRule.Span> spans(GameTestHelper helper, MaterialRule rule) {
        if (rule instanceof SpansRule spans) {
            return spans.spans();
        }
        throw failure(helper, "the campaign's material rule is %s, not spans of rows", rule);
    }

    private static StrataRule strata(GameTestHelper helper, SpansRule.Span span) {
        MaterialRule rule = span.thenRun().orElse(null);
        if (rule instanceof MaterialRule.HolderHolder holder) {
            rule = holder.holder().value();
        }
        if (rule instanceof StrataRule strata) {
            return strata;
        }
        throw failure(helper, "the pass leaves out %s, which is no strata", span);
    }

    private static Holder<NoiseGeneratorSettings> settings(ServerLevel level) {
        return ((NoiseBasedChunkGenerator) level.getChunkSource().getGenerator()).generatorSettings();
    }

    private static ServerLevel level(GameTestHelper helper, String path) {
        return TestLevels.deepcharter(helper.getLevel().getServer(), path);
    }
}
