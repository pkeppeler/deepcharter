package io.github.pkeppeler.deepcharter.charter;

import io.github.pkeppeler.deepcharter.economy.Payment;

/**
 * What one payment did to a charter.
 *
 * @param payment what was paid, and what for
 * @param account dollars more on the account: below 0 for a spend, 0 when only the debt changed
 * @param debt    dollars more owed: below 0 when a sale paid some off. An income or a
 *                refund comes to {@code account - debt}, a price to {@code debt - account}
 */
public record AccountChange(Payment payment, long account, long debt) {}
