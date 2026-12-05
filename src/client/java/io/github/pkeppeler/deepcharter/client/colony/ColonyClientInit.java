package io.github.pkeppeler.deepcharter.client.colony;

import io.github.pkeppeler.deepcharter.colony.plinth.PlinthRegistry;

import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.minecraft.world.level.block.entity.BlockEntityTypes;

/** The colony's client parts: the Company look of the vanilla chest (#1421), and the find sets' plinths (#1878). */
public final class ColonyClientInit {
    private ColonyClientInit() {}

    // Fabric deprecated BlockEntityRendererRegistry; vanilla BlockEntityRenderers.register is private
    @SuppressWarnings("deprecation")
    public static void init() {
        SupplyCrateRenderer.registerModels();
        // Replaces vanilla's renderer for the chest's type; the crate hands every look but the plain chest back to it.
        BlockEntityRendererRegistry.register(BlockEntityTypes.CHEST, SupplyCrateRenderer::new);
        PlinthRenderer.registerModels();
        BlockEntityRendererRegistry.register(PlinthRegistry.PLINTH_ENTITY, PlinthRenderer::new);
        ClientFindSets.init();
    }
}
