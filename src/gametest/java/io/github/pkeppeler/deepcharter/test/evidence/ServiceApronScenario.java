package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonyRoad;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.pod.Chassis;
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
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "service-apron" for #1435: first a still from above of the apron with a Mole parked on its stop
 * line, to set beside mock-up A; then a Mole drives north off the west road (#1908) into the service apron, stops with
 * its nose on the brass stop line between the fuel pump, the ore processor and the repair station, holds there, and
 * backs out to the street. The stills from the mouth and at the stop show the bay's hazard-striped bollards and the
 * action bar's in-reach cue the moment the Mole comes to rest (#1880): short of the processor at the mouth, all three
 * at the stop. Driven with the pilot's keys and the chase
 * camera, in the design tour's world. ServiceApronTest asserts the same drive.
 */
public class ServiceApronScenario extends EvidenceScenario {
    private static final float NORTH = 180f;
    /** Half a Mole's width, and the gap a pilot leaves between its nose and the stop line. */
    private static final double MOLE_HALF_WIDTH = Chassis.MOLE.width() / 2.0;

    private static final double PARK_GAP = 0.05;
    /** The overhead still's eye, from the middle of the three apron terminals: south-west of them and above. */
    private static final Vec3 OVERHEAD = new Vec3(-7, 10, 7);

    private static final double EYE = 1.62;
    private static final int TICKS_PER_FRAME = 2;
    private static final int HOLD_FRAMES = 20;
    /**
     * Frames the Mole must stand still before the mouth and parked stills: past the five ticks at rest that the in-reach
     * cue waits for, well inside the three seconds the action bar shows it.
     */
    private static final int SETTLED_FRAMES = 4;

    private static final double STILL = 1e-3;
    /** Frames a leg of the drive may take before the scenario gives up on it. */
    private static final int LEG_FRAMES = 200;

    @Override
    protected String name() {
        return "service-apron";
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
            BlockPos pump = TestColony.anchor(colony, ColonyAnchor.FUEL_PUMP);
            BlockPos processor = TestColony.anchor(colony, ColonyAnchor.ORE_PROCESSOR);
            BlockPos station = TestColony.anchor(colony, ColonyAnchor.REPAIR_STATION);
            // The near face of the stop line, the row in front of the processor.
            double stopLineZ = processor.getZ() + 2;
            ColonyRoad road = singleplayer
                    .getServer()
                    .computeOnServer(server -> ColonyLayout.read(server).roads().getFirst());
            // The drive starts and ends in the middle of the west road, in front of the apron's mouth.
            Vec3 street = TestColony.roadMouth(colony, road);
            // Where a Mole parked on the stop line stands: its nose, half its width ahead of its middle, on the line.
            Vec3 parked = new Vec3(street.x, street.y, stopLineZ + MOLE_HALF_WIDTH + PARK_GAP);
            Vec3 middle = Vec3.atCenterOf(pump)
                    .add(Vec3.atCenterOf(processor))
                    .add(Vec3.atCenterOf(station))
                    .scale(1.0 / 3);

            // From above the square, south-west of the apron, as mock-up A looks at it: the three terminals round the
            // bay, its hazard bands and stop line, its bollards, and a Mole parked on the line with nobody aboard.
            int still = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = player(server);
                player.setGameMode(GameType.CREATIVE);
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                ServerLevel level = server.overworld();
                PodEntity pod = TestEntities.create(PodRegistry.POD, level);
                pod.setPos(parked);
                pod.setYRot(NORTH);
                level.addFreshEntity(pod);
                return pod.getId();
            });
            Vec3 eye = middle.add(OVERHEAD);
            teleportLooking(singleplayer, eye.subtract(0, EYE, 0), eye, middle.add(0, -1, 0));
            ClientWait.arrived(context, singleplayer.getServer());
            // The bare view, with no hand and no HUD over the apron.
            EvidencePins.handsHidden = true;
            try {
                ClientChecks.withHudHidden(context, () -> {
                    hold(context);
                    screenshot(context, "apron-from-above");
                });
            } finally {
                EvidencePins.reset();
            }
            singleplayer.getServer().runOnServer(server -> {
                podOnServer(server, still).discard();
                ServerPlayer player = player(server);
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
                player.setGameMode(GameType.SURVIVAL);
            });

            singleplayer
                    .getServer()
                    .runOnServer(server -> player(server)
                            .teleportTo(server.overworld(), street.x, street.y, street.z, Set.of(), NORTH, 0f, true));
            ClientWait.arrived(context, singleplayer.getServer());
            int podId = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel level = server.overworld();
                PodEntity pod = TestEntities.create(PodRegistry.POD, level);
                pod.setPos(street);
                pod.setYRot(NORTH);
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
            // From the apron's mouth, where the pilot decides where to stop (#1880): taken as soon as the Mole has
            // settled on the road, while the action bar shows the stop short of the processor.
            settle(context, singleplayer, podId);
            screenshot(context, "apron-mouth");
            hold(context);

            context.getInput().holdKey(options -> options.keyUp);
            drive(context, singleplayer, podId, pod -> pod.getBoundingBox().minZ <= stopLineZ, "to the stop line");
            context.getInput().releaseKey(options -> options.keyUp);
            // The still is taken as soon as the Mole has settled, while the action bar still shows the cue it gives at
            // rest (InReachCue); after the hold it has faded.
            settle(context, singleplayer, podId);
            screenshot(context, "apron-parked");
            hold(context);

            context.getInput().holdKey(options -> options.keyDown);
            drive(context, singleplayer, podId, pod -> pod.getZ() >= street.z, "back to the west road");
            context.getInput().releaseKey(options -> options.keyDown);
            hold(context);
            screenshot(context, "apron-backed-out");
        }
    }

    /** Records frames until the Mole on the server has reached the leg's end. */
    private void drive(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            int podId,
            Predicate<PodEntity> reached,
            String leg) {
        for (int i = 0; i < LEG_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
            if (singleplayer.getServer().computeOnServer(server -> reached.test(podOnServer(server, podId)))) {
                return;
            }
        }
        throw new AssertionError("the Mole did not drive " + leg + " in " + LEG_FRAMES + " frames");
    }

    /** Records frames until the Mole on the server has stood still for {@link #SETTLED_FRAMES} frames. */
    private void settle(ClientGameTestContext context, TestSingleplayerContext singleplayer, int podId) {
        Vec3 last = Vec3.ZERO;
        int still = 0;
        for (int i = 0; i < LEG_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
            Vec3 now = singleplayer
                    .getServer()
                    .computeOnServer(server -> podOnServer(server, podId).position());
            still = now.distanceToSqr(last) < STILL * STILL ? still + 1 : 0;
            last = now;
            if (still >= SETTLED_FRAMES) {
                return;
            }
        }
        throw new AssertionError("the Mole did not come to rest on the apron in " + LEG_FRAMES + " frames");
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
