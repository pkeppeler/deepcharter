package io.github.pkeppeler.deepcharter.client.creature;

import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import net.minecraft.client.renderer.entity.state.EntityRenderState;

/** Per-frame copy of what the Listener's renderer needs. */
public class ListenerRenderState extends EntityRenderState {
    public Listener.Phase phase = Listener.Phase.STAND;
}
