package io.github.pkeppeler.deepcharter.charter.terminal;

/**
 * Tunables for the contract terminal, read as {@code ContractTerminalTuning.DEFAULT.thing()}.
 *
 * @param listedRows the most charters the screen lists at once. The server sends no more than this.
 * @param applicantRows the most applications a Director is shown at once, above the approval button.
 * @param revivableRows the most dormant charters the screen offers to revive at once, under the found button. The server sends no more than this.
 */
public record ContractTerminalTuning(int listedRows, int applicantRows, int revivableRows) {
    public static final ContractTerminalTuning DEFAULT = new ContractTerminalTuning(5, 4, 2);

    public ContractTerminalTuning {
        if (listedRows < 1) {
            throw new IllegalArgumentException("listedRows must be at least 1, got " + listedRows);
        }
        if (applicantRows < 1) {
            throw new IllegalArgumentException("applicantRows must be at least 1, got " + applicantRows);
        }
        if (revivableRows < 1) {
            throw new IllegalArgumentException("revivableRows must be at least 1, got " + revivableRows);
        }
    }
}
