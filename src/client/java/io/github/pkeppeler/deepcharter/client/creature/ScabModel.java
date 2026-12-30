package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.model.GeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import net.minecraft.resources.Identifier;

final class ScabModel extends GeoModel<ScabAnimatable> {
    @Override
    public Identifier getModelResource(GeoRenderState renderState) {
        return ScabAssets.resource();
    }

    @Override
    public Identifier getTextureResource(GeoRenderState renderState) {
        return ScabAssets.texture();
    }

    @Override
    public Identifier getAnimationResource(ScabAnimatable animatable) {
        return ScabAssets.resource();
    }
}
