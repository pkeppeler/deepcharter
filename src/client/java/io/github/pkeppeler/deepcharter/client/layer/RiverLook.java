package io.github.pkeppeler.deepcharter.client.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRendering;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderingRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.FluidStateModelSet;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.jspecify.annotations.Nullable;

/**
 * The lava of layer 6 (#2717), which beats: it is vanilla's lava, drawn with a texture of its own in the layer's rows.
 * A place draws the same animated texture as the next one a step later, so the beat runs along a river, and nothing
 * ticks. One picture covers {@value #ACROSS} blocks each way. The place alone tells the texture, never a block beside
 * it.
 *
 * <p>It draws through Fabric's fluid hook with vanilla's own renderer over other sprites, which Sodium calls too.
 */
final class RiverLook implements FluidRenderHandler {
    /** Steps of the beat, one texture each. */
    private static final int PHASES = 16;

    /** Blocks along a river that share a step. */
    private static final int STRIDE = 3;

    /** Blocks each way that one picture of the lava covers, so that no pattern shows from block to block. */
    private static final int ACROSS = 3;

    /** What hands a fluid to vanilla's renderer. */
    private static final FluidRenderHandler PLAIN = new FluidRenderHandler() {};

    private static final FluidRendering.DefaultRenderer VANILLA = new FluidRendering.DefaultRenderer() {};

    /** The renderers of one load of the resources, each step of each part: another load has another model set. */
    private record Loaded(FluidStateModelSet of, List<FluidRenderer> parts) {}

    private volatile @Nullable Loaded loaded;

    static void init() {
        RiverLook look = new RiverLook();
        FluidModel.Unbaked lava = new FluidModel.Unbaked(vanilla("lava_still"), vanilla("lava_flow"), null, null);
        FluidRenderingRegistry.register(Fluids.LAVA, Fluids.FLOWING_LAVA, lava, look);
    }

    private static Material vanilla(String name) {
        return new Material(Identifier.withDefaultNamespace("block/" + name));
    }

    @Override
    public void renderFluid(
            FluidRenderer renderer,
            BlockPos pos,
            BlockAndTintGetter level,
            FluidRenderer.Output output,
            BlockState block,
            FluidState fluid) {
        CampaignBands.Band band = CampaignBands.LAYER_6;
        if (pos.getY() < band.minY() || pos.getY() > band.maxY()) {
            FluidRenderHandler.super.renderFluid(renderer, pos, level, output, block, fluid);
            return;
        }
        int step = Math.floorMod(Math.floorDiv(pos.getX() + pos.getZ(), STRIDE), PHASES);
        int part = Math.floorMod(pos.getZ(), ACROSS) * ACROSS + Math.floorMod(pos.getX(), ACROSS);
        FluidRendering.render(
                parts(renderer).get(part * PHASES + step), PLAIN, level, pos, output, block, fluid, VANILLA);
    }

    private List<FluidRenderer> parts(FluidRenderer renderer) {
        Loaded now = loaded;
        if (now == null || now.of() != renderer.fluidModels) {
            now = new Loaded(renderer.fluidModels, load(renderer.fluidModels));
            loaded = now;
        }
        return now.parts();
    }

    private static List<FluidRenderer> load(FluidStateModelSet models) {
        TextureAtlas blocks = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
        FluidModel lava = models.get(Fluids.LAVA.defaultFluidState());
        List<FluidRenderer> parts = new ArrayList<>();
        for (int i = 0; i < ACROSS * ACROSS * PHASES; i++) {
            String name = "block/river_" + i / PHASES + "_" + i % PHASES;
            Material.Baked sprite = new Material.Baked(
                    blocks.getSprite(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name)), false);
            FluidModel model = new FluidModel(lava.layer(), sprite, sprite, null, lava.tintSource());
            Map<Fluid, FluidModel> both = new HashMap<>();
            both.put(Fluids.LAVA, model);
            both.put(Fluids.FLOWING_LAVA, model);
            parts.add(new FluidRenderer(new FluidStateModelSet(both, model)));
        }
        return List.copyOf(parts);
    }
}
