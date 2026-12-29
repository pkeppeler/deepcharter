package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "tow-round-a-corner" (#2774): a tug and the wrecked Hauler on its cable stand on two sides of a
 * wall. The tug flies off along its side of the wall, and the Hauler is pulled along the other and round the end.
 * Filmed from above the wall's end.
 */
public class TowRoundACornerScenario extends EvidenceScenario {
    private static final int X = 2500;
    private static final int Z = 2500;
    private static final int FLOOR_Y = SKY_SLAB_Y;
    /** The wall runs south from {@link #Z} for this many blocks, 2 thick from {@link #X} on. */
    private static final int WALL_LENGTH = 12;

    private static final int WALL_HEIGHT = 4;
    /** Blocks past the end of the wall the tug flies. */
    private static final double PAST_THE_END = 8;

    private static final int STANDING_FRAMES = 6;
    private static final int MAX_DRIVE_TICKS = 400;

    @Override
    protected String name() {
        return "tow-round-a-corner";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            Vec3 tugAt = new Vec3(X + 2 + Chassis.TUG.width() / 2.0 + 0.02, FLOOR_Y, Z + 3);
            Vec3 wreckAt = new Vec3(X - Chassis.HAULER.width() / 2.0 - 0.05, FLOOR_Y, Z + 3.5);
            Vec3 camera = new Vec3(X - 4, FLOOR_Y + 14, Z + WALL_LENGTH + 5);
            Vec3 focus = new Vec3(X + 1, FLOOR_Y, Z + WALL_LENGTH - 0.5);
            two.server().runOnServer(server -> {
                ServerLevel level = server.overworld();
                TowStage.fill(level, X - 40, X + 40, FLOOR_Y - 2, FLOOR_Y - 1, Z - 40, Z + 45, Blocks.STONE);
                TowStage.fill(
                        level,
                        X,
                        X + 1,
                        FLOOR_Y,
                        FLOOR_Y + WALL_HEIGHT - 1,
                        Z - 20,
                        Z + WALL_LENGTH - 1,
                        Blocks.DEEPSLATE_BRICKS);
                for (int x = X - 12; x <= X + 12; x += 3) {
                    for (int z = Z - 4; z <= Z + 28; z += 3) {
                        TowStage.fill(level, x, x, FLOOR_Y + 6, FLOOR_Y + 6, z, z, Blocks.LIGHT);
                    }
                }
                TowStage.prepare(level, two, camera);
                TowStage.placePilot(level, two, tugAt);
            });
            ClientWait.arrived(context, two.server());
            ClientWait.overworldEntityTicking(context, two.server(), tugAt, wreckAt);
            UUID[][] pods = {null};
            two.server().runOnServer(server -> {
                pods[0] = TowStage.pair(server.overworld(), two, Chassis.TUG, tugAt, Chassis.HAULER, wreckAt, true);
                TowStage.film(server.overworld(), two, camera, focus);
            });
            UUID tug = pods[0][0];
            context.waitTicks(TowStage.CHAT_FADE_TICKS); // tick-wait: the join messages fade
            ClientWait.worldDrawn(context);
            tickFrames(context, STANDING_FRAMES);
            screenshot(context, "hooked-across-the-wall");
            two.server().runOnServer(server -> two.mock().setInput(Inputs.FORWARD));
            boolean shot = false;
            for (int i = 0; TowStage.where(two, tug).z < Z + WALL_LENGTH + PAST_THE_END; i++) {
                if (i > MAX_DRIVE_TICKS) {
                    throw new AssertionError("the tug stopped at " + TowStage.where(two, tug));
                }
                frame(context);
                if (!shot && TowStage.where(two, tug).z > Z + WALL_LENGTH + 3) {
                    screenshot(context, "pulled-along-the-wall");
                    shot = true;
                }
            }
            screenshot(context, "round-the-end");
            Vec3 wreck = TowStage.where(two, pods[0][1]);
            if (wreck.z < Z + WALL_LENGTH) {
                throw new AssertionError("the wreck did not come round the wall, it is at " + wreck);
            }
        }
    }
}
