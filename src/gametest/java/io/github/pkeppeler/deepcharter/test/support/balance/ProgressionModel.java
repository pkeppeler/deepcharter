package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.ToDoubleFunction;
import org.jspecify.annotations.Nullable;

/**
 * A charter's whole climb, dive by dive, from its first dive into layer 1 to the last thing that is worth money to a
 * built chassis (#2294, ADR 0222). Each pilot flies {@link Dive} after dive, sells to one account, and at each stop
 * buys the cheapest lasting thing their pod does not have yet, or the cheapest that mends what the pod is short of for
 * the next layer, once they can know it (#2488). The clock starts as the first pod reaches layer 1.
 *
 * <p>A pilot works a layer's zones from the top down and starts a new shaft at its floor. They go a layer deeper once
 * their pod is {@link Ready} for it and is the chassis the layer is built for, or once nothing is left to buy that
 * could make it so.
 */
public final class ProgressionModel {
    /** A climb longer than this means that something can never be bought. */
    private static final double MOST_SECONDS = 1_000 * 3600.0;

    private static final Buy.Part HOPPER = new Buy.Part(ComponentTrack.SPOIL_HOPPER, 1);

    /** What a pilot saves for. */
    public enum Shopper {
        /** Everything their pod can use, the cheapest first, but for what mends a pod short of something. */
        EVERYTHING,
        /** As {@link #EVERYTHING}, but for suits: it tells what those cost. */
        NO_SUITS,
        /**
         * Only a scanner and what takes them a layer deeper: the parts of {@link Buy#CORE}, the next chassis, and a
         * radiator in the layer above hot rock.
         */
        STRAIGHT_DOWN,
        /** As {@link #STRAIGHT_DOWN}, but what a dive brings home comes first. */
        HAUL_FIRST(ComponentTrack.CARGO_BAY, ComponentTrack.DRILL, ComponentTrack.ENGINE),
        /** As {@link #STRAIGHT_DOWN}, but how far the pod gets on its tank comes first. */
        REACH_FIRST(ComponentTrack.FUEL_TANK, ComponentTrack.ENGINE),
        /** As {@link #STRAIGHT_DOWN}, but what the pod can be hit with comes first. */
        SURVIVE_FIRST(
                ComponentTrack.HULL,
                ComponentTrack.RADIATOR,
                ComponentTrack.SPOIL_HOPPER,
                ComponentTrack.BRICK_RACK,
                ComponentTrack.BRICK_PRESS,
                ComponentTrack.LINER,
                ComponentTrack.SOUNDER,
                ComponentTrack.COOLANT,
                ComponentTrack.HEAT_SHIELD);

        private final Set<ComponentTrack> leads;

        Shopper(ComponentTrack... leads) {
            this.leads = Set.of(leads);
        }

        /** True for what this pilot buys before anything else. */
        boolean leads(Buy buy) {
            return buy instanceof Buy.Part part && leads.contains(part.track()) && !buy.isAheadOfTheLayers();
        }

        private boolean buysAll(Buy buy) {
            return this == EVERYTHING || (this == NO_SUITS && !(buy instanceof Buy.Suit));
        }

        /**
         * (A) The layer from which this pilot buys it. One who wants only what takes them deeper sees no use in a
         * radiator until the last layer before hot rock ({@link Buy#HOT_FROM}).
         */
        private int fromLayer(Buy buy) {
            return buysAll(buy) || !(buy instanceof Buy.Part part && part.track() == ComponentTrack.RADIATOR)
                    ? buy.fromLayer()
                    : Buy.HOT_FROM - 1;
        }

        private boolean wants(Buy buy) {
            return buysAll(buy) || (buy.takesDeeper() && !buy.isAheadOfTheLayers()) || leads(buy);
        }
    }

    /**
     * What is not as the game has it: the question a run of the model asks.
     *
     * @param layerOnePrices how many times their price layer 1's parts cost, all but the first scanner
     * @param wallGold       false for no Goldium and no Platinium on cave walls
     * @param towJob         false for no tow job, as before #2204
     * @param layers         the layers the charter plays, from the top
     * @param luck           what each ore off a wall is; null for the average
     * @param prices         what everything costs and pays
     * @param danger         false for rock that hurts no pod
     * @param debt           false when nothing lost comes back on debt
     * @param unsold         a track that nobody sells; null for none
     * @param ballast        what every pod weighs more than it does
     */
    public record WhatIf(
            double layerOnePrices,
            boolean wallGold,
            boolean towJob,
            int layers,
            @Nullable Luck luck,
            Prices prices,
            boolean danger,
            boolean debt,
            @Nullable ComponentTrack unsold,
            double ballast) {
        /** The game as it is. */
        public static final WhatIf AS_IT_IS =
                new WhatIf(1, true, true, CampaignBands.lastLayer(), null, Prices.AS_THEY_ARE, true, true, null, 0);

        /** Layer 1's parts, all but the first scanner, at {@code times} their price. */
        public WhatIf withLayerOnePricesTimes(double times) {
            return new WhatIf(times, wallGold, towJob, layers, luck, prices, danger, debt, unsold, ballast);
        }

        public WhatIf withoutWallGold() {
            return new WhatIf(layerOnePrices, false, towJob, layers, luck, prices, danger, debt, unsold, ballast);
        }

        public WhatIf withoutTowJob() {
            return new WhatIf(layerOnePrices, wallGold, false, layers, luck, prices, danger, debt, unsold, ballast);
        }

        public WhatIf withLayers(int most) {
            return new WhatIf(layerOnePrices, wallGold, towJob, most, luck, prices, danger, debt, unsold, ballast);
        }

        WhatIf withLuck(Luck drawn) {
            return new WhatIf(layerOnePrices, wallGold, towJob, layers, drawn, prices, danger, debt, unsold, ballast);
        }

        public WhatIf withPrices(Prices others) {
            return new WhatIf(layerOnePrices, wallGold, towJob, layers, luck, others, danger, debt, unsold, ballast);
        }

        public WhatIf withoutDanger() {
            return new WhatIf(layerOnePrices, wallGold, towJob, layers, luck, prices, false, debt, unsold, ballast);
        }

        public WhatIf withoutDebt() {
            return new WhatIf(layerOnePrices, wallGold, towJob, layers, luck, prices, danger, false, unsold, ballast);
        }

        WhatIf without(ComponentTrack track) {
            return new WhatIf(layerOnePrices, wallGold, towJob, layers, luck, prices, danger, debt, track, ballast);
        }

        /** Every pod with {@code mass} more on it than it has, on every dive. */
        public WhatIf withBallast(double mass) {
            return new WhatIf(layerOnePrices, wallGold, towJob, layers, luck, prices, danger, debt, unsold, mass);
        }

        /** True when a crew with no money gets a lost pod of {@code chassis} back at once. */
        boolean comesBackOnDebt(Chassis chassis) {
            return debt && HangarTuning.comesBackOnDebt(chassis);
        }

        double price(Buy buy) {
            boolean raised = buy instanceof Buy.Part part
                    && part.fromLayer() == 1
                    && part.tier() <= Chassis.MOLE.tierCap()
                    && !(part.track() == ComponentTrack.SCANNER && part.tier() == 1);
            double price = prices.of(buy.entry()) + Buy.usedUpFor(buy, prices);
            return raised ? Math.round(price * layerOnePrices) : price;
        }
    }

    private final Pilot pilot;
    private final Shopper shopper;
    private final WhatIf whatIf;
    private final List<Digging.Ground> layers = new ArrayList<>();

    private ProgressionModel(Pilot pilot, Shopper shopper, WhatIf whatIf) {
        this.pilot = pilot;
        this.shopper = shopper;
        this.whatIf = whatIf;
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            layers.add(ground(pilot, layer, whatIf));
        }
    }

    /** The key of {@link #GROUNDS}: to read a layer's files again for every climb takes longer than the climbs. */
    private record Asked(Pilot pilot, int layer, boolean wallGold, boolean danger, Prices prices, double ballast) {}

    private static final Map<Asked, Digging.Ground> GROUNDS = new HashMap<>();

    /** {@code layer} as {@code whatIf} has it. */
    static Digging.Ground ground(Pilot pilot, int layer, WhatIf whatIf) {
        return GROUNDS.computeIfAbsent(
                new Asked(pilot, layer, whatIf.wallGold(), whatIf.danger(), whatIf.prices(), whatIf.ballast()),
                asked -> readGround(pilot, layer, whatIf));
    }

    private static Digging.Ground readGround(Pilot pilot, int layer, WhatIf whatIf) {
        List<String> survey = BalanceFiles.read(BalanceFiles.CAVE_ORE);
        List<ZoneOre> zones = EarlyRunModel.zoneNames(layer).stream()
                .map(name -> ZoneOre.load(name, survey, whatIf.prices()))
                .map(zone -> whatIf.wallGold() ? zone : zone.withoutWallGold())
                .map(zone -> whatIf.danger() ? zone : zone.withoutDanger())
                .toList();
        return new Digging.Ground(pilot, layer, zones, whatIf.prices(), whatIf.ballast());
    }

    /**
     * What a charter did.
     *
     * @param bought seconds at which each thing was bought, by its id: one for each pilot, in the order they got it
     * @param dives  every dive, in the order they ended
     * @param ready  seconds at which each pilot's pod was {@link Ready} for a layer, by the layer, in the order they
     *               were; a layer that nobody was ready for is not in it
     * @param wentTo seconds at which the first pilot started on each layer, by the layer
     * @param buys   what the first pilot bought, with their pod as it was before
     * @param left   dollars on the account at the end
     * @param spent  dollars that went on what was bought
     * @param upgraded seconds at which nothing was left to buy but the extras; 0 when the pilot wants none
     * @param before the crew as it was before each dive, in the order they left
     * @param end    the crew once nobody wants anything more
     */
    public record Climb(
            Map<String, List<Double>> bought,
            List<Logged> dives,
            Map<Integer, List<Double>> ready,
            Map<Integer, Double> wentTo,
            List<Bought> buys,
            double left,
            double spent,
            double upgraded,
            List<Crew> before,
            Crew end) {
        /** The minutes at which the first pilot has it, empty when no built chassis takes it. */
        public Optional<Double> first(String id) {
            return Optional.ofNullable(bought.get(id)).map(times -> times.getFirst() / 60);
        }

        /**
         * The dollars that could have gone on the first pilot's pod by {@code seconds}: what every pod had earned, less
         * what the others had bought. A dive that is under way counts for the share of it that is done, so this grows
         * and does not step as purchases do.
         */
        public double earnedForTheFirstPod(double seconds) {
            double dollars = 0;
            Map<Integer, Double> began = new HashMap<>();
            for (Logged dive : dives) {
                double from = began.getOrDefault(dive.pilot(), 0.0);
                began.put(dive.pilot(), dive.endSeconds());
                dollars += dive.earned() * Math.clamp((seconds - from) / (dive.endSeconds() - from), 0, 1);
                if (dive.pilot() != 0 && dive.endSeconds() <= seconds) {
                    dollars -= dive.spent();
                }
            }
            return dollars;
        }

        /** The dives of {@code pilot} in layer 1, where they fit out the Mole. */
        public List<Logged> moleDives(int pilot) {
            return dives.stream()
                    .filter(dive -> dive.pilot() == pilot && dive.layer() == 1)
                    .toList();
        }

        /** The minutes at which the main parts of {@code count} pods are the best a Mole takes. */
        public double moleFinished(int count) {
            return Buy.CORE.stream()
                            .map(track -> new Buy.Part(track, Math.min(track.maxTier(), Chassis.MOLE.tierCap())).id())
                            .mapToDouble(id ->
                                    Objects.requireNonNull(bought.get(id), id).get(count))
                            .max()
                            .orElseThrow()
                    / 60;
        }

        /** The minutes at which {@code count} pods, and one, were ready for {@code layer}; empty if never so many. */
        public Optional<Double> readyFor(int layer, int count) {
            List<Double> times = ready.getOrDefault(layer, List.of());
            return times.size() > count ? Optional.of(times.get(count) / 60) : Optional.empty();
        }

        /** The most dives in a row after which the first pilot bought nothing, in layer 1. */
        public int longestWait() {
            int longest = 0;
            int wait = 0;
            for (Logged dive : moleDives(0)) {
                wait = dive.bought().isEmpty() ? wait + 1 : 0;
                longest = Math.max(longest, wait);
            }
            return longest;
        }

        /** The minutes at which every pilot has it. */
        public Optional<Double> all(String id) {
            return Optional.ofNullable(bought.get(id)).map(times -> times.getLast() / 60);
        }
    }

    /** One purchase, and the pod and layer it was made for. */
    record Bought(Buy buy, RealPods.Fit before, int layer) {}

    /**
     * One dive of the log: when it ended, whose it was, in which layer, what was bought after it, and the dollars that
     * came in with it and went out on that.
     */
    public record Logged(
            double endSeconds, int pilot, int layer, Dive dive, List<String> bought, double earned, double spent) {}

    /**
     * What a whole crew owns at one moment (#2345).
     *
     * @param pilot   whose moment it is: they are about to dive into {@code layer}
     * @param seconds that pilot's clock
     * @param account dollars on the account
     * @param pods    each pilot's pod, by pilot
     */
    public record Crew(int pilot, int layer, double seconds, double account, List<Rig> pods) {}

    /** One pilot's pod, and everything they bought by {@link Buy#id}. */
    public record Rig(Chassis chassis, Map<ComponentTrack, Integer> tiers, Set<String> owned) {}

    /** One pilot and their pod. */
    private static final class Pod {
        private final int number;
        private Chassis chassis = Chassis.MOLE;
        private final Map<ComponentTrack, Integer> tiers = new EnumMap<>(ComponentTrack.class);
        private final Set<String> owned = new HashSet<>();
        private double clock;
        private Digging digging;
        /** The deepest layer the pod has been ready for. */
        private int readyFor = 1;
        /** Set when the pilot has to work every zone of their layer before they stop. */
        private boolean tours;

        private Pod(int number, Digging digging) {
            this.number = number;
            this.digging = digging;
        }

        private int layer() {
            return digging.layer();
        }

        private Rig rig() {
            return new Rig(chassis, Map.copyOf(tiers), Set.copyOf(owned));
        }

        private RealPods.Fit fit() {
            return RealPods.fit(chassis, tiers);
        }

        private int tier(ComponentTrack track) {
            return tiers.getOrDefault(track, 0);
        }
    }

    /**
     * The climb of a charter of {@code crew} pilots, a pod each. (A) A crew fits out one pod first: the others buy only
     * what the first pilot has already, but for a pod that is short of the next layer ({@link
     * Assumption#READY_SHARES}).
     */
    public static Climb climb(int crew, Pilot pilot, Shopper shopper) {
        return climb(crew, pilot, shopper, WhatIf.AS_IT_IS);
    }

    /** As {@link #climb(int, Pilot, Shopper)}, in a game that is not quite ours. */
    public static Climb climb(int crew, Pilot pilot, Shopper shopper, WhatIf whatIf) {
        return new ProgressionModel(pilot, shopper, whatIf).run(crew);
    }

    /**
     * A short stretch of a climb, for {@link Probe}: one pilot in {@code layer}, in its pod with the main parts of the
     * layer above, saves for {@code goal} and nothing else. With no goal they work the layer once from top to bottom.
     */
    static Climb stretch(int layer, Optional<Buy> goal, Prices prices) {
        ProgressionModel model = new ProgressionModel(
                Pilot.TYPICAL,
                Shopper.EVERYTHING,
                (layer == 1 ? WhatIf.AS_IT_IS : WhatIf.AS_IT_IS.withoutTowJob())
                        .withLayers(layer)
                        .withPrices(prices));
        Pod pod = new Pod(0, new Digging(model.layers.get(layer - 1), PodLining.rackSize(0)));
        pod.chassis = goal.filter(Buy::isAheadOfTheLayers).isPresent() ? Buy.bestThere() : CaveSurvey.podOf(layer);
        int cap = layer == 1 ? 0 : CaveSurvey.podOf(layer - 1).tierCap();
        Buy.CORE.forEach(track -> pod.tiers.put(track, Math.min(track.maxTier(), cap)));
        goal.ifPresent(buy -> fitWhatComesBefore(pod, buy));
        pod.tours = goal.isEmpty();
        return model.run(List.of(pod), goal.stream().toList());
    }

    /** Puts on {@code pod} what has to be there before {@code goal} is bought and is of use. */
    private static void fitWhatComesBefore(Pod pod, Buy goal) {
        switch (goal) {
            case Buy.Part part -> {
                pod.tiers.put(part.track(), part.tier() - 1);
                if (part.waitsForItsEngine(Pilot.TYPICAL, pod.tiers)) {
                    pod.tiers.put(ComponentTrack.ENGINE, part.tier());
                }
                // What it is of no use without is on the pod already.
                if (Buy.USE_BRICK.contains(part.track())) {
                    pod.tiers.put(ComponentTrack.SPOIL_HOPPER, 1);
                } else if (Buy.KEEP_BRICK.contains(part.track())) {
                    pod.tiers.put(ComponentTrack.SPOIL_HOPPER, 1);
                    pod.tiers.put(ComponentTrack.LINER, 1);
                } else if (part.track() == ComponentTrack.SPOIL_HOPPER) {
                    pod.tiers.put(ComponentTrack.LINER, 1);
                }
                for (Optional<ComponentTrack> needed = part.track().needs();
                        needed.isPresent();
                        needed = needed.get().needs()) {
                    pod.tiers.put(needed.get(), 1);
                }
            }
            case Buy.Suit suit -> {
                if (suit.tier() > 1) {
                    pod.owned.add(new Buy.Suit(suit.track(), suit.tier() - 1).id());
                }
            }
            case Buy.Tool tool -> {}
            case Buy.Restore restore -> {}
        }
    }

    private Climb run(int crew) {
        List<Pod> pods = new ArrayList<>();
        for (int number = 0; number < crew; number++) {
            pods.add(new Pod(number, new Digging(layers.getFirst(), PodLining.rackSize(0))));
        }
        return run(
                pods,
                Buy.all().stream()
                        .filter(shopper::wants)
                        .filter(buy -> !(buy instanceof Buy.Part part && part.track() == whatIf.unsold()))
                        .toList());
    }

    private Climb run(List<Pod> pods, List<Buy> all) {
        List<Buy> extras = all.stream().filter(Buy::isExtra).toList();
        List<Buy> wares = new ArrayList<>(all);
        // Without a pod part to save for first, an extra is the goal itself.
        boolean waiting = wares.size() > extras.size() && wares.removeAll(extras);
        Pod lead = pods.getFirst();
        Map<String, List<Double>> bought = new LinkedHashMap<>();
        List<Logged> log = new ArrayList<>();
        Map<Integer, List<Double>> ready = new TreeMap<>();
        Map<Integer, Double> wentTo = new TreeMap<>();
        List<Bought> buys = new ArrayList<>();
        List<Crew> crews = new ArrayList<>();
        Set<Transmission> heard = new HashSet<>();
        double account = 0;
        double spent = 0;
        double upgraded = 0;
        while (true) {
            Pod pod = nextToFly(pods, wares);
            if (pod == null && waiting) {
                upgraded = log.getLast().endSeconds();
                double from = upgraded;
                pods.forEach(each -> each.clock = from);
                wares.addAll(extras);
                waiting = false;
                continue;
            }
            if (pod == null) {
                return new Climb(
                        bought, log, ready, wentTo, buys, account, spent, upgraded, crews, crew(lead, account, pods));
            }
            if (pod.clock > MOST_SECONDS) {
                throw new IllegalStateException("after " + pod.clock / 3600 + " hours a pilot still wants "
                        + next(pod, lead, wares).map(Buy::id).orElse("to go deeper"));
            }
            if (deeper(pod, wares)) {
                // On the way down they pass the zones they have not worked, and hear what is said there.
                for (int zone = 0; zone < layers.get(pod.layer() - 1).zones().size(); zone++) {
                    account += bonuses(pod.layer(), zone, heard);
                }
                pod.digging = new Digging(layers.get(pod.layer()), pod.digging.racked());
                if (pod == lead) {
                    wentTo.put(pod.layer(), pod.clock);
                }
            }
            // (A) The tow job (#2204) is the first pilot's trip after their second dive, and takes a trip of its own.
            if (whatIf.towJob()
                    && pod == lead
                    && log.stream().filter(dive -> dive.pilot() == lead.number).count() == 2) {
                pod.clock += pilot.get(Assumption.TOW_SECONDS);
                account += whatIf.prices().of(Entries.of("tow_job"));
            }
            int layer = pod.layer();
            crews.add(crew(pod, account, pods));
            double before = account;
            account += bonuses(layer, pod.digging.zone(), heard);
            Dive dive = pod.digging.dive(pod.fit(), whatIf.luck());
            // The clock starts as the first dive reaches the layer: the way there is the opening's.
            pod.clock +=
                    log.size() < pods.size() ? dive.seconds() - Dive.downSeconds(Dive.rowsAbove(1)) : dive.seconds();
            account += dive.net();
            double earned = account - before;
            double spentBefore = spent;
            List<String> basket = new ArrayList<>();
            boolean home = Dive.outpost(layer) == 0;
            for (Optional<Buy> want = buysNow(pod, pods, wares, account);
                    want.isPresent();
                    want = buysNow(pod, pods, wares, account)) {
                if (!home) {
                    pod.clock += tripHome(pod);
                    home = true;
                }
                Buy buy = want.get();
                if (pod == lead) {
                    buys.add(new Bought(buy, pod.fit(), layer));
                }
                account -= whatIf.price(buy);
                spent += whatIf.price(buy);
                account += take(pod, buy, heard);
                bought.computeIfAbsent(buy.id(), id -> new ArrayList<>()).add(pod.clock);
                basket.add(buy.id());
            }
            log.add(new Logged(pod.clock, pod.number, layer, dive, List.copyOf(basket), earned, spent - spentBefore));
            while (isReady(pod, pod.readyFor + 1)) {
                pod.readyFor++;
                ready.computeIfAbsent(pod.readyFor, deeper -> new ArrayList<>()).add(pod.clock);
            }
        }
    }

    private static Crew crew(Pod pod, double account, List<Pod> pods) {
        return new Crew(
                pod.number,
                pod.layer(),
                pod.clock,
                account,
                pods.stream().map(Pod::rig).toList());
    }

    /** Of the pilots with something left to do, the one whose clock is furthest back; null when none has. */
    private @Nullable Pod nextToFly(List<Pod> pods, List<Buy> wares) {
        Pod lead = pods.getFirst();
        return pods.stream()
                .filter(each -> (each.tours && !each.digging.toured())
                        || next(each, lead, wares).isPresent()
                        || deeper(each, wares)
                        || (each != lead && next(lead, lead, wares).isPresent()))
                .min(Comparator.comparingDouble((Pod each) -> each.clock).thenComparingInt(each -> each.number))
                .orElse(null);
    }

    private boolean isReady(Pod pod, int layer) {
        return layer <= whatIf.layers()
                && Ready.chassisFits(pod.chassis, layer)
                && Ready.forLayer(pod.fit(), layers.get(layer - 1)).is(pilot);
    }

    /** From the outpost to the colony's terminals and back, with the stop there. */
    private double tripHome(Pod pod) {
        double rows = Dive.rowsAbove(1);
        for (int above = 1; above <= Dive.outpost(pod.layer()); above++) {
            rows += CampaignBands.layer(above).height();
        }
        return Dive.upSeconds(pod.fit().stats(), rows, 0) + pilot.get(Assumption.TOWN_SECONDS) + Dive.downSeconds(rows);
    }

    /** True when the pilot goes down a layer before the next dive. */
    private boolean deeper(Pod pod, List<Buy> wares) {
        return pod.layer() < whatIf.layers()
                && Ready.chassisFits(pod.chassis, pod.layer() + 1)
                && (pod.readyFor > pod.layer() || wares.stream().noneMatch(buy -> wants(pod, buy)));
    }

    /**
     * What the pilot buys next, and saves for until they can: the cheapest of what their kind buys first while there is
     * any, else of what mends a pod that is short of something for the next layer ({@link #mending}), else of all that
     * their pod can use. At the same price it is a restore, else the first of {@link Buy#all}.
     */
    private Optional<Buy> next(Pod pod, Pod lead, List<Buy> wares) {
        List<Buy> wanted = wares.stream()
                .filter(buy -> wants(pod, buy) && (pod == lead || lead.owned.contains(buy.id())))
                .toList();
        List<Buy> first = wanted.stream().filter(shopper::leads).toList();
        if (!first.isEmpty()) {
            return first.stream().min(cheapest(whatIf::price));
        }
        return mending(pod, wanted).stream()
                .min(cheapest(buy -> whatIf.price(buy) + hopperFor(pod, buy)))
                .or(() -> wanted.stream().min(cheapest(whatIf::price)));
    }

    /**
     * What the pilot buys at this stop with {@code account} dollars there; empty when they save on or want nothing. A
     * pod that is ready for the next layer, or in the last one, gets more only while the account also holds what each
     * crewmate is short of. A pod that is short of something the first pilot has not got yet buys it with what the
     * first pilot leaves, or with all there is when the first pilot is a layer further down.
     */
    private Optional<Buy> buysNow(Pod pod, List<Pod> pods, List<Buy> wares, double account) {
        Pod lead = pods.getFirst();
        Optional<Buy> next = next(pod, lead, wares);
        boolean shares = pilot.get(Assumption.READY_SHARES) > 0;
        if (next.isPresent() || pod == lead || !shares) {
            boolean served = shares && (pod.readyFor > pod.layer() || pod.layer() == whatIf.layers());
            // A pod on its way further down waits for the crewmates it has left a layer behind (#2813): they are short
            // of what the crew needs first.
            double kept = shares
                    ? pods.stream()
                            .filter(mate -> served || mate.layer() < pod.layer())
                            .flatMap(mate -> shortOf(mate, wares).map(buy -> paid(mate, buy)).stream())
                            .mapToDouble(dollars -> dollars)
                            .sum()
                    : 0;
            return next.filter(buy -> paid(pod, buy) + kept <= account);
        }
        double leads = lead.layer() > pod.layer()
                ? 0
                : next(lead, lead, wares).map(buy -> paid(lead, buy)).orElse(0.0);
        return shortOf(pod, wares).filter(buy -> paid(pod, buy) + leads <= account);
    }

    /** The cheapest of what {@code pod} is short of for the next layer, whether the first pilot has it or not. */
    private Optional<Buy> shortOf(Pod pod, List<Buy> wares) {
        return mending(pod, wares.stream().filter(buy -> wants(pod, buy)).toList()).stream()
                .min(cheapest(buy -> paid(pod, buy)));
    }

    /** What {@code buy} takes off the account, with the hopper it is of no use without. */
    private double paid(Pod pod, Buy buy) {
        return whatIf.price(buy) + hopperFor(pod, buy);
    }

    /** (A) Of two at one price the next chassis, which takes them deeper, before any part. */
    private static Comparator<Buy> cheapest(ToDoubleFunction<Buy> price) {
        return Comparator.comparingDouble(price).thenComparing(buy -> !(buy instanceof Buy.Restore));
    }

    /**
     * What of {@code wanted} brings a figure that is short for the next layer to what is asked, or a good step closer
     * ({@link Ready#mends}). Empty when the pod is ready, when no part does, while the pod is not the next layer's
     * chassis, and in a layer where the pilot cannot know yet ({@link Assumption#MENDS_FROM_LAYER}).
     */
    private List<Buy> mending(Pod pod, List<Buy> wanted) {
        int next = pod.layer() + 1;
        if (!pilot.mendsIn(pod.layer()) || next > whatIf.layers() || !Ready.chassisFits(pod.chassis, next)) {
            return List.of();
        }
        Digging.Ground ground = layers.get(next - 1);
        Ready now = Ready.forLayer(pod.fit(), ground);
        if (now.is(pilot)) {
            return List.of();
        }
        // A liner or a shield was bought and is of no use yet.
        if (wanted.contains(HOPPER)) {
            return List.of(HOPPER);
        }
        return wanted.stream()
                .filter(buy ->
                        Ready.forLayer(Questions.after(pod.fit(), buy), ground).mends(now, pilot))
                .toList();
    }

    /** What the hopper costs that {@code buy} is of no use without: a pilot buys the two at one stop. */
    private double hopperFor(Pod pod, Buy buy) {
        return buy instanceof Buy.Part part
                        && Buy.USE_BRICK.contains(part.track())
                        && pod.tier(ComponentTrack.SPOIL_HOPPER) == 0
                ? whatIf.price(HOPPER)
                : 0;
    }

    private boolean wants(Pod pod, Buy buy) {
        if (buy instanceof Buy.Part part
                && Buy.KEEP_BRICK.contains(part.track())
                && !(pod.tier(ComponentTrack.SPOIL_HOPPER) > 0
                        && Buy.USE_BRICK.stream().anyMatch(use -> pod.tier(use) > 0))) {
            // More room for bricks that nothing makes or nothing burns, or a press for them.
            return false;
        }
        if (buy.equals(HOPPER) && Buy.USE_BRICK.stream().allMatch(part -> pod.tier(part) == 0)) {
            return false;
        }
        if (buy instanceof Buy.Part part
                && Buy.USE_BRICK.contains(part.track())
                && whatIf.unsold() == ComponentTrack.SPOIL_HOPPER) {
            return false;
        }
        if (pod.owned.contains(buy.id()) || (shopper.fromLayer(buy) > pod.layer() && !shopper.leads(buy))) {
            return false;
        }
        if (buy.waitsForItsEngine(pilot, pod.tiers)) {
            return false;
        }
        return switch (buy) {
            case Buy.Part part ->
                part.tier() == pod.tier(part.track()) + 1
                        && part.track().needs().map(pod::tier).orElse(1) > 0
                        && part.tier() <= pod.chassis.tierCap()
                        && pod.chassis.takes(part.track());
            case Buy.Suit suit ->
                suit.tier() == 1 || pod.owned.contains(new Buy.Suit(suit.track(), suit.tier() - 1).id());
            case Buy.Tool tool -> true;
            case Buy.Restore restore -> restore.chassis().tierCap() == pod.chassis.tierCap() + 1;
        };
    }

    /** Gives the pilot what they bought, and returns the bonus it fires. */
    private double take(Pod pod, Buy buy, Set<Transmission> heard) {
        pod.owned.add(buy.id());
        switch (buy) {
            case Buy.Part part -> pod.tiers.put(part.track(), part.tier());
            // Used on foot, both of them: they change nothing about a dive.
            case Buy.Suit suit -> {}
            case Buy.Tool tool -> {}
            case Buy.Restore restore -> {
                pod.chassis = restore.chassis();
                return HangarTuning.DEFAULT
                        .restoreCost(restore.chassis())
                        .transmission()
                        .map(TransmissionCatalog::require)
                        .filter(heard::add)
                        .map(this::paidBy)
                        .orElse(0.0);
            }
        }
        return 0;
    }

    /** What each thing a pilot saves for costs in {@code whatIf}, by its id. */
    public static ToDoubleFunction<String> pricesOf(WhatIf whatIf) {
        Map<String, Double> dollars = new HashMap<>();
        Buy.all().forEach(buy -> dollars.put(buy.id(), whatIf.price(buy)));
        return id -> Objects.requireNonNull(dollars.get(id), id);
    }

    private double paidBy(Transmission message) {
        return message.bonus()
                .map(bonus -> whatIf.prices().of(Entries.of("bonus/" + bonus.getSerializedName())))
                .orElse(0.0);
    }

    /** What the messages first heard in this zone, or on the way into its layer, pay the charter. */
    private double bonuses(int layer, int zone, Set<Transmission> heard) {
        List<Transmission> here = new ArrayList<>(TransmissionCatalog.forZone(layer, zone, false));
        here.addAll(TransmissionCatalog.forZone(layer, zone, true));
        here.addAll(TransmissionCatalog.forBreach(layer));
        double paid = 0;
        for (Transmission message : here) {
            if (heard.add(message)) {
                paid += paidBy(message);
            }
        }
        return paid;
    }
}
