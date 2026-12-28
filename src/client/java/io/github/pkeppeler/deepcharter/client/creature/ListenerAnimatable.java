package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.animatable.GeoReplacedEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.RawAnimation;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.util.GeckoLibUtil;

/** One shared stand-in for every Listener, so the Listener stays free of GeckoLib and a server never loads it. */
public final class ListenerAnimatable implements GeoReplacedEntity {
    private static final RawAnimation STAND = RawAnimation.begin().thenLoop(ListenerAssets.STAND);
    private static final RawAnimation WAKE = RawAnimation.begin().thenPlayAndHold(ListenerAssets.WAKE);
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop(ListenerAssets.WALK);
    private static final RawAnimation CUT = RawAnimation.begin().thenLoop(ListenerAssets.CUT);
    private static final RawAnimation FREEZE = RawAnimation.begin().thenLoop(ListenerAssets.FREEZE);
    private static final RawAnimation STUNNED = RawAnimation.begin().thenLoop(ListenerAssets.STUNNED);
    private static final RawAnimation DUST = RawAnimation.begin().thenPlayAndHold(ListenerAssets.DUST);
    private static final int BLEND_TICKS = 4;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<ListenerAnimatable>(
                "listener", BLEND_TICKS, test -> test.setAndContinue(pose(test.renderState()))));
    }

    private static RawAnimation pose(GeoRenderState state) {
        return state instanceof ListenerRenderState listener
                ? switch (listener.phase) {
                    case STAND -> STAND;
                    case WAKE -> WAKE;
                    case WALK, HOME -> WALK;
                    case CUT -> CUT;
                    case FREEZE -> FREEZE;
                    case STUNNED -> STUNNED;
                    case DUST -> DUST;
                }
                : STAND;
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
