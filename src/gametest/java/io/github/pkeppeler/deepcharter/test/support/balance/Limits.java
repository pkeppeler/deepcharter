package io.github.pkeppeler.deepcharter.test.support.balance;

/** What the balance has to stay inside, from {@code balance/limits.txt}: only the user moves a line of it. */
final class Limits {
    private static final String FILE = "limits.txt";

    private Limits() {}

    static double value(String name) {
        return BalanceFiles.read(FILE).stream()
                .filter(line -> line.startsWith(name + " "))
                .map(line -> Double.parseDouble(line.substring(name.length() + 1)))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("balance/" + FILE + " has no '" + name + "' line"));
    }
}
