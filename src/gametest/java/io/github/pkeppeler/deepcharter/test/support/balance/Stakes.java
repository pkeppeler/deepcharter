package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.WhatIf;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntToDoubleFunction;

/**
 * What a mistake costs, in minutes of digging in the layer where it happens, with the layer's own pod and its best main
 * parts (#2316). It counts dollars only: the time a tow takes is not in it.
 */
public final class Stakes {
    /** Zones of a layer, the fewest any has: the middle of the top one and of the bottom one are asked. */
    private static final int ZONES = 3;

    private Stakes() {}

    /**
     * One kind of loss.
     *
     * @param what    in words, as the report has it
     * @param minutes of digging to earn it back, in the middle of the layer
     * @param least   the same where in the layer it costs the least: no loss differs but one that grows with depth
     * @param most    where it costs the most
     * @param range   the name of its range in {@code balance/limits.txt}; empty for one that is only reported
     */
    record Loss(String what, double minutes, double least, double most, String range) {
        Loss(String what, double minutes, String range) {
            this(what, minutes, minutes, minutes, range);
        }
    }

    /** A loss that grows with depth, asked in the middle of each zone. */
    private static Loss byDepth(String what, IntToDoubleFunction minutes, CampaignBands.Band band, String range) {
        int top = LayerTuning.DEFAULT.seaLevel() - band.topExclusive();
        return new Loss(
                what,
                minutes.applyAsDouble(top + band.height() / 2),
                minutes.applyAsDouble(top + band.height() / ZONES / 2),
                minutes.applyAsDouble(top + band.height() - band.height() / ZONES / 2),
                range);
    }

    /** Every loss that can happen in {@code ground}. A new kind is a new line here. */
    static List<Loss> in(Digging.Ground ground, WhatIf whatIf) {
        Prices prices = ground.prices();
        RealPods.Fit pod = Dives.bestPod(ground.layer());
        Digging.Work work = Digging.wholeLayer(pod, ground);
        double minute = work.dollarsAMinute();
        CampaignBands.Band band = CampaignBands.layer(ground.layer());
        int middle = LayerTuning.DEFAULT.seaLevel() - (band.minY() + band.height() / 2);
        double point = prices.of(Entries.of("repair/hull_point"));
        double inLava = ground.pilot().get(Assumption.LAVA_SECONDS);
        List<Loss> losses = new ArrayList<>();
        losses.add(byDepth("a wreck towed home", depth -> Dive.towedHome(depth, prices) / minute, band, "towed_home"));
        if (whatIf.comesBackOnDebt(pod.chassis())) {
            losses.add(byDepth("a wreck given up", depth -> Dive.givenUp(depth, prices) / minute, band, "given_up"));
            losses.add(new Loss("its main parts bought again", mainParts(pod, prices) / minute, ""));
        }
        // A reserve tank brought down to the pod.
        losses.add(new Loss("a dry tank", prices.of(Entries.of("item/reserve_fuel_tank")) / minute, ""));
        losses.add(new Loss("a lost hold", work.dollarsADive() / minute, ""));
        losses.add(new Loss("a gas pocket", Hazards.gasHit(pod, middle, 1) * point / minute, ""));
        losses.add(new Loss("lava", Hazards.lavaHit(pod, middle, inLava) * point / minute, ""));
        return losses;
    }

    private static double mainParts(RealPods.Fit pod, Prices prices) {
        double dollars = 0;
        for (ComponentTrack track : Buy.CORE) {
            for (int tier = 1; tier <= pod.tiers().getOrDefault(track, 0); tier++) {
                dollars += prices.of(new Buy.Part(track, tier).entry());
            }
        }
        return dollars;
    }

    /**
     * The minutes that {@code entry} takes to earn back, by layer, from the first where it happens. No range is held
     * on one entry alone: a loss of {@link #in} adds up all that it costs.
     */
    public static Map<Integer, Double> minutes(EconomyEntry entry, Rule.Loss loss) {
        Map<Integer, Double> minutes = new TreeMap<>();
        for (int layer = loss.layer(); layer <= CampaignBands.lastLayer(); layer++) {
            Digging.Ground ground = ProgressionModel.ground(Assumption.Pilot.TYPICAL, layer, WhatIf.AS_IT_IS);
            Digging.Work work = Digging.wholeLayer(Dives.bestPod(layer), ground);
            minutes.put(layer, entry.dollars() / work.dollarsAMinute());
        }
        return minutes;
    }
}
