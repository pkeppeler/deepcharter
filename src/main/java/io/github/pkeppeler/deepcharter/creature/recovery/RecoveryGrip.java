package io.github.pkeppeler.deepcharter.creature.recovery;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * What a Recovery unit on a hull has come to (#930), for the gauges and the arm of whoever is aboard. The unit itself
 * decides; this is what the clients are told of it. Not saved: a unit is not, so a pod that loads is free.
 *
 * @param spot the place on the hull it holds
 * @param hose the ores in its hose, which are still in the hold
 * @param next seconds until the next; 0 while its siphon stands still, with nobody aboard
 * @param cut  seconds of the drill key that still break it
 */
public record RecoveryGrip(HullSpot spot, int hose, int next, int cut) {
    public static final int VERSION = 1;

    private static final StreamCodec<ByteBuf, RecoveryGrip> STREAM = StreamCodec.composite(
            HullSpot.STREAM,
            RecoveryGrip::spot,
            ByteBufCodecs.VAR_INT,
            RecoveryGrip::hose,
            ByteBufCodecs.VAR_INT,
            RecoveryGrip::next,
            ByteBufCodecs.VAR_INT,
            RecoveryGrip::cut,
            RecoveryGrip::new);

    private static final AttachmentType<Versioned<Optional<RecoveryGrip>>> TYPE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "recovery_grip"),
            builder -> builder.initializer(() -> Versioned.of(Optional.empty()))
                    .syncWith(
                            Versioned.streamCodec(VERSION, ByteBufCodecs.optional(STREAM)),
                            AttachmentSyncPredicate.all()));

    /** Loads the class, so that the attachment is registered at start-up on both sides. */
    static void init() {}

    /** The grip on {@code pod}, if a unit holds it. Either side. */
    public static Optional<RecoveryGrip> of(PodEntity pod) {
        return Versioned.readable(pod, TYPE).flatMap(grip -> grip);
    }

    static void write(PodEntity pod, Optional<RecoveryGrip> grip) {
        if (!of(pod).equals(grip)) {
            pod.setAttached(TYPE, Versioned.of(grip));
        }
    }
}
