package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Clientbound (#1955, ADR 0070's amendment): for each item a recipe makes, up to {@link #MAX_UNLOCKERS} obtainable
 * ingredients whose carrying teaches one of its recipes, so the catalogue can name what unlocks a recipe it cannot
 * show. An empty list means only carrying the item itself teaches it; an item not listed is made by no recipe.
 * {@code sources} names up to {@link #MAX_PLACES} places an item is found ({@link ItemSources}, #1984), for an item no
 * recipe makes and for one whose recipes a crew cannot start from what is named here ({@link #isFoundFirst}, #2443);
 * an item with no known place is not in it.
 */
public record RecipeUnlocksPayload(Map<Item, List<Item>> unlockers, Map<Item, List<Component>> sources)
        implements CustomPacketPayload {
    /** The most unlockers sent for one item: enough to choose one the player can follow, few enough to stay small. */
    public static final int MAX_UNLOCKERS = 3;

    /** The most places sent for one item: the catalogue names two and says when there are more. */
    public static final int MAX_PLACES = 3;

    /**
     * The most bytes one item's entry encodes to (registry ids are VarInts of at most 3 bytes below 2^21 items, and the
     * list's length one byte), so a registry of 65,000 made items still fits the 1 MiB clientbound payload limit beside
     * the sources.
     */
    public static final int MAX_ENTRY_BYTES = 3 + 1 + 3 * MAX_UNLOCKERS;

    /**
     * The most items sent with places. The shipped game has a few dozen; the codec refuses more, and {@link #build}
     * keeps the first by id.
     */
    public static final int MAX_SOURCED_ITEMS = 512;

    /**
     * The most bytes one item's places are allowed to encode to: its id, the list's length and three short names.
     * {@code KnownRecipesTest} measures every shipped entry against it, and checks that 65,000 unlocker entries and
     * {@link #MAX_SOURCED_ITEMS} entries this size fit the 1 MiB limit together.
     */
    public static final int MAX_SOURCE_ENTRY_BYTES = 256;

    public static final Type<RecipeUnlocksPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "recipe_unlocks"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RecipeUnlocksPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.map(
                    HashMap::new,
                    ByteBufCodecs.registry(Registries.ITEM),
                    ByteBufCodecs.registry(Registries.ITEM).apply(ByteBufCodecs.list(MAX_UNLOCKERS))),
            RecipeUnlocksPayload::unlockers,
            ByteBufCodecs.map(
                    HashMap::new,
                    ByteBufCodecs.registry(Registries.ITEM),
                    ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.apply(ByteBufCodecs.list(MAX_PLACES)),
                    MAX_SOURCED_ITEMS),
            RecipeUnlocksPayload::sources,
            RecipeUnlocksPayload::new);

    /**
     * Refuses sources {@link #build} never makes, so a decoded payload is one the server could send: an item with no
     * places, more than {@link #MAX_PLACES} places or more than {@link #MAX_SOURCED_ITEMS} items.
     */
    public RecipeUnlocksPayload {
        unlockers = Map.copyOf(unlockers);
        sources = Map.copyOf(sources);
        if (sources.size() > MAX_SOURCED_ITEMS) {
            throw new IllegalArgumentException(sources.size() + " items sent with places, over " + MAX_SOURCED_ITEMS);
        }
        for (Map.Entry<Item, List<Component>> entry : sources.entrySet()) {
            Identifier item = BuiltInRegistries.ITEM.getKey(entry.getKey());
            if (entry.getValue().isEmpty() || entry.getValue().size() > MAX_PLACES) {
                throw new IllegalArgumentException(
                        item + " is sent with " + entry.getValue().size() + " places, not 1 to " + MAX_PLACES);
            }
        }
    }

    /** Registers the payload type. */
    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    /** The payload of the server's current recipes, built once for each recipe manager. Call on the server thread. */
    public static RecipeUnlocksPayload of(MinecraftServer server) {
        return RecipeIndex.of(server).unlocksPayload();
    }

    /**
     * Whether a crew finds {@code item} before it makes any: no recipe makes it, or it has a place and nothing its
     * recipes take has a place or a recipe of its own. Salvage timber is cut from a beam, which stands in the mine
     * alone and which no line can place, and lies in every salvage crate (#2443).
     */
    private static boolean isFoundFirst(Item item, RecipeIndex index, Map<Item, List<ItemSources.Place>> places) {
        return index.producing(item).isEmpty()
                || (places.containsKey(item)
                        && index.unlockers().getOrDefault(item, Set.of()).stream()
                                .filter(each -> each != item)
                                .allMatch(each -> index.producing(each).isEmpty() && !places.containsKey(each)));
    }

    /**
     * Built from {@code index}: each obtainable made item's ingredients, less itself and what the world does not
     * yield, the shallowest first ({@link ObtainableItems#catalogueDepth}), then those found first ({@link
     * #isFoundFirst}: they end a chain), then by id, cut to {@link #MAX_UNLOCKERS}; and the first places of each item
     * in {@code places} that is found first, cut to {@link #MAX_PLACES}, for the first {@link #MAX_SOURCED_ITEMS} such
     * items by id.
     */
    static RecipeUnlocksPayload build(RecipeIndex index, Map<Item, List<ItemSources.Place>> places) {
        Map<Item, List<Item>> unlockers = new HashMap<>();
        for (Map.Entry<Item, Set<Item>> entry : index.unlockers().entrySet()) {
            Item made = entry.getKey();
            if (!ObtainableItems.isObtainable(new ItemStack(made))) {
                continue; // of an older world (#2443): the catalogue names it only to a crew that holds what makes it
            }
            unlockers.put(
                    made,
                    entry.getValue().stream()
                            .filter(each -> each != made && ObtainableItems.isObtainable(new ItemStack(each)))
                            .sorted(Comparator.<Item>comparingInt(
                                            each -> ObtainableItems.catalogueDepth(new ItemStack(each)))
                                    .thenComparingInt(each -> isFoundFirst(each, index, places) ? 0 : 1)
                                    .thenComparing(each ->
                                            BuiltInRegistries.ITEM.getKey(each).toString()))
                            .limit(MAX_UNLOCKERS)
                            .toList());
        }
        List<Map.Entry<Item, List<ItemSources.Place>>> unmade = places.entrySet().stream()
                .filter(entry -> isFoundFirst(entry.getKey(), index, places)
                        && !entry.getValue().isEmpty())
                .sorted(Comparator.comparing(
                        entry -> BuiltInRegistries.ITEM.getKey(entry.getKey()).toString()))
                .toList();
        if (unmade.size() > MAX_SOURCED_ITEMS) {
            DeepCharter.LOGGER.warn(
                    "{} items found before they are made have places; the catalogue names those of the first {}",
                    unmade.size(),
                    MAX_SOURCED_ITEMS);
        }
        Map<Item, List<Component>> sources = new HashMap<>();
        unmade.stream()
                .limit(MAX_SOURCED_ITEMS)
                .forEach(entry -> sources.put(
                        entry.getKey(),
                        entry.getValue().stream()
                                .limit(MAX_PLACES)
                                .map(ItemSources.Place::name)
                                .toList()));
        return new RecipeUnlocksPayload(unlockers, sources);
    }

    /** Sends {@code player}, if they can receive it, what unlocks each recipe of the server's. */
    static void send(MinecraftServer server, ServerPlayer player) {
        if (ServerPlayNetworking.canSend(player, TYPE)) {
            ServerPlayNetworking.send(player, of(server));
        }
    }

    @Override
    public Type<RecipeUnlocksPayload> type() {
        return TYPE;
    }
}
