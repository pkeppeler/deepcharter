package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The dives that a test holds a price or a loss against: what "a dive of layer 1" earns. One model gives them all (ADR
 * 0222), so a test never works out an income of its own.
 */
public final class Dives {
    private Dives() {}

    /** The typical pilot's first dive: a stock Mole into the top zone of layer 1, from the colony. */
    public static Dive first() {
        String zone = EarlyRunModel.zoneNames(1).getFirst();
        double rows = CampaignBands.layer(1).height()
                / (double) EarlyRunModel.zoneNames(1).size();
        return Dive.run(
                Pilot.TYPICAL,
                Chassis.MOLE,
                PodStats.base(),
                1,
                ZoneOre.load(zone, BalanceFiles.read(BalanceFiles.CAVE_ORE)),
                0,
                rows,
                0,
                null);
    }

    /** The typical pilot's dive into the top zone of {@code layer}, in the layer's pod with the best parts it takes. */
    public static Dive of(int layer) {
        return Objects.requireNonNull(
                byZone().get(EarlyRunModel.zoneNames(layer).getFirst()), "every built zone has a dive");
    }

    /** The typical pilot's dive into each built zone, by the zone's name. */
    public static Map<String, Dive> byZone() {
        Map<String, Dive> dives = new LinkedHashMap<>();
        List<String> survey = BalanceFiles.read(BalanceFiles.CAVE_ORE);
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            Chassis chassis = CaveSurvey.podOf(layer);
            Map<ComponentTrack, Integer> best = new EnumMap<>(ComponentTrack.class);
            Buy.CORE.forEach(track -> best.put(track, Math.min(track.maxTier(), chassis.tierCap())));
            List<String> zones = EarlyRunModel.zoneNames(layer);
            double rows = CampaignBands.layer(layer).height() / (double) zones.size();
            for (int index = 0; index < zones.size(); index++) {
                dives.put(
                        zones.get(index),
                        Dive.run(
                                Pilot.TYPICAL,
                                chassis,
                                ProgressionModel.stats(best),
                                layer,
                                ZoneOre.load(zones.get(index), survey),
                                index * rows,
                                rows,
                                0,
                                null));
            }
        }
        return dives;
    }
}
