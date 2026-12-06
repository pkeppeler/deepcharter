package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.PARTS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.clearFloor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.count;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectDone;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectRefused;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.give;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.madeSince;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.repairTheConsole;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.stand;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.GameType;

/**
 * Server GameTests for #1951: at the hangar console a charter member assembles a Mole for an online crewmate who holds
 * no place. The parts come from the presser's pack and the Mole fills the crewmate's place; the presser's place is
 * untouched, and the rule of one Mole a player (ADR 0117) holds for both.
 */
public class MoleForCrewmateTest {
    /** Ticks after which the mock has recorded what the server told it. */
    private static final int MESSAGE_TICKS = 4;

    private static Optional<TerminalRefusal> assembleFor(MockPlayer presser, BlockPos console, UUID crewmate) {
        CompoundTag args = new CompoundTag();
        args.putString(HangarTerminal.FOR_KEY, crewmate.toString());
        return Terminals.act(presser.player(), console, HangarTerminal.ASSEMBLE_MOLE, args);
    }

    /** The crewmates the console offers {@code viewer} to assemble a Mole for. */
    private static List<UUID> offered(GameTestHelper helper, MockPlayer viewer, BlockPos console) {
        return HangarTerminal.view(
                        server(helper),
                        viewer.player(),
                        Charters.readableCharterOf(
                                server(helper), viewer.player().getUUID()),
                        console)
                .crewmates()
                .stream()
                .map(HangarView.Crewmate::id)
                .toList();
    }

    private static Optional<UUID> placeOf(GameTestHelper helper, MockPlayer mock) {
        return HangarData.readable(server(helper))
                .orElseThrow(() -> failure(helper, "the hangar data is unreadable"))
                .slotOf(mock.player().getUUID())
                .map(HangarData.Slot::pod);
    }

    private static boolean told(MockPlayer mock, String key) {
        return mock.actionBarMessages().stream()
                .anyMatch(message -> message.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals(key));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aMemberAssemblesAMoleForACrewmateIntoTheCrewmatesPlace(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    repairTheConsole(helper);
                    MockPlayer director = member(helper, "Director");
                    MockPlayer crew = MockPlayers.join(helper, "Crew");
                    crew.player().setGameMode(GameType.SURVIVAL);
                    MockPlayer outsider = member(helper, "Outsider");
                    BlockPos console = console(helper, director);
                    stand(helper, crew, console);
                    CharterId charter = charterOf(helper, director).id();
                    expect(
                            helper,
                            Charters.apply(server(helper), crew.player().getUUID(), charter)
                                            .isEmpty()
                                    && Charters.approve(
                                                    server(helper),
                                                    director.player().getUUID(),
                                                    crew.player().getUUID())
                                            .isEmpty(),
                            "the crew member joins the director's charter");

                    // The director has a Mole of their own: building for a crewmate is not a second one of theirs.
                    PARTS.forEach(part -> give(director.player(), part, 1));
                    expectDone(helper, act(director.player(), console, HangarTerminal.ASSEMBLE_MOLE), "own Mole");
                    Optional<UUID> directorsPlace = placeOf(helper, director);
                    expect(helper, directorsPlace.isPresent(), "the director's Mole holds their place");
                    expect(
                            helper,
                            offered(helper, director, console)
                                    .equals(List.of(crew.player().getUUID())),
                            "the console offers the crewmate with no Mole, and only them: offered %s",
                            offered(helper, director, console));

                    expectRefused(
                            helper,
                            assembleFor(director, console, outsider.player().getUUID()),
                            "a Mole for a player of another charter");
                    expect(helper, placeOf(helper, outsider).isEmpty(), "the outsider gets no place");

                    PARTS.forEach(part -> give(director.player(), part, 1));
                    Set<UUID> made = Set.copyOf(madeSince(helper, before).stream()
                            .map(PodEntity::getUUID)
                            .toList());
                    expectDone(
                            helper, assembleFor(director, console, crew.player().getUUID()), "a Mole for the crewmate");
                    List<PodEntity> fresh = madeSince(helper, before).stream()
                            .filter(pod -> !made.contains(pod.getUUID()))
                            .toList();
                    expect(helper, fresh.size() == 1, "one pod is made for the crewmate, got %s", fresh.size());
                    PodEntity theirs = fresh.getFirst();
                    expect(
                            helper,
                            placeOf(helper, crew).equals(Optional.of(theirs.getUUID())),
                            "the new Mole holds the crewmate's place");
                    expect(
                            helper,
                            placeOf(helper, director).equals(directorsPlace),
                            "the director's place is unchanged");
                    expect(
                            helper,
                            PodComponents.registration(theirs)
                                    .orElseThrow()
                                    .owner()
                                    .equals(charter),
                            "the Mole is registered to the shared charter");
                    expect(
                            helper,
                            PARTS.stream().allMatch(part -> count(director.player(), part) == 0),
                            "the four parts came from the presser's pack");
                    expect(
                            helper,
                            offered(helper, director, console).isEmpty(),
                            "a crewmate with a Mole is offered no more");

                    // Wrecked, the crewmate's Mole still holds their place: still not offered, and refused.
                    theirs.damageHull(theirs.maxHull());
                    expect(helper, Wrecks.isWreck(theirs), "the crewmate's Mole is a wreck");
                    expect(
                            helper,
                            offered(helper, director, console).isEmpty(),
                            "a crewmate with a wreck is not offered");
                    PARTS.forEach(part -> give(director.player(), part, 1));
                    expectRefused(
                            helper,
                            assembleFor(director, console, crew.player().getUUID()),
                            "a second Mole for a crewmate with a wreck");
                    expect(
                            helper,
                            PARTS.stream().allMatch(part -> count(director.player(), part) == 1),
                            "the refusal takes no part");
                    clearFloor(helper);
                    helper.runAfterDelay(MESSAGE_TICKS, () -> {
                        expect(
                                helper,
                                told(director, "deepcharter.hangar.assembled_for"),
                                "the presser is told whose Mole they built: %s",
                                director.actionBarMessages());
                        expect(
                                helper,
                                told(director, "deepcharter.hangar.refusal.crewmate_gone"),
                                "a Mole for an outsider says why: %s",
                                director.actionBarMessages());
                        expect(
                                helper,
                                told(director, "deepcharter.hangar.refusal.crewmate_held"),
                                "a Mole for a crewmate with a wreck says why: %s",
                                director.actionBarMessages());
                        helper.succeed();
                    });
                }));
    }
}
