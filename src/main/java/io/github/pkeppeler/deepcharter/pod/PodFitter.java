package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * The fitter's watch (#713): from the fourth seat they cover lava with slag brick as the pod meets it, while the pilot
 * drives. The lining key starts and ends it. Each brick takes the time and comes from the stores of a lining by hand
 * ({@link PodLining}), but the pod is not held still, and only the lava and the open cells beside it are covered, never
 * the rest of the ring. The fitter's other work, the brick press, is {@link PodPress}.
 *
 * <p>Synced and not saved: a pod that is loaded again has nobody on watch.
 */
public final class PodFitter {
    private static final int VERSION = 1;

    /**
     * The watch.
     *
     * @param by     the fitter on watch; empty for no watch
     * @param used   bricks laid on it so far
     * @param laying whether there was lava to cover at the last look: the press is not worked then
     */
    public record State(Optional<UUID> by, int used, boolean laying) {
        public static final State NONE = new State(Optional.empty(), 0, false);
        public static final StreamCodec<ByteBuf, State> STREAM = StreamCodec.composite(
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC),
                State::by,
                ByteBufCodecs.VAR_INT,
                State::used,
                ByteBufCodecs.BOOL,
                State::laying,
                State::new);
    }

    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_fitter"),
            builder -> builder.initializer(() -> Versioned.of(State.NONE))
                    .syncWith(Versioned.streamCodec(VERSION, State.STREAM), AttachmentSyncPredicate.all()));

    private PodFitter() {}

    static void init() {
        PodEvents.AFTER_TICK.register(PodFitter::afterTick);
    }

    /** The watch in {@code pod}, or {@link State#NONE}. */
    public static State of(PodEntity pod) {
        return Versioned.readable(pod, STATE).orElse(State.NONE);
    }

    /** The fitter pressed the lining key: their watch starts or ends, or they are told why it does not start. */
    static void toggle(PodEntity pod, ServerPlayer fitter) {
        State state = of(pod);
        if (state.by().isPresent()) {
            end(pod);
            fitter.sendOverlayMessage(Component.translatable(
                    "deepcharter.pod.lining.stopped",
                    state.used(),
                    PodLining.available(pod, fitter, PodLining.of(pod))));
            return;
        }
        if (PodLining.working(pod)) {
            fitter.sendOverlayMessage(Component.translatable("deepcharter.pod.lining.pilot_works"));
            return;
        }
        if (!PodEvents.isPowered(pod)) {
            fitter.sendOverlayMessage(Component.translatable("deepcharter.pod.lining.no_power"));
            return;
        }
        if (!PodLining.hasBrick(pod, fitter)) {
            ranDry(pod, fitter);
            return;
        }
        PodSeats.keepFitter(pod, fitter);
        PodLining.modify(pod, PodLining.State::stocked);
        set(pod, new State(Optional.of(fitter.getUUID()), 0, false));
        fitter.sendOverlayMessage(
                Component.translatable("deepcharter.pod.lining.watch", Component.keybind("key.deepcharter.line_slab")));
    }

    private static void afterTick(PodEntity pod) {
        State state = of(pod);
        if (state.by().isEmpty()) {
            return;
        }
        if (!(pod.level().getPlayerByUUID(state.by().get()) instanceof ServerPlayer fitter)
                || !fitter.isAlive()
                || !PodSeat.isFitter(pod, fitter)) {
            end(pod);
            return;
        }
        if (!PodEvents.isPowered(pod)) {
            end(pod);
            fitter.sendOverlayMessage(Component.translatable("deepcharter.pod.lining.no_power"));
            return;
        }
        if (pod.tickCount % PodLiningTuning.DEFAULT.ticksPerBrick() == 0) {
            look(pod, fitter, state);
        }
    }

    /** Lays the next brick over the lava in reach, if there is any. */
    private static void look(PodEntity pod, ServerPlayer fitter, State state) {
        List<PodLining.Cell> cells = PodLining.plan(pod, false);
        if (cells.isEmpty()) {
            if (state.laying()) {
                set(pod, new State(state.by(), state.used(), false));
            }
            return;
        }
        if (!PodLining.hasBrick(pod, fitter)) {
            end(pod);
            ranDry(pod, fitter);
            return;
        }
        if (PodLining.mayUseStores(pod, fitter) && PodLining.of(pod).bricks() > 0) {
            PodLining.modify(pod, stores -> stores.takingBricks(1));
        } else {
            PodLining.takeCarried(fitter.getInventory());
        }
        PodLining.place(pod, cells.getFirst().pos());
        int used = state.used() + 1;
        set(pod, new State(state.by(), used, true));
        fitter.sendOverlayMessage(Component.translatable(
                "deepcharter.pod.lining.progress", used, PodLining.available(pod, fitter, PodLining.of(pod))));
    }

    private static void ranDry(PodEntity pod, ServerPlayer fitter) {
        PodLining.modify(pod, PodLining.State::ranDry);
        PodLining.outOfBrick(pod, fitter);
    }

    private static void end(PodEntity pod) {
        set(pod, State.NONE);
    }

    private static void set(PodEntity pod, State state) {
        pod.setAttached(STATE, Versioned.of(state));
    }
}
