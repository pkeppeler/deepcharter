package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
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
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "service-apron" for #1435: a Mole drives east off the west street into the service apron, stops
 * with its nose on the brass stop line between the fuel pump, the ore processor and the repair station, holds there,
 * and backs out to the street. Driven with the pilot's keys and the chase camera, in the design tour's world.
 * ServiceApronTest asserts the same drive.
 */
public class ServiceApronScenario extends EvidenceScenario {
    /** Blocks west of the pad's centre where the drive starts and ends: the middle of the west street. */
    private static final double STREET_X = -13.0;

    private static final float EAST = -90f;
    private static final int TICKS_PER_FRAME = 2;
    private static final int HOLD_FRAMES = 20;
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
            BlockPos centre = colony.center();
            BlockPos pump = TestColony.anchor(colony, ColonyAnchor.FUEL_PUMP);
            BlockPos processor = TestColony.anchor(colony, ColonyAnchor.ORE_PROCESSOR);
            BlockPos station = TestColony.anchor(colony, ColonyAnchor.REPAIR_STATION);
            double laneZ = (pump.getZ() + station.getZ() + 1) / 2.0;
            double stopLineX = processor.getX() - 1;
            Vec3 street = new Vec3(centre.getX() + STREET_X, centre.getY() + 1, laneZ);

            singleplayer
                    .getServer()
                    .runOnServer(server -> player(server)
                            .teleportTo(server.overworld(), street.x, street.y, street.z, Set.of(), EAST, 0f, true));
            ClientWait.arrived(context, singleplayer.getServer());
            int podId = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel level = server.overworld();
                PodEntity pod = TestEntities.create(PodRegistry.POD, level);
                pod.setPos(street);
                pod.setYRot(EAST);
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

            context.getInput().holdKey(options -> options.keyUp);
            drive(context, singleplayer, podId, pod -> pod.getBoundingBox().maxX >= stopLineX, "to the stop line");
            context.getInput().releaseKey(options -> options.keyUp);
            hold(context);
            screenshot(context, "apron-parked");

            context.getInput().holdKey(options -> options.keyDown);
            drive(context, singleplayer, podId, pod -> pod.getX() <= street.x, "back to the west street");
            context.getInput().releaseKey(options -> options.keyDown);
            hold(context);
            screenshot(context, "apron-backed-out");
        }
    }

    private interface Reached {
        boolean test(PodEntity pod);
    }

    /** Records frames until the Mole on the server has reached the leg's end. */
    private void drive(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            int podId,
            Reached reached,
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
