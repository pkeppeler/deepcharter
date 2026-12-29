package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit.Act;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "recovery-tight" for #930: where a Recovery unit sits when there is no room at its usual place.
 * Before a person who looks at a wall, over the head of one in a hole of their own width, and behind a Mole in a
 * sideways bore of its own width, from the seat and from outside.
 */
public class RecoveryTightScenario extends EvidenceScenario {
    private static final int X = RecoveryHullsScenario.X;
    private static final int Z = RecoveryHullsScenario.Z;
    private static final int FLOOR_Y = RecoveryHullsScenario.FLOOR_Y;
    private static final int HALF = RecoveryHullsScenario.HALF;
    /** Rows of the hole somebody stands in. */
    private static final int HOLE = 2;
    /** Blocks along x to the bore, which runs along z, and how long it is. */
    private static final int ASIDE = 40;

    private static final int LONG = 56;

    @Override
    protected String name() {
        return "recovery-tight";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            TestServerContext server = world.getServer();
            server.runOnServer(minecraftServer -> {
                RecoveryHullsScenario.stage(minecraftServer);
                ServerLevel level = TestLayers.level(minecraftServer, RecoveryHullsScenario.LAYER);
                RoomCarver.carve(level, X + 5, X + 5, FLOOR_Y - HOLE, FLOOR_Y - 1, Z, Z, Blocks.AIR);
            });
            ClientWait.lightSettled(context, server, RecoveryHullsScenario.LAYER, X, Z, HALF);
            ClientWait.arrived(context, server);
            context.runOnClient(client -> ObjectiveHud.toggle());
            try {
                onFoot(context, server, "wall", new Vec3(X - HALF + 0.5, FLOOR_Y, Z + 0.5), 90, 40);
                onFoot(context, server, "hole", new Vec3(X + 5.5, FLOOR_Y - HOLE, Z + 0.5), 0, -80);
                inABore(context, server);
            } finally {
                context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            }
        }
    }

    private static ServerPlayer player(TestServerContext server) {
        return server.computeOnServer(
                minecraftServer -> minecraftServer.getPlayerList().getPlayers().getFirst());
    }

    /** Films a shackle of somebody at {@code at} who keeps looking one way. */
    private void onFoot(
            ClientGameTestContext context, TestServerContext server, String name, Vec3 at, float yaw, float pitch) {
        ServerPlayer player = player(server);
        server.runOnServer(_ -> player.teleportTo(player.level(), at.x, at.y, at.z, Set.of(), yaw, pitch, true));
        ClientWait.arrived(context, server);
        context.waitTicks(20); // tick-wait: they stand
        int id = server.computeOnServer(_ ->
                RecoveryUnits.send(player.level(), player).orElseThrow().getId());
        RecoveryHullsScenario.await(context, id, Act.SHACKLES);
        for (int tick = 0; tick < 40; tick++) {
            context.runOnClient(client -> {
                ClientSession.player(client).setYRot(yaw);
                ClientSession.player(client).setXRot(pitch);
            });
            framesWithinTicks(context, 1, 1);
        }
        screenshot(context, "tight-" + name);
        server.runOnServer(_ -> Objects.requireNonNull(player.level().getEntity(id), "the unit")
                .discard());
        context.waitTicks(80); // tick-wait: the lines fade
    }

    private void inABore(ClientGameTestContext context, TestServerContext server) {
        int x = X + ASIDE;
        ServerPlayer player = player(server);
        server.runOnServer(_ -> {
            ServerLevel level = player.level();
            RoomCarver.carve(
                    level, x - 5, x + 4, FLOOR_Y - 3, FLOOR_Y + 6, Z - LONG - 3, Z + 5, LayerBlocks.SCORIA);
            RoomCarver.carve(level, x - 1, x, FLOOR_Y, FLOOR_Y + 2, Z - LONG, Z, Blocks.AIR);
            for (int back : new int[] {5, 12}) {
                level.setBlock(
                        new BlockPos(x, FLOOR_Y + 2, Z - back),
                        Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 11),
                        Block.UPDATE_ALL);
            }
            player.teleportTo(level, x, FLOOR_Y, Z - 3, Set.of(), 0f, 0f, true);
        });
        ClientWait.lightSettled(context, server, RecoveryHullsScenario.LAYER, x, Z - 8, 8);
        ClientWait.arrived(context, server);
        server.runOnServer(_ -> RecoveryHullsScenario.board(player, PodRegistry.POD, x));
        ClientWait.until(
                context,
                "the client aboard",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        context.waitTicks(20); // tick-wait: the Mole stands
        int id = server.computeOnServer(_ -> RecoveryUnits.send(
                        player.level(), TestEntities.vehicle(player, PodEntity.class))
                .orElseThrow()
                .getId());
        RecoveryHullsScenario.await(context, id, Act.DRINKS);
        framesWithinTicks(context, 16, 1);
        screenshot(context, "tight-bore-seat");
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        framesWithinTicks(context, 20, 1);
        screenshot(context, "tight-bore-behind");
    }
}
