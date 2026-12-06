package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook.Decal;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest on a real dedicated server: a mock player pilots a Prospector and the real client rides it as the navigator. Both
 * show on the client, the navigator's screen holds the scanner (its marker fills all three cells of the Prospector) and not the pod
 * status lines, and when the pilot gets off the client takes the controls and the status lines come back.
 *
 * <p>The client keeps the pilot's seat and the status lines while the pod's seat list still names the old pilot,
 * whom it saw get off (#1927). A listed rider it has never seen aboard keeps its seat, as one does whose seat list
 * arrives before its passengers, and so does a listed pilot it has not loaded (#1088).
 */
public class ProspectorChassisClientTest implements FabricClientGameTest {
    private static final int X = 1200;
    private static final int Z = 1200;
    private static final int FLOOR_Y = TestLayers.worldY(TestLayers.SURFACE, 200);
    private static final int ROOM_RADIUS = 6;
    private static final int ROOM_HEIGHT = 8;
    private static final int POD_CELLS = 3;
    /**
     * The scanner fitted: tier 2, as tier 1 reaches only 2 up (#1507) and a 3-cell Prospector would fill it to the top,
     * leaving no cell above to check.
     */
    private static final int TIER = 2;

    private static final ScanArea AREA = ScannerTuning.DEFAULT.area(TIER);
    private static final int RGB = 0xFFFFFF;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            UUID mockId = two.mock().player().getUUID();
            two.server().runOnServer(server -> buildRoom(server.overworld(), two));
            ClientWait.arrived(context, two.server());
            // The client must have the room before the players board, or the boarding reaches it before the pod does.
            ClientWait.until(
                    context,
                    "the room's stone floor and air above it",
                    client -> ClientLight.clientLevel(client)
                                    .getBlockState(new BlockPos(X, FLOOR_Y - 1, Z))
                                    .is(Blocks.STONE)
                            && ClientLight.clientLevel(client)
                                    .getBlockState(new BlockPos(X + 1, FLOOR_Y, Z))
                                    .isAir());
            int podId = two.server().computeOnServer(server -> board(server.overworld(), two));
            ClientWait.until(
                    context,
                    "the client riding the pod with two passengers",
                    client -> client.player != null
                            && client.player.getVehicle() instanceof PodEntity pod
                            && pod.getId() == podId
                            && pod.getPassengers().size() == 2);
            context.runOnClient(client -> client.gui.toastManager().clear());
            context.waitTicks(2 * ScannerTuning.DEFAULT.rescanTicks() + 2);

            boolean ridingTogether = context.computeOnClient(client -> {
                PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
                return pod.chassis() == Chassis.PROSPECTOR
                        && pod.getPassengers().size() == 2
                        && pod.getControllingPassenger()
                                == ClientLight.clientLevel(client).getPlayerByUUID(mockId)
                        && pod.getPassengers().get(1) == client.player;
            });
            require(
                    ridingTogether,
                    "The client should see itself as the navigator of a two-seat Prospector piloted by the mock player");

            ScannerHudTest.HudShot navigator = ScannerHudTest.HudShot.take(context, "prospector-navigator", AREA);
            for (int up = 0; up < POD_CELLS; up++) {
                expectPixel(
                        navigator,
                        "the navigator's scanner marks cell " + up + " of the Prospector",
                        up,
                        ScannerLook.current().podColor());
            }
            expectPixel(
                    navigator,
                    "the cell above the Prospector is air",
                    POD_CELLS,
                    ScannerLook.current().airColor());
            int navigatorBars = hullBarPixels(navigator);
            require(
                    navigatorBars == 0,
                    "The navigator should see no pod status lines, but " + navigatorBars
                            + " pixels of lit hull bar are on screen");

            two.server().runOnServer(server -> two.mock().player().stopRiding());
            // The client reads its seat from the seat list (PodSeats) the pod's own tick writes, not from the
            // passenger list, so the passenger count alone does not mean it is the pilot yet.
            ClientWait.until(
                    context,
                    "the client alone in the pod, in the pilot's seat, with a Ribbon that fits the GUI",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && pod.getPassengers().size() == 1
                            && CockpitHud.showsReadout(client),
                    ProspectorChassisClientTest::seats);
            ScannerHudTest.HudShot pilot = ScannerHudTest.HudShot.take(context, "prospector-pilot", AREA);
            require(
                    hullBarPixels(pilot) != 0,
                    "With the pilot gone the client takes the controls and should see the Ribbon's lit hull bar");

            // #1927: a pod in a chunk that ticks no entities keeps its old seat list after the pilot gets off, since
            // only the pod's own tick rewrites it. Once the server's one-seat list has landed, so nothing overwrites
            // it, the client gets the old list back: it sees the old pilot loaded and off the pod, so it keeps the
            // pilot's seat, the readout and the pilot's sounds.
            UUID realId = context.computeOnClient(
                    client -> ClientSession.player(client).getUUID());
            ClientWait.until(
                    context,
                    "the server's one-seat list on the client",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && Versioned.readable(pod, PodSeats.STATE)
                                    .filter(state -> state.riders().equals(List.of(realId)))
                                    .isPresent(),
                    ProspectorChassisClientTest::seats);
            context.runOnClient(client -> TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                    .setAttached(PodSeats.STATE, Versioned.of(new PodSeats.State(List.of(mockId, realId), true))));
            String behind = context.computeOnClient(client -> {
                Player oldPilot = ClientLight.clientLevel(client).getPlayerByUUID(mockId);
                if (oldPilot == null || oldPilot.getVehicle() != null) {
                    return "the old pilot should be loaded and off the pod on the client: " + oldPilot;
                }
                PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
                return CockpitHud.showsReadout(client)
                                && PodSeats.pilot(pod).filter(realId::equals).isPresent()
                        ? ""
                        : "with the seat list a pod tick behind, the client should still hold the pilot's seat and the"
                                + " readout, pilot " + PodSeats.pilot(pod) + ": " + seats(client);
            });
            require(behind.isEmpty(), behind);
            // The listed pilot got off and the next listed rider is not loaded on the client: the synced flag says
            // nothing of that rider, so the pod has no pilot until its next tick, and the client keeps its place.
            UUID notLoaded = UUID.randomUUID();
            context.runOnClient(client -> TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                    .setAttached(
                            PodSeats.STATE,
                            Versioned.of(new PodSeats.State(List.of(mockId, notLoaded, realId), true))));
            String noPilot = context.computeOnClient(client -> {
                PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
                return PodSeats.pilot(pod).isEmpty() && PodSeat.isNavigator(pod, ClientSession.player(client))
                        ? ""
                        : "with the listed pilot off and the next listed rider not loaded, the pod should have no pilot"
                                + " and the client should be the navigator, pilot " + PodSeats.pilot(pod) + ": "
                                + seats(client);
            });
            require(noPilot.isEmpty(), noPilot);
            // A seat list that reaches the client before its passengers (a pod re-added in another level, whose
            // passengers follow a tracker tick later): the old pilot is loaded and on no vehicle, but this pod has
            // never
            // shown it aboard, so it keeps the seat the list gives it.
            String early = context.computeOnClient(client -> {
                PodEntity fresh = TestEntities.create(PodRegistry.PROSPECTOR, ClientLight.clientLevel(client));
                fresh.setAttached(PodSeats.STATE, Versioned.of(new PodSeats.State(List.of(mockId), true)));
                Player listed =
                        Objects.requireNonNull(ClientLight.clientLevel(client).getPlayerByUUID(mockId));
                return PodSeat.showsPodStatus(fresh, listed)
                                && PodSeats.pilot(fresh).filter(mockId::equals).isPresent()
                        ? ""
                        : "a listed rider the pod has not shown aboard yet should keep its seat, seat "
                                + PodSeat.find(fresh, listed) + ", pilot " + PodSeats.pilot(fresh);
            });
            require(early.isEmpty(), early);
            context.runOnClient(client -> TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                    .setAttached(PodSeats.STATE, Versioned.of(new PodSeats.State(List.of(mockId, realId), true))));
            // #1088 stays: a listed rider the client has not loaded (its chunk still queued) keeps its seat, so the
            // client is the navigator again once the old pilot is gone from its level.
            int oldPilotId =
                    two.server().computeOnServer(server -> two.mock().player().getId());
            context.runOnClient(
                    client -> ClientLight.clientLevel(client).removeEntity(oldPilotId, Entity.RemovalReason.DISCARDED));
            String queued = context.computeOnClient(client -> {
                PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
                return PodSeat.isNavigator(pod, ClientSession.player(client))
                                && !CockpitHud.showsReadout(client)
                                && PodSeats.pilot(pod).filter(mockId::equals).isPresent()
                        ? ""
                        : "a listed pilot the client has not loaded should keep its seat, pilot " + PodSeats.pilot(pod)
                                + ": " + seats(client);
            });
            require(queued.isEmpty(), queued);
        }
    }

    /** Builds a closed stone room and puts both players in it. */
    private static void buildRoom(ServerLevel level, TwoPlayerServer two) {
        fill(level, FLOOR_Y - 1, FLOOR_Y + ROOM_HEIGHT + 1, Blocks.STONE);
        fill(level, FLOOR_Y, FLOOR_Y + ROOM_HEIGHT, Blocks.AIR, ROOM_RADIUS - 1);
        level.setBlock(new BlockPos(X, FLOOR_Y + ROOM_HEIGHT, Z), Blocks.GLOWSTONE.defaultBlockState(), 3);
        ServerPlayer real = level.getServer().getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
        real.teleportTo(level, X + 0.5, FLOOR_Y, Z + 3.5, Set.of(), 180f, 0f, true);
        two.mock().teleportTo(level, new Vec3(X + 0.5, FLOOR_Y, Z + 0.5), 0f, 0f);
    }

    /**
     * Seats the mock first and the real player second in a new Prospector with a tier {@value #TIER} scanner owned by
     * the real player. Returns the pod's id.
     */
    private static int board(ServerLevel level, TwoPlayerServer two) {
        ServerPlayer real = level.getServer().getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
        PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level);
        pod.setPos(X + 0.5, FLOOR_Y, Z + 0.5);
        pod.setFuel(100f);
        level.addFreshEntity(pod);
        require(
                two.mock().player().startRiding(pod) && real.startRiding(pod),
                "Both players should board the Prospector");
        // Since scanner tiers, only a fitted scanner draws the panel. It is fitted after boarding: a registered pod
        // admits its crew only.
        ScannerPods.fit(level.getServer(), real, pod, TIER);
        return pod.getId();
    }

    /**
     * The client's passengers, seat and synced seat list, and whether the Ribbon fits the GUI, for the seat wait's
     * failure message: {@link CockpitHud#showsReadout} needs both the pilot's seat and a Ribbon that fits.
     */
    private static String seats(Minecraft client) {
        if (!(ClientSession.player(client).getVehicle() instanceof PodEntity pod)) {
            return "the client rides no pod: " + ClientWait.describe(client);
        }
        return pod.getPassengers().size() + " passengers, the client's seat "
                + PodSeat.find(pod, ClientSession.player(client)) + ", synced seats " + pod.getAttached(PodSeats.STATE)
                + ", the Ribbon " + (CockpitHud.seated(client).isPresent() ? "fits" : "does not fit") + " the GUI "
                + client.getWindow().getGuiScaledWidth() + "x"
                + client.getWindow().getGuiScaledHeight();
    }

    private static void fill(ServerLevel level, int yFrom, int yTo, Block block) {
        fill(level, yFrom, yTo, block, ROOM_RADIUS);
    }

    private static void fill(ServerLevel level, int yFrom, int yTo, Block block, int radius) {
        for (int x = X - radius; x <= X + radius; x++) {
            for (int y = yFrom; y <= yTo; y++) {
                for (int z = Z - radius; z <= Z + radius; z++) {
                    level.setBlock(new BlockPos(x, y, z), block.defaultBlockState(), 3);
                }
            }
        }
    }

    private static void expectPixel(ScannerHudTest.HudShot shot, String what, int up, int colour) {
        int actual = shot.pixel(0, up);
        require(
                actual == (colour & RGB),
                "%s: the pixel should be %06X, it is %06X".formatted(what, colour & RGB, actual));
    }

    /** The pixels of the hull gauge's colour on the Ribbon along the top edge: the lit segments of a full hull, which only the pilot's Ribbon draws. */
    private static int hullBarPixels(ScannerHudTest.HudShot shot) {
        CockpitLook look = CockpitLook.current();
        Decal band = look.ribbon().band();
        BufferedImage image = shot.image();
        int hull = look.hullColor() & RGB;
        int left = band.left(shot.guiWidth()) * shot.scale();
        int top = band.top(shot.guiHeight()) * shot.scale();
        int count = 0;
        for (int x = left; x < left + band.width() * shot.scale(); x++) {
            for (int y = top; y < top + band.height() * shot.scale(); y++) {
                if ((image.getRGB(x, y) & RGB) == hull) {
                    count++;
                }
            }
        }
        return count;
    }
}
