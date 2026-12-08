package io.github.pkeppeler.deepcharter.colony.mixin;

import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BlastFurnaceBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.SmokerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;

/**
 * The vanilla furnace, smoker and blast furnace draw as the Company firebox, kiln and boiler (#1421, #1835, ADR 0134),
 * shaped models that leave gaps inside their block. Vanilla counts each a whole occluder, so a block beside one skips
 * the face it turns to it and the world shows through the gaps. This mixin adds two overrides to each of the three
 * classes, which declare neither: {@code getOcclusionShape(BlockState)} returns no shape, so no neighbour face is
 * culled, and {@code getLightDampening(BlockState)} returns the 15 vanilla gives a solid block, so light stops at them
 * as before. Collision, outline and redstone read other shapes and do not change. It names the three classes rather
 * than {@code AbstractFurnaceBlock}, so another mod's furnace keeps its own occlusion.
 */
@Mixin({FurnaceBlock.class, SmokerBlock.class, BlastFurnaceBlock.class})
public abstract class CompanyFurnaceBlocksMixin extends AbstractFurnaceBlock {
    /** What vanilla's {@code BlockBehaviour.getLightDampening} returns for a block whose occlusion is whole. */
    private static final int SOLID_LIGHT_DAMPENING = 15;

    // Mixin never calls it; javac needs it to extend AbstractFurnaceBlock.
    protected CompanyFurnaceBlocksMixin(Properties properties) {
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
