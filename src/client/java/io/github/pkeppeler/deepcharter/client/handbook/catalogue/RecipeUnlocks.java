package io.github.pkeppeler.deepcharter.client.handbook.catalogue;

import io.github.pkeppeler.deepcharter.handbook.ObtainableItems;
import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * What the server last said unlocks each recipe ({@link RecipeUnlocksPayload}), so the recipe console can say what
 * would show a recipe it does not know (#1955), and where an item found before it is made lies (#1984). Read and
 * written on the client thread.
 */
public final class RecipeUnlocks {
    /** Why the console shows no recipe of an item. */
    public sealed interface Unlock {
        /** Carrying {@code item} teaches a recipe of it. */
        record Carry(Item item) implements Unlock {}

        /** A recipe makes it, and only carrying the item itself teaches that recipe. */
        record CarryItself() implements Unlock {}

        /** No recipe makes it; it is found at {@code places}, which is empty when the server named none. */
        record NotCrafted(List<Component> places) implements Unlock {}

        /**
         * A recipe makes it, but nothing is named to carry: it is found first ({@link #places}), or nothing its recipes
         * take is {@link #placeable}.
         */
        record Found() implements Unlock {}

        /** The server has not said: it knows no more yet, or the item is of an older world. */
        record Unsaid() implements Unlock {}
    }

    private static RecipeUnlocksPayload sent = new RecipeUnlocksPayload(Map.of(), Map.of());
    /** Moves on with each {@link #set} and {@link #forget}, so a cached answer knows it is stale. */
    private static int version;

    private RecipeUnlocks() {}

    /** Takes what the server sent. */
    public static void set(RecipeUnlocksPayload payload) {
        sent = payload;
        version++;
    }

    /** Forgets it, as the client leaves a world. */
    public static void forget() {
        set(new RecipeUnlocksPayload(Map.of(), Map.of()));
    }

    /** What the server last sent. */
    // test-seam: the client test puts the server's payload back after a made-up one
    public static RecipeUnlocksPayload sent() {
        return sent;
    }

    static int version() {
        return version;
    }

    /**
     * Why {@code catalogue} shows no recipe of {@code item}. The unlocker named is the one the player can follow
     * furthest: of those that are {@link #placeable}, the lowest {@link #rank}, then the server's first.
     */
    public static Unlock of(Item item, PartsCatalogue catalogue) {
        Map<Item, List<Item>> unlockers = sent.unlockers();
        if (unlockers.isEmpty()) {
            return new Unlock.Unsaid();
        }
        List<Item> candidates = unlockers.get(item);
        if (candidates == null && new ItemStack(item).is(ObtainableItems.OLDER_WORLDS)) {
            return new Unlock.Unsaid(); // a recipe may make it, which the server names to no one (#2443)
        }
        if (candidates == null) {
            return new Unlock.NotCrafted(places(item));
        }
        if (!places(item).isEmpty()) {
            return new Unlock.Found();
        }
        if (candidates.isEmpty()) {
            return new Unlock.CarryItself();
        }
        return candidates.stream()
                .filter(each -> placeable(each, catalogue, new HashSet<>()))
                .min(Comparator.comparingInt(each -> rank(each, catalogue)))
                .<Unlock>map(Unlock.Carry::new)
                .orElseGet(Unlock.Found::new);
    }

    /**
     * Whether the console can lead the player to {@code item} (#2770): its recipe is known, or the server names where
     * it is found, or one of its unlockers is placeable the same way. A block that only drops itself, such as spruce
     * planks, is none of these. {@code seen} ends a chain that turns back on itself.
     */
    private static boolean placeable(Item item, PartsCatalogue catalogue, Set<Item> seen) {
        if (!catalogue.recipesFor(item).isEmpty() || !places(item).isEmpty()) {
            return true;
        }
        return seen.add(item)
                && sent.unlockers().getOrDefault(item, List.of()).stream()
                        .anyMatch(each -> placeable(each, catalogue, seen));
    }

    /** Where {@code item} is found, as the server said; empty for one it named no place for. */
    static List<Component> places(Item item) {
        return sent.sources().getOrDefault(item, List.of());
    }

    /**
     * Whether a search may name {@code item} while the charter knows no recipe of it (#2261): a recipe makes it, it is
     * not {@link ObtainableItems#CATALOGUE_UNNAMED}, and it says where it is
     * found, or to carry more than items that are.
     */
    static boolean nameable(Item item) {
        List<Item> candidates = sent.unlockers().get(item);
        return candidates != null
                && !unnamed(item)
                && (candidates.isEmpty()
                        || !places(item).isEmpty()
                        || candidates.stream().anyMatch(each -> !unnamed(each)));
    }

    /** Every item {@link #nameable} may name. */
    static Stream<Item> named() {
        return sent.unlockers().keySet().stream().filter(RecipeUnlocks::nameable);
    }

    /**
     * The choices of a tag cell the catalogue lists and cycles (#2261): the ones that are not
     * {@link ObtainableItems#CATALOGUE_UNNAMED}, or all of them when the cell takes nothing else. The shallowest come
     * first, and at one depth the mod's own before vanilla's, so the plank asked for is one the yard gives, not the
     * tag's first (#472).
     */
    static List<ItemStack> nearest(List<ItemStack> choices) {
        List<ItemStack> near =
                choices.stream().filter(stack -> !unnamed(stack.getItem())).toList();
        return (near.isEmpty() ? choices : near)
                .stream()
                        .sorted(Comparator.<ItemStack>comparingInt(ObtainableItems::catalogueDepth)
                                .thenComparing(stack -> !PartsCatalogue.isOurs(stack.getItem())))
                        .toList();
    }

    /** Whether {@code item} is {@link ObtainableItems#CATALOGUE_UNNAMED}. */
    private static boolean unnamed(Item item) {
        return new ItemStack(item).is(ObtainableItems.CATALOGUE_UNNAMED);
    }

    /**
     * 0 for an item whose own recipe is known; then by how deep it is ({@link ObtainableItems#catalogueDepth}), one no
     * recipe makes, or that is found first, before another.
     */
    private static int rank(Item item, PartsCatalogue catalogue) {
        if (!catalogue.recipesFor(item).isEmpty()) {
            return 0;
        }
        int made = sent.unlockers().containsKey(item) && places(item).isEmpty() ? 1 : 0;
        return 1 + 2 * ObtainableItems.catalogueDepth(new ItemStack(item)) + made;
    }
}
