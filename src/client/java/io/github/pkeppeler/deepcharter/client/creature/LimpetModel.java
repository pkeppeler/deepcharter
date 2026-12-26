package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.model.GeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import net.minecraft.resources.Identifier;

final class LimpetModel extends GeoModel<LimpetAnimatable> {
    @Override
    public Identifier getModelResource(GeoRenderState renderState) {
        return LimpetAssets.resource();
    }

    @Override
    public Identifier getTextureResource(GeoRenderState renderState) {
        return LimpetAssets.texture();
    }

    @Override
    public Identifier getAnimationResource(LimpetAnimatable animatable) {
        return LimpetAssets.resource();
    }
}
