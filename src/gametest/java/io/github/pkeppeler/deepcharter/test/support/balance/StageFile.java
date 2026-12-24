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
    /** The world has one Badger (its shrine's), though the model sells one to each pilot. */
    private static final int BADGERS = 1;

    private StageFile() {}

    public static List<String> lines() {
        Climb solo = ProgressionModel.climb(1, Pilot.TYPICAL, Shopper.EVERYTHING);
        Climb crew = ProgressionModel.climb(StageKits.CREW, Pilot.TYPICAL, Shopper.EVERYTHING);
        List<String> facts = new ArrayList<>();
        for (Stage stage : Stage.values()) {
            facts.add(fact(StageKits.key(stage, 1), at(solo, stage)));
            facts.add(fact(StageKits.key(stage, StageKits.CREW), at(crew, stage)));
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
            case LAYER_2, LAYER_3, LAYER_4 ->
                climb.before().stream()
                        .filter(crew -> crew.layer() == stage.layer())
                        .findFirst()
                        .orElseThrow();
            // The model has no search for the wreck, only the day it is paid for: found, and one haul short of that.
            case WRECK_FOUND ->
                climb.before().stream()
                        .takeWhile(crew -> crew.pods().stream()
                                .allMatch(rig -> rig.chassis().equals(Chassis.MOLE)))
                        .toList()
                        .getLast();
            case LAYER_4_BOTTOM -> climb.end();
        };
    }

    private static String fact(String key, Crew crew) {
        // The biggest pod first, so that whoever is alone at the start has it and no one who joins gets another Badger.
        List<Rig> pods = oneBadger(crew.pods().stream()
                .sorted(Comparator.comparingInt((Rig rig) -> rig.chassis().tierCap())
                        .reversed())
                .toList());
        return "\"%s\": {\"minutes\": %d, \"dollars\": %d, \"debt\": 0, \"pods\": [%s]}"
                .formatted(
                        key,
                        Math.round(crew.seconds() / 60),
                        (long) crew.account(),
                        pods.stream().map(StageFile::pod).collect(Collectors.joining(", ")));
    }

    /** The crew with the world's one Badger for its first pilot who has one, and a Prospector's best for the others. */
    private static List<Rig> oneBadger(List<Rig> pods) {
        List<Rig> real = new ArrayList<>();
        int badgers = 0;
        for (Rig rig : pods) {
            boolean spare = rig.chassis().equals(Chassis.BADGER) && ++badgers > BADGERS;
            real.add(
                    spare
                            ? new Rig(
                                    Chassis.PROSPECTOR,
                                    rig.tiers().entrySet().stream()
                                            .collect(Collectors.toMap(
                                                    part -> part.getKey(),
                                                    part -> Math.min(part.getValue(), Chassis.PROSPECTOR.tierCap()))),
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
