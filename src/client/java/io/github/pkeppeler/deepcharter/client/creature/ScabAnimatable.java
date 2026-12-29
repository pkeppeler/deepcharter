package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.animatable.GeoReplacedEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.RawAnimation;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.util.GeckoLibUtil;

/** One shared stand-in for every Scab, so the Scab stays free of GeckoLib and a server never loads it. */
public final class ScabAnimatable implements GeoReplacedEntity {
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop(ScabAssets.WALK);
    private static final RawAnimation LAY = RawAnimation.begin().thenLoop(ScabAssets.LAY);
    private static final int BLEND_TICKS = 5;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<ScabAnimatable>(
                "scab", BLEND_TICKS, test -> test.setAndContinue(pose(test.renderState()))));
    }

    private static RawAnimation pose(GeoRenderState state) {
        return state instanceof ScabRenderState scab && scab.walks ? WALK : LAY;
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
