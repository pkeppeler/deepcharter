package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.outpost.DepthRatings;
import io.github.pkeppeler.deepcharter.outpost.RatingAxis;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.suit.SuitTrack;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.IntStream;

/** One lasting thing a pilot saves for: a part, a suit tier, a tool or a chassis. */
sealed interface Buy {
    /** The name its line of the snapshot starts with. */
    String id();

    /** Its price in the game. */
    EconomyEntry entry();

    /** (A) The layer a pilot first wants it in. */
    int fromLayer();

    /** True for what takes a pilot a layer deeper, and the scanner that every pilot buys first. */
    default boolean takesDeeper() {
        return switch (this) {
            case Part part ->
                CORE.contains(part.track()) || (part.track() == ComponentTrack.SCANNER && part.tier() == 1);
            case Suit suit -> false;
            case Tool tool -> false;
            case Restore restore -> true;
        };
    }

    /** True for what no pilot needs: they buy it once nothing else is left, so it holds no layer back. */
    default boolean isExtra() {
        return this instanceof Tool
                || (this instanceof Suit suit && suit.askedBy().isEmpty());
    }

    record Part(ComponentTrack track, int tier) implements Buy {
        @Override
        public String id() {
            return track.id() + " " + tier;
        }

        @Override
        public EconomyEntry entry() {
            return Entries.of("part/" + track.id() + "_" + tier);
        }

        @Override
        public int fromLayer() {
            // A hopper's bricks are for a liner or a shield.
            return track == ComponentTrack.SPOIL_HOPPER
                    ? USE_BRICK.stream()
                            .mapToInt(part -> PART_FROM_LAYER.getOrDefault(part, 1))
                            .min()
                            .orElseThrow()
                    : PART_FROM_LAYER.getOrDefault(track, 1);
        }
    }

    record Suit(SuitTrack track, int tier) implements Buy {
        @Override
        public String id() {
            return "suit_" + track.id() + " " + tier;
        }

        @Override
        public EconomyEntry entry() {
            return Entries.of("suit/" + track.id() + "_" + tier);
        }

        /**
         * (A) A tier is bought on the way to the first layer whose row asks for it ({@link DepthRatings}), in the layer
         * above; one that no built layer asks for is an extra, for the end.
         */
        @Override
        public int fromLayer() {
            return askedBy().orElse(CampaignBands.lastLayer() + 1) - 1;
        }

        /**
         * The first built layer that asks for this tier. The air track holds against flooding, and more air is worth
         * having anywhere on foot: (A) a tier past what flooding asks is for the next layer down, from layer 2 on.
         */
        OptionalInt askedBy() {
            RatingAxis axis = switch (track) {
                case HEAT -> RatingAxis.HEAT;
                case PRESSURE -> RatingAxis.PRESSURE;
                case AIR -> RatingAxis.FLOODING;
            };
            OptionalInt asked = IntStream.rangeClosed(2, CampaignBands.lastLayer())
                    .filter(layer -> DepthRatings.forLayer(layer).orElseThrow().of(axis) >= tier)
                    .findFirst();
            return asked.isEmpty() && track == SuitTrack.AIR && tier < CampaignBands.lastLayer()
                    ? OptionalInt.of(tier + 1)
                    : asked;
        }
    }

    /** (A) A tool the pilot carries and keeps: an extra, bought once there is no part, suit or chassis left to buy. */
    record Tool(Consumable item) implements Buy {
        @Override
        public String id() {
            return item.itemId().getPath();
        }

        @Override
        public EconomyEntry entry() {
            return Entries.of("item/" + id());
        }

        @Override
        public int fromLayer() {
            return switch (item) {
                case TETHER, TOW_CABLE -> 1;
                case BOLT_DRIVER, HAND_DRILL -> 2;
                case ROCK_DRILL -> 3;
                // enum-default: refuses a new tool, and no other item is a Buy.Tool.
                default -> throw new IllegalStateException(id() + " is a new tool: say here what layer it is for");
            };
        }
    }

    record Restore(Chassis chassis) implements Buy {
        @Override
        public String id() {
            return chassis.id() + " restore";
        }

        @Override
        public EconomyEntry entry() {
            return Entries.of("restore/" + chassis.id());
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
    Map<ComponentTrack, Integer> PART_FROM_LAYER = Map.ofEntries(
            Map.entry(ComponentTrack.RADIATOR, 2),
            Map.entry(ComponentTrack.LINER, 2),
            Map.entry(ComponentTrack.SOUNDER, 2),
            Map.entry(ComponentTrack.COOLANT, 2),
            Map.entry(ComponentTrack.HEAT_SHIELD, 2),
            Map.entry(ComponentTrack.CONSOLE, 2),
            Map.entry(ComponentTrack.LOCATOR, 2),
            Map.entry(ComponentTrack.RETURN_GAUGE, 2),
            Map.entry(ComponentTrack.MAP_ABOVE, 2),
            Map.entry(ComponentTrack.MAP_OUTLINES, 2),
            Map.entry(ComponentTrack.LISTENER, 3));

    /** The parts that do nothing without slag brick, which only a pod with a spoil hopper has. */
    List<ComponentTrack> USE_BRICK = List.of(ComponentTrack.LINER, ComponentTrack.HEAT_SHIELD);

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
                    case Tool tool -> true;
                    case Restore restore -> restore.chassis().tierCap() == pod.tierCap() + 1;
                };
    }

    /** True when a pilot in any built layer can want it. */
    default boolean reachable() {
        return IntStream.rangeClosed(1, CampaignBands.lastLayer()).anyMatch(this::buyableIn);
    }

    /** What the model buys when it buys {@code entry}; empty for a lasting thing it does not know. */
    static Optional<Buy> of(EconomyEntry entry) {
        List<Buy> known = new ArrayList<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            for (int tier = 1; track.source() == ComponentTrack.Source.SOLD && tier <= track.maxTier(); tier++) {
                known.add(new Part(track, tier));
            }
        }
        for (SuitTrack track : SuitTrack.values()) {
            for (int tier = 1; tier <= track.maxTier(); tier++) {
                known.add(new Suit(track, tier));
            }
        }
        for (Consumable item : Consumable.values()) {
            if (item.kind() == Consumable.Kind.TOOL) {
                known.add(new Tool(item));
            }
        }
        // A Mole's restore is no purchase: it is what losing one costs.
        Chassis.all().stream()
                .filter(chassis -> !chassis.isTug() && !chassis.equals(Chassis.MOLE))
                .forEach(chassis -> known.add(new Restore(chassis)));
        return known.stream().filter(buy -> buy.entry() == entry).findFirst();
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
            case Suit suit -> Integer.MAX_VALUE - 2;
            case Tool tool -> Integer.MAX_VALUE - 1;
            case Restore restore -> Integer.MAX_VALUE;
        };
    }
}
