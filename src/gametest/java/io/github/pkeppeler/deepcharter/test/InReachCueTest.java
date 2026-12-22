package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.CueLines.keyOf;
import static io.github.pkeppeler.deepcharter.test.support.CueLines.names;
import static io.github.pkeppeler.deepcharter.test.support.CueLines.told;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1880's in-reach cue: a pod at rest names on the action bar the terminals its seat can open,
 * once a stop. Each case has a batch of its own, because the cue reads every terminal round the pod and a neighbour's
 * would stand in reach. ServiceApronTest drives the apron itself: the stop short at its mouth and the full line on
 * its stop line.
 */
public class InReachCueTest {
    /** SeatedTerminalsTest's floor: 14 by 14 stone with 6 rows of air above it. */
    private static final String GROUND = "deepcharter-test:seated_terminals_ground";
    /** Where the pod parks, in the test's own coordinates: the middle of the floor. */
    private static final Vec3 PARKED = new Vec3(6.5, 1, 6.5);

    private static final String IN_REACH = "message.deepcharter.terminal.in_reach";
    private static final String IN_REACH_CLOSER = "message.deepcharter.terminal.in_reach.closer";
    private static final String IN_REACH_HOW = "message.deepcharter.terminal.in_reach.how";
    private static final String CONTRACTS = "deepcharter.terminal.short.contract_terminal";
    private static final int EMPTY_SLOT = 8;
    /** Ticks past the cue's five at rest and its first look again: a cue that would come has come by then. */
    private static final int QUIET_TICKS = 30;

    private static final int MAX_TICKS = 200;

    private static final AtomicInteger NAMES = new AtomicInteger();

    private static BlockPos terminal(GameTestHelper helper, TerminalType type, BlockPos relative) {
        BlockPos pos = helper.absolutePos(relative);
        TerminalBlock.place(helper.getLevel(), pos, type.block().defaultBlockState(), 3);
        return pos;
    }

    private static MockPlayer pilot(GameTestHelper helper, String role) {
        MockPlayer mock = MockPlayers.join(helper, "cue-" + role + "-" + NAMES.incrementAndGet());
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.player().getInventory().setSelectedSlot(EMPTY_SLOT);
        return mock;
    }

    private static PodEntity boarded(GameTestHelper helper, MockPlayer pilot) {
        PodEntity pod = helper.spawn(PodRegistry.POD, PARKED);
        if (!pilot.player().startRiding(pod, true, false)) {
            throw failure(
                    helper,
                    "%s should board the pod",
                    pilot.player().getGameProfile().name());
        }
        pod.positionRider(pilot.player());
        return pod;
    }

    /** Moves the pod by {@code offset}, rider and all. */
    private static void move(PodEntity pod, MockPlayer pilot, Vec3 offset) {
        pod.setPos(pod.position().add(offset));
        pod.positionRider(pilot.player());
    }

    private static void expectCues(GameTestHelper helper, MockPlayer pilot, long cues, String when) {
        expect(
                helper,
                told(pilot.actionBarMessages(), IN_REACH) == cues,
                "%s the pilot should have been told %s times what is in reach, was told %s",
                when,
                cues,
                pilot.actionBarMessages());
    }

    /**
     * A pod rests by a pump with no power: the line says where the fuse goes, no tone plays and nothing is named as in
     * reach. Caught: a cue that names a dead terminal and confirms the stop, which a click then refuses.
     */
    @GameTest(environment = "deepcharter-test:in_reach_cue_dead", structure = GROUND, maxTicks = MAX_TICKS)
    public void deadTerminalIsNotNamed(GameTestHelper helper) {
        terminal(helper, TerminalTypes.FUEL_PUMP, new BlockPos(9, 1, 6));
        MockPlayer pilot = pilot(helper, "dead");
        PodEntity pod = boarded(helper, pilot);
        String noPower = TerminalRefusal.NO_POWER.translationKey();
        helper.startSequence()
                .thenWaitUntil(() -> expect(
                        helper,
                        told(pilot.actionBarMessages(), noPower) == 1,
                        "the pilot should be told why, was told %s",
                        pilot.actionBarMessages()))
                .thenIdle(QUIET_TICKS)
                .thenExecute(() -> {
                    expect(
                            helper,
                            told(pilot.actionBarMessages(), noPower) == 1,
                            "once a rest, was told %s",
                            pilot.actionBarMessages());
                    expectCues(helper, pilot, 0, "with no power");
                    expect(
                            helper,
                            !pilot.soundsHeard()
                                    .contains(DeepSound.UI_CONFIRM.event().location()),
                            "no confirm tone for a dead terminal, heard %s",
                            pilot.soundsHeard());
                    pod.discard();
                })
                .thenSucceed();
    }

    /**
     * A terminal stands in reach and in sight; another stands in reach behind a stone wall. The cue names the
     * one alone, as the seat opens only it, and names the other neither in reach nor closer. Caught: a cue that
     * names a terminal by distance alone, which a click then refuses.
     */
    @GameTest(environment = "deepcharter-test:in_reach_cue_wall", structure = GROUND, maxTicks = MAX_TICKS)
    public void walledTerminalIsNotNamed(GameTestHelper helper) {
        terminal(helper, ContractTerminal.TYPE, new BlockPos(9, 1, 6));
        terminal(helper, ContractTerminal.TYPE, new BlockPos(6, 1, 10));
        for (int x = 3; x <= 10; x++) {
            for (int y = 1; y <= 5; y++) {
                helper.setBlock(new BlockPos(x, y, 9), Blocks.STONE.defaultBlockState());
            }
        }
        MockPlayer pilot = pilot(helper, "wall");
        PodEntity pod = boarded(helper, pilot);
        helper.startSequence()
                .thenWaitUntil(() -> expectCues(helper, pilot, 1, "at rest"))
                .thenExecute(() -> {
                    List<List<String>> names = names(pilot.actionBarMessages().stream()
                            .filter(line -> keyOf(line).equals(IN_REACH))
                            .findFirst()
                            .orElseThrow());
                    expect(
                            helper,
                            names.equals(List.of(List.of(CONTRACTS))),
                            "only the one in sight should be named, named %s",
                            names);
                    expect(
                            helper,
                            told(pilot.actionBarMessages(), IN_REACH_CLOSER) == 0,
                            "a terminal behind a wall is no terminal to drive closer to, was told %s",
                            pilot.actionBarMessages());
                    pod.discard();
                })
                .thenSucceed();
    }

    /**
     * A pod nudged a block in the bay and at rest again is not told again, nor is chat; a pod driven five blocks off
     * and back is told again, still without chat, which says how to open a terminal once a join. Caught: a cue that
     * repeats on every stop, one that never comes back, and a how-to on every cue.
     */
    @GameTest(environment = "deepcharter-test:in_reach_cue_nudge", structure = GROUND, maxTicks = MAX_TICKS)
    public void nudgingIsQuietAndReturningCuesAgain(GameTestHelper helper) {
        terminal(helper, ContractTerminal.TYPE, new BlockPos(9, 1, 6));
        MockPlayer pilot = pilot(helper, "nudge");
        PodEntity pod = boarded(helper, pilot);
        Vec3 away = new Vec3(0, 0, 5);
        helper.startSequence()
                .thenWaitUntil(() -> expectCues(helper, pilot, 1, "at rest"))
                .thenExecute(() -> move(pod, pilot, new Vec3(-1, 0, 0)))
                .thenIdle(QUIET_TICKS)
                .thenExecute(() -> expectCues(helper, pilot, 1, "nudged a block and at rest again"))
                .thenExecute(() -> move(pod, pilot, away))
                .thenIdle(2)
                .thenExecute(() -> move(pod, pilot, away.reverse()))
                .thenWaitUntil(() -> expectCues(helper, pilot, 2, "back from five blocks off"))
                .thenExecute(() -> {
                    expect(
                            helper,
                            told(pilot.chatMessages(), IN_REACH_HOW) == 1,
                            "chat should say how to open a terminal once a join, said %s",
                            pilot.chatMessages());
                    pod.discard();
                })
                .thenSucceed();
    }

    /**
     * A pod held still against a ceiling with its thrust on is flying, not at rest, and is not cued; let down, it is.
     * Caught: a cue from a hovering pod, which a pilot holding a station reads as parked.
     */
    @GameTest(environment = "deepcharter-test:in_reach_cue_hover", structure = GROUND, maxTicks = MAX_TICKS)
    public void aHoveringPodIsNotCued(GameTestHelper helper) {
        terminal(helper, ContractTerminal.TYPE, new BlockPos(9, 1, 6));
        MockPlayer pilot = pilot(helper, "hover");
        PodEntity pod = boarded(helper, pilot);
        AABB box = pod.getBoundingBox();
        int ceiling = Mth.ceil(box.maxY);
        for (int x = Mth.floor(box.minX) - 1; x <= Mth.floor(box.maxX) + 1; x++) {
            for (int z = Mth.floor(box.minZ) - 1; z <= Mth.floor(box.maxZ) + 1; z++) {
                helper.getLevel().setBlockAndUpdate(new BlockPos(x, ceiling, z), Blocks.STONE.defaultBlockState());
            }
        }
        pilot.setInput(Inputs.JUMP);
        helper.startSequence()
                .thenIdle(QUIET_TICKS)
                .thenExecute(() -> {
                    expect(helper, pod.flying(), "the pod under its ceiling should be flying");
                    expectCues(helper, pilot, 0, "hovering");
                    pilot.releaseInput();
                })
                .thenWaitUntil(() -> expectCues(helper, pilot, 1, "let down"))
                .thenExecute(pod::discard)
                .thenSucceed();
    }

    /**
     * A pod at rest with no terminal near is not cued; a terminal set down in reach while it rests is named without
     * the pod moving. Caught: a cue that looks once, five ticks after the stop, and misses a terminal not yet there
     * (a chunk still loading).
     */
    @GameTest(environment = "deepcharter-test:in_reach_cue_late", structure = GROUND, maxTicks = MAX_TICKS)
    public void terminalSetDownBesideTheRestingPodIsNamed(GameTestHelper helper) {
        MockPlayer pilot = pilot(helper, "late");
        PodEntity pod = boarded(helper, pilot);
        helper.startSequence()
                .thenIdle(QUIET_TICKS)
                .thenExecute(() -> {
                    expectCues(helper, pilot, 0, "with nothing near");
                    terminal(helper, ContractTerminal.TYPE, new BlockPos(9, 1, 6));
                })
                .thenWaitUntil(() -> expectCues(helper, pilot, 1, "once the pump stands in reach"))
                .thenExecute(pod::discard)
                .thenSucceed();
    }
}
