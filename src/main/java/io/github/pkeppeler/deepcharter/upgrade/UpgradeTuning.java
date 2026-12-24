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
 * @param engineSpeeds    the drive speed with each engine tier, in times the stock engine's. A table of its own (#2267):
 *                        what an engine lifts grows much faster than a pod should drive
 * @param oreWeightShares the share of its weight that ore in each cargo bay tier puts on the rotor (#2267). Deep ore is
 *                        so heavy that no pod fills a big bay with it, so from tier 3 the bay's frame bears a part
 */
public record UpgradeTuning(
        Map<ComponentTrack, Tiers> tracks, double tradeInShare, List<Float> engineSpeeds, List<Float> oreWeightShares) {
    public static final UpgradeTuning DEFAULT = new UpgradeTuning(
            defaultTracks(),
            0.25,
            List.of(1f, 1.0667f, 1.1333f, 1.2f, 1.2667f, 1.3333f, 1.4f),
            List.of(1f, 1f, 1f, 0.85f, 0.7f, 0.6f));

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
        engineSpeeds = List.copyOf(engineSpeeds);
        oreWeightShares = List.copyOf(oreWeightShares);
        if (engineSpeeds.size() != ComponentTrack.ENGINE.maxTier() + 1
                || oreWeightShares.size() != ComponentTrack.CARGO_BAY.maxTier() + 1) {
            throw new IllegalArgumentException("each engine tier needs a speed and each cargo bay tier a weight share");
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

    /** The dollars a part of this tier costs; the stock part is free, and a find set's reward is not sold. */
    public long price(ComponentTrack track, int tier) {
        return tiers(track).prices().get(requireTier(track, tier));
    }

    /**
     * What the terminal takes off the price of a new part for the part of {@code oldTier} it trades in (#1661): {@link
     * #tradeInShare} of the old part's price, rounded down.
     */
    public long tradeInCredit(ComponentTrack track, int oldTier) {
        return (long) Math.floor(price(track, oldTier) * tradeInShare);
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

    /** The drive speed with an engine of {@code tier}, in times the stock engine's. */
    public float engineSpeed(int tier) {
        return engineSpeeds.get(requireTier(ComponentTrack.ENGINE, tier));
    }

    /** The share of its weight that ore in a cargo bay of {@code tier} puts on the rotor: 1 for all of it. */
    public float oreWeightShare(int tier) {
        return oreWeightShares.get(requireTier(ComponentTrack.CARGO_BAY, tier));
    }

    private static int requireTier(ComponentTrack track, int tier) {
        if (tier < 0 || tier > track.maxTier()) {
            throw new IllegalArgumentException(
                    "track " + track.id() + " has tiers 0 to " + track.maxTier() + ", got " + tier);
        }
        return tier;
    }

    /**
     * Trial values of #2267, not agreed yet: each price and effect here is what the balance model needs to keep the hard
     * ranges of balance/limits.txt. The scanner's and the map parts' prices are the user's (#2264). The notes on single
     * tracks below still give the reasons of the older prices.
     *
     * <p>The prices were the original's dollars times 1/4 (SPEC section 4: "scaled to fit"). Every tier is sold, tier 1
     * at what it cost before it was a crafted unit (#2195). The exception is the scanner's: at $100 it costs less than
     * the first haul of a stock Mole in layer 1 (about $123, EconomyAffordabilityTest), so the first sale always buys
     * something. Each tier up costs about the 2.5 to 5 times the one below that the original's ladder has. The tiers
     * beyond what layers 1 and 2 pay for keep that ladder, and are for the M3 play-test to tune.
     */
    private static Map<ComponentTrack, Tiers> defaultTracks() {
        Map<ComponentTrack, Tiers> tracks = new EnumMap<>(ComponentTrack.class);
        tracks.put(
                ComponentTrack.DRILL,
                new Tiers(
                        List.of(2f, 2.8f, 4f, 5.3f, 7.4f, 9.9f, 12.6f),
                        List.of(0L, 400L, 1300L, 4000L, 13000L, 50000L, 200000L)));
        tracks.put(
                ComponentTrack.HULL,
                new Tiers(
                        List.of(10f, 18f, 35f, 75f, 140f, 220f, 330f),
                        List.of(0L, 500L, 1000L, 4200L, 14000L, 55000L, 220000L)));
        tracks.put(
                ComponentTrack.ENGINE,
                new Tiers(
                        List.of(150f, 195f, 270f, 360f, 480f, 600f, 750f),
                        List.of(0L, 600L, 1400L, 4500L, 15000L, 60000L, 240000L)));
        tracks.put(
                ComponentTrack.FUEL_TANK,
                new Tiers(
                        List.of(10f, 13f, 17f, 25f, 36f, 50f, 70f),
                        List.of(0L, 500L, 1100L, 3800L, 12000L, 45000L, 180000L)));
        tracks.put(
                ComponentTrack.RADIATOR,
                new Tiers(
                        List.of(1.0f, 0.9f, 0.75f, 0.6f, 0.4f, 0.2f),
                        List.of(0L, 1000L, 2500L, 6000L, 24000L, 90000L)));
        tracks.put(
                ComponentTrack.CARGO_BAY,
                new Tiers(List.of(7f, 10f, 14f, 20f, 28f, 40f), List.of(0L, 200L, 1600L, 3500L, 12000L, 50000L)));
        // Invented: the original has no scanner and no lights. The scanner's tier 1 is the first buy (#2195): $100,
        // under one first haul. Tier 2, $500, is the thermal tier that marks lava (#300): priced with the other tier 2
        // parts, it takes two runs in layer 2 at most (EconomyAffordabilityTest), and a Mole can fit it. Lights are
        // the cheaper part, a quarter of the first guess. The scanner's value is its tier number: what each tier sees
        // is ScannerTuning's areas (#1507). Tier 5 takes the standard ladder's next price.
        tracks.put(
                ComponentTrack.SCANNER,
                new Tiers(List.of(0f, 1f, 2f, 3f, 4f, 5f), List.of(0L, 100L, 500L, 1250L, 5000L, 25000L)));
        tracks.put(
                ComponentTrack.LIGHTS, new Tiers(List.of(0f, 6f, 9f, 12f, 15f), List.of(0L, 125L, 700L, 2200L, 7000L)));
        // Invented (#313): the original keeps no stone. The hopper is SPEC section 7's "keep stone" upgrade, as a bay
        // for spoil. One tier, 1 for "fitted"; $100 is about one early run of a stock Mole in layer 1, so it is bought
        // before Deep Claim, where lava starts.
        tracks.put(ComponentTrack.SPOIL_HOPPER, new Tiers(List.of(0f, 1f), List.of(0L, 100L)));
        // Invented (#339): the liner has no stock part. Its value is the tier number; what each tier does is in
        // PodLinerTuning. Both tiers fit a Mole (cap 2). A layer 2 buy each (EconomyAffordabilityTest).
        tracks.put(ComponentTrack.LINER, new Tiers(List.of(0f, 1f, 2f), List.of(0L, 900L, 2000L)));
        // Invented (#373): the seep sounder has no stock part. Its value is the tier number; what each tier does is in
        // PodSounderTuning. Both tiers fit a Mole (cap 2). Tier 1 is about a layer 2 run.
        tracks.put(ComponentTrack.SOUNDER, new Tiers(List.of(0f, 1f, 2f), List.of(0L, 800L, 2000L)));
        // Invented (#378): the breach brace has no stock part. One tier, 1 for "fitted"; what it does is in
        // PodBraceTuning. $200 is two stock layer-1 runs, and the crust it answers ends layer 1.
        tracks.put(ComponentTrack.BRACE, new Tiers(List.of(0f, 1f), List.of(0L, 400L)));
        // Invented (#482, #712): the heat shield has no stock part. Its value is the tier number; what each tier does
        // is in PodHeatShieldTuning. Tier 2, the best a Mole takes, is priced with the other tier 3 parts and tier 3, a
        // Prospector's, at $2,500: two layer 2 runs of a Prospector with tier 3 parts, about two Prospector
        // restores (EconomyAffordabilityTest).
        tracks.put(ComponentTrack.HEAT_SHIELD, new Tiers(List.of(0f, 1f, 2f, 3f), List.of(0L, 1500L, 3000L, 6000L)));
        // Invented (#1666): the coolant system has no stock part. Its value is the tier number; what each tier does is
        // in PodCoolantTuning, and its canisters are the pump's. Tier 1 is a Deep Claim buy like the sounder; tiers 2
        // and 3 take the standard ladder's $500 and $1,250 (EconomyAffordabilityTest).
        tracks.put(ComponentTrack.COOLANT, new Tiers(List.of(0f, 1f, 2f, 3f), List.of(0L, 800L, 1600L, 3500L)));
        // Invented (#502): every pod ships with the stock console (tier 0). Its value is the share of the signal
        // decay's distance from the floor that is left (SignalDecayTuning): 1 is the stock reach, 0 is none, so the top
        // tier is immune and a Mole (cap 2) cannot reach it. Tiers 2 ($500) and 3 ($1,250) are priced with the other
        // parts' tiers 2 and 3.
        tracks.put(ComponentTrack.CONSOLE, new Tiers(List.of(1f, 0.6f, 0.3f, 0f), List.of(0L, 500L, 1200L, 3000L)));
        // Invented (#1676): the wreck locator has no stock part. Its value is the tier number; each tier's reach and
        // what it finds are in WreckTuning. Tier 2, which finds any charter's wreck, is $750, between the tier 2
        // scanner ($500) and the sounder's tier 2 ($1,000): one salvaged hold pays it back.
        tracks.put(ComponentTrack.LOCATOR, new Tiers(List.of(0f, 1f, 2f), List.of(0L, 400L, 1500L)));
        // Invented (#1028): the passive listener has no stock part, one tier, 1 for "fitted"; what it hears is in
        // ListeningTuning. It is a layer 3 buy for a Prospector crew, so its price is held by
        // EconomyAffordabilityTest to a band of the run of a Prospector with tier 3 parts, the pod that has the
        // navigator seat it needs.
        tracks.put(ComponentTrack.LISTENER, new Tiers(List.of(0f, 1f), List.of(0L, 4500L)));
        // The find set rewards (#1878): one tier each, 1 for "fitted"; what they do is in FindSetTuning. No terminal
        // sells them.
        tracks.put(ComponentTrack.STRONGBOX, new Tiers(List.of(0f, 1f), List.of(0L, 0L)));
        tracks.put(ComponentTrack.FOSSIL_SENSOR, new Tiers(List.of(0f, 1f), List.of(0L, 0L)));
        // Invented (#1275): the return gauge has no stock part. Its value is the tier number; what each does is in
        // ReturnGauge. Tier 1, $500, is priced with the other tier 2 parts, a layer 2 buy, where a climb home first
        // takes a real share of the tank; tier 2, the chime, takes the standard ladder's next price. Both fit a Mole
        // (cap 2).
        tracks.put(ComponentTrack.RETURN_GAUGE, new Tiers(List.of(0f, 1f, 2f), List.of(0L, 700L, 1700L)));
        // Invented (#2264, the user's prices of 2026-12-23, first guesses): the map parts have no stock part, one tier
        // each, 1 for "fitted"; what each shows is in MapFeatures. Map memory is a layer 1 buy, and the two over it are
        // layer 2 ones (balance/snapshot.txt).
        tracks.put(ComponentTrack.MAP_MEMORY, new Tiers(List.of(0f, 1f), List.of(0L, 250L)));
        tracks.put(ComponentTrack.MAP_ABOVE, new Tiers(List.of(0f, 1f), List.of(0L, 750L)));
        tracks.put(ComponentTrack.MAP_OUTLINES, new Tiers(List.of(0f, 1f), List.of(0L, 1000L)));
        return tracks;
    }
}
