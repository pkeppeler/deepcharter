package io.github.pkeppeler.deepcharter.client.creature.machine;

import com.geckolib.animation.RawAnimation;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Per-frame copy of what a machine's renderer needs. */
public class MachineRenderState extends EntityRenderState {
    /** What it does; null only before the first frame. */
    public @Nullable RawAnimation pose;
    /** It holds or refuses somebody: its lamps are red. */
    public boolean alert;
    /** The way its back points, and the way its front does, where it does not stand upright. */
    public @Nullable Vec3 up;

    public @Nullable Vec3 front;
    /** How far it has let its mouth down over a windscreen, 0 to 1, and where to: pixels down and ahead. */
    public float hang;

    public float hangDown;
    public float hangAhead;
    /** Pixels by which its legs are drawn out, to a hull that is under its feet. */
    public float legs;
    /** Degrees it reels to the side under a blow. */
    public float reel;
    /** Its one arm is on its left, not where the model has it. */
    public boolean leftArm;
}
