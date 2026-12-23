package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.economy.Gain;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Holds what the model leaves out to {@link Limits}: the most it can be worth, in dives of its layer. */
public final class LeftOut {
    private LeftOut() {}

    /** What of {@code rules} is too much to leave out. */
    public static List<String> problems(Map<? extends EconomyEntry, ? extends Rule> rules, Limits limits) {
        List<String> problems = new ArrayList<>();
        List<String> once = new ArrayList<>();
        double onceDives = 0;
        for (Map.Entry<? extends EconomyEntry, ? extends Rule> each : rules.entrySet()) {
            if (!(each.getValue() instanceof Rule.Aside aside)) {
                continue;
            }
            EconomyEntry entry = each.getKey();
            double dives =
                    entry.dollars() * aside.most() / Dives.of(aside.layer()).net();
            switch (entry) {
                case Gain.Payout payout
                when payout.often().once() -> {
                    onceDives += dives;
                    once.add("%s (%.1f)".formatted(entry.id(), dives));
                }
                case Gain gain ->
                    problems.add(entry.id() + " pays again and again, so the balance model has to count it, however"
                            + " little it is." + Rules.FIX);
                case Cost cost -> {
                    boolean kept =
                            cost instanceof Cost.Charge charge && charge.often().once();
                    double most = kept ? limits.keptChoiceDives() : limits.choiceShareOfDive();
                    if (dives > most) {
                        problems.add(
                                "%s takes up to %.1f of what a dive in layer %d nets, and the balance model leaves it out: over %.1f it has to be counted (a lasting thing, or a running cost)."
                                                .formatted(entry.id(), dives, aside.layer(), most)
                                        + Rules.FIX);
                    }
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
