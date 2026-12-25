package io.github.pkeppeler.deepcharter.client.creature;

import io.github.pkeppeler.deepcharter.creature.Limpet;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.joml.Vector3f;

/** Per-frame copy of what the limpet's renderer needs. */
public class LimpetRenderState extends EntityRenderState {
    public Limpet.Phase phase = Limpet.Phase.SHUT;
    /** Its shell is lifted, and its rim shows. */
    public boolean open;
    /** The way its crown points: out of the plate or the rock it sits on, or back along its way as it swims. */
    public final Vector3f out = new Vector3f(0, 1, 0);
    /** Its turn about that way, in radians, its own so that no two sit alike. */
    public float turn;
}
