package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "hush-shaft" for #920: the Hush's skin and the shafts of a crew. A shaft bored down through a
 * basalt column, past the height the skin hangs at, shows none of it; one bored through the roof of the Quiet's open
 * cavern comes down on it, and passes through.
 */
public class HushShaftScenario extends EvidenceScenario {
    private static final int LIGHT_RADIUS = 8;
    /** Blocks each way from the shrine that a place is looked for. */
    private static final int SEARCH = 200;
    /** Blocks of rock on every side of the closed shaft. */
    private static final int ROCK = 3;

    private double rest;

    @Override
    protected String name() {
        return "hush-shaft";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            awaitWorld(context);
            Vec3 middle = game.getServer().computeOnServer(HushScenario::shrine);
            rest = game.getServer()
                    .computeOnServer(server -> HushShape.restHeight(TestLayers.band(server, HushShape.LAYER)));
            BlockPos closed = game.getServer().computeOnServer(server -> column(server, middle, true));
            BlockPos open = game.getServer().computeOnServer(server -> column(server, middle, false));
            context.runOnClient(client -> ObjectiveHud.toggle());
            // It hangs in the shaft as a pod does.
            game.getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SPECTATOR));
            shaft(context, game, closed, "hush-shaft-1-in-solid-rock");
            shaft(context, game, open, "hush-shaft-2-through-the-roof");
            stand(context, game, open, skin(open) + 0.6, 40);
            screenshot(context, "hush-shaft-3-as-it-is-passed");
            stand(context, game, open, skin(open) - 9, -50);
            screenshot(context, "hush-shaft-4-from-below");
        }
    }

    private void shaft(ClientGameTestContext context, TestSingleplayerContext game, BlockPos at, String still) {
        game.getServer().runOnServer(server -> {
            ServerLevel level = TestLayers.level(server, HushShape.LAYER);
            RoomCarver.carve(level, at.offset(-1, -8, -1), at.offset(1, 24, 1), Blocks.AIR.defaultBlockState());
            // SHORTCUT: a light of the crew's own at the shaft's foot and wall, so that the rock is seen.
            level.setBlockAndUpdate(at.offset(1, 10, 1), Blocks.GLOWSTONE.defaultBlockState());
            level.setBlockAndUpdate(at.offset(-1, -8, -1), Blocks.GLOWSTONE.defaultBlockState());
        });
        stand(context, game, at, skin(at) + 7, 80);
        ClientWait.lightSettled(context, game.getServer(), HushShape.LAYER, at.getX(), at.getZ(), LIGHT_RADIUS);
        context.waitTicks(60); // tick-wait: the shaft's chunks are drawn anew
        screenshot(context, still);
        frame(context);
    }

    /** Hangs the camera in the shaft at {@code at} with its eyes at {@code eyes}, looking {@code down} degrees down. */
    private static void stand(
            ClientGameTestContext context, TestSingleplayerContext game, BlockPos at, double eyes, double down) {
        Vec3 feet = new Vec3(at.getX() + 0.5, eyes - 1.62, at.getZ() + 0.5);
        double pitch = Math.toRadians(down);
        HushScenario.look(game, feet, feet.add(0, 1.62 - 10 * Math.sin(pitch), 10 * Math.cos(pitch)));
        ClientWait.arrived(context, game.getServer());
        context.waitTicks(20); // tick-wait: the view follows
    }

    private double skin(BlockPos at) {
        return rest + HushShape.sag(at.getX() + 0.5, at.getZ() + 0.5);
    }

    /** A column near {@code middle} where the skin's height lies deep in rock, or in open air. */
    private BlockPos column(MinecraftServer server, Vec3 middle, boolean rock) {
        ServerLevel level = TestLayers.level(server, HushShape.LAYER);
        for (int reach = 16; reach < SEARCH; reach += 8) {
            for (int step = 0; step < 64; step++) {
                double angle = Math.PI * step / 32;
                BlockPos flat = BlockPos.containing(middle.add(Math.cos(angle) * reach, 0, Math.sin(angle) * reach));
                BlockPos at = flat.atY(Mth.floor(skin(flat)));
                if (isAll(level, at, rock)) {
                    return at;
                }
            }
        }
        throw new AssertionError("no column within " + SEARCH + " blocks of the shrine has rock " + rock);
    }

    private static boolean isAll(ServerLevel level, BlockPos at, boolean rock) {
        for (int dx = -ROCK; dx <= ROCK; dx++) {
            for (int dz = -ROCK; dz <= ROCK; dz++) {
                for (int dy = -ROCK; dy <= ROCK; dy += 2) {
                    if (level.getBlockState(at.offset(dx, dy, dz)).isAir() == rock) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
