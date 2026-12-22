package io.github.pkeppeler.deepcharter.client.charter;

import io.github.pkeppeler.deepcharter.market.Money;
import java.util.Optional;
import net.minecraft.network.chat.Component;

/**
 * The line a terminal opens with. While the charter owes the Company (#2196) it says what is owed and how it is paid,
 * in place of the welcome, so a terminal shows the debt on a line of its own and needs no more room.
 */
public final class AccountText {
    private AccountText() {}

    /** The debt line while the charter owes, else {@code welcome}. */
    public static Component greeting(Component welcome) {
        return debtLine().orElse(welcome);
    }

    /** What the charter owes and how it is paid; empty when it owes nothing. */
    public static Optional<Component> debtLine() {
        return ClientCharter.view()
                .filter(charter -> charter.debt() > 0)
                .<Component>map(charter ->
                        Component.translatable("screen.deepcharter.terminal.debt", Money.format(charter.debt())));
    }
}
