package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.renderer.base.GeoRenderer;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import net.minecraft.resources.Identifier;

/**
 * Draws the glowmask of the Scab's cold flesh and of the lava it carries at full bright: the cold light tells it from
 * the hot rock it comes over. GeckoLib draws it with vanilla's {@code eyes} render type on macOS and Linux
 * (docs/tooling/geckolib-audit.md), so the mask is designed for that.
 */
final class ScabGlowLayer extends AutoGlowingGeoLayer<ScabAnimatable, Scab, ScabRenderState> {
    ScabGlowLayer(GeoRenderer<ScabAnimatable, Scab, ScabRenderState> renderer) {
        super(renderer);
    }

    @Override
    protected Identifier getTextureResource(ScabRenderState renderState) {
        return ScabAssets.glowmask();
    }
}
