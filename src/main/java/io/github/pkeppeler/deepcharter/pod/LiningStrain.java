package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.ore.SlagBrickBlock;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SpacedSounds;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The strain on a lining that holds lava back (#715, ADR 0316). It counts on the pod: the time a crewed pod spends with
 * such a brick in the walls that its lining key reaches. At the layer's limit ({@link LiningStrainTuning}) one brick
 * cracks: a hairline, then an open crack, then a spit of lava at the pod every few seconds until the brick is laid
 * again or the pod has left it. The crack stays in the brick, and nothing gets worse with nobody there.
 *
 * <p>A spit is no block of lava: it is harm the lava hazard asks about ({@link #spits}), so nothing flows, burns or is
 * left behind. The crack at work is kept on the loaded pod only, so a shaft that is loaded again is quiet.
 */
public final class LiningStrain {
    public static final int VERSION = 1;

    /** Where a pod's crew last re-lined a brick, and how many times they have there. */
    public record Place(BlockPos at, int relined) {
        static final Codec<Place> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        BlockPos.CODEC.fieldOf("at").forGetter(Place::at),
                        ExtraCodecs.NON_NEGATIVE_INT.fieldOf("relined").forGetter(Place::relined))
                .apply(instance, Place::new));
    }

    /**
     * The strain a pod has gathered.
     *
     * @param strain ticks spent beside linings that hold lava back, since the last crack
     * @param place  where a brick was last re-lined: such a place holds longer
     */
    public record State(int strain, Optional<Place> place) {
        public static final State NONE = new State(0, Optional.empty());
        public static final MapCodec<State> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        ExtraCodecs.NON_NEGATIVE_INT.fieldOf("strain").forGetter(State::strain),
                        Place.CODEC.optionalFieldOf("place").forGetter(State::place))
                .apply(instance, State::new));

        /** The times the place round {@code pos} has been re-lined. */
        int relined(BlockPos pos) {
            return place.filter(last -> last.at().closerThan(pos, LiningStrainTuning.DEFAULT.placeReach()))
                    .map(Place::relined)
                    .orElse(0);
        }
    }

    /** The crack at work beside a pod: its brick, and the pod's tick count at the hairline. */
    private record Crack(BlockPos brick, int since) {}

    /** How far a crack has come. */
    public enum Phase {
        HAIRLINE,
        WARNING,
        WEEPING
    }

    /** What everybody near is shown of the crack at work: its brick, how far it has come, and whether it spits now. */
    public record Sign(BlockPos brick, Phase phase, boolean spits) {
        static final StreamCodec<ByteBuf, Sign> STREAM = StreamCodec.composite(
                BlockPos.STREAM_CODEC,
                Sign::brick,
                ByteBufCodecs.idMapper(index -> Phase.values()[index], Phase::ordinal),
                Sign::phase,
                ByteBufCodecs.BOOL,
                Sign::spits,
                Sign::new);
    }

    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lining_strain"),
            builder -> builder.persistent(Versioned.codec(VERSION, State.BODY))
                    .initializer(() -> Versioned.of(State.NONE)));

    /** Not saved: a pod loaded again starts with no crack at work, and so with the whole warning. */
    private static final AttachmentType<Crack> CRACK =
            AttachmentRegistry.create(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lining_crack"));

    /** Synced and not saved. */
    private static final AttachmentType<Versioned<Sign>> SIGN = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lining_sign"),
            builder -> builder.syncWith(Versioned.streamCodec(VERSION, Sign.STREAM), AttachmentSyncPredicate.all()));

    /** The read mark of the line on the first crack that a rider is warned of. */
    public static final Identifier FIRST_CRACK_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/lining_cracks");

    private LiningStrain() {}

    public static void init() {
        PodEvents.AFTER_TICK.register(LiningStrain::afterTick);
    }

    /** Whether {@code pod} fuses the brick it lays, by its liner or by hand. */
    static boolean fuses(PodEntity pod) {
        return PodLiner.tier(pod) >= LiningStrainTuning.DEFAULT.fusingTier();
    }

    /** The crack at work beside {@code pod}, as it is shown, or empty with none. Both sides. */
    public static Optional<Sign> sign(PodEntity pod) {
        return pod.hasAttached(SIGN) ? Versioned.readable(pod, SIGN) : Optional.empty();
    }

    /** How far the crack beside {@code pod} has come, or empty with none at work. Both sides. */
    public static Optional<Phase> phase(PodEntity pod) {
        return sign(pod).map(Sign::phase);
    }

    private static Phase phase(PodEntity pod, Crack crack) {
        LiningStrainTuning tuning = LiningStrainTuning.DEFAULT;
        int ticks = pod.tickCount - crack.since();
        return ticks >= tuning.weepTicks()
                ? Phase.WEEPING
                : ticks >= tuning.warnTicks() ? Phase.WARNING : Phase.HAIRLINE;
    }

    /** Shows the crack as it is now, if that is news. */
    private static void show(PodEntity pod, Crack crack) {
        Sign now = new Sign(crack.brick(), phase(pod, crack), spitTick(pod, crack) >= 0);
        if (!sign(pod).equals(Optional.of(now))) {
            pod.setAttached(SIGN, Versioned.of(now));
        }
    }

    private static void end(PodEntity pod) {
        pod.removeAttached(CRACK);
        pod.removeAttached(SIGN);
    }

    /** The brick that is cracking beside {@code pod}. Server side. */
    public static Optional<BlockPos> cracking(PodEntity pod) {
        return Optional.ofNullable(pod.getAttached(CRACK)).map(Crack::brick);
    }

    /** Whether a cracked brick spits lava onto {@code pod} now. Server side. */
    public static boolean spits(PodEntity pod) {
        Crack crack = pod.getAttached(CRACK);
        return crack != null
                && spitTick(pod, crack) >= 0
                && jet(PodFootprint.of(pod), crack.brick()).intersects(pod.getBoundingBox());
    }

    /** Coolant puts out the spit that is on {@code pod}; the next one comes in its time. True when there was one. */
    static boolean quench(PodEntity pod) {
        if (!spits(pod)) {
            return false;
        }
        Crack crack = pod.getAttachedOrThrow(CRACK);
        int left = LiningStrainTuning.DEFAULT.spitTicks() - spitTick(pod, crack);
        Crack later = new Crack(crack.brick(), crack.since() - left);
        pod.setAttached(CRACK, later);
        show(pod, later);
        return true;
    }

    /** The tick of the spit that {@code crack} is in, from 0, or -1 between two spits and before the first. */
    private static int spitTick(PodEntity pod, Crack crack) {
        LiningStrainTuning tuning = LiningStrainTuning.DEFAULT;
        int weeping = pod.tickCount - crack.since() - tuning.weepTicks();
        int tick = weeping < 0 ? -1 : weeping % tuning.spitEvery();
        return tick < tuning.spitTicks() ? tick : -1;
    }

    private static void afterTick(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)) {
            return;
        }
        Crack crack = pod.getAttached(CRACK);
        if (crack != null) {
            work(level, pod, crack);
        } else if (pod.tickCount % LiningStrainTuning.DEFAULT.lookTicks() == 0) {
            look(level, pod);
        }
    }

    /** Adds the time since the last look to the strain, if the pod is beside a lining that holds lava back. */
    private static void look(ServerLevel level, PodEntity pod) {
        LiningStrainTuning tuning = LiningStrainTuning.DEFAULT;
        int layer = LayerChain.layerAt(level, pod.getBlockY())
                .map(LayerChain.Band::layer)
                .orElse(LayerChain.SURFACE);
        if (tuning.limitTicks(layer, 0) == 0 || !isCrewed(pod) || !isStaying(pod)) {
            return;
        }
        Optional<State> read = Versioned.readable(pod, STATE);
        List<BlockPos> holding = read.isEmpty() ? List.of() : holding(level, pod);
        if (holding.isEmpty()) {
            return;
        }
        State state = read.orElseThrow();
        boolean fused =
                holding.stream().allMatch(brick -> level.getBlockState(brick).getValue(SlagBrickBlock.FUSED));
        int strain = state.strain() + tuning.lookTicks() / (fused ? tuning.fusedSlower() : 1);
        if (strain < tuning.limitTicks(layer, state.relined(pod.blockPosition()))) {
            pod.setAttached(STATE, Versioned.of(new State(strain, state.place())));
            return;
        }
        BlockPos brick = holding.getFirst();
        widen(level, brick, SlagBrickBlock.HAIRLINE);
        pod.setAttached(STATE, Versioned.of(new State(0, state.place())));
        Crack crack = new Crack(brick, pod.tickCount);
        pod.setAttached(CRACK, crack);
        show(pod, crack);
        SpacedSounds.play(
                level,
                Vec3.atCenterOf(brick),
                DeepSound.POD_LINING_TICK,
                SoundSource.NEUTRAL,
                1f,
                1f,
                SpacedSounds.ONCE_A_TICK);
    }

    private static void work(ServerLevel level, PodEntity pod, Crack crack) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        PodFootprint foot = PodFootprint.of(pod);
        BlockState brick = blocks.getBlockState(crack.brick());
        if (brick.getBlock() instanceof SlagBrickBlock && !SlagBrickBlock.isCracked(brick)) {
            end(pod);
            Versioned.readable(pod, STATE)
                    .ifPresent(state -> pod.setAttached(
                            STATE,
                            Versioned.of(new State(
                                    0, Optional.of(new Place(crack.brick(), state.relined(crack.brick()) + 1))))));
            return;
        }
        if (!isCrewed(pod) || !isInReach(foot, crack.brick()) || !holds(blocks, foot, crack.brick())) {
            end(pod);
            return;
        }
        show(pod, crack);
        if (pod.tickCount - crack.since() == LiningStrainTuning.DEFAULT.warnTicks()) {
            widen(level, crack.brick(), SlagBrickBlock.OPEN);
            SpacedSounds.play(
                    level,
                    Vec3.atCenterOf(crack.brick()),
                    DeepSound.POD_LINING_CREAK,
                    SoundSource.NEUTRAL,
                    1f,
                    1f,
                    SpacedSounds.ONCE_A_TICK);
            warn(level, pod, crack.brick());
        }
        if (spitTick(pod, crack) == 0) {
            SpacedSounds.play(
                    level,
                    Vec3.atCenterOf(crack.brick()),
                    DeepSound.POD_LINING_SPIT,
                    SoundSource.NEUTRAL,
                    1f,
                    1f,
                    SpacedSounds.ONCE_A_TICK);
            burnPeople(level, jet(foot, crack.brick()));
        }
    }

    /**
     * Tells who has no readout to say it: a rider in a seat without the gauges, and a person on foot near the brick.
     * Each rider reads once ever why it cracks and what to do.
     */
    private static void warn(ServerLevel level, PodEntity pod, BlockPos brick) {
        for (ServerPlayer person : List.copyOf(level.players())) {
            if (person.getVehicle() == pod) {
                if (ReadMarks.isReadable(person) && !ReadMarks.isRead(person, FIRST_CRACK_MARK)) {
                    ReadMarks.mark(person, FIRST_CRACK_MARK);
                    person.sendSystemMessage(Component.translatable(
                            "deepcharter.pod.lining.first_crack", Component.keybind("key.deepcharter.line_slab")));
                }
                if (!PodSeat.showsPodStatus(pod, person)) {
                    person.sendOverlayMessage(Component.translatable("deepcharter.pod.lining.crack_aboard"));
                }
            } else if (!(person.getVehicle() instanceof PodEntity)
                    && brick.closerToCenterThan(person.position(), LiningStrainTuning.DEFAULT.placeReach())) {
                person.sendOverlayMessage(Component.translatable("deepcharter.pod.lining.crack_foot"));
            }
        }
    }

    /** A spit burns each person on foot in it once, and sets nobody alight. */
    private static void burnPeople(ServerLevel level, AABB jet) {
        for (ServerPlayer person : List.copyOf(level.players())) {
            if (!(person.getVehicle() instanceof PodEntity)
                    && person.getBoundingBox().intersects(jet)) {
                person.hurtServer(level, level.damageSources().lava(), LiningStrainTuning.DEFAULT.spitDamage());
            }
        }
    }

    private static void widen(ServerLevel level, BlockPos pos, int crack) {
        BlockState brick = level.getBlockState(pos);
        if (brick.getValue(SlagBrickBlock.CRACK) < crack) {
            level.setBlock(pos, brick.setValue(SlagBrickBlock.CRACK, crack), Block.UPDATE_CLIENTS);
        }
    }

    private static boolean isCrewed(PodEntity pod) {
        return PodSeats.onWatch(pod) != null && !Wrecks.isWreck(pod) && !PodTowing.isTowed(pod);
    }

    /** A pod that falls or climbs past a lining is not beside it. */
    private static boolean isStaying(PodEntity pod) {
        return pod.onGround() || pod.getDeltaMovement().length() <= LiningStrainTuning.DEFAULT.stillSpeed();
    }

    /**
     * The bricks round {@code pod} that hold lava back, the next to crack first: the widest crack, then one that is not
     * fused, then the nearest to the row over the pod's feet, where the crew looks.
     */
    private static List<BlockPos> holding(ServerLevel level, PodEntity pod) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        PodFootprint foot = PodFootprint.of(pod);
        List<BlockPos> holding = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(
                foot.lowX() - 1,
                foot.feetY() - PodLining.HAND_REACH,
                foot.lowZ() - 1,
                foot.lowX() + foot.width(),
                foot.feetY() + foot.height() - 1,
                foot.lowZ() + foot.width())) {
            if (isInReach(foot, pos) && blocks.canChange(pos) && holds(blocks, foot, pos)) {
                holding.add(pos.immutable());
            }
        }
        holding.sort(Comparator.comparingInt(
                        (BlockPos pos) -> -level.getBlockState(pos).getValue(SlagBrickBlock.CRACK))
                .thenComparing(pos -> level.getBlockState(pos).getValue(SlagBrickBlock.FUSED))
                .thenComparingInt(pos -> Math.abs(pos.getY() - foot.feetY() - 1))
                .thenComparingLong(BlockPos::asLong));
        return holding;
    }

    /** Whether {@code pos} is in the walls round the footprint that the lining key reaches. */
    private static boolean isInReach(PodFootprint foot, BlockPos pos) {
        BlockPos cell = beside(foot, pos);
        return pos.distManhattan(cell) == 1
                && pos.getY() >= foot.feetY() - PodLining.HAND_REACH
                && pos.getY() < foot.feetY() + foot.height();
    }

    /** The cell of the bore nearest to {@code brick}, on its row. */
    private static BlockPos beside(PodFootprint foot, BlockPos brick) {
        return new BlockPos(
                Mth.clamp(brick.getX(), foot.lowX(), foot.lowX() + foot.width() - 1),
                brick.getY(),
                Mth.clamp(brick.getZ(), foot.lowZ(), foot.lowZ() + foot.width() - 1));
    }

    private static AABB jet(PodFootprint foot, BlockPos brick) {
        return new AABB(beside(foot, brick));
    }

    /** Whether a slag brick at {@code pos} has a source of lava against it and the open bore in front of it. */
    private static boolean holds(LoadedBlocks blocks, PodFootprint foot, BlockPos pos) {
        if (!(blocks.getBlockState(pos).getBlock() instanceof SlagBrickBlock)) {
            return false;
        }
        BlockPos front = beside(foot, pos);
        BlockState open = blocks.getBlockState(front);
        // A pod's own lamps stand in the bore as light blocks.
        if (!PodLining.open(open) && !open.is(Blocks.LIGHT)) {
            return false;
        }
        for (Direction way : Direction.values()) {
            BlockPos next = pos.relative(way);
            FluidState fluid = blocks.getFluidState(next);
            if (!next.equals(front) && fluid.isSource() && fluid.is(FluidTags.LAVA)) {
                return true;
            }
        }
        return false;
    }
}
