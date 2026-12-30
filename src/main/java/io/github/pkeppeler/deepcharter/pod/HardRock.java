package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.TierRefusal;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

/**
 * The rock of layers 5 and 6, hornfels and scoria, asks for a better drill (#2563, #2717, ADR 0289): one under {@link
 * HardRockTuning#drillTier} cuts it {@link HardRockTuning#slower} times as slowly, and never refuses it. No blast goes
 * through it either: a charge of any kind opens one slab of it. The one place both rules are written. The rock alone is
 * hard: ore, crystal and Densestone in it are as they are anywhere, though a slab takes as long as its hardest block.
 */
public final class HardRock {
    public static final Identifier FIRST_CUT_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_hard_rock");

    /**
     * The tick of each slab on which its pilot is told: once a slab, every ten seconds or more, so the line leaves the
     * bar free for a warning, and not at a tap of the key.
     */
    private static final int TOLD_AT = 10;

    /** Ticks between two bursts of sparks. */
    private static final int SPARK_TICKS = 8;

    private HardRock() {}

    static void init() {
        BlockReadouts.SHARED.addHint((state, level, pos, viewer) ->
                is(state) && !(viewer.getVehicle() instanceof PodEntity pod && slows(state, drillTier(pod)) == 1)
                        ? Optional.of(hint(state, viewer))
                        : Optional.empty());
    }

    public static boolean is(BlockState state) {
        return asks(state) > 0;
    }

    /** The drill tier from which {@code state} is cut as any other rock; 0 for rock that is not hard. */
    public static int asks(BlockState state) {
        if (state.is(LayerBlocks.HORNFELS)) {
            return HardRockTuning.DEFAULT.drillTier();
        }
        return state.is(LayerBlocks.SCORIA) ? HardRockTuning.DEFAULT.scoriaTier() : 0;
    }

    /** How many times as long a drill of {@code drillTier} takes to cut {@code state} as its hardness says. */
    public static int slows(BlockState state, int drillTier) {
        return drillTier < asks(state) ? HardRockTuning.DEFAULT.slower() : 1;
    }

    static int drillTier(PodEntity pod) {
        return PodComponents.effectiveTier(pod, ComponentTrack.DRILL);
    }

    /**
     * What the readout says of the rock to a person on foot, and to a crew whose drill is too weak for it. From a seat
     * the crosshair rests on the pod itself, so there the lines of {@link #grind} say it.
     */
    private static Component hint(BlockState rock, Player viewer) {
        return line("hint.deepcharter.hard_rock", rock, viewer.getVehicle() instanceof PodEntity pod ? pod : null);
    }

    /**
     * A line on {@code rock}: the drill tier it asks for, how much faster that is, its name and the pod to take it,
     * which is {@code own}, the reader's, when that does.
     */
    private static Component line(String key, BlockState rock, @Nullable PodEntity own) {
        int tier = asks(rock);
        Component pod = Optional.ofNullable(own)
                .map(PodEntity::chassis)
                .filter(chassis -> chassis.cap(ComponentTrack.DRILL) >= tier)
                .or(() -> Chassis.smallestTaking(ComponentTrack.DRILL, tier))
                .map(TierRefusal::chassisName)
                .orElseThrow(() -> new IllegalStateException(
                        "no pod takes the tier " + tier + " drill that " + rock + " asks for"));
        return Component.translatable(
                key, tier, HardRockTuning.DEFAULT.slower(), rock.getBlock().getName(), pod);
    }

    /**
     * Tick {@code ticks} of a slab under a drill that is too weak for the {@code rock} in it: sparks, and the cause
     * and the ways on in words.
     */
    static void grind(
            PodEntity pod,
            ServerLevel level,
            Direction direction,
            int ticks,
            BlockState rock,
            Optional<BlockState> lowIn) {
        if (pod.tickCount % SPARK_TICKS == 0) {
            level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK,
                    pod.getX() + direction.getStepX() * pod.getBbWidth() / 2,
                    pod.getY() + (direction == Direction.DOWN ? 0 : 0.9),
                    pod.getZ() + direction.getStepZ() * pod.getBbWidth() / 2,
                    4,
                    0.3,
                    0.2,
                    0.3,
                    0.1);
        }
        if (ticks != TOLD_AT) {
            return;
        }
        // The two lines would lie over each other, so a pilot who reads the long one has the short one next slab. With
        // the hull low in hot rock the line that says to leave stands in its place, on the first slab too (#2804).
        if (lowIn.isPresent()) {
            HotRock.warn(pod, HotRock.hullPerSlab(pod, lowIn.get()));
        } else if (pod.getControllingPassenger() instanceof ServerPlayer pilot && !isToBeTaught(pilot)) {
            // action-bar: deepcharter.pod.drill.hard_rock
            pilot.sendOverlayMessage(line("deepcharter.pod.drill.hard_rock", rock, pod));
        }
        for (Entity rider : pod.getPassengers()) {
            if (rider instanceof ServerPlayer player && isToBeTaught(player)) {
                ReadMarks.mark(player, FIRST_CUT_MARK);
                player.sendSystemMessage(line("deepcharter.pod.drill.hard_rock_first", rock, pod));
            }
        }
    }

    private static boolean isToBeTaught(ServerPlayer player) {
        return ReadMarks.isReadable(player) && !ReadMarks.isRead(player, FIRST_CUT_MARK);
    }

    /**
     * Whether a blast that goes out from {@code source} opens the hard rock at {@code cell}: only what has no hard rock
     * between it and the source along one of the axes, so a face of it loses one slab. {@code hard} says where the rock
     * stood before the blast.
     */
    public static boolean opensFrom(BoundingBox source, BlockPos cell, Predicate<BlockPos> hard) {
        List<BlockPos> toward = List.of(
                cell.offset(step(cell.getX(), source.minX(), source.maxX()), 0, 0),
                cell.offset(0, step(cell.getY(), source.minY(), source.maxY()), 0),
                cell.offset(0, 0, step(cell.getZ(), source.minZ(), source.maxZ())));
        return toward.stream().anyMatch(next -> !next.equals(cell) && !hard.test(next));
    }

    private static int step(int at, int low, int high) {
        return at < low ? 1 : at > high ? -1 : 0;
    }

    /** As {@link #opensFrom}, for a blast that bores along {@code site}'s facing: the first of it in each run. */
    static boolean opensAlong(ChargeSite site, BlockPos cell, Predicate<BlockPos> hard) {
        Direction back = site.facing().getOpposite();
        BoundingBox volume = BoundingBox.fromCorners(site.low(), site.high());
        for (BlockPos before = cell.relative(back); volume.isInside(before); before = before.relative(back)) {
            if (hard.test(before)) {
                return false;
            }
        }
        return true;
    }
}
