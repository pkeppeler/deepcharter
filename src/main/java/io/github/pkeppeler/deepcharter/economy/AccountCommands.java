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
 * because an operator's amount is no entry's: only this package can make an {@link Income} or a {@link Price} of a bare
 * number.
 */
final class AccountCommands {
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
                                        (server, id, amount) -> Charters.deposit(server, id, new Income(amount))))
                                .then(verb(
                                        "spend",
                                        (server, id, amount) -> Charters.spend(server, id, new Price(amount))))));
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
