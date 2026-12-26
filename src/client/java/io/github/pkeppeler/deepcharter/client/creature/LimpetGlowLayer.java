package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.renderer.base.GeoRenderer;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import io.github.pkeppeler.deepcharter.creature.Limpet;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * Draws the glowmask of the limpet's pale rim at full bright while its shell is open, so that one that comes shows in
 * the dark water with no light source. A shut one shows none: it is a stone again. GeckoLib draws it with vanilla's
 * {@code eyes} render type on macOS and Linux (docs/tooling/geckolib-audit.md), so the mask is designed for that.
 */
final class LimpetGlowLayer extends AutoGlowingGeoLayer<LimpetAnimatable, Limpet, LimpetRenderState> {
    LimpetGlowLayer(GeoRenderer<LimpetAnimatable, Limpet, LimpetRenderState> renderer) {
        super(renderer);
    }

    @Override
    protected Identifier getTextureResource(LimpetRenderState renderState) {
        return LimpetAssets.glowmask();
    }

    @Override
    protected @Nullable RenderType getRenderType(LimpetRenderState renderState) {
        return renderState.phase.loose() ? super.getRenderType(renderState) : null;
    }
}
