package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.DrillProof;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The place the first tow's wrecks lie (#2204): a lamplit chamber under the colony's dig yard, in the Stone Benches. It
 * is made when a charter takes the job, not by worldgen, so every world has it, one generated before this build too.
 *
 * <p>So that a stock Mole can always dig to it and a tug follow, the column over the chamber, up to the pad's ground, is
 * cleared of what a stock drill cannot bore or should not meet: lava, water, gas and undiggable rock all become the
 * ground round them. Air is left, so a bore a player dug there before stays open.
 */
public record TowJobSite(ServerLevel level, BlockPos floor, int top) {
    /** Blocks from the chamber's middle to its wall. */
    public static final int HALF = 6;

    /** Rows of air in the chamber: a Mole stands in it, and a drop into it is under the hard landing speed. */
    public static final int HEIGHT = 3;

    /** The wall round the chamber and its column that is cleared too, so nothing flows in from beside them. */
    private static final int SHELL = 1;

    /** Where the wrecks lie, from the chamber's middle, which is left for the Mole that drills in. */
    private static final List<BlockPos> SPOTS =
            List.of(new BlockPos(-3, 0, -3), new BlockPos(3, 0, -3), new BlockPos(-3, 0, 3), new BlockPos(3, 0, 3));

    /**
     * The site of this world; empty before the colony's pad is chosen, or in a world with no layer 1. The campaign
     * world's layer 1 is a band of the overworld; otherwise it is a dimension of its own, under the same columns.
     */
    public static Optional<TowJobSite> of(MinecraftServer server) {
        HangarTuning tuning = HangarTuning.DEFAULT;
        return Colony.placed(server).flatMap(colony -> {
            ServerLevel overworld = server.overworld();
            List<Band> bands = LayerChain.campaignLayersIn(overworld);
            ServerLevel level;
            Band band;
            int top;
            if (!bands.isEmpty()) {
                level = overworld;
                band = bands.getFirst();
                top = colony.center().getY() - 1;
            } else {
                level = server.getLevel(LayerChain.dimension(1));
                if (level == null) {
                    return Optional.empty();
                }
                band = LayerChain.layerAt(level, level.getMinY()).orElse(null);
                if (band == null) {
                    return Optional.empty();
                }
                top = band.maxY();
            }
            BlockPos floor = new BlockPos(
                    colony.center().getX() + tuning.jobSiteEast(),
                    band.maxY() - tuning.jobRowsDown(),
                    colony.center().getZ() + tuning.jobSiteSouth());
            return Optional.of(new TowJobSite(level, floor, top));
        });
    }

    /** Clears the column and lays the chamber. Loads the chunks it touches, which are round the console's player. */
    public void prepare() {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int reach = HALF + SHELL;
        for (int y = floor.getY() - 1; y <= top; y++) {
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    pos.set(floor.getX() + dx, y, floor.getZ() + dz);
                    BlockState state = level.getBlockState(pos);
                    boolean inChamber = Math.abs(dx) <= HALF
                            && Math.abs(dz) <= HALF
                            && y >= floor.getY()
                            && y < floor.getY() + HEIGHT;
                    if (inChamber) {
                        if (!state.isAir() && !state.is(ColonyBlocks.COMPANY_LAMP)) {
                            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                        }
                    } else if (blocksTheBore(state, pos) || (y == floor.getY() - 1 && state.isAir())) {
                        level.setBlock(pos, ground(y), Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
        for (int dx = -HALF + 1; dx <= HALF - 1; dx += 2 * HALF - 2) {
            for (int dz = -HALF + 1; dz <= HALF - 1; dz += 2 * HALF - 2) {
                level.setBlock(
                        floor.offset(dx, 0, dz), ColonyBlocks.COMPANY_LAMP.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    /** True for a block a stock Mole cannot bore, or that would hurt a pilot who bored into it. */
    private boolean blocksTheBore(BlockState state, BlockPos pos) {
        return !state.getFluidState().isEmpty()
                || state.is(HazardBlocks.GAS_POCKET)
                || state.is(HazardBlocks.UNDIGGABLE)
                || state.getDestroySpeed(level, pos) < 0
                || (state.getBlock() instanceof DrillProof proof && proof.drillProof(level, pos));
    }

    private BlockState ground(int y) {
        return LayerBlocks.layerGroundOf(level, y).orElse(Blocks.STONE).defaultBlockState();
    }

    /** A free place for one more wreck; empty when a wreck lies in every one. */
    public Optional<Vec3> freeSpot() {
        return SPOTS.stream()
                .map(spot -> Vec3.atBottomCenterOf(floor.offset(spot)))
                .filter(spot -> {
                    AABB box = PodRegistry.typeOf(Chassis.MOLE).getDimensions().makeBoundingBox(spot);
                    // entity-query: the chamber is within the chunks the console's player stands in, which tick
                    return level.getEntitiesOfClass(PodEntity.class, box).isEmpty();
                })
                .findFirst();
    }
}
