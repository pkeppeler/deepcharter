package io.github.pkeppeler.deepcharter.charter.terminal;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The contract terminal (lore canon section 8): the one terminal that never went dark. It is always online and any player may
 * use it, charter or not, because a player with no charter founds one here. A player can found a charter, join one,
 * revive a dormant one they were once a member of, answer an application, remove a crew member or turn approval on and
 * off as Director, and leave. Every action goes through {@link Charters}, the same calls as the operator commands.
 *
 * <p>The block is {@code deepcharter:contract_terminal} ({@link #TYPE}). The colony places it at its plinth.
 *
 * <p>Every argument is untrusted: a name is looked up on the server, never taken as an id. An action that is refused changes
 * nothing, and the player is sent the reason in their {@link ContractState}.
 */
public final class ContractTerminal {
    public static final TerminalType TYPE = TerminalTypes.registerAlwaysOnline(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "contract_terminal"), TerminalType.Access.ANYONE);

    /**
     * The server worked out a {@link ContractState} for {@code player} and is sending it. Fires whether or not the player's client
     * can take it, so a test with a mock player can watch the pushes.
     */
    public static final Event<Pushed> PUSHED =
            EventFactory.createArrayBacked(Pushed.class, listeners -> (player, state) -> {
                for (Pushed listener : listeners) {
                    listener.onPushed(player, state);
                }
            });

    /**
     * Directors who pressed a removal once. Forgotten when the server stops and when they open the terminal again; a
     * lapsed one is ignored.
     */
    private static final Map<UUID, Armed> ARMED = new HashMap<>();

    /** A first press on a removal: of whom, from which charter and when, so the second removes nobody else. */
    private record Armed(UUID target, CharterId charter, long at) {}

    static {
        TerminalActions.register(
                TYPE,
                ContractActions.FOUND,
                context -> byName(
                        context,
                        CharterRefusal.INVALID_NAME,
                        name -> Charters.found(
                                context.server(), context.player().getUUID(), name)));
        TerminalActions.register(
                TYPE,
                ContractActions.APPLY,
                context -> onCharterNamed(
                        context,
                        id -> Charters.signOn(context.server(), context.player().getUUID(), id)));
        // Only a former member may revive; the rule is CharterData's, so a name typed by hand gets the same refusal as
        // a button.
        TerminalActions.register(
                TYPE,
                ContractActions.REVIVE,
                context -> onCharterNamed(
                        context,
                        id -> Charters.revive(context.server(), context.player().getUUID(), id)));
        TerminalActions.register(
                TYPE, ContractActions.APPROVE, context -> answer(context, applicantNamed(context), Charters::approve));
        TerminalActions.register(TYPE, ContractActions.DENY, context -> {
            Optional<UUID> applicant = applicantNamed(context);
            Optional<Component> refusal = answer(context, applicant, Charters::deny);
            // A denial has no charter event, so the Director's list and the applicant's status are refreshed here.
            if (refusal.isEmpty()) {
                refresh(context.server(), context.player().getUUID());
                applicant.ifPresent(denied -> refresh(context.server(), denied));
            }
            return refusal;
        });
        TerminalActions.register(TYPE, ContractActions.REMOVE, context -> remove(context, false));
        TerminalActions.register(TYPE, ContractActions.CONFIRM_REMOVE, context -> remove(context, true));
        TerminalActions.register(TYPE, ContractActions.SHARE_OUTPOSTS, context -> setOutpostsShared(context, true));
        TerminalActions.register(TYPE, ContractActions.KEEP_OUTPOSTS, context -> setOutpostsShared(context, false));
        TerminalActions.register(TYPE, ContractActions.REQUIRE_APPROVAL, context -> setOpen(context, false));
        TerminalActions.register(TYPE, ContractActions.OPEN_SIGNING, context -> setOpen(context, true));
        TerminalActions.register(TYPE, ContractActions.LEAVE, context -> {
            // Withdrawing an application fires no charter event, so the Director's list and the applicant's status are
            // refreshed here.
            Optional<Charter> applied = CharterData.get(context.server())
                    .applicationOf(context.player().getUUID());
            Optional<Component> refusal = report(
                    context, Charters.leave(context.server(), context.player().getUUID()));
            // The terminal's line is short; the chat says how much.
            if (refusal.equals(Optional.of(CharterRefusal.OWES_DEBT.message()))) {
                context.player()
                        .sendSystemMessage(Charters.owesLine(
                                context.server(), context.player().getUUID()));
            }
            if (refusal.isEmpty() && applied.isPresent()) {
                refresh(context.server(), context.player().getUUID());
                applied.get().director().ifPresent(director -> refresh(context.server(), director));
            }
            return refusal;
        });
    }

    private ContractTerminal() {}

    /** Loads the class, which registers the terminal and its actions. */
    static void register() {}

    /** Forgets a first press of {@code director} on a removal. */
    static void disarm(UUID director) {
        ARMED.remove(director);
    }

    static void disarmAll() {
        ARMED.clear();
    }

    /** Makes {@code director}'s armed removal {@code ticks} older, as if they had waited. */
    // test-seam: a test that works within one tick stands in for the wait before the second press
    public static void ageArming(UUID director, long ticks) {
        ARMED.computeIfPresent(director, (id, armed) -> new Armed(armed.target(), armed.charter(), armed.at() - ticks));
    }

    /**
     * The two presses of a removal. Only a confirming press removes, and only the one the server armed: anything else
     * arms afresh, so a screen whose clock or list is behind removes nobody.
     */
    private static Optional<Component> remove(TerminalAction.Context context, boolean confirm) {
        MinecraftServer server = context.server();
        UUID director = context.player().getUUID();
        Optional<Charter> charter = Charters.charterOfOrThrow(server, director).filter(own -> own.isDirector(director));
        if (charter.isEmpty()) {
            return report(context, Optional.of(CharterRefusal.NOT_THE_DIRECTOR));
        }
        // The id is untrusted: it names a target only when it is one of this crew.
        Optional<UUID> target = context.args()
                .getString(ContractActions.ID_KEY)
                .flatMap(id -> charter.get().crew().stream()
                        .filter(member -> member.toString().equals(id))
                        .findFirst());
        if (target.isEmpty()) {
            return report(context, Optional.of(CharterRefusal.NOT_YOUR_CREW));
        }
        long now = server.overworld().getGameTime();
        Armed armed = ARMED.get(director);
        if (!confirm
                || armed == null
                || !armed.target().equals(target.get())
                || !armed.charter().equals(charter.get().id())
                || now - armed.at() > ContractState.ARM_WINDOW_TICKS) {
            ARMED.put(director, new Armed(target.get(), charter.get().id(), now));
            refresh(server, director);
            return Optional.empty();
        }
        // The second click of a double click is not a confirmation.
        if (now - armed.at() < ContractState.CONFIRM_DELAY_TICKS) {
            // A server that lags has counted fewer ticks than the screen's clock: tell it how long is left.
            refresh(server, director);
            return Optional.empty();
        }
        ARMED.remove(director);
        String removed = Charters.displayName(server, target.get());
        Optional<Component> refusal = report(context, Charters.remove(server, director, target.get()));
        if (refusal.isEmpty()) {
            context.player()
                    .sendSystemMessage(Component.translatable(
                            charter.get().open()
                                    ? "message.deepcharter.charter.removed_by_you"
                                    : "message.deepcharter.charter.removed_by_you_approval",
                            removed,
                            charter.get().name()));
        }
        return refusal;
    }

    /** The crew of {@code charter} as its Director is shown it, with the removal they have armed if it still stands. */
    private static ContractState.Crew crewOf(MinecraftServer server, Charter charter, UUID director) {
        List<ContractState.Member> members = charter.crew().stream()
                .map(member -> new ContractState.Member(member, Charters.displayName(server, member)))
                .toList();
        Armed armed = ARMED.get(director);
        if (armed != null
                && armed.charter().equals(charter.id())
                && charter.crew().contains(armed.target())) {
            long left = ContractState.ARM_WINDOW_TICKS - (server.overworld().getGameTime() - armed.at());
            if (left > 0) {
                ContractState.Armed shown =
                        new ContractState.Armed(armed.target(), Hangar.holdsMole(server, armed.target()));
                return new ContractState.Crew(members, Optional.of(shown), (int) left);
            }
        }
        return new ContractState.Crew(members, Optional.empty(), 0);
    }

    private static Optional<String> nameArg(TerminalAction.Context context) {
        return context.args().getString(ContractActions.NAME_KEY);
    }

    private static Optional<Component> byName(
            TerminalAction.Context context, CharterRefusal missing, Function<String, Optional<CharterRefusal>> run) {
        return report(context, nameArg(context).map(run).orElse(Optional.of(missing)));
    }

    /** Runs {@code run} on the charter the args name; a name no charter has is refused. */
    private static Optional<Component> onCharterNamed(
            TerminalAction.Context context, Function<CharterId, Optional<CharterRefusal>> run) {
        return byName(
                context,
                CharterRefusal.NO_SUCH_CHARTER,
                name -> Charters.findByName(context.server(), name)
                        .map(charter -> run.apply(charter.id()))
                        .orElse(Optional.of(CharterRefusal.NO_SUCH_CHARTER)));
    }

    /** The Director opens or closes the charter's outposts; the roster is shown the new setting. */
    private static Optional<Component> setOutpostsShared(TerminalAction.Context context, boolean shared) {
        Optional<Component> refusal = report(
                context,
                Charters.setOutpostsShared(context.server(), context.player().getUUID(), shared));
        if (refusal.isEmpty()) {
            refreshRoster(context);
        }
        return refusal;
    }

    /** The Director turns approval off or on; the roster, and everyone choosing a charter, is shown the new setting. */
    private static Optional<Component> setOpen(TerminalAction.Context context, boolean open) {
        Optional<Component> refusal = report(
                context, Charters.setOpen(context.server(), context.player().getUUID(), open));
        if (refusal.isEmpty()) {
            refreshRoster(context);
            refreshUnaffiliated(context.server());
        }
        return refusal;
    }

    private static void refreshRoster(TerminalAction.Context context) {
        Charters.charterOfOrThrow(context.server(), context.player().getUUID())
                .ifPresent(charter -> charter.roster().forEach(member -> refresh(context.server(), member)));
    }

    private static Optional<Component> answer(TerminalAction.Context context, Optional<UUID> applicant, Answer answer) {
        if (applicant.isEmpty()) {
            return report(context, Optional.of(CharterRefusal.NO_APPLICATION));
        }
        return report(context, answer.apply(context.server(), context.player().getUUID(), applicant.get()));
    }

    /** The player named by the args among the applications to the acting player's charter. Empty when there is none. */
    private static Optional<UUID> applicantNamed(TerminalAction.Context context) {
        Optional<String> name = nameArg(context);
        Optional<Charter> charter =
                Charters.charterOfOrThrow(context.server(), context.player().getUUID());
        if (name.isEmpty() || charter.isEmpty()) {
            return Optional.empty();
        }
        return onlyNamed(context.server(), charter.get().applications(), name.get());
    }

    /**
     * The one player of {@code players} with this name. Two with one name: none, so nobody answers or removes the wrong
     * one.
     */
    private static Optional<UUID> onlyNamed(MinecraftServer server, List<UUID> players, String name) {
        List<UUID> matches = players.stream()
                .filter(player -> Charters.displayName(server, player).equals(name))
                .toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    private static Optional<Component> report(TerminalAction.Context context, Optional<CharterRefusal> refusal) {
        if (refusal.isEmpty()) {
            return Optional.empty();
        }
        send(
                context.player(),
                stateOf(context.server(), context.player().getUUID())
                        .withNotice(refusal.get().translationKey()));
        return Optional.of(refusal.get().message());
    }

    /** Tells {@code player} where they stand now, if they are online. Does nothing when the saved charters cannot be read. */
    static void refresh(MinecraftServer server, UUID player) {
        ServerPlayer online = server.getPlayerList().getPlayer(player);
        if (online != null && Charters.isReadable(server)) {
            send(online, stateOf(server, player));
        }
    }

    private static void send(ServerPlayer player, ContractState state) {
        PUSHED.invoker().onPushed(player, state);
        if (ServerPlayNetworking.canSend(player, ContractStatePayload.TYPE)) {
            ServerPlayNetworking.send(player, new ContractStatePayload(state));
        }
    }

    /** Where {@code player} stands with the charters now. Throws when the saved charters cannot be read: check {@code Charters.isReadable} first. */
    public static ContractState stateOf(MinecraftServer server, UUID player) {
        int rows = ContractTerminalTuning.DEFAULT.listedRows();
        Optional<Charter> own = Charters.charterOfOrThrow(server, player);
        if (own.isPresent()) {
            Charter charter = own.get();
            if (!charter.isDirector(player)) {
                return new ContractState(
                        ContractState.Role.CREW,
                        charter.name(),
                        List.of(),
                        0,
                        List.of(),
                        0,
                        List.of(),
                        0,
                        charter.outpostsShared(),
                        charter.open(),
                        Optional.empty(),
                        ContractState.Crew.NONE);
            }
            List<String> applicants = charter.applications().stream()
                    .map(applicant -> Charters.displayName(server, applicant))
                    .limit(ContractTerminalTuning.DEFAULT.applicantRows())
                    .toList();
            return new ContractState(
                    ContractState.Role.DIRECTOR,
                    charter.name(),
                    List.of(),
                    0,
                    List.of(),
                    0,
                    applicants,
                    charter.applications().size(),
                    charter.outpostsShared(),
                    charter.open(),
                    Optional.empty(),
                    crewOf(server, charter, player));
        }
        Optional<Charter> applied = CharterData.get(server).applicationOf(player);
        if (applied.isPresent()) {
            return new ContractState(
                    ContractState.Role.APPLICANT,
                    applied.get().name(),
                    List.of(),
                    0,
                    List.of(),
                    0,
                    List.of(),
                    0,
                    false,
                    false,
                    Optional.empty(),
                    ContractState.Crew.NONE);
        }
        List<ContractState.Listing> joinable = Charters.allOrThrow(server).stream()
                .filter(charter -> !charter.dormant())
                .sorted(Comparator.comparing((Charter charter) -> charter.name().toLowerCase(Locale.ROOT)))
                .map(charter -> new ContractState.Listing(charter.name(), charter.open()))
                .toList();
        List<String> revivable = names(server, charter -> charter.dormant() && charter.formerMember(player));
        return new ContractState(
                ContractState.Role.NONE,
                "",
                joinable.stream().limit(rows).toList(),
                joinable.size(),
                revivable.stream()
                        .limit(ContractTerminalTuning.DEFAULT.revivableRows())
                        .toList(),
                revivable.size(),
                List.of(),
                0,
                false,
                false,
                Optional.empty(),
                ContractState.Crew.NONE);
    }

    private static List<String> names(MinecraftServer server, Predicate<Charter> wanted) {
        return Charters.allOrThrow(server).stream()
                .filter(wanted)
                .map(Charter::name)
                .sorted(Comparator.comparing(String::toLowerCase))
                .toList();
    }

    /** Refreshes every online player on no charter and no application: their list of charters just changed. */
    static void refreshUnaffiliated(MinecraftServer server) {
        if (!Charters.isReadable(server)) {
            return;
        }
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            ContractState state = stateOf(server, online.getUUID());
            if (state.role() == ContractState.Role.NONE) {
                send(online, state);
            }
        }
    }

    @FunctionalInterface
    public interface Pushed {
        void onPushed(ServerPlayer player, ContractState state);
    }

    @FunctionalInterface
    private interface Answer {
        Optional<CharterRefusal> apply(MinecraftServer server, UUID director, UUID applicant);
    }
}
