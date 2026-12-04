package io.github.pkeppeler.deepcharter.terminal;

import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * The pods a pod terminal may serve a player and the one it serves now ({@link PodPick}, #1657), chosen by the server,
 * so a screen names the pod an action will use and can offer the others. A terminal that acts on no parked pod sends
 * {@link #NONE}.
 *
 * @param pods     the pods parked at the terminal that the player may use, in the order {@link PodPick} ranks them
 * @param selected the one the terminal serves: one of {@code pods}, or empty when there are none
 */
public record PodChoice(List<Option> pods, Optional<UUID> selected) {
    public static final PodChoice NONE = new PodChoice(List.of(), Optional.empty());

    /**
     * One pod on offer.
     *
     * @param serial its registration serial, or empty for an unowned pod, which has none
     * @param paint  the paint it wears ({@link PodCoat#paintOf}), so the switch shows it beside the serial (#1601);
     *               empty for an unowned pod, which wears none
     */
    public record Option(UUID id, String serial, Optional<HullPaint> paint) {
        public static final StreamCodec<ByteBuf, Option> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC,
                Option::id,
                ByteBufCodecs.STRING_UTF8,
                Option::serial,
                ByteBufCodecs.optional(HullPaint.STREAM_CODEC),
                Option::paint,
                Option::new);

        /** Refuses, on the wire too, a paint on a pod with no serial: an unowned pod wears none. */
        public Option {
            if (serial.isEmpty() && paint.isPresent()) {
                throw new IllegalArgumentException("an unowned pod wears no paint, got " + paint.get());
            }
        }
    }

    public static final StreamCodec<ByteBuf, PodChoice> STREAM_CODEC = StreamCodec.composite(
            Option.STREAM_CODEC.apply(ByteBufCodecs.list()),
            PodChoice::pods,
            ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC),
            PodChoice::selected,
            PodChoice::new);

    /** Refuses, on the wire too, a selection that is not on offer or a list with none selected. */
    public PodChoice {
        pods = List.copyOf(pods);
        if (selected.isPresent() == pods.isEmpty()) {
            throw new IllegalArgumentException(
                    "a pod is selected exactly when one is on offer: " + pods + ", " + selected);
        }
        if (selected.isPresent() && pods.stream().noneMatch(pod -> pod.id().equals(selected.get()))) {
            throw new IllegalArgumentException("the selected pod " + selected.get() + " is not on offer");
        }
    }

    /** The selected pod's option, or empty when none is on offer. */
    public Optional<Option> current() {
        return selected.flatMap(
                id -> pods.stream().filter(pod -> pod.id().equals(id)).findFirst());
    }

    /** The pod before the selected one, wrapping round, or empty when fewer than two are on offer. */
    public Optional<Option> previous() {
        if (pods.size() < 2) {
            return Optional.empty();
        }
        return current().map(now -> pods.get((pods.indexOf(now) + pods.size() - 1) % pods.size()));
    }

    /** The pod after the selected one, wrapping round, or empty when fewer than two are on offer. */
    public Optional<Option> next() {
        if (pods.size() < 2) {
            return Optional.empty();
        }
        return current().map(now -> pods.get((pods.indexOf(now) + 1) % pods.size()));
    }
}
