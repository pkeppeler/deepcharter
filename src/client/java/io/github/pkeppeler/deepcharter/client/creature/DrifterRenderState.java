package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.renderer.base.GeoRenderState;
import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import net.minecraft.client.renderer.entity.state.EntityRenderState;

/** Per-frame copy of what the renderer needs. */
public class DrifterRenderState extends EntityRenderState {
    /** The drifter is drawn to a noise: its pulse quickens. */
    public boolean drawn;
    /** The form it is drawn as: its model, texture, glowmask and animations. */
    public DrifterVariant variant = DrifterVariant.JELLYFISH;

    /** How far it has swelled before its burst, from 0 to 1. */
    public float swell;
    /** How steady the light of its swell is: 0 while it hears a noise and flickers, 1 once it is held. */
    public float steady;
    /** Ticks since it burst; 0 for one that has not. */
    public float burst;
    /** How strongly its glowmask is drawn, from 0 to 1, and how many times over again on top, as its flare. */
    public float light = 1f;

    public float flare;
    /** How solid its skin is, from 0 to 1. */
    public float solid = 1f;

    /** The form of the drifter a GeckoLib state was made for; GeckoLib hands its callbacks the base type. */
    static DrifterVariant variantOf(GeoRenderState state) {
        return state instanceof DrifterRenderState drifter ? drifter.variant : DrifterVariant.JELLYFISH;
    }
}
