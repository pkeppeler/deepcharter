package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonyRoad;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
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
 * it, and the road cut through the hill west of the town, #1915), then a Mole with its lamps on that drives from the apron's mouth west
 * along the road, through the gate, through the cut and out onto the open plain where the ground meets the road, until
 * the plain's own relief rises a block in front of it (a pod has no step-up), with the pilot's keys and the chase
 * camera. It fails unless the Mole gets to the end of the ground the colony levelled and past the road's last plate.
 * Last, from the plain at night, a still back into the cut's mouth. The stills before the drive are lit with night
 * vision so the road reads under the held night sky; the drive and that last still are not. ColonyRoadTest
 * drives the same road on the flat test world and through a cut on ground it makes.
 */
public class ColonyRoadScenario extends EvidenceScenario {
    private static final float WEST = 90f;
    private static final float NORTH = 180f;
    private static final double EYE = 1.62;
    private static final int TICKS_PER_FRAME = 2;
    private static final int HOLD_FRAMES = 15;
    /** Frames the drive may take before the scenario gives up on it: about 300 blocks. */
    private static final int DRIVE_FRAMES = 1_200;
    /** Ticks a frame of the drive takes: the drive is long, so it is recorded at half the stills' rate. */
    private static final int DRIVE_TICKS_PER_FRAME = 4;
    /** Frames without a block of progress west after which the Mole counts as stopped against a rise. */
    private static final int STALL_FRAMES = 20;
    /** Blocks west a frame must gain to count as progress. */
    private static final double STILL = 0.02;
    /** Blocks west of the gate where the drive takes its night still inside the cut. */
    private static final int IN_CUT = 120;
    /** Blocks west of the gate of the eye for the still back into the cut's mouth: on the plain past the hill. */
    private static final int MOUTH_EYE = 268;
    /** Blocks west of the gate that still looks at: where the hill comes down to the plain. */
    private static final int MOUTH_TARGET = 228;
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
            int pad = ColonyTuning.DEFAULT.padSize();
            Vec3 start = TestColony.roadMouth(colony, road);
            Vec3 park = new Vec3(start.x, mid.y, pump.getZ() + 0.5);
            Vec3 gate = new Vec3(centre.getX() + road.x(pad, 0, 0) + 0.5, mid.y, start.z);

            // The rises and drops of the ground along the road's middle, for the PR: a pod has no step-up.
            singleplayer.getServer().runOnServer(server -> logLedges(server.overworld(), centre, road, pad));
            singleplayer.getServer().runOnServer(server -> player(server).setGameMode(GameType.SPECTATOR));
            EvidencePins.handsHidden = true;
            try {
                ClientChecks.withHudHidden(context, () -> stills(context, singleplayer, colony, mid, park, gate));
            } finally {
                EvidencePins.reset();
            }
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = player(server);
                player.removeEffect(MobEffects.NIGHT_VISION);
                player.setGameMode(GameType.SURVIVAL);
            });

            // The drive: from the road at the apron's mouth, west through the gate and the cut onto the plain.
            int levelled =
                    singleplayer.getServer().computeOnServer(server -> levelRun(server.overworld(), centre, road, pad));
            double end = centre.getX() + road.x(pad, levelled, 0) + 0.5;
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
                // Its lamps, as a pilot drives at night: a lights part on a pod of the player's charter.
                Charters.found(server, player(server).getUUID(), "Road Charter");
                CharterId charter = Charters.charterOfOrThrow(
                                server, player(server).getUUID())
                        .orElseThrow()
                        .id();
                PodComponents.register(pod, charter);
                PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.LIGHTS, 2, charter));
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
            // A pod has no step-up: the cut holds the road level until the ground meets it, and past that the plain's
            // own relief stops the Mole where it first rises a block, as anywhere on the plain.
            double[] last = {start.x};
            int stalled = 0;
            boolean reached = false;
            boolean inCut = false;
            for (int i = 0; i < DRIVE_FRAMES && !reached && stalled < STALL_FRAMES; i++) {
                context.waitTicks(DRIVE_TICKS_PER_FRAME);
                frame(context);
                double x = singleplayer
                        .getServer()
                        .computeOnServer(server -> podOnServer(server, podId).getX());
                if (!inCut && x <= gate.x - IN_CUT) {
                    // Inside the cut at night, as the pilot sees it from the chase camera with the pod's lamps on.
                    inCut = true;
                    screenshot(context, "in-the-cut-night");
                }
                reached = x <= end;
                stalled = x < last[0] - STILL ? 0 : stalled + 1;
                last[0] = Math.min(last[0], x);
            }
            context.getInput().releaseKey(options -> options.keyUp);
            double roadEnd = centre.getX() + road.x(pad, road.length(), 0) + 0.5;
            DeepCharter.LOGGER.info(
                    "colony-road: the road holds the pad's level {} blocks out; the Mole stopped {} blocks out",
                    levelled,
                    (int) (gate.x - last[0]));
            if (last[0] > end + 2 || last[0] > roadEnd) {
                throw new AssertionError("the Mole stopped at x " + last[0] + ", short of the plain: the level road"
                        + " ends at " + end + " and the road's last plate lies at " + roadEnd);
            }
            hold(context);
            screenshot(context, "drive-out-of-town");
            // From the plain at night, looking back east into the cut's mouth, the Mole parked in it with its lamps on.
            // A fixed place, so the same view of main's hill is the before.
            singleplayer.getServer().runOnServer(server -> {
                player(server).stopRiding();
                player(server).setGameMode(GameType.SPECTATOR);
            });
            Vec3 plain = surface(singleplayer, gate.add(-MOUTH_EYE, 0, 0));
            still(
                    context,
                    singleplayer,
                    plain.add(0, 2.5, 0),
                    new Vec3(gate.x - MOUTH_TARGET, mid.y + 1.5, gate.z),
                    "cut-mouth-night");
        }
    }

    /** The stills: the road at night first, then the rest lit with night vision so the road reads. */
    private void stills(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ColonySite.Placed colony,
            Vec3 mid,
            Vec3 park,
            Vec3 gate) {
        // The road at night, as a pilot sees it 40 blocks out with no night vision.
        Vec3 night = surface(singleplayer, gate.add(-40, 0, 0));
        still(context, singleplayer, night.add(0, 1.9, 0), gate.add(0, 0.5, 0), "night-from-40");
        singleplayer.getServer().runOnServer(server -> nightVision(player(server)));
        // The round 2 mock-ups' "today" views, for before and after: the square's north-west corner.
        still(context, singleplayer, mid.add(-13, 1.9, -6.5), mid.add(-3.5, 0.5, -6.5), "square-corner");
        still(context, singleplayer, mid.add(-12, 10, 5), mid.add(-3, 0, -7), "square-corner-34");
        // The apron from the road at its mouth, and from over the town with the road leaving past it.
        still(context, singleplayer, park.add(0, 2.2, 8), park.add(0, -0.5, 0), "apron");
        still(context, singleplayer, park.add(14, 22, 20), park.add(-10, -1, 0), "apron-and-road");
        // A Mole parked on the stop line, from the road in the apron's mouth: the line and the terminals round it.
        int parked = singleplayer.getServer().computeOnServer(server -> parkAMole(server, colony));
        still(context, singleplayer, park.add(0, 3.4, 6.5), park.add(0, 0.6, -2.2), "apron-parked");
        singleplayer
                .getServer()
                .runOnServer(server -> podOnServer(server, parked).discard());
        // The dig yard beside it, bare, its hazard band and lamps; then from the road, all four corners.
        still(context, singleplayer, park.add(-11, 12, 12), park.add(-11, -1, -4), "dig-yard");
        Vec3 yard = mid.add(-33.5, 0, -18.5);
        still(context, singleplayer, yard.add(0, 15, 17), yard.add(0, -1, -1), "dig-yard-corners");
        // The gate, from the road just outside it, and a pilot coming home 34 blocks out.
        Vec3 near = surface(singleplayer, gate.add(-6, 0, 0));
        still(context, singleplayer, near.add(0, 1.9, 0), park.add(0, 0.5, 0), "gate");
        Vec3 far = surface(singleplayer, gate.add(-34, 0, 0));
        still(context, singleplayer, far.add(0, 1.9, 0), park.add(0, 0.5, 0), "coming-home");
        still(context, singleplayer, gate.add(-30, 26, 14), gate.add(-40, 0, 0), "road-over-the-ring");
        // The cut through the hill west of the town (#1915), from over its north bank, and from the road inside it.
        still(context, singleplayer, gate.add(-100, 34, -34), gate.add(-150, 2, 0), "road-cut");
        Vec3 inCut = surface(singleplayer, gate.add(-120, 0, 0));
        still(context, singleplayer, inCut.add(0, 1.9, 0), inCut.add(-30, 1.9, 0), "in-the-cut");
    }

    private static void nightVision(ServerPlayer player) {
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 1_000_000, 0, false, false));
    }

    /** A Mole parked on the apron's stop line, nose north to the processor, with nobody aboard; its id. */
    private static int parkAMole(MinecraftServer server, ColonySite.Placed colony) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
        pod.setPos(TestColony.apronPark(colony));
        pod.setYRot(NORTH);
        server.overworld().addFreshEntity(pod);
        return pod.getId();
    }

    /**
     * How many columns past the pad's edge the ground along the road's middle holds the pad's level without a break:
     * the road the Mole can drive, through the cut and onto the plain up to its first rise or drop.
     */
    private static int levelRun(ServerLevel level, BlockPos centre, ColonyRoad road, int pad) {
        int at = (road.low() + road.high()) / 2;
        int beyond = 0;
        while (beyond < ColonyTuning.DEFAULT.roadCutLength() + ColonyTuning.DEFAULT.roadCutMeet()) {
            int x = centre.getX() + road.x(pad, beyond + 1, at);
            int z = centre.getZ() + road.z(pad, beyond + 1, at);
            // The cut's far end lies out of view: its chunk is loaded to be read.
            level.getChunk(x >> 4, z >> 4);
            if (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) != centre.getY() + 1) {
                break;
            }
            beyond++;
        }
        return beyond;
    }

    /** Logs at how many columns the ground along the road's middle rises and drops, from the gate out. */
    private static void logLedges(ServerLevel level, BlockPos centre, ColonyRoad road, int pad) {
        int at = (road.low() + road.high()) / 2;
        int rises = 0;
        int drops = 0;
        int firstRise = -1;
        int last = Integer.MIN_VALUE;
        for (int beyond = 0; beyond <= road.length(); beyond++) {
            int x = centre.getX() + road.x(pad, beyond, at);
            int z = centre.getZ() + road.z(pad, beyond, at);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (last != Integer.MIN_VALUE && y > last) {
                rises++;
                firstRise = firstRise < 0 ? beyond : firstRise;
            } else if (last != Integer.MIN_VALUE && y < last) {
                drops++;
            }
            last = y;
        }
        DeepCharter.LOGGER.info(
                "colony-road: {} blocks out along the road's middle, the ground rises at {} columns and drops at {}; the first rise is {} out",
                road.length(),
                rises,
                drops,
                firstRise);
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
