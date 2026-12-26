package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.renderer.base.BoneSnapshots;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.util.Mth;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

/**
 * A motion that follows the drifter's own state and not a clock: its swell and its burst (#1212). GeckoLib plays the
 * loops; this is laid over the pose they give, read at the moment the server's count says, so everyone sees the same
 * stage, a frame drawn twice is the same, and nothing snaps between a loop and the swell. It is an animation of the
 * form's own file ({@code tools/drifter.py}) with plain numbers for keyframes.
 *
 * <p>The scale of the bone {@value #GLOW}, which has nothing to draw, is not a size but the form's light: x is the
 * strength of the glowmask, y how many times over it is drawn on top of itself, the flare, and z how solid the skin is.
 *
 * <p>The scale of the bone {@value #LOOPS}, which has nothing to draw either, is how much of the loops is left under
 * the motion, for the bones it moves: none while the spore sac holds its breath (#1205).
 */
final class DrifterMotion {
    private static final String GLOW = "glow";
    private static final String LOOPS = "loops";
    /** The bone of what a form is once it is torn: it is drawn, and what hangs from it, only while the form bursts. */
    static final String TORN = "torn";

    /** What a channel is at a moment, in seconds. */
    private record Key(float time, Vector3fc value) {}

    /** One channel over time, in order of time. */
    private record Track(List<Key> keys) {
        Vector3fc at(float time) {
            Key before = keys.getFirst();
            for (Key key : keys) {
                if (key.time >= time) {
                    float gap = key.time - before.time;
                    return gap <= 0f
                            ? key.value
                            : before.value.lerp(key.value, Math.max(0f, time - before.time) / gap, new Vector3f());
                }
                before = key;
            }
            return before.value;
        }
    }

    /** A moment at which the client lets out a puff of spores, in seconds, and the bone it leaves by. */
    record Puff(float time, String bone) {}

    private record Bone(Optional<Track> rotation, Optional<Track> position, Optional<Track> scale) {}

    private final float length;
    private final Map<String, Bone> bones = new LinkedHashMap<>();
    private final List<Puff> puffs;

    /** Reads {@code animation}, one motion of a form's file; {@code name} says which, for what is wrong with it. */
    DrifterMotion(String name, JsonObject animation) {
        length = animation.get("animation_length").getAsFloat();
        animation.getAsJsonObject("bones").asMap().forEach((bone, channels) -> {
            JsonObject held = channels.getAsJsonObject();
            bones.put(bone, new Bone(track(held, "rotation"), track(held, "position"), track(held, "scale")));
        });
        puffs = puffs(name, animation.getAsJsonObject("particle_effects"));
    }

    /** The puffs among {@code effects}; an effect of another kind is not ours to play. */
    private static List<Puff> puffs(String name, @Nullable JsonObject effects) {
        if (effects == null) {
            return List.of();
        }
        List<Puff> held = new ArrayList<>();
        effects.asMap().forEach((moment, value) -> {
            if (!value.isJsonObject()) {
                throw new IllegalStateException(
                        "The particle effect at " + moment + " of " + name + " is not one effect: " + value);
            }
            JsonObject effect = value.getAsJsonObject();
            if (effect.has("effect") && effect.get("effect").getAsString().equals("puff")) {
                if (!effect.has("locator")) {
                    throw new IllegalStateException(
                            "The puff at " + moment + " of " + name + " has no locator: the bone it leaves by");
                }
                held.add(
                        new Puff(Float.parseFloat(moment), effect.get("locator").getAsString()));
            }
        });
        return List.copyOf(held);
    }

    private static Optional<Track> track(JsonObject channels, String name) {
        if (!channels.has(name)) {
            return Optional.empty();
        }
        return Optional.of(new Track(channels.getAsJsonObject(name).entrySet().stream()
                .map(frame -> new Key(
                        Float.parseFloat(frame.getKey()),
                        vector(frame.getValue().getAsJsonArray())))
                .sorted(Comparator.comparingDouble(Key::time))
                .toList()));
    }

    private static Vector3fc vector(JsonArray triple) {
        return new Vector3f(
                triple.get(0).getAsFloat(),
                triple.get(1).getAsFloat(),
                triple.get(2).getAsFloat());
    }

    /** Its length in seconds. */
    float length() {
        return length;
    }

    /** The puffs of the motion after {@code from} and up to {@code to}, in seconds. */
    List<Puff> puffs(float from, float to) {
        return puffs.stream()
                .filter(puff -> puff.time > from && puff.time <= to)
                .toList();
    }

    /** The form's light at {@code time} in seconds. */
    Vector3fc light(float time) {
        return Objects.requireNonNull(bones.get(GLOW), "every motion says what the light does")
                .scale()
                .orElseThrow()
                .at(time);
    }

    /** Lays the pose at {@code time} in seconds over what {@code snapshots} holds. */
    void lay(float time, BoneSnapshots snapshots) {
        float left = loopsLeft(time);
        bones.forEach((name, bone) -> {
            if (!name.equals(GLOW) && !name.equals(LOOPS)) {
                snapshots.ifPresent(name, snapshot -> {
                    still(left, snapshot);
                    lay(time, bone, snapshot);
                });
            }
        });
    }

    /** How much of the loops is left under it at {@code time} in seconds, from 0 to 1. */
    private float loopsLeft(float time) {
        Bone loops = bones.get(LOOPS);
        return loops == null ? 1f : loops.scale().orElseThrow().at(time).x();
    }

    /** Takes {@code pose} back towards rest, to {@code left} of what it is. */
    private static void still(float left, BoneSnapshot pose) {
        if (left < 1f) {
            pose.setRotation(pose.getRotX() * left, pose.getRotY() * left, pose.getRotZ() * left);
            pose.setTranslation(pose.getTranslateX() * left, pose.getTranslateY() * left, pose.getTranslateZ() * left);
            pose.setScale(
                    Mth.lerp(left, 1f, pose.getScaleX()),
                    Mth.lerp(left, 1f, pose.getScaleY()),
                    Mth.lerp(left, 1f, pose.getScaleZ()));
        }
    }

    private static void lay(float time, Bone bone, BoneSnapshot pose) {
        // GeckoLib's x and y rotations are the file's, negated, and in radians.
        bone.rotation()
                .map(track -> track.at(time))
                .ifPresent(turn -> pose.setRotation(
                        pose.getRotX() - turn.x() * Mth.DEG_TO_RAD,
                        pose.getRotY() - turn.y() * Mth.DEG_TO_RAD,
                        pose.getRotZ() + turn.z() * Mth.DEG_TO_RAD));
        bone.position()
                .map(track -> track.at(time))
                .ifPresent(move -> pose.setTranslation(
                        pose.getTranslateX() + move.x(),
                        pose.getTranslateY() + move.y(),
                        pose.getTranslateZ() + move.z()));
        bone.scale()
                .map(track -> track.at(time))
                .ifPresent(size -> pose.setScale(
                        pose.getScaleX() * size.x(), pose.getScaleY() * size.y(), pose.getScaleZ() * size.z()));
    }
}
