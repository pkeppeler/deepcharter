package io.github.pkeppeler.deepcharter.test.support;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.network.chat.Component;

/**
 * Fails a test that succeeded with a sequence unfinished: the ticker drops it, so its assertions never run (#1107).
 * A sequence that is meant to stay unfinished is marked with {@link SequenceProgress#deepcharter$watch}.
 */
public final class PendingSequences {
    private PendingSequences() {}

    /**
     * Fails {@code info} if it has succeeded and left a sequence unfinished. Called by {@code GameTestInfoMixin} after
     * each tick's test code, once every sequence has had its turn, and for a test that succeeded outside its tick, as
     * it finishes. A test that failed keeps its own failure.
     */
    public static void judge(GameTestInfo info) {
        if (!info.hasSucceeded()) {
            return;
        }
        List<SequenceProgress> judged = new ArrayList<>();
        for (GameTestSequence sequence : ((PendingWork) info).deepcharter$sequences()) {
            SequenceProgress progress = (SequenceProgress) sequence;
            if (!progress.deepcharter$watches()) {
                judged.add(progress);
            }
        }
        List<String> unfinished = new ArrayList<>();
        for (int i = 0; i < judged.size(); i++) {
            int pending = judged.get(i).deepcharter$pending();
            if (pending > 0) {
                int ran = judged.get(i).deepcharter$ran();
                unfinished.add(
                        "sequence %d of %d ran %d of its %d steps".formatted(i + 1, judged.size(), ran, ran + pending));
            }
        }
        if (unfinished.isEmpty()) {
            return;
        }
        String message = ("%s succeeded before its sequences finished (%s). The runner drops the rest, so their "
                        + "assertions never run. Make every sequence finish before the test succeeds: end it with "
                        + "thenSucceed, or put the poll and the later steps in one sequence. A deadline that a pass "
                        + "cancels goes in runAfterDelay, which is not judged: no other assertion belongs there.")
                .formatted(info.id(), String.join("; ", unfinished));
        info.fail(new GameTestAssertException(Component.literal(message), info.getTick()));
    }
}
