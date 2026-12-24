package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Climb;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Shopper;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.WhatIf;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The six questions of #2316 and what the model answers. Pace, payoff and stakes are held to a range ({@link
 * #misses}); choice and crew warn in the report; extras is only reported.
 */
public final class Questions {
    /** Minutes of digging until one player is ready for layer 2: the user's (2026-12-23). */
    static final double PACE_LEAST = 45;

    static final double PACE_MOST = 75;
    /** (A) An upgrade changes haul, reach or survive by at least this share. */
    static final double PAYOFF_LEAST = 0.05;
    /** (A) Minutes of digging that giving up a wreck costs: about 13 is what #2267 aims at. */
    static final double GIVEN_UP_LEAST = 9;

    static final double GIVEN_UP_MOST = 18;
    /** (A) The same for a wreck towed home: about a tenth of the other. */
    static final double TOWED_LEAST = 0.5;

    static final double TOWED_MOST = 3;
    /** (A) Builds that are ready this many times as late as the quickest are not a choice. */
    private static final double CHOICE_MOST = 1.5;
    /** (A) The last of a crew is ready at most this many times as late as the first. */
    private static final double CREW_MOST = 1.5;
    /** (A) Without a core track, a pod is ready this much later. */
    private static final double CORE_DELAY = 1.05;

    private static final int CREW = 4;
    private static final List<Shopper> BUILDS = List.of(Shopper.HAUL_FIRST, Shopper.REACH_FIRST, Shopper.SURVIVE_FIRST);

    private final WhatIf whatIf;
    private final double losses;
    private final Climb solo;
    /** What each upgrade does that the model measures, in the layer where a build that buys it gets the most from it. */
    private final Map<Buy, Payoff> effects = new LinkedHashMap<>();
    /** The layer of each upgrade that it cannot measure ({@link Effect#stated}). */
    private final Map<Buy, Integer> stated = new LinkedHashMap<>();

    private record Payoff(int layer, Effect effect) {}

    /** The game as {@code whatIf} has it, with every loss at {@code losses} times its cost. */
    public Questions(WhatIf whatIf, double losses) {
        this.whatIf = whatIf;
        this.losses = losses;
        this.solo = climb(1, Shopper.EVERYTHING);
        payoffs();
    }

    private Climb climb(int crew, Shopper shopper) {
        return ProgressionModel.climb(crew, Pilot.TYPICAL, shopper, whatIf);
    }

    private Digging.Ground ground(int layer) {
        return ProgressionModel.ground(Pilot.TYPICAL, layer, whatIf);
    }

    /**
     * What each upgrade does at its best: for the pod it is bought for in any build, for the finished pod of that layer
     * when it is taken off again (a hopper feeds a liner that comes later), and alone on the layer's own pod (a shield
     * has little left to do beside coolant, which {@link #worse} tells and is no fault of the shield).
     */
    private void payoffs() {
        List<Climb> climbs = new ArrayList<>(List.of(solo));
        BUILDS.forEach(build -> climbs.add(climb(1, build)));
        for (Climb climb : climbs) {
            Map<Integer, RealPods.Fit> finished = new LinkedHashMap<>();
            for (ProgressionModel.Bought bought : climb.buys()) {
                finished.put(bought.layer(), after(bought.before(), bought.buy()));
            }
            for (ProgressionModel.Bought bought : climb.buys()) {
                Buy buy = bought.buy();
                if (!Effect.stated(buy).isEmpty()) {
                    stated.putIfAbsent(buy, bought.layer());
                    continue;
                }
                Digging.Ground ground = ground(bought.layer());
                Effect effect = Effect.of(bought.before(), after(bought.before(), buy), ground);
                RealPods.Fit last =
                        Objects.requireNonNull(finished.get(bought.layer()), "each layer bought in has its pod");
                if (buy instanceof Buy.Part part && last.tiers().getOrDefault(part.track(), 0) == part.tier()) {
                    effect = effect.orBetter(Effect.of(last.with(part.track(), part.tier() - 1), last, ground));
                }
                if (buy instanceof Buy.Part part) {
                    RealPods.Fit alone = Dives.bestPod(bought.layer()).with(ComponentTrack.SPOIL_HOPPER, 1);
                    effect = effect.orBetter(Effect.of(
                            alone.with(part.track(), part.tier() - 1), alone.with(part.track(), part.tier()), ground));
                }
                effects.merge(
                        buy,
                        new Payoff(bought.layer(), effect),
                        (kept, next) -> next.effect().most() > kept.effect().most() ? next : kept);
            }
        }
    }

    private static RealPods.Fit after(RealPods.Fit before, Buy buy) {
        return switch (buy) {
            case Buy.Part part -> before.with(part.track(), part.tier());
            case Buy.Suit suit -> before;
            case Buy.Restore restore -> RealPods.fit(restore.chassis(), before.tiers());
        };
    }

    /**
     * What the best tier of {@code track} that a Mole takes adds to the dollars a minute of a Mole with every other
     * main part at its best, in layer 2, as a share.
     */
    public double haulInLayerTwo(ComponentTrack track) {
        RealPods.Fit pod = Dives.bestPod(2).with(ComponentTrack.SPOIL_HOPPER, 1);
        return Effect.of(pod.with(track, 0), pod.with(track, pod.chassis().tierCap()), ground(2))
                .haul();
    }

    /** Every hard range that is not kept: what it is about, and a sentence that says what is wrong and what to do. */
    public Map<String, String> misses() {
        Map<String, String> misses = new LinkedHashMap<>();
        Optional<Double> ready = solo.readyFor(2, 0);
        if (ready.isEmpty() || ready.get() < PACE_LEAST || ready.get() > PACE_MOST) {
            misses.put(
                    "pace layer 2",
                    "one player is ready for layer 2 %s, and it should take %.0f to %.0f minutes of digging. %s"
                            .formatted(
                                    ready.map("after %.0f minutes"::formatted).orElse("never, whatever they buy"),
                                    PACE_LEAST,
                                    PACE_MOST,
                                    ready.isPresent() && ready.get() < PACE_LEAST
                                            ? "Layer 1 pays too much, its parts cost too little or layer 2 hurts too little."
                                            : "Layer 1 pays too little, its parts cost too much or layer 2 hurts too much."));
        }
        effects.forEach((buy, payoff) -> {
            Effect effect = payoff.effect();
            if (effect.most() < PAYOFF_LEAST) {
                misses.put(
                        "payoff " + buy.id(),
                        "%s does nothing a player notices in layer %d (%s): each upgrade changes one of these by %.0f in"
                                        .formatted(buy.id(), payoff.layer(), effect.words(), PAYOFF_LEAST * 100)
                                + " 100. Make it do more, or do not sell it.");
            }
        });
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            stakes(layer, misses);
        }
        return misses;
    }

    private void stakes(int layer, Map<String, String> misses) {
        Stakes stakes = Stakes.of(ground(layer), losses);
        if (stakes.towed() < TOWED_LEAST || stakes.towed() > TOWED_MOST) {
            misses.put(
                    "stakes layer %d towed home".formatted(layer),
                    "a wreck towed home from layer %d costs %.1f minutes of digging there, and it should cost %.1f to %.1f. Change the tug's or the restore's price."
                            .formatted(layer, stakes.towed(), TOWED_LEAST, TOWED_MOST));
        }
        if (stakes.givenUp().isEmpty()) {
            misses.put(
                    "stakes layer %d way back".formatted(layer),
                    "a %s lost in layer %d cannot be given up, nor restored on debt: a crew with no money has no way back to it."
                            .formatted(CaveSurvey.podOf(layer).id(), layer));
            return;
        }
        double givenUp = stakes.givenUp().get();
        if (givenUp < GIVEN_UP_LEAST || givenUp > GIVEN_UP_MOST) {
            misses.put(
                    "stakes layer %d given up".formatted(layer),
                    "giving up a wreck in layer %d costs %.1f minutes of digging there, and it should cost %.0f to %.0f. Change what a write-off costs at that depth."
                            .formatted(layer, givenUp, GIVEN_UP_LEAST, GIVEN_UP_MOST));
        }
    }

    /** The six answers for the report, a fact a line. */
    List<String> lines() {
        List<String> lines = new ArrayList<>();
        Climb crew = climb(CREW, Shopper.EVERYTHING);
        paceAndCrew(lines, crew);
        effects.forEach((buy, payoff) -> lines.add("answer payoff %s: in layer %d, %s"
                .formatted(buy.id(), payoff.layer(), payoff.effect().words())));
        stated.forEach((buy, layer) -> lines.add("answer payoff %s: in layer %d, %s, stated and not measured"
                .formatted(buy.id(), layer, Effect.stated(buy))));
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            Stakes stakes = Stakes.of(ground(layer), losses);
            for (int pods : new int[] {1, CREW}) {
                lines.add(
                        "answer stakes layer %d, %s: a wreck towed home %s, given up %s, a dry tank %s, a lost hold %s, a gas pocket %s, lava %s minutes of digging"
                                .formatted(
                                        layer,
                                        pods == 1 ? "one player" : "a crew of " + pods,
                                        tenths(stakes.towed() / pods),
                                        stakes.givenUp()
                                                .map(minutes -> tenths(minutes / pods))
                                                .orElse("(it cannot be)"),
                                        tenths(stakes.dry() / pods),
                                        tenths(stakes.hold() / pods),
                                        tenths(stakes.gas() / pods),
                                        tenths(stakes.lava() / pods)));
            }
        }
        choice(lines, 1);
        choice(lines, CREW);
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
                                    CREW,
                                    minutes(crew.readyFor(layer, 0)),
                                    minutes(crew.readyFor(layer, CREW - 1))));
        }
        for (int layer = 2; layer <= CampaignBands.lastLayer(); layer++) {
            Optional<Double> first = crew.readyFor(layer, 0);
            Optional<Double> last = crew.readyFor(layer, CREW - 1);
            boolean apart = last.isEmpty() || last.get() > first.orElse(0.0) * CREW_MOST;
            lines.add("answer crew layer %d: the last of %d is ready %s min after the first%s"
                    .formatted(
                            layer,
                            CREW,
                            minutes(last.map(at -> at - first.orElse(0.0))),
                            apart ? ", WARNING: over half as long again" : ""));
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
        BUILDS.forEach(build -> builds.put(build, climb(crew, build)));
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
                            slowest > quickest * CHOICE_MOST ? ", WARNING: over half as long again" : ""));
        }
    }

    /** Upgrades with a cheaper or equal one in the same layer that does more of everything. */
    private void worse(List<String> lines) {
        effects.forEach((buy, payoff) -> effects.entrySet().stream()
                .filter(other -> payoff.effect().most() >= PAYOFF_LEAST
                        && other.getValue().layer() == payoff.layer()
                        && track(other.getKey()) != track(buy)
                        && other.getKey().price() <= buy.price()
                        && payoff.effect().isUnder(other.getValue().effect()))
                .findFirst()
                .ifPresent(other -> lines.add(
                        "answer choice %s: WARNING: %s costs no more, does no less of anything and more of something"
                                .formatted(buy.id(), other.getKey().id()))));
    }

    private static ComponentTrack track(Buy measured) {
        return ((Buy.Part) measured).track();
    }

    /** Which tracks a pod cannot do without for each layer, by taking each off the shelves, and how long it all takes. */
    private void extras(List<String> lines, Climb crew) {
        Map<Integer, List<String>> core = new LinkedHashMap<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            if (track.source() != ComponentTrack.Source.SOLD) {
                continue;
            }
            Climb without = ProgressionModel.climb(1, Pilot.TYPICAL, Shopper.EVERYTHING, WhatIf.without(track));
            for (int layer = 2; layer <= CampaignBands.lastLayer(); layer++) {
                double with = solo.readyFor(layer, 0).orElse(Double.POSITIVE_INFINITY);
                if (without.readyFor(layer, 0).orElse(Double.POSITIVE_INFINITY) > with * CORE_DELAY) {
                    core.computeIfAbsent(layer, in -> new ArrayList<>()).add(track.id());
                }
            }
        }
        for (int layer = 2; layer <= CampaignBands.lastLayer(); layer++) {
            lines.add("answer extras core for layer %d: %s; every other track is an extra"
                    .formatted(layer, String.join(", ", core.getOrDefault(layer, List.of("none")))));
        }
        lines.add("answer extras everything: %s min for one player, %s for a crew of %d"
                .formatted(minutes(Optional.of(end(solo))), minutes(Optional.of(end(crew))), CREW));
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
