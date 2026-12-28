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
 * @param cap   the best tier of the track that the pod's chassis works
 */
public record TierRefusal(Kind kind, ComponentTrack track, int tier, int cap) {
    /** The rules, in the order {@link #of} checks them. */
    public enum Kind {
        /** A find set's reward (#1878): no terminal sells it. */
        NOT_SOLD,
        /** The pod has the charter's part of this tier or a better one. */
        NOT_AN_UPGRADE,
        /** The tier is above the pod's chassis cap, so it would do nothing more in this pod (#1672). */
        OVER_CAP,
        /**
         * The pod lacks the charter's tier below: tiers are bought in order, the first over the stock part or none
         * (#1610).
         */
        SKIPS_TIER,
        /** The pod lacks the part this one works over ({@link ComponentTrack#needs}, #2264), so it would do nothing. */
        NEEDS_PART;

        /** The refusal line's lang key, {@code deepcharter.upgrade.refusal.<kind>}. */
        public String translationKey() {
            return "deepcharter.upgrade.refusal." + name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * Why the terminal does not sell {@code tier} of {@code track} to a pod whose part of the track stamped for the
     * buying charter is of {@code held} (0 for the stock part, none, or a void part of another charter) on a chassis
     * that caps the track at {@code cap}; empty when it sells it. The tier is a real one of the track.
     *
     * @param hasNeeded whether the pod has the charter's part that the track {@link ComponentTrack#needs}, true when it
     *                  needs none
     */
    public static Optional<TierRefusal> of(ComponentTrack track, int tier, int held, int cap, boolean hasNeeded) {
        track.requirePartTier(tier);
        Kind kind;
        if (track.source() == ComponentTrack.Source.FIND_SET) {
            kind = Kind.NOT_SOLD;
        } else if (held >= tier) {
            kind = Kind.NOT_AN_UPGRADE;
        } else if (tier > cap) {
            kind = Kind.OVER_CAP;
        } else if (held < tier - 1) {
            kind = Kind.SKIPS_TIER;
        } else if (!hasNeeded) {
            kind = Kind.NEEDS_PART;
        } else {
            return Optional.empty();
        }
        return Optional.of(new TierRefusal(kind, track, tier, cap));
    }

    /**
     * The line the player reads: the cap and the smallest shipped chassis that takes the tier for {@link
     * Kind#OVER_CAP}, the tier to buy first for {@link Kind#SKIPS_TIER}, and the
     * part to buy first for {@link Kind#NEEDS_PART}.
     */
    public Component message() {
        String key = kind.translationKey();
        return switch (kind) {
            case NOT_SOLD, NOT_AN_UPGRADE -> Component.translatable(key);
            case OVER_CAP ->
                Chassis.smallestTaking(track, tier)
                        .map(chassis -> Component.translatable(key, cap, tier, chassisName(chassis)))
                        .orElseGet(() -> Component.translatable(key + ".none", cap, tier));
            case SKIPS_TIER -> Component.translatable(key, tier - 1);
            case NEEDS_PART -> Component.translatable(key, needed(track));
        };
    }

    /** The name of the part {@code track} works over, as the terminal's track list writes it. */
    public static Component needed(ComponentTrack track) {
        ComponentTrack needs = track.needs()
                .orElseThrow(() -> new IllegalArgumentException("the " + track.id() + " part works over no other"));
        return Component.translatable("deepcharter.upgrade.track." + needs.id());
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
