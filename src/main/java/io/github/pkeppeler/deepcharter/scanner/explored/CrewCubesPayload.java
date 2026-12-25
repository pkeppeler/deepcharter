package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Clientbound: what the rest of the receiving player's charter remembers of some cubes of {@code level}, where that
 * says more than the player's own map (#2290). As {@link ExploredCubesPayload}, with numbers of its own. It says
 * nothing of whose memory a block is.
 *
 * @param afresh the client first forgets all it was sent before, and the numbers start again
 * @param gone cubes it was sent that it is to forget: the player knows all of it now, or who knew it has left
 */
public record CrewCubesPayload(
        ResourceKey<Level> level,
        boolean afresh,
        List<Reading> readings,
        List<ExploredCubesPayload.Cube> cubes,
        List<Long> gone,
        boolean more)
        implements CustomPacketPayload {
    public static final Type<CrewCubesPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "crew_cubes"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CrewCubesPayload> CODEC = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION),
            CrewCubesPayload::level,
            ByteBufCodecs.BOOL,
            CrewCubesPayload::afresh,
            Reading.STREAM.apply(ByteBufCodecs.list()),
            CrewCubesPayload::readings,
            ExploredCubesPayload.Cube.CODEC.apply(ByteBufCodecs.list()),
            CrewCubesPayload::cubes,
            ByteBufCodecs.LONG.apply(ByteBufCodecs.list()),
            CrewCubesPayload::gone,
            ByteBufCodecs.BOOL,
            CrewCubesPayload::more,
            CrewCubesPayload::new);

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<CrewCubesPayload> type() {
        return TYPE;
    }
}
