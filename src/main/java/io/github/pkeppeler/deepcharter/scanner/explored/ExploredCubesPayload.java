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
 * Clientbound: some cubes of the receiving player's explored map in {@code level}, each whole and in its saved form
 * ({@link ExploredSection#unpack}), and first the readings that their numbers name and the client has not had yet.
 * {@code more} says that others wait, so the client can say that its map is not whole.
 */
public record ExploredCubesPayload(ResourceKey<Level> level, List<Reading> readings, List<Cube> cubes, boolean more)
        implements CustomPacketPayload {
    public static final Type<ExploredCubesPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "explored_cubes"));
    /** The most a packed cube can take: every block different, and nothing deflated. */
    private static final int MAX_CUBE = 5 * ExploredSection.BLOCKS;

    public static final StreamCodec<RegistryFriendlyByteBuf, ExploredCubesPayload> CODEC = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION),
            ExploredCubesPayload::level,
            Reading.STREAM.apply(ByteBufCodecs.list()),
            ExploredCubesPayload::readings,
            StreamCodec.composite(
                            ByteBufCodecs.LONG,
                            Cube::section,
                            ByteBufCodecs.byteArray(MAX_CUBE),
                            Cube::packed,
                            Cube::new)
                    .apply(ByteBufCodecs.list()),
            ExploredCubesPayload::cubes,
            ByteBufCodecs.BOOL,
            ExploredCubesPayload::more,
            ExploredCubesPayload::new);

    /** One cube, by {@link net.minecraft.core.SectionPos#asLong}. */
    @SuppressWarnings("ArrayRecordComponent") // never compared, and copied by neither side
    public record Cube(long section, byte[] packed) {}

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<ExploredCubesPayload> type() {
        return TYPE;
    }
}
