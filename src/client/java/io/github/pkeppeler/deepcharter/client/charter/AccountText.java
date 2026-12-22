package io.github.pkeppeler.deepcharter.client.charter;

import io.github.pkeppeler.deepcharter.charter.CharterView;
import io.github.pkeppeler.deepcharter.market.Money;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** The charter's account as a screen writes it: the balance, and what it owes the Company while it owes (#2196). */
public final class AccountText {
    private AccountText() {}

    /** {@code line}, the screen's own account line, with the debt after it when there is one. */
    public static String withDebt(MutableComponent line, CharterView charter) {
        if (charter.debt() > 0) {
            line.append(" ")
                    .append(Component.translatable("screen.deepcharter.terminal.debt", Money.format(charter.debt())));
        }
        return line.getString();
    }
}
