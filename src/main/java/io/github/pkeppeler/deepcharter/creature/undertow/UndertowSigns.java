package io.github.pkeppeler.deepcharter.creature.undertow;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * What the Undertow (#922) does to one pod, or to one person in the water: the gauges' lines, the drift of the silt and
 * the water's push on a swimmer all read this, and nothing else of the fight reaches a client but what a ping shows
 * ({@link Picture}). For this session only: a fight that is loaded again writes it afresh.
 */
public final class UndertowSigns {
    public static final int VERSION = 1;

    /** What it is doing to the one who carries the sign. */
    public enum Does {
        /** Nothing: it is far off, asleep, or circles. */
        NOTHING,
        /** It wakes: nothing moves yet. */
        STIRS,
        /** It lies still and the silt drifts toward it: its draw is about to carry them. */
        DRIFTS,
        /** Its draw carries them toward it. */
        PULLS,
        /**
         * It draws or throws, and rock, or the drill's bite, keeps the water off them. The flow is what goes by: the
         * silt still shows where it lies.
         */
        SHELTERED,
        /** It holds the pod in its coils. */
        COILS,
        /** A charge has hurt it: the water is about to be thrown. */
        GATHERS,
        /** The water throws them off. */
        THROWS;

        private static final StreamCodec<ByteBuf, Does> STREAM =
                ByteBufCodecs.idMapper(i -> values()[i], Does::ordinal);
    }

    /**
     * What it does to one of them now.
     *
     * @param does    what it does to them now
     * @param flow    the way the water goes and how fast, in blocks a tick; zero where it is still
     * @param coils   coils still round the pod
     * @param seconds seconds until what {@code does} warns of: the first circle, the draw, the crush, the throw; 0 once
     *                it is here
     */
    public record Signs(Does does, Vec3 flow, int coils, int seconds) {
        public static final Signs NONE = new Signs(Does.NOTHING, Vec3.ZERO, 0, 0);
        private static final StreamCodec<ByteBuf, Signs> STREAM = StreamCodec.composite(
                Does.STREAM,
                Signs::does,
                Vec3.STREAM_CODEC,
                Signs::flow,
                ByteBufCodecs.VAR_INT,
                Signs::coils,
                ByteBufCodecs.VAR_INT,
                Signs::seconds,
                Signs::new);

        public Signs {
            if (!isFinite(flow)
                    || coils < 0
                    || coils > UndertowTuning.DEFAULT.coil().coils()
                    || seconds < 0) {
                throw new IllegalArgumentException(
                        "no sign of the Undertow's: flow " + flow + ", " + coils + " coils, " + seconds + " s");
            }
        }
    }

    private static boolean isFinite(Vec3 at) {
        return Double.isFinite(at.x) && Double.isFinite(at.y) && Double.isFinite(at.z);
    }

    public static final AttachmentType<Versioned<Signs>> SIGNS = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "undertow_signs"),
            builder -> builder.initializer(() -> Versioned.of(Signs.NONE))
                    .syncWith(Versioned.streamCodec(VERSION, Signs.STREAM), AttachmentSyncPredicate.all()));

    /** Lairs a ping can reach into at most: they lie two lairs' width apart, farther than a ping goes. */
    private static final int MOST_BODIES = 2;

    /**
     * What the last two pings of a pod showed of the body: the parts of its middle line within the ping's range.
     *
     * @param at     the game time of the last ping that found any of it
     * @param body   that ping's parts
     * @param before the parts of the ping before it, faint on the scope, so that two pings tell which way it goes
     * @param mouth  where it lies still and draws from; empty when it swam
     */
    public record Picture(long at, List<Part> body, List<Part> before, Optional<Vec3> mouth) {
        public static final Picture NONE = new Picture(Long.MIN_VALUE / 2, List.of(), List.of(), Optional.empty());
        private static final StreamCodec<ByteBuf, Picture> STREAM = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG,
                Picture::at,
                Part.STREAM.apply(ByteBufCodecs.list()),
                Picture::body,
                Part.STREAM.apply(ByteBufCodecs.list()),
                Picture::before,
                ByteBufCodecs.optional(Vec3.STREAM_CODEC),
                Picture::mouth,
                Picture::new);

        public Picture {
            body = List.copyOf(body);
            before = List.copyOf(before);
            int most = UndertowTuning.DEFAULT.body().points();
            if (body.size() > MOST_BODIES * most || before.size() > MOST_BODIES * most) {
                throw new IllegalArgumentException("a ping shows " + body.size() + " and " + before.size()
                        + " parts, of " + most + " each at most");
            }
        }
    }

    /**
     * One point of the body as a ping shows it.
     *
     * @param at     the point of its middle line
     * @param girth  blocks from there to its side
     * @param joined whether the body goes on from the part before this one in the list; false where it left the range
     */
    public record Part(Vec3 at, float girth, boolean joined) {
        private static final StreamCodec<ByteBuf, Part> STREAM = StreamCodec.composite(
                Vec3.STREAM_CODEC,
                Part::at,
                ByteBufCodecs.FLOAT,
                Part::girth,
                ByteBufCodecs.BOOL,
                Part::joined,
                Part::new);

        public Part {
            if (!isFinite(at) || !Float.isFinite(girth) || girth < 0) {
                throw new IllegalArgumentException("no part of its body: " + girth + " wide at " + at);
            }
        }
    }

    public static final AttachmentType<Versioned<Picture>> PICTURE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "undertow_picture"),
            builder -> builder.initializer(() -> Versioned.of(Picture.NONE))
                    .syncWith(Versioned.streamCodec(VERSION, Picture.STREAM), AttachmentSyncPredicate.all()));

    /** Whether it is awake in the waters a pod is in, whatever it does: other creatures hold still then. */
    public static final AttachmentType<Versioned<Boolean>> NEAR = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "undertow_near"),
            builder -> builder.initializer(() -> Versioned.of(false))
                    .syncWith(Versioned.streamCodec(VERSION, ByteBufCodecs.BOOL), AttachmentSyncPredicate.all()));

    private UndertowSigns() {}

    /** Loads the class, so that the attachments are registered at start-up. */
    static void init() {}

    /** What it does to {@code body}, a pod or a person in the water. Either side. */
    public static Signs of(AttachmentTarget body) {
        return Versioned.readable(body, SIGNS).orElse(Signs.NONE);
    }

    /** What the last pings of {@code pod} showed of it. Either side. */
    public static Picture picture(AttachmentTarget pod) {
        return Versioned.readable(pod, PICTURE).orElse(Picture.NONE);
    }

    /** Whether it is awake in the waters that {@code pod} is in. Either side. */
    public static boolean isNear(AttachmentTarget pod) {
        return Versioned.readable(pod, NEAR).orElse(false);
    }

    /** Server only. */
    static void setNear(Entity pod, boolean near) {
        if (isNear(pod) != near) {
            pod.setAttached(NEAR, Versioned.of(near));
        }
    }

    /** Server only. Writes nothing that is there already, so nothing is sent for a pod nothing happens to. */
    static void show(Entity body, Signs signs) {
        if (!of(body).equals(signs)) {
            body.setAttached(SIGNS, Versioned.of(signs));
        }
    }
}
