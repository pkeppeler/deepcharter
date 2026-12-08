package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.PodShellClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.PodLegs;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.world.level.block.Blocks;

/** Evidence scenario "pod-drive": a bot-driven recording of a pod driving along the ground, climbing on its rotor and falling back. */
public class PodDriveScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 2;
    /**
     * The drive before the climb: 6 blocks of the 70 the pad has ahead (#1409). The climb is timed, for its height,
     * and drives on over the pad for as long.
     */
    private static final int DRIVE_FRAMES = PodLegs.frames(6, TICKS_PER_FRAME);

    private static final int CLIMB_FRAMES = 20;
    private static final int FALL_FRAMES = 15;

    @Override
    protected String name() {
        return "pod-drive";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            // Open ground far from the colony: at the world spawn the drive ran off the colony's pad and into a
            // building (#1409).
            OpenGround.prepare(context, singleplayer.getServer(), player -> true, (x, z) -> Blocks.STONE);
            PodShellClientTest.mountFirstPlayer(singleplayer.getServer());
            ClientWait.until(
                    context,
                    "the player riding a pod",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
            // The shared mount helper starts the pod damaged; the picture is of a sound pod.
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod =
                        TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
                pod.setHull(pod.maxHull());
            });
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            context.waitTicks(20);
            frame(context);

            context.getInput().holdKey(options -> options.keyUp);
            record(context, DRIVE_FRAMES);
            context.getInput().holdKey(options -> options.keyJump);
            record(context, CLIMB_FRAMES);
            screenshot(context, "pod-flying");
            context.getInput().releaseKey(options -> options.keyJump);
            context.getInput().releaseKey(options -> options.keyUp);
            record(context, FALL_FRAMES);
            screenshot(context, "pod-landed");
        }
    }

    private void record(ClientGameTestContext context, int frames) {
        for (int i = 0; i < frames; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
