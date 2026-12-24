package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** The waypoint list's switch on the sender's own wreck (#2262): hide its marker, or show it again. */
public record WreckMarkerTogglePayload() implements CustomPacketPayload {
    public static final Type<WreckMarkerTogglePayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "wreck_marker_toggle"));
    public static final StreamCodec<ByteBuf, WreckMarkerTogglePayload> CODEC =
            StreamCodec.unit(new WreckMarkerTogglePayload());

    @Override
    public Type<WreckMarkerTogglePayload> type() {
        return TYPE;
    }
}
