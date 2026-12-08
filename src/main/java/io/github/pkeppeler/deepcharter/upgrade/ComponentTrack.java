package io.github.pkeppeler.deepcharter.upgrade;

import com.mojang.serialization.Codec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringRepresentable;

/**
 * The tracks of pod parts (SPEC section 7). Tier 0 of a track is the stock part every pod has, so a part item is
 * tier 1 or more. The scanner, lights, spoil hopper, liner, sounder, brace, heat shield, coolant system, wreck locator
 * and passive listener have no stock part: their tier 0 is "none".
 * Tier 1 of every track but one is a crafted unit fitted by use ({@link PartUnits}, ADR 0048 and ADR 0053), so the
 * upgrade terminal sells tier 2 and up, each over the tier below ({@link TierRefusal#of}, #1610). The passive listener
 * (#1028) is the exception: a shop part whose one tier the terminal sells ({@link #crafted}). The find set rewards
 * (#1878) are units no recipe makes and no terminal sells ({@link Source#FIND_SET}): a plinth or a vault gives them.
 * The return gauge (#1275) is the other shop part.
 */
public enum ComponentTrack implements StringRepresentable {
    DRILL("drill", 6),
    HULL("hull", 6),
    ENGINE("engine", 6),
    FUEL_TANK("fuel_tank", 6),
    RADIATOR("radiator", 5),
    CARGO_BAY("cargo_bay", 5),
    SCANNER("scanner", 5),
    LIGHTS("lights", 4),
    SPOIL_HOPPER("spoil_hopper", 1),
    LINER("liner", 2),
    SOUNDER("sounder", 2),
    BRACE("brace", 1),
    HEAT_SHIELD("heat_shield", 3),
    COOLANT("coolant", 3),
    CONSOLE("console", 3),
    LOCATOR("locator", 2),
    /**
     * The navigator's passive listening (#1028, {@code PodListening}): one tier, sold at the terminal, never crafted.
     */
    LISTENER("listener", 1),
    /**
     * The colony strongbox (#1878), the layer 2 find set's reward from the first colony's vault: four locked slots that
     * a Tally cannot reach and that go home when the pod wrecks ({@code PodStrongbox}). One tier, never sold or
     * crafted ({@link #source}).
     */
    STRONGBOX("strongbox", 1),
    /**
     * The fossil sensor (#1878), the layer 3 find set's reward from its plinth: with the passive listener fitted, it
     * shows what the listener hears on the scanner, with each creature's kind, and the listener hears farther. One
     * tier, never sold or crafted ({@link #source}).
     */
    FOSSIL_SENSOR("fossil_sensor", 1),
    /**
     * The return gauge (#1275, {@code ReturnGauge}): tier 1 marks on the fuel gauge the fuel the climb to the colony's
     * pad takes, tier 2 adds a chime as the tank nears that mark. Sold at the terminal from tier 1, never crafted.
     */
    RETURN_GAUGE("return_gauge", 2);

    public static final Codec<ComponentTrack> CODEC = StringRepresentable.fromEnum(ComponentTrack::values);
    public static final StreamCodec<ByteBuf, ComponentTrack> STREAM_CODEC =
            ByteBufCodecs.idMapper(ordinal -> values()[ordinal], ComponentTrack::ordinal);

    private final String id;
    private final int maxTier;

    ComponentTrack(String id, int maxTier) {
        this.id = id;
        this.maxTier = maxTier;
    }

    @Override
    public String getSerializedName() {
        return id;
    }

    public String id() {
        return id;
    }

    /** Where a part of the track's tier 1 comes from. */
    public enum Source {
        /** A crafted unit, fitted by use, which the terminal does not sell (ADR 0053). */
        CRAFTED,
        /** The upgrade terminal sells it (the passive listener, #1028). */
        SOLD,
        /** A find set pays it (#1878): a unit fitted by use, which no recipe makes and no terminal sells. */
        FIND_SET
    }

    /** Where a part of the track's tier 1 comes from: the user's decision of 2026-12-04 sells the listener's, #1028. */
    public Source source() {
        return switch (this) {
            case LISTENER, RETURN_GAUGE -> Source.SOLD;
            case STRONGBOX, FOSSIL_SENSOR -> Source.FIND_SET;
            case DRILL,
                    HULL,
                    ENGINE,
                    FUEL_TANK,
                    RADIATOR,
                    CARGO_BAY,
                    SCANNER,
                    LIGHTS,
                    SPOIL_HOPPER,
                    LINER,
                    SOUNDER,
                    BRACE,
                    HEAT_SHIELD,
                    COOLANT,
                    CONSOLE,
                    LOCATOR -> Source.CRAFTED;
        };
    }

    /**
     * True when tier 1 of the track is a unit fitted by use, which the terminal does not sell: a crafted unit (ADR
     * 0053), or a find set's (#1878). False for the shop parts: the passive listener (#1028) and the return gauge
     * (#1275).
     */
    public boolean crafted() {
        return source() != Source.SOLD;
    }

    /**
     * True for a navigator's part, which needs a navigator seat: the passive listener (#1028) and the fossil sensor
     * that shows what it hears (#1878).
     */
    public boolean navigators() {
        return this == LISTENER || this == FOSSIL_SENSOR;
    }

    /** The lowest tier the upgrade terminal sells: 2 over a crafted tier 1, else 1. */
    public int firstSoldTier() {
        return crafted() ? 2 : 1;
    }

    /** The best tier a part of this track comes in. */
    public int maxTier() {
        return maxTier;
    }

    /** The id of this track's part item. */
    public Identifier itemId() {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "part_" + id);
    }

    /** Fails for a tier no part has: below 1 (that is the stock part) or above {@link #maxTier}. */
    public int requirePartTier(int tier) {
        if (tier < 1 || tier > maxTier) {
            throw new IllegalArgumentException("a " + id + " part has tier 1 to " + maxTier + ", got " + tier);
        }
        return tier;
    }
}
