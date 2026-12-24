package io.github.pkeppeler.deepcharter.charter;

import io.github.pkeppeler.deepcharter.economy.Income;
import io.github.pkeppeler.deepcharter.economy.Payment;
import io.github.pkeppeler.deepcharter.economy.Price;
import io.github.pkeppeler.deepcharter.economy.Refund;
import io.github.pkeppeler.deepcharter.market.Money;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;

/**
 * The server-side API of charters, and the one place the rest of the mod changes them. Each operation applies the rules of
 * {@link CharterData}, tells the affected players' clients, then fires the matching {@link CharterEvents}, so a listener that
 * throws cannot leave a client stale. A refused
 * operation does none of that. Call everything on the server thread.
 */
public final class Charters {
    private Charters() {}

    /**
     * False when the saved charters are of a version this build cannot read, so every call here that reads them throws. Logs once
     * when not. The readable forms below check this themselves; check it first only to guard several reads at once.
     */
    public static boolean isReadable(MinecraftServer server) {
        return CharterData.get(server).isReadable();
    }

    /**
     * The charter {@code player} is on, as Director or crew; empty when they are on none or the saved charters are unreadable
     * (logged once). Never throws: for tick, join, sync and callback paths.
     */
    public static Optional<Charter> readableCharterOf(MinecraftServer server, UUID player) {
        return isReadable(server) ? CharterData.get(server).charterOf(player) : Optional.empty();
    }

    /** The charter with this id; empty when there is none or the saved charters are unreadable (logged once). Never throws. */
    public static Optional<Charter> readableFind(MinecraftServer server, CharterId id) {
        return isReadable(server) ? CharterData.get(server).find(id) : Optional.empty();
    }

    /** The charter {@code player} is on, as Director or crew. Throws when the saved charters are unreadable: for commands and explicit actions. */
    public static Optional<Charter> charterOfOrThrow(MinecraftServer server, UUID player) {
        return CharterData.get(server).charterOf(player);
    }

    /** The charter with this id. Throws when the saved charters are unreadable: for commands and explicit actions. */
    public static Optional<Charter> findOrThrow(MinecraftServer server, CharterId id) {
        return CharterData.get(server).find(id);
    }

    /** The charter with this name, ignoring case. */
    public static Optional<Charter> findByName(MinecraftServer server, String name) {
        return CharterData.get(server).findByName(name);
    }

    /** Every charter. Throws when the saved charters are unreadable: for commands and explicit actions. */
    public static Collection<Charter> allOrThrow(MinecraftServer server) {
        return CharterData.get(server).all();
    }

    public static Optional<CharterRefusal> found(MinecraftServer server, UUID founder, String name) {
        return found(server, founder, name, CharterId.random());
    }

    /**
     * Founds the charter with the given {@code id}, not a random one. For code that must make the same charter every run, such as an
     * evidence scenario whose pods are painted from the id (ADR 0041); a game founds with a random id.
     */
    public static Optional<CharterRefusal> found(MinecraftServer server, UUID founder, String name, CharterId id) {
        CharterData data = CharterData.get(server);
        Optional<CharterRefusal> refusal = data.found(founder, name, id);
        if (refusal.isEmpty()) {
            Charter charter = data.find(id).orElseThrow();
            sync(server, charter.roster());
            CharterEvents.FOUNDED.invoker().onFounded(server, charter);
        }
        return refusal;
    }

    /** A player's request to join: an open charter signs them on at once, any other takes an application. */
    public static Optional<CharterRefusal> signOn(MinecraftServer server, UUID player, CharterId id) {
        CharterData data = CharterData.get(server);
        if (!data.find(id).map(Charter::open).orElse(false)) {
            return apply(server, player, id);
        }
        Optional<CharterRefusal> refusal = data.signOn(player, id);
        if (refusal.isEmpty()) {
            joined(server, data.find(id).orElseThrow(), player);
        }
        return refusal;
    }

    /** Files an application whatever the charter's setting. A player's own request goes through {@link #signOn}. */
    public static Optional<CharterRefusal> apply(MinecraftServer server, UUID applicant, CharterId id) {
        CharterData data = CharterData.get(server);
        Optional<CharterRefusal> refusal = data.apply(applicant, id);
        if (refusal.isEmpty()) {
            CharterEvents.APPLIED.invoker().onApplied(server, data.find(id).orElseThrow(), applicant);
        }
        return refusal;
    }

    /** {@code player} revives the dormant charter {@code id} and becomes its Director. Only a former member may. */
    public static Optional<CharterRefusal> revive(MinecraftServer server, UUID player, CharterId id) {
        return revived(server, player, id, CharterData.get(server).revive(player, id));
    }

    /** As {@link #revive}, for an operator: any player may. Only the operator command calls it. */
    public static Optional<CharterRefusal> reviveAsOperator(MinecraftServer server, UUID player, CharterId id) {
        return revived(server, player, id, CharterData.get(server).reviveAsOperator(player, id));
    }

    private static Optional<CharterRefusal> revived(
            MinecraftServer server, UUID player, CharterId id, Optional<CharterRefusal> refusal) {
        if (refusal.isEmpty()) {
            Charter charter = CharterData.get(server).find(id).orElseThrow();
            sync(server, charter.roster());
            CharterEvents.REVIVED.invoker().onRevived(server, charter, player);
        }
        return refusal;
    }

    public static Optional<CharterRefusal> approve(MinecraftServer server, UUID director, UUID applicant) {
        CharterData data = CharterData.get(server);
        Optional<CharterRefusal> refusal = data.approve(director, applicant);
        if (refusal.isEmpty()) {
            joined(server, data.charterOf(applicant).orElseThrow(), applicant);
        }
        return refusal;
    }

    /**
     * {@code player} has just become crew of {@code charter}. Every way of becoming crew ends here, so
     * {@link CharterEvents#JOINED} covers them all.
     */
    private static void joined(MinecraftServer server, Charter charter, UUID player) {
        sync(server, charter.roster());
        CharterEvents.JOINED.invoker().onJoined(server, charter, player);
    }

    /**
     * The Director turns approval off ({@code open}) or on; turning it off signs on everyone waiting. Only the Director
     * may.
     */
    public static Optional<CharterRefusal> setOpen(MinecraftServer server, UUID director, boolean open) {
        CharterData data = CharterData.get(server);
        List<UUID> waiting =
                open ? data.charterOf(director).map(Charter::applications).orElse(List.of()) : List.of();
        Optional<CharterRefusal> refusal = data.setOpen(director, open);
        if (refusal.isEmpty()) {
            Charter charter = data.charterOf(director).orElseThrow();
            waiting.forEach(player -> joined(server, charter, player));
        }
        return refusal;
    }

    /** The Director of {@code director}'s charter opens its outposts to other charters, or closes them. Only the Director may. */
    public static Optional<CharterRefusal> setOutpostsShared(MinecraftServer server, UUID director, boolean shared) {
        return CharterData.get(server).setOutpostsShared(director, shared);
    }

    public static Optional<CharterRefusal> deny(MinecraftServer server, UUID director, UUID applicant) {
        return CharterData.get(server).deny(director, applicant);
    }

    /** {@code player} leaves their charter or withdraws their application. */
    public static Optional<CharterRefusal> leave(MinecraftServer server, UUID player) {
        CharterData data = CharterData.get(server);
        Optional<Charter> before = data.charterOf(player);
        Optional<CharterRefusal> refusal = data.leave(player);
        if (refusal.isEmpty() && before.isPresent()) {
            departed(server, before.get(), player);
            tellRoster(
                    server,
                    before.get().id(),
                    Optional.empty(),
                    Component.translatable(
                            "message.deepcharter.charter.crew_left",
                            displayName(server, player),
                            before.get().name()));
        }
        return refusal;
    }

    /**
     * The Director {@code director} takes {@code target} off their crew. What follows is what follows {@link #leave}.
     * The removed player is told who did it: now if they are online, else when they next join.
     */
    public static Optional<CharterRefusal> remove(MinecraftServer server, UUID director, UUID target) {
        CharterData data = CharterData.get(server);
        Optional<Charter> before = data.charterOf(director);
        Optional<CharterRefusal> refusal = data.remove(director, target);
        if (refusal.isPresent()) {
            return refusal;
        }
        CharterData.Removal removal =
                new CharterData.Removal(target, before.orElseThrow().id(), director);
        ServerPlayer online = server.getPlayerList().getPlayer(target);
        if (online != null) {
            tell(server, online, removal);
        } else {
            data.noteRemoval(removal);
        }
        departed(server, before.get(), target);
        tellRoster(
                server,
                removal.charter(),
                Optional.of(director),
                Component.translatable(
                        "message.deepcharter.charter.crew_removed",
                        displayName(server, director),
                        displayName(server, target),
                        before.get().name()));
        return refusal;
    }

    /**
     * Tells {@code player}, who has just joined the server, of a removal made while they were away. Once. Never throws.
     */
    static void tellRemoval(MinecraftServer server, ServerPlayer player) {
        if (isReadable(server)) {
            CharterData.get(server).takeRemoval(player.getUUID()).ifPresent(removal -> tell(server, player, removal));
        }
    }

    private static void tell(MinecraftServer server, ServerPlayer player, CharterData.Removal removal) {
        Charter charter = findOrThrow(server, removal.charter()).orElseThrow();
        player.sendSystemMessage(Component.translatable(
                "message.deepcharter.charter.removed", displayName(server, removal.director()), charter.name()));
        CharterEvents.REMOVAL_TOLD.invoker().onRemovalTold(server, player, charter);
    }

    /**
     * Says {@code line} to everyone online on the roster of {@code id} but {@code except}. Nobody away is told later.
     */
    private static void tellRoster(MinecraftServer server, CharterId id, Optional<UUID> except, Component line) {
        for (UUID member : findOrThrow(server, id).orElseThrow().roster()) {
            ServerPlayer online = server.getPlayerList().getPlayer(member);
            if (online != null && !except.equals(Optional.of(member))) {
                online.sendSystemMessage(line);
            }
        }
    }

    /**
     * A player's name: the online one, else the server's cache of names, else the start of the id, which nobody can
     * mistake for a name.
     */
    public static String displayName(MinecraftServer server, UUID player) {
        ServerPlayer online = server.getPlayerList().getPlayer(player);
        if (online != null) {
            return online.getGameProfile().name();
        }
        return server.services()
                .nameToIdCache()
                .get(player)
                .map(NameAndId::name)
                .orElseGet(() -> player.toString().substring(0, 8));
    }

    /** {@code player} is off the roster of the charter {@code before}: clients and listeners learn what changed. */
    private static void departed(MinecraftServer server, Charter before, UUID player) {
        Charter after = CharterData.get(server).find(before.id()).orElseThrow();
        sync(server, List.of(player));
        sync(server, after.roster());
        CharterEvents.LEFT.invoker().onLeft(server, after, player);
        if (before.isDirector(player)) {
            if (after.dormant()) {
                CharterEvents.WENT_DORMANT.invoker().onWentDormant(server, after);
            } else {
                CharterEvents.DIRECTOR_CHANGED
                        .invoker()
                        .onDirectorChanged(
                                server, after, player, after.director().orElseThrow());
            }
        }
    }

    /**
     * The line that says how much the charter of {@code player} owes, for a leave refused as {@link
     * CharterRefusal#OWES_DEBT}.
     */
    public static Component owesLine(MinecraftServer server, UUID player) {
        long debt = charterOfOrThrow(server, player).map(Charter::debt).orElseThrow();
        return Component.translatable("deepcharter.charter.leave.owes_debt", Money.format(debt));
    }

    public static Optional<CharterRefusal> deposit(MinecraftServer server, CharterId id, Income income) {
        return changeMoney(server, id, income, () -> CharterData.get(server).deposit(id, income));
    }

    /** Gives back to the account what a thing cost that is taken from the charter. No debt is paid off with it. */
    public static Optional<CharterRefusal> refund(MinecraftServer server, CharterId id, Refund refund) {
        return changeMoney(server, id, refund, () -> CharterData.get(server).refund(id, refund));
    }

    /** Takes from the account. The account never goes negative: an overdraft is refused and changes nothing. */
    public static Optional<CharterRefusal> spend(MinecraftServer server, CharterId id, Price price) {
        return changeMoney(server, id, price, () -> CharterData.get(server).spend(id, price));
    }

    /**
     * As {@link #spend}, but what the account cannot cover goes on the charter's debt: see {@link
     * CharterData#spendOnDebt}.
     */
    public static Optional<CharterRefusal> spendOnDebt(MinecraftServer server, CharterId id, Price price) {
        return changeMoney(server, id, price, () -> CharterData.get(server).spendOnDebt(id, price));
    }

    /** Puts {@code price} on the charter's debt: see {@link CharterData#borrow}. */
    public static Optional<CharterRefusal> borrow(MinecraftServer server, CharterId id, Price price) {
        return changeMoney(server, id, price, () -> CharterData.get(server).borrow(id, price));
    }

    /** Credits a sale, half of which pays the charter's debt while it has one: see {@link CharterData#sell}. */
    public static Optional<CharterRefusal> sell(MinecraftServer server, CharterId id, Income income) {
        return changeMoney(server, id, income, () -> CharterData.get(server).sell(id, income));
    }

    /** Raises the charter's deepest point to {@code depth} blocks below the surface, if that is deeper than before. */
    public static Optional<CharterRefusal> recordDeepestPoint(MinecraftServer server, CharterId id, int depth) {
        CharterData data = CharterData.get(server);
        Optional<Charter> before = data.find(id);
        Optional<CharterRefusal> refusal = data.recordDeepestPoint(id, depth);
        if (refusal.isEmpty() && before.get().deepestPoint() < depth) {
            sync(server, data.find(id).orElseThrow().roster());
        }
        return refusal;
    }

    private static Optional<CharterRefusal> changeMoney(
            MinecraftServer server, CharterId id, Payment payment, Supplier<Optional<CharterRefusal>> change) {
        Optional<Charter> before = findOrThrow(server, id);
        Optional<CharterRefusal> refusal = change.get();
        if (refusal.isEmpty()) {
            Charter charter = findOrThrow(server, id).orElseThrow();
            sync(server, charter.roster());
            Charter was = before.orElseThrow();
            CharterEvents.ACCOUNT_CHANGED
                    .invoker()
                    .onAccountChanged(
                            server,
                            charter,
                            new AccountChange(payment, charter.account() - was.account(), charter.debt() - was.debt()));
        }
        return refusal;
    }

    private static void sync(MinecraftServer server, Collection<UUID> players) {
        players.forEach(player -> CharterSyncPayload.send(server, player));
    }
}
