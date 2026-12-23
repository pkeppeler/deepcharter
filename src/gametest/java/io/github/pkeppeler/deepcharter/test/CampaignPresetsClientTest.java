package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.test.support.ClientTestWatchdog;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.LinkedHashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.WorldTypeEntry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/**
 * Client GameTest for #803 and ADR 0036: each preset of the new-world screen gives the same overworld as the default
 * preset, the campaign world {@link CampaignWorldClientTest} checks. The default world is read first, as the reference.
 */
public class CampaignPresetsClientTest extends CampaignWorldCases implements FabricClientGameTest {
    /** The columns read for the presets' fingerprint: on the pad, on its slope and far out. */
    private static final int[][] COLUMNS = {{0, 0}, {40, -25}, {-90, 60}, {300, 300}, {-700, 450}, {1200, -900}};

    /** The presets of the new-world screen, whose overworld the pack's dimension replaces (ADR 0036). */
    private static final Map<String, ResourceKey<WorldPreset>> PRESETS = new LinkedHashMap<>();

    static {
        PRESETS.put("normal", WorldPresets.NORMAL);
        PRESETS.put("amplified", WorldPresets.AMPLIFIED);
        PRESETS.put("large_biomes", WorldPresets.LARGE_BIOMES);
        PRESETS.put("single_biome_surface", WorldPresets.SINGLE_BIOME_SURFACE);
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        ClientTestWatchdog.shared().arm(getClass().getSimpleName(), LIMIT);
        String reference;
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            TestServerContext server = singleplayer.getServer();
            reference = server.computeOnServer(CampaignPresetsClientTest::fingerprint);
        }

        for (Map.Entry<String, ResourceKey<WorldPreset>> preset : PRESETS.entrySet()) {
            thePresetGivesTheSameWorld(context, preset.getKey(), preset.getValue(), reference);
        }
    }

    /**
     * What two worlds must share: the level's shape, its generator, and the ground at columns from the pad to far out.
     */
    private static String fingerprint(MinecraftServer server) {
        ServerLevel level = server.overworld();
        RandomState random = level.getChunkSource().randomState();
        int minY = level.getMinY(); // level-height: a fingerprint of the whole level, not one layer
        int levelHeight = level.getHeight(); // level-height: a fingerprint of the whole level, not one layer
        StringBuilder out = new StringBuilder()
                .append(minY)
                .append('/')
                .append(levelHeight)
                .append(' ')
                .append(level.getChunkSource()
                        .getGenerator()
                        .getBiomeSource()
                        .getClass()
                        .getSimpleName());
        for (int[] column : COLUMNS) {
            int height = level.getChunkSource()
                    .getGenerator()
                    .getBaseHeight(column[0], column[1], Heightmap.Types.WORLD_SURFACE_WG, level, random);
            String biome = level.getChunkSource()
                    .getGenerator()
                    .getBiomeSource()
                    .createCachingResolver(random)
                    .getNoiseBiome(column[0] >> 2, PAD_GROUND_Y >> 2, column[1] >> 2)
                    .unwrapKey()
                    .map(key -> key.identifier().toString())
                    .orElse("?");
            out.append(' ').append(height).append('@').append(biome);
        }
        return out.toString();
    }

    private void thePresetGivesTheSameWorld(
            ClientGameTestContext context, String name, ResourceKey<WorldPreset> preset, String reference) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .adjustSettings(state -> state.setWorldType(new WorldTypeEntry(state.getSettings()
                        .worldgenLoadContext()
                        .lookupOrThrow(Registries.WORLD_PRESET)
                        .getOrThrow(preset))))
                .create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            TestServerContext server = singleplayer.getServer();
            require("the " + name + " preset's overworld", server.computeOnServer(CampaignWorldCases::theOverworld));
            String print = server.computeOnServer(CampaignPresetsClientTest::fingerprint);
            if (!print.equals(reference)) {
                throw new AssertionError(
                        "the " + name + " preset gives another world:\n  " + print + "\n  not\n  " + reference);
            }
        }
    }
}
