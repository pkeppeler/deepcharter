package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.pod.HullAlarm;
import java.util.OptionalInt;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/**
 * Server GameTests for #1664: when the low-hull alarm sounds and how fast it repeats. It sounds at or under the low
 * fraction the hull gauge warns at, wherever the pod is, and quickens from {@link HullAlarm#SLOW_TICKS} at the
 * fraction to {@link HullAlarm#FAST_TICKS} at an empty hull. Above the fraction, or for a pod with no hull to read, it
 * is silent.
 */
public class HullAlarmTest {
    // A share a float holds exactly, so a hull at it is at it (the gauge and the alarm both divide in float).
    private static final double LOW = 0.25;
    private static final float MAX = 100f;

    private static OptionalInt interval(float hull) {
        return HullAlarm.intervalTicks(hull, MAX, LOW);
    }

    @GameTest
    public void aSoundHullMakesNoAlarm(GameTestHelper helper) {
        expect(helper, interval(MAX).isEmpty(), "a full hull sounds the alarm: %s", interval(MAX));
        expect(
                helper,
                interval(25.5f).isEmpty(),
                "a hull just above the low fraction sounds the alarm: %s",
                interval(25.5f));
        helper.succeed();
    }

    @GameTest
    public void theAlarmStartsAtTheLowFractionAtItsSlowestPace(GameTestHelper helper) {
        expect(
                helper,
                interval(25f).equals(OptionalInt.of(HullAlarm.SLOW_TICKS)),
                "a hull at the low fraction repeats every %s ticks, not %s",
                HullAlarm.SLOW_TICKS,
                interval(25f));
        helper.succeed();
    }

    @GameTest
    public void theAlarmQuickensAsTheHullFalls(GameTestHelper helper) {
        int previous = Integer.MAX_VALUE;
        for (float hull = 25f; hull >= 0f; hull -= 2.5f) {
            OptionalInt ticks = interval(hull);
            expect(helper, ticks.isPresent(), "a hull of %s under the low fraction makes no alarm", hull);
            expect(
                    helper,
                    ticks.getAsInt() <= previous,
                    "the alarm slows from %s to %s ticks as the hull falls to %s",
                    previous,
                    ticks.getAsInt(),
                    hull);
            previous = ticks.getAsInt();
        }
        expect(
                helper,
                interval(0f).equals(OptionalInt.of(HullAlarm.FAST_TICKS)),
                "an empty hull repeats every %s ticks, not %s",
                HullAlarm.FAST_TICKS,
                interval(0f));
        int half = interval(12.5f).orElseThrow();
        expect(
                helper,
                half > HullAlarm.FAST_TICKS && half < HullAlarm.SLOW_TICKS,
                "half way down the low band the alarm repeats every %s ticks, not between %s and %s",
                half,
                HullAlarm.FAST_TICKS,
                HullAlarm.SLOW_TICKS);
        helper.succeed();
    }

    @GameTest
    public void aPodWithNoHullToReadMakesNoAlarm(GameTestHelper helper) {
        OptionalInt none = HullAlarm.intervalTicks(0f, 0f, LOW);
        expect(helper, none.isEmpty(), "a pod with a max hull of 0 sounds the alarm: %s", none);
        helper.succeed();
    }

    @GameTest
    public void aZeroLowFractionAlarmsOnlyAtAnEmptyHull(GameTestHelper helper) {
        expect(
                helper,
                HullAlarm.intervalTicks(0f, MAX, 0).equals(OptionalInt.of(HullAlarm.FAST_TICKS)),
                "a pack that warns only at 0 gets no fast alarm at an empty hull");
        expect(helper, HullAlarm.intervalTicks(1f, MAX, 0).isEmpty(), "a pack that warns only at 0 alarms at 1%%");
        helper.succeed();
    }
}
