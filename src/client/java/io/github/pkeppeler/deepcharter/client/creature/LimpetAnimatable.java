package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.animatable.GeoReplacedEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.RawAnimation;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.util.GeckoLibUtil;

/** One shared stand-in for every limpet, so the limpet stays free of GeckoLib and a server never loads it. */
public final class LimpetAnimatable implements GeoReplacedEntity {
    private static final RawAnimation SHUT = RawAnimation.begin().thenLoop(LimpetAssets.SHUT);
    private static final RawAnimation STIR = RawAnimation.begin().thenLoop(LimpetAssets.STIR);
    private static final RawAnimation SWIM = RawAnimation.begin().thenLoop(LimpetAssets.SWIM);
    private static final RawAnimation SEAL = RawAnimation.begin().thenLoop(LimpetAssets.SEAL);
    private static final int BLEND_TICKS = 5;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<LimpetAnimatable>(
                "limpet", BLEND_TICKS, test -> test.setAndContinue(pose(test.renderState()))));
    }

    private static RawAnimation pose(GeoRenderState state) {
        return state instanceof LimpetRenderState limpet
                ? switch (limpet.phase) {
                    case ROCK -> STIR;
                    case SWIM -> SWIM;
                    case HULL, SUIT -> SEAL;
                    case SHUT -> SHUT;
                }
                : SHUT;
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
