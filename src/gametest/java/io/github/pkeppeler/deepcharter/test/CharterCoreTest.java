package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterBooks;
import io.github.pkeppeler.deepcharter.charter.CharterCommands;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.CharterTuning;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.level.storage.SavedDataStorage;

/**
 * Server GameTests for #52: two mock players found, join and leave a charter, the charter survives a restart of the saved data,
 * an overdraft is refused, and the succession, dormancy and one-charter-per-player rules hold.
 */
public class CharterCoreTest {
    private static String uniqueName() {
        return "Test " + UUID.randomUUID().toString().substring(0, 8);
    }

    private static void expectDone(GameTestHelper helper, Optional<CharterRefusal> refusal, String what) {
        if (refusal.isPresent()) {
            throw failure(helper, "%s should succeed, was refused: %s", what, refusal.get());
        }
    }

    private static void expectRefused(
            GameTestHelper helper, CharterRefusal expected, Optional<CharterRefusal> actual, String what) {
        if (!actual.equals(Optional.of(expected))) {
            throw failure(helper, "%s should be refused with %s, got %s", what, expected, actual);
        }
    }

    /** A charter with the Director and the given crew, joined in that order. */
    private static CharterId crewed(GameTestHelper helper, CharterData data, UUID director, UUID... crew) {
        CharterId id = CharterId.random();
        expectDone(helper, data.found(director, uniqueName(), id), "found");
        for (UUID member : crew) {
            expectDone(helper, data.apply(member, id), "apply");
            expectDone(helper, data.approve(director, member), "approve");
        }
        return id;
    }

    @GameTest
    public void twoPlayersFoundJoinAndLeave(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "Director");
        MockPlayer crew = MockPlayers.join(helper, "Crew");
        UUID directorId = director.player().getUUID();
        UUID crewId = crew.player().getUUID();

        expectDone(helper, Charters.found(server, directorId, uniqueName()), "founding");
        Charter founded = Charters.charterOfOrThrow(server, directorId).orElseThrow();
        if (!founded.director().equals(Optional.of(directorId))
                || !founded.crew().isEmpty()
                || founded.account() != 0) {
            throw failure(
                    helper, "a new charter has its founder as Director, no crew and an empty account: %s", founded);
        }

        expectDone(helper, Charters.apply(server, crewId, founded.id()), "applying");
        if (Charters.charterOfOrThrow(server, crewId).isPresent()
                || !Charters.findOrThrow(server, founded.id())
                        .orElseThrow()
                        .applications()
                        .equals(List.of(crewId))) {
            throw failure(helper, "an application is pending, not a membership");
        }
        expectDone(helper, Charters.approve(server, directorId, crewId), "approving");
        Charter joined = Charters.charterOfOrThrow(server, crewId).orElseThrow();
        if (!joined.id().equals(founded.id())
                || !joined.crew().equals(List.of(crewId))
                || !joined.applications().isEmpty()) {
            throw failure(helper, "the applicant should now be crew: %s", joined);
        }

        expectDone(helper, Charters.leave(server, crewId), "the crew leaving");
        if (Charters.charterOfOrThrow(server, crewId).isPresent()
                || !Charters.findOrThrow(server, founded.id())
                        .orElseThrow()
                        .crew()
                        .isEmpty()) {
            throw failure(helper, "the crew member should be gone");
        }
        helper.succeed();
    }

    @GameTest
    public void theCharterSurvivesARestart(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID director = UUID.randomUUID();
        UUID crew = UUID.randomUUID();
        CharterId id;
        Path dir = tempDir();
        try {
            try (SavedDataStorage first = storage(server, dir)) {
                CharterData data = first.computeIfAbsent(CharterData.TYPE);
                id = crewed(helper, data, director, crew);
                expectDone(helper, CharterBooks.deposit(data, id, 750), "depositing");
                expectDone(helper, data.recordDeepestPoint(id, 312), "recording depth");
                first.saveAndJoin();
            }
            try (SavedDataStorage second = storage(server, dir)) {
                Charter loaded = second.computeIfAbsent(CharterData.TYPE)
                        .find(id)
                        .orElseThrow(() -> failure(helper, "the charter should have been saved"));
                if (!loaded.director().equals(Optional.of(director))
                        || !loaded.crew().equals(List.of(crew))
                        || loaded.account() != 750
                        || loaded.deepestPoint() != 312) {
                    throw failure(helper, "the charter should load as it was saved: %s", loaded);
                }
            }
        } finally {
            deleteTree(dir);
        }
        helper.succeed();
    }

    /**
     * Guards the datafixer type of {@link CharterData#TYPE}: a file saved by an older Minecraft goes through the real fixer on
     * load and must come out unchanged. Keep it green on every Minecraft bump.
     */
    @GameTest
    public void aFileFromAnOlderMinecraftLoadsUnchanged(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        int olderDataVersion = 4000;
        Path dir = tempDir();
        try {
            CharterId id;
            try (SavedDataStorage first = storage(server, dir)) {
                CharterData data = first.computeIfAbsent(CharterData.TYPE);
                id = crewed(helper, data, UUID.randomUUID(), UUID.randomUUID());
                expectDone(helper, CharterBooks.deposit(data, id, 99), "depositing");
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
                CharterData loaded = second.computeIfAbsent(CharterData.TYPE);
                Tag reloaded =
                        CharterData.CODEC.encodeStart(NbtOps.INSTANCE, loaded).getOrThrow();
                if (!reloaded.equals(savedBody) || loaded.find(id).isEmpty()) {
                    throw failure(
                            helper, "the fixer changed the charter data: saved %s, loaded %s", savedBody, reloaded);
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
            return Files.createTempDirectory("charter-saved-data");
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

    @GameTest
    public void anOverdraftIsRefusedAndLeavesTheAccountAlone(GameTestHelper helper) {
        CharterData data = new CharterData();
        CharterId id = crewed(helper, data, UUID.randomUUID());
        expectDone(helper, CharterBooks.deposit(data, id, 100), "depositing");

        expectRefused(
                helper,
                CharterRefusal.INSUFFICIENT_FUNDS,
                CharterBooks.spend(data, id, 101),
                "spending more than the balance");
        if (data.find(id).orElseThrow().account() != 100) {
            throw failure(helper, "a refused overdraft must not change the balance");
        }
        expectDone(helper, CharterBooks.spend(data, id, 100), "spending the whole balance");
        expectRefused(
                helper,
                CharterRefusal.INSUFFICIENT_FUNDS,
                CharterBooks.spend(data, id, 1),
                "spending from an empty account");
        expectRefused(helper, CharterRefusal.INVALID_AMOUNT, CharterBooks.spend(data, id, 0), "spending nothing");
        expectRefused(
                helper, CharterRefusal.INVALID_AMOUNT, CharterBooks.spend(data, id, -5), "spending a negative amount");
        expectRefused(
                helper,
                CharterRefusal.INVALID_AMOUNT,
                CharterBooks.deposit(data, id, -5),
                "depositing a negative amount");
        if (data.find(id).orElseThrow().account() != 0) {
            throw failure(helper, "the account should be empty, not negative");
        }
        helper.succeed();
    }

    @GameTest
    public void aDepositThatOverflowsTheAccountIsRefused(GameTestHelper helper) {
        CharterData data = new CharterData();
        CharterId id = crewed(helper, data, UUID.randomUUID());
        expectDone(helper, CharterBooks.deposit(data, id, Long.MAX_VALUE), "filling the account");

        expectRefused(
                helper,
                CharterRefusal.ACCOUNT_FULL,
                CharterBooks.deposit(data, id, 1),
                "depositing into a full account");
        if (data.find(id).orElseThrow().account() != Long.MAX_VALUE) {
            throw failure(helper, "a refused deposit must not change the balance");
        }
        helper.succeed();
    }

    @GameTest
    public void theLongestServingCrewTakesOverWhenTheDirectorLeaves(GameTestHelper helper) {
        CharterData data = new CharterData();
        UUID director = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        CharterId id = crewed(helper, data, director, first, second);

        expectDone(helper, data.leave(director), "the Director leaving");
        Charter after = data.find(id).orElseThrow();
        if (!after.director().equals(Optional.of(first)) || !after.crew().equals(List.of(second)) || after.dormant()) {
            throw failure(helper, "the longest-serving crew member should be Director: %s", after);
        }
        if (data.charterOf(director).isPresent()) {
            throw failure(helper, "the old Director should be off the charter");
        }
        helper.succeed();
    }

    @GameTest
    public void anEmptyCharterGoesDormantAndKeepsItsAccount(GameTestHelper helper) {
        CharterData data = new CharterData();
        UUID director = UUID.randomUUID();
        UUID applicant = UUID.randomUUID();
        CharterId id = crewed(helper, data, director);
        expectDone(helper, CharterBooks.deposit(data, id, 40), "depositing");
        expectDone(helper, data.apply(applicant, id), "applying");

        expectDone(helper, data.leave(director), "the last person leaving");
        Charter dormant = data.find(id).orElseThrow();
        if (!dormant.dormant()
                || dormant.account() != 40
                || !dormant.applications().isEmpty()) {
            throw failure(
                    helper, "an empty charter is dormant, keeps its account and drops its applications: %s", dormant);
        }
        expectRefused(
                helper, CharterRefusal.CHARTER_DORMANT, data.apply(applicant, id), "applying to a dormant charter");
        helper.succeed();
    }

    /** The Director and one crew member, both of whom then leave: the charter is dormant and both are its former members. */
    private static CharterId dormantWithFormerMembers(
            GameTestHelper helper, CharterData data, UUID director, UUID crew) {
        CharterId id = crewed(helper, data, director, crew);
        expectDone(helper, data.leave(director), "the Director leaving");
        expectDone(helper, data.leave(crew), "the last person leaving");
        return id;
    }

    @GameTest
    public void aFormerMemberRevivesADormantCharterAndBecomesItsDirector(GameTestHelper helper) {
        CharterData data = new CharterData();
        UUID director = UUID.randomUUID();
        UUID crew = UUID.randomUUID();
        UUID applicant = UUID.randomUUID();
        CharterId id = crewed(helper, data, director, crew);
        expectDone(helper, CharterBooks.deposit(data, id, 40), "depositing");
        expectDone(helper, data.recordDeepestPoint(id, 120), "recording depth");
        String name = data.find(id).orElseThrow().name();

        expectRefused(
                helper,
                CharterRefusal.NOT_DORMANT,
                data.revive(director, id),
                "reviving a charter that has a Director");
        expectDone(helper, data.leave(director), "the Director leaving");
        expectDone(helper, data.leave(crew), "the last person leaving");
        expectRefused(
                helper, CharterRefusal.NO_SUCH_CHARTER, data.revive(director, CharterId.random()), "reviving nothing");
        CharterId other = crewed(helper, data, director);
        expectRefused(
                helper,
                CharterRefusal.ALREADY_ON_A_CHARTER,
                data.revive(director, id),
                "reviving as the Director of another charter");
        expectDone(helper, data.leave(director), "leaving the other charter");

        expectDone(helper, data.revive(crew, id), "a former crew member reviving");
        Charter revived = data.find(id).orElseThrow();
        if (!revived.director().equals(Optional.of(crew))
                || !revived.crew().isEmpty()
                || !revived.applications().isEmpty()
                || !revived.name().equals(name)
                || revived.account() != 40
                || revived.deepestPoint() != 120) {
            throw failure(
                    helper,
                    "the reviver should be Director of the same charter with its account and depth: %s",
                    revived);
        }
        if (revived.formerMember(crew) || !revived.formerMember(director)) {
            throw failure(
                    helper,
                    "the reviver stops being former and the other former member stays: %s",
                    revived.formerMembers());
        }
        if (!data.find(other).orElseThrow().dormant()) {
            throw failure(helper, "the other charter is untouched");
        }
        expectDone(helper, data.apply(applicant, id), "applying to the revived charter");
        expectDone(helper, data.approve(crew, applicant), "the new Director approving");
        helper.succeed();
    }

    @GameTest
    public void aPlayerWhoWasNeverAMemberCannotReviveAndNothingChanges(GameTestHelper helper) {
        CharterData data = new CharterData();
        UUID director = UUID.randomUUID();
        UUID crew = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        UUID withdrawn = UUID.randomUUID();
        CharterId id = crewed(helper, data, director, crew);
        expectDone(helper, data.apply(withdrawn, id), "applying");
        expectDone(helper, data.leave(withdrawn), "withdrawing the application");
        expectDone(helper, data.leave(director), "the Director leaving");
        expectDone(helper, data.leave(crew), "the last person leaving");
        Charter before = data.find(id).orElseThrow();

        expectRefused(helper, CharterRefusal.NOT_A_FORMER_MEMBER, data.revive(stranger, id), "a stranger reviving");
        expectRefused(
                helper,
                CharterRefusal.NOT_A_FORMER_MEMBER,
                data.revive(withdrawn, id),
                "a withdrawn applicant reviving");
        if (!data.find(id).orElseThrow().equals(before)) {
            throw failure(helper, "a refused revival changes nothing, got %s", data.find(id));
        }
        expectDone(helper, data.reviveAsOperator(stranger, id), "an operator reviving for a stranger");
        if (!data.find(id).orElseThrow().isDirector(stranger)) {
            throw failure(helper, "the operator's revival makes the player Director");
        }
        helper.succeed();
    }

    @GameTest
    public void formerMembersAreKeptInOrderAndStopWhenTheyRejoin(GameTestHelper helper) {
        CharterData data = new CharterData();
        UUID director = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        CharterId id = crewed(helper, data, director, first, second);
        expectDone(helper, data.leave(first), "crew leaving");
        expectDone(helper, data.leave(director), "the Director leaving");
        if (!data.find(id).orElseThrow().formerMembers().equals(List.of(first, director))) {
            throw failure(
                    helper,
                    "former members in the order they left, got %s",
                    data.find(id).orElseThrow().formerMembers());
        }
        expectDone(helper, data.apply(first, id), "a former member applying");
        expectDone(helper, data.approve(second, first), "the Director approving");
        if (!data.find(id).orElseThrow().formerMembers().equals(List.of(director))) {
            throw failure(
                    helper,
                    "a player who rejoins is no longer former, got %s",
                    data.find(id).orElseThrow().formerMembers());
        }
        helper.succeed();
    }

    @GameTest
    public void aCharterListingAPlayerAsFormerAndOnTheRosterIsRejected(GameTestHelper helper) {
        UUID player = UUID.randomUUID();
        boolean threw = false;
        try {
            new Charter(
                    CharterId.random(),
                    "Doubled",
                    Optional.of(player),
                    List.of(),
                    List.of(),
                    List.of(player),
                    0,
                    0,
                    false,
                    true,
                    0);
        } catch (IllegalArgumentException e) {
            threw = String.valueOf(e.getMessage()).contains("former member");
        }
        if (!threw) {
            throw failure(helper, "a former member on the roster should be rejected");
        }
        helper.succeed();
    }

    /** Saved version 1 kept no former members. */
    private static CompoundTag versionOne(CharterId id, UUID director, boolean dormant) {
        CompoundTag charter = new CompoundTag();
        charter.put("id", CharterId.CODEC.encodeStart(NbtOps.INSTANCE, id).getOrThrow());
        charter.putString("name", "Old Charter");
        if (!dormant) {
            charter.put(
                    "director",
                    UUIDUtil.CODEC.encodeStart(NbtOps.INSTANCE, director).getOrThrow());
        }
        charter.put("crew", new ListTag());
        charter.put("applications", new ListTag());
        charter.putLong("account", 300);
        charter.putInt("deepest_point", 50);
        ListTag charters = new ListTag();
        charters.add(charter);
        CompoundTag saved = new CompoundTag();
        saved.putInt("version", 1);
        saved.put("charters", charters);
        return saved;
    }

    @GameTest
    public void aVersionOneWorldLoadsWithNoFormerMembersAndOnlyAnOperatorRevivesItsDormantCharters(
            GameTestHelper helper) {
        CharterId id = CharterId.random();
        UUID oldDirector = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        CharterData data = CharterData.CODEC
                .parse(NbtOps.INSTANCE, versionOne(id, oldDirector, true))
                .getOrThrow();
        if (!data.isReadable()) {
            throw failure(helper, "version 1 is still read");
        }
        Charter old = data.find(id).orElseThrow();
        if (!old.dormant() || !old.formerMembers().isEmpty() || old.account() != 300 || old.deepestPoint() != 50) {
            throw failure(helper, "a version 1 charter keeps everything and starts with no former members: %s", old);
        }
        expectRefused(
                helper,
                CharterRefusal.NOT_A_FORMER_MEMBER,
                data.revive(oldDirector, id),
                "the old Director, who is not known to be one");
        Tag written = CharterData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        if (!(written instanceof CompoundTag compound) || compound.getIntOr("version", 0) != CharterData.VERSION) {
            throw failure(helper, "the data is written back as version %s, got %s", CharterData.VERSION, written);
        }
        expectDone(helper, data.reviveAsOperator(stranger, id), "the operator reviving an old dormant charter");
        helper.succeed();
    }

    @GameTest
    public void aVersionTwoWorldLoadsWithOutpostsClosedAndSharingSurvivesASaveAndALoad(GameTestHelper helper) {
        CharterId id = CharterId.random();
        UUID director = UUID.randomUUID();
        CompoundTag two = versionOne(id, director, false);
        two.putInt("version", 2);
        CharterData data = CharterData.CODEC.parse(NbtOps.INSTANCE, two).getOrThrow();
        if (!data.isReadable() || data.find(id).orElseThrow().outpostsShared()) {
            throw failure(helper, "version 2 is still read, with the outposts closed");
        }
        expectDone(helper, data.setOutpostsShared(director, true), "the Director opening the outposts");
        Tag written = CharterData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        if (!(written instanceof CompoundTag compound) || compound.getIntOr("version", 0) != CharterData.VERSION) {
            throw failure(helper, "the data is written back as the current version, got %s", written);
        }
        CharterData loaded = CharterData.CODEC.parse(NbtOps.INSTANCE, written).getOrThrow();
        if (!loaded.find(id).orElseThrow().outpostsShared()) {
            throw failure(helper, "the open setting should survive a save and a load");
        }
        UUID crew = UUID.randomUUID();
        expectDone(helper, loaded.apply(crew, id), "applying");
        expectDone(helper, loaded.approve(director, crew), "approving");
        expectRefused(
                helper,
                CharterRefusal.NOT_THE_DIRECTOR,
                loaded.setOutpostsShared(crew, false),
                "a crew member closing the outposts");
        expectRefused(
                helper,
                CharterRefusal.NOT_THE_DIRECTOR,
                loaded.setOutpostsShared(UUID.randomUUID(), false),
                "a stranger closing the outposts");
        if (!loaded.find(id).orElseThrow().outpostsShared()) {
            throw failure(helper, "a refused change leaves the setting as it was");
        }
        helper.succeed();
    }

    @GameTest
    public void aCharterSavedBeforeApprovalCouldBeTurnedOffKeepsAskingUntilItsDirectorOpensIt(GameTestHelper helper) {
        CharterId id = CharterId.random();
        UUID director = UUID.randomUUID();
        CompoundTag three = versionOne(id, director, false);
        three.putInt("version", 3);
        CharterData data = CharterData.CODEC.parse(NbtOps.INSTANCE, three).getOrThrow();
        if (!data.isReadable() || data.find(id).orElseThrow().open()) {
            throw failure(helper, "version 3 is still read, asking for approval");
        }
        UUID early = UUID.randomUUID();
        expectDone(helper, data.signOn(early, id), "asking to join an old charter");
        if (!data.find(id).orElseThrow().applications().equals(List.of(early))) {
            throw failure(helper, "an old charter takes an application, got %s", data.find(id));
        }
        CharterData closed = reload(data);
        if (closed.find(id).orElseThrow().open()) {
            throw failure(helper, "approval stays on through a save and a load");
        }
        expectDone(helper, closed.setOpen(director, true), "the Director opening it");
        CharterData open = reload(closed);
        Charter charter = open.find(id).orElseThrow();
        if (!charter.open() || !charter.crew().equals(List.of(early))) {
            throw failure(
                    helper, "the open setting and the signed-on applicant survive a save and a load: %s", charter);
        }
        UUID late = UUID.randomUUID();
        expectDone(helper, open.signOn(late, id), "joining the opened charter");
        if (!open.find(id).orElseThrow().crew().equals(List.of(early, late))) {
            throw failure(helper, "an open charter signs a player on at once, got %s", open.find(id));
        }
        helper.succeed();
    }

    @GameTest
    public void approvalStaysOnThroughEveryOtherChangeToACharter(GameTestHelper helper) {
        CharterData data = new CharterData();
        UUID director = UUID.randomUUID();
        UUID crew = UUID.randomUUID();
        CharterId id = CharterId.random();
        expectDone(helper, data.found(director, uniqueName(), id), "founding");
        expectDone(helper, data.setOpen(director, false), "turning approval on");
        expectDone(helper, data.apply(crew, id), "applying");
        expectDone(helper, data.approve(director, crew), "approving");
        expectStillAsking(helper, data, id, "an approval");
        expectDone(helper, CharterBooks.deposit(data, id, 10), "a deposit");
        expectStillAsking(helper, data, id, "a deposit");
        expectDone(helper, CharterBooks.spend(data, id, 5), "a spend");
        expectDone(helper, data.recordDeepestPoint(id, 7), "a new deepest point");
        expectDone(helper, data.setOutpostsShared(director, true), "sharing the outposts");
        expectStillAsking(helper, data, id, "a spend, a depth and the outpost setting");
        expectDone(helper, data.leave(director), "the Director leaving with crew");
        expectStillAsking(helper, data, id, "the Director leaving");
        expectDone(helper, data.leave(crew), "the last member leaving");
        expectStillAsking(helper, data, id, "going dormant");
        expectDone(helper, data.revive(director, id), "reviving");
        expectStillAsking(helper, data, id, "a revival");
        helper.succeed();
    }

    private static void expectStillAsking(GameTestHelper helper, CharterData data, CharterId id, String what) {
        if (data.find(id).orElseThrow().open()) {
            throw failure(helper, "approval should stay on through %s", what);
        }
    }

    private static CharterData reload(CharterData data) {
        Tag written = CharterData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        return CharterData.CODEC.parse(NbtOps.INSTANCE, written).getOrThrow();
    }

    @GameTest
    public void aVersionOneLiveCharterRecordsFormerMembersFromNowOn(GameTestHelper helper) {
        CharterId id = CharterId.random();
        UUID director = UUID.randomUUID();
        CharterData data = CharterData.CODEC
                .parse(NbtOps.INSTANCE, versionOne(id, director, false))
                .getOrThrow();
        expectDone(helper, data.leave(director), "the old Director leaving");
        expectDone(helper, data.revive(director, id), "the old Director, now a former member, reviving");
        helper.succeed();
    }

    @GameTest
    public void formerMembersSurviveASaveAndALoad(GameTestHelper helper) {
        CharterData data = new CharterData();
        UUID director = UUID.randomUUID();
        UUID crew = UUID.randomUUID();
        CharterId id = dormantWithFormerMembers(helper, data, director, crew);
        Tag written = CharterData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        CharterData loaded = CharterData.CODEC.parse(NbtOps.INSTANCE, written).getOrThrow();
        if (!loaded.find(id).orElseThrow().formerMembers().equals(List.of(director, crew))) {
            throw failure(
                    helper,
                    "former members survive a save and load, got %s",
                    loaded.find(id).orElseThrow().formerMembers());
        }
        helper.succeed();
    }

    @GameTest
    public void revivingTellsListenersAndTheNewDirector(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer first = MockPlayers.join(helper, "ReviveFirst");
        MockPlayer second = MockPlayers.join(helper, "ReviveSecond");
        String name = uniqueName();
        List<String> seen = new ArrayList<>();
        CharterId[] mine = new CharterId[1];
        // Fabric events cannot be unregistered, so the listener holds the id, never the mock (#698).
        UUID firstId = first.player().getUUID();
        CharterEvents.REVIVED.register((s, charter, director) -> {
            if (charter.id().equals(mine[0])) {
                seen.add("revived " + director.equals(firstId) + " "
                        + charter.director().equals(Optional.of(director)));
            }
        });
        try {
            expectDone(helper, Charters.found(server, first.player().getUUID(), name), "found");
            mine[0] = Charters.findByName(server, name).orElseThrow().id();
            expectRefused(
                    helper,
                    CharterRefusal.NOT_DORMANT,
                    Charters.revive(server, first.player().getUUID(), mine[0]),
                    "reviving a live charter");
            expectDone(helper, Charters.leave(server, first.player().getUUID()), "leave");
            expectRefused(
                    helper,
                    CharterRefusal.NOT_A_FORMER_MEMBER,
                    Charters.revive(server, second.player().getUUID(), mine[0]),
                    "a stranger reviving");
            if (!seen.isEmpty()) {
                throw failure(helper, "a refused revival fires no event: %s", seen);
            }
            expectDone(helper, Charters.revive(server, first.player().getUUID(), mine[0]), "revive");
            if (!seen.equals(List.of("revived true true"))) {
                throw failure(helper, "exactly one revived event, after the change: %s", seen);
            }
            if (!Charters.charterOfOrThrow(server, first.player().getUUID())
                    .orElseThrow()
                    .id()
                    .equals(mine[0])) {
                throw failure(helper, "the reviver should be on the charter");
            }
            helper.succeed();
        } finally {
            first.leave();
            second.leave();
        }
    }

    /** The command is the operator's override (ADR 0026): the reviver was never a member, and the command revives for them anyway. */
    @GameTest
    public void theReviveCommandAnswersInChat(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "CmdReviveOld");
        MockPlayer reviver = MockPlayers.join(helper, "CmdReviveNew");
        String name = uniqueName();
        try {
            run(server, director, "found \"" + name + "\"");
            List<Component> live = run(server, reviver, LevelBasedPermissionSet.GAMEMASTER, "revive \"" + name + "\"");
            if (live.stream().noneMatch(message -> message.contains(CharterRefusal.NOT_DORMANT.message()))) {
                throw failure(
                        helper, "reviving a live charter should say %s, got %s", CharterRefusal.NOT_DORMANT, live);
            }
            List<Component> missing =
                    run(server, reviver, LevelBasedPermissionSet.GAMEMASTER, "revive \"" + name + " nowhere\"");
            if (missing.stream().noneMatch(message -> message.contains(CharterRefusal.NO_SUCH_CHARTER.message()))) {
                throw failure(
                        helper, "reviving nothing should say %s, got %s", CharterRefusal.NO_SUCH_CHARTER, missing);
            }
            run(server, director, "leave");
            List<Component> done = run(
                    server,
                    reviver,
                    LevelBasedPermissionSet.GAMEMASTER,
                    "revive \"" + name.toUpperCase(Locale.ROOT) + "\"");
            if (done.stream()
                    .noneMatch(message ->
                            message.contains(Component.translatable("deepcharter.charter.revive.success", name)))) {
                throw failure(helper, "the success reply should name the charter, got %s", done);
            }
            Charter revived = Charters.charterOfOrThrow(server, reviver.player().getUUID())
                    .orElseThrow();
            if (!revived.name().equals(name)
                    || !revived.isDirector(reviver.player().getUUID())) {
                throw failure(helper, "the command should make the player Director of %s: %s", name, revived);
            }
            helper.succeed();
        } finally {
            director.leave();
            reviver.leave();
        }
    }

    @GameTest
    public void thePeopleRulesHold(GameTestHelper helper) {
        CharterData data = new CharterData();
        UUID director = UUID.randomUUID();
        UUID crew = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        CharterId id = CharterId.random();
        String name = uniqueName();
        expectDone(helper, data.found(director, name, id), "founding");

        expectRefused(
                helper,
                CharterRefusal.ALREADY_ON_A_CHARTER,
                data.found(director, uniqueName(), CharterId.random()),
                "founding twice");
        expectRefused(
                helper,
                CharterRefusal.NAME_TAKEN,
                data.found(stranger, name.toUpperCase(Locale.ROOT), CharterId.random()),
                "reusing a name");
        expectRefused(
                helper, CharterRefusal.INVALID_NAME, data.found(stranger, "   ", CharterId.random()), "a blank name");
        expectRefused(
                helper,
                CharterRefusal.INVALID_NAME,
                data.found(stranger, "x".repeat(CharterTuning.DEFAULT.maxNameLength() + 1), CharterId.random()),
                "a long name");
        expectRefused(
                helper,
                CharterRefusal.NO_SUCH_CHARTER,
                data.apply(stranger, CharterId.random()),
                "applying to nothing");
        expectRefused(helper, CharterRefusal.ALREADY_ON_A_CHARTER, data.apply(director, id), "the Director applying");

        expectDone(helper, data.apply(crew, id), "applying");
        expectRefused(helper, CharterRefusal.ALREADY_APPLIED, data.apply(crew, id), "applying twice");
        expectRefused(helper, CharterRefusal.NOT_THE_DIRECTOR, data.approve(stranger, crew), "a stranger approving");
        expectRefused(helper, CharterRefusal.NO_APPLICATION, data.approve(director, stranger), "approving nobody");
        expectDone(helper, data.deny(director, crew), "denying");
        expectRefused(
                helper, CharterRefusal.NO_APPLICATION, data.approve(director, crew), "approving a denied application");

        expectDone(helper, data.apply(crew, id), "applying again");
        expectDone(helper, data.leave(crew), "withdrawing an application");
        if (!data.find(id).orElseThrow().applications().isEmpty()) {
            throw failure(helper, "a withdrawn application should be gone");
        }
        expectRefused(helper, CharterRefusal.NOT_ON_A_CHARTER, data.leave(stranger), "leaving without a charter");
        helper.succeed();
    }

    @GameTest
    public void foundingWithAnIdThatExistsThrowsAndKeepsTheCharter(GameTestHelper helper) {
        CharterData data = new CharterData();
        CharterId id = CharterId.random();
        expectDone(helper, data.found(UUID.randomUUID(), uniqueName(), id), "founding");
        boolean threw = false;
        try {
            data.found(UUID.randomUUID(), uniqueName(), id);
        } catch (IllegalArgumentException e) {
            threw = String.valueOf(e.getMessage()).contains("already exists");
        }
        if (!threw) {
            throw failure(helper, "founding with an id that exists should throw and say so");
        }
        if (data.all().size() != 1) {
            throw failure(helper, "the refused founding must change nothing, got %s", data.all());
        }
        helper.succeed();
    }

    @GameTest
    public void dataOfAnotherVersionIsKeptAndFailsLoud(GameTestHelper helper) {
        CompoundTag future = new CompoundTag();
        future.putInt("version", CharterData.VERSION + 1);
        future.putString("shape", "from a newer build");

        CharterData data = CharterData.CODEC.parse(NbtOps.INSTANCE, future).getOrThrow();
        boolean threw = false;
        try {
            data.find(CharterId.random());
        } catch (IllegalStateException e) {
            threw = String.valueOf(e.getMessage()).contains(Integer.toString(CharterData.VERSION + 1));
        }
        if (!threw) {
            throw failure(helper, "using unreadable charter data should throw and name its version");
        }
        Tag written = CharterData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        if (!future.equals(written)) {
            throw failure(helper, "unreadable data must be written back unchanged, got %s", written);
        }
        helper.succeed();
    }

    @GameTest
    public void eventsFireForEachChange(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID director = UUID.randomUUID();
        UUID crew = UUID.randomUUID();
        // Fabric events cannot be unregistered, so the listeners record only this test's charter.
        CharterId[] mine = new CharterId[1];
        List<String> seen = new ArrayList<>();
        CharterEvents.FOUNDED.register((s, charter) -> {
            if (charter.director().equals(Optional.of(director))) {
                seen.add("founded");
            }
        });
        CharterEvents.APPLIED.register((s, charter, player) -> record(seen, mine, charter, "applied"));
        CharterEvents.JOINED.register((s, charter, player) -> record(seen, mine, charter, "joined"));
        CharterEvents.LEFT.register((s, charter, player) -> record(seen, mine, charter, "left"));
        CharterEvents.DIRECTOR_CHANGED.register(
                (s, charter, previous, next) -> record(seen, mine, charter, "director"));
        CharterEvents.WENT_DORMANT.register((s, charter) -> record(seen, mine, charter, "dormant"));
        CharterEvents.ACCOUNT_CHANGED.register(
                (s, charter, change) -> record(seen, mine, charter, "account " + change.account()));

        expectDone(helper, Charters.found(server, director, uniqueName()), "founding");
        mine[0] = Charters.charterOfOrThrow(server, director).orElseThrow().id();
        expectDone(helper, Charters.apply(server, crew, mine[0]), "applying");
        expectDone(helper, Charters.approve(server, director, crew), "approving");
        expectDone(helper, TestMoney.deposit(server, mine[0], 25), "depositing");
        expectDone(helper, TestMoney.spend(server, mine[0], 5), "spending");
        expectDone(helper, Charters.leave(server, director), "the Director leaving");
        expectDone(helper, Charters.leave(server, crew), "the last person leaving");

        List<String> expected = List.of(
                "founded", "applied", "joined", "account 25", "account -5", "left", "director", "left", "dormant");
        if (!seen.equals(expected)) {
            throw failure(helper, "events: expected %s, got %s", expected, seen);
        }
        helper.succeed();
    }

    private static void record(List<String> seen, CharterId[] mine, Charter charter, String what) {
        if (charter.id().equals(mine[0])) {
            seen.add(what);
        }
    }

    @GameTest
    public void theCommandsDriveTheSameOperations(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "CmdDirector");
        MockPlayer crew = MockPlayers.join(helper, "CmdCrew");
        String name = uniqueName();

        run(server, director, "found \"" + name + "\"");
        expectDone(helper, Charters.setOpen(server, director.player().getUUID(), false), "turning approval on");
        run(server, crew, "apply \"" + name + "\"");
        run(server, director, "approve CmdCrew");
        run(server, director, "account deposit \"" + name + "\" 90");
        run(server, director, "account spend \"" + name + "\" 200");

        Charter charter = Charters.charterOfOrThrow(server, crew.player().getUUID())
                .orElseThrow(() -> failure(helper, "the commands should have made the crew member join"));
        if (!charter.name().equals(name) || charter.account() != 90) {
            throw failure(helper, "the deposit works and the overdraft is refused: %s", charter);
        }
        run(server, crew, "leave");
        if (Charters.charterOfOrThrow(server, crew.player().getUUID()).isPresent()) {
            throw failure(helper, "/leave should remove the crew member");
        }
        helper.succeed();
    }

    @GameTest
    public void theApplyCommandJoinsAnOpenCharterAndSaysSoOnce(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "OpenCmdBoss");
        MockPlayer crew = MockPlayers.join(helper, "OpenCmdHand");
        String name = uniqueName();
        run(server, director, "found \"" + name + "\"");

        List<Component> answered = run(server, crew, LevelBasedPermissionSet.GAMEMASTER, "apply \"" + name + "\"");

        if (Charters.charterOfOrThrow(server, crew.player().getUUID()).isEmpty()) {
            throw failure(helper, "apply on an open charter should make the player crew");
        }
        if (!answered.isEmpty()) {
            throw failure(helper, "the command should leave the line to the join notice, said %s", answered);
        }
        String joined = "Signed on with " + name;
        String told = "OpenCmdHand signed on with " + name;
        // Chat is read on the mock's tick, so it lags.
        helper.startSequence()
                .thenWaitUntil(() -> {
                    expectOnce(helper, crew, joined);
                    expectOnce(helper, director, told);
                })
                .thenSucceed();
    }

    private static void expectOnce(GameTestHelper helper, MockPlayer player, String line) {
        long times = player.chatMessages().stream()
                .filter(message -> message.getString().equals(line))
                .count();
        if (times != 1) {
            throw failure(helper, "expected the line \"%s\" once, saw it %s times", line, times);
        }
    }

    @GameTest
    public void countsReadSingularForOneAndPluralOtherwise(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "CountDirector");
        MockPlayer crew = MockPlayers.join(helper, "CountCrew");
        String name = uniqueName();

        expectText(helper, "1 charter", CharterCommands.count(CharterCommands.Noun.CHARTER, 1));
        expectText(helper, "0 charters", CharterCommands.count(CharterCommands.Noun.CHARTER, 0));
        expectText(helper, "2 charters", CharterCommands.count(CharterCommands.Noun.CHARTER, 2));

        run(server, director, "found \"" + name + "\"");
        expectDone(helper, Charters.setOpen(server, director.player().getUUID(), false), "turning approval on");
        run(server, crew, "apply \"" + name + "\"");
        expectLine(
                helper,
                name + ": 1 person, 1 application, account $0, deepest point",
                run(server, director, LevelBasedPermissionSet.GAMEMASTER, "info"),
                true);
        expectLine(
                helper,
                name + ": 1 person, account $0",
                run(server, director, LevelBasedPermissionSet.GAMEMASTER, "list"),
                false);

        run(server, director, "approve CountCrew");
        expectLine(
                helper,
                name + ": 2 people, 0 applications, account $0, deepest point",
                run(server, director, LevelBasedPermissionSet.GAMEMASTER, "info"),
                true);
        expectLine(
                helper,
                name + ": 2 people, account $0",
                run(server, director, LevelBasedPermissionSet.GAMEMASTER, "list"),
                false);
        helper.succeed();
    }

    @GameTest
    public void everyCountNounHasSingularAndPluralText(GameTestHelper helper) {
        for (CharterCommands.Noun noun : CharterCommands.Noun.values()) {
            for (int amount : new int[] {1, 2}) {
                String text = CharterCommands.count(noun, amount).getString();
                if (text.contains("deepcharter.") || !text.startsWith(amount + " ")) {
                    throw failure(helper, "%s x%d has no lang text, got \"%s\"", noun, amount, text);
                }
            }
        }
        helper.succeed();
    }

    private static void expectText(GameTestHelper helper, String expected, Component actual) {
        if (!actual.getString().equals(expected)) {
            throw failure(helper, "expected \"%s\", got \"%s\"", expected, actual.getString());
        }
    }

    private static void expectLine(GameTestHelper helper, String expected, List<Component> messages, boolean prefix) {
        boolean found = messages.stream()
                .map(Component::getString)
                .anyMatch(line -> prefix ? line.startsWith(expected) : line.equals(expected));
        if (!found) {
            throw failure(
                    helper,
                    "expected a line \"%s\", got %s",
                    expected,
                    messages.stream().map(Component::getString).toList());
        }
    }

    @GameTest
    public void theCommandsNeedGamemasterPermission(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer player = MockPlayers.join(helper, "CmdNoRights");

        run(server, player, LevelBasedPermissionSet.forLevel(PermissionLevel.ALL), "found \"" + uniqueName() + "\"");
        if (Charters.charterOfOrThrow(server, player.player().getUUID()).isPresent()) {
            throw failure(helper, "a player without permission must not found a charter");
        }
        helper.succeed();
    }

    @GameTest
    public void aCrewMemberCannotApproveByCommand(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "CmdBoss");
        MockPlayer crew = MockPlayers.join(helper, "CmdHand");
        MockPlayer applicant = MockPlayers.join(helper, "CmdHopeful");
        UUID directorId = director.player().getUUID();
        UUID crewId = crew.player().getUUID();
        UUID applicantId = applicant.player().getUUID();
        expectDone(helper, Charters.found(server, directorId, uniqueName()), "founding");
        CharterId id =
                Charters.charterOfOrThrow(server, directorId).orElseThrow().id();
        expectDone(helper, Charters.apply(server, crewId, id), "the crew member applying");
        expectDone(helper, Charters.approve(server, directorId, crewId), "approving the crew member");
        expectDone(helper, Charters.apply(server, applicantId, id), "the applicant applying");

        List<Component> messages = run(server, crew, LevelBasedPermissionSet.GAMEMASTER, "approve CmdHopeful");
        if (messages.stream().noneMatch(message -> message.contains(CharterRefusal.NOT_THE_DIRECTOR.message()))) {
            throw failure(helper, "the command should report %s, got %s", CharterRefusal.NOT_THE_DIRECTOR, messages);
        }
        if (Charters.charterOfOrThrow(server, applicantId).isPresent()) {
            throw failure(helper, "the applicant must not join on a crew member's say");
        }
        helper.succeed();
    }

    /** Runs {@code /deepcharter charter <arguments>} as {@code player} with {@code permission}, and returns what the command said. */
    private static List<Component> run(
            MinecraftServer server, MockPlayer player, PermissionSet permission, String arguments) {
        List<Component> messages = new ArrayList<>();
        CommandSource recorder = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                messages.add(message);
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        CommandSourceStack source = player.player()
                .createCommandSourceStack()
                .withPermission(permission)
                .withSource(recorder);
        server.getCommands().performPrefixedCommand(source, "deepcharter charter " + arguments);
        return messages;
    }

    private static void run(MinecraftServer server, MockPlayer player, String arguments) {
        run(server, player, LevelBasedPermissionSet.GAMEMASTER, arguments);
    }
}
