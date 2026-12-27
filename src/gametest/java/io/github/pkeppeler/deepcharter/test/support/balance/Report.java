package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Climb;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Shopper;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The answers of #2316 as lines of the snapshot. {@link Questions} holds the first three to a range; choice and crew
 * only warn here, and extras is only told.
 */
final class Report {
    /** (A) Builds that are ready this many times as late as the quickest are not a choice. */
    private static final double CHOICE_MOST = 1.5;
    /** (A) The last of a crew is ready at most this many times as late as the first. */
    private static final double CREW_MOST = 1.5;
    /**
     * (A) Without a core track, a pod is ready this many times as late, and by more than a dive: less is only another
     * landing that a purchase falls on.
     */
    private static final double CORE_DELAY = 1.05;

    private final Questions questions;
    private final Climb solo;

    Report(Questions questions) {
        this.questions = questions;
        this.solo = questions.solo();
    }

    /** The six answers for the report, a fact a line. */
    List<String> lines() {
        List<String> lines = new ArrayList<>();
        Climb crew = questions.climb(Snapshot.CREW, Shopper.EVERYTHING);
        paceAndCrew(lines, crew);
        deeper(lines);
        payoff(lines, crew);
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            List<Stakes.Loss> losses = questions.losses(layer);
            for (int pods : new int[] {1, Snapshot.CREW}) {
                lines.add("answer stakes layer %d, %s: minutes of digging for %s"
                        .formatted(
                                layer,
                                pods == 1 ? "one player" : "a crew of " + pods,
                                losses.stream()
                                        .map(loss -> loss.what() + " " + tenths(loss.minutes() / pods))
                                        .collect(Collectors.joining(", "))));
            }
        }
        choice(lines, 1);
        choice(lines, Snapshot.CREW);
        worse(lines);
        extras(lines, crew);
        return lines;
    }

    private void paceAndCrew(List<String> lines, Climb crew) {
        for (int layer = 2; layer <= CampaignBands.lastLayer(); layer++) {
            Optional<Double> alone = solo.readyFor(layer, 0);
            lines.add(
                    "answer pace layer %d: one player is ready after %s min, %s since they began on the layer above, a crew of %d after %s to %s"
                            .formatted(
                                    layer,
                                    minutes(alone),
                                    minutes(alone.map(at -> at - startOf(solo, at))),
                                    Snapshot.CREW,
                                    minutes(crew.readyFor(layer, 0)),
                                    minutes(crew.readyFor(layer, Snapshot.CREW - 1))));
        }
        Climb noSuits = questions.climb(1, Shopper.NO_SUITS);
        for (int layer = 2; layer <= CampaignBands.lastLayer(); layer++) {
            lines.add("answer pace layer %d, with no suits bought: one player is ready after %s min"
                    .formatted(layer, minutes(noSuits.readyFor(layer, 0))));
        }
        Climb knowing = questions.climbMendingFromLayerOne(1);
        Climb knowingCrew = questions.climbMendingFromLayerOne(Snapshot.CREW);
        lines.add(
                "answer pace layer 2, if a pilot knew in layer 1 what layer 2 asks (no limit): one player is ready after %s min, a crew of %d after %s to %s"
                        .formatted(
                                minutes(knowing.readyFor(2, 0)),
                                Snapshot.CREW,
                                minutes(knowingCrew.readyFor(2, 0)),
                                minutes(knowingCrew.readyFor(2, Snapshot.CREW - 1))));
        for (int layer = 2; layer <= CampaignBands.lastLayer(); layer++) {
            Optional<Double> first = crew.readyFor(layer, 0);
            Optional<Double> last = crew.readyFor(layer, Snapshot.CREW - 1);
            boolean apart = last.isEmpty() || last.get() > first.orElse(0.0) * CREW_MOST;
            lines.add("answer crew layer %d: the last of %d is ready %s min after the first%s"
                    .formatted(
                            layer,
                            Snapshot.CREW,
                            minutes(last.map(at -> at - first.orElse(0.0))),
                            apart ? warning(CREW_MOST) : ""));
        }
    }

    /** What each step down from the top of layer 1 to layer 2 changes about a minute's pay. */
    private void deeper(List<String> lines) {
        for (Questions.Step step : questions.steps()) {
            lines.add(
                    "answer deeper %s: a minute pays $%d, and $%d in %s above it, to the pod they have after %s min; $%d and $%d with the best main parts"
                            .formatted(
                                    step.to(),
                                    Snapshot.coarse(step.after()),
                                    Snapshot.coarse(step.before()),
                                    step.from(),
                                    minutes(Optional.of(step.minute())),
                                    Snapshot.coarse(step.bestAfter()),
                                    Snapshot.coarse(step.bestBefore())));
        }
    }

    /** The minutes at which the pilot of {@code climb} began on the layer they are in at {@code minutes}. */
    private static double startOf(Climb climb, double minutes) {
        return climb.wentTo().values().stream()
                .mapToDouble(at -> at / 60)
                .filter(at -> at < minutes)
                .max()
                .orElse(0);
    }

    private void choice(List<String> lines, int crew) {
        Map<Shopper, Climb> builds = new EnumMap<>(Shopper.class);
        Questions.BUILDS.forEach(build -> builds.put(build, questions.climb(crew, build)));
        for (int layer = 2; layer <= CampaignBands.lastLayer(); layer++) {
            int to = layer;
            List<Double> times = builds.values().stream()
                    .map(climb -> climb.readyFor(to, crew - 1).orElse(Double.POSITIVE_INFINITY))
                    .toList();
            double quickest = times.stream().mapToDouble(at -> at).min().orElseThrow();
            double slowest = times.stream().mapToDouble(at -> at).max().orElseThrow();
            lines.add("answer choice layer %d, %s: ready after %s min%s"
                    .formatted(
                            layer,
                            crew == 1 ? "one player" : "a crew of " + crew,
                            builds.entrySet().stream()
                                    .map(build -> words(build.getKey()) + " "
                                            + minutes(build.getValue().readyFor(to, crew - 1)))
                                    .collect(Collectors.joining(", ")),
                            slowest > quickest * CHOICE_MOST ? warning(CHOICE_MOST) : ""));
        }
    }

    /** Upgrades with a cheaper or equal one in the same layer that does more of everything. */
    private void worse(List<String> lines) {
        double least = Limits.value("payoff_least");
        questions.payoffs().forEach((buy, payoff) -> {
            if (payoff.effect().most() < least) {
                return;
            }
            questions.payoffs().entrySet().stream()
                    .filter(other -> other.getValue().layer() == payoff.layer()
                            && !sameTrack(other.getKey(), buy)
                            && other.getKey().entry().dollars() <= buy.entry().dollars()
                            && payoff.effect().isUnder(other.getValue().effect()))
                    .findFirst()
                    .ifPresent(other -> lines.add(
                            "answer choice %s: WARNING: %s costs no more, does no less of anything and more of something"
                                    .formatted(buy.id(), other.getKey().id())));
        });
    }

    /** Which tracks each layer cannot do without, by taking each off the shelves, and how long it all takes. */
    private void extras(List<String> lines, Climb crew) {
        core(lines);
        lines.add("answer extras upgrades: %s min for one player, %s for a crew of %d"
                .formatted(
                        minutes(Optional.of(solo.upgraded() / 60)),
                        minutes(Optional.of(crew.upgraded() / 60)),
                        Snapshot.CREW));
        lines.add("answer extras everything, the tools too: %s min for one player, %s for a crew of %d"
                .formatted(minutes(Optional.of(end(solo))), minutes(Optional.of(end(crew))), Snapshot.CREW));
    }

    /**
     * For one player only: in a crew on one account a part more or less moves the last pod by up to half an hour, for
     * no more than who buys what on which landing.
     */
    private void core(List<String> lines) {
        Map<Integer, List<String>> core = new LinkedHashMap<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            if (track.source() != ComponentTrack.Source.SOLD) {
                continue;
            }
            Climb without = questions.climbWithout(track);
            for (int layer = 2; layer <= CampaignBands.lastLayer(); layer++) {
                double usual = solo.readyFor(layer, 0).orElse(Double.POSITIVE_INFINITY);
                double late = without.readyFor(layer, 0).orElse(Double.POSITIVE_INFINITY);
                if (late > usual * CORE_DELAY
                        && late > usual + Dives.of(layer - 1).seconds() / 60) {
                    core.computeIfAbsent(layer, in -> new ArrayList<>()).add(track.id());
                }
            }
        }
        for (int layer = 2; layer <= CampaignBands.lastLayer(); layer++) {
            lines.add("answer extras core for layer %d, one player: %s; every other track is an extra"
                    .formatted(layer, String.join(", ", core.getOrDefault(layer, List.of("none")))));
        }
    }

    private static boolean sameTrack(Buy one, Buy other) {
        return one instanceof Buy.Part first && other instanceof Buy.Part second && first.track() == second.track();
    }

    private void payoff(List<String> lines, Climb crew) {
        Map<Buy, Questions.Payoff> inACrew = questions.payoffs(List.of(crew));
        questions.payoffs().forEach((buy, payoff) -> {
            Questions.Payoff shared = inACrew.get(buy);
            lines.add("answer payoff %s: in layer %d, %s%s"
                    .formatted(
                            buy.id(),
                            payoff.layer(),
                            payoff.effect().words(),
                            shared == null
                                    ? ""
                                    : ", in a crew of %d %s at most"
                                            .formatted(
                                                    Snapshot.CREW,
                                                    Effect.percent(
                                                            shared.effect().most()))));
        });
        for (Buy buy : Buy.all()) {
            Effect.stated(buy)
                    .filter(what -> solo.first(buy.id()).isPresent())
                    .ifPresent(what ->
                            lines.add("answer payoff %s: %s, stated and not measured".formatted(buy.id(), what)));
        }
    }

    private static String warning(double most) {
        return ", WARNING: over %s times as long".formatted(most);
    }

    private static double end(Climb climb) {
        return climb.dives().getLast().endSeconds() / 60;
    }

    private static String words(Shopper build) {
        return build.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String minutes(Optional<Double> at) {
        return at.map(minutes -> Integer.toString(Snapshot.rounded(minutes))).orElse("never");
    }

    private static String tenths(double minutes) {
        return String.format(Locale.ROOT, "%.1f", minutes);
    }
}
