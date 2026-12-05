package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.Identifier;

/**
 * Every find (#1659), six of each {@link FindKind}: the parts of what the kind's set builds at the colony (#1878). The
 * declaration order is the order of a kind's finds in its set.
 */
public enum Find {
    TRIPOD_LEGS(FindKind.CLAIM_TOOLS, "tripod_legs"),
    CRANK_WHEEL(FindKind.CLAIM_TOOLS, "crank_wheel"),
    DRILL_ROD(FindKind.CLAIM_TOOLS, "drill_rod"),
    STAR_BIT(FindKind.CLAIM_TOOLS, "star_bit"),
    CLAIM_LANTERN(FindKind.CLAIM_TOOLS, "claim_lantern"),
    CLAIM_STAKE(FindKind.CLAIM_TOOLS, "claim_stake"),
    HEADFRAME_LEG(FindKind.COLONY_RELICS, "headframe_leg"),
    HEADFRAME_BRACE(FindKind.COLONY_RELICS, "headframe_brace"),
    WINDING_WHEEL(FindKind.COLONY_RELICS, "winding_wheel"),
    CABLE_DRUM(FindKind.COLONY_RELICS, "cable_drum"),
    PIT_BELL(FindKind.COLONY_RELICS, "pit_bell"),
    COLONY_NAMEPLATE(FindKind.COLONY_RELICS, "colony_nameplate"),
    FOSSIL_SKULL(FindKind.FOSSILS, "fossil_skull"),
    FOSSIL_NECK(FindKind.FOSSILS, "fossil_neck"),
    FOSSIL_RIBCAGE(FindKind.FOSSILS, "fossil_ribcage"),
    FOSSIL_FORELIMB(FindKind.FOSSILS, "fossil_forelimb"),
    FOSSIL_HIND_LIMB(FindKind.FOSSILS, "fossil_hind_limb"),
    FOSSIL_TAIL(FindKind.FOSSILS, "fossil_tail");

    private final FindKind kind;
    private final String name;

    Find(FindKind kind, String name) {
        this.kind = kind;
        this.name = name;
    }

    public FindKind kind() {
        return kind;
    }

    /** The find's name, as its item's path and as the find set's saved data names it (#1878). Never changes. */
    public String id() {
        return name;
    }

    /** The find named {@code id} ({@link #id}), if there is one. */
    public static Optional<Find> byId(String id) {
        return Arrays.stream(values()).filter(find -> find.name.equals(id)).findFirst();
    }

    /** The id of the find's item. */
    public Identifier itemId() {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name);
    }

    /** The finds of {@code kind}, in set order. */
    public static List<Find> of(FindKind kind) {
        return Arrays.stream(values()).filter(find -> find.kind == kind).toList();
    }
}
