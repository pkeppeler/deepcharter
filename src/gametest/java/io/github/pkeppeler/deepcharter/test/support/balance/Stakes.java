package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairPrices;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What a mistake costs, in minutes of digging in the layer where it happens, with the layer's own pod and its best main
 * parts (#2316). It counts dollars only: the time a tow takes is not in it.
 */
public final class Stakes {
    private Stakes() {}

    /**
     * One kind of loss.
     *
     * @param what    in words, as the report has it
     * @param minutes of digging to earn it back
     * @param range   the name of its range in {@code balance/limits.txt}; empty for one that is only reported
     */
    record Loss(String what, double minutes, String range) {
        boolean isInRange() {
            return range.isEmpty()
                    || (minutes >= Limits.value(range + "_least") && minutes <= Limits.value(range + "_most"));
        }
    }

    /** Every loss that can happen in {@code ground}. A new kind is a new line here. */
    static List<Loss> in(Digging.Ground ground) {
        Prices prices = ground.prices();
        RealPods.Fit pod = Dives.bestPod(ground.layer());
        Digging.Work work = Digging.wholeLayer(pod, ground);
        double minute = work.dollarsAMinute();
        CampaignBands.Band band = CampaignBands.layer(ground.layer());
        int middle = LayerTuning.DEFAULT.seaLevel() - (band.minY() + band.height() / 2);
        double point = prices.of(RepairPrices.HULL_POINT);
        double inLava = ground.pilot().get(Assumption.LAVA_SECONDS);
        List<Loss> losses = new ArrayList<>();
        losses.add(new Loss("a wreck towed home", Dive.towedHome(pod.chassis(), prices) / minute, "towed_home"));
        if (canBeGivenUp(pod.chassis())) {
            losses.add(new Loss("a wreck given up", prices.of(HangarPrices.WRITE_OFF) / minute, "given_up"));
            losses.add(new Loss("its main parts bought again", mainParts(pod, prices) / minute, ""));
        }
        // A reserve tank brought down to the pod.
        losses.add(new Loss("a dry tank", prices.of(Consumable.RESERVE_FUEL_TANK.sale()) / minute, ""));
        losses.add(new Loss("a lost hold", work.dollarsADive() / minute, ""));
        losses.add(new Loss("a gas pocket", Hazards.gasHit(pod, middle, 1) * point / minute, ""));
        losses.add(new Loss("lava", Hazards.lavaHit(pod, inLava) * point / minute, ""));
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
     * The hangar writes off a player's own Mole and restores one on debt; a bigger chassis is neither ({@code
     * HangarTerminal}). A crew that loses one has to earn its restore in another pod first.
     */
    static boolean canBeGivenUp(Chassis chassis) {
        return chassis.equals(Chassis.MOLE);
    }

    /**
     * The minutes that {@code entry} takes to earn back, by layer, from the first where it happens. The range is held
     * on the losses of {@link #in}, which add up what one takes.
     */
    public static Map<Integer, Double> minutes(EconomyEntry entry, Rule.Loss loss) {
        Map<Integer, Double> minutes = new TreeMap<>();
        for (int layer = loss.layer(); layer <= CampaignBands.lastLayer(); layer++) {
            Digging.Ground ground =
                    ProgressionModel.ground(Assumption.Pilot.TYPICAL, layer, ProgressionModel.WhatIf.AS_IT_IS);
            Digging.Work work = Digging.wholeLayer(Dives.bestPod(layer), ground);
            minutes.put(layer, entry.dollars() / work.dollarsAMinute());
        }
        return minutes;
    }
}
