package io.github.pkeppeler.deepcharter.economy;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.command.FeatureCommands;
import java.util.Optional;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

/**
 * The operator's {@code /deepcharter charter account deposit|spend <name> <amount>}, for tests and repairs. It is here
 * because an operator's amount is no thing with a price: only this package can make money of a bare number. It names an
 * entry of its own, {@link #DEPOSIT} or {@link #SPEND}, which is not in the registry since no player can reach it.
 */
final class AccountCommands {
    static final String DEPOSIT = "operator/deposit";
    static final String SPEND = "operator/spend";

    private static final String NAME = "name";
    private static final String AMOUNT = "amount";

    private AccountCommands() {}

    static void init() {
        FeatureCommands.register(
                "charter",
                root -> root.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("account")
                                .then(verb(
                                        "deposit",
                                        (server, id, amount) -> Charters.deposit(server, id, income(amount))))
                                .then(verb(
                                        "spend", (server, id, amount) -> Charters.spend(server, id, price(amount))))));
    }

    static Income income(long dollars) {
        return new Gain.Payout(Economy.id(DEPOSIT), Often.NO_LIMIT, dollars).income();
    }

    static Price price(long dollars) {
        return new Cost.Charge(Economy.id(SPEND), Cost.Kind.CHOICE, Often.NO_LIMIT, dollars).price();
    }

    private static LiteralArgumentBuilder<CommandSourceStack> verb(String verb, AccountChange change) {
        return Commands.literal(verb)
                .then(Commands.argument(NAME, StringArgumentType.string())
                        .then(Commands.argument(AMOUNT, LongArgumentType.longArg(1))
                                .executes(context -> run(context, verb, change))));
    }

    private static int run(CommandContext<CommandSourceStack> context, String verb, AccountChange change) {
        MinecraftServer server = context.getSource().getServer();
        long amount = LongArgumentType.getLong(context, AMOUNT);
        Optional<Charter> charter = Charters.findByName(server, StringArgumentType.getString(context, NAME));
        Optional<CharterRefusal> refusal = charter.isEmpty()
                ? Optional.of(CharterRefusal.NO_SUCH_CHARTER)
                : change.apply(server, charter.get().id(), amount);
        if (refusal.isPresent()) {
            context.getSource().sendFailure(refusal.get().message());
            return 0;
        }
        String name = charter.orElseThrow().name();
        context.getSource()
                .sendSuccess(
                        () -> Component.translatable("deepcharter.charter." + verb + ".success", amount, name), true);
        return 1;
    }

    @FunctionalInterface
    private interface AccountChange {
        Optional<CharterRefusal> apply(MinecraftServer server, CharterId id, long amount);
    }
}
