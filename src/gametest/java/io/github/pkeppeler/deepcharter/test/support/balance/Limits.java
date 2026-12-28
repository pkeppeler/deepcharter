package io.github.pkeppeler.deepcharter.test.support.balance;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * How much the model may leave out, from {@code balance/limits.txt}. The merge gate refuses a change to that file with
 * no link to the user's decision.
 *
 * @param onceIncomeDives   dives that all one-time payments it leaves out are worth together
 * @param choiceShareOfDive share of a dive's net that a thing used up may cost
 * @param keptChoiceDives   dives that a thing kept may cost
 * @param mostGivenUp       times what they get that a player gives up at most for a payment that is even
 */
public record Limits(double onceIncomeDives, double choiceShareOfDive, double keptChoiceDives, double mostGivenUp) {
    static final String FILE = "limits.txt";

    public static Limits read() {
        return new Limits(
                value("once_income_dives"),
                value("choice_share_of_a_dive"),
                value("kept_choice_dives"),
                value("most_given_up"));
    }

    private static final String MISS = "miss ";

    /**
     * What today's game misses of the hard questions, and how far: a miss may shrink and never grow. A line is {@code
     * miss <what>: <figure>}.
     */
    static Map<String, Double> misses() {
        Map<String, Double> misses = new LinkedHashMap<>();
        BalanceFiles.read(FILE).stream().filter(line -> line.startsWith(MISS)).forEach(line -> {
            int colon = line.lastIndexOf(": ");
            misses.put(line.substring(MISS.length(), colon), Double.parseDouble(line.substring(colon + 2)));
        });
        return misses;
    }

    private static final String STATED = "stated ";

    /** What the model may state and not measure, each a line {@code stated <what>}. */
    static List<String> stated() {
        return BalanceFiles.read(FILE).stream()
                .filter(line -> line.startsWith(STATED))
                .map(line -> line.substring(STATED.length()))
                .sorted()
                .toList();
    }

    /** The number on the line {@code name}. */
    public static double value(String name) {
        return BalanceFiles.read(FILE).stream()
                .filter(line -> line.startsWith(name + " "))
                .map(line -> Double.parseDouble(line.substring(name.length() + 1)))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("balance/" + FILE + " has no '" + name + "' line"));
    }
}
