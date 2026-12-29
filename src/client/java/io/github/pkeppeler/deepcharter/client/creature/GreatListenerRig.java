package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.renderer.base.BoneSnapshots;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerBody;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerTuning;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Puts the bones of the Great Listener's model (#929) where its fight has them: its feet stand elsewhere in every lair,
 * and it strikes anywhere, so no animation file can hold a pose of its legs. The names and lengths are those of {@code
 * tools/great_listener_body.py}, whose test compares them.
 */
final class GreatListenerRig {
    private static final float PIXELS = 16;
    private static final int STEMS = 12;
    /** Blocks along a piece of the stem. */
    private static final double STEM = 4;
    /** Blocks along one of the three pieces of a shin, which slide into each other. */
    private static final double SECTION = 10.5;

    private static final int CLAWS = 6;
    /** Blocks along a claw. */
    private static final float CLAW = 6.375f;
    /** How far its claws are turned from straight up, in radians, folded along the shin and limp. */
    private static final float CLAWS_FOLDED = 24 * Mth.DEG_TO_RAD;

    private static final float CLAWS_LIMP = 165 * Mth.DEG_TO_RAD;
    /** Pixels that a lid slides off the node. */
    private static final float LID = 20;
    /** How wide its cluster is while it sleeps, of what it is awake. */
    private static final float CLOSED = 0.55f;
    /** Ticks for which a node with a charge on it is hot, and then not: shorter towards the end. */
    private static final int BLINK_TICKS = 6;

    private static final int LAST_TICKS = 24;
    private static final float SHIVER = 8 * Mth.DEG_TO_RAD;

    private GreatListenerRig() {}

    static void apply(GreatListenerRenderState state, BoneSnapshots bones) {
        float hub = (float) (GreatListenerPose.HUB - GreatListenerBody.UP);
        for (int i = 0; i < STEMS; i++) {
            // None of it stands out of the rock, where another cave may be.
            boolean inRock = hub + STEM * i + state.up > state.roof;
            bones.ifPresent("stem_" + i, bone -> {
                bone.setTranslateY(state.up * PIXELS);
                bone.skipRender(inRock);
            });
        }
        bones.ifPresent("crown", bone -> bone.setTranslateY(state.roof * PIXELS));
        // Under a sonar burst all of it shakes where it stands.
        float shiverX = state.held * SHIVER * Mth.sin(state.ageInTicks * 2.7f);
        float shiverZ = state.held * SHIVER * Mth.cos(state.ageInTicks * 3.1f);
        bones.ifPresent("body", bone -> {
            bone.setTranslateY(state.up * PIXELS);
            bone.setRotation(shiverX, 0, shiverZ);
        });
        for (int ring = 0; ring < 4; ring++) {
            // One ring after another it breathes, as if it listened with them.
            float breath = state.warns
                    ? 0.2f * state.open * warning(state)
                    : 0.03f * state.open * Mth.sin(state.ageInTicks * 0.06f - ring * 0.9f);
            spread(bones, "ring_" + ring, Mth.lerp(state.open, CLOSED, 1) + breath);
        }
        spread(bones, "crest", Mth.lerp(state.open, CLOSED, 1));
        for (int i = 0; i < state.legs.size(); i++) {
            GreatListenerRenderState.Leg leg = state.legs.get(i);
            leg(leg, "_" + i, new Vec3(0, hub + state.up, 0), bones);
            bones.ifPresent("foot_" + i, bone -> bone.setRotation(shiverZ, leg.facing(), shiverX));
        }
    }

    /** The beat of its warning, once a second: up fast, and down slowly. */
    static float warning(GreatListenerRenderState state) {
        float beat = Mth.frac(state.ageInTicks / 20f);
        return beat < 0.15f ? beat / 0.15f : 1 - (beat - 0.15f) / 0.85f;
    }

    private static void spread(BoneSnapshots bones, String name, float wide) {
        bones.ifPresent(name, bone -> bone.setScale(wide, 1, wide));
    }

    private static void leg(GreatListenerRenderState.Leg leg, String of, Vec3 hub, BoneSnapshots bones) {
        Vec3 knee = leg.knee();
        Vec3 shin = leg.ankle().subtract(knee);
        double length = shin.length();
        // Beyond what its three pieces reach they are drawn out, which only a strike across the whole lair needs.
        double piece = length < SECTION ? length : Math.max(SECTION, length / 3);
        Vec3 way = shin.scale(1 / Math.max(length, 0.01));
        aim(bones, "thigh" + of, hub, knee.subtract(hub), 1);
        aim(bones, "upper" + of, knee, way, piece / SECTION);
        aim(bones, "middle" + of, knee.add(way.scale((length - piece) / 2)), way, piece / SECTION);
        aim(bones, "lower" + of, knee.add(way.scale(length - piece)), way, piece / SECTION);
        bones.ifPresent("foot" + of, bone -> move(bone, leg.ankle()));
        boolean burns = leg.node() == GreatListenerPose.Node.BURNS;
        int blink = leg.blows() < LAST_TICKS ? BLINK_TICKS / 2 : BLINK_TICKS;
        boolean hot = burns && Mth.floor(leg.blows() / blink) % 2 == 0;
        // Behind its lids there is no light, and none goes on before they open.
        boolean lit = !hot && leg.lid() > 0 && (burns || leg.node() == GreatListenerPose.Node.LIT);
        show(bones, "ember" + of, hot);
        show(bones, "light" + of, lit);
        show(bones, "dark" + of, !hot && !lit);
        show(bones, "charge" + of, burns);
        bones.ifPresent("lid_up" + of, bone -> bone.setTranslateY(leg.lid() * LID));
        bones.ifPresent("lid_low" + of, bone -> bone.setTranslateY(-leg.lid() * LID));
        // Spread, they stand on the ground on the edge of the strike, however high the foot still hangs.
        float out = (float) GreatListenerTuning.DEFAULT.strike().radius();
        float down = (float) GreatListenerPose.ANKLE + leg.hangs();
        float claws =
                Mth.lerp(leg.claws(), Mth.lerp(leg.limp(), CLAWS_FOLDED, CLAWS_LIMP), (float) Mth.atan2(out, -down));
        float size = Mth.lerp(leg.claws(), 1, (float) Math.hypot(out, down) / CLAW);
        for (int i = 0; i < CLAWS; i++) {
            bones.ifPresent("claw" + of + "_" + i, bone -> {
                bone.setRotX(claws);
                bone.setScaleY(size);
            });
        }
    }

    private static void show(BoneSnapshots bones, String name, boolean shown) {
        bones.ifPresent(name, bone -> bone.skipRender(!shown));
    }

    /** Moves the bone to {@code from} and turns its length, which points up in the file, towards {@code way}. */
    private static void aim(BoneSnapshots bones, String name, Vec3 from, Vec3 way, double size) {
        Vec3 to = way.normalize();
        bones.ifPresent(name, bone -> {
            move(bone, from);
            bone.setRotation((float) Math.asin(Mth.clamp(to.z, -1, 1)), 0, (float) Math.atan2(-to.x, to.y));
            bone.setScaleY((float) size);
        });
    }

    private static void move(BoneSnapshot bone, Vec3 to) {
        // GeckoLib takes a file's x, which runs the other way.
        bone.setTranslation((float) -to.x * PIXELS, (float) to.y * PIXELS, (float) to.z * PIXELS);
    }
}
