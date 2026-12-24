package io.github.pkeppeler.deepcharter.charter;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pkeppeler.deepcharter.command.FeatureCommands;
import io.github.pkeppeler.deepcharter.market.Money;
import java.util.Collection;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Operator commands under {@code /deepcharter charter}. They act as the player who runs them, through the same {@link Charters}
 * calls as everything else, so they are a way to test and to repair a world until the colony's contract terminal exists.
 */
public final class CharterCommands {
    private static final String NAME = "name";
    private static final String PLAYER = "player";
    private static final String AMOUNT = "amount";

    private CharterCommands() {}

    public static void init() {
        FeatureCommands.register(
                "charter",
                root -> root.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("found").then(nameArgument().executes(CharterCommands::found)))
                        .then(Commands.literal("apply").then(nameArgument().executes(CharterCommands::apply)))
                        .then(Commands.literal("approve").then(playerArgument().executes(CharterCommands::approve)))
                        .then(Commands.literal("deny").then(playerArgument().executes(CharterCommands::deny)))
                        .then(Commands.literal("revive").then(nameArgument().executes(CharterCommands::revive)))
                        .then(Commands.literal("leave").executes(CharterCommands::leave))
                        .then(Commands.literal("info").executes(CharterCommands::info))
                        .then(Commands.literal("list").executes(CharterCommands::list))
                        .then(account()));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> account() {
        return Commands.literal("account")
                .then(Commands.literal("deposit")
                        .then(nameArgument()
                                .then(amountArgument()
                                        .executes(context -> changeAccount(context, "deposit", Charters::deposit)))))
                .then(Commands.literal("spend")
                        .then(nameArgument()
                                .then(amountArgument()
                                        .executes(context -> changeAccount(context, "spend", Charters::spend)))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> nameArgument() {
        return Commands.argument(NAME, StringArgumentType.string());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, EntitySelector> playerArgument() {
        return Commands.argument(PLAYER, EntityArgument.player());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Long> amountArgument() {
        return Commands.argument(AMOUNT, LongArgumentType.longArg(1));
    }

    private static int found(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String name = StringArgumentType.getString(context, NAME);
        return report(context, Charters.found(server(context), player(context).getUUID(), name), "found", name);
    }

    private static int apply(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String name = StringArgumentType.getString(context, NAME);
        Optional<Charter> charter = Charters.findByName(server(context), name);
        if (charter.isEmpty()) {
            return refuse(context, CharterRefusal.NO_SUCH_CHARTER);
        }
        UUID player = player(context).getUUID();
        CharterId id = charter.get().id();
        Optional<CharterRefusal> refusal = Charters.signOn(server(context), player, id);
        boolean signedOn = refusal.isEmpty()
                && Charters.findOrThrow(server(context), id).orElseThrow().onRoster(player);
        // The listener that announces every join tells the player, so the command does not.
        if (signedOn) {
            return 1;
        }
        return report(context, refusal, "apply", charter.get().name());
    }

    private static int revive(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        Optional<Charter> charter = Charters.findByName(server(context), StringArgumentType.getString(context, NAME));
        if (charter.isEmpty()) {
            return refuse(context, CharterRefusal.NO_SUCH_CHARTER);
        }
        return report(
                context,
                Charters.reviveAsOperator(
                        server(context),
                        player(context).getUUID(),
                        charter.get().id()),
                "revive",
                charter.get().name());
    }

    private static int approve(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer applicant = EntityArgument.getPlayer(context, PLAYER);
        Optional<CharterRefusal> refusal =
                Charters.approve(server(context), player(context).getUUID(), applicant.getUUID());
        // As for a join by "apply": the Director is told by the listener.
        return refusal.isPresent() ? refuse(context, refusal.get()) : 1;
    }

    private static int deny(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer applicant = EntityArgument.getPlayer(context, PLAYER);
        return report(
                context,
                Charters.deny(server(context), player(context).getUUID(), applicant.getUUID()),
                "deny",
                applicant.getName());
    }

    private static int leave(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        UUID player = player(context).getUUID();
        Optional<CharterRefusal> refusal = Charters.leave(server(context), player);
        if (refusal.equals(Optional.of(CharterRefusal.OWES_DEBT))) {
            context.getSource().sendFailure(Charters.owesLine(server(context), player));
            return 0;
        }
        return report(context, refusal, "leave");
    }

    private static int info(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        Optional<Charter> charter =
                Charters.charterOfOrThrow(server(context), player(context).getUUID());
        if (charter.isEmpty()) {
            return refuse(context, CharterRefusal.NOT_ON_A_CHARTER);
        }
        Charter found = charter.get();
        context.getSource()
                .sendSuccess(
                        () -> Component.translatable(
                                "deepcharter.charter.info",
                                found.name(),
                                count(Noun.PERSON, found.roster().size()),
                                count(Noun.APPLICATION, found.applications().size()),
                                Money.format(found.account()),
                                found.deepestPoint(),
                                owesClause(found)),
                        false);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> context) {
        Collection<Charter> charters = Charters.allOrThrow(server(context));
        context.getSource().sendSuccess(() -> count(Noun.CHARTER, charters.size()), false);
        for (Charter charter : charters) {
            context.getSource()
                    .sendSuccess(
                            () -> Component.translatable(
                                    charter.dormant()
                                            ? "deepcharter.charter.list.dormant"
                                            : "deepcharter.charter.list.entry",
                                    charter.name(),
                                    count(Noun.PERSON, charter.roster().size()),
                                    Money.format(charter.account()),
                                    owesClause(charter)),
                            false);
        }
        return charters.size();
    }

    /** ", owes $2,000" after an account, or nothing for a charter that owes nothing (#2272). */
    private static Component owesClause(Charter charter) {
        return charter.debt() == 0
                ? Component.empty()
                : Component.translatable("deepcharter.charter.clause.owes", Money.format(charter.debt()));
    }

    /** A noun with a singular and a plural lang key. Public, with {@link #count}, so the cross-package GameTest can pin every noun. */
    public enum Noun {
        CHARTER,
        PERSON,
        APPLICATION;

        private String key(int amount) {
            return "deepcharter.charter.count." + name().toLowerCase(Locale.ROOT) + (amount == 1 ? ".one" : ".other");
        }
    }

    /** "1 charter", "2 charters": the amount with its noun in the right number. */
    public static Component count(Noun noun, int amount) {
        return Component.translatable(noun.key(amount), amount);
    }

    private static int changeAccount(CommandContext<CommandSourceStack> context, String verb, AccountChange change) {
        String name = StringArgumentType.getString(context, NAME);
        Optional<Charter> charter = Charters.findByName(server(context), name);
        if (charter.isEmpty()) {
            return refuse(context, CharterRefusal.NO_SUCH_CHARTER);
        }
        long amount = LongArgumentType.getLong(context, AMOUNT);
        return report(
                context,
                change.apply(server(context), charter.get().id(), amount),
                verb,
                amount,
                charter.get().name());
    }

    private static int report(
            CommandContext<CommandSourceStack> context,
            Optional<CharterRefusal> refusal,
            String verb,
            Object... arguments) {
        if (refusal.isPresent()) {
            return refuse(context, refusal.get());
        }
        context.getSource()
                .sendSuccess(() -> Component.translatable("deepcharter.charter." + verb + ".success", arguments), true);
        return 1;
    }

    private static int refuse(CommandContext<CommandSourceStack> context, CharterRefusal refusal) {
        context.getSource().sendFailure(refusal.message());
        return 0;
    }

    private static MinecraftServer server(CommandContext<CommandSourceStack> context) {
        return context.getSource().getServer();
    }

    private static ServerPlayer player(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        return context.getSource().getPlayerOrException();
    }

    @FunctionalInterface
    private interface AccountChange {
        Optional<CharterRefusal> apply(MinecraftServer server, CharterId id, long amount);
    }
}
