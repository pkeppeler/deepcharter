package io.github.pkeppeler.deepcharter.test.support;

import com.mojang.datafixers.util.Either;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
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
        return new HangarView(
                mole, 0, lost, Optional.empty(), Optional.empty(), paint, job, HangarView.Scrapping.NOTHING);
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
                HangarView.Job.NONE,
                HangarView.Scrapping.NOTHING);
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
                view.job(),
                view.scrap());
    }

    /** A wreck of {@code chassis} at its longest serial, lost at {@link #DEEP}, with {@code parts} fitted. */
    public static HangarView.Scrap scrap(
            Chassis chassis, boolean own, List<HangarView.Part> parts, HangarView.Place place) {
        return new HangarView.Scrap(
                UUID.randomUUID(),
                new HangarView.Restore(
                        UUID.randomUUID(),
                        chassis,
                        Optional.of(chassis.id().toUpperCase(Locale.ROOT) + "-0001"),
                        own,
                        DEEP),
                parts,
                place,
                DEEP,
                false);
    }

    /** {@code wreck} with another player's pack in it. */
    public static HangarView.Scrap withCrewPack(HangarView.Scrap wreck) {
        return new HangarView.Scrap(
                wreck.pod(), wreck.restore(), wreck.parts(), wreck.place(), wreck.nextMoleDepth(), true);
    }

    /** Every track at its top tier: the longest list of parts a wreck can name. */
    public static List<HangarView.Part> allParts() {
        return Arrays.stream(ComponentTrack.values())
                .map(track -> new HangarView.Part(track, track.maxTier()))
                .toList();
    }

    /** A console that would scrap {@code wreck}, asked about it with {@code ticks} left when above 0. */
    public static HangarView scrapping(HangarView.Scrap wreck, int ticks) {
        return scrapping(new HangarView.Scrapping(
                Either.right(wreck),
                ticks > 0 ? Optional.of(new HangarView.Asked(wreck.pod(), ticks)) : Optional.empty()));
    }

    public static HangarView scrapping(HangarView.Scrapping scrap) {
        return new HangarView(
                HangarView.MoleState.WORKING,
                0,
                List.of(),
                Optional.empty(),
                Optional.empty(),
                HangarView.PaintOffer.NO_POD,
                HangarView.Job.NONE,
                scrap);
    }

    public static HangarView.Lost lost(Chassis chassis, String serial, boolean own) {
        return new HangarView.Lost(UUID.randomUUID(), chassis, Optional.of(serial), DEEP, own, false, Optional.empty());
    }

    /** The ticks left for the second press on Write Off, 0 when there was no first. */
    public static int ticksLeft(HangarView view) {
        return view.asked().map(HangarView.Asked::ticksLeft).orElse(0);
    }
}
