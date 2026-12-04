package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;

/**
 * The hull paints a pod can wear (ADR 0130). Colours are client theme data; the server knows a paint by its id (saved)
 * and its ordinal (on the wire), so append a paint, never reorder or rename one ({@code PodCoatTest} pins both).
 */
public enum HullPaint implements StringRepresentable {
    SAND("sand"),
    RUST("rust"),
    COBALT("cobalt"),
    MOSS("moss"),
    OCHRE("ochre"),
    PLUM("plum");

    public static final Codec<HullPaint> CODEC = StringRepresentable.fromEnum(HullPaint::values);
    /** Refuses an ordinal no paint has: {@code values()[ordinal]} throws, which disconnects the client. */
    public static final StreamCodec<ByteBuf, HullPaint> STREAM_CODEC =
            ByteBufCodecs.idMapper(ordinal -> values()[ordinal], HullPaint::ordinal);

    private final String id;

    HullPaint(String id) {
        this.id = id;
    }

    @Override
    public String getSerializedName() {
        return id;
    }

    public String id() {
        return id;
    }

    /** The lang key of the paint's name, such as {@code deepcharter.pod.paint.rust}. */
    public String nameKey() {
        return "deepcharter.pod.paint." + id;
    }

    /** The paint named {@code id}, or empty for an id no paint has. */
    public static Optional<HullPaint> byId(String id) {
        for (HullPaint paint : values()) {
            if (paint.id.equals(id)) {
                return Optional.of(paint);
            }
        }
        return Optional.empty();
    }

    /**
     * The paint a pod wears until its pilot picks one: a function of the serial alone, so every client agrees with
     * nothing to sync. The hash steps by one with the last digit, so consecutive serials of a chassis differ.
     */
    public static HullPaint stockFor(String serial) {
        return values()[Math.floorMod(serial.hashCode(), values().length)];
    }
}
