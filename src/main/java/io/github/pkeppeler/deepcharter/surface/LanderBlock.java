package io.github.pkeppeler.deepcharter.surface;

import io.github.pkeppeler.deepcharter.surface.LanderBlocks.Look;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A block of the crashed lander or the mast ({@link LanderBlocks}): it comes off in panels and falls when nothing
 * holds it.
 */
abstract class LanderBlock extends Block {
    LanderBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        BlockState result = super.playerWillDestroy(level, pos, state, player);
        if (level instanceof ServerLevel server) {
            LanderFall.takePanel(server, pos, state, !player.preventsBlockDrops());
        }
        return result;
    }

    @Override
    protected void affectNeighborsAfterRemoval(
            BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        LanderFall.disturbed(level, pos);
    }

    /** Only {@link LanderFall} schedules one: the block comes down. */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        LanderFall.comeDown(level, pos, state);
    }

    /** Nothing from a block that is coming down: {@link LanderFall} has dropped it. */
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return LanderFall.paidOut(state, params) ? List.of() : super.getDrops(state, params);
    }

    /** Hull plate, by what it shows. */
    static final class Hull extends LanderBlock {
        static final EnumProperty<Look> LOOK = EnumProperty.create("look", Look.class);

        Hull(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(LOOK, Look.PALE));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(LOOK);
        }
    }

    /** Canopy cloth, by its colour and how it lies. */
    static final class Canopy extends LanderBlock {
        enum Colour implements StringRepresentable {
            ORANGE,
            PALE;

            @Override
            public String getSerializedName() {
                return name().toLowerCase(Locale.ROOT);
            }
        }

        /** Spread flat, in a low heap, or in a pile that carries another heap. */
        enum Lie implements StringRepresentable {
            FLAT(1),
            HEAP(8),
            PILE(16);

            private final VoxelShape shape;

            Lie(int height) {
                this.shape = Block.box(0, 0, 0, 16, height, 16);
            }

            @Override
            public String getSerializedName() {
                return name().toLowerCase(Locale.ROOT);
            }
        }

        private static final EnumProperty<Colour> COLOUR = EnumProperty.create("colour", Colour.class);
        private static final EnumProperty<Lie> LIE = EnumProperty.create("lie", Lie.class);

        Canopy(Properties properties) {
            super(properties);
            registerDefaultState(
                    stateDefinition.any().setValue(COLOUR, Colour.ORANGE).setValue(LIE, Lie.HEAP));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(COLOUR, LIE);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return state.getValue(LIE).shape;
        }
    }
}
