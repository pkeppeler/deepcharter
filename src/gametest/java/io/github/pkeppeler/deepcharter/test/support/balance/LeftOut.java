package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.economy.Often;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
            return new Item(
                    name,
                    rule.layer(),
                    dollars * rule.most() / Dives.of(rule.layer()).net(),
                    once,
                    gain);
        }

        static Item of(EconomyEntry entry, Rule.Aside rule) {
            boolean once = switch (entry) {
                case Gain.Payout payout -> happensOnce(payout.often());
                case Cost.Charge charge -> happensOnce(charge.often());
                case Gain.Ware ware -> false;
                case Cost.Rate rate -> false;
                case Cost.ByDepth loss -> false;
            };
            return of(entry.id().toString(), entry.dollars(), rule, once, entry instanceof Gain);
        }

        /** What a crew finds once and can sell. */
        static Item found(Gain.Ware ware, String source, Rule.Aside rule) {
            return of(ware.id() + " from " + source, ware.dollars(), rule, true, true);
        }
    }

    private static final String FIX =
            " Do not change balance/limits.txt to pass: its numbers are the user's." + Rules.FIX;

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

    /** Which of {@code rules} say that a payment is even and are wrong. */
    public static List<String> uneven(Map<? extends EconomyEntry, ? extends Rule> rules) {
        List<String> problems = new ArrayList<>();
        rules.forEach((entry, rule) -> {
            if (rule instanceof Rule.Even even) {
                if (ofItsOrder(entry, even)) {
                    uneven(entry.id().toString(), entry.dollars(), even).ifPresent(problems::add);
                } else {
                    problems.add(entry.id() + " is said to be even with " + even
                            + ", and only a work order's pay for its own" + " ore is." + FIX);
                }
            }
        });
        return problems;
    }

    /** True when {@code pay} is a work order's and {@code even} names the ore that this order takes. */
    private static boolean ofItsOrder(EconomyEntry pay, Rule.Even even) {
        try {
            return even.same(Rule.Even.order(pay));
        } catch (IllegalArgumentException noOrder) {
            return false;
        }
    }

    /**
     * Why {@code even} is not true of something worth {@code dollars}: what is given up is worth less, or so much more
     * that nobody would give it.
     */
    static Optional<String> uneven(String name, long dollars, Rule.Even even) {
        long givenUp = even.givenUp().dollars() * even.count();
        return givenUp >= dollars && givenUp <= Limits.read().mostGivenUp() * dollars
                ? Optional.empty()
                : Optional.of(
                        "%s is worth $%d and the balance model says that a player gives up %d of %s for it, worth $%d: those are not even, so count it."
                                        .formatted(
                                                name,
                                                dollars,
                                                even.count(),
                                                even.givenUp().id(),
                                                givenUp)
                                + FIX);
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
                        + " it is." + FIX);
            } else {
                double most = item.once() ? limits.keptChoiceDives() : limits.choiceShareOfDive();
                if (item.dives() > most) {
                    problems.add(
                            "%s takes up to %.1f of what a dive in layer %d nets, and the balance model leaves it out: over %.1f it has to be counted, as a lasting thing or a running cost."
                                            .formatted(item.name(), item.dives(), item.layer(), most)
                                    + FIX);
                }
            }
        }
        if (onceDives > limits.onceIncomeDives()) {
            problems.add(
                    "the one-time payments that the balance model leaves out are worth %.1f dives together, over %.1f: count one of %s."
                                    .formatted(onceDives, limits.onceIncomeDives(), String.join(", ", once))
                            + FIX);
        }
        return problems;
    }
}
