package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.Gain;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.resources.Identifier;

/**
 * The kind of find each layer holds (#1659): rare cargo set in the rock away from the shaft. A find sells for about one
 * run's net income at its layer, at the terminal where that layer's runs end: the colony for layer 1, an outpost (at
 * its share) for layers 2 and 3 ({@code FindsTest} holds it to the economy model). It weighs about what the layer's
 * dearest ore does, so a detour to one pays like an extra run and costs hold space. Each kind has six finds
 * ({@link Find}); a find block of the kind gives one of them at random, so duplicates happen. Its layer is the one
 * whose zone fills place its block.
 */
public enum FindKind {
    CLAIM_TOOLS("claim_tools", 1, 125, 3),
    COLONY_RELICS("colony_relics", 2, 560, 4),
    FOSSILS("fossils", 3, 2300, 5);

    private final String name;
    private final int layer;
    private final int value;
    private final int referenceMass;
    private final Gain.Ware sale;

    FindKind(String name, int layer, int value, int referenceMass) {
        this.name = name;
        this.layer = layer;
        this.value = value;
        this.referenceMass = referenceMass;
        this.sale = Economy.ware("find/" + name, value);
    }

    /** The kind's name, as its block's path and as the find set's saved data names it (#1878). Never changes. */
    public String id() {
        return name;
    }

    /** The kind named {@code id} ({@link #id}), if there is one. */
    public static Optional<FindKind> byId(String id) {
        return Arrays.stream(values()).filter(kind -> kind.name.equals(id)).findFirst();
    }

    /**
     * The layer whose zone fills place the kind's block, and whose find set it makes (#1878); {@code FindSetsTest}
     * holds it to the zone fills.
     */
    public int layer() {
        return layer;
    }

    /** What a terminal at the colony pays for one find of this kind, in dollars. */
    public int value() {
        return value;
    }

    /** What selling one pays a charter. */
    public Gain.Ware sale() {
        return sale;
    }

    /** Mass of one find in pod units, in the unit of {@link OreType#mass()}. */
    public float mass() {
        return referenceMass * OreTuning.DEFAULT.massScale();
    }

    /** The id of the block in the rock that holds a find of this kind. */
    public Identifier blockId() {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name + "_find");
    }

    /** The lang key of the kind's name, as a tier 3 scanner names it. */
    public String nameKey() {
        return "deepcharter.find.kind." + name;
    }
}
