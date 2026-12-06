package io.github.pkeppeler.deepcharter.outpost.tower;

import io.github.pkeppeler.deepcharter.creature.DrawSources;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * One cell of a light tower's light (#1614): an invisible block of real block light in the air round a burning tower,
 * so the light engine, the spawn rules and anything that reads block light see it with no special case, as a flare is
 * seen. It has no shape, so nothing walks into it, clicks it or stands on it; any block or fluid replaces it; it drops
 * nothing and has no item.
 *
 * <p>Its tower puts it there and takes it away ({@link LightTowerBlockEntity}). One the tower could not take away (its
 * chunk was not loaded when the tower went dark or was broken) puts itself out on a random tick when no burning tower's
 * light holds it, so a glow never outlives its tower by more than a few minutes. A tower that loads after its glows
 * re-lights any that went out.
 */
public final class TowerGlowBlock extends Block {
    TowerGlowBlock(Properties properties) {
        super(properties
                .noCollision()
                .noOcclusion()
                .replaceable()
                .noLootTable()
                .randomTicks()
                .pushReaction(PushReaction.POPPED)
                .lightLevel(state -> LightTowerTuning.DEFAULT.glowLevel()));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state) {
        return true;
    }

    /** A glow that no burning tower's light holds goes out. */
    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!DrawSources.inTowerLight(level, Vec3.atCenterOf(pos))) {
            level.removeBlock(pos, false);
        }
    }
}
