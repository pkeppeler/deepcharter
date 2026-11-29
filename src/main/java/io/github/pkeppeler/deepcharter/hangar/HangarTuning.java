package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.Identifier;

/**
 * Tunables for the hangar feature, read as {@code HangarTuning.DEFAULT.thing()}. Money is in dollars, and every price is
 * invented; the SPEC (section 7) says only "a modest fee". Why each is what it is (EconomyAffordabilityTest has the income):
 * <ul>
 * <li>A crafted Mole pays no fee: its price is the four parts ({@link HangarParts}), and each member has one (ADR
 * 0117).
 * <li>A Mole wreck's restore, $100 and no catalyst: the Mole is exempt from the catalyst rule (SPEC section 4, #1609), so a
 * crew that loses its Mole before layer 2 can always restore it.
 * <li>The Prospector's restore, $2,500 and 1 Einsteinium (the user's price, #1679): about eight layer 2 runs of a Mole with
 * tier 2 parts, the onboarding's last and dearest buy. A Mole finds about one Einsteinium in a hundred runs, so each wreck bay's
 * locker holds the one its Prospector needs ({@code loot_table/chests/wreck_locker.json}).
 * <li>A write-off, $2,000: with no catalyst, so a member who cannot reach a Mole's wreck pays twenty Mole restores, and no
 * member writes a wreck off to skip the way home. It takes one in-game day, so a free place never comes sooner than a rescue
 * could.
 * </ul>
 *
 * @param restoreCosts      what the hangar charges to restore a wreck, by chassis id
 * @param wreckRadius       the hangar restores the nearest wreck this many blocks from the console, at most
 * @param bayRadius         a new Mole stands in a free place in the bay, this many blocks from the hangar anchor at most
 * @param slotGap           the places of the bay are a pod's bore width plus this many blocks apart, so two parked pods of any chassis leave a block between them
 * @param writeOffCost     what filing a write-off at the console costs, in dollars
 * @param writeOffTicks    the game ticks from filing a write-off to its taking effect: one in-game day
 */
public record HangarTuning(
        Map<String, RestoreCost> restoreCosts,
        double wreckRadius,
        int bayRadius,
        int slotGap,
        long writeOffCost,
        long writeOffTicks) {
    public static final HangarTuning DEFAULT = new HangarTuning(
            Map.of(
                    "mole",
                    new RestoreCost(100, Optional.empty(), Optional.empty()),
                    "prospector",
                    new RestoreCost(
                            2_500,
                            Optional.of(new Catalyst(OreType.EINSTEINIUM, 1)),
                            Optional.of(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t17")))),
            24,
            6,
            1,
            2_000,
            24_000);

    /** The dollars that restoring a wreck takes, the rare ore it uses up from the pack if any, and the transmission it fires, if any. */
    public record RestoreCost(long money, Optional<Catalyst> catalyst, Optional<Identifier> transmission) {}

    /** A rare ore that a restore uses up from the restoring player's pack: {@code count} of {@code ore}, at least one. */
    public record Catalyst(OreType ore, int count) {
        public Catalyst {
            if (count < 1) {
                throw new IllegalArgumentException("a catalyst takes at least 1 ore, got " + count);
            }
        }
    }

    public HangarTuning {
        restoreCosts = Map.copyOf(restoreCosts);
        if (writeOffTicks <= 0) {
            throw new IllegalArgumentException("a write-off needs a positive wait, got " + writeOffTicks);
        }
    }

    /** What restoring a wreck of {@code chassis} costs. A chassis with no price is a bug, so it throws. */
    public RestoreCost restoreCost(Chassis chassis) {
        RestoreCost cost = restoreCosts.get(chassis.id());
        if (cost == null) {
            throw new IllegalArgumentException("no restore price for chassis " + chassis.id());
        }
        return cost;
    }
}
