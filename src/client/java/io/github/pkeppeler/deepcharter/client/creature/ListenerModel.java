package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.model.GeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import net.minecraft.resources.Identifier;

final class ListenerModel extends GeoModel<ListenerAnimatable> {
    @Override
    public Identifier getModelResource(GeoRenderState renderState) {
        return ListenerAssets.resource();
    }

    @Override
    public Identifier getTextureResource(GeoRenderState renderState) {
        return ListenerAssets.texture();
    }

    @Override
    public Identifier getAnimationResource(ListenerAnimatable animatable) {
        return ListenerAssets.resource();
    }
}
