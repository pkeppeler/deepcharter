package io.github.pkeppeler.deepcharter.transmission;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import org.jspecify.annotations.Nullable;

/**
 * Fires a transmission for a charter. Any feature calls this when the event a transmission waits
 * for happens; it needs no transmission code to exist yet.
 *
 * <p>A fired transmission joins the charter's fired set, and pays its bonus, once. Each member is sent the fired set in order, from
 * their own place in it: at once when the transmission fires if they are online, otherwise on their next login. A member who joins later
 * has the charter's story so far filed straight into their comms log, and only its latest is sent to play on screen
 * ({@link #onJoined}, #1954). A charter founded after a repair transmission first fired has it in
 * its fired set from the start, with no bonus.
 *
 * <p>Nothing here throws because of saved data or a delivery: unreadable data does nothing and is logged once, a saved id that the data
 * file lacks is skipped and logged once, and a failed send or a throwing listener is logged and the member is not moved past it. Only a
 * bad argument (an unknown charter or transmission) throws, because that is the caller's bug.
 *
 * <p>Call everything on the server thread. The overloads with a {@link TransmissionData} take the data to use instead of the
 * world's, so a test can run on state of its own.
 */
public final class Transmissions {
    private static final String UNKNOWN_DIRECTOR = "the Director";

    /** The running server, for {@link #fire(CharterId, Identifier)}, whose frozen signature has no server. Set while one is running. */
    private static @Nullable MinecraftServer running;

    private static final Set<Identifier> REPORTED_MISSING = new HashSet<>();

    /** Removed with the part repairs (#2198): a charter of an older world has them saved, which is no fault. */
    private static final Set<Identifier> RETIRED = Set.of(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t03"),
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t04"),
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t05"));

    private Transmissions() {}

    static void started(MinecraftServer server) {
        running = server;
        REPORTED_MISSING.clear();
    }

    static void stopped() {
        running = null;
    }

    /**
     * Fires {@code transmission} once for {@code charter}; a charter that has it already is not sent
     * it again.
     *
     * @throws IllegalStateException if no server is running
     * @throws IllegalArgumentException if the charter or the transmission does not exist
     */
    // test-seam: the frozen public signature that features call without a server in hand (ADR 0006, m2-rules.md); the
    // mod itself calls the server forms
    public static void fire(CharterId charter, Identifier transmission) {
        Objects.requireNonNull(charter, "charter");
        Objects.requireNonNull(transmission, "transmission");
        MinecraftServer server = running;
        if (server == null) {
            throw new IllegalStateException("Cannot fire " + transmission + ": no server is running");
        }
        fire(server, charter, transmission);
    }

    /** {@link #fire(CharterId, Identifier)} on a given server. */
    public static void fire(MinecraftServer server, CharterId charter, Identifier transmission) {
        fire(server, TransmissionData.get(server), charter, transmission);
    }

    /** {@link #fire(CharterId, Identifier)} with the transmission state in {@code data}. */
    public static void fire(MinecraftServer server, TransmissionData data, CharterId charter, Identifier transmission) {
        Transmission fired = TransmissionCatalog.require(transmission);
        if (!readable(server, data)) {
            return;
        }
        Charter found = requireCharter(server, charter);
        payPending(server, data, charter);
        if (!data.fire(charter, fired)) {
            return;
        }
        // The bonus follows the fired set's answer, which is "once" even across a restart, so it is credited only here.
        fired.bonus().ifPresent(bonus -> credit(server, data, charter, bonus));
        tellFired(server, charter, fired);
        deliver(server, data, found);
    }

    /**
     * Fires for {@code charter} the messages of places it has long passed, given in the order it passed them (#2752).
     * Each is fired once and pays its bonus, but all except the last are filed: they are in every member's comms log
     * and only the last plays, saying how many came.
     */
    static void fireFiled(MinecraftServer server, TransmissionData data, CharterId charter, List<Transmission> passed) {
        if (!readable(server, data) || passed.isEmpty()) {
            return;
        }
        Charter found = requireCharter(server, charter);
        payPending(server, data, charter);
        for (int i = 0; i < passed.size(); i++) {
            Transmission transmission = passed.get(i);
            if (data.fire(charter, transmission)) {
                if (i < passed.size() - 1) {
                    data.file(charter, transmission.id());
                }
                transmission.bonus().ifPresent(bonus -> credit(server, data, charter, bonus));
                tellFired(server, charter, transmission);
            }
        }
        deliver(server, data, found);
    }

    /** A listener that throws is logged, as a delivery's is: it does not keep the message from the crew. */
    private static void tellFired(MinecraftServer server, CharterId charter, Transmission transmission) {
        try {
            TransmissionEvents.FIRED.invoker().onFired(server, charter, transmission);
        } catch (RuntimeException e) {
            DeepCharter.LOGGER.error("A listener failed on transmission {}", transmission.id(), e);
        }
    }

    /** A member of a charter has died: counted for the charter, for {@code [DEATHS]}. Never throws. */
    public static void countContinuityEvent(MinecraftServer server, UUID member) {
        TransmissionData data = TransmissionData.get(server);
        if (data.isReadable()) {
            Charters.readableCharterOf(server, member).ifPresent(charter -> data.countContinuityEvent(charter.id()));
        }
    }

    /**
     * Gives {@code charter}, which has just been founded, the repair transmissions that have fired in the world, in the order they
     * first fired, and sends them to its online members. They pay no bonus: the bonus was for the charter that did the work.
     */
    public static void replayTo(MinecraftServer server, TransmissionData data, CharterId charter) {
        if (!readable(server, data)) {
            return;
        }
        Charter found = requireCharter(server, charter);
        if (!data.replayTo(charter).isEmpty()) {
            deliver(server, data, found);
        }
    }

    /** Sends every online member of {@code charter} what they have not been sent, in order. */
    public static void deliver(MinecraftServer server, TransmissionData data, CharterId charter) {
        if (readable(server, data)) {
            deliver(server, data, requireCharter(server, charter));
        }
    }

    /**
     * {@code member} has just joined {@code charter} (#1954). An online member has the charter's story so far filed
     * in their comms log and hears only its latest ({@link #fileThenSend}). An offline one is left with no place in the
     * story, so their next login does the same ({@link #deliverOnLogin}). Every other online member is then sent what
     * they have not been sent, as on any delivery. Nothing is fired, so no bonus is paid again.
     */
    public static void onJoined(MinecraftServer server, TransmissionData data, CharterId charter, UUID member) {
        if (!readable(server, data)) {
            return;
        }
        Charter found = requireCharter(server, charter);
        ServerPlayer player = server.getPlayerList().getPlayer(member);
        if (player != null) {
            fileThenSend(server, data, found, player);
        }
        deliver(server, data, found);
    }

    /**
     * Called when a player logs in: pays what is pending for their charter, and sends them what they missed. A member
     * with no place in the story yet was approved while offline: they hear only the latest, as a member who joins
     * online does (#1954). Every member who has been sent anything has a place, since the charter's first transmission
     * fires when it is founded.
     */
    public static void deliverOnLogin(MinecraftServer server, ServerPlayer player) {
        TransmissionData data = TransmissionData.get(server);
        if (!data.isReadable()) {
            return;
        }
        Charters.readableCharterOf(server, player.getUUID()).ifPresent(charter -> {
            payPending(server, data, charter.id());
            if (data.progress(charter.id()).cursors().containsKey(player.getUUID())) {
                sendUnsent(server, data, charter, player, 0);
            } else {
                fileThenSend(server, data, charter, player);
            }
        });
    }

    /**
     * The comms log of {@code player} (#1615): every transmission they have been sent, in the order their charter
     * received them, so a member who joined later reads the charter's whole story and nobody reads one that has not
     * reached them. A transmission the data file no longer lists is left out. Empty, and never a throw, for a player in
     * no charter or with unreadable data.
     */
    public static TransmissionLogPayload log(MinecraftServer server, ServerPlayer player) {
        TransmissionData data = TransmissionData.get(server);
        if (!readable(server, data)) {
            return new TransmissionLogPayload(List.of(), "", UNKNOWN_DIRECTOR, 0, List.of());
        }
        return Charters.readableCharterOf(server, player.getUUID())
                .map(charter -> new TransmissionLogPayload(
                        data.progress(charter.id()).received(player.getUUID()).stream()
                                .filter(id -> TransmissionCatalog.find(id).isPresent())
                                .toList(),
                        charter.name(),
                        directorName(server, charter, player),
                        data.progress(charter.id()).continuityEvents(),
                        crewNames(server, charter, player)))
                .orElseGet(() -> new TransmissionLogPayload(List.of(), "", UNKNOWN_DIRECTOR, 0, List.of()));
    }

    /** Tries again the bonuses of {@code charter} that its account refused. Each is credited once and removed; a full account keeps them. */
    public static void payPending(MinecraftServer server, TransmissionData data, CharterId charter) {
        if (!data.isReadable()) {
            return;
        }
        List<Transmission.Bonus> pending = data.progress(charter).pending();
        for (Transmission.Bonus bonus : pending) {
            Optional<CharterRefusal> refusal = PlayLog.acting(
                    null, () -> Charters.deposit(server, charter, bonus.pay().income()));
            if (refusal.isPresent()) {
                if (refusal.get() != CharterRefusal.ACCOUNT_FULL) {
                    DeepCharter.LOGGER.error(
                            "Pending bonus {} of charter {} was refused: {}", bonus, charter.value(), refusal.get());
                }
                return;
            }
            data.removeFirstPending(charter);
        }
    }

    /** {@code member} has left {@code charter}: forget how far they were, so that a return starts at the beginning. */
    public static void forget(MinecraftServer server, TransmissionData data, CharterId charter, UUID member) {
        if (data.isReadable()) {
            data.forget(charter, member);
        }
    }

    private static void credit(
            MinecraftServer server, TransmissionData data, CharterId charter, Transmission.Bonus bonus) {
        Optional<CharterRefusal> refusal = PlayLog.acting(
                null, () -> Charters.deposit(server, charter, bonus.pay().income()));
        if (refusal.isEmpty()) {
            return;
        }
        if (refusal.get() != CharterRefusal.ACCOUNT_FULL) {
            DeepCharter.LOGGER.error("Bonus {} of charter {} was refused: {}", bonus, charter.value(), refusal.get());
            return;
        }
        // Not lost: kept, and tried again on the next fire, login or zone poll.
        data.addPending(charter, bonus);
    }

    private static void deliver(MinecraftServer server, TransmissionData data, Charter charter) {
        for (UUID member : charter.roster()) {
            ServerPlayer player = server.getPlayerList().getPlayer(member);
            if (player != null) {
                sendUnsent(server, data, charter, player, 0);
            }
        }
    }

    /**
     * Files every transmission {@code player} has not been sent but the latest straight into their comms log, unplayed,
     * and sends the latest carrying how many were filed, so its panel says so and names the log's key (#1954). A filed
     * transmission is not sent, so {@link TransmissionEvents#DELIVERED} does not fire for it.
     */
    private static void fileThenSend(
            MinecraftServer server, TransmissionData data, Charter charter, ServerPlayer player) {
        TransmissionData.Progress progress = data.progress(charter.id());
        List<Identifier> unsent = progress.unsent(player.getUUID());
        // The latest the data file still lists plays: one since removed would leave the player with nothing to hear.
        int latest = latestListed(unsent);
        int filed = (int) unsent.stream()
                .limit(Math.max(latest, 0))
                .filter(id -> TransmissionCatalog.find(id).isPresent())
                .count();
        if (latest > 0) {
            data.markSent(charter.id(), player.getUUID(), progress.fired().size() - unsent.size() + latest);
        }
        sendUnsent(server, data, charter, player, filed);
    }

    private static int latestListed(List<Identifier> ids) {
        for (int i = ids.size() - 1; i >= 0; i--) {
            if (TransmissionCatalog.find(ids.get(i)).isPresent()) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Sends {@code player} each transmission after their place, in order, but for those filed (#2752), which only move
     * their place. The next one sent after filed ones carries how many, counting also the {@code filed} that
     * {@link #fileThenSend} moved their place past. The place moves past a transmission only once it is sent, so a
     * failure sends it again later and loses nothing; a listener that throws is logged and does not stop the rest.
     */
    private static void sendUnsent(
            MinecraftServer server, TransmissionData data, Charter charter, ServerPlayer player, int filed) {
        TransmissionData.Progress progress = data.progress(charter.id());
        List<Identifier> unsent = progress.unsent(player.getUUID());
        if (unsent.isEmpty()) {
            return;
        }
        int sent = progress.fired().size() - unsent.size();
        String director = directorName(server, charter, player);
        List<String> crew = crewNames(server, charter, player);
        int quiet = filed;
        long quietBonus = 0;
        for (int i = 0; i < unsent.size(); i++) {
            Identifier id = unsent.get(i);
            Optional<Transmission> transmission = TransmissionCatalog.find(id);
            if (transmission.isEmpty()) {
                // A transmission removed from the data file: skip it for good, saying so once.
                if (!RETIRED.contains(id) && REPORTED_MISSING.add(id)) {
                    DeepCharter.LOGGER.error(
                            "Transmission {} is saved for charter {} but the data file no longer lists it: skipped",
                            id,
                            charter.name());
                }
            } else if (progress.filed().contains(id)) {
                quiet++;
                quietBonus += transmission.get().bonusDollars();
                sent++;
                data.markSent(charter.id(), player.getUUID(), sent);
                continue;
            } else {
                try {
                    if (ServerPlayNetworking.canSend(player, TransmissionPayload.TYPE)) {
                        ServerPlayNetworking.send(
                                player,
                                new TransmissionPayload(
                                        id,
                                        charter.name(),
                                        director,
                                        quiet,
                                        progress.continuityEvents(),
                                        crew,
                                        quietBonus));
                    }
                    quiet = 0;
                    quietBonus = 0;
                } catch (RuntimeException e) {
                    DeepCharter.LOGGER.error(
                            "Could not send transmission {} to {}: it is sent again on their next login",
                            id,
                            player.getGameProfile().name(),
                            e);
                    return;
                }
            }
            sent++;
            data.markSent(charter.id(), player.getUUID(), sent);
            transmission.ifPresent(found -> notifyDelivered(server, charter, player, found));
        }
    }

    private static void notifyDelivered(
            MinecraftServer server, Charter charter, ServerPlayer player, Transmission transmission) {
        try {
            TransmissionEvents.DELIVERED.invoker().onDelivered(server, charter, player, transmission);
        } catch (RuntimeException e) {
            DeepCharter.LOGGER.error(
                    "A listener of the delivery of {} to {} threw",
                    transmission.id(),
                    player.getGameProfile().name(),
                    e);
        }
    }

    /** The Director's name for {@code [DIRECTOR]}, else a plain stand-in. */
    private static String directorName(MinecraftServer server, Charter charter, ServerPlayer recipient) {
        return charter.director()
                .flatMap(director -> memberName(server, director, recipient))
                .orElse(UNKNOWN_DIRECTOR);
    }

    /** The names for {@code [CREW]}: the recipient's first, then in roster order. A name not known is left out. */
    private static List<String> crewNames(MinecraftServer server, Charter charter, ServerPlayer recipient) {
        List<UUID> roster = new ArrayList<>(charter.roster());
        if (roster.remove(recipient.getUUID())) {
            roster.addFirst(recipient.getUUID());
        }
        return roster.stream()
                .flatMap(member -> memberName(server, member, recipient).stream())
                .toList();
    }

    /** A member's name: from the player or an online member, else the server's name cache. */
    private static Optional<String> memberName(MinecraftServer server, UUID member, ServerPlayer recipient) {
        ServerPlayer online = recipient.getUUID().equals(member)
                ? recipient
                : server.getPlayerList().getPlayer(member);
        if (online != null) {
            return Optional.of(online.getGameProfile().name());
        }
        return server.services().nameToIdCache().get(member).map(NameAndId::name);
    }

    /** True when both the transmission data and the saved charters can be read; logs once for each that cannot. Never throws. */
    private static boolean readable(MinecraftServer server, TransmissionData data) {
        return data.isReadable() && Charters.isReadable(server);
    }

    private static Charter requireCharter(MinecraftServer server, CharterId charter) {
        return Charters.readableFind(server, charter)
                .orElseThrow(() -> new IllegalArgumentException("No charter " + charter.value()));
    }
}
