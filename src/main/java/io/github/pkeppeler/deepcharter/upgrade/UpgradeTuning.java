package io.github.pkeppeler.deepcharter.upgrade;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Tunables for the upgrade feature, read as {@code UpgradeTuning.DEFAULT.thing()}.
 *
 * @param tracks       for each {@link ComponentTrack}, what each tier is worth and costs
 * @param tradeInShare the share of the old part's worth a purchase takes off the new part's price, for the part it
 *                     trades in (#1661: a quarter, the user's call of 2026-11-28, so trading in is not pure loss)
 * @param craftedWorth for each {@link ComponentTrack#crafted} track, what its crafted tier 1 is worth in a trade-in, in
 *                     dollars: it has no price, since it is not sold, so this stands in for one
 */
public record UpgradeTuning(
        Map<ComponentTrack, Tiers> tracks, double tradeInShare, Map<ComponentTrack, Long> craftedWorth) {
    public static final UpgradeTuning DEFAULT = new UpgradeTuning(defaultTracks(), 0.25, defaultCraftedWorth());

    /**
     * One track's table, with one entry for each tier from 0 (stock) up. {@code values} are the original's reference
     * numbers where it has them (drill speed, hull points, engine power, tank litres, radiator damage multiplier, bay
     * slots) and invented ones for the scanner (a multiplier of the stock scanner area, 0 for none) and the lights (a
     * light level, 0 for none). {@code prices} are dollars, scaled to what a run earns (see {@link #defaultTracks}).
     */
    public record Tiers(List<Float> values, List<Long> prices) {
        public Tiers {
            values = List.copyOf(values);
            prices = List.copyOf(prices);
            if (values.size() != prices.size()) {
                throw new IllegalArgumentException("a track needs one price for each tier value, got " + values.size()
                        + " values and " + prices.size() + " prices");
            }
        }
    }

    public UpgradeTuning {
        tracks = Map.copyOf(tracks);
        craftedWorth = Map.copyOf(craftedWorth);
        for (ComponentTrack track : ComponentTrack.values()) {
            Long worth = craftedWorth.get(track);
            if (track.crafted() && (worth == null || worth < 0)) {
                throw new IllegalArgumentException("track " + track.id() + " needs a crafted worth of 0 or more");
            }
            if (!track.crafted() && worth != null) {
                throw new IllegalArgumentException(
                        "track " + track.id() + " is sold, so its tier 1 has a price, not a crafted worth");
            }
        }
        if (!(tradeInShare >= 0 && tradeInShare < 1)) {
            throw new IllegalArgumentException(
                    "a trade-in takes 0 up to under 1 of the old price, got " + tradeInShare);
        }
        for (ComponentTrack track : ComponentTrack.values()) {
            Tiers tiers = tracks.get(track);
            if (tiers == null || tiers.values().size() != track.maxTier() + 1) {
                throw new IllegalArgumentException("track " + track.id() + " needs a table of " + (track.maxTier() + 1)
                        + " tiers, tier 0 included");
            }
        }
    }

    private Tiers tiers(ComponentTrack track) {
        return Objects.requireNonNull(
                tracks.get(track), () -> "track " + track.id() + " has no table; the constructor checks every track");
    }

    /** The track's number at {@code tier}; tier 0 is the stock part. */
    public float value(ComponentTrack track, int tier) {
        return tiers(track).values().get(requireTier(track, tier));
    }

    /** The dollars a part of this tier costs in the original; the stock part is free. */
    public long price(ComponentTrack track, int tier) {
        return tiers(track).prices().get(requireTier(track, tier));
    }

    /**
     * What a part of {@code tier} is worth in a trade-in: its price, or for the crafted tier 1, which is not sold, its
     * {@link #craftedWorth}. Tier 0 (the stock part or none) is worth nothing.
     */
    public long worth(ComponentTrack track, int tier) {
        if (tier == 1 && track.crafted()) {
            return Objects.requireNonNull(
                    craftedWorth.get(track), () -> "track " + track.id() + " has no crafted worth");
        }
        return price(track, tier);
    }

    /**
     * What the terminal takes off the price of a new part for the part of {@code oldTier} it trades in (#1661): {@link
     * #tradeInShare} of the old part's {@link #worth}, rounded down.
     */
    public long tradeInCredit(ComponentTrack track, int oldTier) {
        return (long) Math.floor(worth(track, oldTier) * tradeInShare);
    }

    /** What a part of {@code tier} costs over a part of {@code oldTier} of the charter's, which it trades in. */
    public long priceOver(ComponentTrack track, int tier, int oldTier) {
        return price(track, tier) - tradeInCredit(track, oldTier);
    }

    /** True when every pod has a stock part of {@code track} (tier 0); the scanner, lights and hazards have none. */
    public boolean hasStock(ComponentTrack track) {
        return value(track, 0) > 0f;
    }

    /** How much the track's number at {@code tier} is worth against the stock part's: 1 for tier 0, 1.4 for a part 40% better. */
    public float ratio(ComponentTrack track, int tier) {
        float stock = value(track, 0);
        if (!(stock > 0f)) {
            throw new IllegalArgumentException("track " + track.id() + " has no stock part to compare with");
        }
        return value(track, tier) / stock;
    }

    private static int requireTier(ComponentTrack track, int tier) {
        if (tier < 0 || tier > track.maxTier()) {
            throw new IllegalArgumentException(
                    "track " + track.id() + " has tiers 0 to " + track.maxTier() + ", got " + tier);
        }
        return tier;
    }

    /**
     * What each crafted tier 1 stands for in dollars: the price it had before it was crafted (#483, #536), which its
     * recipe's minutes are tuned to (FirstTierPartsCostTest), and for the wreck locator, crafted from the bootstrap's
     * metal like the scanner, the scanner's. A trade-in takes a quarter of it, about $50 off a tier 2 (#1661).
     */
    private static Map<ComponentTrack, Long> defaultCraftedWorth() {
        Map<ComponentTrack, Long> worth = new EnumMap<>(ComponentTrack.class);
        for (ComponentTrack track : List.of(
                ComponentTrack.DRILL,
                ComponentTrack.HULL,
                ComponentTrack.ENGINE,
                ComponentTrack.FUEL_TANK,
                ComponentTrack.CARGO_BAY,
                ComponentTrack.SCANNER,
                ComponentTrack.BRACE,
                ComponentTrack.CONSOLE,
                ComponentTrack.LOCATOR)) {
            worth.put(track, 200L);
        }
        worth.put(ComponentTrack.RADIATOR, 500L);
        worth.put(ComponentTrack.LIGHTS, 125L);
        worth.put(ComponentTrack.SPOIL_HOPPER, 100L);
        worth.put(ComponentTrack.LINER, 500L);
        worth.put(ComponentTrack.SOUNDER, 400L);
        worth.put(ComponentTrack.HEAT_SHIELD, 750L);
        worth.put(ComponentTrack.COOLANT, 400L);
        // The find set rewards (#1878) are no shop's: nothing pays for them, and a part of one tier is never traded in.
        worth.put(ComponentTrack.STRONGBOX, 0L);
        worth.put(ComponentTrack.FOSSIL_SENSOR, 0L);
        return worth;
    }

    /**
     * The prices are the original's dollars times 1/4 (SPEC section 4: "scaled to fit"). A stock Mole's early run in layer 1
     * nets about $115 and one in layer 2, with tier 2 parts, about $400 (EconomyAffordabilityTest), so a tier 1 part is two runs
     * away and each tier up costs about the 2.5 to 5 times the one below that the original's ladder has. The tiers beyond
     * what layers 1 and 2 pay for keep that ladder, and are for the M3 play-test to tune.
     */
    private static Map<ComponentTrack, Tiers> defaultTracks() {
        Map<ComponentTrack, Tiers> tracks = new EnumMap<>(ComponentTrack.class);
        // Tier 1 of every track is a crafted unit fitted by use (#483, #536, ADR 0048, ADR 0053), so its price is 0 and
        // the terminal does not sell it. The old tier 1 price
        // is what the recipe's minutes are tuned to (FirstTierPartsCostTest): $200 here ($500 for the radiator), $125
        // lights, $100 hopper, $500 liner, $400 sounder,
        // $200 brace, $750 heat shield. Tier 2 is still the standard ladder's $500.
        List<Long> standardPrices = List.of(0L, 0L, 500L, 1250L, 5000L, 25000L, 125000L);
        tracks.put(ComponentTrack.DRILL, new Tiers(List.of(2f, 2.8f, 4f, 5f, 7f, 9.5f, 12f), standardPrices));
        tracks.put(ComponentTrack.HULL, new Tiers(List.of(10f, 17f, 30f, 50f, 80f, 120f, 180f), standardPrices));
        tracks.put(ComponentTrack.ENGINE, new Tiers(List.of(150f, 160f, 170f, 180f, 190f, 200f, 210f), standardPrices));
        tracks.put(ComponentTrack.FUEL_TANK, new Tiers(List.of(10f, 13f, 17f, 22f, 30f, 45f, 65f), standardPrices));
        tracks.put(
                ComponentTrack.RADIATOR,
                new Tiers(
                        List.of(1.0f, 0.9f, 0.75f, 0.6f, 0.4f, 0.2f), List.of(0L, 0L, 1250L, 5000L, 25000L, 125000L)));
        tracks.put(
                ComponentTrack.CARGO_BAY,
                new Tiers(List.of(7f, 15f, 25f, 40f, 70f, 120f), List.of(0L, 0L, 500L, 1250L, 5000L, 25000L)));
        // The prices quoted in the comments below are the tier 1 prices before #536, now 0: tier 1 of each is a crafted
        // unit, tuned to the minutes that price took to earn.
        // Invented: the original has no scanner and no lights. The scanner's tier 1 is crafted from the bootstrap's
        // metal (#483, ADR 0048), so its
        // price is 0 and the terminal does not sell it; the tiers above it take the standard ladder. Tier 2, $500, is
        // the thermal tier that marks lava
        // (#300): priced with the other tier 2 parts, it takes two runs in layer 2 at most (EconomyAffordabilityTest),
        // and a Mole can fit it. Lights are the
        // cheaper part, a quarter of the first guess. The scanner's value is its tier number: what each tier sees is
        // ScannerTuning's areas (#1507). Tier 5 takes the standard ladder's next price.
        tracks.put(
                ComponentTrack.SCANNER,
                new Tiers(List.of(0f, 1f, 2f, 3f, 4f, 5f), List.of(0L, 0L, 500L, 1250L, 5000L, 25000L)));
        tracks.put(
                ComponentTrack.LIGHTS, new Tiers(List.of(0f, 6f, 9f, 12f, 15f), List.of(0L, 0L, 375L, 1250L, 3750L)));
        // Invented (#313): the original keeps no stone. The hopper is SPEC section 7's "keep stone" upgrade, as a bay
        // for spoil. One tier, 1 for
        // "fitted"; $100 is one early run of a stock Mole in layer 1 (EconomyAffordabilityTest), so it is bought before
        // Deep Claim, where lava starts.
        tracks.put(ComponentTrack.SPOIL_HOPPER, new Tiers(List.of(0f, 1f), List.of(0L, 0L)));
        // Invented (#339): the liner has no stock part. Its value is the tier number; what each tier does is in
        // PodLinerTuning. Both tiers fit a Mole (cap 2).
        // Tier 1 is priced with the other tier 2 parts, tier 2 a little under the tier 3 parts: a layer 2 buy
        // each (EconomyAffordabilityTest).
        tracks.put(ComponentTrack.LINER, new Tiers(List.of(0f, 1f, 2f), List.of(0L, 0L, 1000L)));
        // Invented (#373): the seep sounder has no stock part. Its value is the tier number; what each tier does is in
        // PodSounderTuning. Both tiers fit a Mole (cap 2).
        // Tier 1 is $400, two layer 2 runs, and tier 2 is $1,000, as the liner's tier 2 (EconomyAffordabilityTest).
        tracks.put(ComponentTrack.SOUNDER, new Tiers(List.of(0f, 1f, 2f), List.of(0L, 0L, 1000L)));
        // Invented (#378): the breach brace has no stock part. One tier, 1 for "fitted"; what it does is in
        // PodBraceTuning. $200 is two stock layer-1 runs,
        // and the crust it answers ends layer 1 (EconomyAffordabilityTest).
        tracks.put(ComponentTrack.BRACE, new Tiers(List.of(0f, 1f), List.of(0L, 0L)));
        // Invented (#482, #712): the heat shield has no stock part. Its value is the tier number; what each tier does
        // is in PodHeatShieldTuning. Tier 1 is crafted (FirstTierPartsCostTest, the old $750). Tier 2, the best a Mole
        // takes, is priced with the other tier 3 parts and tier 3, a Prospector's, at $2,500: two layer 2 runs of
        // a Prospector
        // with tier 3 parts, about two Prospector restores (EconomyAffordabilityTest).
        tracks.put(ComponentTrack.HEAT_SHIELD, new Tiers(List.of(0f, 1f, 2f, 3f), List.of(0L, 0L, 1250L, 2500L)));
        // Invented (#1666): the coolant system has no stock part. Its value is the tier number; what each tier does is
        // in PodCoolantTuning, and its canisters are the pump's. Tier 1 is crafted (worth $400, a Deep Claim buy like
        // the sounder); tiers 2 and 3 take the standard ladder's $500 and $1,250 (EconomyAffordabilityTest).
        tracks.put(ComponentTrack.COOLANT, new Tiers(List.of(0f, 1f, 2f, 3f), List.of(0L, 0L, 500L, 1250L)));
        // Invented (#502): every pod ships with the stock console (tier 0). Its value is the share of the signal
        // decay's distance from the floor that is left
        // (SignalDecayTuning): 1 is the stock reach, 0 is none, so the top tier is immune and a Mole (cap 2) cannot
        // reach it. Tier 1 is a crafted unit
        // (FirstTierPartsCostTest prices it against the old $200: two stock layer 1 runs); tiers 2 ($500) and 3
        // ($1,250) are priced with the other parts' tiers 2 and 3.
        tracks.put(ComponentTrack.CONSOLE, new Tiers(List.of(1f, 0.6f, 0.3f, 0f), List.of(0L, 0L, 500L, 1250L)));
        // Invented (#1676): the wreck locator has no stock part. Its value is the tier number; each tier's reach and
        // what it finds are in WreckTuning. Tier 1 is crafted; tier 2, which finds any charter's wreck, is $750,
        // between the tier 2 scanner ($500) and the sounder's tier 2 ($1,000): one salvaged hold pays it back.
        tracks.put(ComponentTrack.LOCATOR, new Tiers(List.of(0f, 1f, 2f), List.of(0L, 0L, 750L)));
        // Invented (#1028): the passive listener has no stock part, one tier, 1 for "fitted"; what it hears is in
        // ListeningTuning. It was the first track whose tier 1 is sold (the user's decision of 2026-12-04), and it is a
        // layer 3 buy for a Prospector crew, so its price is held by EconomyAffordabilityTest to a band of the run of a
        // Prospector with tier 3 parts, the pod that has the navigator seat it needs.
        tracks.put(ComponentTrack.LISTENER, new Tiers(List.of(0f, 1f), List.of(0L, 2500L)));
        // The find set rewards (#1878): one tier each, 1 for "fitted"; what they do is in FindSetTuning. No terminal
        // sells them.
        tracks.put(ComponentTrack.STRONGBOX, new Tiers(List.of(0f, 1f), List.of(0L, 0L)));
        tracks.put(ComponentTrack.FOSSIL_SENSOR, new Tiers(List.of(0f, 1f), List.of(0L, 0L)));
        // Invented (#1275): the return gauge has no stock part and no crafted tier, so tier 1 is sold. Its value is the
        // tier number; what each does is in ReturnGauge. Tier 1, $500, is priced with the other tier 2 parts, a layer
        // 2 buy, where a climb home first takes a real share of the tank; tier 2, the chime, takes the standard
        // ladder's next price. Both fit a Mole (cap 2).
        tracks.put(ComponentTrack.RETURN_GAUGE, new Tiers(List.of(0f, 1f, 2f), List.of(0L, 500L, 1250L)));
        return tracks;
    }
}
