package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Where the receiving player's own wrecked Mole lies (#2262), sent to them alone by {@link WreckMarkers}; empty takes
 * the marker away.
 *
 * @param spot the wreck's place
 * @param shown false while the player has hidden its marker; it stays in their waypoint list
 */
public record WreckMarkerPayload(Optional<Spot> spot, boolean shown) implements CustomPacketPayload {
    public static final Type<WreckMarkerPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "wreck_marker"));

    /**
     * A wreck's place, as any layer can read it.
     *
     * @param x the wreck's block east
     * @param depth the wreck's depth below sea level, which counts across every layer
     * @param z the wreck's block south
     */
    public record Spot(int x, int depth, int z) {
        private static final StreamCodec<ByteBuf, Spot> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,
                Spot::x,
                ByteBufCodecs.VAR_INT,
                Spot::depth,
                ByteBufCodecs.VAR_INT,
                Spot::z,
                Spot::new);
    }

    public static final StreamCodec<ByteBuf, WreckMarkerPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.optional(Spot.CODEC),
            WreckMarkerPayload::spot,
            ByteBufCodecs.BOOL,
            WreckMarkerPayload::shown,
            WreckMarkerPayload::new);

    @Override
    public Type<WreckMarkerPayload> type() {
        return TYPE;
    }
}
