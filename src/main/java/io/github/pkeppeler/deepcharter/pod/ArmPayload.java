package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Serverbound: the operator pressed the attack button. It carries nothing: the server finds the pod the sender operates
 * and what its arm takes ({@link HullArm#pressBy}).
 */
public record ArmPayload() implements CustomPacketPayload {
    public static final Type<ArmPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hull_arm"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ArmPayload> CODEC = StreamCodec.unit(new ArmPayload());

    /** Registers the payload type and its receiver. */
    static void register() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE, CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TYPE, (payload, context) -> HullArm.pressBy(context.player()));
    }

    @Override
    public Type<ArmPayload> type() {
        return TYPE;
    }
}
