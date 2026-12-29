package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerItems;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Tunables for the hangar feature, read as {@code HangarTuning.DEFAULT.thing()}. Money is in dollars, and every price is
 * invented; the SPEC (section 7) says only "a modest fee". Why each is what it is (EconomyAffordabilityTest has the income):
 * <ul>
 * <li>A pod the crew had is priced by the depth it was lost at ({@link LossTuning}, ADR 0250). The restores here are
 * of a wreck that a crew finds.
 * <li>A player's first Mole is free, and each member has one place (ADR 0117, #2196).
 * <li>A Mole wreck's restore, $100 and no catalyst: the Mole is exempt from the catalyst rule (SPEC section 4, #1609).
 * <li>The Prospector's restore, $2,500 and 1 Einsteinium (the user's price, #1679): about five and a half layer 2 runs
 * of a Mole with tier 2 parts, the onboarding's last and dearest buy. A Mole finds one Einsteinium in about 91 runs,
 * so each wreck bay's locker holds the one its Prospector needs ({@code loot_table/chests/wreck_locker.json}), and the
 * repair station sells more at $3,000, above its $2,000 sale value ({@link CatalystShop}).
 * <li>The Badger's restore, $8,000 and 1 Fermium (#2164): about four and a half layer 2 runs of a Prospector with
 * tier 3 parts ($1,728 net each), as the Prospector's was five and a half of a Mole's. Fermium is layer 3's, found in
 * the Quiet where the wreck lies, and its shrine holds one block of it for the first crew ({@code
 * BadgerShrineFeature}); the repair station sells more at $4,500, above its $3,200 sale value.
 * <li>The Hauler's restore, $25,000 and 1 Lymphium (#2550): a dive and a third of a Badger with all its parts in
 * layer 4, three times the Badger's price as that was the Prospector's. Lymphium is no ore and has no price: the
 * Basin's node ({@code LymphiumNodeBlock}) gives it to each charter that has had no Hauler.
 * <li>The Crawler's restore, $200,000 and 1 Nervium (#713, ADR 0314): half an hour of all one player earns from
 * their first dive in layer 6. The node in the Great Listener's lair ({@code NerviumNodeBlock}) gives it to each
 * charter that has driven her off.
 * <li>A rescue tug, $100 (#1627): part of what bringing a wreck home costs in all. The tug is used up when it docks.
 * <li>A repaint, $25 (#1601): a pod's first coat is free, and changing it after costs a quarter of a Mole restore, a
 * small fee (the user's word) that a pilot pays from one layer 1 run without thinking twice, so paint stays a choice of
 * look and not of money.
 * </ul>
 *
 * @param restoreCosts      what the hangar charges to restore a wreck, by chassis id
 * @param wreckRadius       the hangar restores the nearest wreck this many blocks from the console, at most
 * @param bayRadius         the bay's reach from the hangar anchor, in blocks: a tug or a tow within it (and a small
 *                         edge) is in the bay, and without a hatch in the roof the places of the bay stand at most this
 *                         far from the anchor along each axis. Round a hatch they stand on a ring instead
 *                         ({@link Hangar#freeSlot}), whose corners are about 6.4 away
 * @param slotGap           the places of the bay are a pod's bore width plus this many blocks apart, so two parked pods of any chassis leave a block between them
 * @param tugPrice         what a rescue tug costs at the console, in dollars
 * @param molePlacesKeptFromTugs the Mole places of the bay that no rescue tug is ever stood in (#2271), so a due Mole
 *                               or a pod towed home always has room
 * @param repaintPrice     what painting a pod costs at the console after its free first coat, in dollars
 * @param deliveryRadius   a free Mole is put in the bay once its player is this near the hangar anchor, in blocks on
 *                         the level: the whole town, so it comes on the tick they join at the contract terminal, and
 *                         the player is there to see it and to load the bay
 * @param dockSettleTicks  the game ticks from telling a player aboard a launched tug that it is over the bay to its
 *                         docking, two seconds, a whole number of seconds since the line says it in seconds: time to
 *                         read the line, and to lift off or drive out to keep the tug (#1941)
 * @param tugStuckRepeatTicks the game ticks between two lines that tell a player aboard a tug waiting in the bay that
 *                         its tow is stuck, ten seconds (#2578)
 * @param spareBiofuel     biofuel put in a player's pack with their first issued Mole (#2254); a road player's comes
 *                         when their Mole first stands in the lit town
 * @param motorPoolReach   a Mole due to a player this near the motor pool of the Haul Road is issued there, in blocks
 *                         on the level: inside the entity-ticking distance, so it stands there as they walk up
 * @param motorPoolFuel    the percent of the tank in a Mole issued at the motor pool: nearly dry, enough to move in a
 *                         bay and not to get home, until the hauler's can fills it
 * @param motorPoolHull    the hull of a Mole issued at the motor pool (#2256), of 100: dented, above the cockpit's
 *                         alarm, and mended in town with the first ore
 * @param canMinutes       the least game time between two replacement cans from the hauler to one player, in minutes
 * @param jobSpotEast      blocks east of the pad's centre of the middle of the first tow's north west shaft (#2204),
 *                         in the striped dig yard
 * @param jobSpotSouth     blocks south of the pad's centre of that shaft
 * @param jobSpotColumns   shafts west to east, {@code jobSpotStepEast} apart
 * @param jobSpotRows      shafts north to south, {@code jobSpotStepSouth} apart
 * @param jobSpotStepEast  blocks between the middles of two shafts west to east
 * @param jobSpotStepSouth blocks between the middles of two shafts north to south
 * @param jobRowsDown      rows under the top of layer 1 of a shaft's chamber floor: in the Stone Benches, its middle
 *                         zone
 * @param jobBounty        what bringing the wreck home pays a charter, in dollars: one to two layer 1 runs, over a
 *                         tier 1 part and under a tier 2
 */
public record HangarTuning(
        Map<String, RestoreCost> restoreCosts,
        double wreckRadius,
        int bayRadius,
        int slotGap,
        long tugPrice,
        int molePlacesKeptFromTugs,
        long repaintPrice,
        int dockSettleTicks,
        int tugStuckRepeatTicks,
        double deliveryRadius,
        int spareBiofuel,
        double motorPoolReach,
        float motorPoolFuel,
        float motorPoolHull,
        int canMinutes,
        int jobSpotEast,
        int jobSpotSouth,
        int jobSpotColumns,
        int jobSpotRows,
        int jobSpotStepEast,
        int jobSpotStepSouth,
        int jobRowsDown,
        long jobBounty) {
    public static final HangarTuning DEFAULT = new HangarTuning(
            Map.of(
                    "mole",
                    new RestoreCost(100, Optional.empty(), Optional.empty()),
                    "prospector",
                    new RestoreCost(
                            2_500,
                            Optional.of(new Catalyst(OreType.EINSTEINIUM, 1, 3_000)),
                            Optional.of(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t17"))),
                    "badger",
                    new RestoreCost(8_000, Optional.of(new Catalyst(OreType.FERMIUM, 1, 4_500)), Optional.empty()),
                    "hauler",
                    new RestoreCost(25_000, Optional.of(new Lymphium(1)), Optional.empty()),
                    "crawler",
                    new RestoreCost(200_000, Optional.of(new Nervium(1)), Optional.empty())),
            24,
            6,
            1,
            100,
            4,
            25,
            40,
            200,
            64,
            4,
            96,
            5,
            60,
            5,
            -37,
            -24,
            2,
            3,
            8,
            6,
            71,
            250);

    /**
     * What restoring a wreck takes.
     *
     * @param money        dollars
     * @param rare         the rare thing it uses up, if any
     * @param transmission what it fires, if anything
     */
    public record RestoreCost(long money, Optional<Rare> rare, Optional<Identifier> transmission) {
        /** The rare ore it uses up; empty for a restore that takes none, or takes what is no ore. */
        public Optional<Catalyst> catalyst() {
            return rare.flatMap(taken -> taken instanceof Catalyst ore ? Optional.of(ore) : Optional.empty());
        }
    }

    /** What a restore uses up from the restoring player's pack besides money: {@link #count} of {@link #item}. */
    public sealed interface Rare {
        int count();

        Item item();

        /** Its name, as a line that asks for it writes it. */
        default String title() {
            return new ItemStack(item()).getHoverName().getString();
        }
    }

    /** What a Hauler takes (#2550): the Basin's node gives it for as long as it is needed, so no terminal sells it. */
    public record Lymphium(int count) implements Rare {
        public Lymphium {
            requireSome(count);
        }

        @Override
        public Item item() {
            return LayerItems.LYMPHIUM;
        }
    }

    /**
     * What a Crawler takes (#713): the node in the Great Listener's lair gives it for as long as it is needed, so no
     * terminal sells it.
     */
    public record Nervium(int count) implements Rare {
        public Nervium {
            requireSome(count);
        }

        @Override
        public Item item() {
            return LayerItems.NERVIUM;
        }
    }

    private static void requireSome(int count) {
        if (count < 1) {
            throw new IllegalArgumentException("a restore takes at least 1 of what it takes, got " + count);
        }
    }

    /**
     * A rare ore that a restore uses up from the restoring player's pack: {@code count} of {@code ore}, at least 1. The
     * repair station sells one for {@code shopPrice} ({@link CatalystShop}), above what the ore sells for, so selling a
     * catalyst and buying it back always loses money.
     */
    public record Catalyst(OreType ore, int count, long shopPrice) implements Rare {
        public Catalyst {
            requireSome(count);
            if (shopPrice <= ore.value()) {
                throw new IllegalArgumentException(
                        "the Company sells " + ore.itemId() + " for $" + shopPrice + ", not above its sale value");
            }
        }

        @Override
        public Item item() {
            return OreRegistry.item(ore);
        }
    }

    public HangarTuning {
        restoreCosts = Map.copyOf(restoreCosts);
        if (!restoreCosts.containsKey(Chassis.PROSPECTOR.id())
                || restoreCosts.get(Chassis.PROSPECTOR.id()).catalyst().isEmpty()) {
            throw new IllegalArgumentException("the Prospector restore needs a catalyst (SPEC section 4)");
        }
        if (repaintPrice <= 0) {
            throw new IllegalArgumentException(
                    "a repaint after the free first coat is a real cost, got $" + repaintPrice);
        }
        if (dockSettleTicks < 20 || dockSettleTicks % 20 != 0) {
            throw new IllegalArgumentException(
                    "a tug docks a whole number of seconds after its pilot is told, at least one, not "
                            + dockSettleTicks + " ticks");
        }
        if (tugStuckRepeatTicks <= 0) {
            throw new IllegalArgumentException(
                    "a stuck tow is said again after some ticks, not " + tugStuckRepeatTicks);
        }
        if (tugPrice <= 0) {
            throw new IllegalArgumentException("a rescue tug is a real cost, got $" + tugPrice);
        }
    }

    /**
     * True for a pod that a charter with no money gets back at once when it is lost (#2267): given up for a bare one of
     * its kind, or towed home and restored, both on debt. The rescue tug is used up by its one job.
     */
    public static boolean comesBackOnDebt(Chassis chassis) {
        return !chassis.isTug();
    }

    /** What restoring a wreck of {@code chassis} costs. A chassis with no price is a bug, so it throws. */
    public RestoreCost restoreCost(Chassis chassis) {
        RestoreCost cost = restoreCosts.get(chassis.id());
        if (cost == null) {
            throw new IllegalArgumentException("no restore price for chassis " + chassis.id());
        }
        return cost;
    }

    /** The Prospector restore's catalyst: every chassis after the Mole takes one, so it always has one. */
    public Catalyst prospectorCatalyst() {
        return restoreCost(Chassis.PROSPECTOR).catalyst().orElseThrow();
    }

    /** The catalyst of every restore that takes one, each ore once: what the repair station sells. */
    public List<Catalyst> catalysts() {
        Map<OreType, Catalyst> byOre = new EnumMap<>(OreType.class);
        restoreCosts
                .values()
                .forEach(cost -> cost.catalyst().ifPresent(found -> byOre.putIfAbsent(found.ore(), found)));
        return List.copyOf(byOre.values());
    }
}
