package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "tug-by-the-wall" (#2774): a rescue tug takes a wrecked Hauler along a tunnel and up a shaft, both
 * 4 blocks wide so that the wreck just fits, cut open on the west side behind an invisible wall. The tug flies by the
 * east wall all the way and climbs in the corner; the wreck slides along and comes out of the top behind it. Then the
 * real player climbs a shaft that only their tug fits, and reads that the tow is stuck.
 */
public class TugByTheWallScenario extends EvidenceScenario {
    private static final int X = 2300;
    private static final int Z = 2300;
    private static final int FLOOR_Y = SKY_SLAB_Y;
    private static final int BORE = 4;
    private static final int ROCK_HEIGHT = 16;
    private static final int TUNNEL_LENGTH = 16;
    /** The rock with the narrow shaft, this far east. */
    private static final int NARROW_X = X + 60;

    private static final int STANDING_FRAMES = 8;
    private static final int MAX_DRIVE_TICKS = 400;
    private static final int MAX_CLIMB_TICKS = 600;
    /** Blocks over the rock the tug climbs to: the wreck then hangs in the open. */
    private static final int ABOVE_THE_ROCK = 14;

    private static final double CAMERA_WEST = 17;
    private static final double AIM_BELOW = 3;

    @Override
    protected String name() {
        return "tug-by-the-wall";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            UUID[][] pods = {null};
            // By the east wall, a hair off it.
            double byTheWall = X + BORE - Chassis.TUG.width() / 2.0 - 0.02;
            Vec3 tugAt = new Vec3(byTheWall, FLOOR_Y, Z + 6);
            Vec3 wreckAt = new Vec3(X + BORE / 2.0, FLOOR_Y, Z + BORE / 2.0);
            two.server().runOnServer(server -> {
                ServerLevel level = server.overworld();
                stage(level);
                TowStage.prepare(level, two, new Vec3(X - CAMERA_WEST, FLOOR_Y + 3, Z + 8));
                TowStage.placePilot(level, two, tugAt);
            });
            ClientWait.arrived(context, two.server());
            ClientWait.overworldEntityTicking(context, two.server(), tugAt, wreckAt);
            two.server()
                    .runOnServer(server -> pods[0] =
                            TowStage.pair(server.overworld(), two, Chassis.TUG, tugAt, Chassis.HAULER, wreckAt, true));
            UUID tug = pods[0][0];
            UUID wreck = pods[0][1];
            aim(two, tug);
            context.waitTicks(TowStage.CHAT_FADE_TICKS); // tick-wait: the join messages fade
            ClientWait.worldDrawn(context);
            for (int i = 0; i < STANDING_FRAMES; i++) {
                look(context, two, tug);
            }
            screenshot(context, "the-tug-by-the-wall-before-the-wreck");
            two.server().runOnServer(server -> two.mock().setInput(Inputs.FORWARD));
            film(context, two, tug, MAX_DRIVE_TICKS, at -> at.z > Z + TUNNEL_LENGTH - 0.6);
            screenshot(context, "at-the-foot-of-the-shaft");
            two.server().runOnServer(server -> two.mock().setInput(Inputs.JUMP));
            film(context, two, tug, MAX_CLIMB_TICKS, at -> at.y > FLOOR_Y + ROCK_HEIGHT - 3);
            screenshot(context, "the-wreck-comes-up-the-shaft");
            film(context, two, tug, MAX_CLIMB_TICKS, at -> at.y > FLOOR_Y + ROCK_HEIGHT + ABOVE_THE_ROCK);
            screenshot(context, "the-wreck-out-of-the-shaft");
            Vec3 up = TowStage.where(two, wreck);
            if (up.y < FLOOR_Y + ROCK_HEIGHT) {
                throw new AssertionError("the wreck is not out of the shaft, it is at " + up);
            }
            two.server().runOnServer(server -> two.mock().releaseInput());
            stuck(context, two);
        }
    }

    /** The real player takes a tug up a shaft too narrow for its tow. */
    private void stuck(ClientGameTestContext context, TwoPlayerServer two) {
        Vec3 foot = new Vec3(NARROW_X + 2.5, FLOOR_Y, Z + 10);
        two.server()
                .runOnServer(server -> TowStage.watcher(server.overworld(), two)
                        .teleportTo(server.overworld(), foot.x, foot.y, foot.z, Set.of(), 0f, 0f, true));
        ClientWait.arrived(context, two.server());
        two.server().runOnServer(server -> {
            ServerLevel level = server.overworld();
            ServerPlayer player = TowStage.watcher(level, two);
            player.setGameMode(GameType.SURVIVAL);
            PodEntity tug = TowStage.spawn(level, Chassis.TUG, foot, "TUG");
            PodEntity wreck = TowStage.spawn(level, Chassis.HAULER, foot.add(0, 0, -7), "WRECK");
            wreck.damageHull(wreck.maxHull());
            tug.setFuel(100f);
            PodTowing.attach(tug, wreck);
            if (!player.startRiding(tug)) {
                throw new AssertionError("the player could not mount the tug");
            }
        });
        ClientWait.until(
                context, "the player in the tug", client -> client.player != null && client.player.isPassenger());
        ClientWait.worldDrawn(context);
        context.getInput().holdKey(options -> options.keyJump);
        ClientWait.until(
                context,
                "the line of the stuck tow",
                () -> two.server().computeOnServer(server -> {
                    PodEntity tug = TestEntities.vehicle(TowStage.watcher(server.overworld(), two), PodEntity.class);
                    return tug.getY() > FLOOR_Y + 5;
                }),
                () -> "the tug did not climb");
        context.waitTicks(4); // tick-wait: the line reaches the client
        screenshot(context, "the-pilot-reads-that-the-tow-is-stuck");
        context.getInput().releaseKey(options -> options.keyJump);
    }

    private static void stage(ServerLevel level) {
        int top = FLOOR_Y + ROCK_HEIGHT;
        TowStage.fill(level, X - 40, X + 30, FLOOR_Y - 4, FLOOR_Y - 1, Z - 40, Z + 60, Blocks.STONE);
        TowStage.fill(level, X + 22, X + 23, FLOOR_Y, FLOOR_Y + 50, Z - 40, Z + 60, Blocks.STONE);
        TowStage.fill(level, X, X + BORE + 1, FLOOR_Y, top, Z - 1, Z + TUNNEL_LENGTH, Blocks.STONE);
        // Solid and invisible, so the camera west of it sees into the tunnel and the shaft.
        TowStage.fill(level, X - 1, X - 1, FLOOR_Y, top, Z - 1, Z + TUNNEL_LENGTH, Blocks.BARRIER);
        TowStage.fill(level, X, X + BORE - 1, FLOOR_Y, FLOOR_Y + BORE - 1, Z, Z + TUNNEL_LENGTH - 1, Blocks.AIR);
        TowStage.fill(
                level, X, X + BORE - 1, FLOOR_Y, top, Z + TUNNEL_LENGTH - BORE, Z + TUNNEL_LENGTH - 1, Blocks.AIR);
        // Unseen lamps on the camera's side of the cut, over its whole height and that of the climb.
        for (int y = FLOOR_Y + 1; y < top + ABOVE_THE_ROCK + 4; y += 5) {
            for (int z = Z + 1; z < Z + TUNNEL_LENGTH + 4; z += 5) {
                TowStage.fill(level, X - 3, X - 3, y, y, z, z, Blocks.LIGHT);
            }
        }
        TowStage.fill(level, NARROW_X, NARROW_X + 5, FLOOR_Y - 1, FLOOR_Y + 30, Z, Z + 13, Blocks.STONE);
        TowStage.fill(level, NARROW_X + 1, NARROW_X + 4, FLOOR_Y, FLOOR_Y + 3, Z + 1, Z + 12, Blocks.AIR);
        TowStage.fill(level, NARROW_X + 2, NARROW_X + 2, FLOOR_Y + 4, FLOOR_Y + 30, Z + 9, Z + 10, Blocks.AIR);
    }

    /** Films until the tug is where {@code there} says. */
    private void film(ClientGameTestContext context, TwoPlayerServer two, UUID tug, int ticks, Predicate<Vec3> there) {
        for (int i = 0; !there.test(TowStage.where(two, tug)); i++) {
            if (i > ticks) {
                throw new AssertionError("the tug stopped at " + TowStage.where(two, tug));
            }
            look(context, two, tug);
        }
    }

    private void look(ClientGameTestContext context, TwoPlayerServer two, UUID tug) {
        aim(two, tug);
        context.runOnClient(client -> client.gui.toastManager().clear());
        frame(context);
    }

    private static void aim(TwoPlayerServer two, UUID tug) {
        two.server().runOnServer(server -> {
            Vec3 at = TestEntities.require(server.overworld(), tug).position();
            Vec3 focus = new Vec3(X + 2, Math.max(FLOOR_Y + 4, at.y - AIM_BELOW), Z + 9);
            TowStage.film(server.overworld(), two, focus.add(-CAMERA_WEST, 0, 0), focus);
        });
    }
}
