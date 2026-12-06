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
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;

/**
 * Clientbound (#1955): every item a loaded recipe makes, each with the items whose holding makes one of its recipes
 * known ({@link RecipeIndex#unlockers}), by registry id and sorted. The client's book holds only the known recipes, so
 * this is how the parts catalogue can say what unlocks a recipe it cannot show ("hold string") and that an item no
 * recipe makes is not crafted. It names items only, never a recipe's shape. Sent on joining and after {@code /reload}.
 */
public record RecipeUnlocksPayload(Map<Identifier, List<Identifier>> unlockers) implements CustomPacketPayload {
    public static final Type<RecipeUnlocksPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "recipe_unlocks"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RecipeUnlocksPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.map(
                    HashMap::new, Identifier.STREAM_CODEC, Identifier.STREAM_CODEC.apply(ByteBufCodecs.list())),
            RecipeUnlocksPayload::unlockers,
            RecipeUnlocksPayload::new);

    public RecipeUnlocksPayload {
        unlockers = Map.copyOf(unlockers);
    }

    /** Registers the payload type. */
    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    /** The payload of the server's current recipes. Call on the server thread. */
    public static RecipeUnlocksPayload of(MinecraftServer server) {
        Map<Identifier, List<Identifier>> unlockers = new HashMap<>();
        for (Map.Entry<Item, Set<Item>> entry :
                RecipeIndex.of(server).unlockers().entrySet()) {
            unlockers.put(
                    BuiltInRegistries.ITEM.getKey(entry.getKey()),
                    entry.getValue().stream()
                            .map(BuiltInRegistries.ITEM::getKey)
                            .sorted(Comparator.comparing(Identifier::toString))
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
