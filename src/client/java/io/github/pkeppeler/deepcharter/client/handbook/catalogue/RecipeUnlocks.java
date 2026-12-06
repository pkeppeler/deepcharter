package io.github.pkeppeler.deepcharter.client.handbook.catalogue;

import io.github.pkeppeler.deepcharter.handbook.ObtainableItems;
import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * What the server last said unlocks each recipe ({@link RecipeUnlocksPayload}, #1955), for the recipe console to say
 * why it shows no recipe of an item and what would show one, so a click on an ingredient never ends in an unexplained
 * dead end. Read and written on the client thread; forgotten when the client leaves a world.
 */
public final class RecipeUnlocks {
    /** Why the console shows no recipe of an item. */
    public sealed interface Unlock {
        /** A recipe makes it, and holding {@code item} (on anyone of the charter) makes that recipe known. */
        record Hold(Item item) implements Unlock {}

        /** No recipe makes it: it is found, dropped or bought, never crafted. */
        record NotCrafted() implements Unlock {}

        /** The server has not said (a server without the mod, or before its first word). */
        record Unsaid() implements Unlock {}
    }

    private static Map<Identifier, List<Identifier>> unlockers = Map.of();

    private RecipeUnlocks() {}

    /** Takes what the server sent. */
    public static void set(Map<Identifier, List<Identifier>> sent) {
        unlockers = Map.copyOf(sent);
    }

    /** Forgets it, as the client leaves a world. */
    public static void forget() {
        unlockers = Map.of();
    }

    /**
     * Why {@code catalogue} shows no recipe of {@code item}, and what would show one. Of the items that unlock it, the
     * one named is the one the player can follow furthest: one whose own recipe is known, then one no recipe makes
     * (gathered), then any; ties keep the server's order, by id. The item itself is never named.
     */
    public static Unlock of(Item item, PartsCatalogue catalogue) {
        if (unlockers.isEmpty()) {
            return new Unlock.Unsaid();
        }
        List<Identifier> ids = unlockers.get(BuiltInRegistries.ITEM.getKey(item));
        if (ids == null) {
            return new Unlock.NotCrafted();
        }
        List<Item> candidates = new ArrayList<>();
        for (Identifier id : ids) {
            Optional<Item> found = BuiltInRegistries.ITEM.getOptional(id).filter(each -> each != item);
            found.filter(each -> ObtainableItems.isObtainable(new ItemStack(each)))
                    .ifPresent(candidates::add);
        }
        return candidates.stream()
                .min(Comparator.comparingInt(each -> rank(each, catalogue)))
                .<Unlock>map(Unlock.Hold::new)
                .orElseGet(Unlock.Unsaid::new);
    }

    /** 0 for an item whose own recipe is known, 1 for one no recipe makes, 2 for the rest. */
    private static int rank(Item item, PartsCatalogue catalogue) {
        if (!catalogue.recipesFor(item).isEmpty()) {
            return 0;
        }
        return unlockers.containsKey(BuiltInRegistries.ITEM.getKey(item)) ? 2 : 1;
    }
}
