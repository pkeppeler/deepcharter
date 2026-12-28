package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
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
import net.minecraft.world.phys.Vec3;

/**
 * The brick press (#2508): somebody aboard turns the hopper's spoil into slag brick while the pod stands still. Only
 * the button in the pod's screen starts a batch ({@link #start}). A brick costs the spoil it costs at the ore processor
 * and goes to the rack, then to the pack of whoever works the press. A {@link Halt} ends a batch early, and unpressed
 * spoil stays in the hopper.
 *
 * <p>The batch is synced and not saved: a pod that is loaded again, or carried over a breach, presses nothing.
 */
public final class PodPress {
    private static final int VERSION = 1;
    /** Blocks, squared, that a pod standing still may be off its place: one at rest does not move at all. */
    private static final double STILL = 1.0e-6;

    /**
     * The batch being pressed.
     *
     * @param by     who works the press; empty for no batch
     * @param from   the pod's tick count as it began
     * @param at     where the pod stood then
     * @param made   bricks pressed so far
     * @param packed how many of them went to the pack
     * @param batch  bricks it is for
     */
    public record State(Optional<UUID> by, int from, Vec3 at, int made, int packed, int batch) {
        public static final State NONE = new State(Optional.empty(), 0, Vec3.ZERO, 0, 0, 0);
        public static final StreamCodec<ByteBuf, State> STREAM = StreamCodec.composite(
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC),
                State::by,
                ByteBufCodecs.VAR_INT,
                State::from,
                Vec3.STREAM_CODEC,
                State::at,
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
            return new State(by, from, at, made + 1, packed + (toRack ? 0 : 1), batch);
        }
    }

    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_press"),
            builder -> builder.initializer(() -> Versioned.of(State.NONE))
                    .syncWith(Versioned.streamCodec(VERSION, State.STREAM), AttachmentSyncPredicate.all()));

    /** Why the press does not start, or stops before its batch is done, in the order they are checked. */
    public enum Halt {
        /** No press that works, for want of the part or of a chassis or charter it counts for. */
        NO_PRESS,
        NO_HOPPER,
        /** The pod is a wreck, which throws its crew out: asked before the seat, or the line would name that. */
        WRECK,
        /** Whoever works it is not aboard, or is dead in the seat. */
        NOT_ABOARD,
        /** Whoever works it may not use the pod: they left its charter while they sat in it. */
        NOT_YOURS,
        NO_FUEL,
        /** The arm that lines and the press are not worked at once: the pilot lines, or the fitter covers lava. */
        LINING,
        TOWED,
        /** The hopper and rack were saved by another version of the mod. */
        UNREADABLE,
        NO_SPOIL,
        NO_ROOM,
        /** The pod drives, drills, flies or falls, and whoever works it is not in the fitter's seat. */
        MOVING;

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
        // Where the pod was a tick ago: one that slides or falls does not stand still, whoever moves it.
        Optional<Halt> halt = halt(pod, player, new Vec3(pod.xo, pod.yo, pod.zo));
        if (halt.isEmpty()) {
            if (PodSeat.isFitter(pod, player)) {
                PodSeats.keepFitter(pod, player);
            }
            set(
                    pod,
                    new State(
                            Optional.of(player.getUUID()),
                            pod.tickCount,
                            pod.position(),
                            0,
                            0,
                            makes(pod, player.getInventory())));
        }
        return halt;
    }

    /**
     * The bricks a press of the button makes now, for one with {@code pack}: a batch, or what the spoil is enough for
     * and the rack and the pack have room for. The same on both sides.
     */
    public static int makes(PodEntity pod, Inventory pack) {
        PodLining.State stores = PodLining.of(pod);
        int racked = Math.max(0, PodLining.rackSize(pod) - stores.bricks());
        return Math.min(
                Math.min(PodPressTuning.DEFAULT.batch(), stores.spoil() / PodLiningTuning.DEFAULT.spoilPerBrick()),
                racked + packRoom(pack));
    }

    /** Why {@code player} cannot press a brick in {@code pod}, which stood at {@code at}, now. */
    private static Optional<Halt> halt(PodEntity pod, ServerPlayer player, Vec3 at) {
        Optional<Halt> halt = haltAtRest(pod, player);
        // The fitter works it from their seat while the pod moves (#713).
        if (halt.isPresent() || PodSeat.isFitter(pod, player)) {
            return halt;
        }
        boolean still = PodBrace.pilotIdle(pod) && pod.position().distanceToSqr(at) < STILL;
        return still ? Optional.empty() : Optional.of(Halt.MOVING);
    }

    /** Why {@code player} could not press a brick in {@code pod} even if they let it stand still. */
    static Optional<Halt> haltAtRest(PodEntity pod, ServerPlayer player) {
        if (!fitted(pod)) {
            return Optional.of(Halt.NO_PRESS);
        }
        if (!PodLining.hasHopper(pod)) {
            return Optional.of(Halt.NO_HOPPER);
        }
        if (Wrecks.isWreck(pod)) {
            return Optional.of(Halt.WRECK);
        }
        // The dead keep their seat until they respawn, and what the press put in their pack would go with them.
        if (player.getVehicle() != pod || !player.isAlive()) {
            return Optional.of(Halt.NOT_ABOARD);
        }
        if (!PodLining.mayUseStores(pod, player)) {
            return Optional.of(Halt.NOT_YOURS);
        }
        // With a wreck asked above, an empty tank is all that takes a pod's power.
        if (!PodEvents.isPowered(pod)) {
            return Optional.of(Halt.NO_FUEL);
        }
        if (PodLining.working(pod) || PodFitter.of(pod).laying()) {
            return Optional.of(Halt.LINING);
        }
        // A towed pod at rest is moved again on the next tick: its place wanders with the cable.
        if (PodTowing.isTowed(pod) && !PodSeat.isFitter(pod, player)) {
            return Optional.of(Halt.TOWED);
        }
        Optional<PodLining.State> stores = PodLining.readable(pod);
        if (stores.isEmpty()) {
            return Optional.of(Halt.UNREADABLE);
        }
        if (stores.get().spoil() < PodLiningTuning.DEFAULT.spoilPerBrick()) {
            return Optional.of(Halt.NO_SPOIL);
        }
        return makes(pod, player.getInventory()) > 0 ? Optional.empty() : Optional.of(Halt.NO_ROOM);
    }

    /**
     * How many slag bricks {@link Inventory#add} finds room for in {@code pack}: empty slots, and stacks of plain
     * brick, the off hand's included. A renamed brick takes no other.
     */
    private static int packRoom(Inventory pack) {
        ItemStack brick = new ItemStack(SlagBrick.item());
        int room = roomOn(pack.getItem(Inventory.SLOT_OFFHAND), brick);
        for (ItemStack stack : pack.getNonEquipmentItems()) {
            room += stack.isEmpty() ? brick.getMaxStackSize() : roomOn(stack, brick);
        }
        return room;
    }

    private static int roomOn(ItemStack stack, ItemStack brick) {
        return ItemStack.isSameItemSameComponents(stack, brick) ? stack.getMaxStackSize() - stack.getCount() : 0;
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
        Optional<Halt> halt = halt(pod, player, state.at());
        if (halt.isPresent()) {
            set(pod, State.NONE);
            say(player, halted(state, halt.get()), true);
        } else if (pod.tickCount > state.from()
                && (pod.tickCount - state.from()) % PodPressTuning.DEFAULT.ticksPerBrick() == 0) {
            pressOne(pod, player, state);
        }
    }

    /** Presses one brick, which {@link #halt} has found spoil and a place for. */
    private static void pressOne(PodEntity pod, ServerPlayer player, State state) {
        boolean toRack = PodLining.of(pod).bricks() < PodLining.rackSize(pod);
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
            // Whoever minds the pod has the readout's count; a rider with none reads it here.
            if (PodSeats.onWatch(pod) != player) {
                player.sendOverlayMessage(
                        Component.translatable("deepcharter.pod.press.progress", after.made(), after.batch()));
            }
            return;
        }
        set(pod, State.NONE);
        int left = PodLining.of(pod).spoil();
        if (left >= PodLiningTuning.DEFAULT.spoilPerBrick() && makes(pod, player.getInventory()) == 0) {
            Component full = after.packed() == 0
                    ? halted(after, Halt.NO_ROOM)
                    : Component.translatable("deepcharter.pod.press.done_full", after.made(), after.packed());
            say(player, full, true);
            return;
        }
        Component done = after.packed() == 0
                ? Component.translatable("deepcharter.pod.press.done", after.made(), left)
                : Component.translatable("deepcharter.pod.press.done_pack", after.made(), after.packed(), left);
        say(player, done, false);
    }

    private static Component halted(State state, Halt why) {
        return Component.translatable("deepcharter.pod.press.halted", state.made(), state.batch(), why.line());
    }

    /** How a batch ended: on the pod's screen while it is open, which covers the action bar, or else there. */
    private static void say(ServerPlayer player, Component line, boolean halted) {
        if (player.containerMenu instanceof PodMenu menu) {
            menu.sayPress(line, halted);
        } else {
            // action-bar: deepcharter.pod.press.halted deepcharter.pod.press.done
            // action-bar: deepcharter.pod.press.done_pack deepcharter.pod.press.done_full
            player.sendOverlayMessage(line);
        }
    }

    private static void set(PodEntity pod, State state) {
        pod.setAttached(STATE, Versioned.of(state));
    }
}
