package io.github.pkeppeler.deepcharter.layer.gen;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.material.rule.ConditionRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;
import org.jspecify.annotations.Nullable;

/**
 * What the campaign's noise fill writes in the rows of each layer whose material rule lays strata, instead of its
 * default block: layer 1's strata (#1472), and layer 3's and layer 4's rock under the beds of the layer above (#2162).
 * The guess is the strata's rock for a column with unmoved contacts, at each block's own position so a gradient's
 * dither is guessed as it will be laid (#1551).
 *
 * <p>Where the strata move (layer 1), the material rule writes a block over every solid block of the band, so the
 * fill's choice never reaches the world; a good guess only makes most of those writes a block over the same block,
 * which {@code SurfaceWrites} skips, and a row the guess gets wrong (near a moved contact) is written as before. Where
 * they stay put (layers 3 to 6), the guess is the rock itself, and {@link #leftOf} takes the band's strata out of the
 * surface pass (#2775). Why and the target: ADR 0108.
 */
public final class StrataPrefill {
    private static final ResourceKey<NoiseGeneratorSettings> CAMPAIGN = ResourceKey.create(
            Registries.NOISE_SETTINGS, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "campaign"));

    /** A generator's settings and their prefill, null when they have none. */
    private record Known(
            Holder<NoiseGeneratorSettings> settings,
            @Nullable StrataPrefill prefill) {}

    /** The most settings kept: a server has a few generators, so more means old registries; the table starts again. */
    private static final int MOST_SETTINGS = 16;

    /**
     * Every settings holder asked about, shared by the worker threads and replaced whole when one is added (as
     * {@code SurfaceWrites} keeps its pairs): each chunk's fill asks, and finding the strata walks the material rule.
     */
    private static volatile Known[] known = new Known[0];

    /** The lowest row any band that prefills covers. */
    private final int lowest;
    /**
     * For each row from {@link #lowest} up through the highest band that prefills, the strata rule of the band the row
     * is in, or null for a row of no such band (layer 2's): one array read a block, not a walk of the bands.
     */
    private final @Nullable StrataRule[] strataOf;
    /** The guess for each of those rows; null where the guess depends on the position, or where no band prefills. */
    private final @Nullable BlockState[] uniform;

    /** The settings' whole material rule. */
    private final MaterialRule whole;
    /** What is left of {@link #whole} for the surface pass to lay: {@link #withoutLaid}. */
    private final MaterialRule left;

    private StrataPrefill(
            int lowest, @Nullable StrataRule[] strataOf, @Nullable BlockState[] uniform, MaterialRule rule) {
        this.lowest = lowest;
        this.strataOf = strataOf;
        this.uniform = uniform;
        this.whole = rule;
        this.left = withoutLaid(rule);
    }

    /** The prefill of a generator's settings: the campaign's, when its material rule holds strata; null otherwise. */
    public static @Nullable StrataPrefill of(Holder<NoiseGeneratorSettings> settings) {
        for (Known entry : known) {
            if (entry.settings == settings) {
                return entry.prefill;
            }
        }
        StrataPrefill prefill = build(settings);
        remember(new Known(settings, prefill));
        return prefill;
    }

    private static synchronized void remember(Known entry) {
        Known[] was = known;
        Known[] now = was.length < MOST_SETTINGS ? Arrays.copyOf(was, was.length + 1) : new Known[1];
        now[now.length - 1] = entry;
        known = now;
    }

    private static @Nullable StrataPrefill build(Holder<NoiseGeneratorSettings> settings) {
        if (!settings.is(CAMPAIGN)) {
            return null;
        }
        List<CampaignBands.Band> bands = new ArrayList<>();
        List<StrataRule> rules = new ArrayList<>();
        for (CampaignBands.Band band : CampaignBands.LAYERS) {
            StrataRule strata = find(settings.value().materialRule().value(), band);
            if (strata != null) {
                bands.add(band);
                rules.add(strata);
            }
        }
        if (bands.isEmpty()) {
            return null;
        }
        int lowest = bands.stream().mapToInt(CampaignBands.Band::minY).min().orElseThrow();
        int highest = bands.stream().mapToInt(CampaignBands.Band::maxY).max().orElseThrow();
        @Nullable StrataRule[] strataOf = new StrataRule[highest - lowest + 1];
        @Nullable BlockState[] uniform = new BlockState[strataOf.length];
        for (int i = 0; i < bands.size(); i++) {
            CampaignBands.Band band = bands.get(i);
            for (int y = band.minY(); y <= band.maxY(); y++) {
                strataOf[y - lowest] = rules.get(i);
                uniform[y - lowest] = rules.get(i).uniformAt(y);
            }
        }
        return new StrataPrefill(
                lowest, strataOf, uniform, settings.value().materialRule().value());
    }

    /**
     * {@code rule} without the spans whose every block the fill has laid already (#2775): a span of strata that stays
     * put, in rows this prefill takes from that same strata. Strata that moves is guessed only, so its span stays.
     */
    private MaterialRule withoutLaid(MaterialRule rule) {
        if (!(SpansRule.unwrap(rule) instanceof SpansRule spans)) {
            return rule;
        }
        List<SpansRule.Span> left = new ArrayList<>();
        int over = Integer.MAX_VALUE;
        for (SpansRule.Span span : spans.spans()) {
            left.add(laidByTheFill(span, over) ? new SpansRule.Span(span.minY(), Optional.empty()) : span);
            over = span.minY();
        }
        return new SpansRule(left);
    }

    /** Whether the fill lays exactly what {@code span} would, in each of its rows up to under {@code over}. */
    private boolean laidByTheFill(SpansRule.Span span, int over) {
        if (!(span.thenRun().map(SpansRule::unwrap).orElse(null) instanceof StrataRule strata)
                || !strata.staysPut()
                || span.minY() < lowest
                || over > lowest + strataOf.length) {
            return false;
        }
        for (int y = span.minY(); y < over; y++) {
            if (strataOf[y - lowest] != strata) {
                return false;
            }
        }
        return true;
    }

    /**
     * What the surface pass still has to lay of {@code rule} after this prefill: less than all of it only when it is
     * the settings' own rule, the one the fill laid its rock by.
     */
    public MaterialRule leftOf(MaterialRule rule) {
        return rule == whole ? left : rule;
    }

    private static @Nullable StrataRule find(MaterialRule rule, CampaignBands.Band band) {
        return switch (rule) {
            case StrataRule strata -> startsIn(strata, band) ? strata : null;
            case MaterialRule.HolderHolder holder -> find(holder.holder().value(), band);
            case ConditionRule condition -> find(condition.thenRun(), band);
            case SequenceRule sequence -> firstIn(sequence.sequence(), band);
            case SpansRule spans ->
                firstIn(
                        spans.spans().stream()
                                .flatMap(span -> span.thenRun().stream())
                                .toList(),
                        band);
            default -> null;
        };
    }

    private static @Nullable StrataRule firstIn(List<MaterialRule> rules, CampaignBands.Band band) {
        for (MaterialRule each : rules) {
            StrataRule found = find(each, band);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * Whether {@code strata} is {@code band}'s: the campaign has one rule for each layer that has strata, and each
     * starts in its own band.
     */
    private static boolean startsIn(StrataRule strata, CampaignBands.Band band) {
        int top = strata.contacts().getFirst().y();
        return top >= band.minY() && top <= band.maxY();
    }

    /**
     * The block for a solid block at ({@code x}, {@code y}, {@code z}), or null outside the bands that prefill, where
     * the fill keeps its default.
     */
    public @Nullable BlockState at(int x, int y, int z) {
        int row = y - lowest;
        if (row < 0 || row >= strataOf.length) {
            return null;
        }
        StrataRule strata = strataOf[row];
        if (strata == null) {
            return null;
        }
        BlockState guess = uniform[row];
        return guess != null ? guess : strata.rockAt(x, y, z, 0);
    }
}
