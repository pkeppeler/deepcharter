package io.github.pkeppeler.deepcharter.upgrade;

import com.mojang.serialization.Codec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringRepresentable;

/**
 * The tracks of pod parts (SPEC section 7). Tier 0 of a track is the stock part every pod has, so a part item is
 * tier 1 or more. The scanner, lights, spoil hopper, liner, sounder, brace, heat shield, coolant system, wreck locator
 * and passive listener have no stock part: their tier 0 is "none".
 * The upgrade terminal sells every tier of a track from tier 1, each over the tier below ({@link TierRefusal#of},
 * #1610, #2195). The exception is the find set rewards (#1878), units which no terminal sells ({@link
 * Source#FIND_SET}): a plinth or a vault gives them.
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
    /** The slag brick rack (#2311): every pod has the stock one, and a tier holds more ({@code PodLining.rackSize}). */
    BRICK_RACK("brick_rack", 1),
    /** The brick press (#2508), worked by hand aboard: it presses the hopper's spoil ({@code PodPress}). */
    BRICK_PRESS("brick_press", 1),
    LINER("liner", 2),
    SOUNDER("sounder", 2),
    BRACE("brace", 1),
    HEAT_SHIELD("heat_shield", 3),
    COOLANT("coolant", 3),
    CONSOLE("console", 3),
    LOCATOR("locator", 2),
    /**
     * The navigator's passive listening (#1028, {@code PodListening}): one tier, sold at the terminal.
     */
    LISTENER("listener", 1),
    /**
     * The colony strongbox (#1878), the layer 2 find set's reward from the first colony's vault: four locked slots that
     * a Tally cannot reach and that go home when the pod wrecks ({@code PodStrongbox}). One tier, never sold
     * ({@link #source}).
     */
    STRONGBOX("strongbox", 1),
    /**
     * The fossil sensor (#1878), the layer 3 find set's reward from its plinth: with the passive listener fitted, it
     * shows what the listener hears on the scanner, with each creature's kind, and the listener hears farther. One
     * tier, never sold ({@link #source}).
     */
    FOSSIL_SENSOR("fossil_sensor", 1),
    /**
     * The return gauge (#1275, {@code ReturnGauge}): tier 1 marks on the fuel gauge the fuel the climb to the colony's
     * pad takes, tier 2 adds a chime as the tank nears that mark.
     */
    RETURN_GAUGE("return_gauge", 2),
    /**
     * Map memory (#2264): the scanner's large view shows all the ground the player has explored, in the side view along
     * the way the pod faces. The three map parts are one tier each and any pod takes them ({@code MapFeatures}).
     */
    MAP_MEMORY("map_memory", 1),
    /** The view from above, and all three views linked (#2264). It works over {@link #MAP_MEMORY} ({@link #needs}). */
    MAP_ABOVE("map_above", 1),
    /** Outlines of explored space near a side view's cut (#2264). It works over {@link #MAP_ABOVE}. */
    MAP_OUTLINES("map_outlines", 1),
    /**
     * What the rest of the pilot's charter explored, where they are now and the waypoints they share (#2290). It works
     * over {@link #MAP_OUTLINES}.
     */
    MAP_CREW("map_crew", 1),
    /** The explored mine in 3D, a toggle in the large view (#2292). It works over {@link #MAP_ABOVE}. */
    MAP_XRAY("map_xray", 1),
    /**
     * The damped drill head (#928, {@code DampedHead}): the Lattice's crystal rings less under it and takes
     * 1.5 times as long. It does nothing in other rock, so it goes on over any drill.
     */
    DAMPED_HEAD("damped_head", 1),
    /** The navigator's sonar burst (#928, {@code PodSonarBurst}): the ping key held. */
    SONAR_BURST("sonar_burst", 1);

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

    /** Where a part of the track comes from. */
    public enum Source {
        /** The upgrade terminal sells every tier (#2195). */
        SOLD,
        /** A find set pays it (#1878): a unit fitted by use, which no terminal sells. */
        FIND_SET
    }

    public Source source() {
        return switch (this) {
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
                    BRICK_RACK,
                    BRICK_PRESS,
                    LINER,
                    SOUNDER,
                    BRACE,
                    HEAT_SHIELD,
                    COOLANT,
                    CONSOLE,
                    LOCATOR,
                    LISTENER,
                    RETURN_GAUGE,
                    MAP_MEMORY,
                    MAP_ABOVE,
                    MAP_OUTLINES,
                    MAP_CREW,
                    MAP_XRAY,
                    DAMPED_HEAD,
                    SONAR_BURST -> Source.SOLD;
        };
    }

    /**
     * True when the track has a unit item, fitted by use ({@link PartUnits}): a deep crate's, a find set's, or one a
     * player holds from before tier 1 was sold (#2195). The brick rack and press, the passive listener, the return
     * gauge, the map parts and layer 5's two never had one.
     */
    public boolean hasUnit() {
        return switch (this) {
            case BRICK_RACK,
                    BRICK_PRESS,
                    LISTENER,
                    RETURN_GAUGE,
                    MAP_MEMORY,
                    MAP_ABOVE,
                    MAP_OUTLINES,
                    MAP_CREW,
                    MAP_XRAY,
                    DAMPED_HEAD,
                    SONAR_BURST -> false;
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
                    LOCATOR,
                    STRONGBOX,
                    FOSSIL_SENSOR -> true;
        };
    }

    /** The part a pod must have for this one to do anything, which the terminal sells first; empty for none. */
    public Optional<ComponentTrack> needs() {
        return switch (this) {
            case MAP_ABOVE -> Optional.of(MAP_MEMORY);
            case MAP_OUTLINES, MAP_XRAY -> Optional.of(MAP_ABOVE);
            case MAP_CREW -> Optional.of(MAP_OUTLINES);
            case BRICK_PRESS -> Optional.of(SPOIL_HOPPER);
            case DRILL,
                    HULL,
                    ENGINE,
                    FUEL_TANK,
                    RADIATOR,
                    CARGO_BAY,
                    SCANNER,
                    LIGHTS,
                    SPOIL_HOPPER,
                    BRICK_RACK,
                    LINER,
                    SOUNDER,
                    BRACE,
                    HEAT_SHIELD,
                    COOLANT,
                    CONSOLE,
                    LOCATOR,
                    LISTENER,
                    STRONGBOX,
                    FOSSIL_SENSOR,
                    RETURN_GAUGE,
                    MAP_MEMORY,
                    DAMPED_HEAD,
                    SONAR_BURST -> Optional.empty();
        };
    }

    /**
     * True for a navigator's part, which needs a navigator seat: the passive listener (#1028), the fossil sensor
     * that shows what it hears (#1878) and the sonar burst (#928).
     */
    public boolean navigators() {
        return this == LISTENER || this == FOSSIL_SENSOR || this == SONAR_BURST;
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
