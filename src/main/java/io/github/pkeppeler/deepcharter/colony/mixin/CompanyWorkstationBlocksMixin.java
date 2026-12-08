package io.github.pkeppeler.deepcharter.colony.mixin;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;

/**
 * The vanilla crafting table and smithing table draw as the Company workbench and press (#1837, ADR 0134), shaped
 * models that leave gaps inside their block, as the firebox does ({@code CompanyFurnaceBlocksMixin}). Vanilla counts
 * each a whole occluder, so a block beside or under one would skip the face it turns to it and the world would show
 * through the gaps. The smithing table's class extends the crafting table's and declares neither method, so one
 * override covers both; it checks the block, so any other subclass (another mod's table) keeps vanilla's answer.
 * {@code getOcclusionShape(BlockState)} returns no shape and {@code getLightDampening(BlockState)} the 15 vanilla gives
 * a solid block, so light stops at them as before. Collision, outline and redstone read other shapes and do not change.
 */
@Mixin(CraftingTableBlock.class)
public abstract class CompanyWorkstationBlocksMixin extends Block {
    /** What vanilla's {@code BlockBehaviour.getLightDampening} returns for a block whose occlusion is whole. */
    private static final int SOLID_LIGHT_DAMPENING = 15;

    // Mixin never calls it; javac needs it to extend Block.
    protected CompanyWorkstationBlocksMixin(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getOcclusionShape(BlockState state) {
        return restyled(state) ? Shapes.empty() : super.getOcclusionShape(state);
    }

    @Override
    protected int getLightDampening(BlockState state) {
        return restyled(state) ? SOLID_LIGHT_DAMPENING : super.getLightDampening(state);
    }

    private static boolean restyled(BlockState state) {
        return state.is(Blocks.CRAFTING_TABLE) || state.is(Blocks.SMITHING_TABLE);
    }
}
