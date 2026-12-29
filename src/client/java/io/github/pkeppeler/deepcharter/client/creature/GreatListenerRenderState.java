package io.github.pkeppeler.deepcharter.client.creature;

import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose;
import java.util.List;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.phys.Vec3;

/** Per-frame copy of what the Great Listener's renderer needs. Places are in blocks from the body. */
public class GreatListenerRenderState extends EntityRenderState {
    /**
     * One leg.
     *
     * @param knee   where its knee is
     * @param ankle  where its ankle is
     * @param facing the way its foot is turned, in radians
     * @param claws  how far its claws are spread, from 0 to 1
     * @param hangs  how far over the ground its foot hangs before a strike
     * @param limp   how far a charge has broken it, from 0 to 1
     * @param lid    how far the lids of its node are open, from 0 to 1
     * @param node   what its node shows
     * @param blows  ticks until the charge on its node goes off
     */
    public record Leg(
            Vec3 knee,
            Vec3 ankle,
            float facing,
            float claws,
            float hangs,
            float limp,
            float lid,
            GreatListenerPose.Node node,
            float blows) {}

    /** The rock it hangs from. */
    public float roof;
    /** How much further up its cluster is than when it is awake. */
    public float up;
    /** How far the cluster is spread, from 0 to 1. */
    public float open;
    /** How bright its nerve is, from 0 to 1. */
    public float light;
    /** How far a sonar burst has hold of it, from 0 to 1. */
    public float held;
    /** Whether it has woken and only warns. */
    public boolean warns;

    public List<Leg> legs = List.of();
}
