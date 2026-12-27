package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;

/**
 * What a server GameTest expects of a terminal press. A failure also says what each player the test joined with its helper was last told on
 * the action bar, which is the line a refusal sends, and which pods stand near them.
 */
public final class TerminalAnswers {
    /** Blocks round a player in which a pod is named: past the reach of the terminal and its parked radius together. */
    private static final double NEAR = 16;

    private TerminalAnswers() {}

    public static void expectDone(GameTestHelper helper, Optional<TerminalRefusal> refusal, String what) {
        if (refusal.isPresent()) {
            throw failure(helper, "%s should succeed, was refused: %s%s", what, refusal.get(), seen(helper));
        }
    }

    /** Expects the press refused by its action, not by the terminal. */
    public static void expectRefused(GameTestHelper helper, Optional<TerminalRefusal> actual, String what) {
        expectRefused(helper, TerminalRefusal.ACTION_REFUSED, actual, what);
    }

    public static void expectRefused(
            GameTestHelper helper, TerminalRefusal expected, Optional<TerminalRefusal> actual, String what) {
        if (!actual.equals(Optional.of(expected))) {
            throw failure(helper, "%s should be refused with %s, got %s%s", what, expected, actual, seen(helper));
        }
    }

    private static String seen(GameTestHelper helper) {
        return MockPlayers.of(MockPlayers.testInfo(helper)).stream()
                .map(TerminalAnswers::seenBy)
                .collect(Collectors.joining());
    }

    private static String seenBy(MockPlayer mock) {
        // A send of this tick is not read yet.
        mock.readSent();
        List<Component> told = mock.actionBarMessages();
        String line = told.isEmpty() ? "nothing" : told.getLast().toString();
        // entity-query: round a player of the test, who stands in a chunk that ticks
        List<PodEntity> pods = mock.player()
                .level()
                .getEntitiesOfClass(
                        PodEntity.class, mock.player().getBoundingBox().inflate(NEAR), pod -> true);
        return "; %s was last told %s, pods near: %s"
                .formatted(
                        mock.player().getScoreboardName(),
                        line,
                        pods.stream().map(TerminalAnswers::describe).toList());
    }

    private static String describe(PodEntity pod) {
        return "%s of %s%s, riders %s"
                .formatted(
                        pod.getType().toShortString(),
                        PodComponents.ownerCharter(pod).map(Charter::name).orElse("no charter"),
                        Wrecks.isWreck(pod) ? ", a wreck" : "",
                        pod.getPassengers().stream()
                                .map(rider -> rider.getScoreboardName())
                                .toList());
    }
}
