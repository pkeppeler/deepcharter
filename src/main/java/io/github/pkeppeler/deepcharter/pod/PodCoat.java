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
 * The paint a pod wears (#1601, ADR 0130): each pod its own, so a crew's pods read apart. A registered pod wears its
 * stock paint ({@link HullPaint#stockFor}, from its serial) until a pilot picks one at the hangar console, and the pick
 * is kept with the pod: saved, synced to every client that tracks it, and carried through a breach and a wreck's
 * restore. A pod with no registration wears none (it keeps the model's stock look), and a wreck's own texture is never
 * painted.
 *
 * <p>The coat is read on render and terminal paths, so {@link #paintOf} never throws: an unreadable coat (a newer
 * build's) reads as the stock paint, which is what the pod showed before it was picked.
 *
 * @param chosen the paint a pilot picked, or empty while the pod wears its stock paint; the first pick is free and
 *               every later one a repaint ({@code HangarTuning#repaintPrice})
 */
public record PodCoat(Optional<HullPaint> chosen) {
    public static final int VERSION = 1;
    public static final PodCoat STOCK = new PodCoat(Optional.empty());

    static final MapCodec<PodCoat> BODY =
            HullPaint.CODEC.optionalFieldOf("chosen").xmap(PodCoat::new, PodCoat::chosen);
    static final StreamCodec<ByteBuf, PodCoat> STREAM =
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
