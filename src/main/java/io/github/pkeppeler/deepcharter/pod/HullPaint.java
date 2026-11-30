package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;

/**
 * The hull paints a pod can wear (#1601): a palette swap on the shared detail kit, so the pods of one crew read apart
 * in the world and on a terminal's pod switch. Each paint's colours are theme data on the client ({@code
 * theme/pod.json}, {@code PodPaintLook}); here a paint is only its id, which a saved coat stores and the wire sends by
 * ordinal. Both are permanent: append a paint, never reorder or rename one ({@code PodCoatTest} pins them).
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
     * The paint a pod wears from the day it is made until its pilot picks one: a function of its serial alone, so the
     * server and every client agree with nothing to sync, and it is chosen when the pod is registered (made, bought or
     * restored). The serial's hash steps by one as its last digit does, so {@code MOLE-0001}, {@code MOLE-0002} and
     * {@code MOLE-0003} wear three different paints, and each chassis starts the round at its own place.
     */
    public static HullPaint stockFor(String serial) {
        return values()[Math.floorMod(serial.hashCode(), values().length)];
    }
}
