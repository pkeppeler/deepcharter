package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.renderer.base.GeoRenderer;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * Draws the glowmask of the Listener's nerve at full bright from the moment it wakes, so that one that comes shows in
 * the dark. One that stands shows none: it is a cluster of crystal. A sonar burst puts it out for as long as it holds
 * one. GeckoLib draws it with vanilla's {@code eyes}
 * render type on macOS and Linux (docs/tooling/geckolib-audit.md), so the mask is designed for that.
 */
final class ListenerGlowLayer extends AutoGlowingGeoLayer<ListenerAnimatable, Listener, ListenerRenderState> {
    ListenerGlowLayer(GeoRenderer<ListenerAnimatable, Listener, ListenerRenderState> renderer) {
        super(renderer);
    }

    @Override
    protected Identifier getTextureResource(ListenerRenderState renderState) {
        return ListenerAssets.glowmask();
    }

    @Override
    protected @Nullable RenderType getRenderType(ListenerRenderState renderState) {
        return renderState.phase == Listener.Phase.STAND || renderState.phase == Listener.Phase.STUNNED
                ? null
                : super.getRenderType(renderState);
    }
}
