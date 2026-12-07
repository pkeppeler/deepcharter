package io.github.pkeppeler.deepcharter.outpost;

import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Fungal felt (#926, ADR 0179): a curtain pressed from the Hollows' glowcaps. A pod and a person push through it; a
 * creature, a sound and a reach do not. Its collision depends on who asks: none for a pod or a player, a full cube for
 * anything else, the context with no entity included. So the shell's rule ({@link OutpostShell}), which asks with no
 * entity, reads it as a block that closes a pocket, and a pod's drill leaves it alone ({@code deepcharter:pod_passes}).
 * It is rated for nothing ({@code rating/none}): a visit or a burst that reaches it breaks it.
 */
public final class FeltBlock extends Block {
    public static final MapCodec<FeltBlock> CODEC = simpleCodec(FeltBlock::new);

    public FeltBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<FeltBlock> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getCollisionShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return passes(context) ? Shapes.empty() : Shapes.block();
    }

    /** True when {@code context} is a pod's or a player's: they push through the felt. */
    static boolean passes(CollisionContext context) {
        return context instanceof EntityCollisionContext entity
                && (entity.getEntity() instanceof PodEntity || entity.getEntity() instanceof Player);
    }
}
