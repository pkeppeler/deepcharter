package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * The growth that holds a wreck to the ground (#920): the Badger's, on its shrine. A grown-in pod takes no tow line
 * ({@link PodTowing}) until every strand is cut. It is saved with the pod, with whether the Hush is awake over it, so a
 * restart, or a crew that leaves and comes back, finds both as they were. A pod with none was never grown in, or a
 * world from before #920 has moved it.
 *
 * <p>An unreadable growth reads as none: the wreck can be towed, so nobody loses the Badger to it.
 */
public final class PodGrowth {
    public static final int VERSION = 1;

    /**
     * How far a wreck is grown in.
     *
     * @param cutsLeft cuts until it is free; 0 is free
     * @param awake    whether the Hush is awake over it
     */
    public record State(int cutsLeft, boolean awake) {
        public static final State NONE = new State(0, false);
        private static final MapCodec<State> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Codec.intRange(0, 10_000).fieldOf("cuts_left").forGetter(State::cutsLeft),
                        Codec.BOOL.fieldOf("awake").forGetter(State::awake))
                .apply(instance, State::new));
        private static final StreamCodec<ByteBuf, State> STREAM = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, State::cutsLeft, ByteBufCodecs.BOOL, State::awake, State::new);
    }

    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_growth"),
            builder -> builder.persistent(Versioned.codec(VERSION, State.BODY))
                    .initializer(() -> Versioned.of(State.NONE))
                    .syncWith(Versioned.streamCodec(VERSION, State.STREAM), AttachmentSyncPredicate.all()));

    private PodGrowth() {}

    /** Loads the class, so that the attachment is registered at start-up. */
    static void init() {}

    /** The pod's growth; {@link State#NONE} when it has none, or one that cannot be read. Safe on either side. */
    public static State of(PodEntity pod) {
        return Versioned.readable(pod, STATE).orElse(State.NONE);
    }

    /** Whether the pod has a growth on record, cut or not. */
    public static boolean isRecorded(PodEntity pod) {
        return pod.hasAttached(STATE);
    }

    /** Whether growth still holds the pod down. */
    public static boolean holds(PodEntity pod) {
        return of(pod).cutsLeft() > 0;
    }

    /** Server only. Leaves a growth that cannot be read as it is. */
    public static void set(PodEntity pod, State state) {
        if (!isRecorded(pod) || Versioned.readable(pod, STATE).isPresent()) {
            pod.setAttached(STATE, Versioned.of(state));
        }
    }
}
