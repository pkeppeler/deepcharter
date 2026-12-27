package io.github.pkeppeler.deepcharter.test.support;

import java.util.Collection;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.gametest.framework.GameTestSequence;

/** Implemented on {@code GameTestInfo} by {@code GameTestInfoMixin}. */
public interface PendingWork {
    Collection<GameTestSequence> deepcharter$sequences();

    void deepcharter$dropPendingWork();

    /** Tells the test's listeners that it is done, if its own tick has not. */
    void deepcharter$reportUnheard(GameTestRunner runner);
}
