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
 */
public record RecipeUnlocksPayload(Map<Item, List<Item>> unlockers) implements CustomPacketPayload {
    /** The most unlockers sent for one item: enough to choose one the player can follow, few enough to stay small. */
    public static final int MAX_UNLOCKERS = 3;

    /**
     * The most bytes one item's entry encodes to (registry ids are VarInts of at most 3 bytes below 2^21 items, and the
     * list's length one byte), so a registry of 65,000 made items still fits the 1 MiB clientbound payload limit.
     */
    public static final int MAX_ENTRY_BYTES = 3 + 1 + 3 * MAX_UNLOCKERS;

    public static final Type<RecipeUnlocksPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "recipe_unlocks"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RecipeUnlocksPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.map(
                    HashMap::new,
                    ByteBufCodecs.registry(Registries.ITEM),
                    ByteBufCodecs.registry(Registries.ITEM).apply(ByteBufCodecs.list(MAX_UNLOCKERS))),
            RecipeUnlocksPayload::unlockers,
            RecipeUnlocksPayload::new);

    public RecipeUnlocksPayload {
        unlockers = Map.copyOf(unlockers);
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
     * Built from {@code index}: each made item's ingredients, less itself and what the world does not yield, those no
     * recipe makes first (they end a chain), then by id, cut to {@link #MAX_UNLOCKERS}.
     */
    static RecipeUnlocksPayload build(RecipeIndex index) {
        Map<Item, List<Item>> unlockers = new HashMap<>();
        for (Map.Entry<Item, Set<Item>> entry : index.unlockers().entrySet()) {
            Item made = entry.getKey();
            unlockers.put(
                    made,
                    entry.getValue().stream()
                            .filter(each -> each != made && ObtainableItems.isObtainable(new ItemStack(each)))
                            .sorted(Comparator.<Item>comparingInt(
                                            each -> index.producing(each).isEmpty() ? 0 : 1)
                                    .thenComparing(each ->
                                            BuiltInRegistries.ITEM.getKey(each).toString()))
                            .limit(MAX_UNLOCKERS)
                            .toList());
        }
        return new RecipeUnlocksPayload(unlockers);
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
