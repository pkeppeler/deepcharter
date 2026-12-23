package io.github.pkeppeler.deepcharter.client.colony;

import io.github.pkeppeler.deepcharter.colony.plinth.PlinthRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.ChestRenderState;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

/**
 * The colony's client parts: the Company look of the vanilla chests (#1421, #1836, #1843), and the find sets' plinths
 * (#1878).
 */
public final class ColonyClientInit {
    private ColonyClientInit() {}

    // Fabric deprecated BlockEntityRendererRegistry; vanilla BlockEntityRenderers.register is private
    @SuppressWarnings("deprecation")
    public static void init() {
        SupplyCrateRenderer.registerModels();
        // Replaces vanilla's renderer for the chest's type, which the copper chests share, and the trapped chest's.
        BlockEntityRendererRegistry.register(BlockEntityTypes.CHEST, SupplyCrateRenderer::chest);
        // Typed as the chest's provider, so it serves the trapped chest's type, whose entity is a chest.
        BlockEntityRendererProvider<ChestBlockEntity, ChestRenderState> trapped = SupplyCrateRenderer::trappedChest;
        BlockEntityRendererRegistry.register(BlockEntityTypes.TRAPPED_CHEST, trapped);
        PlinthRenderer.registerModels();
        BlockEntityRendererRegistry.register(PlinthRegistry.PLINTH_ENTITY, PlinthRenderer::new);
        ClientFindSets.init();
        TownSilhouette.init();
    }
}
