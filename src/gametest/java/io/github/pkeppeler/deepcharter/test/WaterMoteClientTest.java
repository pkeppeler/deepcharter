package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.test.mixin.SingleQuadParticleAccess;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.Hollows;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;

/**
 * Client GameTest for #2453: vanilla's underwater mote ({@code minecraft:underwater}) takes the biome's water tint in
 * every biome of ours, and keeps vanilla's own colour in any other. Each biome is filled round one spot, so a new biome
 * of ours is read too.
 */
public class WaterMoteClientTest implements FabricClientGameTest {
    /** Vanilla's colour for the mote, as {@code SuspendedParticle.UnderwaterProvider} sets it. */
    private static final float[] VANILLA_MOTE = {0.4f, 0.4f, 0.7f};

    /** The spot every mote is made at, and the box round it: past the tint's blend and the biome zoom. */
    private static final BlockPos AT = new BlockPos(8, 120, 8);

    private static final int HALF = 16;
    /** Half the box's height, which keeps it under the block limit of {@code fillbiome}. */
    private static final int HALF_HEIGHT = 8;
    /** The two of ours that meet at {@link #AT} for the blend read. */
    private static final Identifier WEST = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "quiet");

    private static final Identifier EAST = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "deep_claim");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            TestServerContext server = singleplayer.getServer();
            server.runCommand("tp @a %d %d %d".formatted(AT.getX(), AT.getY(), AT.getZ()));
            ClientWait.chunksAround(context, AT.getX(), AT.getZ(), HALF);

            List<Identifier> ours = context.computeOnClient(
                    client -> level(client).registryAccess().lookupOrThrow(Registries.BIOME).keySet().stream()
                            .filter(id -> id.getNamespace().equals(DeepCharter.MOD_ID))
                            .sorted()
                            .toList());
            ClientChecks.require(ours.contains(WEST) && ours.contains(EAST), "biomes of ours: " + ours);

            List<String> wrong = new ArrayList<>();
            for (Identifier biome : ours) {
                fill(context, server, biome, -HALF, HALF);
                wrong.addAll(context.computeOnClient(client -> {
                    int water = level(client).getBiome(AT).value().getWaterColor();
                    float[] tint = {(water >> 16 & 0xFF) / 255f, (water >> 8 & 0xFF) / 255f, (water & 0xFF) / 255f};
                    return check(biome.toString(), mote(), tint);
                }));
            }
            for (Identifier other : new Identifier[] {
                Identifier.withDefaultNamespace("swamp"), Identifier.withDefaultNamespace("plains")
            }) {
                fill(context, server, other, -HALF, HALF);
                wrong.addAll(context.computeOnClient(client -> check(other.toString(), mote(), VANILLA_MOTE)));
            }

            fill(context, server, WEST, -HALF, -1);
            fill(context, server, EAST, 0, HALF);
            wrong.addAll(context.computeOnClient(client -> {
                int blended = BiomeColors.getAverageWaterColor(level(client), AT);
                int west = level(client).getBiome(AT.west(HALF / 2)).value().getWaterColor();
                int east = level(client).getBiome(AT.east(HALF / 2)).value().getWaterColor();
                ClientChecks.require(
                        (blended & 0xFFFFFF) != (west & 0xFFFFFF) && (blended & 0xFFFFFF) != (east & 0xFFFFFF),
                        "the spot does not blend the two biomes: %06x".formatted(blended & 0xFFFFFF));
                float[] tint = {(blended >> 16 & 0xFF) / 255f, (blended >> 8 & 0xFF) / 255f, (blended & 0xFF) / 255f};
                return check("where two biomes meet", mote(), tint);
            }));
            ClientChecks.require(wrong.isEmpty(), String.join("; ", wrong));
        }
    }

    /** Puts the blocks from {@code west} to {@code east} of the spot in {@code biome}, and waits for the client. */
    private static void fill(
            ClientGameTestContext context, TestServerContext server, Identifier biome, int west, int east) {
        server.runOnServer(s -> Hollows.fill(
                s.overworld(), AT.offset(west, -HALF_HEIGHT, -HALF), AT.offset(east, HALF_HEIGHT, HALF), biome));
        BlockPos read = AT.offset((west + east) / 2, 0, 0);
        ClientWait.until(
                context,
                "the client in " + biome,
                client -> level(client)
                        .getBiome(read)
                        .unwrapKey()
                        .orElseThrow()
                        .identifier()
                        .equals(biome));
    }

    private static ClientLevel level(Minecraft client) {
        return Objects.requireNonNull(client.level, "the client's level");
    }

    private static float[] mote() {
        Particle particle = Minecraft.getInstance()
                .particleEngine
                .createParticle(ParticleTypes.UNDERWATER, AT.getX() + 0.5, AT.getY() + 0.5, AT.getZ() + 0.5, 0, 0, 0);
        SingleQuadParticleAccess drawn = (SingleQuadParticleAccess) Objects.requireNonNull(particle, "the mote");
        return new float[] {drawn.deepcharter$red(), drawn.deepcharter$green(), drawn.deepcharter$blue()};
    }

    private static List<String> check(String where, float[] got, float[] wanted) {
        for (int c = 0; c < 3; c++) {
            if (Math.abs(got[c] - wanted[c]) > 1f / 255) {
                return List.of("%s: the mote is (%.2f, %.2f, %.2f), wanted (%.2f, %.2f, %.2f)"
                        .formatted(where, got[0], got[1], got[2], wanted[0], wanted[1], wanted[2]));
            }
        }
        return List.of();
    }
}
