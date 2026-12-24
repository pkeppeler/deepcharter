package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Clientbound: where the others of the receiving player's charter are now (#2290), all of them each time. One who is
 * offline, a spectator or in another world is not in it.
 */
public record CrewPlacesPayload(List<Place> places) implements CustomPacketPayload {
    public static final Type<CrewPlacesPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "crew_places"));

    /**
     * One of them.
     *
     * @param depth how far below sea level, which counts across every layer
     */
    public record Place(String name, int x, int depth, int z) {
        private static final StreamCodec<ByteBuf, Place> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                Place::name,
                ByteBufCodecs.VAR_INT,
                Place::x,
                ByteBufCodecs.VAR_INT,
                Place::depth,
                ByteBufCodecs.VAR_INT,
                Place::z,
                Place::new);
    }

    public static final StreamCodec<ByteBuf, CrewPlacesPayload> CODEC =
            Place.CODEC.apply(ByteBufCodecs.list()).map(CrewPlacesPayload::new, CrewPlacesPayload::places);

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<CrewPlacesPayload> type() {
        return TYPE;
    }
}
