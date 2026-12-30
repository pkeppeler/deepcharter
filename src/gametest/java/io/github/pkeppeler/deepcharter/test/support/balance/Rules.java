package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Arrays;
import java.util.Optional;

/**
 * The model's place for every thing with a price (ADR 0229). It reads the game's registry and has no list of what is in
 * it: a new kind does not compile until {@link #of} handles it, and a new entry fails until it has a rule here.
 *
 * <p>A new entry:
 * <ul>
 * <li><b>a ware, a payment or a running cost</b> is counted, so {@link Dive} or {@link ProgressionModel} has to read it
 * through {@link Prices};
 * <li><b>a lasting thing</b> needs a {@link Buy}: a new part or suit tier has one by itself;
 * <li><b>a choice</b> gets a line in {@link #choice}, <b>a loss</b> one in {@link #loss}.
 * </ul>
 */
public final class Rules {
    static final String FOLDER = "src/gametest/java/io/github/pkeppeler/deepcharter/test/support/balance/";
    private static final String RUN = ", then run tools/gametest.sh 'economy_balance_test*'.";

    /** What to do about an entry the model cannot place, at the end of each message. */
    static final String FIX = " Edit " + FOLDER + "Rules.java (its Javadoc says how)" + RUN;

    private Rules() {}

    /** The rule of {@code entry}. Throws, saying what to do, when it has none. */
    public static Rule of(EconomyEntry entry) {
        return switch (entry) {
            case Gain.Ware ware -> new Rule.Counted();
            case Gain.Payout payout -> payout(payout);
            case Cost cost ->
                switch (cost.kind()) {
                    case LASTING -> {
                        Buy buy = Buy.of(cost)
                                .orElseThrow(() -> none(
                                        cost,
                                        " Give it a Buy in " + FOLDER + "Buy.java, which says who wants it" + RUN));
                        yield buy.reachable() ? new Rule.Counted() : outOfReach(cost);
                    }
                    case RUNNING -> new Rule.Counted();
                    case CHOICE -> choice(cost).orElseThrow(() -> none(cost, FIX));
                    case AFTER_LOSS -> loss(cost).orElseThrow(() -> none(cost, FIX));
                };
        };
    }

    /** True for a lasting thing that no pod of a built layer takes, asked of the pods and not of a rule. */
    public static boolean nobodyCanBuy(EconomyEntry entry) {
        return Buy.of(entry).filter(buy -> !buy.reachable()).isPresent();
    }

    /**
     * True for a purchase of a layer that is still to come, unless it is a wreck's restore: a wreck may lie there, as
     * the Crawler's does (#713), and a part, a suit or a tool may not.
     */
    public static boolean soldTooEarly(EconomyEntry entry) {
        return Buy.of(entry)
                .filter(buy -> !(buy instanceof Buy.Restore) && buy.fromLayer() > CampaignBands.lastLayer())
                .isPresent();
    }

    /** The rule of a thing out of reach. Throws for anything that is not. */
    public static Rule outOfReach(EconomyEntry entry) {
        return Rule.OutOfReach.of(
                Buy.of(entry).orElseThrow(() -> new IllegalArgumentException(entry + " is no purchase of a pilot's")));
    }

    /** The rule of a work order that pays what its ore sells for. Throws for a payment that is no order's. */
    public static Rule evenOrder(EconomyEntry pay) {
        return Rule.Even.order(pay);
    }

    private static IllegalStateException none(Cost cost, String fix) {
        return new IllegalStateException(cost.id() + " has a price ($" + cost.dollars() + ", " + cost.kind()
                + ") and the balance model has no rule" + " for it." + fix);
    }

    private static Rule payout(Gain.Payout payout) {
        return switch (payout.id().getPath()) {
            // The vault needs six different relics, and few crews finish the set before they leave layer 2.
            case "vault_payroll" -> new Rule.Aside(2, 1);
            // The ore would have sold for the same.
            case "order/founders_hands" -> Rule.Even.order(payout);
            default -> new Rule.Counted();
        };
    }

    private static Optional<Rule> choice(Cost cost) {
        String path = cost.id().getPath();
        if (path.startsWith("item/")) {
            return Arrays.stream(Consumable.values())
                    .filter(item -> path.equals("item/" + item.itemId().getPath()))
                    .findFirst()
                    .map(Rules::item);
        }
        return Optional.ofNullable(
                switch (path) {
                    case "fuse/pay_office", "fuse/brickworks", "hangar/repaint" -> new Rule.Aside(1, 1);
                    case "fuse/personnel_office" -> new Rule.Aside(2, 1);
                    case "fuse/hoist_house", "pad/plate" -> new Rule.Aside(3, 1);
                    // A Prospector with its crew aboard, to a plate on layer 3's floor: 10 of mass, 8 steps down.
                    case "pad/trip" -> new Rule.Aside(3, 80);
                    // An engine cannot take more soot than this before it limps.
                    case "fuel/soot_litre" ->
                        new Rule.Aside(1, FuelTuning.DEFAULT.soot().limpLitres());
                    // A full rack of the best coolant system.
                    case "fuel/coolant_canister" ->
                        new Rule.Aside(
                                2,
                                PodCoolantTuning.DEFAULT
                                        .tier(ComponentTrack.COOLANT.maxTier())
                                        .canisters());
                    default -> null;
                });
    }

    /** (A) How many of an item a pilot uses up on a dive, and the layer where it starts to matter. */
    private static Rule item(Consumable item) {
        return switch (item) {
            case RESERVE_FUEL_TANK, DYNAMITE -> new Rule.Aside(1, 1);
            case THROWN_FLARE, THROWN_DECOY, THROWN_CHARGE -> new Rule.Aside(1, 4);
            case HULL_NANOBOTS, PLASTIC_EXPLOSIVES, QUANTUM_TELEPORTER -> new Rule.Aside(2, 1);
            case SHAPED_CHARGE, BOLT -> new Rule.Aside(2, 2);
            case HULL_NANOBOTS_MK2, HULL_NANOBOTS_MK3, MATTER_TRANSMITTER, AIR_CANISTER -> new Rule.Aside(3, 1);
            // A tool is kept, so it is a Buy, and only what is a choice comes here.
            case TETHER, TOW_CABLE, FUEL_CAN, BOLT_DRIVER, HAND_DRILL, ROCK_DRILL, BLASTING_CHARGE ->
                new Rule.Counted();
        };
    }

    private static Optional<Rule> loss(Cost cost) {
        return switch (cost.id().getPath()) {
            case "hangar/new_mole", "hangar/tug", "hangar/write_off", "hangar/restore", "restore/mole" ->
                Optional.of(new Rule.Loss(1));
            // A Prospector works from layer 2 on and a Badger from layer 3: the first catalyst lies at each wreck.
            case "restore/prospector_ore", "catalyst/einsteinium" -> Optional.of(new Rule.Loss(2));
            case "restore/badger_ore", "catalyst/fermium" -> Optional.of(new Rule.Loss(3));
            default -> Optional.empty();
        };
    }
}
