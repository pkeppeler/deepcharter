package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.netty.buffer.ByteBuf;
import java.util.Locale;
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
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * The brick press (#2508): somebody aboard turns the hopper's spoil into slag brick, a batch at a time, while the pod
 * stands still. The button in the pod's screen is the only thing that starts a batch ({@link #start}), and it presses
 * nothing after its last brick. A brick costs the spoil it costs at the ore processor and goes to the rack, or to the
 * pack of whoever works the press once the rack is full. What ends a batch early is a {@link Halt}, and spoil that was
 * not pressed stays in the hopper.
 *
 * <p>The batch is synced and not saved: a pod that is loaded again, or carried over a breach, presses nothing.
 */
public final class PodPress {
    private static final int VERSION = 1;
    /** Blocks a tick, squared, under which the pod stands still: a pod at rest does not move at all. */
    private static final double STILL = 1.0e-6;

    /**
     * The batch being pressed.
     *
     * @param by     who works the press; empty for no batch
     * @param from   the pod's tick count as it began
     * @param made   bricks pressed so far
     * @param packed how many of them went to the pack
     * @param batch  bricks it is for
     */
    public record State(Optional<UUID> by, int from, int made, int packed, int batch) {
        public static final State NONE = new State(Optional.empty(), 0, 0, 0, 0);
        public static final StreamCodec<ByteBuf, State> STREAM = StreamCodec.composite(
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC),
                State::by,
                ByteBufCodecs.VAR_INT,
                State::from,
                ByteBufCodecs.VAR_INT,
                State::made,
                ByteBufCodecs.VAR_INT,
                State::packed,
                ByteBufCodecs.VAR_INT,
                State::batch,
                State::new);

        /** True while a batch is being pressed. */
        public boolean working() {
            return by.isPresent();
        }

        private State pressed(boolean toRack) {
            return new State(by, from, made + 1, packed + (toRack ? 0 : 1), batch);
        }
    }

    /** Synced, not persistent: see the class comment. */
    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_press"),
            builder -> builder.initializer(() -> Versioned.of(State.NONE))
                    .syncWith(Versioned.streamCodec(VERSION, State.STREAM), AttachmentSyncPredicate.all()));

    /** Why the press does not start, or stops before its batch is done, in the order they are checked. */
    public enum Halt {
        /** No press that works, for want of the part or of a chassis or charter it counts for. */
        NO_PRESS,
        NO_HOPPER,
        /** Whoever works it is not aboard. */
        NOT_ABOARD,
        /** A wreck, or a pod with an empty tank. */
        NO_POWER,
        /** The arm that lines and the press are not worked at once. */
        LINING,
        /** The pod drives, drills, flies, falls or is pulled. */
        MOVING,
        /** The hopper and rack were saved by another version of the mod. */
        UNREADABLE,
        NO_SPOIL,
        NO_ROOM;

        /** What it says, by itself at a press of the button and after the count when it ends a batch. */
        public Component line() {
            String key = "deepcharter.pod.press." + name().toLowerCase(Locale.ROOT);
            return this == NO_SPOIL
                    ? Component.translatable(key, PodLiningTuning.DEFAULT.spoilPerBrick())
                    : Component.translatable(key);
        }
    }

    private PodPress() {}

    static void init() {
        PodEvents.AFTER_TICK.register(PodPress::afterTick);
    }

    /** Whether the pod has a brick press that works. */
    public static boolean fitted(PodEntity pod) {
        return PodComponents.effectiveTier(pod, ComponentTrack.BRICK_PRESS) > 0;
    }

    /** The batch being pressed, or {@link State#NONE}. */
    public static State of(PodEntity pod) {
        return Versioned.readable(pod, STATE).orElse(State.NONE);
    }

    /**
     * {@code player} pressed the button in the pod's screen: begins a batch, or says why not. Nothing for a batch
     * under way.
     */
    static Optional<Halt> start(PodEntity pod, ServerPlayer player) {
        if (of(pod).working()) {
            return Optional.empty();
        }
        Optional<Halt> halt = halt(pod, player);
        if (halt.isEmpty()) {
            int makeable = PodLining.of(pod).spoil() / PodLiningTuning.DEFAULT.spoilPerBrick();
            int batch = Math.min(PodPressTuning.DEFAULT.batch(), makeable);
            set(pod, new State(Optional.of(player.getUUID()), pod.tickCount, 0, 0, batch));
        }
        return halt;
    }

    /** Why {@code player} cannot press a brick in {@code pod} now. */
    private static Optional<Halt> halt(PodEntity pod, ServerPlayer player) {
        if (!fitted(pod)) {
            return Optional.of(Halt.NO_PRESS);
        }
        if (!PodLining.hasHopper(pod)) {
            return Optional.of(Halt.NO_HOPPER);
        }
        if (player.getVehicle() != pod || !PodLining.mayUseStores(pod, player)) {
            return Optional.of(Halt.NOT_ABOARD);
        }
        if (!PodEvents.isPowered(pod)) {
            return Optional.of(Halt.NO_POWER);
        }
        if (PodLining.working(pod)) {
            return Optional.of(Halt.LINING);
        }
        if (!still(pod)) {
            return Optional.of(Halt.MOVING);
        }
        Optional<PodLining.State> stores = PodLining.readable(pod);
        if (stores.isEmpty()) {
            return Optional.of(Halt.UNREADABLE);
        }
        if (stores.get().spoil() < PodLiningTuning.DEFAULT.spoilPerBrick()) {
            return Optional.of(Halt.NO_SPOIL);
        }
        return rackTakes(pod, stores.get()) || packTakes(player.getInventory())
                ? Optional.empty()
                : Optional.of(Halt.NO_ROOM);
    }

    private static boolean still(PodEntity pod) {
        return pod.onGround()
                && !pod.drilling()
                && PodBrace.pilotIdle(pod)
                && pod.distanceToSqr(pod.xo, pod.yo, pod.zo) < STILL;
    }

    private static boolean rackTakes(PodEntity pod, PodLining.State stores) {
        return stores.bricks() < PodLining.rackSize(pod);
    }

    private static boolean packTakes(Inventory pack) {
        return pack.getFreeSlot() >= 0 || pack.getSlotWithRemainingSpace(new ItemStack(SlagBrick.item())) >= 0;
    }

    private static void afterTick(PodEntity pod) {
        State state = of(pod);
        if (state.by().isEmpty()) {
            return;
        }
        if (!(pod.level().getPlayerByUUID(state.by().get()) instanceof ServerPlayer player)) {
            set(pod, State.NONE);
            return;
        }
        Optional<Halt> halt = halt(pod, player);
        if (halt.isPresent()) {
            set(pod, State.NONE);
            Component line = Component.translatable(
                    "deepcharter.pod.press.halted",
                    state.made(),
                    state.batch(),
                    halt.get().line());
            say(pod, player, line, true);
        } else if (pod.tickCount > state.from()
                && (pod.tickCount - state.from()) % PodPressTuning.DEFAULT.ticksPerBrick() == 0) {
            pressOne(pod, player, state);
        }
    }

    /** Presses one brick, which {@link #halt} has found spoil and a place for. */
    private static void pressOne(PodEntity pod, ServerPlayer player, State state) {
        boolean toRack = rackTakes(pod, PodLining.of(pod));
        PodLining.modify(pod, stores -> stores.fused(PodLiningTuning.DEFAULT.spoilPerBrick(), toRack ? 1 : 0));
        if (!toRack) {
            player.getInventory().add(new ItemStack(SlagBrick.item()));
        }
        pod.level()
                .playSound(
                        null,
                        pod.getX(),
                        pod.getY(),
                        pod.getZ(),
                        DeepSound.POD_BRICK_PRESS.event(),
                        SoundSource.NEUTRAL);
        State after = state.pressed(toRack);
        if (after.made() < after.batch()) {
            set(pod, after);
            player.sendOverlayMessage(
                    Component.translatable("deepcharter.pod.press.progress", after.made(), after.batch()));
            return;
        }
        set(pod, State.NONE);
        int left = PodLining.of(pod).spoil();
        Component done = after.packed() == 0
                ? Component.translatable("deepcharter.pod.press.done", after.made(), left)
                : Component.translatable("deepcharter.pod.press.done_pack", after.made(), after.packed(), left);
        say(pod, player, done, false);
    }

    /** How a batch ended: on the pod's screen while it is open, which covers the action bar, or else there. */
    private static void say(PodEntity pod, ServerPlayer player, Component line, boolean halted) {
        if (!(player.containerMenu instanceof PodMenu menu && menu.sayPress(pod, line, halted))) {
            // action-bar: deepcharter.pod.press.halted deepcharter.pod.press.done deepcharter.pod.press.done_pack
            player.sendOverlayMessage(line);
        }
    }

    private static void set(PodEntity pod, State state) {
        pod.setAttached(STATE, Versioned.of(state));
    }
}
