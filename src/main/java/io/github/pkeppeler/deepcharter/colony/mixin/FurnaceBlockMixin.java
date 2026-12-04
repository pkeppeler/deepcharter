package io.github.pkeppeler.deepcharter.colony.mixin;

import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;

/**
 * The vanilla furnace draws as the Company firebox (#1421, ADR 0134), a model on skids with a flue that leaves gaps
 * inside its block. Vanilla counts the furnace a whole occluder, so a block beside it skips the face it turns to the
 * furnace and the world shows through the gaps. This mixin adds two overrides to {@code FurnaceBlock}, which declares
 * neither: {@code getOcclusionShape(BlockState)} returns no shape, so no neighbour face is culled, and
 * {@code getLightDampening(BlockState)} returns the 15 vanilla gives a solid block, so light stops at a furnace as
 * before. Collision, outline and redstone read other shapes and do not change.
 */
@Mixin(FurnaceBlock.class)
public abstract class FurnaceBlockMixin extends AbstractFurnaceBlock {
    /** What vanilla's {@code BlockBehaviour.getLightDampening} returns for a block whose occlusion is whole. */
    private static final int SOLID_LIGHT_DAMPENING = 15;

    // Mixin never calls it; javac needs it to extend AbstractFurnaceBlock.
    protected FurnaceBlockMixin(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getOcclusionShape(BlockState state) {
        return Shapes.empty();
    }

    @Override
    protected int getLightDampening(BlockState state) {
        return SOLID_LIGHT_DAMPENING;
    }
}
