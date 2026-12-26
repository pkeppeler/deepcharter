package io.github.pkeppeler.deepcharter.test;

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pkeppeler.deepcharter.client.creature.hush.HushRenderer;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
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
            context.runOnClient(client -> checkView(rest));
            checkOpen();
            context.runOnClient(client -> checkRock(ClientLight.clientLevel(client), rest));
        }
    }

    /** The skin hangs in a cavern up to its walls, and not in what a crew digs through rock at its height. */
    private static void checkOpen() {
        expectOpen("a cavern", pos -> true, 0.5, true);
        expectOpen("a cavern, a block from its wall", pos -> pos.getX() < 2, 0.5, true);
        expectOpen("solid rock", pos -> false, 0.5, false);
        expectOpen("a pod's shaft", pos -> within(pos.getX(), 1) && within(pos.getZ(), 1), 0.5, false);
        expectOpen("a Badger's shaft", pos -> within(pos.getX(), 2) && within(pos.getZ(), 2), 2.5, false);
        expectOpen("a tunnel", pos -> within(pos.getX(), 1), 0.5, false);
        expectOpen(
                "a gap five wide between two columns",
                pos -> within(pos.getX(), 2) || !within(pos.getX(), 9) || !within(pos.getZ(), 3),
                0.5,
                true);
        expectOpen("a crossroads", pos -> within(pos.getX(), 1) || within(pos.getZ(), 1), 0.5, false);
        expectOpen(
                "a shaft in a column seven blocks wide",
                pos -> !within(pos.getX(), 3)
                        || !within(pos.getZ(), 3)
                        || (within(pos.getX(), 1) && within(pos.getZ(), 1)),
                0.5,
                false);
    }

    /** In rock no part of the skin is drawn at rest, and a lobe that is down is. */
    private static void checkRock(ClientLevel level, double rest) {
        // Each at a place of its own: what a corner found is kept for a while.
        int still = corners(level, List.of(), new Vec3(900, rest - 20, 0), rest);
        int down = corners(level, List.of(new HushShape.Lobe(1800, 0, 20)), new Vec3(1800, rest - 20, 0), rest);
        if (still != 0 || down == 0) {
            throw new AssertionError("in rock the skin is drawn at " + still + " corners at rest and at " + down
                    + " round a lobe that is down: none, and some");
        }
    }

    private static int corners(ClientLevel level, List<HushShape.Lobe> lobes, Vec3 camera, double rest) {
        AtomicInteger corners = new AtomicInteger();
        HushRenderer.write(level, pos -> false, lobes, camera, rest, new Counter(corners));
        return corners.get();
    }

    private static boolean within(int block, int blocks) {
        return Math.abs(block) <= blocks;
    }

    private static void expectOpen(String where, Predicate<BlockPos> air, double x, boolean open) {
        if (HushRenderer.isOpen(air, new BlockPos.MutableBlockPos(), x, 0, 0.5) != open) {
            throw new AssertionError("the skin hangs in " + where + ": " + !open);
        }
    }

    /** From the floor the skin is in view of one who looks up or level, and not of one who looks at their feet. */
    private static void checkView(double rest) {
        Vec3 camera = new Vec3(0, rest - 28, 0);
        List<HushShape.Lobe> none = List.of();
        List<HushShape.Lobe> before = List.of(new HushShape.Lobe(0, 20, 28));
        expectView(camera, -60, rest, none, true);
        expectView(camera, 0, rest, none, true);
        expectView(camera, 85, rest, none, false);
        // Far under the skin only a lobe that is down before the eyes is seen.
        Vec3 low = new Vec3(0, rest - 60, 0);
        List<HushShape.Lobe> deep = List.of(new HushShape.Lobe(0, 30, 60));
        expectView(low, 30, rest, none, false);
        expectView(low, 30, rest, deep, true);
        expectView(camera, 0, rest, before, true);
    }

    /** Looks south from {@code camera}, {@code down} degrees below level, through a 70 degree view. */
    private static void expectView(Vec3 camera, float down, double rest, List<HushShape.Lobe> lobes, boolean seen) {
        Matrix4f turned = new Matrix4f().rotateX((float) Math.toRadians(down)).rotateY((float) Math.PI);
        Matrix4f lens = new Matrix4f().perspective((float) Math.toRadians(70), 16f / 9, 0.05f, 1000f, true);
        Frustum view = new Frustum(turned, lens);
        view.prepare(camera.x, camera.y, camera.z);
        if (HushRenderer.isInView(view, camera, rest, lobes) != seen) {
            throw new AssertionError("looking " + down + " degrees down from " + camera + " with " + lobes
                    + ", in view should be " + seen);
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
