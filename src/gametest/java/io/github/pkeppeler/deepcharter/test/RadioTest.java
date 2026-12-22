package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.transmission.Radio;
import io.github.pkeppeler.deepcharter.transmission.RadioLine;
import io.github.pkeppeler.deepcharter.transmission.RadioState;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameType;

/** Server GameTests of Hal on the pod radio (#2203): who hears which line, and that none comes twice or late. */
public class RadioTest {
    @GameTest
    public void halIsOnTheFirstPodAndNoOther(GameTestHelper helper) {
        MockPlayer mock = survivor(helper, "RadioFirst");
        PodEntity first = helper.spawn(PodRegistry.POD, 2, 1, 2);
        PodEntity second = helper.spawn(PodRegistry.POD, 5, 1, 2);
        board(helper, mock, first);
        TestTicks.each(helper, () -> {
            if (first.tickCount == 3) {
                expect(helper, mock, first, Set.of(RadioLine.BOARD));
                mock.player().stopRiding();
                board(helper, mock, second);
            } else if (first.tickCount == 6) {
                PodEvents.BORED.invoker().onBored(second);
                PodEvents.HARD_LANDED.invoker().onHardLanded(second);
                expect(helper, mock, first, Set.of(RadioLine.BOARD));
                done(helper, mock, first, second);
            }
        });
    }

    /** A moment met passes over the earlier ones, so their lines are never said after it. */
    @GameTest
    public void aLaterMomentPassesTheEarlierOnes(GameTestHelper helper) {
        MockPlayer mock = survivor(helper, "RadioDriller");
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        board(helper, mock, pod);
        TestTicks.each(helper, () -> {
            if (pod.tickCount != 3) {
                return;
            }
            // Before the first dig a hard landing is not Hal's moment: it would add to what a new player reads.
            PodEvents.HARD_LANDED.invoker().onHardLanded(pod);
            expect(helper, mock, pod, Set.of(RadioLine.BOARD));
            PodEvents.BORED.invoker().onBored(pod);
            expect(helper, mock, pod, Set.of(RadioLine.BOARD, RadioLine.DRIVE, RadioLine.DRILL));
            PodEvents.HARD_LANDED.invoker().onHardLanded(pod);
            expect(
                    helper,
                    mock,
                    pod,
                    Set.of(RadioLine.BOARD, RadioLine.DRIVE, RadioLine.DRILL, RadioLine.HARD_LANDING));
            done(helper, mock, pod);
        });
    }

    /** A crew in one place: each has a Hal of their own, at their own moment. */
    @GameTest
    public void eachPlayerHasTheirOwnHal(GameTestHelper helper) {
        MockPlayer early = survivor(helper, "RadioEarly");
        MockPlayer late = survivor(helper, "RadioLate");
        PodEntity first = helper.spawn(PodRegistry.POD, 2, 1, 2);
        PodEntity second = helper.spawn(PodRegistry.POD, 5, 1, 2);
        board(helper, early, first);
        TestTicks.each(helper, () -> {
            if (first.tickCount == 3) {
                PodEvents.BORED.invoker().onBored(first);
                board(helper, late, second);
            } else if (first.tickCount == 6) {
                expect(helper, early, first, Set.of(RadioLine.BOARD, RadioLine.DRIVE, RadioLine.DRILL));
                expect(helper, late, second, Set.of(RadioLine.BOARD));
                late.leave();
                done(helper, early, first, second);
            }
        });
    }

    /** The lights are the one moment heard on foot, and only beside the first pod. */
    @GameTest
    public void theLightsAreHeardBesideTheFirstPodOnly(GameTestHelper helper) {
        MockPlayer beside = survivor(helper, "RadioBeside");
        MockPlayer away = survivor(helper, "RadioAway");
        PodEntity first = helper.spawn(PodRegistry.POD, 2, 1, 2);
        PodEntity second = helper.spawn(PodRegistry.POD, 5, 1, 2);
        board(helper, beside, first);
        board(helper, away, second);
        TestTicks.each(helper, () -> {
            if (first.tickCount != 3) {
                return;
            }
            PodEvents.BORED.invoker().onBored(first);
            PodEvents.BORED.invoker().onBored(second);
            beside.player().stopRiding();
            away.player().stopRiding();
            away.teleportTo(helper.getLevel(), away.player().position().add(0, 100, 0), 0f, 0f);
            Radio.lightsOn(beside.player());
            Radio.lightsOn(away.player());
            expect(
                    helper,
                    beside,
                    first,
                    Set.of(RadioLine.BOARD, RadioLine.DRIVE, RadioLine.DRILL, RadioLine.LIGHTS_ON));
            expect(helper, away, second, Set.of(RadioLine.BOARD, RadioLine.DRIVE, RadioLine.DRILL));
            away.leave();
            done(helper, beside, first, second);
        });
    }

    @GameTest
    public void aSpectatorMeetsNobody(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "RadioGhost");
        mock.player().setGameMode(GameType.SPECTATOR);
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        board(helper, mock, pod);
        TestTicks.each(helper, () -> {
            if (pod.tickCount != 3) {
                return;
            }
            RadioState state = state(helper, mock);
            if (!state.equals(RadioState.NONE)) {
                throw failure(helper, "a spectator should have nothing from Hal, got %s", state);
            }
            done(helper, mock, pod);
        });
    }

    /** A state of a newer build: the player hears nothing, nothing throws, and it is kept. */
    @GameTest
    public void anUnreadableStateIsLeftAlone(GameTestHelper helper) {
        MockPlayer mock = survivor(helper, "RadioNewer");
        UnreadableChecks.makeUnreadable(mock.player(), Radio.STATE);
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        board(helper, mock, pod);
        TestTicks.each(helper, () -> {
            if (pod.tickCount != 3) {
                return;
            }
            UnreadableChecks.assertNoThrow(
                    helper,
                    "radio",
                    java.util.Map.of(
                            "drill", () -> PodEvents.BORED.invoker().onBored(pod),
                            "landing", () -> PodEvents.HARD_LANDED.invoker().onHardLanded(pod),
                            "lights", () -> Radio.lightsOn(mock.player())));
            if (!(mock.player().getAttached(Radio.STATE) instanceof Versioned.Unreadable<RadioState>)) {
                throw failure(helper, "the unreadable state was replaced");
            }
            done(helper, mock, pod);
        });
    }

    private static MockPlayer survivor(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.SURVIVAL);
        return mock;
    }

    private static void board(GameTestHelper helper, MockPlayer mock, PodEntity pod) {
        if (!mock.player().startRiding(pod)) {
            throw failure(helper, "%s could not mount the pod", mock.player().getScoreboardName());
        }
    }

    private static RadioState state(GameTestHelper helper, MockPlayer mock) {
        return Versioned.readable(mock.player(), Radio.STATE)
                .orElseThrow(() -> failure(helper, "the radio state is unreadable"));
    }

    private static void expect(GameTestHelper helper, MockPlayer mock, PodEntity first, Set<RadioLine> over) {
        RadioState expected = new RadioState(Optional.of(first.getUUID()), over);
        RadioState state = state(helper, mock);
        if (!state.equals(expected)) {
            throw failure(helper, "%s: expected %s, got %s", mock.player().getScoreboardName(), expected, state);
        }
    }

    private static void done(GameTestHelper helper, MockPlayer mock, PodEntity... pods) {
        for (PodEntity pod : pods) {
            pod.discard();
        }
        mock.leave();
        helper.succeed();
    }
}
