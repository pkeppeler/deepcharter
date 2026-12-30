package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.layer.Beat;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Climb;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Shopper;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.WhatIf;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The three questions of #2316 that can fail a build: pace, payoff and stakes, each held to its range in {@code
 * balance/limits.txt}. {@link Report} has all six answers. A fourth thing fails one too: a step down from the top of
 * layer 1 to layer 2 that pays less (#2418).
 */
public final class Questions {
    /** Under this an upgrade does nothing at all; from here to its line it works and is too weak to feel. */
    private static final double NOTHING = 0.005;

    /**
     * (A) How much better the next zone pays the pod on the way there, at least. The smallest step was measured at
     * 4.95% over 25 starts, and under 3% nobody feels it (#2418).
     */
    private static final double STEP_LEAST = 0.03;

    private static final String ADD_NOTHING =
            " Do not add a miss to balance/limits.txt, nor move a line of it, nor mark an upgrade as stated:"
                    + " change the price, the effect or the place, or ask the user.";
    static final List<Shopper> BUILDS = List.of(Shopper.HAUL_FIRST, Shopper.REACH_FIRST, Shopper.SURVIVE_FIRST);

    private final WhatIf whatIf;
    private final Climb solo;
    /** What each upgrade that the model measures does, in the order of {@link Buy#all}. */
    private final Map<Buy, Payoff> payoffs;

    /** What an upgrade does, in the layer where a build gets the most from it. */
    record Payoff(int layer, Effect effect) {}

    /**
     * A hard range that is not kept.
     *
     * @param figure what it is
     * @param low    true when the figure is under its range, false when over
     * @param why    what is wrong and what to do
     */
    public record Miss(double figure, boolean low, String why) {
        /** True when this is no worse than {@code known}. */
        boolean within(double known) {
            return low ? figure >= known : figure <= known;
        }
    }

    /** The game as {@code whatIf} has it. */
    public Questions(WhatIf whatIf) {
        this.whatIf = whatIf;
        this.solo = climb(1, Shopper.EVERYTHING);
        List<Climb> climbs = new ArrayList<>(List.of(solo));
        BUILDS.forEach(build -> climbs.add(climb(1, build)));
        this.payoffs = payoffs(climbs);
    }

    Climb solo() {
        return solo;
    }

    Map<Buy, Payoff> payoffs() {
        return payoffs;
    }

    Climb climb(int crew, Shopper shopper) {
        return ProgressionModel.climb(crew, Pilot.TYPICAL, shopper, whatIf);
    }

    /** The climb of pilots who know from the first dive what the next layer asks. */
    Climb climbMendingFromLayerOne(int crew) {
        return ProgressionModel.climb(crew, Pilot.TYPICAL.mendingFromLayerOne(), Shopper.EVERYTHING, whatIf);
    }

    Climb climbWithout(ComponentTrack track) {
        return ProgressionModel.climb(1, Pilot.TYPICAL, Shopper.EVERYTHING, whatIf.without(track));
    }

    private Digging.Ground ground(int layer) {
        return ProgressionModel.ground(Pilot.TYPICAL, layer, whatIf);
    }

    List<Stakes.Loss> losses(int layer) {
        return Stakes.in(ground(layer), whatIf);
    }

    /** What each measured upgrade does at its best, over what is bought in {@code climbs}. */
    Map<Buy, Payoff> payoffs(List<Climb> climbs) {
        Map<Buy, Payoff> best = new HashMap<>();
        for (Climb climb : climbs) {
            Map<Integer, RealPods.Fit> finished = new LinkedHashMap<>();
            for (ProgressionModel.Bought bought : climb.buys()) {
                finished.put(bought.layer(), after(bought.before(), bought.buy()));
            }
            for (ProgressionModel.Bought bought : climb.buys()) {
                Buy buy = bought.buy();
                if (Effect.stated(buy).isPresent()) {
                    continue;
                }
                RealPods.Fit last =
                        Objects.requireNonNull(finished.get(bought.layer()), "each layer bought in has its pod");
                best.merge(
                        buy,
                        new Payoff(
                                usedIn(bought),
                                buy instanceof Buy.Part part
                                        ? atItsBest(part, bought, last)
                                        : Effect.of(
                                                bought.before(), after(bought.before(), buy), ground(bought.layer()))),
                        (kept, next) -> next.effect().most() > kept.effect().most() ? next : kept);
            }
        }
        Map<Buy, Payoff> ordered = new LinkedHashMap<>();
        for (Buy buy : Buy.all()) {
            if (best.containsKey(buy)) {
                ordered.put(buy, best.get(buy));
            }
        }
        return ordered;
    }

    /**
     * The layer that a buy is judged in: the one it was bought in, but for a better breach brace, which is bought to go
     * down to the beat and does nothing above it (#2813).
     */
    private static int usedIn(ProgressionModel.Bought bought) {
        return bought.buy() instanceof Buy.Part part && part.track() == ComponentTrack.BRACE && part.tier() > 1
                ? Math.max(Beat.LAYER, bought.layer())
                : bought.layer();
    }

    /**
     * What {@code part} does at its best: for the pod it is {@code bought} for, for the {@code finished} pod of that
     * layer when it is taken off again (a hopper feeds a liner that comes later), and alone on the layer's own pod (a
     * shield has little left to do beside coolant, which {@link Report} tells and is no fault of the shield).
     */
    private Effect atItsBest(Buy.Part part, ProgressionModel.Bought bought, RealPods.Fit finished) {
        Digging.Ground ground = ground(usedIn(bought));
        Effect effect = Effect.of(bought.before(), after(bought.before(), part), ground);
        if (finished.tiers().getOrDefault(part.track(), 0) == part.tier()) {
            effect = effect.orBetter(Effect.of(finished.with(part.track(), part.tier() - 1), finished, ground));
        }
        RealPods.Fit alone = Dives.bestPod(bought.layer()).with(ComponentTrack.SPOIL_HOPPER, 1);
        return effect.orBetter(
                Effect.of(alone.with(part.track(), part.tier() - 1), alone.with(part.track(), part.tier()), ground));
    }

    /** The pod with what was bought on it; the hopper comes with a part that is of no use without. */
    static RealPods.Fit after(RealPods.Fit before, Buy buy) {
        return switch (buy) {
            case Buy.Part part ->
                (Buy.USE_BRICK.contains(part.track()) ? before.with(ComponentTrack.SPOIL_HOPPER, 1) : before)
                        .with(part.track(), part.tier());
            case Buy.Suit suit -> before;
            case Buy.Tool tool -> before;
            case Buy.Restore restore -> RealPods.fit(restore.chassis(), before.tiers());
        };
    }

    /** One purchase of a pilot of one kind, alone or in a crew. */
    private record Made(Shopper shopper, int crew, ProgressionModel.Bought bought) {
        String who() {
            return "%s, a crew of %d, layer %d".formatted(shopper, crew, bought.layer());
        }
    }

    /** What a pilot of any build buys, alone and in a crew. */
    private Stream<Made> everyPurchase() {
        return IntStream.of(1, Snapshot.CREW)
                .boxed()
                .flatMap(crew -> Arrays.stream(Shopper.values())
                        .flatMap(shopper ->
                                climb(crew, shopper).buys().stream().map(bought -> new Made(shopper, crew, bought))));
    }

    /**
     * What a pilot of any build, alone or in a crew, bought and had only harm of over the layer they bought it for.
     * Empty when every purchase is one a player could want.
     */
    public List<String> regretted() {
        List<String> regretted = new ArrayList<>();
        everyPurchase().forEach(made -> {
            if (made.bought().buy() instanceof Buy.Part part) {
                RealPods.Fit before = made.bought().before();
                Effect effect = Effect.of(
                        before, after(before, part), ground(made.bought().layer()));
                if (effect.most() < NOTHING && effect.least() < -NOTHING) {
                    regretted.add("%s, %s: %s".formatted(made.who(), part.id(), effect.words()));
                }
            }
        });
        return regretted;
    }

    /**
     * What the first pilot of {@code climb}, who lets nothing come before it, bought for a pod that was
     * the next layer's chassis and short of something there, and that raised nothing it was short of. By the figures
     * alone, and not by {@link Ready#mends}, which the pilot goes by.
     *
     * @param asked how many purchases were for such a pod
     */
    public record Beside(List<String> bought, int asked) {
        /** Of {@code climb}, flown by {@code pilot} in the game as {@code whatIf} has it. */
        public static Beside of(Climb climb, Pilot pilot, WhatIf whatIf) {
            List<String> beside = new ArrayList<>();
            int asked = 0;
            for (ProgressionModel.Bought bought : climb.buys()) {
                int next = bought.layer() + 1;
                if (!pilot.mendsIn(bought.layer())
                        || next > whatIf.layers()
                        || !Ready.chassisFits(bought.before().chassis(), next)) {
                    continue;
                }
                Digging.Ground ground = ProgressionModel.ground(pilot, next, whatIf);
                Ready was = Ready.forLayer(bought.before(), ground);
                if (was.is(pilot)) {
                    continue;
                }
                asked++;
                Ready is = Ready.forLayer(after(bought.before(), bought.buy()), ground);
                boolean raised = (was.haul() < pilot.get(Assumption.READY_HAUL) && is.haul() > was.haul())
                        || (was.spare() < pilot.get(Assumption.READY_TANK) && is.spare() > was.spare())
                        || (was.wreck() > pilot.get(Assumption.READY_WRECK) && is.wreck() < was.wreck());
                if (!raised) {
                    beside.add(("%s in layer %d: from %s to %s (if no part mends that pod, the pilot rightly bought the"
                                    + " cheapest: allow it here)")
                            .formatted(bought.buy().id(), bought.layer(), was, is));
                }
            }
            return new Beside(beside, asked);
        }
    }

    /** Each hopper that a pilot of any build, alone or in a crew, bought with no liner and no shield on the pod. */
    public List<String> hoppersWithNothingToFeed() {
        return everyPurchase()
                .filter(made -> made.bought().buy() instanceof Buy.Part part
                        && part.track() == ComponentTrack.SPOIL_HOPPER
                        && Buy.USE_BRICK.stream()
                                .noneMatch(use -> made.bought().before().tiers().containsKey(use)))
                .map(Made::who)
                .toList();
    }

    /** What a hopper with nothing to feed changes about a layer 1 pod, as a share: nothing, for it is dumped empty. */
    public double loneHopper() {
        RealPods.Fit pod = Dives.bestPod(1);
        Effect effect = Effect.of(pod, pod.with(ComponentTrack.SPOIL_HOPPER, 1), ground(1));
        return Math.max(effect.most(), -effect.least());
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

    /**
     * What a rack of {@code tier} adds to the harm a pod takes, at its best in any layer, over a rack a tier smaller on
     * a pod as heavy (#2311). A heavy pod turns home sooner and so meets less harm a dive: that is no doing of the
     * bricks, and {@link Effect} counts it to the rack.
     */
    public double rackBricksSurvive(int tier) {
        double best = 0;
        float weight = (PodLining.rackSize(tier) - PodLining.rackSize(tier - 1)) * PodLiningTuning.DEFAULT.brickMass();
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            RealPods.Fit pod = Dives.bestPod(layer).with(ComponentTrack.SPOIL_HOPPER, 1);
            if (tier > pod.chassis().tierCap()) {
                continue;
            }
            for (ComponentTrack use : Buy.USE_BRICK) {
                for (int useTier = 1;
                        useTier <= Math.min(use.maxTier(), pod.chassis().tierCap());
                        useTier++) {
                    RealPods.Fit burns = pod.with(use, useTier);
                    best = Math.max(
                            best,
                            Effect.of(
                                            burns.with(ComponentTrack.BRICK_RACK, tier - 1)
                                                    .laden(weight),
                                            burns.with(ComponentTrack.BRICK_RACK, tier),
                                            ground(layer))
                                    .survive());
                }
            }
        }
        return best;
    }

    /**
     * What a brick press (#2508) does for a pilot who fills the rack and carries {@code packed} bricks more, in each
     * layer and with each part that burns them. The pod without one is made as heavy as the press makes the other, by
     * what the spoil and bricks aboard weigh on average: a heavy pod turns home sooner ({@link #rackBricksSurvive}).
     *
     * @param words takes what it does in each case, for the log
     * @return the most it adds to the harm that the hull takes, as a share
     */
    public double survivesWithPress(int packed, Map<String, String> words) {
        double best = 0;
        for (int layer = 2; layer <= CampaignBands.lastLayer(); layer++) {
            RealPods.Fit pod = Dives.bestPod(layer).with(ComponentTrack.SPOIL_HOPPER, 1);
            for (ComponentTrack use : Buy.USE_BRICK) {
                int tier = Math.min(use.maxTier(), pod.chassis().tierCap());
                RealPods.Fit burns = pod.with(use, tier);
                Digging.Ground ground = ground(layer);
                RealPods.Fit without = burns.carrying(packed);
                RealPods.Fit with = burns.with(ComponentTrack.BRICK_PRESS, 1).carrying(packed);
                double heavier = Digging.wholeLayer(with, ground).stores()
                        - Digging.wholeLayer(without, ground).stores();
                Effect effect = Effect.of(without.laden((float) Math.max(0, heavier)), with, ground);
                words.put(
                        "layer %d, %s %d".formatted(layer, use.id(), tier),
                        "%s, %.1f heavier".formatted(effect.words(), heavier));
                best = Math.max(best, effect.survive());
            }
        }
        return best;
    }

    /** True for an upgrade whose most is under {@code least}, and for one that does nothing, whatever the range. */
    public static boolean isMiss(double most, double least) {
        return most < Math.max(least, NOTHING);
    }

    /** Every hard range that is not kept, by what misses it and which way. */
    public Map<String, Miss> misses() {
        Map<String, Miss> misses = new LinkedHashMap<>();
        pace(misses);
        for (int layer = 3; layer <= CampaignBands.lastLayer(); layer++) {
            paceBelow(layer, misses);
        }
        payoff(misses);
        steps().forEach(step -> deeper(step, misses));
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            stakes(layer, misses);
        }
        return misses;
    }

    /**
     * One step down (#2418): from a zone of layer 1 to the zone below it, layer 2's first zone last. All pays are
     * dollars a minute over a whole zone, after what its dangers cost.
     *
     * @param from   the zone above
     * @param to     the zone below
     * @param minute when the pilot takes the step
     * @param before what {@code from} pays the pod they have by then
     * @param after  what {@code to} pays it
     * @param bestBefore what {@code from} pays a Mole with the best main parts
     * @param bestAfter  what {@code to} pays that Mole
     */
    record Step(
            String from, String to, double minute, double before, double after, double bestBefore, double bestAfter) {}

    /** A zone of a layer's ground, counted from the top. */
    private record Place(Digging.Ground ground, int zone) {
        String name() {
            return ground.zones().get(zone).name();
        }

        double pays(RealPods.Fit pod) {
            return Digging.wholeZone(pod, ground, zone).dollarsAMinute();
        }
    }

    /** The steps from layer 1's top to layer 2. (A) A pilot gives each zone an equal share of the time until ready. */
    List<Step> steps() {
        Digging.Ground first = ground(1);
        List<Place> places = new ArrayList<>(IntStream.range(0, first.zones().size())
                .mapToObj(zone -> new Place(first, zone))
                .toList());
        places.add(new Place(ground(2), 0));
        double ready =
                solo.readyFor(2, 0).orElseGet(() -> solo.dives().getLast().endSeconds() / 60);
        RealPods.Fit best = Dives.bestPod(1);
        List<Double> bestPays = places.stream().map(place -> place.pays(best)).toList();
        List<Step> steps = new ArrayList<>();
        for (int to = 1; to < places.size(); to++) {
            Place above = places.get(to - 1);
            Place below = places.get(to);
            double minute = ready * to / first.zones().size();
            RealPods.Fit pod = podAt(minute);
            steps.add(new Step(
                    above.name(),
                    below.name(),
                    minute,
                    above.pays(pod),
                    below.pays(pod),
                    bestPays.get(to - 1),
                    bestPays.get(to)));
        }
        return steps;
    }

    /** The one player's pod on their first dive that starts {@code minute} minutes in or later. */
    private RealPods.Fit podAt(double minute) {
        ProgressionModel.Rig rig = solo.before().stream()
                .filter(crew -> crew.seconds() >= minute * 60)
                .findFirst()
                .orElseGet(() -> solo.before().getLast())
                .pods()
                .getFirst();
        return RealPods.fit(rig.chassis(), rig.tiers());
    }

    /** True when a step from a zone that pays {@code before} to one that pays {@code after} is too small to feel. */
    private static boolean isFlat(double before, double after) {
        return after - before < STEP_LEAST * Math.abs(before) || after <= before;
    }

    /** True when a step down is flat for the pod on its way, or pays a Mole with the best main parts no more. */
    public static boolean turnsRound(double before, double after, double bestBefore, double bestAfter) {
        return isFlat(before, after) || bestAfter <= bestBefore;
    }

    private static void deeper(Step step, Map<String, Miss> misses) {
        if (turnsRound(step.before(), step.after(), step.bestBefore(), step.bestAfter())) {
            misses.put(
                    "deeper " + step.to(),
                    new Miss(
                            Math.min(step.after() - step.before(), step.bestAfter() - step.bestBefore()),
                            true,
                            ("%s pays $%.0f a minute and %s above it $%.0f to the pod a pilot has after %.0f minutes, and"
                                                    + " $%.0f and $%.0f to a Mole with the best main parts: going deeper"
                                                    + " has to pay better, by %s at least for the pod on the way.")
                                            .formatted(
                                                    step.to(),
                                                    step.after(),
                                                    step.from(),
                                                    step.before(),
                                                    step.minute(),
                                                    step.bestAfter(),
                                                    step.bestBefore(),
                                                    Effect.percent(STEP_LEAST))
                                    + ADD_NOTHING));
        }
    }

    private void pace(Map<String, Miss> misses) {
        double never = Double.POSITIVE_INFINITY;
        double ready = solo.readyFor(2, 0).orElse(never);
        String pace = "one player is ready for layer 2 %s, and it should take %s to %s minutes of digging."
                .formatted(
                        ready == never ? "never" : "after %.0f minutes".formatted(ready),
                        Limits.value("ready_for_layer_2_least"),
                        Limits.value("ready_for_layer_2_most"));
        if (ready < Limits.value("ready_for_layer_2_least")) {
            misses.put(
                    "pace layer 2, too soon",
                    new Miss(
                            ready,
                            true,
                            pace + " Layer 1 pays too well, its parts are too cheap or layer 2 is too gentle."
                                    + ADD_NOTHING));
        } else if (ready > Limits.value("ready_for_layer_2_most")) {
            misses.put(
                    "pace layer 2, too late",
                    new Miss(
                            ready,
                            false,
                            pace + " Layer 1 pays too badly, its parts are too dear or layer 2 is too harsh."
                                    + ADD_NOTHING));
        }
    }

    /**
     * Minutes under which a layer is ready together with the one above it: nothing in it asks for anything (#2813). No
     * limit of the user's: how long a layer lasts is theirs, and that it lasts at all is what this holds.
     */
    private static final double TOGETHER = 10;

    private void paceBelow(int layer, Map<String, Miss> misses) {
        double above = solo.readyFor(layer - 1, 0).orElse(Double.POSITIVE_INFINITY);
        double ready = solo.readyFor(layer, 0).orElse(Double.POSITIVE_INFINITY);
        if (Double.isInfinite(above)) {
            return;
        }
        if (Double.isInfinite(ready)) {
            misses.put(
                    "pace layer " + layer + ", never",
                    new Miss(ready, false, "one player is never ready for layer %d.%s".formatted(layer, ADD_NOTHING)));
        } else if (ready - above < TOGETHER) {
            misses.put(
                    "pace layer " + layer + ", with the one above",
                    new Miss(
                            ready - above,
                            true,
                            "one player is ready for layer %d %.0f minutes after layer %d: it asks for nothing new.%s"
                                    .formatted(layer, ready - above, layer - 1, ADD_NOTHING)));
        }
    }

    private void payoff(Map<String, Miss> misses) {
        double least = Limits.value("payoff_least");
        payoffs.forEach((buy, payoff) -> {
            double most = payoff.effect().most();
            if (isMiss(most, least)) {
                misses.put(
                        "payoff " + buy.id(),
                        new Miss(
                                most,
                                true,
                                "%s %s in layer %d (%s): an upgrade changes one of these by %s at least."
                                                .formatted(
                                                        buy.id(),
                                                        most < NOTHING
                                                                ? "does nothing"
                                                                : "works, but too weakly to feel,",
                                                        payoff.layer(),
                                                        payoff.effect().words(),
                                                        Effect.percent(least))
                                        + ADD_NOTHING));
            }
        });
    }

    private void stakes(int layer, Map<String, Miss> misses) {
        for (Stakes.Loss loss : losses(layer)) {
            if (loss.range().isEmpty()) {
                continue;
            }
            double least = Limits.value(loss.range() + "_least");
            double most = Limits.value(loss.range() + "_most");
            boolean low = loss.least() < least;
            double figure = low ? loss.least() : loss.most();
            if (low || figure > most) {
                misses.put(
                        "stakes layer %d, %s, %s".formatted(layer, loss.what(), low ? "too cheap" : "too dear"),
                        new Miss(
                                figure,
                                low,
                                "%s costs %.1f minutes of digging in layer %d, and it should cost %s to %s."
                                                .formatted(loss.what(), figure, layer, least, most)
                                        + ADD_NOTHING));
            }
        }
        Chassis pod = CaveSurvey.podOf(layer);
        if (!whatIf.comesBackOnDebt(pod)) {
            misses.put(
                    "stakes layer %d, no way back on debt".formatted(layer),
                    new Miss(
                            0,
                            true,
                            "a %s lost in layer %d can be neither given up nor restored on debt: its crew has to earn the restore in another pod first."
                                            .formatted(pod.id(), layer)
                                    + ADD_NOTHING));
        }
    }

    /**
     * What is wrong: a miss that {@code balance/limits.txt} does not know or that has grown, and a known one that is
     * mended. Empty when all is as the file says.
     */
    public static List<String> problems(Map<String, Miss> misses, Map<String, Double> known) {
        List<String> problems = new ArrayList<>();
        misses.forEach((what, miss) -> {
            Double was = known.get(what);
            if (was == null) {
                problems.add(what + ": " + miss.why());
            } else if (!miss.within(was)) {
                problems.add("%s: a known miss that has grown from %s to %.3f. %s"
                        .formatted(what, was, miss.figure(), miss.why()));
            }
        });
        known.keySet().stream()
                .filter(what -> !misses.containsKey(what))
                .forEach(what -> problems.add(what + ": it holds now, so take its line out of balance/limits.txt"));
        return problems;
    }

    /**
     * Where what the model states and does not measure is not what {@code balance/limits.txt} lists: nothing holds such
     * a thing to {@code payoff_least}, so one more takes the user's word.
     */
    public static List<String> statedAndNotListed() {
        List<String> listed = Limits.stated();
        List<String> stated = Effect.allStated();
        List<String> problems = new ArrayList<>();
        stated.stream()
                .filter(what -> !listed.contains(what))
                .forEach(what ->
                        problems.add(what + " is stated and not measured, and balance/limits.txt has no 'stated " + what
                                + "' line: measure it, or ask the user"));
        listed.stream()
                .filter(what -> !stated.contains(what))
                .forEach(what -> problems.add("balance/limits.txt lists '" + what
                        + "' as stated, and the model does not: take the line out"));
        return problems;
    }

    /** As {@link #problems(Map, Map)}, with the misses that {@code balance/limits.txt} knows. */
    public List<String> problems() {
        return problems(misses(), Limits.misses());
    }
}
