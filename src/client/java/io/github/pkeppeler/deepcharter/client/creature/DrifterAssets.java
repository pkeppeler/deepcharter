package io.github.pkeppeler.deepcharter.client.creature;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The ids of each form's files, written by {@code tools/drifter.py}; a resource pack replaces them ({@code
 * docs/design/skins.md}).
 */
public final class DrifterAssets {
    /** What the client strews at the edge of the gas. */
    public static final SimpleParticleType GAS_EDGE = CreatureRegistry.SPORE_MOTE;

    private DrifterAssets() {}

    /** The id GeckoLib knows a form's model and animations by. */
    public static Identifier resource(DrifterVariant variant) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "creature/" + stem(variant));
    }

    /** {@code drifter_<id>}: what every file and animation of a form is named by. */
    private static String stem(DrifterVariant variant) {
        return "drifter_" + variant.id();
    }

    public static Identifier modelFile(DrifterVariant variant) {
        return Identifier.fromNamespaceAndPath(
                DeepCharter.MOD_ID, "geckolib/models/" + resource(variant).getPath() + ".geo.json");
    }

    public static Identifier animationFile(DrifterVariant variant) {
        return Identifier.fromNamespaceAndPath(
                DeepCharter.MOD_ID, "geckolib/animations/" + resource(variant).getPath() + ".animation.json");
    }

    /** The skin. */
    public static Identifier texture(DrifterVariant variant) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "textures/entity/" + stem(variant) + ".png");
    }

    /** Clear except the form's light, drawn at full bright. */
    public static Identifier glowmask(DrifterVariant variant) {
        return Identifier.fromNamespaceAndPath(
                DeepCharter.MOD_ID, "textures/entity/" + stem(variant) + "_glowmask.png");
    }

    /** Drifting. */
    public static String idle(DrifterVariant variant) {
        return "animation." + stem(variant) + ".idle";
    }

    /** Drawn to a noise: the motion quickens. */
    public static String drawn(DrifterVariant variant) {
        return "animation." + stem(variant) + ".drawn";
    }

    /** Before the burst, from rest to its fullest. */
    public static String swell(DrifterVariant variant) {
        return "animation." + stem(variant) + ".swell";
    }

    /** The torn body, from the pop to nothing. */
    public static String burst(DrifterVariant variant) {
        return "animation." + stem(variant) + ".burst";
    }

    /** The flicker of a swelling form's flare. */
    public static String flicker(DrifterVariant variant) {
        return "animation." + stem(variant) + ".flicker";
    }

    /** The motions of a form that follow its state, not a clock. */
    record Motions(DrifterMotion swell, DrifterMotion burst, DrifterMotion flicker) {}

    /**
     * The motions of each form. Throws, naming it, when a file or an animation is missing: that would draw a magenta
     * cube, a frozen bind pose or a drifter with no tell.
     */
    static Map<DrifterVariant, Motions> read(ResourceManager resources) {
        Map<DrifterVariant, Motions> motions = new EnumMap<>(DrifterVariant.class);
        for (DrifterVariant variant : DrifterVariant.values()) {
            motions.put(variant, read(resources, variant));
        }
        return motions;
    }

    private static Motions read(ResourceManager resources, DrifterVariant variant) {
        Identifier animationFile = animationFile(variant);
        for (Identifier file : new Identifier[] {modelFile(variant), texture(variant), glowmask(variant)}) {
            if (resources.getResource(file).isEmpty()) {
                throw new IllegalStateException("The " + variant.id() + " drifter has no file " + file);
            }
        }
        Resource animations = resources
                .getResource(animationFile)
                .orElseThrow(() ->
                        new IllegalStateException("The " + variant.id() + " drifter has no file " + animationFile));
        JsonObject held;
        try (Reader reader = animations.openAsReader()) {
            held = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + animationFile, e);
        } catch (JsonParseException | IllegalStateException | ClassCastException e) {
            throw new IllegalStateException(animationFile + " is not an animation file: " + e.getMessage(), e);
        }
        for (String name :
                new String[] {idle(variant), drawn(variant), swell(variant), burst(variant), flicker(variant)}) {
            if (held == null || !held.has(name)) {
                throw new IllegalStateException(
                        "The " + variant.id() + " drifter has no animation " + name + " in " + animationFile);
            }
        }
        return new Motions(
                motion(animationFile, held, swell(variant)),
                motion(animationFile, held, burst(variant)),
                motion(animationFile, held, flicker(variant)));
    }

    private static DrifterMotion motion(Identifier file, JsonObject held, String name) {
        return new DrifterMotion(name + " in " + file, held.getAsJsonObject(name));
    }
}
