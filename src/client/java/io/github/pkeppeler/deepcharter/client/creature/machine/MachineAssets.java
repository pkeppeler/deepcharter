package io.github.pkeppeler.deepcharter.client.creature.machine;

import com.geckolib.animation.RawAnimation;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The files of one machine's look, a skin that a resource pack replaces file by file ({@code docs/design/skins.md}):
 * the model and the animations under {@code geckolib/}, the texture and the glowmask of its lamps under {@code
 * textures/}, amber and red.
 *
 * @param name  what its files are called
 * @param poses the animations that it has to have, each a loop, without their {@code animation.<name>.}
 */
public record MachineAssets(String name, List<String> poses) {
    /** Written by {@code tools/recovery_unit.py}. */
    public static final MachineAssets RECOVERY_UNIT =
            new MachineAssets("recovery_unit", List.of("stand", "walk", "grip", "drink", "shackle", "stow", "carry"));
    /** Written by {@code tools/warden.py}. */
    public static final MachineAssets WARDEN = new MachineAssets("warden", List.of("rest", "refuse", "wave"));

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    /** The id by which GeckoLib knows the model and the animations. */
    public Identifier resource() {
        return id("creature/" + name);
    }

    public Identifier texture() {
        return id("textures/entity/" + name + ".png");
    }

    public Identifier glowmask() {
        return id("textures/entity/" + name + "_glowmask.png");
    }

    /** The glowmask while it holds or refuses somebody: its lamps are red. */
    public Identifier alertGlowmask() {
        return id("textures/entity/" + name + "_alert_glowmask.png");
    }

    /** The full name of one of {@link #poses}. */
    public String animation(String pose) {
        if (!poses.contains(pose)) {
            throw new IllegalArgumentException(name + " has no pose " + pose);
        }
        return "animation." + name + "." + pose;
    }

    RawAnimation loop(String pose) {
        return RawAnimation.begin().thenLoop(animation(pose));
    }

    /**
     * Throws, naming the file, when a file or an animation is missing: that would otherwise draw a missing-model cube
     * or a machine that never moves.
     */
    public void check(ResourceManager resources) {
        for (Identifier file :
                List.of(id("geckolib/models/creature/" + name + ".geo.json"), texture(), glowmask(), alertGlowmask())) {
            if (resources.getResource(file).isEmpty()) {
                throw new IllegalStateException(name + " has no file " + file);
            }
        }
        Identifier file = id("geckolib/animations/creature/" + name + ".animation.json");
        Resource animations =
                resources.getResource(file).orElseThrow(() -> new IllegalStateException(name + " has no file " + file));
        JsonObject held;
        try (Reader reader = animations.openAsReader()) {
            held = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + file, e);
        } catch (JsonParseException | IllegalStateException | ClassCastException e) {
            throw new IllegalStateException(file + " is not an animation file: " + e.getMessage(), e);
        }
        for (String pose : poses) {
            if (held == null || !held.has(animation(pose))) {
                throw new IllegalStateException(name + " has no animation " + animation(pose) + " in " + file);
            }
        }
    }
}
