package io.github.pkeppeler.deepcharter.test.support.balance;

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

    private static double value(String name) {
        return BalanceFiles.read(FILE).stream()
                .filter(line -> line.startsWith(name + " "))
                .map(line -> Double.parseDouble(line.substring(name.length() + 1)))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("balance/" + FILE + " has no '" + name + "' line"));
    }
}
