package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.UnderwaterFog;
import io.github.pkeppeler.deepcharter.test.support.UnderwaterFogPools;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ParticleStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #1187: under the water of a flooded hall in each layer, looking past the render distance once the
 * eyes have adjusted, the frame stays dark. Vanilla's water fog, which no zone biome replaced, is lifted there to a
 * bright-blue wall ({@code #1919ff}).
 *
 * <p>And for #2496, in the surface's biomes and in Topsoil Claims, which shares their water, the water far off is no
 * brighter than unlit rock close by ({@code UnderwaterFogPools}). The fog is one flat colour, whatever the light, so a
 * colour brighter than the rock beside the camera makes a far wall read as a lit screen. Every other biome's water is
 * held to {@link #CEILINGS}.
 */
public class UnderwaterFogClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(UnderwaterFogClientTest.class);
    /** Two renders of one colour may differ by this much in luminance. */
    private static final double ROUNDING = 1;
    /** The zone the surface opens into, held to the surface's rule. */
    private static final String TOPSOIL = "topsoil_claims";

    /**
     * The luminance, 0 to 255, of each other biome's water fog colour. These are the values on the day of #2496, not a
     * goal: several are brighter than their zone's unlit rock. They only keep a water from getting brighter unseen.
     */
    private static final Map<String, Double> CEILINGS = Map.ofEntries(
            Map.entry("stone_benches", 18.9),
            Map.entry("deep_claim", 15.0),
            Map.entry("upper_levels", 15.7),
            Map.entry("shift_change", 12.9),
            Map.entry("prospectors_run", 10.0),
            Map.entry("basin", 7.4),
            Map.entry("black_water", 2.0),
            Map.entry("seep", 9.3),
            Map.entry("drowned_road", 12.5),
            Map.entry("garden", 10.2),
            Map.entry("quiet", 4.2),
            Map.entry("spore_fields", 11.9),
            Map.entry("unbuilt_depth", 0.0));

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            TestServerContext server = singleplayer.getServer();
            server.runCommand("gamerule advance_time false");
            List<String> bright = new ArrayList<>();
            UnderwaterFog.tour(context, server, layer -> {
                Path shot = ClientChecks.skyShot(context, "underwater-fog-layer-" + layer);
                UnderwaterFog.Reading reading = UnderwaterFog.read(shot);
                LOGGER.info("[underwater-fog] layer {}: {}", layer, reading.describe());
                if (!reading.dark()) {
                    bright.add("layer " + layer + ": " + reading.describe());
                }
            });
            ClientChecks.require(
                    bright.isEmpty(),
                    "the water of a layer shows a bright fog once the eyes adjust, where the world should stay black: "
                            + String.join("; ", bright));
            farIsNoBrighterThanNear(context, server);
        }
    }

    private static void farIsNoBrighterThanNear(ClientGameTestContext context, TestServerContext server) {
        List<UnderwaterFogPools.Pool> all = UnderwaterFogPools.pools(server);
        List<UnderwaterFogPools.Pool> ruled = all.stream()
                .filter(pool -> pool.surface() || pool.biome().equals(TOPSOIL))
                .toList();
        ClientChecks.require(
                ruled.stream().anyMatch(UnderwaterFogPools.Pool::surface)
                        && ruled.stream().anyMatch(pool -> pool.biome().equals(TOPSOIL)),
                "found no water fog colour on the surface or none in " + TOPSOIL + ": " + all);
        List<String> wrong = new ArrayList<>();
        CEILINGS.keySet().stream()
                .filter(biome -> all.stream().noneMatch(pool -> pool.biome().equals(biome)))
                .forEach(biome -> wrong.add(biome + ": a ceiling for no biome with a water fog colour"));
        for (UnderwaterFogPools.Pool pool : all) {
            if (ruled.contains(pool)) {
                continue;
            }
            Double ceiling = CEILINGS.get(pool.biome());
            double luminance = UnderwaterFogPools.luminance(pool.fog());
            if (ceiling == null) {
                wrong.add("%s: a new water fog colour, of luminance %.1f: give it a ceiling"
                        .formatted(pool.biome(), luminance));
            } else if (luminance > ceiling + 0.05) {
                wrong.add("%s: its water fog colour is brighter, luminance %.1f over %.1f"
                        .formatted(pool.biome(), luminance, ceiling));
            }
        }
        // One switch of the HUD and the particles for every pool: skyShot's own wait is 40 ticks a picture.
        ClientChecks.withHudHidden(context, ParticleStatus.MINIMAL, () -> {
            // tick-wait: particles spawned before the switch to minimal live on until they expire
            context.waitTicks(40);
            UnderwaterFogPools.tour(context, server, ruled, false, pool -> {
                // tick-wait: the fog and the lightmap take the painted biome's values on the next tick
                context.waitTicks(5);
                Path shot = context.takeScreenshot("underwater-pool-" + pool.biome());
                UnderwaterFogPools.Sample sample = UnderwaterFogPools.Sample.read(shot);
                LOGGER.info("[underwater-fog] {}: {}", pool.biome(), sample);
                if (!sample.showsFog(pool.fog())) {
                    wrong.add("%s: the middle of the picture is not its water fog, read %s"
                            .formatted(pool.biome(), sample));
                } else if (sample.wallLost()) {
                    wrong.add("%s: the picture shows no wall beside the camera, only fog, %s"
                            .formatted(pool.biome(), sample));
                } else if (sample.farOverNear() > ROUNDING) {
                    wrong.add("%s: the water far off is brighter than the unlit rock beside the camera, %s"
                            .formatted(pool.biome(), sample));
                }
            });
        });
        ClientChecks.require(wrong.isEmpty(), String.join("; ", wrong));
    }
}
