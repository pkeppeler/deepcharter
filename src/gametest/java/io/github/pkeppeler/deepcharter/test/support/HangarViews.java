package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Views of the hangar console for a screen test, with no server behind them. */
public final class HangarViews {
    /** Deeper than any pod goes, so that its price is the longest one. */
    public static final int DEEP = 1_061;

    private HangarViews() {}

    /** A Mole that is a wreck is the viewer's own, lost at the bottom of the last layer. */
    public static HangarView of(HangarView.MoleState mole, HangarView.PaintOffer paint, HangarView.Job job) {
        List<HangarView.Lost> lost =
                mole == HangarView.MoleState.WRECKED ? List.of(lost(Chassis.MOLE, "MOLE-0002", true)) : List.of();
        return new HangarView(mole, 0, lost, Optional.empty(), Optional.empty(), paint, job);
    }

    /** With {@code lost} to give up and the wreck {@code restore} by the console. */
    public static HangarView losing(List<HangarView.Lost> lost, Optional<HangarView.Restore> restore) {
        return new HangarView(
                lost.stream().anyMatch(HangarView.Lost::own)
                        ? HangarView.MoleState.WRECKED
                        : HangarView.MoleState.WORKING,
                0,
                lost,
                Optional.empty(),
                restore,
                HangarView.PaintOffer.NO_POD,
                HangarView.Job.NONE);
    }

    /** {@code view} after the first press for {@code pod}, with {@code ticks} left for the second. */
    public static HangarView asked(HangarView view, HangarView.Lost pod, int ticks) {
        return new HangarView(
                view.mole(),
                view.lastMole(),
                view.lost(),
                Optional.of(new HangarView.Asked(pod.pod(), ticks)),
                view.restore(),
                view.paint(),
                view.job());
    }

    public static HangarView.Lost lost(Chassis chassis, String serial, boolean own) {
        return new HangarView.Lost(UUID.randomUUID(), chassis, Optional.of(serial), DEEP, own, false, Optional.empty());
    }

    /** The ticks left for the second press on Write Off, 0 when there was no first. */
    public static int ticksLeft(HangarView view) {
        return view.asked().map(HangarView.Asked::ticksLeft).orElse(0);
    }
}
