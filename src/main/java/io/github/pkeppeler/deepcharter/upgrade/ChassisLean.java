package io.github.pkeppeler.deepcharter.upgrade;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.CrawlerTuning;
import io.github.pkeppeler.deepcharter.pod.HaulerTuning;
import io.github.pkeppeler.deepcharter.pod.TugTuning;

/**
 * What a chassis makes of a part's own figure, for the upgrade terminal to show the parked pod's figures and not a
 * Mole's: each is a multiplier, 1 for a chassis that takes the part as it is. A Badger's quicker drill is not here,
 * because the terminal shows a drill as a rise in percent, which its lean leaves as it is.
 *
 * @param hull      the hull ({@link HaulerTuning#hullTimes})
 * @param oreWeight the share of the ore's weight on the rotor ({@link HaulerTuning#oreWeightShare})
 * @param tank      what the tank holds (the rescue tug's share, #1627)
 * @param heat      the share of heat's harm that reaches the hull ({@link CrawlerTuning#heatShare})
 */
public record ChassisLean(float hull, float oreWeight, float tank, float heat) {
    private static final ChassisLean NONE = new ChassisLean(1f, 1f, 1f, 1f);
    private static final ChassisLean HAULER =
            new ChassisLean(HaulerTuning.DEFAULT.hullTimes(), HaulerTuning.DEFAULT.oreWeightShare(), 1f, 1f);
    private static final ChassisLean CRAWLER =
            new ChassisLean(CrawlerTuning.DEFAULT.hullTimes(), 1f, 1f, CrawlerTuning.DEFAULT.heatShare());
    private static final ChassisLean TUG = new ChassisLean(1f, 1f, TugTuning.DEFAULT.tankShare(), 1f);

    /** The lean of the chassis named {@code id}; none for one that has none, or that the client does not know. */
    public static ChassisLean of(String id) {
        if (id.equals(Chassis.HAULER.id())) {
            return HAULER;
        }
        if (id.equals(Chassis.CRAWLER.id())) {
            return CRAWLER;
        }
        return id.equals(Chassis.TUG.id()) ? TUG : NONE;
    }

    /** What {@code stat} is multiplied by. */
    public float of(UpgradeStat stat) {
        return switch (stat) {
            case HULL -> hull;
            case ORE_WEIGHT -> oreWeight;
            case TANK -> tank;
            case HEAT_DAMAGE -> heat;
            default -> 1f; // enum-default: no chassis leans on another figure that is shown as a number
        };
    }
}
