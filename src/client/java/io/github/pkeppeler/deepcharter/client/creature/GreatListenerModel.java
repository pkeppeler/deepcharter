package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.model.GeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import net.minecraft.resources.Identifier;

final class GreatListenerModel extends GeoModel<GreatListenerAnimatable> {
    @Override
    public Identifier getModelResource(GeoRenderState renderState) {
        return GreatListenerAssets.resource();
    }

    @Override
    public Identifier getTextureResource(GeoRenderState renderState) {
        return GreatListenerAssets.texture();
    }

    @Override
    public Identifier getAnimationResource(GreatListenerAnimatable animatable) {
        return GreatListenerAssets.resource();
    }
}
