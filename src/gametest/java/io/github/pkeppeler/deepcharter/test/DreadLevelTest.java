package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.sound.DreadLevel;
import io.github.pkeppeler.deepcharter.sound.SoundTuning;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/**
 * The Retained's dread bed's level and the drone's duck (#1450), tick by tick on the shipped tuning: no world, no
 * sound engine. {@code DreadBedClientTest} plays them in the real client.
 */
public class DreadLevelTest {
    private static final SoundTuning TUNING = SoundTuning.DEFAULT;
    private static final float EPSILON = 1e-4f;

    /** A grip raises the bed to full within its fade-in, and letting go brings it to silence within its fade-out. */
    @GameTest
    public void aGripRaisesTheBedAndLettingGoSilencesIt(GameTestHelper helper) {
        float level = 0f;
        int held = 0;
        for (int t = 0; t < TUNING.dreadFadeInTicks(); t++) {
            level = DreadLevel.next(TUNING, level, ++held);
        }
        expect(helper, near(level, 1f), "the bed at %s after its fade-in, expected full", level);
        for (int t = 0; t < TUNING.dreadFadeOutTicks(); t++) {
            level = DreadLevel.next(TUNING, level, 0);
        }
        expect(helper, near(level, 0f), "the bed at %s after its fade-out, expected silent", level);
        helper.succeed();
    }

    /**
     * A long grip settles the bed to its settle level, not to silence, and a new grip after it is let go rises to full
     * again: the settle belongs to one grip.
     */
    @GameTest
    public void aLongGripSettlesTheBedAndANewGripRisesToFull(GameTestHelper helper) {
        float level = 0f;
        int held = 0;
        int settled = TUNING.dreadSettleTicks() + TUNING.dreadFadeOutTicks();
        for (int t = 0; t < settled; t++) {
            level = DreadLevel.next(TUNING, level, ++held);
        }
        expect(
                helper,
                near(level, TUNING.dreadSettleLevel()),
                "the bed at %s after %s ticks of one grip, expected settled at %s",
                level,
                settled,
                TUNING.dreadSettleLevel());
        level = DreadLevel.next(TUNING, level, 0);
        held = 0;
        for (int t = 0; t < TUNING.dreadFadeInTicks(); t++) {
            level = DreadLevel.next(TUNING, level, ++held);
        }
        expect(helper, near(level, 1f), "a new grip raised the bed to %s, expected full", level);
        helper.succeed();
    }

    /**
     * The drone keeps its duck share under a full bed heard at full, all of itself with no bed, and all of itself when
     * the player hears none of the bed (Hostile Creatures or master at 0), so it never dips with no cause.
     */
    @GameTest
    public void theDroneDucksOnlyAsMuchAsTheBedIsHeard(GameTestHelper helper) {
        float duck = TUNING.droneDuck();
        float full = DreadLevel.droneGain(TUNING, 1f, 1f);
        expect(helper, near(full, duck), "the drone keeps %s under a full bed, expected %s", full, duck);
        float none = DreadLevel.droneGain(TUNING, 0f, 1f);
        expect(helper, near(none, 1f), "the drone keeps %s with no bed, expected all of it", none);
        float muted = DreadLevel.droneGain(TUNING, 1f, 0f);
        expect(helper, near(muted, 1f), "the drone keeps %s under a muted bed, expected all of it", muted);
        float half = DreadLevel.droneGain(TUNING, 1f, 0.5f);
        expect(
                helper,
                near(half, 1f - (1f - duck) / 2),
                "the drone keeps %s under a bed heard at half, expected half the duck",
                half);
        helper.succeed();
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < EPSILON;
    }
}
