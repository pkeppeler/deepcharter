package io.github.pkeppeler.deepcharter.client.creature;

import net.minecraft.client.renderer.entity.state.EntityRenderState;

/** Per-frame copy of what the Scab's renderer needs. */
public class ScabRenderState extends EntityRenderState {
    /** Whether it is on its way, not at the lava's edge or in the hole. */
    public boolean walks;
    /** Its heading, in degrees. */
    public float yaw;
    /** How far its front is down, in degrees: up a wall it is -90. */
    public float pitch;
}
