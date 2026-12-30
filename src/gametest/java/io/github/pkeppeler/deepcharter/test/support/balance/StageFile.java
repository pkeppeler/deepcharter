package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.start.Stage;
import io.github.pkeppeler.deepcharter.start.StageKits;
import io.github.pkeppeler.deepcharter.suit.SuitTrack;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Climb;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Crew;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Rig;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Shopper;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.WhatIf;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * What the progression model says a crew owns at each later start (#2345, ADR 0232), as the lines of the mod's {@code
 * start_stages.json}: one crew at one stage a line. It asks the steady crew of the snapshot, who buy everything.
 */
public final class StageFile {
    /** (A) The dives that a stage's cash pays for. By then a crew has sold two hauls. */
    private static final int DIVES = 3;

    /** The cash is a whole number of these, in dollars. */
    private static final int ROUND = 50;

    private StageFile() {}

    public static List<String> lines() {
        Climb solo = ProgressionModel.climb(1, Pilot.TYPICAL, Shopper.EVERYTHING);
        Climb crew = ProgressionModel.climb(StageKits.CREW, Pilot.TYPICAL, Shopper.EVERYTHING);
        List<String> facts = new ArrayList<>();
        for (Stage stage : Stage.values()) {
            facts.add(fact(StageKits.key(stage, 1), solo, stage));
            facts.add(fact(StageKits.key(stage, StageKits.CREW), crew, stage));
        }
        List<String> lines = new ArrayList<>();
        lines.add("{");
        for (int i = 0; i < facts.size(); i++) {
            lines.add("  " + facts.get(i) + (i < facts.size() - 1 ? "," : ""));
        }
        lines.add("}");
        return lines;
    }

    /** The crew as it comes to {@code stage}. */
    public static Crew at(Climb climb, Stage stage) {
        return switch (stage) {
            case LAYER_2, LAYER_3, LAYER_4, LAYER_5, LAYER_6, LAYER_7 ->
                climb.before().stream()
                        .filter(crew -> crew.layer() == stage.layer())
                        .findFirst()
                        .orElseThrow();
            // The model has no search for a wreck, only the day it is paid for: found, and one haul short of that.
            case WRECK_FOUND -> lastBefore(climb, Chassis.PROSPECTOR);
            // The Hauler's takes Lymphium too, which lies in this zone and nowhere else.
            case LAYER_4_BOTTOM -> lastBefore(climb, Chassis.HAULER);
        };
    }

    /** The crew at its last dive before anybody has a {@code chassis}. */
    private static Crew lastBefore(Climb climb, Chassis chassis) {
        return climb.before().stream()
                .takeWhile(crew ->
                        crew.pods().stream().allMatch(rig -> rig.chassis().tierCap() < chassis.tierCap()))
                .toList()
                .getLast();
    }

    /**
     * The cash of a stage (#2624): each pilot has what the first dives of the crew's first pod cost where the stage
     * begins, in fuel, repairs, charges, coolant and wrecks. What the climb had on its account is whatever its last
     * round of dives left over, and moves by a whole round when a price does.
     */
    public static long dollars(Climb climb, Stage stage, Prices prices) {
        Crew crew = at(climb, stage);
        Rig first = pods(crew).getFirst();
        double each = firstDives(DIVES, first.chassis(), first.tiers(), stage, prices).stream()
                .mapToDouble(Dive::costs)
                .sum();
        return Math.round(crew.pods().size() * each / ROUND) * ROUND;
    }

    /** The first {@code count} dives of a pod where {@code stage} begins. */
    public static List<Dive> firstDives(
            int count, Chassis chassis, Map<ComponentTrack, Integer> parts, Stage stage, Prices prices) {
        return Digging.first(
                count,
                RealPods.fit(chassis, parts),
                ProgressionModel.ground(Pilot.TYPICAL, stage.layer(), WhatIf.AS_IT_IS.withPrices(prices)),
                stage.zone());
    }

    /**
     * What {@code crew} is handed. The biggest pod first, so that whoever is alone at the start has it and no one who
     * joins gets another of a kind the world has one of.
     */
    private static List<Rig> pods(Crew crew) {
        return oneOfEach(crew.pods().stream()
                .sorted(Comparator.comparingInt((Rig rig) -> rig.chassis().tierCap())
                        .reversed())
                .toList());
    }

    private static String fact(String key, Climb climb, Stage stage) {
        Crew crew = at(climb, stage);
        return "\"%s\": {\"minutes\": %d, \"dollars\": %d, \"debt\": 0, \"pods\": [%s]}"
                .formatted(
                        key,
                        Math.round(crew.seconds() / 60),
                        dollars(climb, stage, Prices.AS_THEY_ARE),
                        pods(crew).stream().map(StageFile::pod).collect(Collectors.joining(", ")));
    }

    /**
     * The crew with the wrecks one world gives it: one Hauler (#2550), the one Badger, and a Prospector's best for the
     * others. A pilot whose pod is taken gets the next smaller that is left.
     */
    private static List<Rig> oneOfEach(List<Rig> pods) {
        List<Chassis> left = new ArrayList<>(List.of(Chassis.HAULER, Chassis.BADGER));
        List<Rig> real = new ArrayList<>();
        for (Rig rig : pods) {
            Chassis due = left.stream()
                    .filter(chassis -> chassis.tierCap() <= rig.chassis().tierCap())
                    .findFirst()
                    .orElse(Chassis.PROSPECTOR);
            boolean spare = due.tierCap() < rig.chassis().tierCap();
            left.remove(due);
            real.add(
                    spare
                            ? new Rig(
                                    due,
                                    rig.tiers().entrySet().stream()
                                            .collect(Collectors.toMap(
                                                    part -> part.getKey(),
                                                    part -> Math.min(part.getValue(), due.tierCap()))),
                                    rig.owned())
                            : rig);
        }
        return real;
    }

    private static String pod(Rig rig) {
        String parts = rig.tiers().entrySet().stream()
                .filter(part -> part.getValue() > 0)
                .sorted(Map.Entry.comparingByKey())
                .map(part -> "\"%s\": %d".formatted(part.getKey().id(), part.getValue()))
                .collect(Collectors.joining(", "));
        List<String> suit = new ArrayList<>();
        for (SuitTrack track : SuitTrack.values()) {
            int tier = (int) IntStream.rangeClosed(1, track.maxTier())
                    .filter(each -> rig.owned().contains(new Buy.Suit(track, each).id()))
                    .count();
            suit.add("\"%s\": %d".formatted(track.id(), tier));
        }
        String tools = Buy.all().stream()
                .filter(buy -> buy instanceof Buy.Tool && rig.owned().contains(buy.id()))
                .map(buy -> "\"" + buy.id() + "\"")
                .collect(Collectors.joining(", "));
        return "{\"chassis\": \"%s\", \"parts\": {%s}, \"suit\": {%s}%s}"
                .formatted(
                        rig.chassis().id(),
                        parts,
                        String.join(", ", suit),
                        tools.isEmpty() ? "" : ", \"tools\": [" + tools + "]");
    }
}
