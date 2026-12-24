package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import java.util.Optional;

/**
 * What each kind of loss costs in a layer, in minutes of digging there with the layer's own pod and its best main parts
 * (#2316). It counts dollars only: the time a tow takes is not in it.
 *
 * @param towed   a wreck towed home: the tug, the restore and its catalyst
 * @param givenUp a wreck given up; empty for a chassis that cannot be
 * @param dry     a dry tank: a reserve tank brought down to it
 * @param hold    a lost hold
 * @param gas     one gas pocket, mended
 * @param lava    one contact with lava, mended
 */
record Stakes(double towed, Optional<Double> givenUp, double dry, double hold, double gas, double lava) {
    /** @param times how many times what they cost today losses cost: 1 but for a test that breaks the rule */
    static Stakes of(Digging.Ground ground, double times) {
        RealPods.Fit pod = Dives.bestPod(ground.layer());
        Digging.Work work = Digging.wholeLayer(pod, ground);
        double minute = work.dollarsAMinute() / times;
        CampaignBands.Band band = CampaignBands.layer(ground.layer());
        int middle = LayerTuning.DEFAULT.seaLevel() - (band.minY() + band.height() / 2);
        long point = RepairTuning.DEFAULT.repairCostPerHp();
        return new Stakes(
                Dive.towedHome(pod.chassis()) / minute,
                canBeGivenUp(pod.chassis())
                        ? Optional.of(HangarTuning.DEFAULT.writeOffCost() / minute)
                        : Optional.empty(),
                Consumable.RESERVE_FUEL_TANK.price() / minute,
                work.dollarsADive() / minute,
                Hazards.gasHit(pod, middle, 1) * point / minute,
                Hazards.lavaHit(pod, ground.pilot().get(Assumption.LAVA_SECONDS)) * point / minute);
    }

    /**
     * The hangar writes off a player's own Mole and restores one on debt; a bigger chassis is neither ({@code
     * HangarTerminal}). So a crew with nothing left gets back to work from a lost Mole only.
     */
    static boolean canBeGivenUp(Chassis chassis) {
        return chassis.equals(Chassis.MOLE);
    }
}
