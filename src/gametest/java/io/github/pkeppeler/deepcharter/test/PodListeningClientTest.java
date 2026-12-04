package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.requireNavigator;

import io.github.pkeppeler.deepcharter.client.pod.SonarScope;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.pod.HeardContact;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest on a real dedicated server (#1028): the real client rides a Prospector as its navigator, the pod has
 * a passive listener, and a creature moves 6 blocks ahead of it with no ping. The navigator's scope draws the contact
 * the listener hears as a hollow diamond in the heard colour, at the pixel {@link SonarScope} projects it to, and the
 * scope's title says the listener is on. With the pod's power cut, it hears nothing and the client knows it is off.
 */
public class PodListeningClientTest implements FabricClientGameTest {
    /** The room the mover walks in: wider than the sonar test's cab, so it never meets a wall. */
    private static final int ROOM = 9;
    /** Blocks ahead of the pod (south, the way it faces) the mover is held. */
    private static final int AHEAD = 6;
    /**
     * How far a channel of the drawn pixel may be from the heard colour: it is blended over the scope's face as it
     * fades.
     */
    private static final int CHANNEL_TOLERANCE = 80;

    /**
     * The creature the server moves each tick, while the test holds one. A tick listener cannot be removed, so it acts
     * only on this.
     */
    private static final AtomicReference<@Nullable Entity> MOVER = new AtomicReference<>();

    /** Set while the test cuts the pod's power; an IS_POWERED listener cannot be removed, so it reads this. */
    private static volatile boolean unpowered;

    static {
        PodEvents.IS_POWERED.register(pod -> !unpowered);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Entity mover = MOVER.get();
            if (mover != null && !mover.isRemoved()) {
                mover.setPos(moverFeet());
                mover.setDeltaMovement(SonarTuning.DEFAULT.movingSpeed() * 4, 0, 0);
            }
        });
    }

    private static int floorY() {
        return TestLayers.worldY(TestLayers.SURFACE, 200);
    }

    private static Vec3 moverFeet() {
        return Vec3.atBottomCenterOf(new BlockPos(SonarHudClientTest.X, floorY(), SonarHudClientTest.Z + AHEAD));
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            stage(context, two);
            try {
                awaitHeard(context);
                Path file = context.takeScreenshot("listening-navigator");
                BufferedImage image;
                try {
                    image = ImageIO.read(file.toFile());
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                int[] at = context.computeOnClient(client -> {
                    PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
                    List<HeardContact> heard = PodListening.heard(pod);
                    SonarLook look = SonarLook.current();
                    int radius = look.scopePixels() / 2;
                    SonarScope.Dot dot = SonarScope.project(
                                    pod.position(),
                                    pod.getDirection(),
                                    heard.getFirst().pos(),
                                    SonarTuning.DEFAULT.rangeBlocks(),
                                    radius)
                            .orElseThrow();
                    int scale = client.getWindow().getGuiScale();
                    int top = (client.getWindow().getGuiScaledHeight() - look.scopePixels()) / 2;
                    // The diamond's right point: two GUI pixels right of its middle, which it leaves hollow.
                    int guiX = look.margin() + radius + dot.x() + 2;
                    int guiY = top + radius + dot.y();
                    return new int[] {guiX * scale + scale / 2, guiY * scale + scale / 2};
                });
                int drawn = image.getRGB(at[0], at[1]);
                int expected = SonarLook.current().heardColor();
                for (int shift = 0; shift <= 16; shift += 8) {
                    require(
                            Math.abs((drawn >> shift & 0xFF) - (expected >> shift & 0xFF)) <= CHANNEL_TOLERANCE,
                            "the heard contact should be drawn in the heard colour %06X at pixel (%d, %d), it is %06X"
                                    .formatted(expected & 0xFFFFFF, at[0], at[1], drawn & 0xFFFFFF));
                }
                cutPower(context);
                context.takeScreenshot("listening-off");
            } finally {
                release();
            }
        }
    }

    /**
     * Builds the room round the sonar test's site, seats the real client as the navigator of a Prospector with a
     * passive listener, and puts a creature that the server keeps moving 6 blocks ahead of it. The listening evidence
     * scenario stages the same scene. Call {@link #release} when done.
     */
    // seats-pod: SonarHudClientTest.board adds the Prospector and seats both players, after the room's light settles
    public static void stage(ClientGameTestContext context, TwoPlayerServer two) {
        two.server().runOnServer(server -> {
            ServerLevel level = server.overworld();
            SonarHudClientTest.buildSite(level, two);
            RoomCarver.carve(
                    level,
                    new BlockPos(SonarHudClientTest.X - ROOM, floorY(), SonarHudClientTest.Z - ROOM),
                    new BlockPos(SonarHudClientTest.X + ROOM, floorY() + 3, SonarHudClientTest.Z + ROOM),
                    Blocks.AIR.defaultBlockState());
        });
        ClientWait.chunksAround(context, SonarHudClientTest.X, SonarHudClientTest.Z, SonarHudClientTest.SITE_RADIUS);
        ClientWait.lightSettled(
                context,
                two.server(),
                TestLayers.SURFACE,
                SonarHudClientTest.X,
                SonarHudClientTest.Z,
                SonarHudClientTest.SITE_RADIUS);
        int podId = two.server().computeOnServer(server -> SonarHudClientTest.board(server.overworld(), two));
        two.server().runOnServer(server -> {
            ServerLevel level = server.overworld();
            PodEntity pod = TestEntities.require(level, podId, PodEntity.class);
            ScannerPods.fit(server, two.mock().player(), pod, ComponentTrack.LISTENER, 1);
            Entity stand = TestEntities.create(EntityTypes.ARMOR_STAND, level);
            stand.setNoGravity(true);
            stand.setPos(moverFeet());
            level.addFreshEntity(stand);
            MOVER.set(stand);
        });
    }

    /** Waits until the navigator's client has the listener's contact, then clears the toasts for a still. */
    public static void awaitHeard(ClientGameTestContext context) {
        ClientWait.until(
                context,
                "the listener's contact on the navigator's client",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && PodListening.fitted(pod)
                        && !PodListening.heard(pod).isEmpty());
        requireNavigator(context);
        context.runOnClient(client -> client.gui.toastManager().clear());
    }

    /**
     * Cuts the pod's power: waits until the client knows the listener is off and hears nothing, rather than that
     * nothing moves, then clears the toasts for a still.
     */
    public static void cutPower(ClientGameTestContext context) {
        unpowered = true;
        ClientWait.until(
                context,
                "the listener off, for want of power, on the navigator's client",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && !PodListening.powered(pod)
                        && PodListening.heard(pod).isEmpty());
        context.runOnClient(client -> client.gui.toastManager().clear());
    }

    /** Gives the pod its power back and stops moving the creature. */
    public static void release() {
        unpowered = false;
        MOVER.set(null);
    }
}
