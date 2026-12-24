package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** How far a pilot has dug a layer: its zones from the top down, dive after dive, and a new shaft after the last. */
final class Digging {
    /** A layer that takes more dives than this is one that the pod cannot dig. */
    private static final int MOST_DIVES = 400;

    private final Ground ground;
    private int zone;
    private double rowsInZone;
    private double walls;
    private boolean done;

    Digging(Ground ground) {
        this.ground = ground;
    }

    int layer() {
        return ground.layer();
    }

    int zone() {
        return zone;
    }

    /** The next dive, from where the last one stopped. */
    Dive dive(RealPods.Fit fit, @Nullable Luck luck) {
        List<ZoneOre> zones = ground.zones();
        double zoneRows = CampaignBands.layer(ground.layer()).height() / (double) zones.size();
        Dive dive = Dive.run(
                ground.pilot(),
                fit,
                ground.layer(),
                zones.get(zone),
                zone * zoneRows + rowsInZone,
                zoneRows - rowsInZone,
                walls,
                luck,
                ground.prices());
        rowsInZone += dive.rows();
        walls = dive.wallsLeft();
        if (rowsInZone >= zoneRows && walls < 1) {
            zone = (zone + 1) % zones.size();
            done |= zone == 0;
            rowsInZone = 0;
            walls = 0;
        }
        return dive;
    }

    /**
     * What one pod makes of a whole layer, dug zone by zone.
     *
     * @param dives      dives it took
     * @param minutes    minutes of those
     * @param dollars    dollars they brought in after costs
     * @param wrecked    the share that ended in a wreck
     * @param spare      the share of the tank left on landing, on average
     * @param harm       hull points that the rock takes from a dive, on average
     */
    record Work(int dives, double minutes, double dollars, double wrecked, double spare, double harm) {
        double dollarsAMinute() {
            return dollars / minutes;
        }

        double dollarsADive() {
            return dollars / dives;
        }
    }

    /** A layer as one kind of pilot finds it: what a pod's {@link Work} there depends on. */
    record Ground(Pilot pilot, int layer, List<ZoneOre> zones, Prices prices) {
        Ground withoutDanger() {
            return new Ground(
                    pilot, layer, zones.stream().map(ZoneOre::withoutDanger).toList(), prices);
        }
    }

    /** What {@code fit} makes of {@code ground}, worked out once for each pod. */
    static Work wholeLayer(RealPods.Fit fit, Ground ground) {
        return fit.works().computeIfAbsent(ground, asked -> work(fit, asked));
    }

    private static Work work(RealPods.Fit fit, Ground ground) {
        Digging digging = new Digging(ground);
        List<Dive> dives = new ArrayList<>();
        while (!digging.done && dives.size() < MOST_DIVES) {
            dives.add(digging.dive(fit, null));
        }
        return new Work(
                dives.size(),
                dives.stream().mapToDouble(Dive::seconds).sum() / 60,
                dives.stream().mapToDouble(Dive::net).sum(),
                dives.stream().mapToDouble(Dive::wreck).average().orElseThrow(),
                dives.stream().mapToDouble(Dive::spare).average().orElseThrow(),
                dives.stream().mapToDouble(Dive::harm).average().orElseThrow());
    }
}
