package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LastFloor;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCues;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodHeatShield;
import io.github.pkeppeler.deepcharter.pod.PodSounder;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * Gas pockets (SPEC section 10). A pocket that is mined, by a pod drill's bore or a player's hand, blasts the blocks
 * around it of the natural rock types ({@link HazardBlocks#NATURAL_ROCK}) and hurts the pods in reach. Removing a pocket
 * any other way (a command, carving, a fluid, a piston) only removes it. A block a player built of a rock type in the
 * tag (stone, deepslate, tuff) is cleared too: the tag knows types, not who placed a block.
 */
public final class GasHazard {
    /** True while a blast clears its blocks: a pocket in the blast goes with it and does not blast again. Server thread only. */
    private static boolean venting;

    private GasHazard() {}

    public static void init() {
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (level instanceof ServerLevel server && state.is(HazardBlocks.GAS_POCKET)) {
                vent(server, pos);
            }
        });
    }

    /**
     * Hull points a blast costs: the depth in metres times the radiator factor times
     * {@code OreTuning.gasDamagePerMetre}. The depth is clamped to 0, so gas above sea level does nothing.
     *
     * @throws IllegalArgumentException if {@code radiator} is negative or not a finite number
     */
    public static float damage(int depth, float radiator) {
        if (!(radiator >= 0f) || Float.isInfinite(radiator)) {
            throw new IllegalArgumentException("A radiator factor is a finite number of at least 0, got " + radiator);
        }
        return Math.max(0, depth) * radiator * OreTuning.DEFAULT.gasDamagePerMetre();
    }

    /** A gas pocket at {@code pos} has just been mined. */
    public static void vent(ServerLevel level, BlockPos pos) {
        vent(level, pos, null, 1f);
    }

    /**
     * A gas pocket at {@code pos} has just been bored by {@code drilling}'s drill. That pod takes the blast as {@link PodSounder#drilledBlast} says
     * (less, when its sounder bled the pocket first); every other pod in reach takes the whole of it.
     *
     * @param drillingShare the share of the blast the drilling pod takes before its sounder bleeds it: below 1 for a pocket opened in a sideways bore (#424)
     */
    public static void vent(ServerLevel level, BlockPos pos, @Nullable PodEntity drilling, float drillingShare) {
        if (venting) {
            return;
        }
        venting = true;
        try {
            int radius = OreTuning.DEFAULT.blastRadius();
            int depth = Depth.of(level, pos.getY());
            // entity-query: the blast reaches blastRadius blocks round a pocket that a ticking pod has just bored, so
            // its chunks are entity-ticking
            for (PodEntity pod : level.getEntitiesOfClass(PodEntity.class, new AABB(pos).inflate(radius))) {
                float radiator = PodComponents.radiatorRatio(pod);
                float blast = damage(depth, radiator);
                float taken = PodHeatShield.absorbGas(
                        pod, pod == drilling ? PodSounder.drilledBlast(pod, blast * drillingShare) : blast);
                PodCues.hurtHull(
                        pod,
                        HullCause.GAS_BLAST,
                        taken,
                        shown -> Component.translatable("deepcharter.ore.gas_blast", shown),
                        PodCues.HitSound.BLAST,
                        ParticleTypes.SNEEZE,
                        24);
            }
            // A blast at the edge of the loaded chunks clears the rock it can reach without loading one; the
            // rest stays.
            LoadedBlocks blocks = new LoadedBlocks(level);
            for (BlockPos cell :
                    BlockPos.betweenClosed(pos.offset(-radius, -radius, -radius), pos.offset(radius, radius, radius))) {
                if (blocks.getBlockState(cell).is(HazardBlocks.NATURAL_ROCK)
                        && !LastFloor.holds(level, cell)
                        && !PodCharge.SPARES.invoker().spares(level, cell)
                        && blocks.canChange(cell)) {
                    level.destroyBlock(cell.immutable(), false);
                }
            }
        } finally {
            venting = false;
        }
        PodCharge.BLASTED.invoker().onBlasted(level, new AABB(pos).inflate(OreTuning.DEFAULT.blastRadius()), true);
    }
}
