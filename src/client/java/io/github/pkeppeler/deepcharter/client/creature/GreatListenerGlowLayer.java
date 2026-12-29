package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.constant.DataTickets;
import com.geckolib.renderer.base.GeoRenderer;
import com.geckolib.renderer.base.RenderPassInfo;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerBody;
import java.util.function.ToDoubleFunction;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

/**
 * Draws one of the Great Listener's two glowmasks at full bright (#929): its nerve, which a sonar burst puts out, and
 * its nodes, which stay lit under one. As the other creatures', a mask is designed for vanilla's {@code eyes} render
 * type (docs/tooling/geckolib-audit.md).
 */
final class GreatListenerGlowLayer
        extends AutoGlowingGeoLayer<GreatListenerAnimatable, GreatListenerBody, GreatListenerRenderState> {
    private final Identifier mask;
    private final ToDoubleFunction<GreatListenerRenderState> strength;

    GreatListenerGlowLayer(
            GeoRenderer<GreatListenerAnimatable, GreatListenerBody, GreatListenerRenderState> renderer,
            Identifier mask,
            ToDoubleFunction<GreatListenerRenderState> strength) {
        super(renderer);
        this.mask = mask;
        this.strength = strength;
    }

    @Override
    protected Identifier getTextureResource(GreatListenerRenderState renderState) {
        return mask;
    }

    /** Not drawn at all while it is out: the whole model goes over it again. */
    @Override
    public void submitRenderTask(RenderPassInfo<GreatListenerRenderState> pass, SubmitNodeCollector collector) {
        float shown = (float) strength.applyAsDouble(pass.renderState());
        if (shown <= 0f) {
            return;
        }
        int skin = pass.renderColor();
        pass.renderState().addGeckolibData(DataTickets.RENDER_COLOR, ARGB.white(shown));
        super.submitRenderTask(pass, collector);
        pass.renderState().addGeckolibData(DataTickets.RENDER_COLOR, skin);
    }
}
