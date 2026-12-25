package io.github.pkeppeler.deepcharter.repair;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.Often;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.resources.Identifier;

/**
 * The items the terminals sell to a player's pack, each at its {@link #counter}. The original's debug Core Teleporter
 * is not sold, so it is not here.
 *
 * <p>Prices follow issue 201's scale (PR 206), not the original's $2,000 to $10,000. The tools cost a quarter of a run to one run's net
 * of the layer where they start to matter; SPEC section 11 calls the two teleport items expensive, so they cost about 2 and 4 layer 2
 * runs. What a run nets in each layer is {@code EarlyRunModel}'s, after the braked drive down the shaft;
 * {@code EconomyAffordabilityTest} holds each item to its band.
 */
public enum Consumable {
    // Layer 1 tool: under one stock layer-1 run, the cheap way past a 10 L tank.
    RESERVE_FUEL_TANK("reserve_fuel_tank", 100, Kind.CONSUMED, Use.PILOT_SEAT),
    // Layer 2 tool: under one layer-2 run, and above the station's price for the same 30 HP.
    HULL_NANOBOTS("hull_nanobots", 345, Kind.CONSUMED, Use.PILOT_SEAT),
    // The stronger nanobots (#1671, the user's call of 2026-11-28): as hull parts grow, +30 barely dents a big hull.
    // MK 2 (+80) is the deep layer 2 and layer 3 tool, about one and a half Mole layer 2 runs; MK 3 (half the max
    // hull) is for the big hulls of the Prospector era, about three Mole layer 2 runs, under one Prospector run. Each
    // costs less a hull point than the tier below on the hull it serves (EconomyAffordabilityTest).
    HULL_NANOBOTS_MK2("hull_nanobots_mk2", 750, Kind.CONSUMED, Use.PILOT_SEAT),
    HULL_NANOBOTS_MK3("hull_nanobots_mk3", 1_900, Kind.CONSUMED, Use.PILOT_SEAT),
    // The explosives rise in steps, blast and price together (#1458, mechanics.md "Explosive tiers"): each is a
    // deliberate spend, not a routine one.
    // Layer 1 tool: just under one stock layer-1 run, so the first run still pays for a first stick.
    DYNAMITE("dynamite", 120, Kind.CONSUMED, Use.PILOT_SEAT),
    // Layer 2 tool: under one layer-2 run, and above the dynamite it outdoes.
    PLASTIC_EXPLOSIVES("plastic_explosives", 400, Kind.CONSUMED, Use.PILOT_SEAT),
    // Layer 1 tool (#509): the only thing that clears Company rock. A straight layer 1 bore needs several, so one costs
    // a fraction of a stock layer 1 run, and the shaft at most three runs. Twice as deep since #1458, so a row costs
    // less than a slab the drill bites through (#526).
    BLASTING_CHARGE("blasting_charge", 60, Kind.CONSUMED, Use.PILOT_SEAT, 1, Cost.Kind.RUNNING),
    // Layer 2 and 3 tool (#526): the same set-up as the blasting charge, but it clears a whole Company rock column.
    // $160 is under three blasting charges ($180), the three it replaces in a thick stretch.
    SHAPED_CHARGE("shaped_charge", 175, Kind.CONSUMED, Use.PILOT_SEAT),
    // SPEC section 11: an expensive escape, about 2 layer-2 runs; the cargo drop is the rest of the cost.
    QUANTUM_TELEPORTER("quantum_teleporter", 1_125, Kind.CONSUMED, Use.PILOT_SEAT),
    // SPEC section 11: a layer-3 item measured as about 4 layer-2 runs (3.6 from the outpost, #320; $1,650 since #963,
    // which made fuel cheaper and a run's net $455); the cargo drop is
    // the rest of the cost.
    MATTER_TRANSMITTER("matter_transmitter", 2_600, Kind.CONSUMED, Use.PILOT_SEAT),
    // Thrown by hand on foot (#985, CREATURES section 8): the operator's rounds without the launcher. Each costs a
    // fraction of a layer 1 run, so a fight costs money without ending the run. ThrownKitPacingTest holds the three to
    // their bands.
    THROWN_FLARE("thrown_flare", 12, Kind.CONSUMED, Use.THROWN),
    THROWN_DECOY("thrown_decoy", 25, Kind.CONSUMED, Use.THROWN),
    THROWN_CHARGE("thrown_charge", 65, Kind.CONSUMED, Use.THROWN),
    // On foot (#986): not used up. A person on foot clips it to a pod's winch, and it is theirs to keep. Priced at
    // about three quarters of a stock layer 1 run, so the first descent pays for it once and no pod is ever
    // without one.
    TETHER("tether", 90, Kind.TOOL, Use.OWN),
    // On foot (#987): a tool, kept. The driver costs two fifths of a layer 2 run. EconomyAffordabilityTest holds the
    // bands and BoltDriverPacingTest what a fight and a stretch of tunnel cost.
    BOLT_DRIVER("bolt_driver", 190, Kind.TOOL, Use.OWN),
    // The driver's ammunition, bought in packs of 8 for a twentieth of a layer 2 run; the driver spends them.
    BOLT("bolt", 24, Kind.CONSUMED, Use.OWN, 8, Cost.Kind.CHOICE),
    // On foot (#1194): a layer 3 item, about a third of a Mole layer 2 run ($455). It tops up the suit's reserve
    // anywhere, so it is sold at the repair station and has no recipe.
    AIR_CANISTER("air_canister", 190, Kind.CONSUMED, Use.SUIT),
    // On foot (#1647, ADR 0131): the hand tool ladder below layer 1, where no pick bites. Kept, and worn by
    // durability. Very dear on purpose, so the Mole stays the way down: the hand drill is about 5.5 Mole layer 2
    // runs ($452) and twice a tier 3 pod drill, the rock drill about 28 such runs, between tier 4 and 5 pod drills.
    // HandBreakTuning holds what each cuts and how fast.
    HAND_DRILL("hand_drill", 8_000, Kind.TOOL, Use.OWN),
    ROCK_DRILL("rock_drill", 16_000, Kind.TOOL, Use.OWN),
    // The tow feature's cable (PodRegistry.TOW_CABLE), sold ready made at the Company Store (#2205) as well as
    // crafted. Priced as the tether is. The rescue tug comes with its own, so a lost pod never waits for this one.
    TOW_CABLE("tow_cable", 90, Kind.TOOL, Use.OWN),
    // The fuel feature's can (#2275), sold empty; the fuel in it is the pump's, by the litre. Every new player has one
    // from the hauler, so this is what a lost one costs: half a Reserve Fuel Tank, once.
    FUEL_CAN("fuel_can", 50, Kind.TOOL, Use.OWN);

    /** What using the item does to it. */
    public enum Kind {
        /** Used up when it works. */
        CONSUMED,
        /** Kept: it is not used up. */
        TOOL
    }

    /** Where and how the item is used; {@code Consumables.use} dispatches on it. */
    public enum Use {
        /** From the pilot's seat, on the pod: the repair station's own items. */
        PILOT_SEAT,
        /** Thrown by hand on foot ({@link ThrownKit}). */
        THROWN,
        /** On foot, on the user's suit ({@code SuitReserve}), wherever they are. */
        SUIT,
        /**
         * By the item itself, never through {@code Consumables.use}: the tether, the bolt driver and its bolts, the tow
         * cable, the fuel can.
         */
        OWN
    }

    private final Identifier itemId;
    private final Cost.Charge sale;
    private final Kind kind;
    private final Use use;
    private final int perPurchase;

    /** A single item. */
    Consumable(String path, long price, Kind kind, Use use) {
        this(path, price, kind, use, 1, kind == Kind.TOOL ? Cost.Kind.LASTING : Cost.Kind.CHOICE);
    }

    Consumable(String path, long price, Kind kind, Use use, int perPurchase, Cost.Kind buys) {
        this.itemId = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
        this.sale =
                Economy.charge("item/" + path, buys, kind == Kind.TOOL ? Often.ONCE_A_PLAYER : Often.NO_LIMIT, price);
        this.kind = kind;
        this.use = use;
        this.perPurchase = perPurchase;
    }

    /**
     * The terminal that sells it: the Company Store has the explosives, the hull patches and the tow cable (#2205);
     * the fuel pump the reserve tank, which a pilot needs to get home, and the fuel can; the repair station, never
     * shut, the rest.
     */
    public TerminalType counter() {
        return switch (this) {
            case DYNAMITE,
                    PLASTIC_EXPLOSIVES,
                    BLASTING_CHARGE,
                    SHAPED_CHARGE,
                    HULL_NANOBOTS,
                    HULL_NANOBOTS_MK2,
                    HULL_NANOBOTS_MK3,
                    TOW_CABLE -> TerminalTypes.COMPANY_STORE;
            case RESERVE_FUEL_TANK, FUEL_CAN -> TerminalTypes.FUEL_PUMP;
            case QUANTUM_TELEPORTER,
                    MATTER_TRANSMITTER,
                    THROWN_FLARE,
                    THROWN_DECOY,
                    THROWN_CHARGE,
                    TETHER,
                    BOLT_DRIVER,
                    BOLT,
                    AIR_CANISTER,
                    HAND_DRILL,
                    ROCK_DRILL -> TerminalTypes.REPAIR_STATION;
        };
    }

    public Kind kind() {
        return kind;
    }

    public Use use() {
        return use;
    }

    public Identifier itemId() {
        return itemId;
    }

    /** Dollars, taken from the charter's account. */
    public long price() {
        return sale.dollars();
    }

    /** What one purchase costs a charter. */
    Cost.Charge sale() {
        return sale;
    }

    /** The figures in the item's line, {@code deepcharter.spec.item.<path>}, which its terminal and its sheet show. */
    public Object[] lineArgs() {
        return this == FUEL_CAN ? new Object[] {FuelTuning.DEFAULT.can().shownLitres()} : new Object[0];
    }

    /** Items the station hands over for one purchase: a pack of bolts, otherwise one. */
    public int perPurchase() {
        return perPurchase;
    }

    public static Optional<Consumable> byItemId(Identifier id) {
        return Arrays.stream(values())
                .filter(consumable -> consumable.itemId.equals(id))
                .findFirst();
    }
}
