package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.layer.Beat;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The dives that a test holds a price or a loss against: what "a dive of layer 1" earns. One model gives them all (ADR
 * 0222), so a test never works out an income of its own.
 */
public final class Dives {
    private Dives() {}

    /** The typical pilot's first dive: a stock Mole into the top zone of layer 1, from the colony. */
    public static Dive first() {
        return typical(
                RealPods.fit(Chassis.MOLE, Map.of()),
                1,
                0,
                load(EarlyRunModel.zoneNames(1).getFirst(), BalanceFiles.read(BalanceFiles.CAVE_ORE)));
    }

    /**
     * The typical pilot's dive into the top zone of {@code layer}, in the layer's pod with the best main parts it
     * takes.
     */
    public static Dive of(int layer) {
        return Objects.requireNonNull(
                byZone().get(EarlyRunModel.zoneNames(layer).getFirst()), "every built zone has a dive");
    }

    private static ZoneOre load(String zone, List<String> survey) {
        return ZoneOre.load(zone, survey, Prices.AS_THEY_ARE);
    }

    /** The layer's own pod with the best main parts it takes, and nothing else. */
    static RealPods.Fit bestPod(int layer) {
        return RealPods.fit(CaveSurvey.podOf(layer), bestParts(layer));
    }

    private static Map<ComponentTrack, Integer> bestParts(int layer) {
        Chassis chassis = CaveSurvey.podOf(layer);
        Map<ComponentTrack, Integer> best = new EnumMap<>(ComponentTrack.class);
        Buy.CORE.forEach(track -> best.put(track, Math.min(track.maxTier(), chassis.tierCap())));
        return best;
    }

    /** The tiers of the parts that no built layer asks for yet ({@link Buy#isAheadOfTheLayers}). */
    public static Set<Integer> tiersAheadOfTheLayers() {
        return Buy.all().stream()
                .filter(Buy::isAheadOfTheLayers)
                .map(buy -> buy instanceof Buy.Part part ? part.tier() : 0)
                .collect(Collectors.toSet());
    }

    /**
     * What the typical pilot takes home a minute from the whole of {@code layer} in a {@code chassis} with {@code tier}
     * parts, on every track or on the main ones alone.
     */
    public static double dollarsAMinute(int layer, Chassis chassis, int tier, boolean everyPart) {
        Map<ComponentTrack, Integer> parts = new EnumMap<>(ComponentTrack.class);
        for (ComponentTrack track : ComponentTrack.values()) {
            if (track.source() == ComponentTrack.Source.SOLD && (everyPart || Buy.CORE.contains(track))) {
                parts.put(track, Math.min(track.maxTier(), tier));
            }
        }
        return Digging.wholeLayer(
                        RealPods.fit(chassis, parts),
                        ProgressionModel.ground(Pilot.TYPICAL, layer, ProgressionModel.WhatIf.AS_IT_IS))
                .dollarsAMinute();
    }

    /** The typical pilot's dive into each built zone, by the zone's name. */
    public static Map<String, Dive> byZone() {
        Map<String, Dive> dives = new LinkedHashMap<>();
        List<String> survey = BalanceFiles.read(BalanceFiles.CAVE_ORE);
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            List<String> zones = EarlyRunModel.zoneNames(layer);
            for (int index = 0; index < zones.size(); index++) {
                dives.put(zones.get(index), typical(bestPod(layer), layer, index, load(zones.get(index), survey)));
            }
        }
        return dives;
    }

    /**
     * What the typical pilot nets a minute on a dive into each zone of {@code layer}, top first, in the layer's own pod
     * with every part it takes: a pod with the main ones alone has no radiator, and layer 6 asks for one (#2717).
     */
    public static Map<String, Double> netWithEveryPart(int layer) {
        Chassis chassis = CaveSurvey.podOf(layer);
        Map<ComponentTrack, Integer> parts = new EnumMap<>(ComponentTrack.class);
        for (ComponentTrack track : ComponentTrack.values()) {
            if (track.source() == ComponentTrack.Source.SOLD) {
                parts.put(track, Math.min(track.maxTier(), chassis.tierCap()));
            }
        }
        RealPods.Fit fit = RealPods.fit(chassis, parts);
        Map<String, Double> net = new LinkedHashMap<>();
        List<String> survey = BalanceFiles.read(BalanceFiles.CAVE_ORE);
        List<String> zones = EarlyRunModel.zoneNames(layer);
        for (int index = 0; index < zones.size(); index++) {
            Dive dive = typical(fit, layer, index, load(zones.get(index), survey));
            net.put(zones.get(index), (dive.gross() - dive.costs()) * 60 / dive.seconds());
        }
        return net;
    }

    /**
     * The typical pilot's dive into each zone under water, in the layer's own pod with the best main parts and a
     * radiator of tier {@code radiator}, 0 for none.
     *
     * @param limpets whether limpets come to the drill there (#921)
     */
    public static Map<String, Dive> underWater(int radiator, boolean limpets) {
        Map<ComponentTrack, Integer> parts = new EnumMap<>(bestParts(Dive.FLOODED));
        parts.put(ComponentTrack.RADIATOR, radiator);
        RealPods.Fit fit = RealPods.fit(CaveSurvey.podOf(Dive.FLOODED), parts);
        Map<String, Dive> dives = new LinkedHashMap<>();
        List<String> survey = BalanceFiles.read(BalanceFiles.CAVE_ORE);
        List<String> zones = EarlyRunModel.zoneNames(Dive.FLOODED);
        for (int index = 0; index < zones.size(); index++) {
            ZoneOre zone = load(zones.get(index), survey);
            dives.put(
                    zones.get(index),
                    typical(
                            fit,
                            Dive.FLOODED,
                            index,
                            limpets ? zone : zone.withDanger(zone.danger().withoutLimpets())));
        }
        return dives;
    }

    /**
     * The typical pilot's dive into each zone of the Lattice, in the layer's own pod with the best main parts.
     *
     * @param damped    whether it has the damped drill head (#928)
     * @param listeners whether crystal wakes Listeners there
     */
    public static Map<String, Dive> inCrystal(boolean damped, boolean listeners) {
        Map<ComponentTrack, Integer> parts = new EnumMap<>(bestParts(ZoneOre.Crystal.LAYER));
        if (damped) {
            parts.put(ComponentTrack.DAMPED_HEAD, 1);
        }
        RealPods.Fit fit = RealPods.fit(CaveSurvey.podOf(ZoneOre.Crystal.LAYER), parts);
        Map<String, Dive> dives = new LinkedHashMap<>();
        List<String> survey = BalanceFiles.read(BalanceFiles.CAVE_ORE);
        List<String> zones = EarlyRunModel.zoneNames(ZoneOre.Crystal.LAYER);
        for (int index = 0; index < zones.size(); index++) {
            ZoneOre zone = load(zones.get(index), survey);
            dives.put(
                    zones.get(index),
                    typical(
                            fit,
                            ZoneOre.Crystal.LAYER,
                            index,
                            listeners ? zone : zone.withDanger(zone.danger().withoutListeners())));
        }
        return dives;
    }

    /**
     * How ready the layer's own pod is for the bone of layer 7, with every part it takes and a breach brace of tier
     * {@code brace}, for a pilot who misses {@code missed} times the beats of the typical one.
     */
    public static Bone inBone(int brace, double missed) {
        Chassis chassis = CaveSurvey.podOf(Beat.LAYER);
        Map<ComponentTrack, Integer> parts = new EnumMap<>(ComponentTrack.class);
        for (ComponentTrack track : ComponentTrack.values()) {
            if (track.source() == ComponentTrack.Source.SOLD) {
                parts.put(track, Math.min(track.maxTier(), chassis.tierCap()));
            }
        }
        parts.put(ComponentTrack.BRACE, brace);
        Pilot pilot = Pilot.TYPICAL.with(Assumption.BEATS_MISSED, missed);
        RealPods.Fit fit = RealPods.fit(chassis, parts);
        Digging.Ground ground = ProgressionModel.ground(pilot, Beat.LAYER, ProgressionModel.WhatIf.AS_IT_IS);
        Ready ready = Ready.forLayer(fit, ground);
        Digging.Work work = Digging.wholeLayer(fit, ground);
        return new Bone(
                ready.is(pilot), ready.haul(), ready.spare(), ready.wreck(), work.harm(), work.dollarsAMinute());
    }

    /**
     * A pod in layer 7.
     *
     * @param ready whether it is ready for the layer
     * @param haul  its haul on a dive, as a share of the best undisturbed one
     * @param spare the share of the tank left on landing
     * @param wreck the chance of a wreck on a dive
     * @param harm  hull points that a dive takes on average
     * @param net   dollars a minute
     */
    public record Bone(boolean ready, double haul, double spare, double wreck, double harm, double net) {}

    /** The typical pilot's dive from the top of the zone {@code index} of {@code layer}, the zones above it dug. */
    private static Dive typical(RealPods.Fit fit, int layer, int index, ZoneOre zone) {
        double rows = CampaignBands.layer(layer).height()
                / (double) EarlyRunModel.zoneNames(layer).size();
        return Dive.run(
                Pilot.TYPICAL,
                fit,
                layer,
                zone,
                index * rows,
                rows,
                0,
                PodLining.rackSize(0),
                null,
                Prices.AS_THEY_ARE,
                0);
    }
}
