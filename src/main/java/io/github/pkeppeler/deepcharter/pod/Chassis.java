package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;

/**
 * The fixed frame a pod is built on (SPEC section 7). Width is the hitbox width and depth; height is its height. They may differ (a
 * tall, narrow cab). The bore, the lining, the sounder, the hangar slot and the tow cable all derive from them: nothing else in the
 * game may assume a size. What cannot be derived stays per chassis: the seat count and the best part tier it takes (SPEC section 7)
 * here, the seat offsets next to its registration in {@link PodRegistry}, and the model in its look file.
 *
 * @param tierCap the best part tier it takes, but on a track of {@code heldTo}; {@link #cap} is what a rule asks
 * @param heldTo  the tracks on which it takes less than that, and the best tier it takes there ({@link #holding})
 */
public record Chassis(
        String id, int seats, int tierCap, Map<ComponentTrack, Integer> heldTo, float width, float height) {
    // 1.9 wide and 2.9 tall (ADR 0043) so that a 2-wide, 3-tall bore clears it: the pilot sits upright in the cab.
    public static final Chassis MOLE = new Chassis("mole", 1, 2, 1.9f, 2.9f);
    // 2.9 x 2.9 so that a 3 x 3 bore clears it. The pilot's seat, then the navigator's.
    public static final Chassis PROSPECTOR = new Chassis("prospector", 2, 3, 2.9f, 2.9f);
    /**
     * The Badger (#2164): 3.9 wide and 2.9 tall, so a 4 x 3 bore, the next rung of the bore-width ladder (ADR 0043)
     * and under the colony's 4 x 4 doors. The pilot's seat, the navigator's, then the operator's. A heat shield over
     * tier 3 is for the Crawler and what comes after it (#713, ADR 0314).
     */
    public static final Chassis BADGER = new Chassis("badger", 3, 4, 3.9f, 2.9f).holding(ComponentTrack.HEAT_SHIELD, 3);

    /**
     * The Hauler (#2550): 3.9 wide and 3.9 tall, so a 4 x 4 bore: as wide as the Badger's, one row taller, and as big
     * as the colony's 4 x 4 doors let a pod be (ADR 0043). The pilot's seat, the navigator's, then the operator's. Held
     * on the heat shield as the Badger is.
     */
    public static final Chassis HAULER = new Chassis("hauler", 3, 5, 3.9f, 3.9f).holding(ComponentTrack.HEAT_SHIELD, 3);

    /**
     * Roz's Crawler (#713), layer 6's pod: a Badger's box, for a hull that lies low under a lava hall's roof. The
     * pilot's seat, the navigator's, the operator's, then the fitter's. It takes parts as a Hauler does, but a drill
     * only up to tier 4 (ADR 0314).
     */
    public static final Chassis CRAWLER = new Chassis("crawler", 4, 5, 3.9f, 2.9f).holding(ComponentTrack.DRILL, 4);

    /**
     * The rescue tug (#1627, ADR 0129): one seat and no drill, sold at the hangar console to tow a wreck home. Of all
     * the parts it takes only a fuel tank, up to tier 3 ({@link #takes}). Its model is one block wide and two long; its
     * hitbox is square, as every entity's is (an entity's box does not turn with it), 0.95 a side so it fits every
     * bore, and 1.9 tall for one seated pilot.
     */
    public static final Chassis TUG = new Chassis("tug", 1, 3, 0.95f, 1.9f);

    /** The ladder, lowest first: a chassis' place in it is its {@link #rank}. */
    private static final List<Chassis> SHIPPED = List.of(MOLE, PROSPECTOR, BADGER, HAULER, CRAWLER);

    private static final List<Chassis> DRAWN = List.of(MOLE, PROSPECTOR, BADGER, HAULER, CRAWLER, TUG);

    /** A chassis that takes the same best tier on every track. */
    public Chassis(String id, int seats, int tierCap, float width, float height) {
        this(id, seats, tierCap, Map.of(), width, height);
    }

    /** This chassis, but taking parts of {@code track} only up to {@code tier}, under its {@link #tierCap}. */
    public Chassis holding(ComponentTrack track, int tier) {
        Map<ComponentTrack, Integer> held = new EnumMap<>(ComponentTrack.class);
        held.putAll(heldTo);
        held.put(track, tier);
        return new Chassis(id, seats, tierCap, held, width, height);
    }

    /**
     * Every working chassis the game ships: the ones with a hangar price and a place in the handbook. The rescue tug
     * is not one; {@link #drawn()} adds it. A test mod may register more in {@link PodRegistry}.
     */
    // test-seam: the working chassis every per-chassis test walks; the game itself draws drawn(), which adds the tug
    public static List<Chassis> all() {
        return SHIPPED;
    }

    /** Every chassis the game draws: {@link #all()} and the rescue tug. Each has a look file and a model. */
    public static List<Chassis> drawn() {
        return DRAWN;
    }

    /** The lowest shipped chassis on the ladder that works a part of {@code track} of {@code tier} in full, if any. */
    public static Optional<Chassis> smallestTaking(ComponentTrack track, int tier) {
        return SHIPPED.stream()
                .filter(chassis -> chassis.takes(track) && chassis.cap(track) >= tier)
                .findFirst();
    }

    /**
     * Its place on the ladder of chassis (SPEC section 7), 1 for the Mole; 0 for one that is not on it, as the rescue
     * tug. Which pod is the bigger one is this and not {@link #tierCap}, which two chassis may share.
     */
    public int rank() {
        return SHIPPED.indexOf(this) + 1;
    }

    /** The best tier of {@code track} that it works in full: never over the track's own best. */
    public int cap(ComponentTrack track) {
        return Math.min(track.maxTier(), heldTo.getOrDefault(track, tierCap));
    }

    public Chassis {
        if (seats < 1) {
            throw new IllegalArgumentException("a chassis needs at least one seat: " + id);
        }
        int bestTier = 0;
        for (ComponentTrack track : ComponentTrack.values()) {
            bestTier = Math.max(bestTier, track.maxTier());
        }
        // The cap and the seats are adjacent ints, so a swap of the two must not register.
        if (tierCap < 1 || tierCap > bestTier) {
            throw new IllegalArgumentException(
                    "a chassis takes part tiers 1 to " + bestTier + ", " + id + " says " + tierCap);
        }
        heldTo = Map.copyOf(heldTo);
        for (Map.Entry<ComponentTrack, Integer> held : heldTo.entrySet()) {
            if (held.getValue() < 1 || held.getValue() >= tierCap) {
                throw new IllegalArgumentException("a chassis is held to a tier from 1 to under its cap of " + tierCap
                        + ", " + id + " says " + held);
            }
        }
        if (!(width > 0f) || !(height > 0f)) {
            throw new IllegalArgumentException(
                    "a chassis needs a width and a height above 0: " + id + " " + width + " x " + height);
        }
    }

    /** True for the rescue tug, which tows a pod home, wreck or working, and does not dig. */
    public boolean isTug() {
        return equals(TUG);
    }

    /**
     * True when the chassis has a navigator's seat: seats are taken in {@link PodSeat} order, so it has one when its
     * seats reach past {@link PodSeat#NAVIGATOR}'s place. A Prospector, not a Mole.
     */
    public boolean hasNavigatorSeat() {
        return seats > PodSeat.NAVIGATOR.ordinal();
    }

    /**
     * Whether a part of {@code track} can be fitted: any track, except on the rescue tug, which takes a fuel tank only,
     * and the navigator's parts ({@link ComponentTrack#navigators}: the passive listener, #1028, and the fossil sensor,
     * #1878), which need a navigator seat.
     */
    public boolean takes(ComponentTrack track) {
        return isTug() ? track == ComponentTrack.FUEL_TANK : !track.navigators() || hasNavigatorSeat();
    }

    /** Blocks across the bore, on both horizontal axes: the smallest square of whole blocks that clears the hitbox. */
    public int boreWidth() {
        return Mth.ceil(width);
    }

    /** Blocks tall the bore is for a sideways step: the whole blocks that clear the hitbox. */
    public int boreHeight() {
        return Mth.ceil(height);
    }

    /**
     * The share of a gas blast a pod takes when its drill opens the pocket in a sideways bore (#424): the blast is spread over the open
     * face of {@code boreWidth x boreHeight} cells, so the pod pays it per cell of its slab, 1 at most (2/3 for a 2 x 3 Mole). Per pocket.
     */
    public float sidewaysBlastShare() {
        return Math.min(1f, (float) slabCells() / (boreWidth() * boreHeight()));
    }

    /**
     * The share of a gas blast the pod takes when its drill opens a pocket while boring in {@code direction}: 1 for down, {@link #sidewaysBlastShare()} for a horizontal direction.
     *
     * @throws IllegalArgumentException for up, which a pod never bores
     */
    public float blastShare(Direction direction) {
        return switch (direction) {
            case DOWN -> 1f;
            case NORTH, SOUTH, EAST, WEST -> sidewaysBlastShare();
            case UP -> throw new IllegalArgumentException("a pod never bores up");
        };
    }

    /** Blocks in one slab of a downward bore: the cells, and so the ore, a step takes. */
    public int slabCells() {
        return boreWidth() * boreWidth();
    }
}
