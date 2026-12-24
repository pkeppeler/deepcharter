package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * A charter's whole climb, dive by dive, from its first dive into layer 1 to the last thing that is worth money to a
 * built chassis (#2294, ADR 0222). Each pilot flies {@link Dive} after dive, sells to one account, and at each stop
 * buys the cheapest lasting thing their pod does not have yet. The clock starts as the first pod reaches layer 1.
 *
 * <p>A pilot works a layer's zones from the top down and starts a new shaft at its floor. They go a layer deeper once
 * the parts of {@link Buy#CORE} are the best their chassis takes and the chassis is the one the layer is built for.
 */
public final class ProgressionModel {
    /** A climb longer than this means that something can never be bought. */
    private static final double MOST_SECONDS = 1_000 * 3600.0;

    /** What a pilot saves for. */
    public enum Shopper {
        /** Everything their pod can use, the cheapest first. */
        EVERYTHING,
        /** Only a scanner and what takes them a layer deeper: the parts of {@link Buy#CORE} and the next chassis. */
        STRAIGHT_DOWN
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
     */
    public record WhatIf(
            double layerOnePrices,
            boolean wallGold,
            boolean towJob,
            int layers,
            @Nullable Luck luck,
            Prices prices) {
        /** The game as it is. */
        public static final WhatIf AS_IT_IS =
                new WhatIf(1, true, true, CampaignBands.lastLayer(), null, Prices.AS_THEY_ARE);

        /** The game with layer 1's parts, all but the first scanner, at {@code times} their price. */
        public static WhatIf layerOnePricesTimes(double times) {
            return new WhatIf(times, true, true, CampaignBands.lastLayer(), null, Prices.AS_THEY_ARE);
        }

        double price(Buy buy) {
            boolean raised = buy instanceof Buy.Part part
                    && part.fromLayer() == 1
                    && part.tier() <= Chassis.MOLE.tierCap()
                    && !(part.track() == ComponentTrack.SCANNER && part.tier() == 1);
            double price = prices.of(buy.entry());
            return raised ? Math.round(price * layerOnePrices) : price;
        }
    }

    private final Pilot pilot;
    private final Shopper shopper;
    private final WhatIf whatIf;
    private final List<List<ZoneOre>> layers = new ArrayList<>();

    private ProgressionModel(Pilot pilot, Shopper shopper, WhatIf whatIf) {
        this.pilot = pilot;
        this.shopper = shopper;
        this.whatIf = whatIf;
        List<String> survey = BalanceFiles.read(BalanceFiles.CAVE_ORE);
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            layers.add(EarlyRunModel.zoneNames(layer).stream()
                    .map(name -> ZoneOre.load(name, survey, whatIf.prices()))
                    .map(zone -> whatIf.wallGold() ? zone : zone.withoutWallGold())
                    .toList());
        }
    }

    /**
     * What a charter did.
     *
     * @param bought seconds at which each thing was bought, by its id: one for each pilot, in the order they got it
     * @param dives  every dive, in the order they ended
     * @param left   dollars on the account at the end
     * @param spent  dollars that went on what was bought
     * @param before the crew as it was before each dive, in the same order
     * @param end    the crew once nobody wants anything more
     */
    public record Climb(
            Map<String, List<Double>> bought,
            List<Logged> dives,
            double left,
            double spent,
            List<Crew> before,
            Crew end) {
        /** The minutes at which the first pilot has it, empty when no built chassis takes it. */
        public Optional<Double> first(String id) {
            return Optional.ofNullable(bought.get(id)).map(times -> times.getFirst() / 60);
        }

        /** The dives of {@code pilot} in layer 1, where they fit out the Mole. */
        public List<Logged> moleDives(int pilot) {
            return dives.stream()
                    .filter(dive -> dive.pilot() == pilot && dive.layer() == 1)
                    .toList();
        }

        /** The minutes at which {@code pilot} buys the last part they want in layer 1. */
        public double moleFinished(int pilot) {
            return moleDives(pilot).stream()
                            .filter(dive -> !dive.bought().isEmpty())
                            .mapToDouble(Logged::endSeconds)
                            .max()
                            .orElseThrow()
                    / 60;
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

    /** One dive of the log: when it ended, whose it was, in which layer, and what was bought after it. */
    public record Logged(double endSeconds, int pilot, int layer, Dive dive, List<String> bought) {}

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
        private int layer = 1;
        private int zone;
        private double rowsInZone;
        private double walls;
        /** Set once the pilot has worked every zone of their layer, or from the start when nobody asks. */
        private boolean toured;

        private Pod(int number) {
            this.number = number;
        }

        private int tier(ComponentTrack track) {
            return tiers.getOrDefault(track, 0);
        }

        private Rig rig() {
            return new Rig(chassis, Map.copyOf(tiers), Set.copyOf(owned));
        }

        private boolean ready() {
            return Buy.CORE.stream().allMatch(track -> tier(track) >= Math.min(track.maxTier(), chassis.tierCap()));
        }
    }

    /**
     * The climb of a charter of {@code crew} pilots, a pod each. (A) A crew fits out one pod first: the others buy only
     * what the first pilot has already.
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
        Pod pod = new Pod(0);
        pod.layer = layer;
        pod.chassis = CaveSurvey.podOf(layer);
        int cap = layer == 1 ? 0 : CaveSurvey.podOf(layer - 1).tierCap();
        Buy.CORE.forEach(track -> pod.tiers.put(track, Math.min(track.maxTier(), cap)));
        goal.ifPresent(buy -> {
            switch (buy) {
                case Buy.Part part -> pod.tiers.put(part.track(), part.tier() - 1);
                case Buy.Suit suit -> {
                    if (suit.tier() > 1) {
                        pod.owned.add(new Buy.Suit(suit.track(), suit.tier() - 1).id());
                    }
                }
                case Buy.Restore restore -> {}
            }
        });
        pod.toured = goal.isPresent();
        WhatIf here = new WhatIf(1, true, layer == 1, layer, null, prices);
        return new ProgressionModel(Pilot.TYPICAL, Shopper.EVERYTHING, here)
                .run(List.of(pod), goal.stream().toList());
    }

    private Climb run(int crew) {
        List<Pod> pods = new ArrayList<>();
        for (int number = 0; number < crew; number++) {
            Pod pod = new Pod(number);
            pod.toured = true;
            pods.add(pod);
        }
        return run(
                pods,
                Buy.all().stream()
                        .filter(buy -> shopper == Shopper.EVERYTHING || buy.takesDeeper())
                        .toList());
    }

    private Climb run(List<Pod> pods, List<Buy> wares) {
        Pod lead = pods.getFirst();
        Map<String, List<Double>> bought = new LinkedHashMap<>();
        List<Logged> log = new ArrayList<>();
        List<Crew> before = new ArrayList<>();
        Set<Transmission> heard = new HashSet<>();
        double account = 0;
        double spent = 0;
        while (true) {
            Pod pod = pods.stream()
                    .filter(each -> !each.toured
                            || next(each, lead, wares).isPresent()
                            || deeper(each)
                            || (each != lead && next(lead, lead, wares).isPresent()))
                    .min(Comparator.comparingDouble((Pod each) -> each.clock).thenComparingInt(each -> each.number))
                    .orElse(null);
            if (pod == null) {
                return new Climb(bought, log, account, spent, before, crew(lead, account, pods));
            }
            if (pod.clock > MOST_SECONDS) {
                throw new IllegalStateException("after " + pod.clock / 3600 + " hours a pilot still wants "
                        + next(pod, lead, wares).map(Buy::id).orElse("to go deeper"));
            }
            if (deeper(pod)) {
                // On the way down they pass the zones they have not worked, and hear what is said there.
                for (int zone = 0; zone < layers.get(pod.layer - 1).size(); zone++) {
                    account += bonuses(pod.layer, zone, heard);
                }
                pod.layer++;
                pod.zone = 0;
                pod.rowsInZone = 0;
                pod.walls = 0;
            }
            // (A) The tow job (#2204) is the first pilot's trip after their second dive, and takes a trip of its own.
            if (whatIf.towJob()
                    && pod == lead
                    && log.stream().filter(dive -> dive.pilot() == lead.number).count() == 2) {
                pod.clock += pilot.get(Assumption.TOW_SECONDS);
                account += whatIf.prices().of(Entries.of("tow_job"));
            }
            int layer = pod.layer;
            before.add(crew(pod, account, pods));
            ZoneOre zone = layers.get(layer - 1).get(pod.zone);
            account += bonuses(layer, pod.zone, heard);
            Dive dive = dive(pod, zone);
            // The clock starts as the first dive reaches the layer: the way there is the opening's.
            pod.clock +=
                    log.size() < pods.size() ? dive.seconds() - Dive.downSeconds(Dive.rowsAbove(1)) : dive.seconds();
            account += dive.net();
            List<String> basket = new ArrayList<>();
            boolean home = Dive.outpost(layer) == 0;
            for (Optional<Buy> want = next(pod, lead, wares);
                    want.isPresent() && whatIf.price(want.get()) <= account;
                    want = next(pod, lead, wares)) {
                if (!home) {
                    pod.clock += tripHome(pod);
                    home = true;
                }
                Buy buy = want.get();
                account -= whatIf.price(buy);
                spent += whatIf.price(buy);
                account += take(pod, buy, heard);
                bought.computeIfAbsent(buy.id(), id -> new ArrayList<>()).add(pod.clock);
                basket.add(buy.id());
            }
            log.add(new Logged(pod.clock, pod.number, layer, dive, List.copyOf(basket)));
        }
    }

    private static Crew crew(Pod pod, double account, List<Pod> pods) {
        return new Crew(
                pod.number,
                pod.layer,
                pod.clock,
                account,
                pods.stream().map(Pod::rig).toList());
    }

    private Dive dive(Pod pod, ZoneOre zone) {
        List<ZoneOre> zones = layers.get(pod.layer - 1);
        double zoneRows = CampaignBands.layer(pod.layer).height() / (double) zones.size();
        Dive dive = Dive.run(
                pilot,
                pod.chassis,
                RealPods.stats(pod.chassis, pod.tiers),
                pod.layer,
                zone,
                pod.zone * zoneRows + pod.rowsInZone,
                zoneRows - pod.rowsInZone,
                pod.walls,
                whatIf.luck(),
                whatIf.prices());
        pod.rowsInZone += dive.rows();
        pod.walls = dive.wallsLeft();
        if (pod.rowsInZone >= zoneRows && pod.walls < 1) {
            pod.zone = (pod.zone + 1) % zones.size();
            pod.toured |= pod.zone == 0;
            pod.rowsInZone = 0;
            pod.walls = 0;
        }
        return dive;
    }

    /** From the outpost to the colony's terminals and back, with the stop there. */
    private double tripHome(Pod pod) {
        double rows = Dive.rowsAbove(1);
        for (int above = 1; above <= Dive.outpost(pod.layer); above++) {
            rows += CampaignBands.layer(above).height();
        }
        return Dive.upSeconds(RealPods.stats(pod.chassis, pod.tiers), rows, 0)
                + pilot.get(Assumption.TOWN_SECONDS)
                + Dive.downSeconds(rows);
    }

    /** True when the pilot goes down a layer before the next dive. */
    private boolean deeper(Pod pod) {
        return pod.layer < whatIf.layers()
                && pod.ready()
                && pod.chassis.tierCap() >= CaveSurvey.podOf(pod.layer + 1).tierCap();
    }

    /** The cheapest thing the pilot can use and does not have; the first of {@link Buy#all} at the same price. */
    private Optional<Buy> next(Pod pod, Pod lead, List<Buy> wares) {
        return wares.stream()
                .filter(buy -> wants(pod, buy) && (pod == lead || lead.owned.contains(buy.id())))
                .min(Comparator.comparingDouble(whatIf::price));
    }

    private static boolean wants(Pod pod, Buy buy) {
        if (pod.owned.contains(buy.id()) || buy.fromLayer() > pod.layer) {
            return false;
        }
        return switch (buy) {
            case Buy.Part part ->
                part.tier() == pod.tier(part.track()) + 1
                        && part.tier() <= pod.chassis.tierCap()
                        && pod.chassis.takes(part.track());
            case Buy.Suit suit ->
                suit.tier() == 1 || pod.owned.contains(new Buy.Suit(suit.track(), suit.tier() - 1).id());
            case Buy.Restore restore -> restore.chassis().tierCap() == pod.chassis.tierCap() + 1;
        };
    }

    /** Gives the pilot what they bought, and returns the bonus it fires. */
    private double take(Pod pod, Buy buy, Set<Transmission> heard) {
        pod.owned.add(buy.id());
        switch (buy) {
            case Buy.Part part -> pod.tiers.put(part.track(), part.tier());
            case Buy.Suit suit -> {
                // The suit is worn on foot: it changes nothing about a dive.
            }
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
