package io.github.pkeppeler.deepcharter.client.creature;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The ids of the Listener's look (#928), a skin a resource pack replaces file by file ({@code docs/design/skins.md}):
 * the model and the animations under {@code geckolib/}, the texture and the glowmask of its nerve under {@code
 * textures/}. {@code tools/listener.py} writes the files.
 */
public final class ListenerAssets {
    /** The id GeckoLib knows the model ({@code geckolib/models/<RESOURCE>.geo.json}) and the animations by. */
    public static final String RESOURCE = "creature/listener";
    /** {@code textures/<TEXTURE>.png}. */
    public static final String TEXTURE = "entity/listener";
    /** {@code textures/<GLOWMASK>.png}: clear except on the threads of its nerve, drawn at full bright. */
    public static final String GLOWMASK = "entity/listener_glowmask";

    /** One more cluster of crystal. */
    public static final String STAND = "animation.listener.stand";
    /** Lifting itself off the ground. */
    public static final String WAKE = "animation.listener.wake";
    /** On its way, or on its way home. */
    public static final String WALK = "animation.listener.walk";
    /** Its arms going up, and coming down a second later. */
    public static final String CUT = "animation.listener.cut";
    /** Still, in mid-step. */
    public static final String FREEZE = "animation.listener.freeze";
    /** Shaking under a sonar burst. */
    public static final String STUNNED = "animation.listener.stunned";
    /** Falling to dust. */
    public static final String DUST = "animation.listener.dust";
    /** Matches CULL_REACH_PX in {@code tools/listener.py}, which fails a model that leaves the box. */
    public static final double CULL_REACH_BLOCKS = 3.0;

    private ListenerAssets() {}

    public static Identifier resource() {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, RESOURCE);
    }

    public static Identifier modelFile() {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "geckolib/models/" + RESOURCE + ".geo.json");
    }

    public static Identifier animationFile() {
        return Identifier.fromNamespaceAndPath(
                DeepCharter.MOD_ID, "geckolib/animations/" + RESOURCE + ".animation.json");
    }

    public static Identifier texture() {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "textures/" + TEXTURE + ".png");
    }

    public static Identifier glowmask() {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "textures/" + GLOWMASK + ".png");
    }

    /**
     * Throws, naming the file, when a file or animation is missing: that would otherwise draw a missing-model cube or
     * a frozen bind pose.
     */
    public static void check(ResourceManager resources) {
        for (Identifier file : new Identifier[] {modelFile(), texture(), glowmask()}) {
            if (resources.getResource(file).isEmpty()) {
                throw new IllegalStateException("The Listener has no file " + file);
            }
        }
        Resource animations = resources
                .getResource(animationFile())
                .orElseThrow(() -> new IllegalStateException("The Listener has no file " + animationFile()));
        JsonObject held;
        try (Reader reader = animations.openAsReader()) {
            held = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + animationFile(), e);
        } catch (JsonParseException | IllegalStateException | ClassCastException e) {
            throw new IllegalStateException(animationFile() + " is not an animation file: " + e.getMessage(), e);
        }
        for (String name : new String[] {STAND, WAKE, WALK, CUT, FREEZE, STUNNED, DUST}) {
            if (held == null || !held.has(name)) {
                throw new IllegalStateException("The Listener has no animation " + name + " in " + animationFile());
            }
        }
    }
}
