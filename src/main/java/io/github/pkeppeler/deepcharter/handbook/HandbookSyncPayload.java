package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Clientbound: the directives the receiving player's charter has completed, as they are now (empty when they are on no charter).
 * The server sends the whole set and the revision whenever the set changes, when the player joins and on each
 * transmission delivered to them, so the client never has to merge.
 *
 * @param revision the handbook's revision for the receiving player ({@link Revisions#of})
 */
public record HandbookSyncPayload(List<Identifier> completed, int revision) implements CustomPacketPayload {
    public static final Type<HandbookSyncPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, HandbookSyncPayload> CODEC = StreamCodec.composite(
            Identifier.STREAM_CODEC.apply(ByteBufCodecs.list()),
            HandbookSyncPayload::completed,
            ByteBufCodecs.VAR_INT,
            HandbookSyncPayload::revision,
            HandbookSyncPayload::new);

    public HandbookSyncPayload {
        completed = List.copyOf(completed);
    }

    /** Registers the payload type. */
    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    /** Tells {@code player}, if they are online, which directives their charter has completed. */
    public static void send(MinecraftServer server, UUID player) {
        ServerPlayer online = server.getPlayerList().getPlayer(player);
        if (online != null) {
            send(server, online);
        }
    }

    /** Use this form from the join event: the player is not yet in the server's lookup by UUID at that point. */
    public static void send(MinecraftServer server, ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, TYPE)) {
            return;
        }
        List<Identifier> completed = HandbookProgress.completedFor(server, player.getUUID()).stream()
                .sorted()
                .toList();
        ServerPlayNetworking.send(player, new HandbookSyncPayload(completed, Revisions.of(server, player.getUUID())));
    }

    @Override
    public Type<HandbookSyncPayload> type() {
        return TYPE;
    }
}
