package io.github.pkeppeler.deepcharter.terminal;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Clientbound: the terminal at {@code pos} has nothing more to show the player (it is gone, out of reach, or they are
 * on no charter), so its page closes, and the action bar's line that says why is in view.
 */
public record TerminalClosedPayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<TerminalClosedPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "terminal_closed"));
    public static final StreamCodec<ByteBuf, TerminalClosedPayload> CODEC =
            BlockPos.STREAM_CODEC.map(TerminalClosedPayload::new, TerminalClosedPayload::pos);

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<TerminalClosedPayload> type() {
        return TYPE;
    }
}
