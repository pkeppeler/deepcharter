package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** The Haul Road's lamps, which a signed-on player on the road lights and which then stay lit. */
public final class RoadLamps {
    private RoadLamps() {}

    /** Puts out every loaded lamp when the test ends, so a later test finds the road dark. */
    public static void darkenOnFinish(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        HaulRoad.of(helper.getLevel().getServer())
                .ifPresent(road -> TestCleanups.onFinish(helper, () -> {
                    for (BlockPos lamp : road.lamps()) {
                        if (!level.isLoaded(lamp)) {
                            continue;
                        }
                        BlockState state = level.getBlockState(lamp);
                        if (state.is(ColonyBlocks.COMPANY_LAMP)) {
                            level.setBlock(lamp, state.setValue(TextureProperties.ACTIVE, false), Block.UPDATE_CLIENTS);
                        }
                    }
                }));
    }
}
