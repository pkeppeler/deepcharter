package io.github.pkeppeler.deepcharter.client.handbook.catalogue;

import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.minecraft.world.item.Item;

/**
 * What the server last said unlocks each recipe ({@link RecipeUnlocksPayload}), so the recipe console can say what
 * would show a recipe it does not know (#1955). Read and written on the client thread.
 */
public final class RecipeUnlocks {
    /** Why the console shows no recipe of an item. */
    public sealed interface Unlock {
        /** Carrying {@code item} teaches a recipe of it. */
        record Carry(Item item) implements Unlock {}

        /** A recipe makes it, and only carrying the item itself teaches that recipe. */
        record CarryItself() implements Unlock {}

        /** No recipe makes it. */
        record NotCrafted() implements Unlock {}

        /** The server has not said. */
        record Unsaid() implements Unlock {}
    }

    private static Map<Item, List<Item>> unlockers = Map.of();
    /** Moves on with each {@link #set} and {@link #forget}, so a cached answer knows it is stale. */
    private static int version;

    private RecipeUnlocks() {}

    /** Takes what the server sent. */
    public static void set(Map<Item, List<Item>> sent) {
        unlockers = Map.copyOf(sent);
        version++;
    }

    /** Forgets it, as the client leaves a world. */
    public static void forget() {
        set(Map.of());
    }

    /** What the server last sent. */
    // test-seam: the client test puts the server's map back after a made-up one
    public static Map<Item, List<Item>> sent() {
        return unlockers;
    }

    static int version() {
        return version;
    }

    /**
     * Why {@code catalogue} shows no recipe of {@code item}. The unlocker named is the one the player can follow
     * furthest: one whose own recipe is known, then one no recipe makes, then the server's first.
     */
    public static Unlock of(Item item, PartsCatalogue catalogue) {
        if (unlockers.isEmpty()) {
            return new Unlock.Unsaid();
        }
        List<Item> candidates = unlockers.get(item);
        if (candidates == null) {
            return new Unlock.NotCrafted();
        }
        return candidates.stream()
                .min(Comparator.comparingInt(each -> rank(each, catalogue)))
                .<Unlock>map(Unlock.Carry::new)
                .orElseGet(Unlock.CarryItself::new);
    }

    /** 0 for an item whose own recipe is known, 1 for one no recipe makes, 2 for the rest. */
    private static int rank(Item item, PartsCatalogue catalogue) {
        if (!catalogue.recipesFor(item).isEmpty()) {
            return 0;
        }
        return unlockers.containsKey(item) ? 2 : 1;
    }
}
