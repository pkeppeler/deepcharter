package io.github.pkeppeler.deepcharter.pod;

import com.google.common.collect.MapMaker;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrustBlock;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.creature.scab.ScabWords;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.layer.LavaHazard;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * A pod goes through the Scabs' crust where its drill cannot reach (#931, ADR 0318): a drill bores down and ahead, and
 * a shaft closes overhead. A pod that climbs or backs into crust breaks the row it leans on after a moment, longer with
 * a load. Fresh crust costs some hull, never the last of it. The rescue tug has no drill, so it goes through ahead and
 * below as well.
 */
public final class PodCrustPush {
    /** Cracks that a block shows on its way, as vanilla counts them. */
    private static final int CRACKS = 10;

    private record Lean(List<BlockPos> cells, Direction way, float done, int lastTick) {}

    private static final Map<PodEntity, Lean> LEANS = new MapMaker().weakKeys().makeMap();

    private PodCrustPush() {}

    static void init() {
        PodEvents.AFTER_TICK.register(PodCrustPush::afterTick);
    }

    /** Ticks that {@code pod} as it is laden now pushes at one row. */
    public static float ticksPerRow(PodEntity pod, boolean fresh) {
        ScabTuning.Push tuning = ScabTuning.DEFAULT.push();
        PodLoad load = PodLoad.of(pod);
        float share = load.climbLimit() > 0f ? Mth.clamp(load.load() / load.climbLimit(), 0f, 1f) : 1f;
        return (fresh ? tuning.freshTicks() : tuning.cooledTicks()) * (1f + (tuning.ladenTimes() - 1f) * share);
    }

    /**
     * Whether {@code pod}'s tank lasts through a level drive of {@code drive} blocks, {@code rows} cold rows and the
     * climb of {@code blocks}, as it is laden now. A pod that cannot climb gets nowhere on any tank.
     */
    public static boolean tankLasts(PodEntity pod, int rows, double drive, double blocks) {
        PodStats stats = PodStats.of(pod);
        float burn = EngineSoot.burnMultiplier(pod);
        double ticks = drive / stats.horizontalSpeed() + rows * ticksPerRow(pod, false);
        double pushed = ticks * PodFuel.drainPercentPerTick(stats, PodFuel.Activity.MOVING) * burn;
        double gravity = pod.gravityPull(PodTuning.DEFAULT.movement().gravity());
        OptionalDouble climb =
                ReturnGauge.percentToClimb(stats, PodLoad.of(pod, stats).lift(), gravity, burn, blocks);
        return climb.isPresent() && pushed + climb.getAsDouble() <= pod.fuel();
    }

    private static void afterTick(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)) {
            return;
        }
        Direction way = way(pod);
        List<BlockPos> crust = way == null ? List.of() : against(level, pod, way);
        Lean lean = LEANS.get(pod);
        if (way == null || crust.isEmpty()) {
            if (lean != null
                    && pod.tickCount - lean.lastTick()
                            > ScabTuning.DEFAULT.push().restTicks()) {
                LEANS.remove(pod);
                pod.setPushing(0);
                crack(level, pod, lean.cells(), -1);
            }
            return;
        }
        if (lean != null && !lean.cells().equals(crust)) {
            crack(level, pod, lean.cells(), -1);
        }
        float before = lean != null
                        && lean.way() == way
                        && lean.cells().equals(crust)
                        && pod.tickCount - lean.lastTick()
                                <= ScabTuning.DEFAULT.push().restTicks()
                ? lean.done()
                : 0f;
        boolean fresh =
                crust.stream().anyMatch(cell -> level.getBlockState(cell).getValue(ScabCrustBlock.FRESH));
        float done = before + 1f / ticksPerRow(pod, fresh);
        if (done < 1f) {
            LEANS.put(pod, new Lean(crust, way, done, pod.tickCount));
            pod.setPushing(Math.max(1, (int) (done * 100)));
            crack(level, pod, crust, (int) (done * CRACKS));
            return;
        }
        LEANS.remove(pod);
        pod.setPushing(0);
        crack(level, pod, crust, -1);
        crust.forEach(cell -> level.destroyBlock(cell, false));
        if (fresh) {
            burn(pod);
        }
    }

    /** The way a pod leans where its drill does not work, or null. */
    private static @Nullable Direction way(PodEntity pod) {
        if (!PodEvents.isPowered(pod) || !(pod.getControllingPassenger() instanceof ServerPlayer pilot)) {
            return null;
        }
        Input input = pilot.getLastClientInput();
        if (input.jump() && pod.flying() && pod.verticalCollision && !pod.verticalCollisionBelow) {
            return Direction.UP;
        }
        boolean tug = pod.chassis().isTug();
        if (pod.horizontalCollision && input.forward() != input.backward()) {
            Direction facing = PodSteering.nearestCardinal(pod);
            if (input.backward()) {
                return facing.getOpposite();
            }
            if (tug) {
                return facing;
            }
        }
        return tug && pod.onGround() && !input.jump() ? Direction.DOWN : null;
    }

    /**
     * The crust right before the pod's hull that way, in one order each time. With a wider pod on its cable it is that
     * of a bore the wider one fits, wherever in it the puller is, or the tow would stay behind under what is left.
     */
    private static List<BlockPos> against(ServerLevel level, PodEntity pod, Direction way) {
        // In from the edges, so that a hull flush with a wall does not count the cells behind it.
        AABB hull = pod.getBoundingBox().deflate(PodFootprint.EPSILON);
        Chassis own = pod.chassis();
        int wider = 0;
        int taller = 0;
        for (PodEntity towed : PodTowing.towed(pod)) {
            wider = Math.max(wider, towed.chassis().boreWidth() - own.boreWidth());
            taller = Math.max(taller, towed.chassis().boreHeight() - own.boreHeight());
        }
        Direction.Axis axis = way.getAxis();
        AABB next = face(hull, way)
                .inflate(
                        axis == Direction.Axis.X ? 0 : wider,
                        axis == Direction.Axis.Y ? 0 : taller,
                        axis == Direction.Axis.Z ? 0 : wider);
        LoadedBlocks blocks = new LoadedBlocks(level);
        List<BlockPos> crust = new ArrayList<>();
        for (BlockPos cell : BlockPos.betweenClosed(
                BlockPos.containing(next.minX, next.minY, next.minZ),
                BlockPos.containing(next.maxX, next.maxY, next.maxZ))) {
            BlockState state = blocks.getBlockState(cell);
            // A plug is in the wall and holds lava back: never in the way, and a tow's width reaches that far.
            if (state.is(ScabCrust.BLOCK) && !state.getValue(ScabCrustBlock.PLUG) && blocks.canChange(cell)) {
                crust.add(cell.immutable());
            }
        }
        return crust;
    }

    /** The thin box that lies just before {@code hull} that way. */
    private static AABB face(AABB hull, Direction way) {
        double reach = 0.1;
        return switch (way) {
            case UP -> new AABB(hull.minX, hull.maxY, hull.minZ, hull.maxX, hull.maxY + reach, hull.maxZ);
            case DOWN -> new AABB(hull.minX, hull.minY - reach, hull.minZ, hull.maxX, hull.minY, hull.maxZ);
            case EAST -> new AABB(hull.maxX, hull.minY, hull.minZ, hull.maxX + reach, hull.maxY, hull.maxZ);
            case WEST -> new AABB(hull.minX - reach, hull.minY, hull.minZ, hull.minX, hull.maxY, hull.maxZ);
            case SOUTH -> new AABB(hull.minX, hull.minY, hull.maxZ, hull.maxX, hull.maxY, hull.maxZ + reach);
            case NORTH -> new AABB(hull.minX, hull.minY, hull.minZ - reach, hull.maxX, hull.maxY, hull.minZ);
        };
    }

    private static void crack(ServerLevel level, PodEntity pod, List<BlockPos> crust, int stage) {
        for (int n = 0; n < crust.size(); n++) {
            // An id for each cell that no entity has: vanilla shows one crack for each id.
            level.destroyBlockProgress(-(pod.getId() * 64 + n) - 1, crust.get(n), stage);
        }
    }

    private static void burn(PodEntity pod) {
        ScabTuning.Push tuning = ScabTuning.DEFAULT.push();
        float spare = pod.hull() - tuning.leastHull() * pod.maxHull();
        float due = Math.min(spare, tuning.freshHull() * pod.maxHull() * PodComponents.radiatorRatio(pod));
        if (!(due > 0f)) {
            return;
        }
        float times = LavaHazard.times(pod);
        if (!PodHeatShield.soaksAll(pod, due, times) && PodCoolant.coolCrust(pod, tuning.coolantQuenches())) {
            ScabWords.cooled(pod, tuning.coolantQuenches());
            return;
        }
        // Asked last: a shield burns its bricks for what it is shown.
        float past = PodHeatShield.absorb(pod, due, times);
        if (past > 0f) {
            HullLosses.take(pod, HullCause.SCAB_CRUST, past);
            ScabWords.burned(pod, past);
        }
    }
}
