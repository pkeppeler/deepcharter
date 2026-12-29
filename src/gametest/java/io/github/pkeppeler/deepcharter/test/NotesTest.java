package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.handbook.FindResult;
import io.github.pkeppeler.deepcharter.handbook.HandbookReadPayload;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.handbook.NotesData;
import io.github.pkeppeler.deepcharter.handbook.NotesSyncPayload;
import io.github.pkeppeler.deepcharter.handbook.OpenNotePayload;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ShippedNotes;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.SavedDataStorage;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #78: using a Note block files the Note for the whole charter, unread for each member; reading marks it for
 * the reader alone; a repeat adds nothing; and the saved format is versioned.
 */
public class NotesTest {
    private static final Identifier FIRST = Notes.id(1);
    private static final Identifier SECOND = Notes.id(2);
    private static final BlockPos BLOCK = new BlockPos(1, 1, 1);
    private static final String NOTE_USE = "deepcharter.handbook.note.use.";
    /** Ticks for a mock to read the overlay lines the server sent it. */
    private static final int MESSAGE_TICKS = 3;

    private static String uniqueName() {
        return "Notes " + UUID.randomUUID().toString().substring(0, 8);
    }

    private static void expectDone(GameTestHelper helper, Optional<CharterRefusal> refusal, String what) {
        if (refusal.isPresent()) {
            throw failure(helper, "%s should succeed, was refused: %s", what, refusal.get());
        }
    }

    /** A charter with {@code director} as Director and {@code crew} as its crew. */
    private static CharterId found(
            GameTestHelper helper, MinecraftServer server, ServerPlayer director, ServerPlayer... crew) {
        expectDone(helper, Charters.found(server, director.getUUID(), uniqueName()), "founding");
        Charter charter = Charters.charterOfOrThrow(server, director.getUUID()).orElseThrow();
        for (ServerPlayer member : crew) {
            join(helper, server, charter.id(), director, member);
        }
        return charter.id();
    }

    private static void join(
            GameTestHelper helper, MinecraftServer server, CharterId id, ServerPlayer director, ServerPlayer member) {
        expectDone(helper, Charters.apply(server, member.getUUID(), id), "applying");
        expectDone(helper, Charters.approve(server, director.getUUID(), member.getUUID()), "approving");
    }

    private static List<Identifier> notesOf(MinecraftServer server, ServerPlayer player) {
        return Notes.foundFor(server, player.getUUID());
    }

    /** Sends a read request for {@code entry}; whether {@code player} has it marked read afterwards. */
    private static boolean marks(MinecraftServer server, ServerPlayer player, Identifier entry) {
        HandbookReadPayload.handle(server, player, entry);
        return ReadMarks.isRead(player, entry);
    }

    /** Uses the Note block of {@code number} as {@code player} does: through the block, as the game calls it. */
    private static void use(GameTestHelper helper, ServerPlayer player, int number) {
        BlockPos pos = helper.absolutePos(BLOCK);
        helper.getLevel().setBlock(pos, NoteBlock.stateOf(number), 3);
        BlockState state = helper.getLevel().getBlockState(pos);
        state.useWithoutItem(
                helper.getLevel(), player, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    private static void expectNotes(
            GameTestHelper helper, MinecraftServer server, ServerPlayer player, List<Identifier> expected) {
        List<Identifier> actual = notesOf(server, player);
        if (!actual.equals(expected)) {
            throw failure(
                    helper,
                    "%s should have the notes %s, has %s",
                    player.getGameProfile().name(),
                    expected,
                    actual);
        }
    }

    private static void expectRead(GameTestHelper helper, ServerPlayer player, Identifier note, boolean expected) {
        if (ReadMarks.isRead(player, note) != expected) {
            throw failure(
                    helper,
                    "%s should be %s for %s",
                    note,
                    expected ? "read" : "unread",
                    player.getGameProfile().name());
        }
    }

    @GameTest
    public void usingANoteBlockFilesTheNoteForEveryMemberUnread(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        ServerPlayer crew = MockPlayers.join(helper, "Crew").player();
        ServerPlayer outsider = MockPlayers.join(helper, "Outsider").player();
        found(helper, server, director, crew);
        found(helper, server, outsider);

        use(helper, crew, 1);

        expectNotes(helper, server, director, List.of(FIRST));
        expectNotes(helper, server, crew, List.of(FIRST));
        expectNotes(helper, server, outsider, List.of());
        expectRead(helper, director, FIRST, false);
        expectRead(helper, crew, FIRST, false);
        helper.succeed();
    }

    @GameTest
    public void readingMarksTheNoteReadForTheReaderOnly(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        ServerPlayer crew = MockPlayers.join(helper, "Crew").player();
        found(helper, server, director, crew);
        use(helper, director, 1);

        HandbookReadPayload.handle(server, crew, FIRST);

        expectRead(helper, crew, FIRST, true);
        expectRead(helper, director, FIRST, false);
        helper.succeed();
    }

    @GameTest
    public void usingAFoundNoteAgainAddsNoDuplicateAndKeepsReadMarks(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        ServerPlayer crew = MockPlayers.join(helper, "Crew").player();
        found(helper, server, director, crew);
        use(helper, director, 1);
        HandbookReadPayload.handle(server, crew, FIRST);

        use(helper, crew, 1);
        use(helper, director, 1);
        FindResult again = Notes.find(director, FIRST);

        expectNotes(helper, server, director, List.of(FIRST));
        expectNotes(helper, server, crew, List.of(FIRST));
        if (again != FindResult.ALREADY_FOUND) {
            throw failure(helper, "finding a found Note again is ALREADY_FOUND, was %s", again);
        }
        expectRead(helper, crew, FIRST, true);
        expectRead(helper, director, FIRST, false);
        helper.succeed();
    }

    @GameTest
    public void aNoteWithNoTextOrUnreadableDataOpensNothing(GameTestHelper helper) {
        Identifier note = Notes.id(Notes.MAX_NUMBER);
        for (FindResult result : List.of(FindResult.UNKNOWN, FindResult.UNREADABLE)) {
            if (OpenNotePayload.after(result, note).isPresent()) {
                throw failure(helper, "%s should open nothing", result);
            }
        }
        helper.succeed();
    }

    @GameTest
    public void theOpenNotePayloadSurvivesTheWire(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
        OpenNotePayload.CODEC.encode(buf, new OpenNotePayload(SECOND));
        OpenNotePayload decoded = OpenNotePayload.CODEC.decode(buf);
        if (!decoded.note().equals(SECOND) || buf.isReadable()) {
            throw failure(helper, "the payload should round-trip to %s, was %s", SECOND, decoded);
        }
        helper.succeed();
    }

    @GameTest
    public void everyFindResultHasALineInTheLanguageFile(GameTestHelper helper) {
        for (FindResult result : FindResult.values()) {
            String key = "deepcharter.handbook.note.use." + result.name().toLowerCase(Locale.ROOT);
            if (!Language.getInstance().has(key)) {
                throw failure(helper, "%s has no line %s", result, key);
            }
        }
        helper.succeed();
    }

    @GameTest
    public void theNoteBlockOpensTheNoteForEveryResultThatHasOne(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer directorMock = MockPlayers.join(helper, "Director");
        MockPlayer lonerMock = MockPlayers.join(helper, "Loner");
        ServerPlayer director = directorMock.player();
        ServerPlayer loner = lonerMock.player();
        found(helper, server, director);
        List<Identifier> opened = new ArrayList<>();

        NoteBlock.use(director, FIRST, payload -> opened.add(payload.note()));
        List<Identifier> filed = notesOf(server, director);
        NoteBlock.use(director, FIRST, payload -> opened.add(payload.note()));
        NoteBlock.use(loner, SECOND, payload -> opened.add(payload.note()));
        if (!filed.equals(List.of(FIRST))
                || !notesOf(server, director).equals(filed)
                || !notesOf(server, loner).contains(SECOND)) {
            throw failure(
                    helper,
                    "the block files a found Note once, and a loner's in their own notes: %s, %s, %s",
                    filed,
                    notesOf(server, director),
                    notesOf(server, loner));
        }
        if (!opened.equals(List.of(FIRST, FIRST, SECOND))) {
            throw failure(helper, "the block should open FOUND, ALREADY_FOUND and NO_CHARTER, opened %s", opened);
        }
        NoteBlock.use(director, Notes.id(Notes.MAX_NUMBER), payload -> opened.add(payload.note()));
        if (opened.size() != 3 || !notesOf(server, director).equals(filed)) {
            throw failure(helper, "a blank page opens and files nothing: opened %s", opened);
        }
        // The overlay lines travel as packets, which a mock records on its next tick.
        helper.startSequence()
                .thenIdle(MESSAGE_TICKS)
                .thenExecute(() -> {
                    expectTold(helper, directorMock, List.of("found", "already_found", "unknown"));
                    expectTold(helper, lonerMock, List.of("no_charter"));
                })
                .thenSucceed();
    }

    /** The Note block's lines {@code mock} was told, in order: the result of each use. */
    private static void expectTold(GameTestHelper helper, MockPlayer mock, List<String> results) {
        List<String> told = mock.actionBarMessages().stream()
                .map(line -> line.getContents() instanceof TranslatableContents contents ? contents.getKey() : "")
                .filter(key -> key.startsWith(NOTE_USE))
                .map(key -> key.substring(NOTE_USE.length()))
                .toList();
        if (!told.equals(results)) {
            throw failure(
                    helper,
                    "%s should be told %s, was told %s",
                    mock.player().getName().getString(),
                    results,
                    told);
        }
    }

    @GameTest
    public void newCrewSeeTheCharterNotesUnreadAndALeaverLosesThem(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        ServerPlayer newcomer = MockPlayers.join(helper, "Newcomer").player();
        CharterId id = found(helper, server, director);
        use(helper, director, 1);
        use(helper, director, 2);
        expectNotes(helper, server, newcomer, List.of());

        join(helper, server, id, director, newcomer);

        expectNotes(helper, server, newcomer, List.of(FIRST, SECOND));
        expectRead(helper, newcomer, FIRST, false);
        expectRead(helper, newcomer, SECOND, false);

        expectDone(helper, Charters.leave(server, newcomer.getUUID()), "leaving");
        expectNotes(helper, server, newcomer, List.of());
        expectNotes(helper, server, director, List.of(FIRST, SECOND));
        helper.succeed();
    }

    @GameTest
    public void aNoteIsListedInNoteOrderWhateverOrderItWasFound(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        found(helper, server, director);

        use(helper, director, 2);
        use(helper, director, 1);

        expectNotes(helper, server, director, List.of(FIRST, SECOND));
        helper.succeed();
    }

    @GameTest
    public void aCharterKeepsItsNotesWhenItGoesDormant(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        CharterId id = found(helper, server, director);
        use(helper, director, 1);

        expectDone(helper, Charters.leave(server, director.getUUID()), "the last person leaving");

        if (!NotesData.get(server).found(id).equals(Set.of(FIRST))) {
            throw failure(helper, "a dormant charter keeps its Notes");
        }
        helper.succeed();
    }

    @GameTest
    public void theServerRefusesToMarkANoteTheCharterHasNotFound(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        ServerPlayer other = MockPlayers.join(helper, "Other").player();
        ServerPlayer loner = MockPlayers.join(helper, "Loner").player();
        found(helper, server, director);
        found(helper, server, other);
        use(helper, other, 1);

        boolean notFound = marks(server, director, FIRST);
        boolean noSuchNote = marks(server, other, Notes.id(Notes.MAX_NUMBER));
        boolean noCharter = marks(server, loner, FIRST);

        if (notFound || noSuchNote || noCharter) {
            throw failure(
                    helper,
                    "only a Note one's own charter found may be marked: notFound=%s noSuchNote=%s noCharter=%s",
                    notFound,
                    noSuchNote,
                    noCharter);
        }
        expectRead(helper, director, FIRST, false);
        expectRead(helper, other, Notes.id(Notes.MAX_NUMBER), false);
        expectRead(helper, loner, FIRST, false);
        helper.succeed();
    }

    @GameTest
    public void aNoteWithNoTextYetFilesNothing(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        found(helper, server, director);

        use(helper, director, Notes.MAX_NUMBER);
        FindResult result = Notes.find(director, Identifier.fromNamespaceAndPath("deepcharter", "note/n99"));

        if (result != FindResult.UNKNOWN) {
            throw failure(helper, "a Note that does not exist is UNKNOWN, was %s", result);
        }
        expectNotes(helper, server, director, List.of());
        helper.succeed();
    }

    @GameTest
    public void theNoteMappingIsPinned(GameTestHelper helper) {
        List<String> expectedIds = List.of(
                "deepcharter:note/n01",
                "deepcharter:note/n02",
                "deepcharter:note/n03",
                "deepcharter:note/n04",
                "deepcharter:note/n05",
                "deepcharter:note/n06",
                "deepcharter:note/n07",
                "deepcharter:note/n08",
                "deepcharter:note/n09",
                "deepcharter:note/n10",
                "deepcharter:note/n11",
                "deepcharter:note/n12",
                "deepcharter:note/n13",
                "deepcharter:note/n14",
                "deepcharter:note/n15",
                "deepcharter:note/n16",
                "deepcharter:note/n17",
                "deepcharter:note/n18",
                "deepcharter:note/n19",
                "deepcharter:note/n20",
                "deepcharter:note/n21");
        if (!Notes.id(1).toString().equals("deepcharter:note/n01")
                || !Notes.id(11).toString().equals("deepcharter:note/n11")) {
            throw failure(helper, "Notes.id(1) and Notes.id(11) changed: %s, %s", Notes.id(1), Notes.id(11));
        }
        if (!ShippedNotes.ids().stream().map(Identifier::toString).toList().equals(expectedIds)) {
            throw failure(helper, "ShippedNotes.ids() changed: %s", ShippedNotes.ids());
        }
        Collection<Integer> numbers = NoteBlock.NOTE.getPossibleValues();
        if (Collections.min(numbers) != 1
                || Collections.max(numbers) != 29
                || numbers.size() != 29
                || Notes.MAX_NUMBER != 29) {
            throw failure(helper, "the Note block range changed: %s, MAX_NUMBER %s", numbers, Notes.MAX_NUMBER);
        }
        String prayerCard = Language.getInstance().getOrDefault(Notes.titleKey(Notes.id(7)));
        String log = Language.getInstance().getOrDefault(Notes.titleKey(Notes.id(10)));
        if (!prayerCard.equals("Prayer card") || !log.equals("Ines's log")) {
            throw failure(helper, "N07 and N10 titles changed: %s, %s", prayerCard, log);
        }
        helper.succeed();
    }

    @GameTest
    public void everyShippedNoteHasATitleAndATextInTheLanguageFile(GameTestHelper helper) {
        List<Identifier> all = ShippedNotes.ids();
        if (all.size() != 21) {
            throw failure(helper, "the script's Notes of layers 1 to 5 are 21, found %s", all.size());
        }
        for (Identifier note : all) {
            String title = Notes.titleKey(note);
            String text = Notes.textKey(note);
            if (!Language.getInstance().has(title) || !Language.getInstance().has(text)) {
                throw failure(helper, "%s needs the lang keys %s and %s", note, title, text);
            }
        }
        helper.succeed();
    }

    @GameTest
    public void theSyncListsTheNotesOfTheReceiversCharterOnly(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        ServerPlayer outsider = MockPlayers.join(helper, "Outsider").player();
        found(helper, server, director);
        use(helper, director, 2);
        use(helper, director, 1);

        if (!NotesSyncPayload.of(server, director.getUUID()).found().equals(List.of(FIRST, SECOND))) {
            throw failure(helper, "the charter's Notes go to a member in Note order");
        }
        if (!NotesSyncPayload.of(server, outsider.getUUID()).found().isEmpty()) {
            throw failure(helper, "a player on no charter is sent no Notes");
        }
        helper.succeed();
    }

    @GameTest
    public void unreadableNotesNeverThrowFromAUseAJoinOrASync(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = MockPlayers.join(helper, "Reader").player();
        found(helper, server, player);
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put("use", () -> {
            FindResult result = Notes.find(player, FIRST);
            if (result != FindResult.UNREADABLE) {
                throw failure(helper, "finding with unreadable notes is UNREADABLE, was %s", result);
            }
        });
        paths.put("sync", () -> NotesSyncPayload.send(server, player));
        paths.put("read request", () -> {
            if (!notesOf(server, player).isEmpty() || marks(server, player, FIRST)) {
                throw failure(helper, "unreadable notes read as empty and mark nothing");
            }
        });
        UnreadableChecks.assertSavedDataNoThrow(helper, "notes", server, NotesData.TYPE, paths);
        helper.succeed();
    }

    /**
     * Guards the datafixer type of {@link NotesData#TYPE}: a file saved by an older Minecraft goes through the real fixer on load and
     * must come out unchanged. Keep it green on every Minecraft bump.
     */
    @GameTest
    public void aNotesFileFromAnOlderMinecraftLoadsUnchanged(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        int olderDataVersion = 4000;
        Path dir = tempDir();
        try {
            CharterId id = CharterId.random();
            try (SavedDataStorage first = storage(server, dir)) {
                first.computeIfAbsent(NotesData.TYPE).add(id, FIRST);
                first.saveAndJoin();
            }
            Path file = savedFile(dir);
            CompoundTag stamped = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            if (NbtUtils.getDataVersion(stamped) <= olderDataVersion) {
                throw failure(
                        helper,
                        "the test needs a saved DataVersion above %s, got %s",
                        olderDataVersion,
                        NbtUtils.getDataVersion(stamped));
            }
            Tag savedBody = Objects.requireNonNull(stamped.get("data"), "the stamped save has no data tag");
            NbtIo.writeCompressed(NbtUtils.addDataVersion(stamped, olderDataVersion), file);

            try (SavedDataStorage second = storage(server, dir)) {
                NotesData loaded = second.computeIfAbsent(NotesData.TYPE);
                Tag reloaded =
                        NotesData.CODEC.encodeStart(NbtOps.INSTANCE, loaded).getOrThrow();
                if (!reloaded.equals(savedBody) || !loaded.found(id).equals(Set.of(FIRST))) {
                    throw failure(helper, "the fixer changed the notes data: saved %s, loaded %s", savedBody, reloaded);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deleteTree(dir);
        }
        helper.succeed();
    }

    private static SavedDataStorage storage(MinecraftServer server, Path dir) {
        return new SavedDataStorage(dir, server.getFixerUpper(), server.registryAccess());
    }

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("notes-saved-data");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Path savedFile(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(path -> path.toString().endsWith(".dat"))
                    .findFirst()
                    .orElseThrow();
        }
    }

    private static void deleteTree(Path dir) {
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
