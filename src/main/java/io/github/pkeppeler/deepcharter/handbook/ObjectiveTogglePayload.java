package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** The dismiss key asking to hide the current objective line, or to show the one it hid. */
public record ObjectiveTogglePayload() implements CustomPacketPayload {
    public static final Type<ObjectiveTogglePayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "objective_toggle"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ObjectiveTogglePayload> CODEC =
            StreamCodec.unit(new ObjectiveTogglePayload());

    @Override
    public Type<ObjectiveTogglePayload> type() {
        return TYPE;
    }
}
