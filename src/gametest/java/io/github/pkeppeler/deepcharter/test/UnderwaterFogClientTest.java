package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.UnderwaterFog;
import io.github.pkeppeler.deepcharter.test.support.UnderwaterFogPools;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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
 * <p>And for #2496, in every biome that states a water fog colour, the water far off is no brighter than unlit rock
 * close by ({@code UnderwaterFogPools}). The fog is one flat colour, whatever the light, so a colour brighter than the
 * rock beside the camera makes a far wall read as a lit screen.
 */
public class UnderwaterFogClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(UnderwaterFogClientTest.class);
    /** Two renders of one colour may differ by this much in luminance. */
    private static final double ROUNDING = 1;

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
        List<UnderwaterFogPools.Pool> pools = UnderwaterFogPools.pools(server);
        ClientChecks.require(
                pools.stream().anyMatch(UnderwaterFogPools.Pool::surface)
                        && pools.stream().anyMatch(pool -> !pool.surface()),
                "found no water fog colour on the surface or none under it: " + pools);
        List<String> wrong = new ArrayList<>();
        // One switch of the HUD and the particles for every pool: skyShot's own wait is 40 ticks a picture.
        ClientChecks.withHudHidden(context, ParticleStatus.MINIMAL, () -> {
            // tick-wait: particles spawned before the switch to minimal live on until they expire
            context.waitTicks(40);
            UnderwaterFogPools.tour(context, server, pools, false, pool -> {
                // tick-wait: the fog and the lightmap take the painted biome's values on the next tick
                context.waitTicks(5);
                Path shot = context.takeScreenshot("underwater-pool-" + pool.biome());
                UnderwaterFogPools.Sample sample = UnderwaterFogPools.Sample.read(shot);
                LOGGER.info("[underwater-fog] {}: {}", pool.biome(), sample);
                if (!sample.showsFog(pool.fog())) {
                    wrong.add("%s: the middle of the picture is not its water fog, read %s"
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
