package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Serverbound: the navigator has held the ping key for a burst (#928). It carries nothing: the server finds the pod the
 * sender rides and decides ({@link PodSonarBurst#burstBy}).
 */
public record SonarBurstPayload() implements CustomPacketPayload {
    public static final Type<SonarBurstPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "sonar_burst"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SonarBurstPayload> CODEC =
            StreamCodec.unit(new SonarBurstPayload());

    /** Registers the payload type and its receiver. */
    static void register() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE, CODEC);
        ServerPlayNetworking.registerGlobalReceiver(
                TYPE, (payload, context) -> PodSonarBurst.burstBy(context.player()));
    }

    @Override
    public Type<SonarBurstPayload> type() {
        return TYPE;
    }
}
