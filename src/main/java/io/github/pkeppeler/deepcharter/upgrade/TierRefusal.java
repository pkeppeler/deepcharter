package io.github.pkeppeler.deepcharter.upgrade;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.network.chat.Component;

/**
 * Why the upgrade terminal does not sell a tier of a track to a pod: the tier rules (#1672, #1610), which {@link
 * UpgradeTerminal#buy} decides by and the screen draws by, so the two cannot disagree. It carries what its line names,
 * so the line always has its arguments.
 *
 * @param kind  which rule refused it
 * @param track the track
 * @param tier  the tier asked for
 * @param cap   the best tier the pod's chassis works a part at
 */
public record TierRefusal(Kind kind, ComponentTrack track, int tier, int cap) {
    /** The rules, in the order {@link #of} checks them. */
    public enum Kind {
        /** Tier 1 of a {@link ComponentTrack#crafted} track is a crafted unit, not sold (SPEC section 7, ADR 0053). */
        CRAFTED,
        /** The pod has the charter's part of this tier or a better one. */
        NOT_AN_UPGRADE,
        /** The tier is above the pod's chassis cap, so it would do nothing more in this pod (#1672). */
        OVER_CAP,
        /** The pod lacks the charter's tier below: tiers are bought in order, over the crafted tier 1 (#1610). */
        SKIPS_TIER;

        /** The refusal line's lang key, {@code deepcharter.upgrade.refusal.<kind>}. */
        public String translationKey() {
            return "deepcharter.upgrade.refusal." + name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * Why the terminal does not sell {@code tier} of {@code track} to a pod whose part of the track stamped for the
     * buying charter is of {@code held} (0 for the stock part, none, or a void part of another charter) on a chassis
     * that caps parts at {@code cap}; empty when it sells it. The tier is a real one of the track.
     */
    public static Optional<TierRefusal> of(ComponentTrack track, int tier, int held, int cap) {
        track.requirePartTier(tier);
        Kind kind;
        if (tier < track.firstSoldTier()) {
            kind = Kind.CRAFTED;
        } else if (held >= tier) {
            kind = Kind.NOT_AN_UPGRADE;
        } else if (tier > cap) {
            kind = Kind.OVER_CAP;
        } else if (held < tier - 1) {
            kind = Kind.SKIPS_TIER;
        } else {
            return Optional.empty();
        }
        return Optional.of(new TierRefusal(kind, track, tier, cap));
    }

    /**
     * The line the player reads: the cap and the smallest shipped chassis that takes the tier for {@link
     * Kind#OVER_CAP}, the tier to buy or the unit to craft first for {@link Kind#SKIPS_TIER}.
     */
    public Component message() {
        String key = kind.translationKey();
        return switch (kind) {
            case CRAFTED, NOT_AN_UPGRADE -> Component.translatable(key);
            case OVER_CAP ->
                Chassis.smallestTaking(tier)
                        .map(chassis -> Component.translatable(key, cap, tier, chassisName(chassis)))
                        .orElseGet(() -> Component.translatable(key + ".none", cap, tier));
            case SKIPS_TIER ->
                tier == 2
                        ? Component.translatable(
                                key + ".unit",
                                Component.translatable(PartUnits.unit(track).getDescriptionId()))
                        : Component.translatable(key, tier - 1);
        };
    }

    /** A chassis' name, such as "Prospector". */
    public static Component chassisName(Chassis chassis) {
        return Component.translatable(chassisKey(chassis));
    }

    /** The lang key of a chassis' name, {@code deepcharter.chassis.<id>}; a test pins one for each shipped chassis. */
    public static String chassisKey(Chassis chassis) {
        return "deepcharter.chassis." + chassis.id();
    }
}
