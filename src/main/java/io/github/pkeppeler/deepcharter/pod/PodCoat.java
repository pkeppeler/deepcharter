package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * The paint a pilot picked for a pod (ADR 0130); without a pick the pod wears its serial's stock paint, so a coat needs
 * no saved state until then. {@link #paintOf} is read on render and terminal paths and never throws: an unreadable coat
 * shows the stock paint.
 *
 * @param chosen the picked paint, or empty while the pod wears its stock paint (its first pick then free)
 */
public record PodCoat(Optional<HullPaint> chosen) {
    public static final int VERSION = 1;
    public static final PodCoat STOCK = new PodCoat(Optional.empty());

    static final MapCodec<PodCoat> BODY =
            HullPaint.CODEC.optionalFieldOf("chosen").xmap(PodCoat::new, PodCoat::chosen);
    public static final StreamCodec<ByteBuf, PodCoat> STREAM =
            ByteBufCodecs.optional(HullPaint.STREAM_CODEC).map(PodCoat::new, PodCoat::chosen);

    public static final AttachmentType<Versioned<PodCoat>> COAT = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_coat"),
            builder -> builder.persistent(Versioned.codec(VERSION, BODY))
                    .initializer(() -> Versioned.of(STOCK))
                    .syncWith(Versioned.streamCodec(VERSION, STREAM), AttachmentSyncPredicate.all()));

    /** Loads the class, so the attachment is registered at startup on both sides. */
    static void init() {}

    /**
     * The paint {@code pod} wears, on either side: the one picked for it, else its stock paint; empty for a pod with no
     * registration. Never throws.
     */
    public static Optional<HullPaint> paintOf(PodEntity pod) {
        return PodComponents.registration(pod)
                .map(registration -> Versioned.readable(pod, COAT)
                        .flatMap(PodCoat::chosen)
                        .orElse(HullPaint.stockFor(registration.serial())));
    }

    /**
     * Whether {@code pod}'s next pick is its free first one. An unreadable coat is not: nothing is given away on it.
     */
    public static boolean firstPickFree(PodEntity pod) {
        return Versioned.readable(pod, COAT)
                .map(coat -> coat.chosen().isEmpty())
                .orElse(false);
    }

    /**
     * Paints {@code pod} with {@code paint}, as a pilot's pick. Throws on an unreadable coat: an explicit action.
     */
    public static void paint(PodEntity pod, HullPaint paint) {
        Versioned.modifyOrThrow(pod, COAT, coat -> new PodCoat(Optional.of(paint)));
    }
}
