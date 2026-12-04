package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * The hand tools that cut rock a vanilla tool cannot (#1647, ADR 0131): bought at the repair station, worn by
 * durability, and each able to cut natural rock down to a stated layer at a flat speed, whatever the depth in it. No
 * tier cuts the breach crust, the grained crust or Company rock: those stay a pod's or a charge's. The items are
 * registered by the repair station's catalogue; this is what the rock makes of them.
 */
public enum HandDrill {
    HAND_DRILL("hand_drill"),
    ROCK_DRILL("rock_drill");

    private final Identifier itemId;

    HandDrill(String path) {
        this.itemId = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    public Identifier itemId() {
        return itemId;
    }

    public DrillTier tier() {
        HandBreakTuning tuning = LayerTuning.DEFAULT.handBreak();
        return switch (this) {
            case HAND_DRILL -> tuning.handDrill();
            case ROCK_DRILL -> tuning.rockDrill();
        };
    }

    /** True when it cuts natural rock of {@code layer}. */
    public boolean reaches(int layer) {
        return layer >= 1 && layer <= tier().reach();
    }

    /** Ticks a block of natural rock in {@code layer} takes; the layer must be in reach. */
    public int ticksIn(int layer) {
        if (!reaches(layer)) {
            throw new IllegalArgumentException(this + " does not reach layer " + layer);
        }
        return tier().ticksPerLayer().get(layer - 1);
    }

    /**
     * The drill each item id is, built once: {@link #of} runs on every destroy-progress call, on both sides, so it
     * looks up rather than streams.
     */
    private static final Map<Identifier, HandDrill> BY_ITEM =
            Arrays.stream(values()).collect(Collectors.toUnmodifiableMap(HandDrill::itemId, Function.identity()));

    /** The drill {@code stack} is, if it is one. */
    public static Optional<HandDrill> of(ItemStack stack) {
        if (stack.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_ITEM.get(BuiltInRegistries.ITEM.getKey(stack.getItem())));
    }

    /**
     * True when both stacks are drills: an anvil, a grindstone or the crafting grid would merge their uses, which the
     * drills refuse (ADR 0131).
     */
    public static boolean bothDrills(ItemStack first, ItemStack second) {
        return of(first).isPresent() && of(second).isPresent();
    }
}
