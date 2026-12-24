package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.suit.SuitTrack;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradePrices;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

/** One lasting thing a pilot saves for: a part, a suit tier or a chassis. */
sealed interface Buy {
    /** The name its line of the snapshot starts with. */
    String id();

    /** The dollars it takes, over what it trades in. */
    default long price() {
        return entry().dollars();
    }

    /** Its price in the game. */
    Cost.Charge entry();

    /** (A) The layer a pilot first wants it in. */
    int fromLayer();

    /** True for what takes a pilot a layer deeper, and the scanner that every pilot buys first. */
    default boolean takesDeeper() {
        return switch (this) {
            case Part part ->
                CORE.contains(part.track()) || (part.track() == ComponentTrack.SCANNER && part.tier() == 1);
            case Suit suit -> false;
            case Restore restore -> true;
        };
    }

    record Part(ComponentTrack track, int tier) implements Buy {
        @Override
        public String id() {
            return track.id() + " " + tier;
        }

        @Override
        public Cost.Charge entry() {
            return UpgradePrices.part(track, tier);
        }

        @Override
        public int fromLayer() {
            return PART_FROM_LAYER.getOrDefault(track, 1);
        }
    }

    record Suit(SuitTrack track, int tier) implements Buy {
        @Override
        public String id() {
            return "suit_" + track.id() + " " + tier;
        }

        @Override
        public Cost.Charge entry() {
            return track.sale(tier);
        }

        @Override
        public int fromLayer() {
            return 2;
        }
    }

    record Restore(Chassis chassis) implements Buy {
        @Override
        public String id() {
            return chassis.id() + " restore";
        }

        @Override
        public Cost.Charge entry() {
            return HangarPrices.restore(chassis);
        }

        /** Where its wreck lies (SPEC section 7). */
        @Override
        public int fromLayer() {
            return chassis.equals(Chassis.PROSPECTOR) ? 2 : 3;
        }
    }

    /**
     * (A) The layer where a part starts to matter, as {@code UpgradeTuning} says beside its price. A track not here is
     * wanted from the first dive, so a new one is in the model the day it is sold.
     */
    Map<ComponentTrack, Integer> PART_FROM_LAYER = Map.of(
            ComponentTrack.RADIATOR, 2,
            ComponentTrack.LINER, 2,
            ComponentTrack.SOUNDER, 2,
            ComponentTrack.COOLANT, 2,
            ComponentTrack.HEAT_SHIELD, 2,
            ComponentTrack.CONSOLE, 2,
            ComponentTrack.LOCATOR, 2,
            ComponentTrack.RETURN_GAUGE, 2,
            ComponentTrack.LISTENER, 3);

    /** (A) Of two parts at one price, the pilot buys the one that is earlier here: what digs and hauls comes first. */
    List<ComponentTrack> FIRST = List.of(
            ComponentTrack.CARGO_BAY,
            ComponentTrack.DRILL,
            ComponentTrack.FUEL_TANK,
            ComponentTrack.HULL,
            ComponentTrack.ENGINE);

    /** The parts a pod needs at a chassis' best tier before its pilot goes a layer deeper. */
    List<ComponentTrack> CORE = FIRST;

    /** True when a pilot who works {@code layer} in its own pod can want it. */
    default boolean buyableIn(int layer) {
        Chassis pod = CaveSurvey.podOf(layer);
        return layer >= fromLayer()
                && switch (this) {
                    case Part part -> pod.takes(part.track()) && pod.tierCap() >= part.tier();
                    case Suit suit -> true;
                    case Restore restore -> restore.chassis().tierCap() == pod.tierCap() + 1;
                };
    }

    /** True when a pilot in any built layer can want it. */
    default boolean reachable() {
        return IntStream.rangeClosed(1, CampaignBands.lastLayer()).anyMatch(this::buyableIn);
    }

    /** What the model buys when it buys {@code entry}; empty for a lasting thing it does not know. */
    static Optional<Buy> of(EconomyEntry entry) {
        for (ComponentTrack track : ComponentTrack.values()) {
            for (int tier = 1; track.source() == ComponentTrack.Source.SOLD && tier <= track.maxTier(); tier++) {
                if (UpgradePrices.part(track, tier) == entry) {
                    return Optional.of(new Part(track, tier));
                }
            }
        }
        for (SuitTrack track : SuitTrack.values()) {
            for (int tier = 1; tier <= track.maxTier(); tier++) {
                if (track.sale(tier) == entry) {
                    return Optional.of(new Suit(track, tier));
                }
            }
        }
        return Chassis.all().stream()
                .filter(chassis -> !chassis.isTug() && HangarPrices.restore(chassis) == entry)
                .<Buy>map(Restore::new)
                .findFirst();
    }

    /** Everything lasting that the game sells, tracks in the order a pilot prefers them, lowest tier first. */
    static List<Buy> all() {
        return Economy.entries().stream()
                .filter(entry -> entry instanceof Cost cost && cost.kind() == Cost.Kind.LASTING)
                .flatMap(entry -> of(entry).stream())
                .sorted(Comparator.comparingInt(Buy::rank))
                .toList();
    }

    private static int rank(Buy buy) {
        return switch (buy) {
            case Part part ->
                FIRST.contains(part.track())
                        ? FIRST.indexOf(part.track()) - FIRST.size()
                        : part.track().ordinal();
            case Suit suit -> Integer.MAX_VALUE - 1;
            case Restore restore -> Integer.MAX_VALUE;
        };
    }
}
