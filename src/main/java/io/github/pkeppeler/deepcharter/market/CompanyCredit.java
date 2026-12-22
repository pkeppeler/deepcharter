package io.github.pkeppeler.deepcharter.market;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The lines that say what Company credit (#2196) did to a charter's debt, sent to the acting player's chat, so they
 * never cover the action bar line of the purchase or the sale. Call right after the change, with the charter as it was
 * before it.
 */
public final class CompanyCredit {
    private CompanyCredit() {}

    /**
     * After a purchase on credit: how much the account could not cover, and what is owed now. Silent if nothing was.
     */
    public static void tellBorrowed(MinecraftServer server, ServerPlayer player, Charter before) {
        Charters.readableFind(server, before.id()).ifPresent(now -> {
            long borrowed = now.debt() - before.debt();
            if (borrowed > 0) {
                player.sendSystemMessage(Component.translatable(
                        "deepcharter.credit.borrowed", Money.format(borrowed), Money.format(now.debt())));
            }
        });
    }

    /** After a sale: what of it paid the debt, and what is left. Silent for a charter that owed nothing. */
    public static void tellRepaid(MinecraftServer server, ServerPlayer player, Charter before) {
        Charters.readableFind(server, before.id()).ifPresent(now -> {
            long repaid = before.debt() - now.debt();
            if (repaid <= 0) {
                return;
            }
            player.sendSystemMessage(
                    now.debt() == 0
                            ? Component.translatable("deepcharter.credit.cleared", Money.format(repaid))
                            : Component.translatable(
                                    "deepcharter.credit.repaid", Money.format(repaid), Money.format(now.debt())));
        });
    }
}
