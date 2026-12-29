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
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * The fitter's watch (#713): from the fourth seat they cover lava with slag brick as the pod meets it, while the pilot
 * drives. The lining key starts and ends it. Each brick takes the time and comes from the stores of a lining by hand
 * ({@link PodLining}), but the pod is not held still, and only the lava and the open cells beside it are covered, never
 * the rest of the ring, nor a lid over the pod: it would shut a climbing pod in, as no drill goes up (ADR 0260). The
 * fitter's other work, the brick press, is {@link PodPress}.
 *
 * <p>Synced and not saved: a pod that is loaded again has nobody on watch.
 */
public final class PodFitter {
    private static final int VERSION = 1;
    /** Ticks after the last brick that the watch still reads as covering: a line that goes sooner cannot be read. */
    private static final int SHOWN_TICKS = 40;

    /**
     * The watch.
     *
     * @param by     the fitter on watch; empty for no watch
     * @param used   bricks laid on it so far
     * @param laying whether there was lava to cover at the last look: the press is not worked then
     * @param shown  whether the readouts say that lava is covered: while it is, and {@link #SHOWN_TICKS} after
     * @param laidAt the pod's tick count as the last brick was laid
     * @param above  whether the readouts say that lava over the pod is left open: while it is, and as long after
     * @param overAt the pod's tick count at the last look that found lava over it
     */
    public record State(
            Optional<UUID> by, int used, boolean laying, boolean shown, int laidAt, boolean above, int overAt) {
        public static final State NONE = new State(Optional.empty(), 0, false, false, 0, false, 0);
        public static final StreamCodec<ByteBuf, State> STREAM = StreamCodec.composite(
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC),
                State::by,
                ByteBufCodecs.VAR_INT,
                State::used,
                ByteBufCodecs.BOOL,
                State::laying,
                ByteBufCodecs.BOOL,
                State::shown,
                ByteBufCodecs.VAR_INT,
                State::laidAt,
                ByteBufCodecs.BOOL,
                State::above,
                ByteBufCodecs.VAR_INT,
                State::overAt,
                State::new);

        /** This watch after a look at {@code tick} that found lava over the pod, or none. */
        private State over(boolean lava, int tick) {
            boolean said = lava || (above && tick - overAt < SHOWN_TICKS);
            return new State(by, used, laying, shown, laidAt, said, lava ? tick : overAt);
        }

        private State covered(int tick) {
            return new State(by, used, false, shown && tick - laidAt < SHOWN_TICKS, laidAt, above, overAt);
        }

        private State laid(int tick) {
            return new State(by, used + 1, true, true, tick, above, overAt);
        }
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

    /** Whether {@code rider} is the fitter who keeps {@code pod}'s lava watch. */
    static boolean isOnWatch(PodEntity pod, Entity rider) {
        return of(pod).by().filter(rider.getUUID()::equals).isPresent();
    }

    /** Whether a fitter is aboard who has a brick to lay, of the rack or of their pack. Server side. */
    static boolean stocked(PodEntity pod) {
        return pod.getPassengers().stream()
                .anyMatch(rider -> rider instanceof ServerPlayer fitter
                        && PodSeat.isFitter(pod, fitter)
                        && PodLining.hasBrick(pod, fitter));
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
        if (unreadable(pod, fitter)) {
            return;
        }
        if (!PodLining.hasBrick(pod, fitter)) {
            ranDry(pod, fitter);
            return;
        }
        PodSeats.keepFitter(pod, fitter);
        PodLining.modify(pod, PodLining.State::stocked);
        set(pod, new State(Optional.of(fitter.getUUID()), 0, false, false, 0, false, 0));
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
            look(pod, fitter, state.over(PodLavaWatch.lavaAbove(pod), pod.tickCount));
        }
    }

    /** Lays the next brick over the lava in reach, if there is any. */
    private static void look(PodEntity pod, ServerPlayer fitter, State state) {
        List<BlockPos> cells = PodLining.watchCells(pod);
        if (cells.isEmpty()) {
            State now = state.covered(pod.tickCount);
            if (!now.equals(of(pod))) {
                set(pod, now);
            }
            return;
        }
        if (unreadable(pod, fitter)) {
            end(pod);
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
        PodLining.place(pod, cells.getFirst());
        // The panel counts the bricks. A line of its own here would wipe the one that says why a batch just ended.
        set(pod, state.laid(pod.tickCount));
    }

    /** Whether the pod's stores cannot be read, which {@code fitter} is told: they would read as no brick. */
    private static boolean unreadable(PodEntity pod, ServerPlayer fitter) {
        if (PodLining.readable(pod).isPresent()) {
            return false;
        }
        fitter.sendOverlayMessage(Component.translatable("deepcharter.pod.press.unreadable"));
        return true;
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
