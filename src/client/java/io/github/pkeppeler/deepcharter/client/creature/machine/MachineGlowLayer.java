package io.github.pkeppeler.deepcharter.client.creature.machine;

import com.geckolib.renderer.base.GeoRenderer;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;

/** Draws a machine's lamps at full bright: amber, and red while it holds or refuses somebody. */
final class MachineGlowLayer<E extends Entity> extends AutoGlowingGeoLayer<MachineAnimatable, E, MachineRenderState> {
    private final MachineAssets assets;

    MachineGlowLayer(GeoRenderer<MachineAnimatable, E, MachineRenderState> renderer, MachineAssets assets) {
        super(renderer);
        this.assets = assets;
    }

    @Override
    protected Identifier getTextureResource(MachineRenderState renderState) {
        return renderState.alert ? assets.alertGlowmask() : assets.glowmask();
    }
}
