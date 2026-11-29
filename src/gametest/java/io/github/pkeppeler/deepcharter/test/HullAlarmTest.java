package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.pod.HullAlarm;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.IntFunction;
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

    /** The ticks a whoop plays on, over {@code ticks} ticks of a pacer fed {@code interval} each tick. */
    private static List<Integer> whoops(HullAlarm.Pacer pacer, int ticks, IntFunction<OptionalInt> interval) {
        List<Integer> at = new ArrayList<>();
        for (int tick = 0; tick < ticks; tick++) {
            if (pacer.tick(interval.apply(tick))) {
                at.add(tick);
            }
        }
        return at;
    }

    @GameTest
    public void theAlarmWhoopsAtOnceAndThenAtItsPace(GameTestHelper helper) {
        int window = 240;
        OptionalInt nearlyEmpty = interval(1f);
        OptionalInt justUnder = interval(24f);
        List<Integer> fast = whoops(new HullAlarm.Pacer(), window, tick -> nearlyEmpty);
        List<Integer> slow = whoops(new HullAlarm.Pacer(), window, tick -> justUnder);
        expect(helper, fast.getFirst() == 0, "the first low tick does not whoop: %s", fast);
        expect(helper, slow.getFirst() == 0, "the first low tick does not whoop: %s", slow);
        int fastCount = 1 + (window - 1) / nearlyEmpty.orElseThrow();
        int slowCount = 1 + (window - 1) / justUnder.orElseThrow();
        expect(
                helper,
                fast.size() == fastCount,
                "at 1%% hull, %s whoops in %s ticks, not %s",
                fast.size(),
                window,
                fastCount);
        expect(
                helper,
                slow.size() == slowCount,
                "at 24%% hull, %s whoops in %s ticks, not %s",
                slow.size(),
                window,
                slowCount);
        expect(helper, fast.size() > slow.size(), "a lower hull whoops no more often: %s against %s", fast, slow);
        helper.succeed();
    }

    @GameTest
    public void aHullHoveringAtTheLineWaitsTheShortestGap(GameTestHelper helper) {
        OptionalInt atLine = interval(25f);
        List<Integer> at = whoops(new HullAlarm.Pacer(), 240, tick -> tick % 2 == 0 ? atLine : OptionalInt.empty());
        expect(helper, !at.isEmpty(), "a hull hovering at the line never whoops");
        for (int i = 1; i < at.size(); i++) {
            expect(
                    helper,
                    at.get(i) - at.get(i - 1) >= HullAlarm.FAST_TICKS,
                    "two whoops %s ticks apart while hovering at the line, under %s: %s",
                    at.get(i) - at.get(i - 1),
                    HullAlarm.FAST_TICKS,
                    at);
        }
        helper.succeed();
    }

    @GameTest
    public void theAlarmStopsWhenTheHullIsNoLongerLow(GameTestHelper helper) {
        OptionalInt low = interval(5f);
        List<Integer> at = whoops(new HullAlarm.Pacer(), 240, tick -> tick < 40 ? low : OptionalInt.empty());
        expect(helper, !at.isEmpty() && at.getLast() < 40, "the alarm whooped after the hull was restored: %s", at);
        helper.succeed();
    }
}
