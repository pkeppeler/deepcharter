package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.creature.PlayerHolds;
import io.github.pkeppeler.deepcharter.creature.scab.FreshBores;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.ore.SlagBrickBlock;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.netty.buffer.ByteBuf;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.Mth;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;

/**
 * Hand lining (#313): a pilot places slag brick round the slab so lava cannot flood the bore. A pod's spoil hopper and
 * brick rack are one versioned attachment.
 */
public final class PodLining {
    /**
     * 3 (#2274) made the hopper's spoil and the rack's slag brick item stacks. A version 2 state, which counted them,
     * is read as that many stone and slag brick.
     */
    public static final int VERSION = 3;

    /**
     * How many slots the hopper has. It holds {@link PodLiningTuning#spoilCapacity} blocks in all, in any mix, so it
     * has more slots than one stack needs: a run meets many kinds of rock.
     */
    public static final int HOPPER_SLOTS = 12;

    /**
     * The part of the slab a lining is laying, which the LINING readout names: a cracked brick (#715), the lid over
     * the pod (lava above), the lava and the open cells beside it (a lining that stops once the lava is covered), the
     * rest of the ring, or in the Magma Belt the four bricks round the mouth of a bore to be (#931).
     */
    public enum Part implements StringRepresentable {
        CRACK("crack"),
        LID("lid"),
        LAVA("lava"),
        RING("ring"),
        MOUTH("mouth");

        public static final Codec<Part> CODEC = StringRepresentable.fromEnum(Part::values);
        public static final StreamCodec<ByteBuf, Part> STREAM =
                ByteBufCodecs.idMapper(index -> values()[index], Part::ordinal);

        private final String name;

        Part(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /** The slots of the largest rack that is made: a state and the pod screen have room for that many. */
    public static final int MOST_RACK_SLOTS = rackSlots(rackSize(ComponentTrack.BRICK_RACK.maxTier()));

    /** How many slots a rack of {@code size} bricks has. */
    static int rackSlots(int size) {
        int perSlot = PodLiningTuning.DEFAULT.bricksPerSlot();
        return (size + perSlot - 1) / perSlot;
    }

    /** The slag bricks a rack part of {@code tier} holds; 0 is the stock rack (#2311). */
    public static int rackSize(int tier) {
        return Math.round(UpgradeTuning.DEFAULT.value(ComponentTrack.BRICK_RACK, tier));
    }

    /** The slag bricks the rack of {@code pod} holds, by the part that works on it. */
    public static int rackSize(PodEntity pod) {
        return rackSize(PodComponents.effectiveTier(pod, ComponentTrack.BRICK_RACK));
    }

    /** What a rack over its size says in place of "full": what it takes, what it holds and how many have to go. */
    public static Component rackOverLine(int bricks, int size) {
        return Component.translatable(
                "deepcharter.pod.screen.refusal.rack_over", size, bricks, PodCargo.toGo(bricks, size));
    }

    /**
     * What a pod keeps for lining, and what it is doing. Version 2 (#1673) added {@code whole} and {@code part};
     * version 3 (#2274) made the stores item stacks. The stacks of a state are not to be changed: a change makes a new
     * state, so that the change is seen, saved and synced.
     *
     * @param hopper  the mined blocks in the spoil hopper, a stack or an empty stack for each slot, at least
     *                {@link #HOPPER_SLOTS}
     * @param rack    the slag brick in the rack, likewise, at least {@link #MOST_RACK_SLOTS}
     * @param used    bricks laid by the hand lining in progress, or by the last lining or liner ring
     * @param working the pilot is lining: the pod holds still
     * @param dry     the last lining stopped for want of brick; shown until the pod is lining again
     * @param whole   the lining builds the whole ring; otherwise it covers the lava in reach and stops
     * @param part    the part the hand lining lays now, or laid last: what the LINING readout names
     */
    public record State(
            List<ItemStack> hopper,
            List<ItemStack> rack,
            int used,
            boolean working,
            boolean dry,
            boolean whole,
            Part part) {
        public static final State EMPTY = new State(List.of(), List.of(), 0, false, false, true, Part.RING);
        public static final MapCodec<State> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        ItemStack.OPTIONAL_CODEC.listOf().fieldOf("hopper").forGetter(State::hopper),
                        ItemStack.OPTIONAL_CODEC.listOf().fieldOf("rack").forGetter(State::rack),
                        ExtraCodecs.NON_NEGATIVE_INT.fieldOf("used").forGetter(State::used),
                        Codec.BOOL.fieldOf("working").forGetter(State::working),
                        Codec.BOOL.fieldOf("dry").forGetter(State::dry),
                        Codec.BOOL.fieldOf("whole").forGetter(State::whole),
                        Part.CODEC.fieldOf("part").forGetter(State::part))
                .apply(instance, State::new));

        /** Version 2 counted the stores: the spoil reads as stone, and the bricks as slag brick. */
        static final MapCodec<State> V2_BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        ExtraCodecs.NON_NEGATIVE_INT.fieldOf("spoil").forGetter(State::spoil),
                        ExtraCodecs.NON_NEGATIVE_INT.fieldOf("bricks").forGetter(State::bricks),
                        ExtraCodecs.NON_NEGATIVE_INT.fieldOf("used").forGetter(State::used),
                        Codec.BOOL.fieldOf("working").forGetter(State::working),
                        Codec.BOOL.fieldOf("dry").forGetter(State::dry),
                        Codec.BOOL.fieldOf("whole").forGetter(State::whole),
                        Part.CODEC.fieldOf("part").forGetter(State::part))
                .apply(
                        instance,
                        (spoil, bricks, used, working, dry, whole, part) -> new State(
                                stacks(Items.STONE, spoil, Item.DEFAULT_MAX_STACK_SIZE),
                                stacks(SlagBrick.item(), bricks, PodLiningTuning.DEFAULT.bricksPerSlot()),
                                used,
                                working,
                                dry,
                                whole,
                                part)));

        private static List<ItemStack> stacks(Item item, int count, int each) {
            List<ItemStack> stacks = new ArrayList<>();
            for (int left = count; left > 0; left -= each) {
                stacks.add(new ItemStack(item, Math.min(left, each)));
            }
            return stacks;
        }

        public static final StreamCodec<RegistryFriendlyByteBuf, State> STREAM = StreamCodec.composite(
                ItemStack.OPTIONAL_LIST_STREAM_CODEC,
                State::hopper,
                ItemStack.OPTIONAL_LIST_STREAM_CODEC,
                State::rack,
                ByteBufCodecs.VAR_INT,
                State::used,
                ByteBufCodecs.BOOL,
                State::working,
                ByteBufCodecs.BOOL,
                State::dry,
                ByteBufCodecs.BOOL,
                State::whole,
                Part.STREAM,
                State::part,
                State::new);

        public State {
            if (used < 0) {
                throw new IllegalArgumentException("lining counts must not be negative: " + used);
            }
            hopper = slots(hopper, HOPPER_SLOTS);
            rack = slots(rack, MOST_RACK_SLOTS);
        }

        /** Copies of {@code stacks}, padded with empty slots to {@code size}; more are kept, so nothing is dropped. */
        private static List<ItemStack> slots(List<ItemStack> stacks, int size) {
            List<ItemStack> slots = new ArrayList<>(Math.max(size, stacks.size()));
            stacks.forEach(stack -> slots.add(stack.copy()));
            while (slots.size() < size) {
                slots.add(ItemStack.EMPTY);
            }
            return Collections.unmodifiableList(slots);
        }

        /** The blocks in the hopper. */
        public int spoil() {
            return count(hopper);
        }

        /** The slag bricks in the rack. */
        public int bricks() {
            return count(rack);
        }

        private static int count(List<ItemStack> stacks) {
            int count = 0;
            for (ItemStack stack : stacks) {
                count += stack.getCount();
            }
            return count;
        }

        /** This state with {@code stack} (a copy) in hopper slot {@code index}. */
        public State withHopper(int index, ItemStack stack) {
            return new State(set(hopper, index, stack), rack, used, working, dry, whole, part);
        }

        private State withRack(int index, ItemStack stack) {
            return new State(hopper, set(rack, index, stack), used, working, dry, whole, part);
        }

        /** The slots of the slag rack, or else of the spoil hopper. */
        List<ItemStack> store(boolean ofRack) {
            return ofRack ? rack : hopper;
        }

        /** This state with {@code stack} (a copy) in slot {@code index} of {@link #store}. */
        State withStore(boolean ofRack, int index, ItemStack stack) {
            return ofRack ? withRack(index, stack) : withHopper(index, stack);
        }

        private static List<ItemStack> set(List<ItemStack> stacks, int index, ItemStack stack) {
            List<ItemStack> next = new ArrayList<>(stacks);
            next.set(index, stack);
            return next;
        }

        /**
         * This state with one more {@code block} in the hopper, onto a stack of it or in an empty slot; empty when the
         * hopper is full, by its limit or for want of a slot.
         */
        public Optional<State> keeping(Item block) {
            if (spoil() >= PodLiningTuning.DEFAULT.spoilCapacity()) {
                return Optional.empty();
            }
            ItemStack one = new ItemStack(block);
            int free = -1;
            for (int i = 0; i < hopper.size(); i++) {
                ItemStack stack = hopper.get(i);
                if (stack.isEmpty()) {
                    free = free < 0 ? i : free;
                } else if (ItemStack.isSameItemSameComponents(stack, one)
                        && stack.getCount() < stack.getMaxStackSize()) {
                    return Optional.of(withHopper(i, stack.copyWithCount(stack.getCount() + 1)));
                }
            }
            return free < 0 ? Optional.empty() : Optional.of(withHopper(free, one));
        }

        /** This state less {@code count} blocks of the hopper, from its first slots, whatever they are. */
        public State takingSpoil(int count) {
            return new State(taking(hopper, count), rack, used, working, dry, whole, part);
        }

        /** This state less {@code count} slag brick of the rack, from its last slots: what is left stays in front. */
        public State takingBricks(int count) {
            return new State(hopper, taking(rack.reversed(), count).reversed(), used, working, dry, whole, part);
        }

        private static List<ItemStack> taking(List<ItemStack> stacks, int count) {
            if (count < 0 || count > count(stacks)) {
                throw new IllegalArgumentException("cannot take " + count + " of " + count(stacks));
            }
            List<ItemStack> next = new ArrayList<>(stacks.size());
            int left = count;
            for (ItemStack stack : stacks) {
                int taken = Math.min(left, stack.getCount());
                next.add(taken == 0 ? stack : stack.copyWithCount(stack.getCount() - taken));
                left -= taken;
            }
            return next;
        }

        /** This state with {@code count} more slag brick in the rack, in as many slots as it takes. */
        public State racking(int count) {
            List<ItemStack> next = new ArrayList<>(rack);
            int left = count;
            for (int i = 0; left > 0; i++) {
                if (i == next.size()) {
                    next.add(ItemStack.EMPTY);
                }
                ItemStack stack = next.get(i);
                if (stack.isEmpty() || stack.is(SlagBrick.item())) {
                    int moved = Math.min(left, PodLiningTuning.DEFAULT.bricksPerSlot() - stack.getCount());
                    if (moved > 0) {
                        next.set(i, new ItemStack(SlagBrick.item(), stack.getCount() + moved));
                        left -= moved;
                    }
                }
            }
            return new State(hopper, next, used, working, dry, whole, part);
        }

        /** After the processor took {@code spoilUsed} spoil and put {@code toRack} bricks in the rack: fresh stock clears the out-of-brick line. */
        public State fused(int spoilUsed, int toRack) {
            State taken = takingSpoil(spoilUsed).racking(toRack);
            return new State(taken.hopper, taken.rack, used, working, false, whole, part);
        }

        /** This state with a brick at hand again: it clears the out-of-brick line. */
        State stocked() {
            return new State(hopper, rack, used, working, false, whole, part);
        }

        State begun(boolean whole, Part part) {
            return new State(hopper, rack, 0, true, false, whole, part);
        }

        public State placed(boolean fromRack) {
            State taken = fromRack ? takingBricks(1) : this;
            return new State(taken.hopper, taken.rack, used + 1, working, dry, whole, part);
        }

        State laying(Part part) {
            return new State(hopper, rack, used, working, dry, whole, part);
        }

        State stopped() {
            return new State(hopper, rack, used, false, dry, whole, part);
        }

        /**
         * The liner laid a ring of {@code laid} bricks, {@code fromRack} of them from the rack; {@code ranOut} when the
         * bricks paid for fewer cells than the ring needed. A ring that laid bricks counts as the last lining.
         */
        State linedByLiner(int fromRack, int laid, boolean ranOut) {
            State taken = takingBricks(fromRack);
            return new State(taken.hopper, taken.rack, laid > 0 ? laid : used, working, ranOut, whole, part);
        }

        State ranDry() {
            return new State(hopper, rack, used, false, true, whole, part);
        }

        /** Stacks have no value equality of their own, so compare what they hold. */
        @Override
        public boolean equals(Object other) {
            return other instanceof State state
                    && used == state.used
                    && working == state.working
                    && dry == state.dry
                    && whole == state.whole
                    && part == state.part
                    && matches(hopper, state.hopper)
                    && matches(rack, state.rack);
        }

        @Override
        public int hashCode() {
            return Objects.hash(hash(hopper), hash(rack), used, working, dry, whole, part);
        }

        private static boolean matches(List<ItemStack> first, List<ItemStack> second) {
            if (first.size() != second.size()) {
                return false;
            }
            for (int i = 0; i < first.size(); i++) {
                if (!ItemStack.matches(first.get(i), second.get(i))) {
                    return false;
                }
            }
            return true;
        }

        private static int hash(List<ItemStack> stacks) {
            int hash = 1;
            for (ItemStack stack : stacks) {
                hash = 31 * hash + 31 * ItemStack.hashItemAndComponents(stack) + stack.getCount();
            }
            return hash;
        }
    }

    /** The read mark of the one-time line on a pilot's first block lost for want of a hopper slot. */
    public static final Identifier NO_SLOT_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/hopper_no_slot");

    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_lining"),
            builder -> builder.persistent(Versioned.codec(VERSION, State.BODY, Map.of(2, State.V2_BODY)))
                    .initializer(() -> Versioned.of(State.EMPTY))
                    .syncWith(Versioned.streamCodec(VERSION, State.STREAM), AttachmentSyncPredicate.all()));

    /** How many slabs below the pod's feet the lining looks for lava in the footprint: the slab it will bore next, and the one under that. */
    private static final int FLOOR_DEPTH = 2;
    /** The slab below the pod's feet is the first one a hand lining's ring covers: the one the drill bores next. */
    private static final int HAND_REACH = 1;

    /** The lid goes before lava, and a cracked brick that holds some back (#715) before both. */
    private static final int LID_URGENCY = -1;

    private static final int CRACK_URGENCY = -2;

    /** The rows over the top of a crewed pod up to which a floor over its dug shaft stays open. */
    private static final int CREW_BELOW = 64;

    /** The blocks across to a crewed pod that may have dug its way sideways from under the pod above. */
    private static final int CREW_ASIDE = 32;

    /** Ticks between two tellings of one line about lava over a crew. */
    private static final int CREW_LINE_EVERY = 600;

    /** The tick of a pod's last line that lava was left open, server side. */
    private static final Map<PodEntity, Integer> LEFT_TOLD = new WeakHashMap<>();

    /** The tick of its last line that the coolant boiled lava off, server side. */
    private static final Map<PodEntity, Integer> BOILED_TOLD = new WeakHashMap<>();

    private PodLining() {}

    public static void init() {
        LiningPayload.register();
        PodEvents.AFTER_TICK.register(PodLining::afterTick);
        PodEvents.EXTRA_MASS.register(PodLining::mass);
        // A pilot at the arm holds the pod still: no drive, no climb. Read on both sides, so it answers from the
        // synced state.
        PodStats.MODIFY.register(
                PodStats.CAP,
                (pod, stats) -> working(pod) ? stats.withHorizontalSpeed(0f).withoutThrustAcceleration() : stats);
    }

    /** The pod's lining state, or empty when it is unreadable (logged once). Never throws. */
    public static Optional<State> readable(PodEntity pod) {
        return Versioned.readable(pod, STATE);
    }

    /** The pod's lining state, or the empty one when it is unreadable (logged once). Never throws. */
    public static State of(PodEntity pod) {
        return readable(pod).orElse(State.EMPTY);
    }

    /** True while the pilot is lining: the pod neither drives nor drills. */
    public static boolean working(PodEntity pod) {
        return of(pod).working();
    }

    /**
     * Server only: changes the state with {@code change} and returns whether it did. A pod whose saved lining
     * state this build cannot
     * read is left as it is (logged once) and the answer is no.
     */
    public static boolean modify(PodEntity pod, UnaryOperator<State> change) {
        Optional<State> state = readable(pod);
        if (state.isEmpty()) {
            return false;
        }
        pod.setAttached(STATE, Versioned.of(change.apply(state.get())));
        return true;
    }

    /** True when the pod has a spoil hopper that counts: only then does the drill keep stone. */
    public static boolean hasHopper(PodEntity pod) {
        return PodComponents.effectiveTier(pod, ComponentTrack.SPOIL_HOPPER) > 0;
    }

    /** Whether the pod has a part that has a use for slag brick: a spoil hopper, a liner or a heat shield. */
    public static boolean usesBrick(PodEntity pod) {
        return hasHopper(pod)
                || PodLiner.tier(pod) > 0
                || PodComponents.effectiveTier(pod, ComponentTrack.HEAT_SHIELD) > 0;
    }

    /**
     * The drill has bored one block of waste rock: a pod with a hopper keeps the block if the hopper has room, and
     * loses it if not. A block lost for want of a slot, with the hopper's limit not reached, is told to the pilot once:
     * the SPOIL line shows room, so nothing else says why.
     */
    static void keepSpoil(PodEntity pod, Block block) {
        if (!hasHopper(pod)) {
            return;
        }
        Optional<State> state = readable(pod);
        if (state.isEmpty()) {
            return;
        }
        Optional<State> kept = state.get().keeping(block.asItem());
        if (kept.isPresent()) {
            pod.setAttached(STATE, Versioned.of(kept.get()));
        } else if (state.get().spoil() < PodLiningTuning.DEFAULT.spoilCapacity()
                && pod.getControllingPassenger() instanceof ServerPlayer pilot
                && ReadMarks.isReadable(pilot)
                && !ReadMarks.isRead(pilot, NO_SLOT_MARK)) {
            ReadMarks.mark(pilot, NO_SLOT_MARK);
            pilot.sendSystemMessage(
                    Component.translatable("deepcharter.pod.hopper.no_slot", new ItemStack(block).getHoverName()));
        }
    }

    /**
     * Server only: empties the hopper and the rack and returns what they held: what a salvage or a tug's loss hands
     * on. Nothing for a state that cannot be read, which is left as it is.
     */
    public static List<ItemStack> takeStores(PodEntity pod) {
        Optional<State> state = readable(pod);
        if (state.isEmpty()) {
            return List.of();
        }
        List<ItemStack> held = Stream.concat(state.get().hopper().stream(), state.get().rack().stream())
                .filter(stack -> !stack.isEmpty())
                .map(ItemStack::copy)
                .toList();
        if (!held.isEmpty()) {
            pod.setAttached(
                    STATE,
                    Versioned.of(state.get()
                            .takingSpoil(state.get().spoil())
                            .takingBricks(state.get().bricks())));
        }
        return held;
    }

    /** The mass the hopper and the rack add to the pod. The pod screen's MASS readout counts it. */
    static float mass(PodEntity pod) {
        State state = of(pod);
        return state.spoil() * PodLiningTuning.DEFAULT.spoilMass()
                + state.bricks() * PodLiningTuning.DEFAULT.brickMass();
    }

    /**
     * The pilot pressed the lining key: starts lining the pod's slab, or stops the lining in progress. The fitter's
     * press is {@link PodFitter#toggle}, and one person lines at a time. Nothing happens for any other player. A press
     * with nothing to line, or no brick to line with, says so and starts nothing. With lava in reach (or over the pod)
     * the lining covers it and stops ({@link #plan} not whole); with none, it lines the whole ring. So a second press
     * after the lava is covered builds the rest of the ring (#1673).
     */
    public static void toggle(ServerPlayer player) {
        if (!(player.getVehicle() instanceof PodEntity pod)) {
            return;
        }
        if (PodSeat.isFitter(pod, player)) {
            PodFitter.toggle(pod, player);
            return;
        }
        if (pod.getControllingPassenger() != player) {
            return;
        }
        State state = of(pod);
        if (state.working()) {
            stop(
                    pod,
                    player,
                    Component.translatable(
                            "deepcharter.pod.lining.stopped", state.used(), available(pod, player, state)));
            return;
        }
        if (PodFitter.of(pod).by().isPresent()) {
            player.sendOverlayMessage(Component.translatable("deepcharter.pod.lining.fitter_works"));
            return;
        }
        if (!PodEvents.isPowered(pod)) {
            player.sendOverlayMessage(Component.translatable("deepcharter.pod.lining.no_power"));
            return;
        }
        Plan all = planned(pod, HAND_REACH, Use.KEY);
        Mouth mouth = all.lavaInReach() ? Mouth.NONE : mouth(pod);
        if (mouth.cells().isEmpty() && mouth.overCrew() > 0) {
            tellLeftOff(pod, player, mouth);
            return;
        }
        if (!mouth.cells().isEmpty() && available(pod, player, state) > 0) {
            modify(pod, current -> current.begun(false, Part.MOUTH));
            return;
        }
        boolean whole = !all.lavaInReach();
        List<Cell> plan = whole ? all.cells() : covering(all.cells());
        if (plan.isEmpty() && mouth.cells().isEmpty() && mouth.inTunnel() > 0) {
            tellLeftOff(pod, player, mouth);
            return;
        }
        if (plan.isEmpty()) {
            // Lava in reach that no brick can go over (an unloaded edge, a stranger in the cell) starts no ring either:
            // the pilot waits or moves.
            // action-bar: deepcharter.pod.lining.shuts_you_in deepcharter.pod.lining.no_lava
            // action-bar: deepcharter.pod.lining.lava_off deepcharter.pod.lining.nothing
            player.sendOverlayMessage(whyNothing(all));
            return;
        }
        if (available(pod, player, state) == 0) {
            modify(pod, State::ranDry);
            outOfBrick(pod, player);
            return;
        }
        modify(pod, current -> current.begun(whole, plan.getFirst().part()));
    }

    /** What a press that found nothing to lay says. */
    private static Component whyNothing(Plan all) {
        if (all.keepsWayUp()) {
            return Component.translatable("deepcharter.pod.lining.shuts_you_in");
        }
        if (all.keepsPitOpen()) {
            return lavaOff();
        }
        return Component.translatable(
                all.keepsWayOut() ? "deepcharter.pod.lining.no_lava" : "deepcharter.pod.lining.nothing");
    }

    /**
     * Bricks {@code pilot} (or the fitter) can line with now: the rack, if they may use the pod's stores, and the pack.
     */
    static int available(PodEntity pod, ServerPlayer pilot, State state) {
        return (mayUseStores(pod, pilot) ? state.bricks() : 0) + carried(pilot.getInventory());
    }

    /** Whether {@code pilot} has a brick to line with, in the rack or the pack. */
    public static boolean hasBrick(PodEntity pod, ServerPlayer pilot) {
        return readable(pod).filter(state -> available(pod, pilot, state) > 0).isPresent();
    }

    /**
     * Whether a press of the lining key now covers the lava at the pod. Lava that comes from above is covered only by a
     * brick in the roof.
     */
    public static boolean canCover(PodEntity pod, ServerPlayer pilot) {
        if (!PodEvents.isPowered(pod) || !hasBrick(pod, pilot)) {
            return false;
        }
        Plan all = planned(pod, HAND_REACH, Use.KEY);
        List<Cell> cells = covering(all.cells());
        boolean fromAbove = all.keepsWayUp() || PodLavaWatch.lavaAbove(pod);
        return fromAbove ? cells.stream().anyMatch(cell -> cell.part() == Part.LID) : !cells.isEmpty();
    }

    static boolean mayUseStores(PodEntity pod, ServerPlayer pilot) {
        return PodComponents.mayUse(pilot, pod);
    }

    static int carried(Inventory inventory) {
        int count = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.is(SlagBrick.item())) {
                count += stack.getCount();
            }
        }
        return count;
    }

    static void takeCarried(Inventory inventory) {
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.is(SlagBrick.item())) {
                stack.shrink(1);
                return;
            }
        }
        throw new IllegalStateException("no slag brick carried to take");
    }

    private static void afterTick(PodEntity pod) {
        State state = of(pod);
        if (!state.working()) {
            return;
        }
        if (!(pod.getControllingPassenger() instanceof ServerPlayer pilot) || !PodEvents.isPowered(pod)) {
            modify(pod, State::stopped);
            return;
        }
        if (pod.tickCount % PodLiningTuning.DEFAULT.ticksPerBrick() == 0) {
            placeNext(pod, pilot, state);
        }
    }

    /**
     * Places the next brick of the plan, or ends the lining: the plan is done, or the brick are. A lining that covers
     * lava ends once no lava is left in its reach, and says the ring is a press away.
     */
    private static void placeNext(PodEntity pod, ServerPlayer pilot, State state) {
        Mouth mouth = state.part() == Part.MOUTH ? mouth(pod) : Mouth.NONE;
        List<Cell> cells = state.part() == Part.MOUTH ? mouth.cells() : plan(pod, state.whole());
        if (cells.isEmpty()) {
            if (mouth.overCrew() + mouth.inTunnel() > 0) {
                modify(pod, State::stopped);
                tellLeftOff(pod, pilot, mouth);
            } else {
                stop(pod, pilot, endLine(pod, pilot, state));
            }
            return;
        }
        boolean fromRack = mayUseStores(pod, pilot) && state.bricks() > 0;
        if (!fromRack && carried(pilot.getInventory()) == 0) {
            modify(pod, State::ranDry);
            outOfBrick(pod, pilot);
            return;
        }
        if (!fromRack) {
            takeCarried(pilot.getInventory());
        }
        BlockPos cell = cells.getFirst().pos();
        place(pod, cell);
        State after = state.laying(cells.getFirst().part()).placed(fromRack);
        pod.setAttached(STATE, Versioned.of(after));
        pilot.sendOverlayMessage(
                Component.translatable("deepcharter.pod.lining.progress", after.used(), available(pod, pilot, after)));
    }

    /** Puts a slag brick in a cell of a lining by hand, and is heard; the caller has taken the brick from its store. */
    static void place(PodEntity pod, BlockPos cell) {
        setBrick(pod, cell);
        pod.level().playSound(null, cell, DeepSound.POD_LINING_PLACE.event(), SoundSource.BLOCKS);
    }

    /**
     * What a lining that ran to its end says. Cracks come first: one that laid them last laid nothing else. Then what
     * the pilot has to act on, lava in the way up before a ring that waits. Lava that has lost its source is no reason
     * to press again: it drains.
     */
    private static Component endLine(PodEntity pod, ServerPlayer pilot, State state) {
        int bricks = available(pod, pilot, state);
        String key;
        if (state.whole()) {
            key = "deepcharter.pod.lining.done";
        } else if (state.part() == Part.CRACK) {
            key = "deepcharter.pod.lining.mended";
        } else if (state.part() == Part.MOUTH) {
            // In the open no ring waits: every side is a way out.
            boolean ring = !planned(pod, HAND_REACH, Use.KEY).cells().isEmpty();
            key = ring ? "deepcharter.pod.lining.mouth_ring" : "deepcharter.pod.lining.mouth";
        } else {
            Plan left = planned(pod, HAND_REACH, Use.AFTER_COVER);
            if (left.keepsWayUp()) {
                key = "deepcharter.pod.lining.covered_below";
            } else if (!left.lavaInReach() && !left.cells().isEmpty() && bricks > 0) {
                key = "deepcharter.pod.lining.covered";
            } else if (left.keepsPitOpen()) {
                return lavaOff();
            } else {
                key = "deepcharter.pod.lining.covered_all";
            }
        }
        return Component.translatable(key, state.used(), bricks);
    }

    private static Component lavaOff() {
        return Component.translatable(
                "deepcharter.pod.lining.lava_off", Component.keybind("key.deepcharter.line_slab"));
    }

    /** Puts a slag brick in a cell of the plan; the caller has taken the brick from its store. */
    static void setBrick(PodEntity pod, BlockPos cell) {
        BlockState brick = SlagBrick.BLOCK.defaultBlockState().setValue(SlagBrickBlock.FUSED, LiningStrain.fuses(pod));
        pod.level().setBlock(cell, brick, Block.UPDATE_ALL);
    }

    private static void stop(PodEntity pod, ServerPlayer pilot, Component line) {
        modify(pod, State::stopped);
        // action-bar: deepcharter.pod.lining.covered_all deepcharter.pod.lining.covered_below
        // action-bar: deepcharter.pod.lining.stopped deepcharter.pod.lining.done deepcharter.pod.lining.covered
        // action-bar: deepcharter.pod.lining.mended deepcharter.pod.lining.lava_off
        // action-bar: deepcharter.pod.lining.mouth deepcharter.pod.lining.mouth_ring
        pilot.sendOverlayMessage(line);
    }

    /**
     * In place of what a lining that ran to its end says: the bricks that a crew below, or this pod, has to pass are
     * not there. The crew comes first: that line asks for a move.
     */
    private static void tellLeftOff(PodEntity pod, ServerPlayer pilot, Mouth mouth) {
        // action-bar: deepcharter.pod.lining.mouth_left deepcharter.pod.lining.mouth_tunnel
        pilot.sendOverlayMessage(
                mouth.crew().isPresent()
                        ? Component.translatable(
                                "deepcharter.pod.lining.mouth_left",
                                mouth.overCrew(),
                                pod.getBlockY() - mouth.crew().getAsInt())
                        : Component.translatable("deepcharter.pod.lining.mouth_tunnel", mouth.inTunnel()));
    }

    static void outOfBrick(PodEntity pod, ServerPlayer pilot) {
        if (PodPress.haltAtRest(pod, pilot).isEmpty()) {
            // The fix is aboard (#2508): no trip to town.
            pilot.sendOverlayMessage(
                    Component.translatable("deepcharter.pod.lining.out_press", Component.keybind("key.inventory")));
        } else {
            boolean awake = Buildings.isAwake(pilot.level().getServer(), Building.BRICKWORKS);
            // action-bar: deepcharter.pod.lining.out deepcharter.pod.lining.out_shut
            pilot.sendOverlayMessage(
                    Component.translatable(awake ? "deepcharter.pod.lining.out" : "deepcharter.pod.lining.out_shut"));
        }
        pod.level()
                .playSound(
                        null, pod.getX(), pod.getY(), pod.getZ(), DeepSound.DRILL_BLOCKED.event(), SoundSource.NEUTRAL);
    }

    /**
     * A hand lining's plan: the cells it lays a brick in, in the order it lays them, each with its part. The ring is
     * the open cells (air or any fluid) beside the pod's footprint from the slab below the pod to the top of its box.
     * The floor is the lava in the footprint's cells of the slab below (which the drill will not bore) and of the one
     * under that (which the pod touches the moment it sinks into the slab below). The lid, lava over the
     * pod where its way up does not go on, goes first after a cracked brick that holds lava back (#715), then lava,
     * then open cells beside lava, then the rest, lowest first. A side the pod could drive out by stays open.
     * Rock, ore, company rock and a cell in or beside an unloaded chunk are never in it. With
     * {@code whole} it is every such cell; otherwise only those cracked bricks, the lid and the lava with the open
     * cells beside it, which is empty once the lava is covered, where a covering lining stops (#1673).
     */
    public static List<Cell> plan(PodEntity pod, boolean whole) {
        List<Cell> cells = planned(pod, HAND_REACH, Use.KEY).cells();
        return whole ? cells : covering(cells);
    }

    /**
     * The bricks still due round the mouth of the bore that {@code pod} would drill where it rests (#931): one on the
     * floor at each side of it that is open, in the Magma Belt, where the Scabs climb into a bore and no nearer than
     * two blocks to slag brick. A side with a brick has had its own, and one that is open only over a crew below stays
     * without ({@link #overACrew}): a brick never crumbles, and would shut them in. So does a side that this pod
     * could drive out by and could not a row up, over the brick: a tunnel no higher than the pod.
     */
    public static Mouth mouth(PodEntity pod) {
        Level level = pod.level();
        if (!pod.onGround()
                || !level.getNoiseBiome(pod.getBlockX() >> 2, pod.getBlockY() >> 2, pod.getBlockZ() >> 2)
                        .is(FreshBores.MAGMA_BELT)) {
            return Mouth.NONE;
        }
        LoadedBlocks blocks = new LoadedBlocks(level);
        PodFootprint foot = PodFootprint.of(pod);
        Function<BlockPos, OptionalInt> overACrew = overACrew(pod);
        Map<Direction, Integer> ways = waysOut(blocks, foot);
        List<Cell> cells = new ArrayList<>();
        int overCrew = 0;
        int inTunnel = 0;
        OptionalInt crew = OptionalInt.empty();
        for (Direction side : Direction.Plane.HORIZONTAL) {
            List<BlockPos> along = side(foot, side);
            if (along.stream().anyMatch(pos -> blocks.getBlockState(pos).is(SlagBrick.BLOCK))) {
                continue;
            }
            // The middle first, then outward: a boulder or a person at one spot leaves the next.
            List<BlockPos> open = along.stream()
                    .filter(pos -> blocks.canChange(pos)
                            && needsBrick(blocks.getBlockState(pos), false)
                            // entity-query: the cell is beside a ticking pod, and canChange refuses an unloaded one
                            && level.getEntities(
                                            (Entity) null,
                                            new AABB(pos),
                                            entity -> !entity.isSpectator() && !pod.hasPassenger(entity))
                                    .isEmpty())
                    .toList();
            boolean drivesOut = ways.getOrDefault(side, Integer.MAX_VALUE) == foot.feetY();
            if (!open.isEmpty() && drivesOut && !isWayOut(blocks, foot, 1, side)) {
                inTunnel++;
                continue;
            }
            Optional<BlockPos> brick =
                    open.stream().filter(pos -> overACrew.apply(pos).isEmpty()).findFirst();
            if (brick.isPresent()) {
                cells.add(new Cell(brick.get(), Part.MOUTH));
            } else if (!open.isEmpty()) {
                overCrew++;
                crew = open.stream().map(overACrew).reduce(crew, PodLining::higher);
            }
        }
        return new Mouth(List.copyOf(cells), overCrew, crew, inTunnel);
    }

    /** The cells beside {@code foot} at its feet on {@code side}, from the middle of that side outward. */
    private static List<BlockPos> side(PodFootprint foot, Direction side) {
        int width = foot.width();
        int middle = (width - 1) / 2;
        List<BlockPos> cells = new ArrayList<>();
        for (int n = 0; n < width; n++) {
            BlockPos inside = side.getAxis() == Direction.Axis.X
                    ? new BlockPos(foot.lowX() + (side.getStepX() > 0 ? width - 1 : 0), foot.feetY(), foot.lowZ() + n)
                    : new BlockPos(foot.lowX() + n, foot.feetY(), foot.lowZ() + (side.getStepZ() > 0 ? width - 1 : 0));
            cells.add(inside.relative(side));
        }
        cells.sort(Comparator.comparingInt((BlockPos pos) -> Math.abs(
                        side.getAxis() == Direction.Axis.X
                                ? pos.getZ() - foot.lowZ() - middle
                                : pos.getX() - foot.lowX() - middle))
                .thenComparingLong(BlockPos::asLong));
        return cells;
    }

    /** A cell of a lining's plan and the part of the slab it belongs to. */
    public record Cell(BlockPos pos, Part part) {}

    /** What a plan is made for. */
    private enum Use {
        /** The lining key, and the fitter's watch, which lays no more than the key would. */
        KEY,
        /** The key once its cover has ended: flowing lava drains, so only a source can still flood a cell. */
        AFTER_COVER,
        /** The liner, whose ring keeps only the cells lava can reach. */
        LINER
    }

    /**
     * What the key lays round the mouth of a bore to be.
     *
     * @param cells    the bricks still due
     * @param overCrew the sides that stay open for a crew below
     * @param crew     the feet row of the highest crew they stay open for, empty with none
     * @param inTunnel the sides that stay open for this pod, as a brick would shut its tunnel
     */
    public record Mouth(List<Cell> cells, int overCrew, OptionalInt crew, int inTunnel) {
        private static final Mouth NONE = new Mouth(List.of(), 0, OptionalInt.empty(), 0);
    }

    /**
     * What a lining would lay, and what it leaves.
     *
     * @param lavaInReach lava is over the pod, in a ring or floor cell, or beside an open one
     * @param keepsWayUp  lava over the pod, or on its way down to it, is left: a brick there shuts the pod in
     * @param keepsPitOpen open cells over a pit the pod stands in are left though lava can reach them: the pod leaves
     *                     over them
     * @param keepsWayOut open cells of a side the pod could drive out by are left: no lava can reach them
     */
    private record Plan(
            List<Cell> cells, boolean lavaInReach, boolean keepsWayUp, boolean keepsPitOpen, boolean keepsWayOut) {}

    private static List<Cell> covering(List<Cell> cells) {
        return cells.stream().filter(cell -> cell.part() != Part.RING).toList();
    }

    /** The cells the liner lines, {@code reach} slabs down: lava and the ring cells it can reach ({@link #planned}). */
    static List<BlockPos> linerCells(PodEntity pod, int reach) {
        return clearOfCrews(pod, planned(pod, reach, Use.LINER).cells());
    }

    /**
     * The cells the fitter's watch covers (#713): the lava in reach and the open cells beside it. It works by itself
     * while the pod drives, so it closes no way out: never the lid, nor another crew's way up ({@link #overACrew}),
     * nor, beside a pod in the air, an open passage that the pod could fly into, since no drill works from the air.
     */
    static List<BlockPos> watchCells(PodEntity pod) {
        LoadedBlocks blocks = new LoadedBlocks(pod.level());
        PodFootprint foot = PodFootprint.of(pod);
        return clearOfCrews(
                pod,
                covering(planned(pod, HAND_REACH, Use.KEY).cells()).stream()
                        .filter(cell -> cell.part() != Part.LID)
                        .filter(cell -> pod.onGround()
                                || blocks.getFluidState(cell.pos()).is(FluidTags.LAVA)
                                || !inPassage(blocks, foot, cell.pos()))
                        .toList());
    }

    /** The places of {@code planned} without those kept open for a crew below, whose lava is told of. */
    private static List<BlockPos> clearOfCrews(PodEntity pod, List<Cell> planned) {
        if (planned.isEmpty()) {
            return List.of();
        }
        Function<BlockPos, OptionalInt> overACrew = overACrew(pod);
        List<BlockPos> cells = new ArrayList<>();
        OptionalInt left = OptionalInt.empty();
        for (Cell cell : planned) {
            OptionalInt crew = overACrew.apply(cell.pos());
            if (crew.isEmpty()) {
                cells.add(cell.pos());
            } else if (pod.level().getFluidState(cell.pos()).is(FluidTags.LAVA)) {
                left = higher(left, crew);
            }
        }
        left.ifPresent(feet -> tellCrewBelow(pod, false, feet));
        return cells;
    }

    /**
     * Whether a cell must stay open for a crew below: a pod with a player aboard, which never drills up, and what it
     * has on its cable. Everything that puts a block down by itself asks this, and so does the mouth that the
     * lining key lays; what else the key lays is the pilot's own choice. A cell stays open when it is no lower than
     * the feet of such a box and lies over it, however far up. It also stays open in the floor of {@code pod},
     * within {@link #CREW_BELOW} rows of the box's top and {@link #CREW_ASIDE} blocks across, where a shaft was dug
     * beneath it: the crew may have gone down and then sideways. A lake of lava has a source beneath, and is lined
     * as ever.
     *
     * <p>A cell that stays open answers with the feet row of the highest crew it is kept open for, and any other with
     * nothing. The answer is for the crews as they are now: ask anew for each job.
     */
    static Function<BlockPos, OptionalInt> overACrew(PodEntity pod) {
        PodFootprint foot = PodFootprint.of(pod);
        LoadedBlocks blocks = new LoadedBlocks(pod.level());
        // A wreck within the reach may hang on a cable from a tug that stands outside it.
        int cable = Mth.ceil(PodTowing.reach());
        AABB below = new AABB(
                foot.lowX() - CREW_ASIDE - cable,
                pod.level().getMinY(),
                foot.lowZ() - CREW_ASIDE - cable,
                foot.lowX() + foot.width() + CREW_ASIDE + cable,
                foot.feetY() + foot.height() + 1 + cable,
                foot.lowZ() + foot.width() + CREW_ASIDE + cable);
        // entity-query: a pod that is not loaded climbs nowhere
        List<PodEntity> near = pod.level().getEntitiesOfClass(PodEntity.class, below, other -> other != pod);
        Set<UUID> crewed = near.stream()
                .filter(other -> other.hasPassenger(Player.class::isInstance))
                .map(Entity::getUUID)
                .collect(Collectors.toSet());
        List<AABB> crews = near.stream()
                .filter(other -> crewed.contains(other.getUUID())
                        || PodTowing.towerId(other).filter(crewed::contains).isPresent())
                .map(Entity::getBoundingBox)
                .toList();
        return cell -> {
            OptionalInt highest = OptionalInt.empty();
            boolean inFloor = cell.getY() < foot.feetY() && inside(foot, cell);
            for (AABB crew : crews) {
                int feet = Mth.floor(crew.minY + PodFootprint.EPSILON);
                int top = Mth.ceil(crew.maxY - PodFootprint.EPSILON);
                boolean keeps = cell.getY() >= feet
                        && (within(crew, cell, 0)
                                || (inFloor
                                        && cell.getY() < top + CREW_BELOW
                                        && within(crew, cell, CREW_ASIDE)
                                        && isDug(blocks, cell.below())));
                if (keeps) {
                    highest = higher(highest, OptionalInt.of(feet));
                }
            }
            return highest;
        };
    }

    /** The higher of two rows, either of which there may be none of. */
    static OptionalInt higher(OptionalInt one, OptionalInt other) {
        return one.isEmpty() || (other.isPresent() && other.getAsInt() > one.getAsInt()) ? other : one;
    }

    /** Whether the column of {@code cell} is within {@code across} blocks of {@code box}; 0 is over it. */
    private static boolean within(AABB box, BlockPos cell, int across) {
        return box.minX < cell.getX() + 1 + across
                && box.maxX > cell.getX() - across
                && box.minZ < cell.getZ() + 1 + across
                && box.maxZ > cell.getZ() - across;
    }

    private static boolean inside(PodFootprint foot, BlockPos cell) {
        return cell.getX() >= foot.lowX()
                && cell.getX() < foot.lowX() + foot.width()
                && cell.getZ() >= foot.lowZ()
                && cell.getZ() < foot.lowZ() + foot.width();
    }

    /** Whether {@code cell}, of the ring, is in an opening beside the bore as wide and as tall as the bore itself. */
    private static boolean inPassage(LoadedBlocks blocks, PodFootprint foot, BlockPos cell) {
        if (inside(foot, cell)) {
            return false;
        }
        boolean alongX = cell.getZ() >= foot.lowZ() && cell.getZ() < foot.lowZ() + foot.width();
        int openRows = 0;
        for (int y = cell.getY() - foot.height() + 1; y < cell.getY() + foot.height(); y++) {
            boolean open = true;
            for (int across = 0; across < foot.width() && open; across++) {
                open = open(blocks.getBlockState(
                        alongX
                                ? new BlockPos(cell.getX(), y, foot.lowZ() + across)
                                : new BlockPos(foot.lowX() + across, y, cell.getZ())));
            }
            openRows = open ? openRows + 1 : 0;
            if (openRows == foot.height()) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code cell} is as a dug shaft leaves it: open, a lamp's light included, and no source of lava. */
    private static boolean isDug(LoadedBlocks blocks, BlockPos cell) {
        BlockState state = blocks.getBlockState(cell);
        FluidState fluid = state.getFluidState();
        return (open(state) || state.is(Blocks.LIGHT)) && !(fluid.isSource() && fluid.is(FluidTags.LAVA));
    }

    /**
     * Tells who minds {@code pod} what became of lava over a crew whose feet are in the row {@code crewFeet}: left
     * open by the liner or by the fitter's watch, whose fitter is told too, so that nobody lines it by hand; or {@code
     * boiled} off by the coolant, so that they move off. Each line comes at most once in a while. The boiled one is
     * never held back for the other, which is held back after it: waiting costs the rack. Not over a creature's line of
     * how to get free, which goes to chat past it.
     */
    static void tellCrewBelow(PodEntity pod, boolean boiled, int crewFeet) {
        List<ServerPlayer> told = pod.getPassengers().stream()
                .filter(rider -> rider == PodSeats.onWatch(pod) || (!boiled && PodFitter.isOnWatch(pod, rider)))
                .filter(ServerPlayer.class::isInstance)
                .map(ServerPlayer.class::cast)
                .toList();
        if (told.isEmpty() || toldLately(BOILED_TOLD, pod) || (!boiled && toldLately(LEFT_TOLD, pod))) {
            return;
        }
        (boiled ? BOILED_TOLD : LEFT_TOLD).put(pod, pod.tickCount);
        int down = PodFootprint.of(pod).feetY() - crewFeet;
        // A crew level with the pod, or a row or two over its feet, is beside it and no number of metres under it.
        Component line = down > 0
                ? Component.translatable(
                        boiled ? "deepcharter.pod.lining.crew_below_boiled" : "deepcharter.pod.lining.crew_below", down)
                : Component.translatable(
                        boiled ? "deepcharter.pod.lining.crew_beside_boiled" : "deepcharter.pod.lining.crew_beside");
        for (ServerPlayer rider : told) {
            if (PlayerHolds.any(rider)) {
                rider.sendSystemMessage(line);
            } else {
                // action-bar: deepcharter.pod.lining.crew_below deepcharter.pod.lining.crew_below_boiled
                // action-bar: deepcharter.pod.lining.crew_beside deepcharter.pod.lining.crew_beside_boiled
                rider.sendOverlayMessage(line);
            }
        }
    }

    private static boolean toldLately(Map<PodEntity, Integer> told, PodEntity pod) {
        Integer at = told.get(pod);
        return at != null && pod.tickCount - at < CREW_LINE_EVERY;
    }

    /**
     * As {@link #plan} for a lining that reaches {@code reach} slabs below the pod's feet: the ring
     * starts that far down (the liner lines the stretch it is about to bore), and the floor reaches that far if it is
     * more than {@link #FLOOR_DEPTH}. The liner's ring keeps only the cells lava can reach: those joined
     * to lava by open cells ({@link #lavaReach}). The rest of the open ring is air that cannot flood, so a brick there
     * is wasted. The key takes them too, but for a side that the pod could drive out by:
     * there it lays a brick only where lava can reach, or it would wall up the tunnel it came by ({@link #waysOut}),
     * and from a row it has to rise to only on lava and beside it.
     *
     * <p>Over the pod both take lava and the open cells beside it, and by hand every open cell while the lava watch
     * reads lava from above, but never a cell of a way up as wide as its bore
     * ({@link #waysUp}), nor any while a row or two up it could drive out: no pod drills up, so a brick there shuts it
     * in. Each cell carries its part: the roof is the
     * lid, then lava or a cell beside it, then the rest of the ring.
     */
    private static Plan planned(PodEntity pod, int reach, Use use) {
        boolean liner = use == Use.LINER;
        ServerLevel level = (ServerLevel) pod.level();
        LoadedBlocks blocks = new LoadedBlocks(level);
        PodFootprint foot = PodFootprint.of(pod);
        Map<Direction, Integer> ways = waysOut(blocks, foot);
        Set<BlockPos> flooded = liner || !ways.isEmpty()
                ? lavaReach(blocks, foot, Math.max(FLOOR_DEPTH, reach), use == Use.AFTER_COVER)
                : Set.of();
        // Lava on its way down to the pod (the lava watch sees it, no ring reaches it) is stopped before it is here.
        boolean falls = !liner && PodLavaWatch.lavaAbove(pod);
        int capY = foot.feetY() + foot.height();
        List<Cell> cells = new ArrayList<>();
        List<Cell> roof = new ArrayList<>();
        boolean lavaInReach = false;
        boolean keepsWayOut = false;
        boolean keepsWayUp = false;
        boolean keepsPitOpen = false;
        for (int y = foot.feetY() - Math.max(FLOOR_DEPTH, reach); y <= capY; y++) {
            for (int x = foot.lowX() - 1; x <= foot.lowX() + foot.width(); x++) {
                for (int z = foot.lowZ() - 1; z <= foot.lowZ() + foot.width(); z++) {
                    boolean insideX = x >= foot.lowX() && x < foot.lowX() + foot.width();
                    boolean insideZ = z >= foot.lowZ() && z < foot.lowZ() + foot.width();
                    boolean ring = insideX != insideZ && y >= foot.feetY() - reach && y < capY;
                    boolean floor = insideX && insideZ && y < foot.feetY();
                    boolean lid = insideX && insideZ && y == capY;
                    if (!ring && !floor && !lid) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(x, y, z);
                    lavaInReach |= !lid && blocks.getFluidState(pos).is(FluidTags.LAVA);
                    // The pod's own riders do not block its lining, even in the cell under the pod (a low seat puts
                    // them there); a stranger does.
                    boolean cracked = ring && SlagBrickBlock.isCracked(blocks.getBlockState(pos));
                    int wayFrom = ring ? ways.getOrDefault(sideOf(foot, pos), Integer.MAX_VALUE) : Integer.MAX_VALUE;
                    boolean wayOut = y >= wayFrom;
                    boolean wanted = floor || lid || !(liner || wayOut) || cracked || flooded.contains(pos);
                    if (wanted && wayOut && wayFrom > foot.feetY() && !cracked && urgency(blocks, foot, pos) > 1) {
                        // The pod leaves over this cell while it hovers, and no drill cuts in the air. The roof stays
                        // open there too, so a brick here holds nothing off.
                        wanted = false;
                        keepsPitOpen |= open(blocks.getBlockState(pos));
                    } else {
                        keepsWayOut |= !wanted && wayOut && open(blocks.getBlockState(pos));
                    }
                    if (wanted
                            && !level.isOutsideBuildHeight(pos)
                            && blocks.canChange(pos)
                            && (cracked || needsBrick(blocks.getBlockState(pos), floor))
                            && (!lid || falls || urgency(blocks, foot, pos) < 2)
                            // entity-query: the cell is beside a ticking pod, and canChange above refuses a cell in or
                            // beside an unloaded chunk
                            && level.getEntities(
                                            (Entity) null,
                                            new AABB(pos),
                                            entity -> !entity.isSpectator() && !pod.hasPassenger(entity))
                                    .isEmpty()) {
                        if (lid) {
                            roof.add(new Cell(pos, Part.LID));
                        } else {
                            cells.add(new Cell(pos, partOf(urgency(blocks, foot, pos))));
                        }
                    }
                }
            }
        }
        if (!roof.isEmpty()) {
            // From a pit in the floor of a tunnel the pod needs only a row or two of the roof to be up and away.
            boolean overPit = ways.values().stream().anyMatch(row -> row > foot.feetY());
            Set<BlockPos> up = waysUp(blocks, foot);
            keepsWayUp = roof.removeIf(cell -> overPit || up.contains(cell.pos()));
            cells.addAll(roof);
        }
        cells.sort(Comparator.comparingInt(
                        (Cell cell) -> cell.part() == Part.LID ? LID_URGENCY : urgency(blocks, foot, cell.pos()))
                .thenComparingInt(cell -> cell.pos().getY())
                .thenComparingLong(cell -> cell.pos().asLong()));
        return new Plan(cells, lavaInReach || !covering(cells).isEmpty(), keepsWayUp, keepsPitOpen, keepsWayOut);
    }

    /**
     * The sides a pod at {@code foot} could drive out by, or came in by, each with the row its feet are in when it
     * does: the row it stands in, or one it can rise to while part of it is still in its place, as from a pit in the
     * floor of a tunnel. Under a column of its own that is open for its whole height a pod is in no pit: it flies up,
     * and a drift its shaft passes is no way it needs.
     */
    private static Map<Direction, Integer> waysOut(LoadedBlocks blocks, PodFootprint foot) {
        Map<Direction, Integer> ways = new EnumMap<>(Direction.class);
        BlockPos roof = new BlockPos(foot.lowX(), foot.feetY() + foot.height(), foot.lowZ());
        boolean openAbove = isPassable(blocks, roof, foot.width(), foot.height());
        int highest = openAbove ? 0 : foot.height() - 1;
        for (int up = 0; up <= highest; up++) {
            if (up > 0 && !isPassable(blocks, roof.above(up - 1), foot.width(), 1)) {
                break;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (isWayOut(blocks, foot, up, side)) {
                    ways.putIfAbsent(side, foot.feetY() + up);
                }
            }
        }
        return ways;
    }

    /**
     * Whether a pod {@code up} rows over {@code foot} can leave by {@code side}: its face there is open but for slag
     * brick, and not all of it is brick. So the brick a lining laid there against lava does not make a wall of the
     * rest.
     */
    private static boolean isWayOut(LoadedBlocks blocks, PodFootprint foot, int up, Direction side) {
        BlockPos[] face = new PodFootprint(foot.lowX(), foot.lowZ(), foot.width(), foot.height(), foot.feetY() + up)
                .faceAhead(side);
        boolean open = false;
        for (BlockPos cell : BlockPos.betweenClosed(face[0], face[1])) {
            if (isPassable(blocks, cell)) {
                open = true;
            } else if (!blocks.getBlockState(cell).is(SlagBrick.BLOCK)) {
                return false;
            }
        }
        return open;
    }

    /** The side of {@code foot} that a cell of its ring lies on. */
    private static Direction sideOf(PodFootprint foot, BlockPos cell) {
        if (cell.getX() < foot.lowX()) {
            return Direction.WEST;
        }
        if (cell.getX() >= foot.lowX() + foot.width()) {
            return Direction.EAST;
        }
        return cell.getZ() < foot.lowZ() ? Direction.NORTH : Direction.SOUTH;
    }

    /**
     * The cells of the row over {@code foot} that belong to a way up: a square as wide as its bore, over any part of
     * it, that is open for as many rows as its bore is tall. The shaft a pod came down by is one, also from a tunnel
     * a block beside it, and with lava or water falling in it.
     */
    private static Set<BlockPos> waysUp(LoadedBlocks blocks, PodFootprint foot) {
        Set<BlockPos> up = new HashSet<>();
        int width = foot.width();
        int low = foot.feetY() + foot.height();
        for (int x = foot.lowX() - width + 1; x < foot.lowX() + width; x++) {
            for (int z = foot.lowZ() - width + 1; z < foot.lowZ() + width; z++) {
                BlockPos from = new BlockPos(x, low, z);
                if (isPassable(blocks, from, width, foot.height())) {
                    BlockPos.betweenClosedStream(from, from.offset(width - 1, 0, width - 1))
                            .forEach(cell -> up.add(cell.immutable()));
                }
            }
        }
        return up;
    }

    /** Whether a pod's hull goes through the box {@code width} square and {@code rows} tall up from {@code low}. */
    private static boolean isPassable(LoadedBlocks blocks, BlockPos low, int width, int rows) {
        return BlockPos.betweenClosedStream(low, low.offset(width - 1, rows - 1, width - 1))
                .allMatch(cell -> isPassable(blocks, cell));
    }

    /** Whether a pod's hull goes through {@code cell}: nothing solid is in it, whatever runs there. */
    private static boolean isPassable(LoadedBlocks blocks, BlockPos cell) {
        return blocks.getBlockState(cell).getCollisionShape(blocks, cell).isEmpty();
    }

    /**
     * The open cells that lava can flow into: every cell joined by open cells (air, fluid, a plant) to lava, or with
     * {@code sourcesOnly} to a source of it, within {@link PodLinerTuning#lavaSpread} blocks of the ring and
     * {@link PodLinerTuning#lavaAbove} above the pod's box, down to the lowest row the ring covers. That lava is in
     * the set itself.
     */
    private static Set<BlockPos> lavaReach(LoadedBlocks blocks, PodFootprint foot, int depth, boolean sourcesOnly) {
        PodLinerTuning tuning = PodLinerTuning.DEFAULT;
        int spread = tuning.lavaSpread();
        BoundingBox view = new BoundingBox(
                foot.lowX() - 1 - spread,
                foot.feetY() - depth,
                foot.lowZ() - 1 - spread,
                foot.lowX() + foot.width() + spread,
                foot.feetY() + foot.height() - 1 + tuning.lavaAbove(),
                foot.lowZ() + foot.width() + spread);
        Set<BlockPos> reached = new HashSet<>();
        ArrayDeque<BlockPos> frontier = new ArrayDeque<>();
        for (BlockPos pos :
                BlockPos.betweenClosed(view.minX(), view.minY(), view.minZ(), view.maxX(), view.maxY(), view.maxZ())) {
            FluidState fluid = blocks.getFluidState(pos);
            if (fluid.is(FluidTags.LAVA) && (!sourcesOnly || fluid.isSource())) {
                reached.add(pos.immutable());
                frontier.add(pos.immutable());
            }
        }
        while (!frontier.isEmpty()) {
            BlockPos from = frontier.poll();
            for (Direction direction : Direction.values()) {
                BlockPos next = from.relative(direction);
                if (view.isInside(next) && !reached.contains(next) && needsBrick(blocks.getBlockState(next), false)) {
                    reached.add(next);
                    frontier.add(next);
                }
            }
        }
        return reached;
    }

    /**
     * An open cell takes a brick: air, a pure fluid, or a block that gives way (a plant). A block that only holds a fluid, such as a
     * waterlogged slab or chest, is not open. A floor cell takes one only when it is lava, because the drill bores the rest.
     */
    private static boolean needsBrick(BlockState state, boolean floor) {
        if (floor) {
            return state.getBlock() instanceof LiquidBlock
                    && state.getFluidState().is(FluidTags.LAVA);
        }
        return !state.is(Blocks.LIGHT)
                && (state.isAir() || state.getBlock() instanceof LiquidBlock || state.canBeReplaced());
    }

    /** Whether a cell is open to a flow: the cells a ring takes a brick in, and the cells lava runs through. */
    static boolean open(BlockState state) {
        return needsBrick(state, false);
    }

    private static Part partOf(int urgency) {
        return urgency == CRACK_URGENCY ? Part.CRACK : urgency < 2 ? Part.LAVA : Part.RING;
    }

    /**
     * {@link #CRACK_URGENCY} for a cracked brick that holds lava back, 0 for lava, 1 for an open cell beside lava, 2
     * for any other.
     */
    private static int urgency(LoadedBlocks blocks, PodFootprint foot, BlockPos pos) {
        if (SlagBrickBlock.isCracked(blocks.getBlockState(pos)) && LiningStrain.holds(blocks, foot, pos)) {
            return CRACK_URGENCY;
        }
        if (blocks.getFluidState(pos).is(FluidTags.LAVA)) {
            return 0;
        }
        for (Direction direction : Direction.values()) {
            if (blocks.getFluidState(pos.relative(direction)).is(FluidTags.LAVA)) {
                return 1;
            }
        }
        return 2;
    }
}
