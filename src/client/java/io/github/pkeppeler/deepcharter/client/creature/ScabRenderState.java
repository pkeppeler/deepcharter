package io.github.pkeppeler.deepcharter.client.creature;

import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.joml.Quaternionf;

/** Per-frame copy of what the Scab's renderer needs. */
public class ScabRenderState extends EntityRenderState {
    /** Whether it is on its way, not at the lava's edge or in the hole. */
    public boolean walks;
    /** How its model is turned: its front, -z, the way it goes and its feet, -y, to what it holds on to. */
    public final Quaternionf turn = new Quaternionf();
}
