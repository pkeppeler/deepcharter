package io.github.pkeppeler.deepcharter.creature.scab;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * The crust that Scabs close a bore with (#931). Fresh it glows and burns who stands on it; it cools, and then it
 * crumbles by itself, so no way home stays shut. Both waits are scheduled ticks, which are saved with the chunk. It
 * drops nothing. A pod goes through it with {@link io.github.pkeppeler.deepcharter.pod.PodCrustPush}.
 */
public final class ScabCrustBlock extends Block {
    public static final BooleanProperty FRESH = BooleanProperty.create("fresh");

    /** Whether it holds back still lava whose place it took, and gives it back however it goes. */
    public static final BooleanProperty PLUG = BooleanProperty.create("plug");

    public ScabCrustBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FRESH, true).setValue(PLUG, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FRESH, PLUG);
    }

    /** Crumbled, dug, blasted or pushed out: the lava that was there is there again. */
    @Override
    protected void affectNeighborsAfterRemoval(
            BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        if (state.getValue(PLUG) && level.getBlockState(pos).isAir()) {
            level.setBlock(pos, Blocks.LAVA.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState before, boolean moved) {
        ScabTuning.Crust tuning = ScabTuning.DEFAULT.crust();
        // A tick asked for while another waits for the cell is dropped, and broken crust leaves its own behind.
        if (level instanceof ServerLevel server) {
            server.getBlockTicks().clearArea(new BoundingBox(pos));
        }
        level.scheduleTick(pos, this, state.getValue(FRESH) ? tuning.coolTicks() : tuning.crumbleTicks());
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(FRESH) && Scabs.keepHot(level, pos)) {
            level.scheduleTick(pos, this, ScabTuning.DEFAULT.crust().coolTicks());
        } else if (state.getValue(FRESH)) {
            // Setting it runs onPlace, which waits for it to crumble.
            level.setBlock(pos, state.setValue(FRESH, false), Block.UPDATE_ALL);
        } else {
            level.destroyBlock(pos, false);
        }
    }

    /** As vanilla's magma: a careful step does not burn. */
    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (state.getValue(FRESH)
                && level instanceof ServerLevel server
                && entity instanceof LivingEntity
                && !entity.isSteppingCarefully()) {
            entity.hurtServer(
                    server,
                    level.damageSources().hotFloor(),
                    ScabTuning.DEFAULT.crust().stepDamage());
        }
        super.stepOn(level, pos, state, entity);
    }
}
