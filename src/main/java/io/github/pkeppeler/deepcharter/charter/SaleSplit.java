package io.github.pkeppeler.deepcharter.charter;

/**
 * How a sale divides: half of it, rounded up, pays the debt until the debt is clear, and the rest goes to the account
 * (#2196). The sale is made with this ({@link CharterData#sell}) and every screen that names the two figures asks it,
 * so what is shown is what happens.
 *
 * @param amount    what the sale brings in, never negative
 * @param toDebt    what of it pays the debt
 * @param stillOwed what the charter owes after it
 */
public record SaleSplit(long amount, long toDebt, long stillOwed) {
    public SaleSplit {
        if (amount < 0 || toDebt < 0 || toDebt > amount || stillOwed < 0) {
            throw new IllegalArgumentException(
                    "a sale of " + amount + " with " + toDebt + " to the debt and " + stillOwed + " still owed");
        }
    }

    /** The split of a sale of {@code amount} by a charter that owes {@code debt}; neither is negative. */
    public static SaleSplit of(long amount, long debt) {
        if (amount < 0 || debt < 0) {
            throw new IllegalArgumentException("a sale of " + amount + " against a debt of " + debt);
        }
        // Not (amount + 1) / 2, which overflows at the largest amount.
        long toDebt = Math.min(debt, amount / 2 + amount % 2);
        return new SaleSplit(amount, toDebt, debt - toDebt);
    }

    /** What of the sale goes to the charter's account. */
    public long toAccount() {
        return amount - toDebt;
    }
}
