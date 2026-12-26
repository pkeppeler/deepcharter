package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractActions;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractState;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractState.Role;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminalTuning;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalViewPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #72: the contract terminal is always online and open to a player with no charter, each of its
 * actions does what {@code Charters} does and shows the player where they stand, and a request it cannot trust changes nothing.
 */
public class ContractTerminalTest {
    private static String uniqueName(String base) {
        return base + " " + UUID.randomUUID().toString().substring(0, 8);
    }

    private static BlockPos place(GameTestHelper helper) {
        BlockPos relative = new BlockPos(0, 1, 0);
        TerminalBlock.place(
                helper.getLevel(),
                helper.absolutePos(relative),
                ContractTerminal.TYPE.block().defaultBlockState(),
                3);
        return helper.absolutePos(relative);
    }

    /** A mock player in survival, on no charter, standing two blocks from {@code pos}. */
    private static MockPlayer visitor(GameTestHelper helper, String name, BlockPos pos) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.SURVIVAL);
        Vec3 centre = Vec3.atCenterOf(pos);
        mock.teleportTo(
                helper.getLevel(),
                new Vec3(centre.x + 2, centre.y - mock.player().getEyeHeight(), centre.z),
                0,
                0);
        return mock;
    }

    private static CompoundTag name(String name) {
        CompoundTag args = new CompoundTag();
        args.putString(ContractActions.NAME_KEY, name);
        return args;
    }

    private static void expectDone(GameTestHelper helper, Optional<TerminalRefusal> refusal, String what) {
        if (refusal.isPresent()) {
            throw failure(helper, "%s should succeed, was refused: %s", what, refusal.get());
        }
    }

    private static void expectRefused(GameTestHelper helper, Optional<TerminalRefusal> refusal, String what) {
        if (!refusal.equals(Optional.of(TerminalRefusal.ACTION_REFUSED))) {
            throw failure(helper, "%s should be refused by the action, got %s", what, refusal);
        }
    }

    /** Turns approval on for the charter {@code director} directs, so a press on it files an application. */
    private static void requireApproval(GameTestHelper helper, ServerPlayer director, BlockPos pos) {
        expectDone(
                helper,
                Terminals.act(director, pos, ContractActions.REQUIRE_APPROVAL, new CompoundTag()),
                "the Director turning approval on");
    }

    private static List<String> listed(ContractState state) {
        return state.charters().stream().map(ContractState.Listing::name).toList();
    }

    private static ContractState state(MinecraftServer server, ServerPlayer player) {
        return ContractTerminal.stateOf(server, player.getUUID());
    }

    private static void expectRole(
            GameTestHelper helper, MinecraftServer server, ServerPlayer player, Role role, String what) {
        Role actual = state(server, player).role();
        if (actual != role) {
            throw failure(helper, "%s: the state should be %s, was %s", what, role, actual);
        }
    }

    @GameTest
    public void aPlayerWithNoCharterOpensItAndFoundsOne(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer player = visitor(helper, "Founder", pos).player();
        expectDone(helper, Terminals.open(player, pos), "opening the contract terminal with no charter");
        expectRole(helper, server, player, Role.NONE, "before founding");

        String charter = uniqueName("Founders");
        expectDone(helper, Terminals.act(player, pos, ContractActions.FOUND, name(charter)), "founding a charter");
        Optional<Charter> found = Charters.charterOfOrThrow(server, player.getUUID());
        if (found.isEmpty()
                || !found.get().name().equals(charter)
                || !found.get().isDirector(player.getUUID())) {
            throw failure(helper, "the founder should direct the charter %s, got %s", charter, found);
        }
        ContractState after = state(server, player);
        if (after.role() != Role.DIRECTOR || !after.charter().equals(charter)) {
            throw failure(helper, "the state after founding should be Director of %s, got %s", charter, after);
        }
        helper.succeed();
    }

    @GameTest
    public void applyApproveAndLeaveGoThroughTheCharter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer director = visitor(helper, "Directress", pos).player();
        ServerPlayer applicant = visitor(helper, "Applicant", pos).player();
        String charter = uniqueName("Applicants");
        expectDone(helper, Terminals.act(director, pos, ContractActions.FOUND, name(charter)), "founding");
        requireApproval(helper, director, pos);

        expectDone(helper, Terminals.act(applicant, pos, ContractActions.APPLY, name(charter)), "applying");
        ContractState waiting = state(server, applicant);
        if (waiting.role() != Role.APPLICANT || !waiting.charter().equals(charter)) {
            throw failure(helper, "the applicant should be waiting on %s, got %s", charter, waiting);
        }
        List<String> applicants = state(server, director).applicants();
        if (!applicants.equals(List.of("Applicant"))) {
            throw failure(helper, "the Director should see exactly Applicant, got %s", applicants);
        }

        expectRefused(
                helper,
                Terminals.act(applicant, pos, ContractActions.APPROVE, name("Applicant")),
                "an applicant approving themselves");
        expectRole(helper, server, applicant, Role.APPLICANT, "after approving themselves");
        expectDone(helper, Terminals.act(director, pos, ContractActions.APPROVE, name("Applicant")), "approving");
        expectRole(helper, server, applicant, Role.CREW, "after approval");
        if (!state(server, director).applicants().isEmpty()) {
            throw failure(helper, "an approved application leaves the Director's list");
        }

        expectDone(helper, Terminals.act(applicant, pos, ContractActions.LEAVE, new CompoundTag()), "a member leaving");
        expectRole(helper, server, applicant, Role.NONE, "after leaving");
        helper.succeed();
    }

    @GameTest
    public void onlyTheDirectorOpensTheOutpostsToOtherChartersAndTheCharterSeesIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer director = visitor(helper, "Sharer", pos).player();
        ServerPlayer crew = visitor(helper, "Sharecrew", pos).player();
        String charter = uniqueName("Sharers");
        expectDone(helper, Terminals.act(director, pos, ContractActions.FOUND, name(charter)), "founding");
        requireApproval(helper, director, pos);
        expectDone(helper, Terminals.act(crew, pos, ContractActions.APPLY, name(charter)), "applying");
        expectDone(helper, Terminals.act(director, pos, ContractActions.APPROVE, name("Sharecrew")), "approving");
        if (state(server, director).outpostsShared() || state(server, crew).outpostsShared()) {
            throw failure(helper, "a new charter keeps its outposts to itself");
        }
        expectRefused(
                helper,
                Terminals.act(crew, pos, ContractActions.SHARE_OUTPOSTS, new CompoundTag()),
                "a crew member opening the outposts");
        if (state(server, crew).outpostsShared()) {
            throw failure(helper, "a refused crew member changes nothing");
        }
        expectDone(
                helper,
                Terminals.act(director, pos, ContractActions.SHARE_OUTPOSTS, new CompoundTag()),
                "the Director opening the outposts");
        if (!state(server, director).outpostsShared() || !state(server, crew).outpostsShared()) {
            throw failure(helper, "the Director and the crew should both see the outposts open");
        }
        expectRefused(
                helper,
                Terminals.act(crew, pos, ContractActions.KEEP_OUTPOSTS, new CompoundTag()),
                "a crew member closing the outposts");
        expectDone(
                helper,
                Terminals.act(director, pos, ContractActions.KEEP_OUTPOSTS, new CompoundTag()),
                "the Director closing the outposts");
        if (state(server, director).outpostsShared()) {
            throw failure(helper, "the Director's own state should show the outposts closed");
        }
        helper.succeed();
    }

    @GameTest
    public void denyAndWithdrawEndAnApplication(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer director = visitor(helper, "Judge", pos).player();
        ServerPlayer first = visitor(helper, "Hopeful", pos).player();
        String charter = uniqueName("Judged");
        expectDone(helper, Terminals.act(director, pos, ContractActions.FOUND, name(charter)), "founding");
        requireApproval(helper, director, pos);
        expectDone(helper, Terminals.act(first, pos, ContractActions.APPLY, name(charter)), "applying");
        expectDone(helper, Terminals.act(director, pos, ContractActions.DENY, name("Hopeful")), "denying");
        expectRole(helper, server, first, Role.NONE, "after a denial");

        expectDone(helper, Terminals.act(first, pos, ContractActions.APPLY, name(charter)), "applying again");
        expectDone(helper, Terminals.act(first, pos, ContractActions.LEAVE, new CompoundTag()), "withdrawing");
        expectRole(helper, server, first, Role.NONE, "after withdrawing");
        if (!state(server, director).applicants().isEmpty()) {
            throw failure(helper, "a withdrawn application leaves the Director's list");
        }
        helper.succeed();
    }

    @GameTest
    public void requestsItCannotTrustChangeNothing(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer director = visitor(helper, "Careful", pos).player();
        ServerPlayer stranger = visitor(helper, "Stranger", pos).player();
        String charter = uniqueName("Careful");
        expectDone(helper, Terminals.act(director, pos, ContractActions.FOUND, name(charter)), "founding");
        requireApproval(helper, director, pos);
        int charters = Charters.allOrThrow(server).size();

        CompoundTag wrongType = new CompoundTag();
        wrongType.put(ContractActions.NAME_KEY, IntTag.valueOf(7));
        expectRefused(
                helper,
                Terminals.act(stranger, pos, ContractActions.FOUND, new CompoundTag()),
                "founding with no name");
        expectRefused(
                helper,
                Terminals.act(stranger, pos, ContractActions.FOUND, wrongType),
                "founding with a name that is not text");
        expectRefused(
                helper, Terminals.act(stranger, pos, ContractActions.FOUND, name("   ")), "founding with a blank name");
        expectRefused(
                helper,
                Terminals.act(stranger, pos, ContractActions.FOUND, name("x".repeat(500))),
                "founding with an oversized name");
        expectRefused(
                helper,
                Terminals.act(stranger, pos, ContractActions.FOUND, name(charter.toUpperCase(Locale.ROOT))),
                "founding a name another charter has");
        expectRefused(
                helper,
                Terminals.act(stranger, pos, ContractActions.APPLY, name(uniqueName("Nowhere"))),
                "applying to a charter that does not exist");
        expectRefused(
                helper,
                Terminals.act(stranger, pos, ContractActions.APPROVE, name("Stranger")),
                "approving with no charter");
        expectRefused(
                helper, Terminals.act(stranger, pos, ContractActions.DENY, new CompoundTag()), "denying with no name");
        expectRefused(
                helper,
                Terminals.act(stranger, pos, ContractActions.LEAVE, new CompoundTag()),
                "leaving with no charter");
        if (Charters.allOrThrow(server).size() != charters
                || Charters.charterOfOrThrow(server, stranger.getUUID()).isPresent()) {
            throw failure(helper, "a refused request changes nothing");
        }

        expectDone(helper, Terminals.act(stranger, pos, ContractActions.APPLY, name(charter)), "applying");
        expectRefused(helper, Terminals.act(stranger, pos, ContractActions.APPLY, name(charter)), "applying twice");
        expectRefused(
                helper,
                Terminals.act(stranger, pos, ContractActions.FOUND, name(uniqueName("Rival"))),
                "founding while an application is open");
        expectRefused(
                helper,
                Terminals.act(director, pos, ContractActions.APPROVE, name("Nobody")),
                "approving a player who did not apply");
        expectRefused(
                helper,
                Terminals.act(director, pos, ContractActions.APPROVE, new CompoundTag()),
                "approving with no name");
        expectRole(helper, server, stranger, Role.APPLICANT, "after the refusals");
        helper.succeed();
    }

    @GameTest
    public void onePressJoinsANewCharter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer director = visitor(helper, "Welcomer", pos).player();
        ServerPlayer joiner = visitor(helper, "Walkin", pos).player();
        // A name that sorts first, so the row cap cannot hide it.
        String charter = "!" + uniqueName("Open");
        expectDone(helper, Terminals.act(director, pos, ContractActions.FOUND, name(charter)), "founding");
        if (!state(server, joiner).charters().contains(new ContractState.Listing(charter, true))) {
            throw failure(
                    helper,
                    "a new charter is listed as open, got %s",
                    state(server, joiner).charters());
        }
        PUSHED.clear();

        expectDone(helper, Terminals.act(joiner, pos, ContractActions.APPLY, name(charter)), "joining");
        expectRole(helper, server, joiner, Role.CREW, "after one press");
        if (!Charters.charterOfOrThrow(server, director.getUUID())
                .orElseThrow()
                .applications()
                .isEmpty()) {
            throw failure(helper, "joining an open charter files no application");
        }
        expectPushed(helper, joiner, state -> state.role() == Role.CREW, "the joiner's screen shows them as crew");
        helper.succeed();
    }

    @GameTest
    public void onlyTheDirectorSetsApprovalAndTheSettingDecidesWhatAPressDoes(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer director = visitor(helper, "Gatekeeper", pos).player();
        ServerPlayer crew = visitor(helper, "Gatehand", pos).player();
        ServerPlayer later = visitor(helper, "Latecomer", pos).player();
        ServerPlayer watcher = visitor(helper, "Onlooker", pos).player();
        String charter = "!" + uniqueName("Gated");
        expectDone(helper, Terminals.act(director, pos, ContractActions.FOUND, name(charter)), "founding");
        expectDone(helper, Terminals.act(crew, pos, ContractActions.APPLY, name(charter)), "joining");
        expectRefused(
                helper,
                Terminals.act(crew, pos, ContractActions.REQUIRE_APPROVAL, new CompoundTag()),
                "a crew member turning approval on");
        if (!state(server, director).open()) {
            throw failure(helper, "a refused crew member changes nothing");
        }
        PUSHED.clear();

        requireApproval(helper, director, pos);
        if (state(server, director).open()) {
            throw failure(helper, "the Director's state should show approval on");
        }
        expectPushed(
                helper,
                watcher,
                state -> state.charters().contains(new ContractState.Listing(charter, false)),
                "a player choosing a charter is shown that it now takes applications");
        // The press is the one the client's stale JOIN button would send: the server reads the setting itself.
        expectDone(helper, Terminals.act(later, pos, ContractActions.APPLY, name(charter)), "applying");
        expectRole(helper, server, later, Role.APPLICANT, "with approval on");
        expectDone(helper, Terminals.act(director, pos, ContractActions.APPROVE, name("Latecomer")), "approving");
        expectRole(helper, server, later, Role.CREW, "after approval");
        expectRefused(
                helper,
                Terminals.act(crew, pos, ContractActions.OPEN_SIGNING, new CompoundTag()),
                "a crew member turning approval off");
        expectRefused(
                helper,
                Terminals.act(watcher, pos, ContractActions.OPEN_SIGNING, new CompoundTag()),
                "a player with no charter turning approval off");
        if (state(server, director).open()) {
            throw failure(helper, "a refused player changes nothing");
        }
        helper.succeed();
    }

    @GameTest
    public void turningApprovalOffSignsOnEveryoneWaiting(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer director = visitor(helper, "Opener", pos).player();
        ServerPlayer first = visitor(helper, "Queuehead", pos).player();
        ServerPlayer second = visitor(helper, "Queuetail", pos).player();
        String charter = uniqueName("Queued");
        expectDone(helper, Terminals.act(director, pos, ContractActions.FOUND, name(charter)), "founding");
        requireApproval(helper, director, pos);
        expectDone(helper, Terminals.act(first, pos, ContractActions.APPLY, name(charter)), "applying");
        expectDone(helper, Terminals.act(second, pos, ContractActions.APPLY, name(charter)), "applying");
        CharterId id = Charters.charterOfOrThrow(server, director.getUUID())
                .orElseThrow()
                .id();
        List<UUID> joined = new ArrayList<>();
        // Fabric events cannot be unregistered, so the listener holds only the id (#698).
        CharterEvents.JOINED.register((s, changed, player) -> {
            if (changed.id().equals(id)) {
                joined.add(player);
            }
        });
        PUSHED.clear();

        expectDone(
                helper,
                Terminals.act(director, pos, ContractActions.OPEN_SIGNING, new CompoundTag()),
                "turning approval off");
        Charter after = Charters.findOrThrow(server, id).orElseThrow();
        List<UUID> both = List.of(first.getUUID(), second.getUUID());
        if (!after.open() || !after.crew().equals(both) || !after.applications().isEmpty()) {
            throw failure(helper, "both applicants are crew, longest waiting first, got %s", after);
        }
        if (!joined.equals(both)) {
            throw failure(helper, "each of them joins once, got %s", joined);
        }
        expectPushed(helper, first, state -> state.role() == Role.CREW, "the applicant's screen shows them as crew");
        expectPushed(helper, director, state -> state.applicantCount() == 0, "the Director's list empties");
        helper.succeed();
    }

    @GameTest
    public void aPlayerWhoCannotJoinIsRefusedByAnOpenCharter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer open = visitor(helper, "Openboss", pos).player();
        ServerPlayer closed = visitor(helper, "Closedboss", pos).player();
        ServerPlayer waiting = visitor(helper, "Waiter", pos).player();
        ServerPlayer gone = visitor(helper, "Quitter", pos).player();
        String openName = uniqueName("Wide");
        String closedName = uniqueName("Narrow");
        String dormantName = "!" + uniqueName("Asleep");
        expectDone(helper, Terminals.act(open, pos, ContractActions.FOUND, name(openName)), "founding");
        expectDone(helper, Terminals.act(closed, pos, ContractActions.FOUND, name(closedName)), "founding");
        requireApproval(helper, closed, pos);
        expectDone(helper, Terminals.act(gone, pos, ContractActions.FOUND, name(dormantName)), "founding");
        expectDone(helper, Terminals.act(gone, pos, ContractActions.LEAVE, new CompoundTag()), "leaving");

        expectRefused(
                helper,
                Terminals.act(closed, pos, ContractActions.APPLY, name(openName)),
                "a player on a charter joining another");
        expectDone(helper, Terminals.act(waiting, pos, ContractActions.APPLY, name(closedName)), "applying");
        expectRefused(
                helper,
                Terminals.act(waiting, pos, ContractActions.APPLY, name(openName)),
                "a player with an application open joining another charter");
        expectRole(helper, server, waiting, Role.APPLICANT, "after the refusal");
        if (listed(state(server, gone)).contains(dormantName)) {
            throw failure(helper, "a dormant charter is not offered to join");
        }
        expectRefused(
                helper,
                Terminals.act(gone, pos, ContractActions.APPLY, name(dormantName)),
                "joining a dormant charter that is open");
        if (Charters.charterOfOrThrow(server, gone.getUUID()).isPresent()) {
            throw failure(helper, "a refused join changes nothing");
        }
        helper.succeed();
    }

    @GameTest
    public void theListsAreCappedAndSayHowManyExist(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer viewer = visitor(helper, "Browser", pos).player();
        ServerPlayer director = visitor(helper, "Crowded", pos).player();
        int cap = ContractTerminalTuning.DEFAULT.listedRows();
        int applicantCap = ContractTerminalTuning.DEFAULT.applicantRows();
        int before = state(server, viewer).charterCount();
        for (int i = 0; i < cap + 2; i++) {
            if (Charters.found(server, UUID.randomUUID(), uniqueName("Listed")).isPresent()) {
                throw failure(helper, "founding a charter for a list test should succeed");
            }
        }
        ContractState seen = state(server, viewer);
        if (seen.charters().size() != cap || seen.charterCount() != before + cap + 2) {
            throw failure(
                    helper,
                    "the charters offered are capped at %s and counted in full, got %s of %s (was %s)",
                    cap,
                    seen.charters().size(),
                    seen.charterCount(),
                    before);
        }

        expectDone(
                helper, Terminals.act(director, pos, ContractActions.FOUND, name(uniqueName("Crowded"))), "founding");
        Charter crowded = Charters.charterOfOrThrow(server, director.getUUID()).orElseThrow();
        for (int i = 0; i < cap + 2; i++) {
            if (Charters.apply(server, UUID.randomUUID(), crowded.id()).isPresent()) {
                throw failure(helper, "an application for a list test should succeed");
            }
        }
        ContractState waiting = state(server, director);
        if (waiting.applicants().size() != applicantCap || waiting.applicantCount() != cap + 2) {
            throw failure(
                    helper,
                    "the applicants listed are capped at %s and counted in full, got %s of %s",
                    applicantCap,
                    waiting.applicants().size(),
                    waiting.applicantCount());
        }
        helper.succeed();
    }

    @GameTest
    public void anApplicationMadeAnyWayReachesTheDirector(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer director = visitor(helper, "Watcher", pos).player();
        ServerPlayer applicant = visitor(helper, "Caller", pos).player();
        expectDone(
                helper, Terminals.act(director, pos, ContractActions.FOUND, name(uniqueName("Watched"))), "founding");
        Charter charter = Charters.charterOfOrThrow(server, director.getUUID()).orElseThrow();
        PUSHED.clear();

        // Not through the terminal: the charter event alone must tell the Director.
        if (Charters.apply(server, applicant.getUUID(), charter.id()).isPresent()) {
            throw failure(helper, "the application should succeed");
        }
        expectPushed(
                helper,
                director,
                state -> state.applicants().equals(List.of("Caller")) && state.applicantCount() == 1,
                "the Director sees the application at once");
        expectPushed(helper, applicant, state -> state.role() == Role.APPLICANT, "the applicant sees they are waiting");
        helper.succeed();
    }

    @GameTest
    public void withdrawingTellsTheApplicantAndTheDirector(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer director = visitor(helper, "Keeper", pos).player();
        ServerPlayer applicant = visitor(helper, "Wavering", pos).player();
        expectDone(helper, Terminals.act(director, pos, ContractActions.FOUND, name(uniqueName("Kept"))), "founding");
        requireApproval(helper, director, pos);
        expectDone(
                helper,
                Terminals.act(
                        applicant,
                        pos,
                        ContractActions.APPLY,
                        name(Charters.charterOfOrThrow(server, director.getUUID())
                                .orElseThrow()
                                .name())),
                "applying");
        PUSHED.clear();

        expectDone(helper, Terminals.act(applicant, pos, ContractActions.LEAVE, new CompoundTag()), "withdrawing");
        expectPushed(helper, applicant, state -> state.role() == Role.NONE, "the applicant's screen leaves APPLICANT");
        expectPushed(
                helper,
                director,
                state -> state.applicants().isEmpty() && state.applicantCount() == 0,
                "the Director's list loses the applicant");
        helper.succeed();
    }

    @GameTest
    public void aViewerWithNoCharterSeesCharterListChanges(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer viewer = visitor(helper, "Window", pos).player();
        // A name that sorts first, so the five-row cap cannot hide it.
        String charter = "!" + uniqueName("Fresh");
        UUID founder = UUID.randomUUID();
        PUSHED.clear();

        if (Charters.found(server, founder, charter).isPresent()) {
            throw failure(helper, "founding should succeed");
        }
        expectPushed(
                helper,
                viewer,
                state -> state.role() == Role.NONE && listed(state).contains(charter),
                "a newly founded charter appears for a player on no charter");

        PUSHED.clear();
        if (Charters.leave(server, founder).isPresent()) {
            throw failure(helper, "the lone Director leaving should succeed");
        }
        expectPushed(
                helper,
                viewer,
                state -> state.role() == Role.NONE && !listed(state).contains(charter),
                "a dormant charter leaves the list");
        helper.succeed();
    }

    @GameTest
    public void aDirectorCannotAnswerAnotherCharterApplicant(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer directorA = visitor(helper, "DirectorA", pos).player();
        ServerPlayer directorB = visitor(helper, "DirectorB", pos).player();
        ServerPlayer applicant = visitor(helper, "Candidate", pos).player();
        expectDone(
                helper, Terminals.act(directorA, pos, ContractActions.FOUND, name(uniqueName("Alpha"))), "founding A");
        requireApproval(helper, directorA, pos);
        expectDone(
                helper, Terminals.act(directorB, pos, ContractActions.FOUND, name(uniqueName("Beta"))), "founding B");
        Charter a = Charters.charterOfOrThrow(server, directorA.getUUID()).orElseThrow();
        expectDone(helper, Terminals.act(applicant, pos, ContractActions.APPLY, name(a.name())), "applying to A");

        expectRefused(
                helper,
                Terminals.act(directorB, pos, ContractActions.APPROVE, name("Candidate")),
                "B approving A's applicant");
        expectRefused(
                helper,
                Terminals.act(directorB, pos, ContractActions.DENY, name("Candidate")),
                "B denying A's applicant");
        Charter after = Charters.findOrThrow(server, a.id()).orElseThrow();
        if (!after.applications().equals(List.of(applicant.getUUID()))
                || Charters.charterOfOrThrow(server, applicant.getUUID()).isPresent()) {
            throw failure(helper, "A's application must be untouched by B");
        }
        helper.succeed();
    }

    /** #168: a dormant charter is offered, and revived, only to a player who was once a member (ADR 0026). */
    @GameTest
    public void aFormerMemberRevivesADormantCharterFromTheTerminalAndAStrangerIsRefused(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer former = visitor(helper, "Departed", pos).player();
        MockPlayer passerby = visitor(helper, "Passerby", pos);
        passerby.announceChannel(TerminalViewPayload.TYPE);
        ServerPlayer outsider = passerby.player();
        // A name that sorts first, so the row cap cannot hide it.
        String charter = "!" + uniqueName("Dormant");
        expectDone(helper, Terminals.act(former, pos, ContractActions.FOUND, name(charter)), "founding");
        expectDone(
                helper,
                Terminals.act(former, pos, ContractActions.LEAVE, new CompoundTag()),
                "the only member leaving");

        ContractState offered = state(server, former);
        if (offered.role() != Role.NONE
                || !offered.revivable().equals(List.of(charter))
                || offered.revivableCount() != 1
                || listed(offered).contains(charter)) {
            throw failure(
                    helper,
                    "the former member is offered the dormant charter to revive and not to apply to, got %s",
                    offered);
        }
        ContractState seen = state(server, outsider);
        if (seen.role() != Role.NONE || !seen.revivable().isEmpty() || seen.revivableCount() != 0) {
            throw failure(helper, "a stranger is offered nothing to revive, got %s", seen);
        }

        Charter before = Charters.findByName(server, charter).orElseThrow();
        PUSHED.clear();
        expectRefused(
                helper,
                Terminals.act(outsider, pos, ContractActions.REVIVE, name(charter)),
                "a stranger reviving by a name typed by hand");
        expectPushed(
                helper,
                outsider,
                state -> state.role() == Role.NONE && state.revivable().isEmpty(),
                "a refused player is shown where they stand");
        if (!Charters.findOrThrow(server, before.id()).orElseThrow().equals(before)) {
            throw failure(helper, "a refused revival changes nothing");
        }
        expectRefused(
                helper,
                Terminals.act(former, pos, ContractActions.REVIVE, name(uniqueName("Nowhere"))),
                "reviving a charter that does not exist");
        expectRefused(
                helper, Terminals.act(former, pos, ContractActions.REVIVE, new CompoundTag()), "reviving with no name");

        PUSHED.clear();
        expectDone(
                helper,
                Terminals.act(former, pos, ContractActions.REVIVE, name(charter)),
                "the former member reviving");
        ContractState directing = state(server, former);
        if (directing.role() != Role.DIRECTOR || !directing.charter().equals(charter)) {
            throw failure(helper, "the former member should direct the revived charter, got %s", directing);
        }
        expectPushed(
                helper,
                former,
                state -> state.role() == Role.DIRECTOR,
                "the reviver's screen shows the Director view at once");
        expectPushed(
                helper,
                outsider,
                state -> state.role() == Role.NONE && listed(state).contains(charter),
                "the revived charter now takes applications");
        expectRefused(
                helper,
                Terminals.act(outsider, pos, ContractActions.REVIVE, name(charter)),
                "reviving a charter that has a Director");
        // The mock reads what it was sent on the ticks after.
        helper.runAfterDelay(5, () -> {
            List<Optional<Component>> told = passerby.payloadsOf(TerminalViewPayload.class).stream()
                    .map(sent -> sent.view().refusal())
                    .toList();
            if (!told.equals(List.of(
                    Optional.of(CharterRefusal.NOT_A_FORMER_MEMBER.message()),
                    Optional.of(CharterRefusal.NOT_DORMANT.message())))) {
                throw failure(helper, "the page should say why each revival was refused, got %s", told);
            }
            helper.succeed();
        });
    }

    @GameTest
    public void aDormantCharterAppearsForItsFormerMembersWhenItGoesDormant(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer viewer = visitor(helper, "Remembering", pos).player();
        String charter = "!" + uniqueName("Fading");
        expectDone(helper, Terminals.act(viewer, pos, ContractActions.FOUND, name(charter)), "founding");
        PUSHED.clear();

        if (Charters.leave(server, viewer.getUUID()).isPresent()) {
            throw failure(helper, "leaving should succeed");
        }
        expectPushed(
                helper,
                viewer,
                state -> state.revivable().equals(List.of(charter)),
                "the leaver is offered the charter they left");
        helper.succeed();
    }

    @GameTest
    public void theRevivableListIsCappedAndSaysHowManyExist(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        ServerPlayer viewer = visitor(helper, "Wanderer", pos).player();
        int cap = ContractTerminalTuning.DEFAULT.revivableRows();
        for (int i = 0; i < cap + 2; i++) {
            expectDone(
                    helper,
                    Terminals.act(viewer, pos, ContractActions.FOUND, name(uniqueName("Abandoned"))),
                    "founding");
            expectDone(helper, Terminals.act(viewer, pos, ContractActions.LEAVE, new CompoundTag()), "leaving");
        }
        ContractState seen = state(server, viewer);
        if (seen.revivable().size() != cap || seen.revivableCount() != cap + 2) {
            throw failure(
                    helper,
                    "the charters to revive are capped at %s and counted in full, got %s of %s",
                    cap,
                    seen.revivable().size(),
                    seen.revivableCount());
        }
        helper.succeed();
    }

    /** A charter founded at the terminal at {@code pos} by a new mock Director, with {@code crew} joined to it. */
    private record Crewed(MockPlayer director, List<MockPlayer> crew, String name, CharterId id) {}

    private static Crewed crewed(GameTestHelper helper, BlockPos pos, String... crew) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = visitor(helper, "Boss", pos);
        String charter = uniqueName("Removals");
        expectDone(helper, Terminals.act(director.player(), pos, ContractActions.FOUND, name(charter)), "founding");
        CharterId id = Charters.findByName(server, charter).orElseThrow().id();
        List<MockPlayer> members = new ArrayList<>();
        for (String member : crew) {
            MockPlayer joiner = visitor(helper, member, pos);
            expectDone(helper, Terminals.act(joiner.player(), pos, ContractActions.APPLY, name(charter)), "joining");
            members.add(joiner);
        }
        return new Crewed(director, List.copyOf(members), charter, id);
    }

    private static CompoundTag idArg(UUID target) {
        CompoundTag args = new CompoundTag();
        args.putString(ContractActions.ID_KEY, target.toString());
        return args;
    }

    private static Optional<TerminalRefusal> pressRemove(MockPlayer by, BlockPos pos, MockPlayer target) {
        return Terminals.act(
                by.player(), pos, ContractActions.REMOVE, idArg(target.player().getUUID()));
    }

    private static Optional<TerminalRefusal> pressConfirm(MockPlayer by, BlockPos pos, MockPlayer target) {
        return Terminals.act(
                by.player(),
                pos,
                ContractActions.CONFIRM_REMOVE,
                idArg(target.player().getUUID()));
    }

    /** Both presses, the second after the wait. */
    private static Optional<TerminalRefusal> removeTwice(MockPlayer by, BlockPos pos, UUID target) {
        Optional<TerminalRefusal> first = Terminals.act(by.player(), pos, ContractActions.REMOVE, idArg(target));
        if (first.isPresent()) {
            return first;
        }
        ContractTerminal.ageArming(by.player().getUUID(), ContractState.CONFIRM_DELAY_TICKS);
        return Terminals.act(by.player(), pos, ContractActions.CONFIRM_REMOVE, idArg(target));
    }

    private static boolean onCrew(MinecraftServer server, CharterId id, MockPlayer player) {
        return Charters.findOrThrow(server, id)
                .orElseThrow()
                .crew()
                .contains(player.player().getUUID());
    }

    private static long chatLines(MockPlayer player, String... containing) {
        return player.chatMessages().stream()
                .map(Component::getString)
                .filter(line -> Arrays.stream(containing).allMatch(line::contains))
                .count();
    }

    @GameTest
    public void theDirectorRemovesACrewMemberWithASecondPressAfterAMoment(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        Crewed crewed = crewed(helper, pos, "Removed");
        MockPlayer director = crewed.director();
        MockPlayer member = crewed.crew().getFirst();
        TestMoney.spendOnDebt(server, crewed.id(), 700);
        TestMoney.deposit(server, crewed.id(), 50);

        expectDone(helper, pressRemove(director, pos, member), "the first press");
        ContractState armed = state(server, director.player());
        if (!onCrew(server, crewed.id(), member)
                || !armed.crew()
                        .armed()
                        .map(ContractState.Armed::id)
                        .equals(Optional.of(member.player().getUUID()))
                || armed.crew().armedTicksLeft() != ContractState.ARM_WINDOW_TICKS) {
            throw failure(helper, "one press should remove nobody and arm the removal, got %s", armed.crew());
        }
        // An early confirm does nothing but tell the screen again how long is left.
        PUSHED.remove(director.player().getUUID());
        expectDone(helper, pressConfirm(director, pos, member), "a confirm at once");
        if (!onCrew(server, crewed.id(), member)) {
            throw failure(helper, "a confirm within a second should be ignored");
        }
        expectPushed(helper, director.player(), state -> state.crew().armed().isPresent(), "an early confirm");
        // A plain press never removes, however long after the first: it arms again.
        ContractTerminal.ageArming(director.player().getUUID(), ContractState.CONFIRM_DELAY_TICKS);
        expectDone(helper, pressRemove(director, pos, member), "a plain second press");
        if (!onCrew(server, crewed.id(), member)
                || state(server, director.player()).crew().armedTicksLeft() != ContractState.ARM_WINDOW_TICKS) {
            throw failure(helper, "a plain press should arm afresh and remove nobody");
        }
        ContractTerminal.ageArming(director.player().getUUID(), ContractState.CONFIRM_DELAY_TICKS);
        expectDone(helper, pressConfirm(director, pos, member), "the confirming press");
        Charter after = Charters.findOrThrow(server, crewed.id()).orElseThrow();
        if (after.onRoster(member.player().getUUID())
                || !after.formerMember(member.player().getUUID())
                || after.debt() != 700
                || after.account() != 50) {
            throw failure(helper, "removing should be as leaving, and leave the money and debt, got %s", after);
        }
        expectRole(helper, server, member.player(), Role.NONE, "the removed player");
        if (!state(server, director.player()).crew().equals(ContractState.Crew.NONE)) {
            throw failure(helper, "the Director's crew list should be empty and unarmed");
        }
        helper.runAfterDelay(2, () -> {
            if (chatLines(member, "Boss removed you from " + crewed.name()) != 1) {
                throw failure(helper, "the removed player should read who did it once, got %s", member.chatMessages());
            }
            if (chatLines(director, "You removed Removed") != 1) {
                throw failure(helper, "the Director should read that it is done, got %s", director.chatMessages());
            }
            helper.succeed();
        });
    }

    @GameTest
    public void aStaleScreenOrTheWrongPlayerRemovesNobodyElse(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        Crewed crewed = crewed(helper, pos, "Alpha", "Bravo", "Charlie");
        MockPlayer director = crewed.director();
        MockPlayer alpha = crewed.crew().get(0);
        MockPlayer bravo = crewed.crew().get(1);
        MockPlayer charlie = crewed.crew().get(2);

        expectRefused(helper, pressRemove(bravo, pos, charlie), "a crew member removing another");
        expectRefused(helper, pressRemove(director, pos, director), "the Director removing themselves");
        expectRefused(
                helper,
                Terminals.act(director.player(), pos, ContractActions.REMOVE, idArg(UUID.randomUUID())),
                "removing a stranger");

        // A first press on one member is no first press on another, and a confirm with nothing armed only arms.
        expectDone(helper, pressConfirm(director, pos, alpha), "a confirm with nothing armed");
        ContractTerminal.ageArming(director.player().getUUID(), ContractState.CONFIRM_DELAY_TICKS);
        expectDone(helper, pressConfirm(director, pos, bravo), "a confirm on Bravo");
        if (!onCrew(server, crewed.id(), alpha) || !onCrew(server, crewed.id(), bravo)) {
            throw failure(helper, "a confirm on another member should remove nobody");
        }

        // A lapsed press arms again.
        ContractTerminal.ageArming(director.player().getUUID(), ContractState.ARM_WINDOW_TICKS + 1);
        expectDone(helper, pressConfirm(director, pos, bravo), "a confirm after the window");
        if (!onCrew(server, crewed.id(), bravo)) {
            throw failure(helper, "a lapsed first press should not count");
        }

        // The armed member leaves first: the confirm is refused and nobody is taken in their place.
        ContractTerminal.ageArming(director.player().getUUID(), ContractState.CONFIRM_DELAY_TICKS);
        Charters.leave(server, bravo.player().getUUID());
        expectRefused(helper, pressConfirm(director, pos, bravo), "confirming a member who has left");
        if (!onCrew(server, crewed.id(), alpha) || !onCrew(server, crewed.id(), charlie)) {
            throw failure(helper, "a stale confirm should remove nobody else");
        }

        // Opening the terminal afresh forgets the first press.
        expectDone(helper, pressRemove(director, pos, charlie), "arming Charlie");
        ContractTerminal.ageArming(director.player().getUUID(), ContractState.CONFIRM_DELAY_TICKS);
        expectDone(helper, Terminals.open(director.player(), pos), "opening the terminal again");
        expectDone(helper, pressConfirm(director, pos, charlie), "a confirm after reopening");
        if (!onCrew(server, crewed.id(), charlie)) {
            throw failure(helper, "a reopened screen should need two presses again");
        }

        // The Director changed: the old one's confirm does nothing.
        ContractTerminal.ageArming(director.player().getUUID(), ContractState.CONFIRM_DELAY_TICKS);
        Charters.leave(server, director.player().getUUID());
        expectRefused(helper, pressConfirm(director, pos, charlie), "the former Director confirming");
        if (!onCrew(server, crewed.id(), charlie)) {
            throw failure(helper, "a former Director removes nobody");
        }
        helper.succeed();
    }

    @GameTest
    public void aFirstPressInOneCharterDoesNotCountInAnother(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        Crewed crewed = crewed(helper, pos, "Mover");
        MockPlayer director = crewed.director();
        MockPlayer mover = crewed.crew().getFirst();
        expectDone(helper, pressRemove(director, pos, mover), "arming");

        // The same Director and the same player, now together in a new charter.
        Charters.leave(server, mover.player().getUUID());
        Charters.leave(server, director.player().getUUID());
        String second = uniqueName("Second");
        expectDone(helper, Terminals.act(director.player(), pos, ContractActions.FOUND, name(second)), "founding");
        CharterId id = Charters.findByName(server, second).orElseThrow().id();
        expectDone(helper, Terminals.act(mover.player(), pos, ContractActions.APPLY, name(second)), "joining");

        ContractTerminal.ageArming(director.player().getUUID(), ContractState.CONFIRM_DELAY_TICKS);
        expectDone(helper, pressConfirm(director, pos, mover), "confirming in the new charter");
        if (!onCrew(server, id, mover)) {
            throw failure(helper, "a first press in the old charter should not count in the new one");
        }
        helper.succeed();
    }

    @GameTest
    public void twoMembersWithOneNameCanEachBeRemoved(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        Crewed crewed = crewed(helper, pos, "Twin", "Twin");
        MockPlayer second = crewed.crew().get(1);
        expectDone(helper, removeTwice(crewed.director(), pos, second.player().getUUID()), "removing one Twin");
        if (onCrew(server, crewed.id(), second)
                || !onCrew(server, crewed.id(), crewed.crew().getFirst())) {
            throw failure(helper, "the Twin whose row was pressed should be the one removed");
        }
        helper.succeed();
    }

    @GameTest
    public void theRestOfTheCrewIsToldOfARemovalAndOfALeaver(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        Crewed crewed = crewed(helper, pos, "Gone", "Quits", "Stays");
        MockPlayer gone = crewed.crew().get(0);
        MockPlayer quits = crewed.crew().get(1);
        MockPlayer stays = crewed.crew().get(2);
        expectDone(helper, removeTwice(crewed.director(), pos, gone.player().getUUID()), "removing");
        Charters.leave(server, quits.player().getUUID());
        helper.runAfterDelay(2, () -> {
            if (chatLines(stays, "Boss removed Gone from " + crewed.name()) != 1
                    || chatLines(stays, "Quits left " + crewed.name()) != 1
                    || chatLines(crewed.director(), "Quits left " + crewed.name()) != 1
                    || chatLines(gone, "removed Gone") != 0
                    || chatLines(crewed.director(), "Boss removed Gone") != 0) {
                throw failure(
                        helper,
                        "crew %s, Director %s, removed %s",
                        stays.chatMessages(),
                        crewed.director().chatMessages(),
                        gone.chatMessages());
            }
            helper.succeed();
        });
    }

    @GameTest
    public void aMemberRemovedWhileAwayIsToldOnceWhenTheyNextJoin(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos pos = place(helper);
        Crewed crewed = crewed(helper, pos, "Away");
        MockPlayer member = crewed.crew().getFirst();
        UUID id = member.player().getUUID();
        server.services().nameToIdCache().add(new NameAndId(id, "Away"));
        member.leave();

        expectDone(helper, removeTwice(crewed.director(), pos, id), "removing an offline member");
        if (Charters.findOrThrow(server, crewed.id()).orElseThrow().onRoster(id)) {
            throw failure(helper, "an offline member should be removed");
        }
        // The notice is saved with the world, so a restart before they come back does not lose it.
        Tag saved = CharterData.CODEC
                .encodeStart(NbtOps.INSTANCE, CharterData.get(server))
                .getOrThrow();
        CharterData loaded = CharterData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        Tag resaved = CharterData.CODEC.encodeStart(NbtOps.INSTANCE, loaded).getOrThrow();
        if (!((CompoundTag) saved).contains("removals") || !saved.equals(resaved)) {
            throw failure(helper, "an untold removal should survive a save and load, got %s", saved);
        }
        MockPlayer back = MockPlayers.join(helper, "Away", id);
        helper.runAfterDelay(2, () -> {
            if (chatLines(back, "Boss removed you from " + crewed.name()) != 1) {
                throw failure(helper, "the removed player should be told on joining, got %s", back.chatMessages());
            }
            back.leave();
            MockPlayer again = MockPlayers.join(helper, "Away", id);
            helper.runAfterDelay(2, () -> {
                if (chatLines(again, "removed you") != 0) {
                    throw failure(helper, "the removal is told once, got %s", again.chatMessages());
                }
                helper.succeed();
            });
        });
    }

    @GameTest
    public void aSeatedMemberKeepsTheirSeatAsALeaverDoesAndCannotBoardAgain(GameTestHelper helper) {
        BlockPos pos = place(helper);
        Crewed crewed = crewed(helper, pos, "Rider");
        ServerPlayer rider = crewed.crew().getFirst().player();
        PodEntity pod = Objects.requireNonNull(PodRegistry.POD.create(helper.getLevel(), EntitySpawnReason.TRIGGERED));
        pod.setPos(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4))));
        pod.setNoGravity(true);
        PodComponents.register(pod, crewed.id());
        helper.getLevel().addFreshEntity(pod);
        if (!rider.startRiding(pod)) {
            throw failure(helper, "a crew member should board the charter's Mole");
        }

        try {
            expectDone(helper, removeTwice(crewed.director(), pos, rider.getUUID()), "removing a seated member");
            if (rider.getVehicle() != pod) {
                throw failure(helper, "a removed member is not thrown out of their seat, deep down or anywhere");
            }
            // The seat is all they keep: no hold, no jettison, and no consumable on the charter's Mole.
            if (PodMenu.open(rider, pod).isEmpty()) {
                throw failure(helper, "a removed member should not open the pod's hold");
            }
            pod.setHull(pod.maxHull() / 2);
            ItemStack nanobots = new ItemStack(RepairRegistry.item(Consumable.HULL_NANOBOTS));
            rider.setItemInHand(InteractionHand.MAIN_HAND, nanobots);
            nanobots.use(helper.getLevel(), rider, InteractionHand.MAIN_HAND);
            if (pod.hull() != pod.maxHull() / 2 || nanobots.getCount() != 1) {
                throw failure(helper, "a removed member's consumable should do nothing to the charter's Mole");
            }
            rider.stopRiding();
            if (rider.startRiding(pod)) {
                throw failure(helper, "a removed member should not board the charter's Mole again");
            }
        } finally {
            pod.discard();
        }
        helper.succeed();
    }

    @GameTest
    public void theJoinNoticeReadsForAnApprovalAndForABulkSignOn(GameTestHelper helper) {
        BlockPos pos = place(helper);
        Crewed crewed = crewed(helper, pos);
        MockPlayer director = crewed.director();
        requireApproval(helper, director.player(), pos);
        List<MockPlayer> hopefuls = new ArrayList<>();
        for (String hopeful : List.of("Approved", "Bulkone", "Bulktwo")) {
            MockPlayer applicant = visitor(helper, hopeful, pos);
            expectDone(
                    helper,
                    Terminals.act(applicant.player(), pos, ContractActions.APPLY, name(crewed.name())),
                    "applying");
            hopefuls.add(applicant);
        }
        expectDone(
                helper, Terminals.act(director.player(), pos, ContractActions.APPROVE, name("Approved")), "approving");
        expectDone(
                helper,
                Terminals.act(director.player(), pos, ContractActions.OPEN_SIGNING, new CompoundTag()),
                "turning approval off");
        helper.runAfterDelay(2, () -> {
            for (MockPlayer joiner : hopefuls) {
                String who = joiner.player().getGameProfile().name();
                if (chatLines(joiner, "Signed on with " + crewed.name()) != 1
                        || chatLines(director, who + " signed on with " + crewed.name()) != 1) {
                    throw failure(
                            helper,
                            "%s and the Director should each read one join line, got %s and %s",
                            who,
                            joiner.chatMessages(),
                            director.chatMessages());
                }
            }
            helper.succeed();
        });
    }

    @GameTest
    public void savedDataOfVersionFiveIsStillRead(GameTestHelper helper) {
        CharterData data = new CharterData();
        UUID director = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        CharterId id = CharterId.random();
        data.found(director, "Kept", id);
        data.signOn(member, id);
        CompoundTag saved = (CompoundTag)
                CharterData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        CompoundTag older = saved.copy();
        older.putInt("version", 5);
        older.remove("removals");
        CharterData read = CharterData.CODEC.parse(NbtOps.INSTANCE, older).getOrThrow();
        if (!read.isReadable() || read.charterOf(member).isEmpty()) {
            throw failure(helper, "version 5 should still be read, got %s", older);
        }
        helper.succeed();
    }

    /** The state last pushed to each player since the log was cleared. */
    private static final Map<UUID, ContractState> PUSHED = new HashMap<>();

    static {
        ContractTerminal.PUSHED.register((player, state) -> PUSHED.put(player.getUUID(), state));
    }

    private static void expectPushed(
            GameTestHelper helper, ServerPlayer player, Predicate<ContractState> wanted, String what) {
        ContractState last = PUSHED.get(player.getUUID());
        if (last == null || !wanted.test(last)) {
            throw failure(
                    helper,
                    "%s: last state pushed to %s was %s",
                    what,
                    player.getGameProfile().name(),
                    String.valueOf(last));
        }
    }
}
