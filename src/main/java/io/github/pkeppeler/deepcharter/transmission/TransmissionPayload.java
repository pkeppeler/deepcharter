package io.github.pkeppeler.deepcharter.transmission;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Clientbound: one transmission for the receiving player, with the values of its two fields. The client looks the transmission up in
 * its own {@link TransmissionCatalog}, translates it, and replaces {@code [CHARTER]} and {@code [DIRECTOR]} in the text.
 *
 * @param charter  the charter's name, for {@code [CHARTER]}
 * @param director the Director's name, for {@code [DIRECTOR]}
 * @param filed    how many earlier transmissions went straight into the comms log ahead of this one, when a member who
 *                 joined later hears only the latest (#1954), or a crew is caught up (#2752); 0 otherwise
 * @param deaths   the charter's Continuity Events, for {@code [DEATHS]}
 * @param crew     the names of the charter's members, the receiving player's first, for {@code [CREW]}
 */
public record TransmissionPayload(
        Identifier transmission, String charter, String director, int filed, int deaths, List<String> crew)
        implements CustomPacketPayload {
    public static final Type<TransmissionPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "transmission"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TransmissionPayload> CODEC = StreamCodec.composite(
            Identifier.STREAM_CODEC,
            TransmissionPayload::transmission,
            ByteBufCodecs.STRING_UTF8,
            TransmissionPayload::charter,
            ByteBufCodecs.STRING_UTF8,
            TransmissionPayload::director,
            ByteBufCodecs.VAR_INT,
            TransmissionPayload::filed,
            ByteBufCodecs.VAR_INT,
            TransmissionPayload::deaths,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()),
            TransmissionPayload::crew,
            TransmissionPayload::new);

    public TransmissionPayload {
        crew = List.copyOf(crew);
        if (filed < 0 || deaths < 0) {
            throw new IllegalArgumentException("filed and deaths are counts: " + filed + ", " + deaths);
        }
    }

    // test-seam: a client test shows a transmission for a charter with no members named and no deaths
    public TransmissionPayload(Identifier transmission, String charter, String director, int filed) {
        this(transmission, charter, director, filed, 0, List.of());
    }

    // test-seam: the same, with nothing filed ahead of it
    public TransmissionPayload(Identifier transmission, String charter, String director) {
        this(transmission, charter, director, 0, 0, List.of());
    }

    /** Registers the payload type. */
    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<TransmissionPayload> type() {
        return TYPE;
    }
}
