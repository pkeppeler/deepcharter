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
 * The ids of the Scab's look (#931), a skin a resource pack replaces file by file ({@code docs/design/skins.md}): the
 * model and the animations under {@code geckolib/}, the texture and the glowmask of its cold flesh and of the lava it
 * carries under {@code textures/}. {@code tools/scab.py} writes the files.
 */
public final class ScabAssets {
    /** The id GeckoLib knows the model ({@code geckolib/models/<RESOURCE>.geo.json}) and the animations by. */
    public static final String RESOURCE = "creature/scab";
    /** {@code textures/<TEXTURE>.png}. */
    public static final String TEXTURE = "entity/scab";
    /**
     * {@code textures/<GLOWMASK>.png}: clear except on its cold flesh and the lava it carries, drawn at full
     * bright.
     */
    public static final String GLOWMASK = "entity/scab_glowmask";

    /** Looping over the rock on its ribs. */
    public static final String WALK = "animation.scab.walk";
    /** Flat in the hole it closes, or on the lava's edge before it sets out. */
    public static final String LAY = "animation.scab.lay";
    /** Matches CULL_REACH_PX in {@code tools/scab.py}, which fails a model that leaves the box. */
    public static final double CULL_REACH_BLOCKS = 2.5;

    private ScabAssets() {}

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
                throw new IllegalStateException("The Scab has no file " + file);
            }
        }
        Resource animations = resources
                .getResource(animationFile())
                .orElseThrow(() -> new IllegalStateException("The Scab has no file " + animationFile()));
        JsonObject held;
        try (Reader reader = animations.openAsReader()) {
            held = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + animationFile(), e);
        } catch (JsonParseException | IllegalStateException | ClassCastException e) {
            throw new IllegalStateException(animationFile() + " is not an animation file: " + e.getMessage(), e);
        }
        for (String name : new String[] {WALK, LAY}) {
            if (held == null || !held.has(name)) {
                throw new IllegalStateException("The Scab has no animation " + name + " in " + animationFile());
            }
        }
    }
}
