package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose.Leg;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose.Node;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose.Phase;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * How the Great Listener's body (#929) gets from one {@link GreatListenerPose} to the next on a client, tick by tick,
 * so that nothing snaps: a pose that begins somewhere else than the last one ended is eased into.
 */
public final class GreatListenerMotion {
    /** Blocks further up that it hangs while it sleeps. */
    private static final double ASLEEP_UP = 3;
    /** The lowest point of its cluster, in blocks over the floor: all of that goes into the roof as it leaves. */
    private static final double LOWEST = 9;
    /** Blocks between an ankle and where it stands under which its foot is down, and its node can be reached. */
    private static final double HOME = 0.75;

    private static final double SINKS = 0.06;
    private static final float OPENS = 1 / 50f;
    private static final float LIGHTS = 1 / 25f;
    private static final float LIDS = 1 / 7f;
    private static final float HOLDS = 1 / 6f;

    /** One leg, as last worked out. */
    private static final class Limb {
        /** What is left to make up, and since when. */
        Vec3 jump = Vec3.ZERO;

        double jumped;
        Vec3 ankle = Vec3.ZERO;
        float lid;
        float lidBefore;
    }

    private GreatListenerPose last = GreatListenerPose.NONE;
    private List<Limb> limbs = List.of();
    private double up = ASLEEP_UP;
    private double upBefore = ASLEEP_UP;
    private float open;
    private float openBefore;
    private float light;
    private float lightBefore;
    private float held;
    private float heldBefore;

    /** One client tick at {@code now}. */
    // test-seam: a server test looks at what a client draws
    public void tick(GreatListenerPose pose, Vec3 middle, int roof, double now) {
        GreatListenerPose was = last;
        boolean first = limbs.isEmpty() || limbs.size() != pose.legs().size();
        if (first) {
            limbs = pose.legs().stream().map(leg -> new Limb()).toList();
        }
        for (int i = 0; i < limbs.size(); i++) {
            Limb limb = limbs.get(i);
            Leg leg = pose.legs().get(i);
            if (!first && !pose.equals(was)) {
                // What the old pose would show now, less what the new one does.
                limb.jump = ankle(limb, was, was.legs().get(i), middle, now).subtract(pose.ankle(leg, middle, now));
                limb.jumped = now;
            }
            limb.ankle = ankle(limb, pose, leg, middle, now);
            limb.lidBefore = limb.lid;
            boolean open = (leg.node() == Node.LIT || leg.node() == Node.BURNS)
                    && limb.ankle.closerThan(leg.stand().add(0, GreatListenerPose.ANKLE, 0), HOME);
            // They slide open, and clap shut: an open node takes a charge.
            limb.lid = !open ? 0 : first ? 1 : Mth.approach(limb.lid, 1, LIDS);
            limb.lidBefore = open ? limb.lidBefore : 0;
        }
        last = pose;
        boolean awake = pose.phase() == Phase.WARNS || pose.phase() == Phase.LISTENS;
        double gone = Math.max(0, roof - middle.y - LOWEST + 1);
        double wantsUp = switch (pose.phase()) {
            case SLEEPS -> ASLEEP_UP;
            case WARNS, LISTENS -> 0;
            case LEAVES -> gone;
        };
        double speed = pose.phase() == Phase.LEAVES
                ? gone / (GreatListenerTuning.DEFAULT.will().leaveTicks() - 10)
                : up > ASLEEP_UP ? 0.5 : SINKS;
        float wantsLight = awake && !pose.isHeld(now) ? 1 : 0;
        upBefore = up;
        openBefore = open;
        lightBefore = light;
        heldBefore = held;
        held = Mth.approach(held, pose.isHeld(now) ? 1 : 0, HOLDS);
        up = first ? wantsUp : towards(up, wantsUp, speed);
        open = first ? (awake ? 1 : 0) : Mth.approach(open, awake ? 1 : 0, OPENS);
        light = first ? wantsLight : Mth.approach(light, wantsLight, LIGHTS);
        if (first) {
            upBefore = up;
            openBefore = open;
            lightBefore = light;
            limbs.forEach(limb -> limb.lidBefore = limb.lid);
        }
    }

    private static double towards(double from, double to, double by) {
        return from < to ? Math.min(to, from + by) : Math.max(to, from - by);
    }

    private static Vec3 ankle(Limb limb, GreatListenerPose pose, Leg leg, Vec3 middle, double now) {
        double left = 1 - GreatListenerPose.smooth((now - limb.jumped) / GreatListenerPose.EASE_TICKS);
        return pose.ankle(leg, middle, now).add(limb.jump.scale(left));
    }

    /** The pose it is in: the one that came since the last tick is not yet eased into. */
    public GreatListenerPose pose() {
        return last;
    }

    /** Where the ankle of leg {@code i} is drawn. */
    public Vec3 ankle(int i, Vec3 middle, double now) {
        return ankle(limbs.get(i), last, last.legs().get(i), middle, now);
    }

    /** How far the lids of leg {@code i}'s node are open, from 0 to 1. */
    public float lid(int i, float partialTick) {
        return Mth.lerp(partialTick, limbs.get(i).lidBefore, limbs.get(i).lid);
    }

    /** Blocks further up that its cluster hangs than when it is awake. */
    public double up(float partialTick) {
        return Mth.lerp(partialTick, upBefore, up);
    }

    /** How far its cluster is spread, from 0 to 1. */
    public float open(float partialTick) {
        return Mth.lerp(partialTick, openBefore, open);
    }

    /** How far a sonar burst has hold of it, from 0 to 1. */
    public float held(float partialTick) {
        return Mth.lerp(partialTick, heldBefore, held);
    }

    /** How bright its nerve is, from 0 to 1. */
    public float light(float partialTick) {
        return Mth.lerp(partialTick, lightBefore, light);
    }
}
