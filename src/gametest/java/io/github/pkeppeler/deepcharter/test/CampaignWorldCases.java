package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.gen.BandBiomeSource;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.time.Duration;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** What the two campaign-world classes share: the checks of the overworld itself, and the time limit. */
abstract class CampaignWorldCases implements FabricClientGameTest {
    /** Each class loads several worlds, a long test by design. */
    static final Duration LIMIT = Duration.ofMinutes(15);

    static final int OVERWORLD_MIN_Y = -2032; // fixed-pos: the shipped overworld's floor, which this test pins
    static final int OVERWORLD_HEIGHT = 2352;
    static final int PAD_GROUND_Y = 63; // fixed-pos: ADR 0036's pad ground, which this test pins

    static void require(String what, String problems) {
        if (!problems.isEmpty()) {
            throw new AssertionError(what + ": " + problems);
        }
    }

    /**
     * From -2032, 2352 tall, on {@code deepcharter:bands}; and a layer's level is this one, which only a default-preset
     * world can show.
     */
    static String theOverworld(MinecraftServer server) {
        StringBuilder out = new StringBuilder();
        ServerLevel overworld = server.overworld();
        int minY = overworld.getMinY(); // level-height: the whole level against the issue's numbers, not one layer
        int height = overworld.getHeight(); // level-height: the whole level against the issue's numbers, not one layer
        if (minY != OVERWORLD_MIN_Y || height != OVERWORLD_HEIGHT) {
            out.append("the overworld runs from ")
                    .append(minY)
                    .append(" and is ")
                    .append(height)
                    .append(" tall; ");
        }
        if (!(overworld.getChunkSource().getGenerator().getBiomeSource() instanceof BandBiomeSource)) {
            out.append("its biome source is ")
                    .append(overworld.getChunkSource().getGenerator().getBiomeSource())
                    .append(", not deepcharter:bands; ");
        }
        if (!LayerChain.isCampaign(overworld)) {
            out.append("it is not a campaign level; ");
        }
        for (int layer = LayerChain.SURFACE; layer <= CampaignBands.lastLayer(); layer++) {
            if (!TestLayers.dimension(server, layer).equals(Level.OVERWORLD)
                    || TestLayers.level(server, layer) != overworld) {
                out.append("TestLayers does not return the overworld for layer ")
                        .append(layer)
                        .append("; ");
            }
        }
        return out.toString();
    }
}
