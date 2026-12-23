package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.outpost.OutpostTuning;
import io.github.pkeppeler.deepcharter.pad.PadFare;
import io.github.pkeppeler.deepcharter.pad.PadTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Run;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Zone;
import java.util.Locale;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/**
 * What a layer 3 trip earns a minute by drive and by pad (#2208), modelled on {@link EarlyRunModel}'s layer 3 run of a
 * Prospector with tier 3 parts from the outpost on the layer 1 floor. By drive: down from town, the run, home with the
 * ore, sold at the colony's price. By pad: out by pad, the run, sold at the outpost's share, home by pad. The walk to
 * the terminals and the drive over the surface are left out of both, which flatters the drive.
 */
public class PadEarningsTest {
    /** Past this, going by pad and selling at the outpost beats hauling by too much. */
    private static final double MOST_PAD_LEAD = 4.0 / 3.0;

    @GameTest
    public void aPadTripDoesNotBeatHaulingHomeByMoreThanAThird(GameTestHelper helper) {
        PodStats stats = EarlyRunModel.mole(3, 3, 3);
        Chassis chassis = Chassis.PROSPECTOR;
        double blocks = EarlyRunModel.layerOneBlocks();
        double down = blocks / (EarlyRunModel.DRIVE_DOWN_SINK * 20);
        double up = blocks / (EarlyRunModel.climbSpeed(stats, 0f) * 20);
        double homeFuel = (EarlyRunModel.driveDownLitres(stats, (int) blocks)
                        + up * (stats.movingLitresPerSecond() + stats.idleLitresPerSecond()))
                * FuelTuning.DEFAULT.pricePerLitre();
        int depth =
                LayerTuning.DEFAULT.seaLevel() - (CampaignBands.LAYER_1.minY() + LayerTuning.DEFAULT.crustThickness());
        long fares = 2 * PadFare.of(depth, PadFare.pod(chassis.seats(), 1));
        double counts = 2 * PadTuning.DEFAULT.countTicks() / 20.0;
        for (String name : EarlyRunModel.zoneNames(3)) {
            Zone zone = Zone.load(name);
            Run run = EarlyRunModel.layerThreeRun(chassis, zone, stats, 0f);
            double seconds = EarlyRunModel.layerThreeRunSeconds(chassis, zone, stats, run);
            double atOutpost = run.gross();
            double atColony = atOutpost * 100 / OutpostTuning.DEFAULT.sellPercent();
            double fuel = run.gross() - run.net();
            double drive = (atColony - fuel - homeFuel) * 60 / (down + seconds + up);
            double pad = (atOutpost - fuel - fares) * 60 / (seconds + counts);
            double padDownHaulHome = (atColony - fuel - homeFuel / 2 - fares / 2.0) * 60 / (seconds + counts / 2 + up);
            DeepCharter.LOGGER.info(
                    "[pad-earnings] {}",
                    String.format(
                            Locale.ROOT,
                            "%s: drive $%.0f a minute (%.0f s), pad both ways $%.0f (%.0f s), pad out and haul home"
                                    + " $%.0f; pad/drive %.2f; fares $%d",
                            name,
                            drive,
                            down + seconds + up,
                            pad,
                            seconds + counts,
                            padDownHaulHome,
                            pad / drive,
                            fares));
            if (pad / drive > MOST_PAD_LEAD) {
                throw failure(helper, "in %s a pad trip earns %s times the drive's rate", name, pad / drive);
            }
        }
        helper.succeed();
    }
}
