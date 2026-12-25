package io.github.pkeppeler.deepcharter.test;

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pkeppeler.deepcharter.client.creature.hush.HushRenderer;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for the Hush's membrane (#920): what a frame writes of it is bounded by the fog, wherever in the
 * Quiet the camera stands, and what working it out costs is logged.
 */
public class HushClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(HushClientTest.class);
    /** Corners a frame may write: two sheets of quads over a disc of 33 corners' radius. */
    private static final int MOST_CORNERS = 28_000;

    private static final int FRAMES = 200;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the world on the client", client -> client.player != null && client.level != null);
            double rest = game.getServer()
                    .computeOnServer(server -> HushShape.restHeight(TestLayers.band(server, HushShape.LAYER)));
            context.runOnClient(client -> {
                ClientLevel level = ClientLight.clientLevel(client);
                for (Vec3 camera : new Vec3[] {new Vec3(0, rest - 28, 0), new Vec3(5000.3, rest - 5, -7000.7)}) {
                    AtomicInteger corners = new AtomicInteger();
                    HushRenderer.write(level, camera, rest, new Counter(corners));
                    if (corners.get() == 0 || corners.get() > MOST_CORNERS) {
                        throw new AssertionError("a frame at " + camera + " writes " + corners.get()
                                + " corners, at most " + MOST_CORNERS);
                    }
                    for (int frame = 0; frame < FRAMES; frame++) {
                        HushRenderer.write(level, camera, rest, new Counter(corners));
                    }
                    long start = System.nanoTime();
                    for (int frame = 0; frame < FRAMES; frame++) {
                        HushRenderer.write(level, camera, rest, new Counter(corners));
                    }
                    LOGGER.info(
                            "[hush] a frame of the membrane at {} is {} corners and {} ms of the client's thread",
                            camera,
                            corners.get() / (2 * FRAMES + 1),
                            String.format("%.2f", (System.nanoTime() - start) / 1e6 / FRAMES));
                }
            });
        }
    }

    /** Counts the corners written to it and drops them. */
    private record Counter(AtomicInteger corners) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            corners.incrementAndGet();
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer setColor(int color) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv3(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            return this;
        }
    }
}
