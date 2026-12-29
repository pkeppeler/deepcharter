package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "tow-stays-put" (#2781): a tug is hooked to a wrecked Hauler that stands in a closed room, one
 * block of rock between them, and nothing moves. The wall is opened, and the tug takes the wreck along a drift of its
 * own width and up a shaft. The rock is cut open on the west side behind an invisible wall.
 */
public class TowStaysPutScenario extends EvidenceScenario {
    private static final int X = 2500;
    private static final int Z = 2300;
    private static final int FLOOR_Y = SKY_SLAB_Y;
    private static final int BORE = 4;
    /** The first block south of the closed room: its wall. */
    private static final int WALL_Z = Z + 5;

    private static final int END_Z = WALL_Z + 20;
    private static final int ROCK_HEIGHT = 14;
    private static final int STANDING_FRAMES = 12;
    private static final int MAX_LEG_TICKS = 500;
    /** Blocks over the rock the tug climbs to: the wreck then hangs in the open. */
    private static final int ABOVE_THE_ROCK = 13;

    private static final double CAMERA_WEST = 16;

    @Override
    protected String name() {
        return "tow-stays-put";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            UUID[][] pods = {null};
            Vec3 wreckAt = new Vec3(X + BORE / 2.0, FLOOR_Y, Z + 2.5);
            Vec3 tugAt = wreckAt.add(0, 0, 7);
            two.server().runOnServer(server -> {
                ServerLevel level = server.overworld();
                stage(level);
                TowStage.prepare(level, two, new Vec3(X - CAMERA_WEST, FLOOR_Y + 3, Z + 6));
                TowStage.placePilot(level, two, tugAt);
            });
            ClientWait.arrived(context, two.server());
            ClientWait.overworldEntityTicking(context, two.server(), tugAt, wreckAt);
            two.server().runOnServer(server -> {
                pods[0] = TowStage.pair(server.overworld(), two, Chassis.TUG, tugAt, Chassis.HAULER, wreckAt, true);
                PodTowing.detach(pod(two, pods[0][1]));
            });
            UUID tug = pods[0][0];
            UUID wreck = pods[0][1];
            aim(two, tug);
            context.waitTicks(TowStage.CHAT_FADE_TICKS); // tick-wait: the join messages fade
            ClientWait.worldDrawn(context);
            stand(context, two, tug);
            screenshot(context, "before-the-hook");
            Vec3 stood = TowStage.where(two, wreck);
            two.server().runOnServer(server -> PodTowing.attach(pod(two, tug), pod(two, wreck)));
            stand(context, two, tug);
            screenshot(context, "hooked-and-nothing-moved");
            double moved = TowStage.where(two, wreck).distanceTo(stood);
            if (moved > 0.01) {
                throw new AssertionError("hooking the cable moved the wreck " + moved + " blocks");
            }
            two.server().runOnServer(server -> {
                TowStage.fill(
                        server.overworld(), X, X + BORE - 1, FLOOR_Y, FLOOR_Y + BORE - 1, WALL_Z, WALL_Z, Blocks.AIR);
                two.mock().setInput(Inputs.FORWARD);
            });
            film(context, two, tug, at -> at.z > WALL_Z + 12);
            screenshot(context, "along-the-drift");
            film(context, two, tug, at -> at.z > END_Z - BORE / 2.0 - 0.3);
            two.server().runOnServer(server -> two.mock().setInput(Inputs.JUMP));
            film(context, two, tug, at -> at.y > FLOOR_Y + ROCK_HEIGHT - 2);
            screenshot(context, "round-the-bend-and-up");
            film(context, two, tug, at -> at.y > FLOOR_Y + ROCK_HEIGHT + ABOVE_THE_ROCK);
            screenshot(context, "out-of-the-shaft");
            Vec3 up = TowStage.where(two, wreck);
            if (up.y < FLOOR_Y + ROCK_HEIGHT) {
                throw new AssertionError("the wreck is not out of the shaft, it is at " + up);
            }
        }
    }

    private static PodEntity pod(TwoPlayerServer two, UUID id) {
        return (PodEntity) TestEntities.require(two.mock().player().level(), id);
    }

    private static void stage(ServerLevel level) {
        int top = FLOOR_Y + ROCK_HEIGHT;
        TowStage.fill(level, X - 30, X + 20, FLOOR_Y - 4, FLOOR_Y - 1, Z - 20, END_Z + 20, Blocks.STONE);
        TowStage.fill(level, X + 14, X + 15, FLOOR_Y, FLOOR_Y + 40, Z - 20, END_Z + 20, Blocks.STONE);
        TowStage.fill(level, X, X + BORE + 1, FLOOR_Y, top - 1, Z - 1, END_Z, Blocks.STONE);
        // Solid and invisible, so the camera west of it sees into the room, the drift and the shaft.
        TowStage.fill(level, X - 1, X - 1, FLOOR_Y, top - 1, Z - 1, END_Z, Blocks.BARRIER);
        TowStage.fill(level, X, X + BORE - 1, FLOOR_Y, FLOOR_Y + BORE - 1, Z, WALL_Z - 1, Blocks.AIR);
        TowStage.fill(level, X, X + BORE - 1, FLOOR_Y, FLOOR_Y + BORE - 1, WALL_Z + 1, END_Z - 1, Blocks.AIR);
        TowStage.fill(level, X, X + BORE - 1, FLOOR_Y, top - 1, END_Z - BORE, END_Z - 1, Blocks.AIR);
        // Unseen lamps on the camera's side of the cut, over its whole height and that of the climb.
        for (int y = FLOOR_Y + 1; y < top + ABOVE_THE_ROCK + 4; y += 5) {
            for (int z = Z + 1; z < END_Z + 4; z += 5) {
                TowStage.fill(level, X - 3, X - 3, y, y, z, z, Blocks.LIGHT);
            }
        }
    }

    private void stand(ClientGameTestContext context, TwoPlayerServer two, UUID tug) {
        for (int i = 0; i < STANDING_FRAMES; i++) {
            look(context, two, tug);
        }
    }

    /** Films until the tug is where {@code there} says. */
    private void film(ClientGameTestContext context, TwoPlayerServer two, UUID tug, Predicate<Vec3> there) {
        for (int i = 0; !there.test(TowStage.where(two, tug)); i++) {
            if (i > MAX_LEG_TICKS) {
                throw new AssertionError("the tug stopped at " + TowStage.where(two, tug));
            }
            look(context, two, tug);
        }
    }

    private void look(ClientGameTestContext context, TwoPlayerServer two, UUID tug) {
        aim(two, tug);
        context.runOnClient(client -> client.gui.toastManager().clear());
        // Two frames a tick, so that the bend is slow enough to see.
        framesWithinTicks(context, 1, 2);
    }

    private static void aim(TwoPlayerServer two, UUID tug) {
        two.server().runOnServer(server -> {
            Vec3 at = TestEntities.require(server.overworld(), tug).position();
            Vec3 focus = new Vec3(X + 2, Math.max(FLOOR_Y + 3, at.y - 3), Math.max(Z + 6, at.z - 4));
            TowStage.film(server.overworld(), two, focus.add(-CAMERA_WEST, 0, 0), focus);
        });
    }
}
