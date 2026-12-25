package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.creature.LamplessFigureAssets;
import io.github.pkeppeler.deepcharter.client.pod.PodLook;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;

/**
 * Server GameTests for #258 and #243 (ADR 0040): every pod look has the model and textures it names, and every mod particle has the
 * resource files a skin replaces. A texture in another namespace is a pack's business, not this mod's.
 */
public class SkinAssetsTest {
    /**
     * Particles that draw nothing, as the game's own emitters: the client strews {@code spore_mote} from this one, so a
     * file for it would restyle nothing.
     */
    private static final Set<String> EMITTERS = Set.of("spore_gas");

    @GameTest
    public void everyPodLookHasItsFiles(GameTestHelper helper) throws IOException {
        for (Chassis chassis : Chassis.drawn()) {
            PodLook look = PodGeoModelTest.look(helper, chassis);
            String model = "/assets/%s/%s"
                    .formatted(look.model().getNamespace(), look.modelFile().getPath());
            if (SkinAssetsTest.class.getResource(model) == null) {
                throw failure(
                        helper,
                        "the look of %s names the model %s, which is not on the classpath at %s",
                        chassis.id(),
                        look.model(),
                        model);
            }
            look.paintMask().ifPresentOrElse(mask -> checkTexture(helper, mask), () -> {
                throw failure(
                        helper,
                        "the look of %s has no paint mask, so its pods cannot carry a charter's colour",
                        chassis.id());
            });
            for (PodLook.Variant variant : List.of(look.intact(), look.wreck())) {
                checkTexture(helper, variant.texture());
                if (variant.glow() != PodLook.Glow.NEVER) {
                    checkTexture(helper, variant.glowmask());
                }
            }
        }
        helper.succeed();
    }

    @GameTest
    public void everyModParticleHasItsFiles(GameTestHelper helper) throws IOException {
        List<Identifier> ours = new ArrayList<>();
        for (ParticleType<?> type : BuiltInRegistries.PARTICLE_TYPE) {
            Identifier id = Objects.requireNonNull(
                    BuiltInRegistries.PARTICLE_TYPE.getKey(type), "a registered particle type has a key");
            if (id.getNamespace().equals(DeepCharter.MOD_ID)) {
                ours.add(id);
            }
        }
        for (String emitter : EMITTERS) {
            if (!ours.contains(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, emitter))) {
                throw failure(helper, "the emitter %s is not a registered particle", emitter);
            }
            if (SkinAssetsTest.class.getResource("/assets/deepcharter/particles/%s.json".formatted(emitter)) != null) {
                throw failure(helper, "particles/%s.json restyles nothing: that particle is not drawn", emitter);
            }
        }
        for (Identifier id : ours) {
            if (EMITTERS.contains(id.getPath())) {
                continue;
            }
            JsonObject description =
                    json(helper, "/assets/%s/particles/%s.json".formatted(id.getNamespace(), id.getPath()));
            if (!description.has("textures")
                    || description.getAsJsonArray("textures").isEmpty()) {
                throw failure(helper, "particles/%s.json lists no textures", id.getPath());
            }
            for (JsonElement texture : description.getAsJsonArray("textures")) {
                checkTexture(helper, Identifier.parse(texture.getAsString()), "textures/particle/");
            }
        }
        helper.succeed();
    }

    /** The figure's look is a model, a texture, a glowmask of the lamp in its helmet and an animation file, which a pack replaces (#250, #449, #506). */
    @GameTest
    public void theLamplessFigureHasItsFiles(GameTestHelper helper) {
        for (Identifier file : List.of(
                LamplessFigureAssets.modelFile(),
                LamplessFigureAssets.animationFile(),
                LamplessFigureAssets.texture(),
                LamplessFigureAssets.glowmask())) {
            if (SkinAssetsTest.class.getResource("/assets/%s/%s".formatted(file.getNamespace(), file.getPath()))
                    == null) {
                throw failure(helper, "the lampless figure's file %s is not on the classpath", file);
            }
        }
        helper.succeed();
    }

    /** A pod texture named by its full path, as a look names it. */
    private static void checkTexture(GameTestHelper helper, Identifier texture) {
        if (!texture.getNamespace().equals(DeepCharter.MOD_ID)) {
            return;
        }
        String path = "/assets/%s/%s".formatted(texture.getNamespace(), texture.getPath());
        if (SkinAssetsTest.class.getResource(path) == null) {
            throw failure(helper, "the texture %s is missing: no %s on the classpath", texture, path);
        }
    }

    private static void checkTexture(GameTestHelper helper, Identifier texture, String root) {
        if (!texture.getNamespace().equals(DeepCharter.MOD_ID)) {
            return;
        }
        String path = "/assets/%s/%s%s.png".formatted(texture.getNamespace(), root, texture.getPath());
        if (SkinAssetsTest.class.getResource(path) == null) {
            throw failure(helper, "the texture %s is missing: no %s on the classpath", texture, path);
        }
    }

    private static JsonObject json(GameTestHelper helper, String path) throws IOException {
        try (InputStream stream = SkinAssetsTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw failure(helper, "%s is not on the classpath", path);
            }
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        }
    }
}
