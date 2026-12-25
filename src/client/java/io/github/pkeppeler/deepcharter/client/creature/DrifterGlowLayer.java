package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.constant.DataTickets;
import com.geckolib.renderer.base.GeoRenderer;
import com.geckolib.renderer.base.RenderPassInfo;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

/**
 * Draws the glowmask of the form's core, veins or bulbs at full bright, so that a drifter glows in the dark with
 * vanilla lighting and no light source: the sense that comes before the sight. GeckoLib draws it with vanilla's {@code
 * eyes} render type on macOS and Linux and with its own emissive pipeline on Windows (docs/tooling/geckolib-audit.md),
 * so a mask is designed for {@code eyes}.
 */
final class DrifterGlowLayer extends AutoGlowingGeoLayer<DrifterAnimatable, Drifter, DrifterRenderState> {
    DrifterGlowLayer(GeoRenderer<DrifterAnimatable, Drifter, DrifterRenderState> renderer) {
        super(renderer);
    }

    @Override
    protected Identifier getTextureResource(DrifterRenderState renderState) {
        return DrifterAssets.glowmask(renderState.variant);
    }

    /** The light at its strength, and again on top while the form flares: brighter than at rest, in its own colours. */
    @Override
    public void submitRenderTask(RenderPassInfo<DrifterRenderState> pass, SubmitNodeCollector collector) {
        DrifterRenderState state = pass.renderState();
        int skin = pass.renderColor();
        draw(pass, collector, state.light);
        // A flare above 1 is more than one drawing can add.
        for (float left = state.flare; left > 0f; left--) {
            draw(pass, collector, Math.min(left, 1f));
        }
        state.addGeckolibData(DataTickets.RENDER_COLOR, skin);
    }

    private void draw(RenderPassInfo<DrifterRenderState> pass, SubmitNodeCollector collector, float strength) {
        pass.renderState().addGeckolibData(DataTickets.RENDER_COLOR, ARGB.white(strength));
        super.submitRenderTask(pass, collector);
    }
}
