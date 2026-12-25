package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.renderer.base.BoneSnapshots;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.util.Mth;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A motion that follows the drifter's own state and not a clock: its swell and its burst (#1212). GeckoLib plays the
 * loops; this is laid over the pose they give, read at the moment the server's count says, so everyone sees the same
 * stage, a frame drawn twice is the same, and nothing snaps between a loop and the swell. It is an animation of the
 * form's own file ({@code tools/drifter.py}) with plain numbers for keyframes.
 *
 * <p>The scale of the bone {@value #GLOW}, which has nothing to draw, is not a size but the form's light: x is the
 * strength of the glowmask, y how many times over it is drawn on top of itself, the flare, and z how solid the skin is.
 */
final class DrifterMotion {
    private static final String GLOW = "glow";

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

    private record Bone(Optional<Track> rotation, Optional<Track> position, Optional<Track> scale) {}

    private final float length;
    private final Map<String, Bone> bones = new LinkedHashMap<>();

    /** Reads {@code animation}, one motion of a form's file. */
    DrifterMotion(JsonObject animation) {
        length = animation.get("animation_length").getAsFloat();
        animation.getAsJsonObject("bones").asMap().forEach((name, channels) -> {
            JsonObject held = channels.getAsJsonObject();
            bones.put(name, new Bone(track(held, "rotation"), track(held, "position"), track(held, "scale")));
        });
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

    /** The form's light at {@code time} in seconds. */
    Vector3fc light(float time) {
        return Objects.requireNonNull(bones.get(GLOW), "every motion says what the light does")
                .scale()
                .orElseThrow()
                .at(time);
    }

    /** Lays the pose at {@code time} in seconds over what {@code snapshots} holds. */
    void lay(float time, BoneSnapshots snapshots) {
        bones.forEach((name, bone) -> {
            if (!name.equals(GLOW)) {
                snapshots.ifPresent(name, snapshot -> lay(time, bone, snapshot));
            }
        });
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
