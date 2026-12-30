package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.creature.scab.Scabs;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The strain on a lining that holds lava back (#715, ADR 0316). It counts on the pod: the time a crewed pod spends with
 * such a brick in the wall beside its hull. At the layer's limit ({@link LiningStrainTuning}) one brick
 * cracks: a hairline, then an open crack, then a spit of lava at the pod every few seconds until the brick is laid
 * again or the pod has left it. The crack stays in the brick, and nothing gets worse with nobody there.
 *
 * <p>A spit is no block of lava: it is harm the lava hazard asks about ({@link #spits}), so nothing flows, burns or is
 * left behind. The crack at work is kept on the loaded pod only, so a shaft that is loaded again is quiet.
 */
public final class LiningStrain {
    public static final int VERSION = 1;

    /**
     * Where a pod's crew began to re-line, and how many times they have within reach of there.
     *
     * @param layer the layer it is in: the next one's first rows can be in its reach, and count afresh
     */
    public record Place(BlockPos at, int layer, int relined) {
        static final Codec<Place> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        BlockPos.CODEC.fieldOf("at").forGetter(Place::at),
                        ExtraCodecs.NON_NEGATIVE_INT.fieldOf("layer").forGetter(Place::layer),
                        ExtraCodecs.NON_NEGATIVE_INT.fieldOf("relined").forGetter(Place::relined))
                .apply(instance, Place::new));

        private boolean holds(int layer, BlockPos pos) {
            int reach = LiningStrainTuning.DEFAULT.placeReach();
            return layer == this.layer && at.distSqr(pos) <= reach * reach;
        }
    }

    /**
     * The strain a pod has gathered.
     *
     * @param share the part of the limit gathered since the last crack and not run off, each stretch of it at the limit
     *              of its own layer and place; 1 cracks a brick
     * @param place where the crew re-lines: such a place holds longer
     */
    public record State(double share, Optional<Place> place) {
        public static final State NONE = new State(0, Optional.empty());
        public static final MapCodec<State> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Codec.doubleRange(0, 1).fieldOf("share").forGetter(State::share),
                        Place.CODEC.optionalFieldOf("place").forGetter(State::place))
                .apply(instance, State::new));

        /** The times the place round {@code pos} in {@code layer} has been re-lined. */
        private int relined(int layer, BlockPos pos) {
            return place.filter(here -> here.holds(layer, pos))
                    .map(Place::relined)
                    .orElse(0);
        }

        /** With the brick at {@code pos} laid again: once more here, or the first time at a new place. */
        private State relinedAt(int layer, BlockPos pos) {
            BlockPos at =
                    place.filter(here -> here.holds(layer, pos)).map(Place::at).orElse(pos);
            return new State(0, Optional.of(new Place(at, layer, relined(layer, pos) + 1)));
        }
    }

    /**
     * The crack at work beside a pod. It stands still while nobody is aboard or the pod has no power.
     *
     * @param brick the brick
     * @param ticks ticks since the hairline, with somebody aboard a running pod
     * @param quiet no spit that would begin before this many ticks comes
     * @param away  ticks that it has stood still, 0 while it does not
     */
    record Crack(BlockPos brick, int ticks, int quiet, int away) {
        private Phase phase() {
            LiningStrainTuning tuning = LiningStrainTuning.DEFAULT;
            return ticks >= tuning.weepTicks()
                    ? Phase.WEEPING
                    : ticks >= tuning.warnTicks() ? Phase.WARNING : Phase.HAIRLINE;
        }

        /**
         * The tick of the spit it is in, from 0, or -1 between two spits, before the first, in one that is out and at
         * an empty pod.
         */
        private int spitTick() {
            LiningStrainTuning tuning = LiningStrainTuning.DEFAULT;
            if (away > 0 || ticks < tuning.weepTicks()) {
                return -1;
            }
            int tick = (ticks - tuning.weepTicks()) % tuning.spitEvery();
            return tick < tuning.spitTicks() && ticks - tick >= quiet ? tick : -1;
        }
    }

    /** How far a crack has come. */
    public enum Phase {
        HAIRLINE,
        WARNING,
        WEEPING
    }

    /**
     * What everybody near is shown of the crack at work.
     *
     * @param brick  the cracking brick
     * @param phase  how far it has come
     * @param spits  whether it spits now
     * @param stocked whether the pilot's lining key has a brick to lay it with, of the rack or of their pack
     * @param fitter  whether a fitter is aboard whose lining key has one (#713)
     */
    public record Sign(BlockPos brick, Phase phase, boolean spits, boolean stocked, boolean fitter) {
        static final StreamCodec<ByteBuf, Sign> STREAM = StreamCodec.composite(
                BlockPos.STREAM_CODEC,
                Sign::brick,
                ByteBufCodecs.idMapper(index -> Phase.values()[index], Phase::ordinal),
                Sign::phase,
                ByteBufCodecs.BOOL,
                Sign::spits,
                ByteBufCodecs.BOOL,
                Sign::stocked,
                ByteBufCodecs.BOOL,
                Sign::fitter,
                Sign::new);
    }

    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lining_strain"),
            builder -> builder.persistent(Versioned.codec(VERSION, State.BODY))
                    .initializer(() -> Versioned.of(State.NONE)));

    /** Not saved: a pod loaded again starts with no crack at work, and so with the whole warning. */
    static final AttachmentType<Crack> CRACK =
            AttachmentRegistry.create(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lining_crack"));

    /**
     * The game time from which a full strain has waited for the Scabs (#931). Not saved: loaded again it waits
     * anew.
     */
    static final AttachmentType<Long> WAITS =
            AttachmentRegistry.create(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lining_waits"));

    /** Synced and not saved. */
    private static final AttachmentType<Versioned<Sign>> SIGN = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lining_sign"),
            builder -> builder.syncWith(Versioned.streamCodec(VERSION, Sign.STREAM), AttachmentSyncPredicate.all()));

    /** The read mark of the line on the first crack that a pilot is warned of. */
    public static final Identifier FIRST_CRACK_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/lining_cracks");

    /** A share is a sum of parts that no binary number holds. */
    private static final double ROUNDING = 1e-6;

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

    /** Puts {@code crack} at work beside {@code pod}, and shows it as it is now, if that is news. */
    private static void set(PodEntity pod, Crack crack) {
        pod.setAttached(CRACK, crack);
        boolean stocked = pod.getControllingPassenger() instanceof ServerPlayer pilot && PodLining.hasBrick(pod, pilot);
        Sign now = new Sign(crack.brick(), crack.phase(), crack.spitTick() >= 0, stocked, PodFitter.stocked(pod));
        if (!sign(pod).equals(Optional.of(now))) {
            pod.setAttached(SIGN, Versioned.of(now));
        }
    }

    /** The crack is at work no more: its brick, if it is still there, stops glowing. */
    private static void end(ServerLevel level, PodEntity pod, BlockPos brick) {
        pod.removeAttached(CRACK);
        pod.removeAttached(SIGN);
        if (new LoadedBlocks(level).canChange(brick)) {
            SlagBrickBlock.close(level, brick);
        }
    }

    /** Whether a pod works on the crack of the brick at {@code pos}. */
    public static boolean isAtWork(ServerLevel level, BlockPos pos) {
        // entity-query: asked by a block that ticks, of a pod that has to touch it
        return !level.getEntitiesOfClass(
                        PodEntity.class,
                        new AABB(pos).inflate(1),
                        pod -> sign(pod)
                                .filter(sign -> sign.brick().equals(pos))
                                .isPresent())
                .isEmpty();
    }

    /**
     * Whether a crack is at work beside {@code pod} that a crew should be left alone with: one trouble at a time
     * (#2732). Not for good: one that nobody mends holds nothing else off after {@link
     * LiningStrainTuning#aloneTicks}.
     */
    public static boolean needsTheCrew(PodEntity pod) {
        Crack crack = pod.getAttached(CRACK);
        return crack != null && crack.ticks() + crack.away() < LiningStrainTuning.DEFAULT.aloneTicks();
    }

    /**
     * Whether a wall about to crack beside {@code pod} waits: while Scabs are out for it or their lid is over it, but
     * no longer than {@link LiningStrainTuning#waitTicks} for one such trouble.
     */
    private static boolean waits(ServerLevel level, PodEntity pod) {
        if (!Scabs.trouble(pod)) {
            return false;
        }
        long now = level.getGameTime();
        Long since = pod.getAttached(WAITS);
        if (since == null) {
            pod.setAttached(WAITS, now);
            return true;
        }
        return now - since < LiningStrainTuning.DEFAULT.waitTicks();
    }

    /** Whether a cracked brick spits lava onto {@code pod} now. Server side. */
    public static boolean spits(PodEntity pod) {
        Crack crack = pod.getAttached(CRACK);
        return crack != null && crack.spitTick() >= 0 && isBeside(pod, PodFootprint.of(pod), crack.brick());
    }

    /** Coolant puts out the spit that is on {@code pod}; the next one comes in its time. True when there was one. */
    static boolean quench(PodEntity pod) {
        if (!spits(pod)) {
            return false;
        }
        Crack crack = pod.getAttachedOrThrow(CRACK);
        set(pod, new Crack(crack.brick(), crack.ticks(), crack.ticks() + 1, 0));
        return true;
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

    /**
     * Adds the time since the last look to the strain of a pod beside a lining that holds lava back. Away from every
     * one the strain runs off. A pod without power neither gathers nor loses any.
     */
    private static void look(ServerLevel level, PodEntity pod) {
        // The next pair is another wait, though the wall went by before this one was over.
        if (pod.hasAttached(WAITS) && !Scabs.trouble(pod)) {
            pod.removeAttached(WAITS);
        }
        Optional<State> read = Versioned.readable(pod, STATE);
        if (read.isEmpty()) {
            return;
        }
        State state = read.get();
        LiningStrainTuning tuning = LiningStrainTuning.DEFAULT;
        int layer = layerAt(level, pod.getBlockY());
        boolean strains = tuning.limitTicks(layer, 0) > 0;
        boolean gathers = strains && isAboard(pod) && !isOut(pod) && isStaying(pod);
        if (!PodEvents.isPowered(pod) || (!gathers && state.share() == 0)) {
            return;
        }
        List<BlockPos> holding = strains ? holding(level, pod) : List.of();
        if (holding.isEmpty()) {
            if (state.share() > 0) {
                double left = Math.max(0, state.share() - (double) tuning.lookTicks() / tuning.runOffTicks(layer));
                pod.setAttached(STATE, Versioned.of(new State(left, state.place())));
            }
            return;
        }
        if (!gathers) {
            return;
        }
        boolean fused =
                holding.stream().allMatch(brick -> level.getBlockState(brick).getValue(SlagBrickBlock.FUSED));
        int limit = tuning.limitTicks(layer, state.relined(layer, pod.blockPosition()))
                * (fused ? tuning.fusedSlower() : 1);
        double share = state.share() + (double) tuning.lookTicks() / limit;
        if (share < 1 - ROUNDING) {
            pod.setAttached(STATE, Versioned.of(new State(share, state.place())));
            return;
        }
        if (waits(level, pod)) {
            return;
        }
        pod.removeAttached(WAITS);
        BlockPos brick = holding.getFirst();
        SlagBrickBlock.widen(level, brick, SlagBrickBlock.HAIRLINE);
        pod.setAttached(STATE, Versioned.of(new State(0, state.place())));
        set(pod, new Crack(brick, 0, 0, 0));
        SpacedSounds.play(
                level,
                Vec3.atCenterOf(brick),
                DeepSound.POD_LINING_TICK,
                SoundSource.NEUTRAL,
                1f,
                1f,
                SpacedSounds.ONCE_A_TICK);
    }

    private static int layerAt(ServerLevel level, int y) {
        return LayerChain.layerAt(level, y).map(LayerChain.Band::layer).orElse(LayerChain.SURFACE);
    }

    private static void work(ServerLevel level, PodEntity pod, Crack crack) {
        BlockPos pos = crack.brick();
        LoadedBlocks blocks = new LoadedBlocks(level);
        BlockState brick = blocks.getBlockState(pos);
        if (brick.getBlock() instanceof SlagBrickBlock && !SlagBrickBlock.isCracked(brick)) {
            end(level, pod, pos);
            Versioned.readable(pod, STATE)
                    .ifPresent(state ->
                            pod.setAttached(STATE, Versioned.of(state.relinedAt(layerAt(level, pos.getY()), pos))));
            return;
        }
        PodFootprint foot = PodFootprint.of(pod);
        if (isOut(pod) || !isBeside(pod, foot, pos) || !holds(blocks, foot, pos)) {
            end(level, pod, pos);
            return;
        }
        if (crack.phase() != Phase.HAIRLINE) {
            // Another pod that left the same brick closed it.
            SlagBrickBlock.widen(level, pos, SlagBrickBlock.OPEN);
        }
        if (!isAboard(pod)) {
            set(pod, new Crack(pos, crack.ticks(), crack.quiet(), crack.away() + 1));
            return;
        }
        // Nobody climbs in into a spit, but a hop out and in again is no way round one.
        int rest = LiningStrainTuning.DEFAULT.returnTicks();
        int quiet = crack.away() >= rest ? crack.ticks() + 1 + rest : crack.quiet();
        Crack now = new Crack(pos, crack.ticks() + 1, quiet, 0);
        set(pod, now);
        if (crack.phase() == Phase.HAIRLINE && now.phase() != Phase.HAIRLINE) {
            SlagBrickBlock.widen(level, pos, SlagBrickBlock.OPEN);
            SpacedSounds.play(
                    level,
                    Vec3.atCenterOf(pos),
                    DeepSound.POD_LINING_CREAK,
                    SoundSource.NEUTRAL,
                    1f,
                    1f,
                    SpacedSounds.ONCE_A_TICK);
            warn(level, pod, pos);
        }
        if (now.spitTick() == 0) {
            SpacedSounds.play(
                    level,
                    Vec3.atCenterOf(pos),
                    DeepSound.POD_LINING_SPIT,
                    SoundSource.NEUTRAL,
                    1f,
                    1f,
                    SpacedSounds.ONCE_A_TICK);
            burnPeople(level, jet(foot, pos));
        }
    }

    /**
     * Tells who has no readout to say it: a rider in a seat without the gauges, and a person on foot near the brick.
     * A fitter with a brick reads their own key, and a fitter's watch lays it again before anybody has to be told.
     * Each pilot reads once ever why it cracks and what to do: the key is theirs alone.
     */
    private static void warn(ServerLevel level, PodEntity pod, BlockPos brick) {
        for (ServerPlayer person : List.copyOf(level.players())) {
            if (person.getVehicle() == pod) {
                if (pod.getControllingPassenger() == person
                        && ReadMarks.isReadable(person)
                        && !ReadMarks.isRead(person, FIRST_CRACK_MARK)) {
                    ReadMarks.mark(person, FIRST_CRACK_MARK);
                    person.sendSystemMessage(Component.translatable(
                            "deepcharter.pod.lining.first_crack", Component.keybind("key.deepcharter.line_slab")));
                }
                if (!PodSeat.showsPodStatus(pod, person)
                        && PodFitter.of(pod).by().isEmpty()) {
                    // action-bar: deepcharter.pod.lining.crack_fitter deepcharter.pod.lining.crack_aboard
                    // action-bar: deepcharter.pod.lining.crack_operator_minds deepcharter.pod.lining.crack_fitter_minds
                    // action-bar: deepcharter.pod.lining.crack_alone
                    person.sendOverlayMessage(aboard(pod, person));
                }
            } else if (!isShielded(person)
                    && brick.closerToCenterThan(person.position(), LiningStrainTuning.DEFAULT.placeReach())) {
                person.sendOverlayMessage(Component.translatable("deepcharter.pod.lining.crack_foot"));
            }
        }
    }

    /** What {@code rider}, who has no gauges, can do about a crack: lay it, or tell whoever minds the pod. */
    private static Component aboard(PodEntity pod, ServerPlayer rider) {
        if (PodSeat.isFitter(pod, rider) && PodLining.hasBrick(pod, rider)) {
            return Component.translatable(
                    "deepcharter.pod.lining.crack_fitter", Component.keybind("key.deepcharter.line_slab"));
        }
        Player minder = PodSeats.onWatch(pod);
        if (minder == null) {
            return Component.translatable("deepcharter.pod.lining.crack_alone");
        }
        // With nobody at the controls, the operator or the fitter minds the pod.
        return Component.translatable(
                PodSeat.isOperator(pod, minder)
                        ? "deepcharter.pod.lining.crack_operator_minds"
                        : PodSeat.isFitter(pod, minder)
                                ? "deepcharter.pod.lining.crack_fitter_minds"
                                : "deepcharter.pod.lining.crack_aboard");
    }

    /** A spit burns each person on foot in it once, and sets nobody alight. */
    private static void burnPeople(ServerLevel level, AABB jet) {
        for (ServerPlayer person : List.copyOf(level.players())) {
            if (!isShielded(person) && person.getBoundingBox().intersects(jet)) {
                person.hurtServer(level, level.damageSources().lava(), LiningStrainTuning.DEFAULT.spitDamage());
            }
        }
    }

    /** As in lava ({@code LavaHazard}): a pod shields its riders, and a wreck does not. */
    private static boolean isShielded(ServerPlayer person) {
        return person.getVehicle() instanceof PodEntity pod && !Wrecks.isWreck(pod);
    }

    /** Somebody is aboard a running pod. The running shakes the wall: a pod without power is as an empty one. */
    private static boolean isAboard(PodEntity pod) {
        return PodSeats.onWatch(pod) != null && PodEvents.isPowered(pod);
    }

    /** A wreck, and a pod on a cable, strain nothing. */
    private static boolean isOut(PodEntity pod) {
        return Wrecks.isWreck(pod) || PodTowing.isTowed(pod);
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
                foot.feetY(),
                foot.lowZ() - 1,
                foot.lowX() + foot.width(),
                foot.feetY() + foot.height() - 1,
                foot.lowZ() + foot.width())) {
            if (isBeside(pod, foot, pos) && blocks.canChange(pos) && holds(blocks, foot, pos)) {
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

    /**
     * Whether {@code pos} is in the wall beside {@code pod}, where a spit from it meets the hull and the lining key
     * reaches it.
     */
    private static boolean isBeside(PodEntity pod, PodFootprint foot, BlockPos pos) {
        return pos.distManhattan(beside(foot, pos)) == 1
                && pos.getY() < foot.feetY() + foot.height()
                && jet(foot, pos).intersects(pod.getBoundingBox());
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
    static boolean holds(LoadedBlocks blocks, PodFootprint foot, BlockPos pos) {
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
