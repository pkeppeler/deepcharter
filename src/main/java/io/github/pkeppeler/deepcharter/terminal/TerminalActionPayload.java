package io.github.pkeppeler.deepcharter.terminal;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Serverbound: the player presses a button of the terminal at {@code pos}. The server checks it ({@link Terminals#act}) before
 * it does anything, and tells the player the result.
 *
 * @param pod  the pod the page showed as the button was pressed, empty when it showed none. Only an action on a pod
 *             ({@link TerminalActions#registerOnPod}) reads it, and only to compare: it never picks a pod.
 * @param args what the action needs, such as {@code {part: "deepcharter:pump_motor"}}. At most {@link #MAX_ARGS_BYTES} bytes.
 */
public record TerminalActionPayload(BlockPos pos, Optional<UUID> pod, Identifier action, CompoundTag args)
        implements CustomPacketPayload {
    public static final int MAX_ARGS_BYTES = 2048;
    public static final Type<TerminalActionPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "terminal_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TerminalActionPayload> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            TerminalActionPayload::pos,
            ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC),
            TerminalActionPayload::pod,
            Identifier.STREAM_CODEC,
            TerminalActionPayload::action,
            ByteBufCodecs.compoundTagCodec(() -> NbtAccounter.create(MAX_ARGS_BYTES)),
            TerminalActionPayload::args,
            TerminalActionPayload::new);

    static void register() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE, CODEC);
        ServerPlayNetworking.registerGlobalReceiver(
                TYPE,
                (payload, context) -> Terminals.press(
                        context.player(), payload.pos(), payload.pod(), payload.action(), payload.args()));
    }

    @Override
    public Type<TerminalActionPayload> type() {
        return TYPE;
    }
}
