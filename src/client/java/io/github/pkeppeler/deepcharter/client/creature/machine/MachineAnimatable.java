package io.github.pkeppeler.deepcharter.client.creature.machine;

import com.geckolib.animatable.GeoReplacedEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.object.PlayState;
import com.geckolib.util.GeckoLibUtil;

/** One stand-in for every machine of a kind, so that the machine stays free of GeckoLib and a server never loads it. */
public final class MachineAnimatable implements GeoReplacedEntity {
    /** Ticks from one pose into the next. */
    private static final int BLEND_TICKS = 6;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<MachineAnimatable>(
                "machine",
                BLEND_TICKS,
                test -> test.renderState() instanceof MachineRenderState machine && machine.pose != null
                        ? test.setAndContinue(machine.pose)
                        : PlayState.STOP));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
