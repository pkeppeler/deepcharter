package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Notes: pages found in the world. A Note a player finds belongs to their whole charter: every member's handbook lists it, and it
 * is unread for each member until that member opens it ({@link ReadMarks}, which belongs to the player). A new member of a charter
 * sees the charter's Notes, unread unless they read them before. A player on no charter files the Note for themselves
 * ({@link PersonalHandbookData}, {@link FindResult#NO_CHARTER}); {@link ProgressCarry} moves it into a charter they found or join.
 *
 * <p>The set of Notes is fixed in code, N01 to N11 for M2 (docs/lore/notes.md). A Note's id is {@code deepcharter:note/n<NN>}, and
 * its title and text are the language keys {@link #titleKey} and {@link #textKey}, so the server needs no table that the client has
 * to be sent. Add the later Notes by raising {@link #SHIPPED}, or by listing them in {@link #LATER}, and adding their
 * keys.
 *
 * <p>Each find set (#1878) files a Note of its own when a charter completes it, {@link #setNote}: {@code
 * deepcharter:note/set_<kind>}, listed after the numbered Notes and labelled by its layer rather than a number.
 *
 * <p>Everything on a join, sync or gameplay path reads through {@link #readableData}: when the saved charters or the saved Notes are
 * of a version this build cannot read, it logs once and does nothing, and {@link #foundFor} is empty.
 */
public final class Notes {
    /** The highest Note number a Note block can name: N01 to N29. */
    public static final int MAX_NUMBER = 29;
    /** How many Notes have text in a run from N01: N01 to this number. */
    private static final int SHIPPED = 11;

    /**
     * The Notes past {@link #SHIPPED} that have text: the Quiet's two, which the Badger's shrine holds (#2164), and the
     * Drowned Road's two, at the head of Convoy Nine (#2550). The Notes between are not placed anywhere yet, so they do
     * not ship.
     */
    private static final List<Integer> LATER = List.of(14, 15, 16, 17);

    private static final String PATH_PREFIX = "note/n";
    private static final String SET_PREFIX = "note/set_";
    private static final List<Identifier> ALL = Stream.of(
                    IntStream.rangeClosed(1, SHIPPED).mapToObj(Notes::id),
                    LATER.stream().map(Notes::id),
                    Arrays.stream(FindKind.values()).map(Notes::setNote))
            .flatMap(notes -> notes)
            .toList();

    private Notes() {}

    /** The id of Note number {@code number}: 7 is {@code deepcharter:note/n07}. */
    public static Identifier id(int number) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, String.format("%s%02d", PATH_PREFIX, number));
    }

    /** The Note a charter files when it completes {@code kind}'s find set (#1878). */
    public static Identifier setNote(FindKind kind) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, SET_PREFIX + kind.id());
    }

    /** The find set whose Note {@code note} is, if it is one. */
    public static Optional<FindKind> setOf(Identifier note) {
        return Arrays.stream(FindKind.values())
                .filter(kind -> setNote(kind).equals(note))
                .findFirst();
    }

    /**
     * The order of a Note that {@link #exists} in the handbook: {@code deepcharter:note/n07} is 7, and a find set's
     * Note comes after every numbered one, by its layer.
     */
    public static int number(Identifier note) {
        return setOf(note)
                .map(kind -> MAX_NUMBER + kind.layer())
                .orElseGet(() -> Integer.parseInt(note.getPath().substring(PATH_PREFIX.length())));
    }

    /**
     * How the handbook labels a Note: {@code N07} for a numbered one, {@code Set 2} for layer 2's find set Note, which
     * has no number in the lore's list.
     */
    public static String label(Identifier note) {
        return setOf(note).map(kind -> "Set " + kind.layer()).orElseGet(() -> String.format("N%02d", number(note)));
    }

    public static boolean exists(Identifier note) {
        return ALL.contains(note);
    }

    public static String titleKey(Identifier note) {
        return key(note, "title");
    }

    public static String textKey(Identifier note) {
        return key(note, "text");
    }

    private static String key(Identifier note, String part) {
        return setOf(note)
                .map(kind -> "deepcharter.handbook.note.set_" + kind.id() + "." + part)
                .orElseGet(() -> "deepcharter.handbook.note.n" + String.format("%02d", number(note)) + "." + part);
    }

    /** Syncs the Notes to clients: on join, and when a player founds, joins or leaves a charter. */
    static void register() {
        NotesSyncPayload.register();
        ServerPlayerEvents.JOIN.register(
                player -> NotesSyncPayload.send(player.level().getServer(), player));
        CharterEvents.FOUNDED.register((server, charter) -> sendAll(server, charter.roster()));
        CharterEvents.REVIVED.register((server, charter, director) -> sendAll(server, List.of(director)));
        CharterEvents.JOINED.register((server, charter, player) -> sendAll(server, List.of(player)));
        CharterEvents.LEFT.register((server, charter, player) -> sendAll(server, List.of(player)));
    }

    /**
     * Files {@code note} in the handbook of every member of {@code finder}'s charter, unread for each, and tells their clients. A
     * player on no charter files it for themselves and gets {@link FindResult#NO_CHARTER}. Does nothing, and says why in the result,
     * when the Note does not exist, the charter already has the Note, or the saved charters, Notes or personal data are unreadable.
     */
    public static FindResult find(ServerPlayer finder, Identifier note) {
        MinecraftServer server = finder.level().getServer();
        if (!exists(note)) {
            return FindResult.UNKNOWN;
        }
        Optional<NotesData> data = readableData(server);
        if (data.isEmpty()) {
            return FindResult.UNREADABLE;
        }
        Optional<Charter> charter = Charters.readableCharterOf(server, finder.getUUID());
        if (charter.isEmpty()) {
            Optional<PersonalHandbookData> personal = HandbookProgress.readablePersonal(server);
            if (personal.isEmpty()) {
                return FindResult.UNREADABLE;
            }
            if (personal.get().addNote(finder.getUUID(), note)) {
                NotesSyncPayload.send(server, finder);
            }
            return FindResult.NO_CHARTER;
        }
        if (!data.get().add(charter.get().id(), note)) {
            return FindResult.ALREADY_FOUND;
        }
        sendAll(server, charter.get().roster());
        return FindResult.FOUND;
    }

    /**
     * Files {@code note} in the handbook of every member of {@code charter}, unread for each, and tells their online
     * clients: a find set's Note (#1878) belongs to the charter that completed the set, not to whoever placed the last
     * find. Returns false, and does nothing, when the Note does not exist, the charter has it already, or the saved
     * Notes or charters are unreadable.
     */
    public static boolean fileFor(MinecraftServer server, CharterId charter, Identifier note) {
        Optional<NotesData> data = readableData(server);
        if (!exists(note) || data.isEmpty() || !data.get().add(charter, note)) {
            return false;
        }
        Charters.readableFind(server, charter).ifPresent(found -> sendAll(server, found.roster()));
        return true;
    }

    /**
     * The Notes the charter of {@code player} has found, in Note order, or those they found themselves when they are on no charter.
     * Empty, and logged once, while the saved charters, Notes or personal data are unreadable.
     */
    public static List<Identifier> foundFor(MinecraftServer server, UUID player) {
        Optional<NotesData> data = readableData(server);
        if (data.isEmpty()) {
            return List.of();
        }
        Optional<Charter> charter = Charters.readableCharterOf(server, player);
        Set<Identifier> found = charter.isPresent()
                ? data.get().found(charter.get().id())
                : HandbookProgress.readablePersonal(server)
                        .map(personal -> personal.notes(player))
                        .orElse(Set.of());
        return ALL.stream().filter(found::contains).toList();
    }

    /** The Notes data, or empty (logged once for each saved-data object) when the saved charters or the saved Notes are unreadable. */
    private static Optional<NotesData> readableData(MinecraftServer server) {
        if (!Charters.isReadable(server)) {
            return Optional.empty();
        }
        return Optional.of(NotesData.get(server)).filter(NotesData::isReadable);
    }

    private static void sendAll(MinecraftServer server, Iterable<UUID> players) {
        for (UUID id : players) {
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            if (online != null) {
                NotesSyncPayload.send(server, online);
            }
        }
    }
}
