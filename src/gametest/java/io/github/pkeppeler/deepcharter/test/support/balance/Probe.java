package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Climb;
import java.util.Optional;

/**
 * Halves and doubles one price and looks at what the climb does: the proof that the model counts it, and the right way
 * round. A whole climb is no place for that: a purchase that falls on another landing moves it more than most prices
 * do. So a lasting thing is probed on the way to it alone, and anything else on one pass through a layer.
 */
public final class Probe {
    /** What a pilot is asked to earn on one pass through a layer. */
    private static final double SUM = 1_000;

    /** Seconds of digging it takes with the entry at half its dollars, as it is and at twice them. */
    public record Seconds(double halved, double asItIs, double doubled) {
        boolean moved() {
            return halved != asItIs || doubled != asItIs;
        }
    }

    private Probe() {}

    /** Why the model does not count {@code entry} as it should; empty when it does. */
    public static Optional<String> problem(EconomyEntry entry) {
        Seconds seconds = of(entry);
        if (!seconds.moved()) {
            String fix = entry instanceof Gain.Ware
                    ? " Put it in the fill of a zone that is built (worldgen/feature/fill_<zone>.json), or if it comes"
                            + " another way, teach the model that way in ZoneOre."
                    : " Read it through Prices in Dive or ProgressionModel, or give it another rule.";
            return Optional.of(entry.id() + " is counted, says the balance model, but half and twice its $"
                    + entry.dollars() + " change nothing in any layer: it is wired to nothing." + fix + Rules.FIX);
        }
        boolean gain = entry instanceof Gain;
        boolean right = gain
                ? seconds.halved > seconds.asItIs && seconds.asItIs > seconds.doubled
                : seconds.halved < seconds.asItIs && seconds.asItIs < seconds.doubled;
        return right
                ? Optional.empty()
                : Optional.of(
                        "%s moves the balance model the wrong way: %.0f s of digging at half its $%d, %.0f s as it is and %.0f s at twice it, and %s."
                                        .formatted(
                                                entry.id(),
                                                seconds.halved,
                                                entry.dollars(),
                                                seconds.asItIs,
                                                seconds.doubled,
                                                gain
                                                        ? "more income has to be sooner"
                                                        : "a higher price has to be later")
                                + Rules.FIX);
    }

    /** What moving {@code entry} does in the first layer where it does anything. */
    public static Seconds of(EconomyEntry entry) {
        Optional<Buy> goal = Buy.of(entry);
        Seconds seconds = new Seconds(0, 0, 0);
        for (int layer = 1; layer <= CampaignBands.lastLayer() && !seconds.moved(); layer++) {
            if (goal.isPresent() && !goal.get().buyableIn(layer)) {
                continue;
            }
            seconds = new Seconds(
                    seconds(layer, goal, entry, 0.5), seconds(layer, goal, entry, 1), seconds(layer, goal, entry, 2));
        }
        return seconds;
    }

    private static double seconds(int layer, Optional<Buy> goal, EconomyEntry entry, double factor) {
        Prices prices = Prices.AS_THEY_ARE.with(entry, entry.dollars() * factor);
        Climb climb = ProgressionModel.stretch(layer, goal, prices);
        double needed = goal.isPresent() ? climb.spent() : SUM;
        return climb.dives().getLast().endSeconds() * needed / (climb.left() + climb.spent());
    }
}
