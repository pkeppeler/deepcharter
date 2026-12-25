package io.github.pkeppeler.deepcharter.client.handbook.catalogue;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ObtainableItems;
import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * What the server last said unlocks each recipe ({@link RecipeUnlocksPayload}), so the recipe console can say what
 * would show a recipe it does not know (#1955), and where an item no recipe makes is found (#1984). Read and written on
 * the client thread.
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

        /** The server has not said. */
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
     * furthest: the lowest {@link #rank}, then the server's first.
     */
    public static Unlock of(Item item, PartsCatalogue catalogue) {
        Map<Item, List<Item>> unlockers = sent.unlockers();
        if (unlockers.isEmpty()) {
            return new Unlock.Unsaid();
        }
        List<Item> candidates = unlockers.get(item);
        if (candidates == null) {
            return new Unlock.NotCrafted(sent.sources().getOrDefault(item, List.of()));
        }
        return candidates.stream()
                .min(Comparator.comparingInt(each -> rank(each, catalogue)))
                .<Unlock>map(Unlock.Carry::new)
                .orElseGet(Unlock.CarryItself::new);
    }

    /**
     * Whether a search may name {@code item} while the charter knows no recipe of it (#2261): a recipe makes it, it is
     * not {@link ObtainableItems#CATALOGUE_UNNAMED}, and what it says to carry is not only items that are.
     */
    static boolean nameable(Item item) {
        List<Item> candidates = sent.unlockers().get(item);
        return candidates != null
                && !unnamed(item)
                && (candidates.isEmpty() || candidates.stream().anyMatch(each -> !unnamed(each)));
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
                                .thenComparing(stack -> !isOurs(stack)))
                        .toList();
    }

    private static boolean isOurs(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals(DeepCharter.MOD_ID);
    }

    /** Whether {@code item} is {@link ObtainableItems#CATALOGUE_UNNAMED}. */
    private static boolean unnamed(Item item) {
        return new ItemStack(item).is(ObtainableItems.CATALOGUE_UNNAMED);
    }

    /**
     * 0 for an item whose own recipe is known; then by how deep it is ({@link ObtainableItems#catalogueDepth}), one no
     * recipe makes before another.
     */
    private static int rank(Item item, PartsCatalogue catalogue) {
        if (!catalogue.recipesFor(item).isEmpty()) {
            return 0;
        }
        int made = sent.unlockers().containsKey(item) ? 1 : 0;
        return 1 + 2 * ObtainableItems.catalogueDepth(new ItemStack(item)) + made;
    }
}
