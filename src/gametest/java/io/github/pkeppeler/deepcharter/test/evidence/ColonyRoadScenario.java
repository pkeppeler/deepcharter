package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonyRoad;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "colony-road" for #1908, in the design tour's world: stills of the town as the West gate lays it
 * out (the square's north-west corner the apron gave back, from the views of the round 2 mock-ups' "today" stills, then
 * the apron off the west road, the dig yard, the gate, the road out over the graded ring and a pilot coming home along
 * it), then a Mole that drives from the apron's mouth west along the road, through the gate and out along the full
 * paving until it ends or the graded ground rises a block (a pod has no step-up), with the pilot's keys and the chase
 * camera. The stills are lit with night vision so the road reads under
 * the held night sky; the drive is not. ColonyRoadTest asserts the same drive.
 */
public class ColonyRoadScenario extends EvidenceScenario {
    private static final float WEST = 90f;
    private static final double EYE = 1.62;
    private static final int TICKS_PER_FRAME = 2;
    private static final int HOLD_FRAMES = 15;
    /** Frames the drive may take before the scenario gives up on it. */
    private static final int DRIVE_FRAMES = 800;
    /** Frames without a block of progress west after which the Mole counts as stopped against a rise. */
    private static final int STALL_FRAMES = 20;
    /** Blocks west a frame must gain to count as progress. */
    private static final double STILL = 0.02;
    /** Ticks a still waits after the camera arrives, for the software renderer to draw the chunks. */
    private static final int SETTLE_TICKS = 60;

    @Override
    protected String name() {
        return "colony-road";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            EvidenceWorld.pin(context, singleplayer);
            ColonySite.Placed colony = singleplayer
                    .getServer()
                    .computeOnServer(server ->
                            Colony.placed(server).orElseThrow(() -> new AssertionError("the colony was not built")));
            ColonyRoad road = singleplayer
                    .getServer()
                    .computeOnServer(server -> ColonyLayout.read(server).roads().getFirst());
            BlockPos centre = colony.center();
            Vec3 mid = Vec3.atBottomCenterOf(centre).add(0, 1, 0);
            BlockPos pump = TestColony.anchor(colony, ColonyAnchor.FUEL_PUMP);
            BlockPos station = TestColony.anchor(colony, ColonyAnchor.REPAIR_STATION);
            int pad = ColonyTuning.DEFAULT.padSize();
            double laneX = (pump.getX() + station.getX() + 1) / 2.0;
            double roadZ = centre.getZ() + (road.low() + road.high() + 1) / 2.0;
            Vec3 park = new Vec3(laneX, mid.y, pump.getZ() + 0.5);
            Vec3 gate = new Vec3(centre.getX() + road.x(pad, 0, 0) + 0.5, mid.y, roadZ);

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = player(server);
                player.setGameMode(GameType.SPECTATOR);
                player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 1_000_000, 0, false, false));
            });
            EvidencePins.handsHidden = true;
            try {
                ClientChecks.withHudHidden(context, () -> {
                    // The round 2 mock-ups' "today" views, for before and after: the square's north-west corner.
                    still(context, singleplayer, mid.add(-13, 1.9, -6.5), mid.add(-3.5, 0.5, -6.5), "square-corner");
                    still(context, singleplayer, mid.add(-12, 10, 5), mid.add(-3, 0, -7), "square-corner-34");
                    // The apron from the road at its mouth, and from over the town with the road leaving past it.
                    still(context, singleplayer, park.add(0, 2.2, 8), park.add(0, -0.5, 0), "apron");
                    still(context, singleplayer, park.add(14, 22, 20), park.add(-10, -1, 0), "apron-and-road");
                    // The dig yard beside it, bare, a lamp on each corner.
                    still(context, singleplayer, park.add(-11, 12, 12), park.add(-11, -1, -4), "dig-yard");
                    // The gate, from the road just outside it, and a pilot coming home 34 blocks out.
                    Vec3 near = surface(singleplayer, gate.add(-6, 0, 0));
                    still(context, singleplayer, near.add(0, 1.9, 0), park.add(0, 0.5, 0), "gate");
                    Vec3 far = surface(singleplayer, gate.add(-34, 0, 0));
                    still(context, singleplayer, far.add(0, 1.9, 0), park.add(0, 0.5, 0), "coming-home");
                    still(context, singleplayer, gate.add(-30, 26, 14), gate.add(-40, 0, 0), "road-over-the-ring");
                });
            } finally {
                EvidencePins.reset();
            }
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = player(server);
                player.removeEffect(MobEffects.NIGHT_VISION);
                player.setGameMode(GameType.SURVIVAL);
            });

            // The drive: from the road at the apron's mouth, west through the gate to the end of the full paving.
            Vec3 start = new Vec3(laneX, mid.y, roadZ);
            double end = centre.getX() + road.x(pad, road.full(), 0) + 0.5;
            singleplayer
                    .getServer()
                    .runOnServer(server -> player(server)
                            .teleportTo(server.overworld(), start.x, start.y, start.z, Set.of(), WEST, 0f, true));
            ClientWait.arrived(context, singleplayer.getServer());
            int podId = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel level = server.overworld();
                PodEntity pod = TestEntities.create(PodRegistry.POD, level);
                pod.setPos(start);
                pod.setYRot(WEST);
                level.addFreshEntity(pod);
                if (!player(server).startRiding(pod, true, false)) {
                    throw new AssertionError("the player could not board the Mole");
                }
                return pod.getId();
            });
            ClientWait.until(
                    context,
                    "the player riding the Mole",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            hold(context);
            screenshot(context, "drive-start");
            context.getInput().holdKey(options -> options.keyUp);
            // A pod has no step-up: where the graded ring rises a block, the Mole stops against it, and a pilot lifts
            // over
            // with the rotor, as anywhere on the plain. The drive ends at the end of the full paving or at the first
            // rise.
            double gateX = gate.x;
            double[] last = {start.x};
            int stalled = 0;
            boolean reached = false;
            for (int i = 0; i < DRIVE_FRAMES && !reached && stalled < STALL_FRAMES; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
                double x = singleplayer
                        .getServer()
                        .computeOnServer(server -> podOnServer(server, podId).getX());
                reached = x <= end;
                stalled = x < last[0] - STILL ? 0 : stalled + 1;
                last[0] = Math.min(last[0], x);
            }
            context.getInput().releaseKey(options -> options.keyUp);
            if (last[0] > gateX) {
                throw new AssertionError("the Mole stopped at x " + last[0] + " before the gate at " + gateX);
            }
            hold(context);
            screenshot(context, "drive-out-of-town");
        }
    }

    private void still(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 eye, Vec3 target, String name) {
        teleportLooking(singleplayer, eye.subtract(0, EYE, 0), eye, target);
        ClientWait.arrived(context, singleplayer.getServer());
        context.waitTicks(SETTLE_TICKS);
        screenshot(context, name);
    }

    private static Vec3 surface(TestSingleplayerContext singleplayer, Vec3 at) {
        int y = singleplayer
                .getServer()
                .computeOnServer(server -> server.overworld()
                        .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(at.x), (int)
                                Math.floor(at.z)));
        return new Vec3(at.x, y, at.z);
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
