package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;
import org.jspecify.annotations.Nullable;

/**
 * A stack of rows, each span with the rule that lays it (#1406): the campaign's bands and their crusts. A span reaches
 * from its {@code min_y} up to the span over it, the first one to the top of the world. A span with no rule keeps the
 * fill's blocks, and so does every row under the last span.
 *
 * <p>It does what a tree of vanilla {@code y_above} conditions does, but it finds a row's span once per span and
 * column, where the tree tests up to six conditions on every block of a world 2352 rows tall. Under the last span
 * there is nothing to lay, so {@code MaterialSystemMixin} ends the surface pass at {@link #floorOf}. Why: ADR 0239.
 *
 * @param spans the spans, top first
 */
public record SpansRule(List<Span> spans) implements MaterialRule {
    /** The rows from {@code minY} up to the span above, and what lays them; empty for rows the fill has right. */
    public record Span(int minY, Optional<MaterialRule> thenRun) {
        static final Codec<Span> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.INT.fieldOf("min_y").forGetter(Span::minY),
                        MaterialRule.CODEC.optionalFieldOf("then_run").forGetter(Span::thenRun))
                .apply(instance, Span::new));
    }

    public static final MapCodec<SpansRule> CODEC = Span.CODEC
            .listOf(1, Integer.MAX_VALUE)
            .fieldOf("spans")
            .xmap(SpansRule::new, SpansRule::spans)
            .validate(rule -> rule.runsTopFirst()
                    ? DataResult.success(rule)
                    : DataResult.error(() -> "a spans rule's spans must run top first, got " + rule.spans));

    public SpansRule {
        spans = List.copyOf(spans);
    }

    private boolean runsTopFirst() {
        for (int i = 1; i < spans.size(); i++) {
            if (spans.get(i).minY() >= spans.get(i - 1).minY()) {
                return false;
            }
        }
        return true;
    }

    public static void register() {
        Registry.register(
                BuiltInRegistries.MATERIAL_RULE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "spans"),
                CODEC);
    }

    /**
     * The lowest row {@code rule} can lay a block in, or {@code worldFloor} where that is higher or not known. Only a
     * settings' own top rule is asked: one that wraps a spans rule takes the whole world.
     */
    public static int floorOf(MaterialRule rule, int worldFloor) {
        return switch (rule) {
            case SpansRule spans -> Math.max(worldFloor, spans.spans().getLast().minY());
            case MaterialRule.HolderHolder holder -> floorOf(holder.holder().value(), worldFloor);
            default -> worldFloor;
        };
    }

    @Override
    public MapCodec<SpansRule> codec() {
        return CODEC;
    }

    @Override
    public RuleEvaluator compile(MaterialRuleContext context) {
        int[] floors = new int[spans.size()];
        @Nullable RuleEvaluator[] rules = new RuleEvaluator[spans.size()];
        for (int i = 0; i < floors.length; i++) {
            floors[i] = spans.get(i).minY();
            rules[i] = spans.get(i).thenRun().map(rule -> rule.compile(context)).orElse(null);
        }
        return new Evaluator(floors, rules);
    }

    /** The rule in one chunk: the span of the row last asked about, which the pass leaves only downwards. */
    private static final class Evaluator implements RuleEvaluator {
        private final int[] floors;
        private final @Nullable RuleEvaluator[] rules;
        private @Nullable RuleEvaluator current;
        /** The rows {@link #current} lays: from {@code low} to under {@code high}, none before the first question. */
        private long low = Long.MAX_VALUE;

        private long high = Long.MIN_VALUE;

        Evaluator(int[] floors, @Nullable RuleEvaluator[] rules) {
            this.floors = floors;
            this.rules = rules;
        }

        @Override
        public @Nullable BlockState tryApply(int x, int y, int z) {
            if (y < low || y >= high) {
                find(y);
            }
            RuleEvaluator rule = current;
            return rule == null ? null : rule.tryApply(x, y, z);
        }

        private void find(int y) {
            int span = 0;
            while (span < floors.length && y < floors[span]) {
                span++;
            }
            high = span == 0 ? Long.MAX_VALUE : floors[span - 1];
            low = span == floors.length ? Long.MIN_VALUE : floors[span];
            current = span == floors.length ? null : rules[span];
        }
    }
}
