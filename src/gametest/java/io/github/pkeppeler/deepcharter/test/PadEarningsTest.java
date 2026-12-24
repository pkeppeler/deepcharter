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
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption;
import io.github.pkeppeler.deepcharter.test.support.balance.Dive;
import io.github.pkeppeler.deepcharter.test.support.balance.Dives;
import java.util.Locale;
import java.util.Objects;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;

/**
 * What a layer 3 trip earns a minute by drive and by pad (#2208): the progression model's dive into each zone ({@link
 * Dives}), with the legs out and home worked from {@link EarlyRunModel} for tier 3 parts. By drive: from the apron to
 * the dig yard, down, the dive, up, to the processor, sold at the colony's price. Pad out and haul home: the same home
 * leg, out by pad. Pad both ways: sold at the outpost's share. The distances are the town's (tools/colony/town.py), at
 * the Mole's speed.
 */
public class PadEarningsTest {
    /** The town's parking spot, the middle of its dig yard and its ore processor, from the pad's middle. */
    private static final Vec3 APRON_PARK = new Vec3(-22, 0, -11);

    private static final Vec3 DIG_YARD = new Vec3(-33.5, 0, -18.5);
    private static final Vec3 PROCESSOR = new Vec3(-23, 0, -14);

    @GameTest
    public void haulingIsTheBestWayHomeAndThePlatePaysForTheTripDown(GameTestHelper helper) {
        PodStats stats = EarlyRunModel.mole(3, 3, 3);
        Chassis chassis = Chassis.PROSPECTOR;
        double blocks = EarlyRunModel.layerOneBlocks();
        double down = blocks / (EarlyRunModel.DRIVE_DOWN_SINK * 20);
        double up = blocks / (EarlyRunModel.climbSpeed(stats, 0f) * 20);
        double homeFuel = (EarlyRunModel.driveDownLitres(stats, (int) blocks)
                        + up * (stats.movingLitresPerSecond() + stats.idleLitresPerSecond()))
                * FuelTuning.DEFAULT.pricePerLitre();
        double walkSpeed = PodTuning.DEFAULT.movement().horizontalSpeed() * 20;
        double out = APRON_PARK.distanceTo(DIG_YARD) / walkSpeed;
        double back = DIG_YARD.distanceTo(PROCESSOR) / walkSpeed;
        int depth =
                LayerTuning.DEFAULT.seaLevel() - (CampaignBands.LAYER_1.minY() + LayerTuning.DEFAULT.crustThickness());
        long fare = PadFare.of(depth, PadFare.pod(chassis.seats(), 1)).dollars();
        double count = PadTuning.DEFAULT.countTicks() / 20.0;
        for (String name : EarlyRunModel.zoneNames(3)) {
            Dive dive = Objects.requireNonNull(Dives.byZone().get(name), "every built zone has a dive");
            // The stop at the terminals is the same whichever way the crew goes home, so it is left out.
            double seconds = dive.seconds() - Assumption.TOWN_SECONDS.value();
            double atOutpost = dive.gross();
            double atColony = atOutpost * 100 / OutpostTuning.DEFAULT.sellPercent();
            double fuel = dive.costs();
            double drive = (atColony - fuel - homeFuel) * 60 / (out + down + seconds + up + back);
            double both = (atOutpost - fuel - 2 * fare) * 60 / (count + seconds + count);
            double haul = (atColony - fuel - homeFuel / 2 - fare) * 60 / (count + seconds + up + back);
            DeepCharter.LOGGER.info(
                    "[pad-earnings] {}",
                    String.format(
                            Locale.ROOT,
                            "%s: drive $%.0f a minute, pad out and haul home $%.0f (%.2f), pad both ways $%.0f"
                                    + " (%.2f); fare $%d each way",
                            name,
                            drive,
                            haul,
                            haul / drive,
                            both,
                            both / drive,
                            fare));
            // The Quiet pays so well that a sale at the outpost's share loses little to the drive's time. No price a
            // unit holds both bounds in every zone, so its pad both ways is held under 0.95 (ADR 0217).
            double mostBoth = name.equals("quiet") ? 0.95 : 0.9;
            if (haul / drive < 1.0 || haul / drive > 1.1 || both / drive >= mostBoth) {
                throw failure(
                        helper,
                        "in %s pad out and haul home earns %s times the drive (1.0 to 1.1) and pad both ways %s (under"
                                + " %s)",
                        name,
                        haul / drive,
                        both / drive,
                        mostBoth);
            }
        }
        helper.succeed();
    }
}
