package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.handbook.Directives;
import io.github.pkeppeler.deepcharter.handbook.FindResult;
import io.github.pkeppeler.deepcharter.handbook.HandbookEvents;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.HandbookSyncPayload;
import io.github.pkeppeler.deepcharter.handbook.KnownRecipes;
import io.github.pkeppeler.deepcharter.handbook.KnownRecipesData;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.handbook.NotesData;
import io.github.pkeppeler.deepcharter.handbook.PencilPaths;
import io.github.pkeppeler.deepcharter.handbook.PencilPathsData;
import io.github.pkeppeler.deepcharter.handbook.PersonalHandbookData;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #843 and #1585: founding or joining a charter is the first step, so a player on no charter
 * completes no directive. The Notes they find before a charter are theirs, are kept, and carry into a charter they
 * found or join. Directive progress a player saved on no charter before #1585 is kept too, and carries into a charter
 * they found.
 */
public class ProgressBeforeCharterTest {
    private static final Identifier CUSTOM_DIRECTIVE = directive("sample/custom");
    private static final Identifier VANILLA_DIRECTIVE = directive("sample/sleep");
    private static final Identifier JOIN_CHARTER = directive("welcome/join_charter");
    private static final Identifier FIRST = Notes.id(1);
    private static final Identifier SECOND = Notes.id(2);

    /** The chapters {@link HandbookEvents#CHAPTER_COMPLETED} announced, for each player a test is listening to. */
    private static final Map<UUID, List<Identifier>> ANNOUNCED = new ConcurrentHashMap<>();

    static {
        HandbookEvents.CHAPTER_COMPLETED.register((server, player, chapter) -> {
            List<Identifier> heard = ANNOUNCED.get(player.getUUID());
            if (heard != null) {
                heard.add(chapter);
            }
        });
    }

    private static Identifier directive(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/" + path);
    }

    private static void expectDone(GameTestHelper helper, Optional<CharterRefusal> refusal, String what) {
        if (refusal.isPresent()) {
            throw failure(helper, "%s should succeed, was refused: %s", what, refusal.get());
        }
    }

    private static CharterId found(GameTestHelper helper, MinecraftServer server, ServerPlayer director) {
        expectDone(
                helper,
                Charters.found(
                        server,
                        director.getUUID(),
                        "Carry " + UUID.randomUUID().toString().substring(0, 8)),
                "founding");
        Charter charter = Charters.charterOfOrThrow(server, director.getUUID()).orElseThrow();
        return charter.id();
    }

    private static void join(
            GameTestHelper helper, MinecraftServer server, CharterId id, ServerPlayer director, ServerPlayer member) {
        expectDone(helper, Charters.apply(server, member.getUUID(), id), "applying");
        expectDone(helper, Charters.approve(server, director.getUUID(), member.getUUID()), "approving");
    }

    private static void expectComplete(
            GameTestHelper helper,
            MinecraftServer server,
            ServerPlayer player,
            Identifier directive,
            boolean expected) {
        if (HandbookProgress.completedFor(server, player.getUUID()).contains(directive) != expected) {
            throw failure(
                    helper,
                    "%s should %sbe complete for %s",
                    directive,
                    expected ? "" : "not ",
                    player.getGameProfile().name());
        }
    }

    private static void expectAdvancement(
            GameTestHelper helper,
            MinecraftServer server,
            ServerPlayer player,
            Identifier directive,
            boolean expected) {
        AdvancementHolder advancement = server.getAdvancements().get(directive);
        if (advancement == null) {
            throw failure(helper, "directive %s has no advancement", directive);
        }
        if (player.getAdvancements().getOrStartProgress(advancement).isDone() != expected) {
            throw failure(
                    helper,
                    "the advancement %s should %sbe done for %s",
                    directive,
                    expected ? "" : "not ",
                    player.getGameProfile().name());
        }
    }

    private static void expectNotes(
            GameTestHelper helper, MinecraftServer server, ServerPlayer player, List<Identifier> expected) {
        List<Identifier> actual = Notes.foundFor(server, player.getUUID());
        if (!actual.equals(expected)) {
            throw failure(
                    helper,
                    "%s should have the notes %s, has %s",
                    player.getGameProfile().name(),
                    expected,
                    actual);
        }
    }

    /** A saved personal store of {@code version} holding {@code directives} as {@code player}'s own. */
    private static CompoundTag personalStore(int version, UUID player, Collection<Identifier> directives) {
        CompoundTag entry = new CompoundTag();
        entry.put("player", UUIDUtil.CODEC.encodeStart(NbtOps.INSTANCE, player).getOrThrow());
        ListTag saved = new ListTag();
        directives.forEach(directive -> saved.add(StringTag.valueOf(directive.toString())));
        entry.put("directives", saved);
        entry.put("notes", new ListTag());
        ListTag players = new ListTag();
        players.add(entry);
        CompoundTag store = new CompoundTag();
        store.putInt(Versioned.VERSION_KEY, version);
        store.put("players", players);
        return store;
    }

    private static PersonalHandbookData load(CompoundTag store) {
        return PersonalHandbookData.CODEC.parse(NbtOps.INSTANCE, store).getOrThrow();
    }

    /**
     * The personal store of a world saved before #1585 (version 2), holding {@code directives} as {@code player}'s own.
     */
    private static PersonalHandbookData savedBeforeTheGate(ServerPlayer player, Collection<Identifier> directives) {
        return load(personalStore(2, player.getUUID(), directives));
    }

    private static List<Identifier> chapterOneBeforeTheGate() {
        return HandbookChaptersOneToFiveTest.chapterOneItemStepsBeforeTheScannerMoved().stream()
                .map(Identifier::parse)
                .toList();
    }

    @GameTest
    public void aPlayerOnNoCharterCompletesNoStepUntilTheyFoundOne(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer loner = MockPlayers.join(helper, "Loner").player();

        Directives.fire(loner, CUSTOM_DIRECTIVE);
        CriteriaTriggers.SLEPT_IN_BED.trigger(loner);
        HandbookProgress.sweep(loner);

        if (!HandbookProgress.completedFor(server, loner.getUUID()).isEmpty()) {
            throw failure(
                    helper,
                    "a player on no charter completes nothing, has %s",
                    HandbookProgress.completedFor(server, loner.getUUID()));
        }
        expectAdvancement(helper, server, loner, CUSTOM_DIRECTIVE, false);

        CharterId id = found(helper, server, loner);

        // Founding is the first step; what the founder did before it counts for nothing, and the next deed counts.
        if (!HandbookProgressData.get(server).completed(id).equals(Set.of(JOIN_CHARTER))) {
            throw failure(
                    helper,
                    "a new charter has done only the first step, has %s",
                    HandbookProgressData.get(server).completed(id));
        }
        expectAdvancement(helper, server, loner, JOIN_CHARTER, true);
        expectAdvancement(helper, server, loner, VANILLA_DIRECTIVE, false);
        Directives.fire(loner, CUSTOM_DIRECTIVE);
        expectComplete(helper, server, loner, CUSTOM_DIRECTIVE, true);
        helper.succeed();
    }

    @GameTest
    public void joiningACharterIsTheFirstStepToo(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        ServerPlayer joiner = MockPlayers.join(helper, "Joiner").player();
        CharterId id = found(helper, server, director);
        expectComplete(helper, server, joiner, JOIN_CHARTER, false);

        join(helper, server, id, director, joiner);

        expectComplete(helper, server, joiner, JOIN_CHARTER, true);
        expectAdvancement(helper, server, joiner, JOIN_CHARTER, true);
        helper.succeed();
    }

    /**
     * A charter saved before #1585 has no record of the first step, but every charter was founded: a member's poll
     * records the step though their advancement for it is not done, and a chapter 1 the charter had finished before is
     * not announced again.
     */
    @GameTest
    public void aCharterSavedBeforeTheGateHasDoneTheFirstStep(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        CharterId id = found(helper, server, director);
        AdvancementHolder first =
                Objects.requireNonNull(server.getAdvancements().get(JOIN_CHARTER), "join_charter");
        first.value()
                .criteria()
                .keySet()
                .forEach(criterion -> director.getAdvancements().revoke(first, criterion));
        HandbookProgressData saved = new HandbookProgressData();
        Objects.requireNonNull(HandbookChaptersOneToFiveTest.PINNED.get("deepcharter:welcome")).stream()
                .map(Identifier::parse)
                .filter(step -> !step.equals(JOIN_CHARTER))
                .forEach(step -> saved.complete(id, step));
        List<Identifier> announced = new ArrayList<>();
        ANNOUNCED.put(director.getUUID(), announced);
        try {
            WorldData.with(server, HandbookProgressData.TYPE, saved, () -> {
                HandbookProgress.sweep(director);
                if (!saved.completed(id).contains(JOIN_CHARTER)) {
                    throw failure(helper, "a member's poll records the first step, has %s", saved.completed(id));
                }
            });
        } finally {
            ANNOUNCED.remove(director.getUUID());
        }
        if (!announced.isEmpty()) {
            throw failure(helper, "recording the first step announces no chapter, announced %s", announced);
        }
        helper.succeed();
    }

    @GameTest
    public void aNoteFoundOnNoCharterIsRememberedAndTheLineSaysSo(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer loner = MockPlayers.join(helper, "Loner").player();

        FindResult result = Notes.find(loner, FIRST);

        if (result != FindResult.NO_CHARTER) {
            throw failure(helper, "a Note found on no charter reports NO_CHARTER, was %s", result);
        }
        expectNotes(helper, server, loner, List.of(FIRST));
        helper.succeed();
    }

    @GameTest
    public void foundingACharterCarriesTheFoundersSavedProgressAndNotes(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer founder = MockPlayers.join(helper, "Founder").player();
        // Everything runs inside this one tick, so no other test sees the swapped store.
        WorldData.with(
                server, PersonalHandbookData.TYPE, savedBeforeTheGate(founder, List.of(CUSTOM_DIRECTIVE)), () -> {
                    // A vanilla criterion met on no charter now carries nothing.
                    CriteriaTriggers.SLEPT_IN_BED.trigger(founder);
                    Notes.find(founder, FIRST);

                    CharterId id = found(helper, server, founder);

                    Set<Identifier> carried = HandbookProgressData.get(server).completed(id);
                    if (!carried.equals(Set.of(JOIN_CHARTER, CUSTOM_DIRECTIVE))) {
                        throw failure(
                                helper,
                                "the charter should hold the first step and the founder's saved directives, has %s",
                                carried);
                    }
                    if (!NotesData.get(server).found(id).equals(Set.of(FIRST))) {
                        throw failure(helper, "the charter should hold the founder's Notes");
                    }
                    expectComplete(helper, server, founder, CUSTOM_DIRECTIVE, true);
                    expectAdvancement(helper, server, founder, CUSTOM_DIRECTIVE, true);
                    expectAdvancement(helper, server, founder, VANILLA_DIRECTIVE, false);
                    expectNotes(helper, server, founder, List.of(FIRST));
                });
        helper.succeed();
    }

    @GameTest
    public void aJoinerTakesTheCharterProgressAndTheirNotesJoinTheCharters(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        ServerPlayer joiner = MockPlayers.join(helper, "Joiner").player();
        CharterId id = found(helper, server, director);
        Notes.find(director, SECOND);
        // Everything runs inside this one tick, so no other test sees the swapped store.
        WorldData.with(server, PersonalHandbookData.TYPE, savedBeforeTheGate(joiner, List.of(CUSTOM_DIRECTIVE)), () -> {
            Notes.find(joiner, FIRST);

            join(helper, server, id, director, joiner);

            // The joiner's own progress completes none of the charter's steps, and its advancements follow.
            if (HandbookProgressData.get(server).completed(id).contains(CUSTOM_DIRECTIVE)) {
                throw failure(helper, "a joiner's own progress must not complete the charter's step");
            }
            expectComplete(helper, server, joiner, CUSTOM_DIRECTIVE, false);
            expectComplete(helper, server, director, CUSTOM_DIRECTIVE, false);
            expectAdvancement(helper, server, joiner, CUSTOM_DIRECTIVE, false);
            // Notes merge into the charter's, unread for the other members.
            expectNotes(helper, server, director, List.of(FIRST, SECOND));
            expectNotes(helper, server, joiner, List.of(FIRST, SECOND));
            if (ReadMarks.isRead(director, FIRST)) {
                throw failure(helper, "a Note the joiner brought is unread for the director");
            }
        });
        helper.succeed();
    }

    @GameTest
    public void anApplicantApprovedWhileAwayBringsWhatTheyMadeAlone(GameTestHelper helper) {
        signedOnWhileAway(
                helper,
                (server, director, applicant) ->
                        expectDone(helper, Charters.approve(server, director.getUUID(), applicant), "approving"));
    }

    @GameTest
    public void anApplicantSignedOnByApprovalTurnedOffWhileAwayBringsWhatTheyMadeAlone(GameTestHelper helper) {
        signedOnWhileAway(
                helper,
                (server, director, applicant) ->
                        expectDone(helper, Charters.setOpen(server, director.getUUID(), true), "turning approval off"));
    }

    private interface SignOn {
        void run(MinecraftServer server, ServerPlayer director, UUID applicant);
    }

    /** An applicant with a Note, a recipe and a pencil path of their own logs off, is signed on, and logs in again. */
    private static void signedOnWhileAway(GameTestHelper helper, SignOn signOn) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        MockPlayer away = MockPlayers.join(helper, "Away");
        UUID applicant = away.player().getUUID();
        CharterId id = found(helper, server, director);
        expectDone(helper, Charters.setOpen(server, director.getUUID(), false), "turning approval on");
        Notes.find(away.player(), FIRST);
        Identifier recipe = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "signed-on-while-away");
        KnownRecipesData.get(server).addToPlayer(applicant, Set.of(recipe));
        PencilPathsData.get(server).addToPlayer(applicant, List.of(PencilPaths.OLD_SHAFT.id()));
        expectDone(helper, Charters.apply(server, applicant, id), "applying");
        away.leave();

        signOn.run(server, director, applicant);
        ServerPlayer back = MockPlayers.join(helper, "Away", applicant).player();

        expectNotes(helper, server, director, List.of(FIRST));
        expectNotes(helper, server, back, List.of(FIRST));
        if (!KnownRecipes.knownFor(server, director.getUUID()).contains(recipe)) {
            throw failure(helper, "the charter should know the recipe the applicant knew alone");
        }
        if (!PencilPathsData.get(server).charter(id).contains(PencilPaths.OLD_SHAFT.id())) {
            throw failure(helper, "the charter should hold the applicant's pencil path");
        }
        helper.succeed();
    }

    @GameTest
    public void aLeaverFallsBackToTheirOwnProgress(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        ServerPlayer member = MockPlayers.join(helper, "Member").player();
        CharterId id = found(helper, server, director);
        // Everything runs inside this one tick, so no other test sees the swapped store.
        WorldData.with(server, PersonalHandbookData.TYPE, savedBeforeTheGate(member, List.of(CUSTOM_DIRECTIVE)), () -> {
            join(helper, server, id, director, member);
            Directives.fire(director, VANILLA_DIRECTIVE);

            expectDone(helper, Charters.leave(server, member.getUUID()), "leaving");

            expectComplete(helper, server, member, CUSTOM_DIRECTIVE, true);
            expectComplete(helper, server, member, VANILLA_DIRECTIVE, false);
            expectAdvancement(helper, server, member, CUSTOM_DIRECTIVE, true);
        });
        helper.succeed();
    }

    /**
     * A player who finished chapter 1 on no charter before #1585 keeps it finished: on no charter still, and after
     * leaving a charter, chapter 1 does not reopen behind its new first step (ADR 0132).
     */
    @GameTest
    public void chapterOneFinishedOnNoCharterBeforeTheGateStaysFinished(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        ServerPlayer drifter = MockPlayers.join(helper, "Drifter").player();
        ServerPlayer leaver = MockPlayers.join(helper, "Leaver").player();
        List<Identifier> chapterOne = new ArrayList<>(chapterOneBeforeTheGate());
        chapterOne.add(JOIN_CHARTER);
        ListTag players = new ListTag();
        for (ServerPlayer player : List.of(drifter, leaver)) {
            players.add(personalStore(2, player.getUUID(), chapterOneBeforeTheGate())
                    .getListOrEmpty("players")
                    .get(0));
        }
        CompoundTag both = personalStore(2, drifter.getUUID(), List.of());
        both.put("players", players);
        CharterId id = found(helper, server, director);
        // Everything runs inside this one tick, so no other test sees the swapped store.
        WorldData.with(server, PersonalHandbookData.TYPE, load(both), () -> {
            join(helper, server, id, director, leaver);
            expectDone(helper, Charters.leave(server, leaver.getUUID()), "leaving");
            for (ServerPlayer player : List.of(drifter, leaver)) {
                Set<Identifier> done = HandbookProgress.completedFor(server, player.getUUID());
                if (!done.containsAll(chapterOne)) {
                    throw failure(
                            helper,
                            "%s finished chapter 1 before the gate and should still have, has %s",
                            player.getGameProfile().name(),
                            done);
                }
            }
        });
        helper.succeed();
    }

    /**
     * A version 2 personal store, saved before #1585, gives the charter step to a player who finished chapter 1, and
     * to nobody else; a store of this version that lacks it still lacks it after a reload (ADR 0132).
     */
    @GameTest
    public void aVersionTwoPersonalStoreGivesTheCharterStepOnlyToAFinishedChapterOne(GameTestHelper helper) {
        UUID finished = UUID.randomUUID();
        UUID partway = UUID.randomUUID();
        List<Identifier> chapterOne = chapterOneBeforeTheGate();
        if (!load(personalStore(2, finished, chapterOne)).directives(finished).contains(JOIN_CHARTER)) {
            throw failure(helper, "a version 2 player who finished chapter 1 should have done %s", JOIN_CHARTER);
        }
        if (load(personalStore(2, partway, chapterOne.subList(1, chapterOne.size())))
                .directives(partway)
                .contains(JOIN_CHARTER)) {
            throw failure(helper, "a version 2 player still on chapter 1 should not have done %s", JOIN_CHARTER);
        }
        PersonalHandbookData current = load(personalStore(PersonalHandbookData.VERSION, finished, chapterOne));
        Tag saved =
                PersonalHandbookData.CODEC.encodeStart(NbtOps.INSTANCE, current).getOrThrow();
        if (PersonalHandbookData.CODEC
                .parse(NbtOps.INSTANCE, saved)
                .getOrThrow()
                .directives(finished)
                .contains(JOIN_CHARTER)) {
            throw failure(
                    helper, "a reload of version %s should not give %s", PersonalHandbookData.VERSION, JOIN_CHARTER);
        }
        helper.succeed();
    }

    private static long saysWaitsOnACharter(List<Component> lines) {
        return lines.stream()
                .filter(line -> line.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("deepcharter.handbook.waits_on_a_charter"))
                .count();
    }

    /**
     * A step's deed on no charter says in chat, once until the player logs out, that Directives wait on a charter. It
     * never takes the action bar, so a refusal or hazard line there stays: the pod's own polls and terminal deeds,
     * which go through {@code Directives.fire}, do not say it at all.
     */
    @GameTest(maxTicks = 40)
    public void aDeedOnNoCharterSaysOnceInChatThatDirectivesWaitOnACharter(GameTestHelper helper) {
        MockPlayer loner = MockPlayers.join(helper, "Waiting");
        Component refusal = Component.literal("REFUSED: the bay is full");
        Directives.fire(loner.player(), CUSTOM_DIRECTIVE);
        HandbookProgress.sweep(loner.player());
        if (saysWaitsOnACharter(loner.chatMessages()) != 0) {
            throw failure(helper, "a fired directive should not say it, chat %s", loner.chatMessages());
        }
        loner.player().sendOverlayMessage(refusal);
        CriteriaTriggers.SLEPT_IN_BED.trigger(loner.player());
        HandbookProgress.sweep(loner.player());
        HandbookProgress.sweep(loner.player());
        helper.succeedWhen(() -> {
            if (saysWaitsOnACharter(loner.chatMessages()) != 1) {
                throw failure(helper, "the line should show once in chat, got %s", loner.chatMessages());
            }
            List<Component> bar = loner.actionBarMessages();
            if (saysWaitsOnACharter(bar) != 0 || bar.isEmpty() || !bar.getLast().equals(refusal)) {
                throw failure(helper, "the action bar should still hold the refusal, got %s", bar);
            }
        });
    }

    @GameTest
    public void unreadablePersonalProgressNeverThrowsFromAFireAPollAFindOrAFounding(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = MockPlayers.join(helper, "Reader").player();
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put("fire", () -> Directives.fire(player, CUSTOM_DIRECTIVE));
        paths.put("poll", () -> HandbookProgress.sweep(player));
        paths.put("sync", () -> HandbookSyncPayload.send(server, player));
        paths.put("read", () -> HandbookProgress.completedFor(server, player.getUUID()));
        paths.put("find", () -> Notes.find(player, FIRST));
        paths.put("notes", () -> Notes.foundFor(server, player.getUUID()));
        // The carry runs on founding; the refusal on the second run (already on a charter) is not the point here.
        paths.put("founding", () -> Charters.found(server, player.getUUID(), "Unreadable " + UUID.randomUUID()));
        UnreadableChecks.assertSavedDataNoThrow(
                helper, "personal handbook progress", server, PersonalHandbookData.TYPE, paths);
        helper.succeed();
    }

    @GameTest
    public void personalProgressIsSavedWithItsVersion(GameTestHelper helper) {
        UUID player = UUID.randomUUID();
        PersonalHandbookData data =
                load(personalStore(PersonalHandbookData.VERSION, player, List.of(CUSTOM_DIRECTIVE)));
        data.addNote(player, FIRST);

        Tag saved =
                PersonalHandbookData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        if (!(saved instanceof CompoundTag compound)
                || compound.getIntOr("version", -1) != PersonalHandbookData.VERSION) {
            throw failure(helper, "the saved form carries version %s, got %s", PersonalHandbookData.VERSION, saved);
        }
        PersonalHandbookData loaded =
                PersonalHandbookData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        if (!loaded.directives(player).equals(Set.of(CUSTOM_DIRECTIVE))
                || !loaded.notes(player).equals(Set.of(FIRST))) {
            throw failure(helper, "the saved progress should load as it was saved");
        }
        helper.succeed();
    }

    /**
     * A version 1 personal store, saved before #1423, holds a player who finished chapter 1 on no charter: they have
     * done the charcoal step too, so founding a charter does not carry a reopened chapter 1 into it. A version 2 store
     * that lacks the step still lacks it after a reload.
     */
    @GameTest
    public void aVersionOnePersonalStoreThatFinishedChapterOneHasDoneTheCharcoalStepOnce(GameTestHelper helper) {
        Identifier charcoal = Identifier.parse(HandbookChaptersOneToFiveTest.directive("welcome", "smelt_charcoal"));
        UUID player = UUID.randomUUID();
        List<Identifier> beforeCharcoal = HandbookChaptersOneToFiveTest.chapterOneBeforeCharcoal();
        if (load(personalStore(2, player, beforeCharcoal)).directives(player).contains(charcoal)) {
            throw failure(helper, "a reload of version 2 should not give %s", charcoal);
        }
        PersonalHandbookData older = load(personalStore(1, player, beforeCharcoal));
        // Then the version 2 reading: with the charcoal step, chapter 1 is finished, so the charter step follows.
        if (!older.directives(player).containsAll(Set.of(charcoal, JOIN_CHARTER))) {
            throw failure(
                    helper,
                    "a version 1 player who finished chapter 1 should have done %s and %s, got %s",
                    charcoal,
                    JOIN_CHARTER,
                    older.directives(player));
        }
        helper.succeed();
    }

    /**
     * #1667: a personal store saved before the lava loop (version 3, 2 or 1) holds a player who finished chapter 7 on
     * no charter, the hull repaired and the Deep Claim reached: they have done the lava loop's three steps. A player
     * short of the Deep Claim has not, and a store of this version gets nothing on a reload.
     */
    @GameTest
    public void aPersonalStoreSavedBeforeTheLavaLoopGivesItToAFinishedChapterSeven(GameTestHelper helper) {
        List<Identifier> lavaLoop = Stream.of("fit_hopper", "fuse_brick", "line_slab")
                .map(step -> Identifier.parse(HandbookChaptersOneToFiveTest.directive("staying_safe", step)))
                .toList();
        Identifier repaired = Identifier.parse(HandbookChaptersOneToFiveTest.directive("staying_safe", "repair_hull"));
        Identifier reached =
                Identifier.parse(HandbookChaptersOneToFiveTest.directive("staying_safe", "reach_deep_claim"));
        UUID finished = UUID.randomUUID();
        UUID shortOfTheClaim = UUID.randomUUID();
        List<Identifier> chapterSeven = List.of(repaired, reached);
        if (lavaLoop.stream()
                .anyMatch(load(personalStore(PersonalHandbookData.VERSION, finished, chapterSeven))
                        .directives(finished)::contains)) {
            throw failure(helper, "a reload of version %s should not give the lava loop", PersonalHandbookData.VERSION);
        }
        // A version 3 store was read through #1585's carry when it was saved: a player there who finished chapter 1
        // without the charter step does not get it now. The lava loop is the only step added since.
        UUID afterTheGate = UUID.randomUUID();
        if (load(personalStore(3, afterTheGate, chapterOneBeforeTheGate()))
                .directives(afterTheGate)
                .contains(JOIN_CHARTER)) {
            throw failure(
                    helper, "a version 3 store gets %s once, when it was a version 2 one, not again", JOIN_CHARTER);
        }
        for (int version = 1; version < PersonalHandbookData.VERSION; version++) {
            Set<Identifier> older =
                    load(personalStore(version, finished, chapterSeven)).directives(finished);
            if (!older.containsAll(lavaLoop)) {
                throw failure(
                        helper,
                        "a version %s player who finished chapter 7 should have done the lava loop, got %s",
                        version,
                        older);
            }
            Set<Identifier> partway = load(personalStore(version, shortOfTheClaim, List.of(repaired)))
                    .directives(shortOfTheClaim);
            if (lavaLoop.stream().anyMatch(partway::contains)) {
                throw failure(
                        helper,
                        "a version %s player short of the Deep Claim still has the lava loop to do, got %s",
                        version,
                        partway);
            }
        }
        helper.succeed();
    }

    @GameTest
    public void revivingADormantCharterIsAJoin(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "Director").player();
        CharterId id = found(helper, server, director);
        Directives.fire(director, CUSTOM_DIRECTIVE);
        Notes.find(director, SECOND);
        expectDone(helper, Charters.leave(server, director.getUUID()), "the last person leaving");
        // On no charter again, the former Director makes no progress.
        CriteriaTriggers.SLEPT_IN_BED.trigger(director);
        HandbookProgress.sweep(director);
        Notes.find(director, FIRST);

        expectDone(helper, Charters.revive(server, director.getUUID(), id), "reviving");

        Set<Identifier> charterDirectives = HandbookProgressData.get(server).completed(id);
        if (!charterDirectives.equals(Set.of(JOIN_CHARTER, CUSTOM_DIRECTIVE))) {
            throw failure(
                    helper,
                    "the charter keeps its own directives and takes none of the reviver's, has %s",
                    charterDirectives);
        }
        expectComplete(helper, server, director, CUSTOM_DIRECTIVE, true);
        expectComplete(helper, server, director, VANILLA_DIRECTIVE, false);
        expectNotes(helper, server, director, List.of(FIRST, SECOND));
        helper.succeed();
    }

    @GameTest(maxTicks = 40)
    public void usingANoteBlockOnNoCharterSaysTheNoteIsFiledOnFoundingOrJoining(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer loner = MockPlayers.join(helper, "Loner");
        BlockPos pos = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlock(pos, NoteBlock.stateOf(1), 3);

        helper.getLevel()
                .getBlockState(pos)
                .useWithoutItem(
                        helper.getLevel(),
                        loner.player(),
                        new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));

        expectNotes(helper, server, loner.player(), List.of(FIRST));
        helper.succeedWhen(() -> {
            boolean said = loner.actionBarMessages().stream()
                    .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                            && contents.getKey().equals("deepcharter.handbook.note.use.no_charter"));
            if (!said) {
                throw failure(helper, "the no-charter line should show, got %s", loner.actionBarMessages());
            }
        });
    }
}
