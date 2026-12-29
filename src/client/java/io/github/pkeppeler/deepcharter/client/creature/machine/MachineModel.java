package io.github.pkeppeler.deepcharter.client.creature.machine;

import com.geckolib.model.GeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import net.minecraft.resources.Identifier;

final class MachineModel extends GeoModel<MachineAnimatable> {
    private final MachineAssets assets;

    MachineModel(MachineAssets assets) {
        this.assets = assets;
    }

    @Override
    public Identifier getModelResource(GeoRenderState renderState) {
        return assets.resource();
    }

    @Override
    public Identifier getTextureResource(GeoRenderState renderState) {
        return assets.texture();
    }

    @Override
    public Identifier getAnimationResource(MachineAnimatable animatable) {
        return assets.resource();
    }
}
