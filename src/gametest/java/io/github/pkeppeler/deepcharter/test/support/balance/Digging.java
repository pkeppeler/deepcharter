package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** How far a pilot has dug a layer: its zones from the top down, dive after dive, and a new shaft after the last. */
final class Digging {
    /** A zone that takes more dives than this is one that the pod cannot dig. */
    private static final int MOST_DIVES = 400;

    private static final int STARTS = 8;

    private final Ground ground;
    private int zone;
    private double rowsInZone;
    private double walls;
    /** Slag bricks at hand for the next dive. */
    private double racked;
    /** True once a zone has been dug to its floor. */
    private boolean done;
    /** True once every zone has been dug to its floor. */
    private boolean toured;

    /** @param racked slag bricks at hand */
    Digging(Ground ground, double racked) {
        this(ground, 0, 0, racked);
    }

    /** As one who has dug {@code zone} down to {@code rows} already. */
    private Digging(Ground ground, int zone, double rows, double racked) {
        this.ground = ground;
        this.zone = zone;
        this.rowsInZone = rows;
        this.racked = racked;
    }

    int layer() {
        return ground.layer();
    }

    double racked() {
        return racked;
    }

    int zone() {
        return zone;
    }

    boolean toured() {
        return toured;
    }

    /** The first {@code count} dives of {@code fit} in {@code ground}, from the top of its zone {@code zone}. */
    static List<Dive> first(int count, RealPods.Fit fit, Ground ground, int zone) {
        Digging digging = new Digging(ground, zone, 0, PodLining.rackSize(0));
        List<Dive> dives = new ArrayList<>();
        for (int dive = 0; dive < count; dive++) {
            dives.add(digging.dive(fit, null));
        }
        return dives;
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
                racked,
                luck,
                ground.prices(),
                ground.ballast());
        rowsInZone += dive.rows();
        walls = dive.wallsLeft();
        racked = dive.racked();
        if (rowsInZone >= zoneRows && walls < 1) {
            zone = (zone + 1) % zones.size();
            done = true;
            toured |= zone == 0;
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
     * @param stores     what the spoil and the slag bricks aboard weigh, on average
     */
    record Work(
            double dives, double minutes, double dollars, double wrecked, double spare, double harm, double stores) {
        /** What comes of {@code dives}, dug {@link #STARTS} times over. */
        private static Work of(List<Dive> dives) {
            return new Work(
                    dives.size() / (double) STARTS,
                    dives.stream().mapToDouble(Dive::seconds).sum() / 60 / STARTS,
                    dives.stream().mapToDouble(Dive::net).sum() / STARTS,
                    dives.stream().mapToDouble(Dive::wreck).average().orElseThrow(),
                    dives.stream().mapToDouble(Dive::spare).average().orElseThrow(),
                    dives.stream().mapToDouble(Dive::harm).average().orElseThrow(),
                    dives.stream().mapToDouble(Dive::stores).average().orElseThrow());
        }

        double dollarsAMinute() {
            return dollars / minutes;
        }

        double dollarsADive() {
            return dollars / dives;
        }
    }

    /**
     * A layer as one kind of pilot finds it: what a pod's {@link Work} there depends on.
     *
     * @param ballast what every pod weighs more than it does, 0 but where a test asks what weight costs
     */
    record Ground(Pilot pilot, int layer, List<ZoneOre> zones, Prices prices, double ballast) {
        /** With nothing to hurt a pod, and no ballast: what a pod is measured against. */
        Ground withoutDanger() {
            return new Ground(
                    pilot, layer, zones.stream().map(ZoneOre::withoutDanger).toList(), prices, 0);
        }
    }

    /** What {@code fit} makes of {@code ground}, worked out once for each pod. */
    static Work wholeLayer(RealPods.Fit fit, Ground ground) {
        return fit.works().computeIfAbsent(ground, asked -> work(fit, asked));
    }

    private static Work work(RealPods.Fit fit, Ground ground) {
        List<Dive> dives = new ArrayList<>();
        double racked = PodLining.rackSize(0);
        for (int zone = 0; zone < ground.zones().size(); zone++) {
            Dug dug = dig(fit, ground, zone, racked);
            dives.addAll(dug.dives());
            racked = dug.racked();
        }
        return Work.of(dives);
    }

    /** What {@code fit} makes of one zone of {@code ground}. */
    static Work wholeZone(RealPods.Fit fit, Ground ground, int zone) {
        return Work.of(dig(fit, ground, zone, PodLining.rackSize(0)).dives());
    }

    /** The dives of a zone, and the slag bricks at hand after the last of them. */
    private record Dug(List<Dive> dives, double racked) {}

    /**
     * A zone is dug from its top {@link #STARTS} times over, each time a part of a dive further down. The last dive
     * of a zone is a short one, and how short is chance: without this a pod that lifts a twentieth more could seem to
     * earn a tenth more, or nothing.
     */
    private static Dug dig(RealPods.Fit fit, Ground ground, int zone, double racked) {
        // The zone once over without counting it: the bricks at hand settle at what the pod burns and makes there.
        Digging before = new Digging(ground, zone, 0, racked);
        double rows = before.dive(fit, null).rows();
        for (int dive = 1; dive < MOST_DIVES && !before.done; dive++) {
            before.dive(fit, null);
        }
        List<Dive> dives = new ArrayList<>();
        double atHand = before.racked;
        for (int start = 0; start < STARTS; start++) {
            Digging digging = new Digging(ground, zone, rows * start / STARTS, atHand);
            for (int dive = 0; dive < MOST_DIVES && !digging.done; dive++) {
                dives.add(digging.dive(fit, null));
            }
            atHand = digging.racked;
        }
        return new Dug(dives, atHand);
    }
}
