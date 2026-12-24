package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.economy.Often;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Holds what the model leaves out to {@link Limits}: the most it can be worth, in dives of its layer. */
public final class LeftOut {
    /**
     * One thing left out.
     *
     * @param dives the most it is worth in dives of its layer: on one dive, or at all for what happens once
     * @param once  true for what a crew is paid once, or buys once and keeps
     * @param gain  true for what pays, false for what costs
     */
    public record Item(String name, int layer, double dives, boolean once, boolean gain) {
        private static Item of(String name, long dollars, Rule.Aside rule, boolean once, boolean gain) {
            double worth = Math.max(0, dollars * rule.most() - rule.inPlaceOf());
            return new Item(name, rule.layer(), worth / Dives.of(rule.layer()).net(), once, gain);
        }

        static Item of(EconomyEntry entry, Rule.Aside rule) {
            boolean once = switch (entry) {
                case Gain.Payout payout -> happensOnce(payout.often());
                case Cost.Charge charge -> happensOnce(charge.often());
                case Gain.Ware ware -> false;
                case Cost.Rate rate -> false;
            };
            return of(entry.id().toString(), entry.dollars(), rule, once, entry instanceof Gain);
        }

        /** What a crew finds once and can sell. */
        static Item found(Gain.Ware ware, String source, Rule.Aside rule) {
            return of(ware.id() + " from " + source, ware.dollars(), rule, true, true);
        }
    }

    private LeftOut() {}

    private static boolean happensOnce(Often often) {
        return switch (often) {
            case ONCE_A_CHARTER, ONCE_A_PLAYER -> true;
            case NO_LIMIT -> false;
        };
    }

    /** What {@code rules} leave out. */
    public static List<Item> of(Map<? extends EconomyEntry, ? extends Rule> rules) {
        List<Item> items = new ArrayList<>();
        rules.forEach((entry, rule) -> {
            if (rule instanceof Rule.Aside aside) {
                items.add(Item.of(entry, aside));
            }
        });
        return items;
    }

    /** What of {@code items} is too much to leave out. */
    public static List<String> problems(List<Item> items, Limits limits) {
        List<String> problems = new ArrayList<>();
        List<String> once = new ArrayList<>();
        double onceDives = 0;
        for (Item item : items) {
            if (item.gain() && item.once()) {
                onceDives += item.dives();
                once.add("%s (%.1f)".formatted(item.name(), item.dives()));
            } else if (item.gain()) {
                problems.add(item.name() + " pays again and again, so the balance model has to count it, however little"
                        + " it is." + Rules.FIX);
            } else {
                double most = item.once() ? limits.keptChoiceDives() : limits.choiceShareOfDive();
                if (item.dives() > most) {
                    problems.add(
                            "%s takes up to %.1f of what a dive in layer %d nets, and the balance model leaves it out: over %.1f it has to be counted, as a lasting thing or a running cost."
                                            .formatted(item.name(), item.dives(), item.layer(), most)
                                    + Rules.FIX);
                }
            }
        }
        if (onceDives > limits.onceIncomeDives()) {
            problems.add(
                    "the one-time payments that the balance model leaves out are worth %.1f dives together, over %.1f: count one of %s."
                                    .formatted(onceDives, limits.onceIncomeDives(), String.join(", ", once))
                            + Rules.FIX);
        }
        return problems;
    }
}
