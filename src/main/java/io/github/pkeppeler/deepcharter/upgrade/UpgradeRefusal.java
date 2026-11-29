package io.github.pkeppeler.deepcharter.upgrade;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.network.chat.Component;

/** Why the upgrade terminal refused a purchase. A refusal changes nothing. The account's own refusals are {@code CharterRefusal}. */
public enum UpgradeRefusal {
    /** The request names no track, a track that does not exist, or a tier that track has no part of. */
    BAD_REQUEST,
    /** None of the player's charter's pods is parked at the terminal, and no other pod either. */
    NO_POD,
    /** A pod is parked at the terminal, but none of the player's charter's. */
    NOT_YOUR_POD,
    /** The pod has no owner, so a part in it would be void and a refill would repair it. */
    NOT_REGISTERED,
    /** The world's saved serials are of a version this build cannot read, so no part can be minted. */
    SERIALS_UNREADABLE,
    /** The pod has a part of this track that is as good or better, and works for the charter. */
    NOT_AN_UPGRADE,
    /** The part's first tier is crafted, not sold (SPEC section 7, ADR 0053). */
    CRAFTED,
    /** The tier is above the pod's chassis cap, so it would do nothing more in this pod (#1672). */
    OVER_CAP,
    /** The pod lacks the tier below of the charter's: tiers are bought in order, over the crafted tier 1 (#1610). */
    SKIPS_TIER;

    public String translationKey() {
        return "deepcharter.upgrade.refusal." + name().toLowerCase(Locale.ROOT);
    }

    /** The plain line, for a refusal that needs no part named; {@link #message(ComponentTrack, int, int)} names it. */
    public Component message() {
        return Component.translatable(translationKey());
    }

    /**
     * The line for a refusal of {@code tier} of {@code track} to a pod whose chassis caps parts at {@code cap}: the cap
     * and the smallest shipped chassis that takes the tier for {@link #OVER_CAP}, the part to fit or buy first for
     * {@link #SKIPS_TIER}, and the plain line for the rest.
     */
    public Component message(ComponentTrack track, int tier, int cap) {
        return switch (this) {
            case OVER_CAP ->
                Chassis.all().stream()
                        .filter(chassis -> chassis.tierCap() >= tier)
                        .min(Comparator.comparingInt(Chassis::tierCap))
                        .map(chassis -> Component.translatable(
                                translationKey(), cap, tier, Component.translatable(chassisKey(chassis))))
                        .orElseGet(() -> Component.translatable(translationKey() + ".none", cap, tier));
            case SKIPS_TIER ->
                tier == 2
                        ? Component.translatable(
                                translationKey() + ".unit",
                                Component.translatable(PartUnits.unit(track).getDescriptionId()))
                        : Component.translatable(translationKey(), tier - 1);
            case BAD_REQUEST, NO_POD, NOT_YOUR_POD, NOT_REGISTERED, SERIALS_UNREADABLE, NOT_AN_UPGRADE, CRAFTED ->
                message();
        };
    }

    /** The lang key of a chassis' name, such as {@code deepcharter.chassis.prospector}. */
    public static String chassisKey(Chassis chassis) {
        return "deepcharter.chassis." + chassis.id();
    }

    /**
     * Why the terminal does not sell {@code tier} of {@code track} to a pod whose part of the track, counting for the
     * buying charter, is of {@code held} (0 for the stock part, none, or a void part of another charter) on a chassis
     * that caps parts at {@code cap}; empty when it sells it. The one place the rule lives: {@link UpgradeTerminal#buy}
     * decides by it and the screen shows by it. The tier is a real one of the track.
     */
    public static Optional<UpgradeRefusal> of(ComponentTrack track, int tier, int held, int cap) {
        track.requirePartTier(tier);
        if (tier == 1) {
            return Optional.of(CRAFTED);
        }
        if (held >= tier) {
            return Optional.of(NOT_AN_UPGRADE);
        }
        if (tier > cap) {
            return Optional.of(OVER_CAP);
        }
        if (held < tier - 1) {
            return Optional.of(SKIPS_TIER);
        }
        return Optional.empty();
    }
}
