package io.github.pkeppeler.deepcharter.colony.plinth;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Clientbound (#1878): what the receiving player's charter's find sets pay that the client draws: the sets completed
 * (the layer 1 set's scanner perk) and, until it is opened, where the first colony's vault is (it shows on the
 * scanner). Sent whole on join, when the player founds, joins or leaves a charter, and when a set completes or the
 * vault opens, so the client never merges. A player on no charter, or one whose sets cannot be read, is sent nothing
 * done and no vault.
 *
 * @param complete the sets completed, by {@link FindKind#ordinal}; a decode refuses an ordinal it has no kind for
 * @param vault    the vault's door, while it waits to be opened
 */
public record FindSetsSyncPayload(Set<FindKind> complete, Optional<GlobalPos> vault) implements CustomPacketPayload {
    public static final Type<FindSetsSyncPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "find_sets_sync"));

    private static final StreamCodec<io.netty.buffer.ByteBuf, FindKind> KIND = ByteBufCodecs.VAR_INT.map(
            ordinal -> {
                if (ordinal < 0 || ordinal >= FindKind.values().length) {
                    throw new IllegalArgumentException("no find kind " + ordinal);
                }
                return FindKind.values()[ordinal];
            },
            FindKind::ordinal);

    public static final StreamCodec<RegistryFriendlyByteBuf, FindSetsSyncPayload> CODEC = StreamCodec.composite(
            KIND.apply(ByteBufCodecs.list(FindKind.values().length)),
            payload -> List.copyOf(payload.complete()),
            ByteBufCodecs.optional(GlobalPos.STREAM_CODEC),
            FindSetsSyncPayload::vault,
            (kinds, vault) -> new FindSetsSyncPayload(kinds.isEmpty() ? Set.of() : EnumSet.copyOf(kinds), vault));

    public static final FindSetsSyncPayload NONE = new FindSetsSyncPayload(Set.of(), Optional.empty());

    public FindSetsSyncPayload {
        complete = complete.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(complete));
    }

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    /** The payload {@code player} is sent. Never throws. */
    public static FindSetsSyncPayload of(MinecraftServer server, UUID player) {
        Optional<GlobalPos> vault = FindSets.readable(server)
                .flatMap(
                        data -> Charters.readableCharterOf(server, player).flatMap(charter -> data.vault(charter.id())))
                .filter(found -> !found.opened())
                .map(FindSetData.Vault::pos);
        return new FindSetsSyncPayload(FindSets.completedFor(server, player), vault);
    }

    /** Tells {@code player}, if they can receive it, what their charter's sets pay now. */
    public static void send(MinecraftServer server, ServerPlayer player) {
        if (ServerPlayNetworking.canSend(player, TYPE)) {
            ServerPlayNetworking.send(player, of(server, player.getUUID()));
        }
    }

    @Override
    public Type<FindSetsSyncPayload> type() {
        return TYPE;
    }
}
