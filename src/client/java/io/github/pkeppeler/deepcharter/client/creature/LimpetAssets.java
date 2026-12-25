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
 * The ids of the limpet's look (#921), a skin a resource pack replaces file by file ({@code docs/design/skins.md}):
 * the model and the animations under {@code geckolib/}, the texture and the glowmask of its pale rim under {@code
 * textures/}. {@code tools/limpet.py} writes the files, and holds the other looks they could have.
 */
public final class LimpetAssets {
    /** The id GeckoLib knows the model ({@code geckolib/models/<RESOURCE>.geo.json}) and the animations by. */
    public static final String RESOURCE = "creature/limpet";
    /** {@code textures/<TEXTURE>.png}. */
    public static final String TEXTURE = "entity/limpet";
    /** {@code textures/<GLOWMASK>.png}: clear except on the rim of its flesh, drawn at full bright. */
    public static final String GLOWMASK = "entity/limpet_glowmask";

    /** Shut, on the rock or sinking. */
    public static final String SHUT = "animation.limpet.shut";
    /** Grinding loose from the rock. */
    public static final String STIR = "animation.limpet.stir";
    /** Open, coming. */
    public static final String SWIM = "animation.limpet.swim";
    /** Sealed on a hull or a suit, turning against the seal. */
    public static final String SEAL = "animation.limpet.seal";
    /** Matches CULL_REACH_PX in {@code tools/limpet.py}, which fails a model that leaves the box. */
    public static final double CULL_REACH_BLOCKS = 1.0;

    private LimpetAssets() {}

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
                throw new IllegalStateException("The limpet has no file " + file);
            }
        }
        Resource animations = resources
                .getResource(animationFile())
                .orElseThrow(() -> new IllegalStateException("The limpet has no file " + animationFile()));
        JsonObject held;
        try (Reader reader = animations.openAsReader()) {
            held = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + animationFile(), e);
        } catch (JsonParseException | IllegalStateException | ClassCastException e) {
            throw new IllegalStateException(animationFile() + " is not an animation file: " + e.getMessage(), e);
        }
        for (String name : new String[] {SHUT, STIR, SWIM, SEAL}) {
            if (held == null || !held.has(name)) {
                throw new IllegalStateException("The limpet has no animation " + name + " in " + animationFile());
            }
        }
    }
}
