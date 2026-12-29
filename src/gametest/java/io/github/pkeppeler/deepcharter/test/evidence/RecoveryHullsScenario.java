package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit.Act;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitTrack;
import io.github.pkeppeler.deepcharter.suit.SuitTracks;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "recovery-hulls" (#930): what "recovery-visit" leaves out. A Recovery unit on the roof of each
 * larger chassis, from the pilot's seat; one on the side of a Mole, that came along a passage; and one that a person
 * strikes as it holds them, and breaks as it leaves.
 */
public class RecoveryHullsScenario extends EvidenceScenario {
    static final int LAYER = 6;
    static final int X = 3700;
    static final int Z = 3800;
    static final int FLOOR_Y = TestLayers.worldY(LAYER, 60);
    static final int HALF = 9;
    private static final int RISE = 9;
    private static final int BORE = 46;
    private static final int LONGEST = 900;

    @Override
    protected String name() {
        return "recovery-hulls";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            TestServerContext server = world.getServer();
            server.runOnServer(RecoveryHullsScenario::stage);
            ClientWait.lightSettled(context, server, LAYER, X, Z, HALF);
            ClientWait.arrived(context, server);
            context.runOnClient(client -> ObjectiveHud.toggle());
            try {
                blows(context, server);
                hull(context, server, PodRegistry.PROSPECTOR, "prospector", true);
                hull(context, server, PodRegistry.BADGER, "badger", true);
                hull(context, server, PodRegistry.HAULER, "hauler", true);
                server.runOnServer(minecraftServer -> {
                    ServerLevel level = TestLayers.level(minecraftServer, LAYER);
                    RoomCarver.carve(level, X - 1, X, FLOOR_Y + RISE + 1, FLOOR_Y + BORE, Z - 1, Z, LayerBlocks.SCORIA);
                    RoomCarver.carve(level, X + HALF, X + BORE, FLOOR_Y, FLOOR_Y + 3, Z - 2, Z + 1, Blocks.AIR);
                });
                ClientWait.lightSettled(context, server, LAYER, X, Z, HALF);
                hull(context, server, PodRegistry.POD, "mole-side", false);
            } finally {
                context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            }
        }
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    static void stage(MinecraftServer server) {
        ServerLevel level = TestLayers.level(server, LAYER);
        RoomCarver.carve(
                level,
                X - HALF - 3,
                X + BORE + 3,
                FLOOR_Y - 3,
                FLOOR_Y + BORE + 3,
                Z - HALF - 3,
                Z + HALF + 3,
                LayerBlocks.SCORIA);
        RoomCarver.carve(level, X - HALF, X + HALF, FLOOR_Y, FLOOR_Y + RISE, Z - HALF, Z + HALF, Blocks.AIR);
        RoomCarver.carve(level, X - 1, X, FLOOR_Y + RISE, FLOOR_Y + BORE, Z - 1, Z, Blocks.AIR);
        RecoveryVisitScenario.light(level, X, FLOOR_Y + 2, Z, HALF);
        ServerPlayer player = player(server);
        player.setGameMode(GameType.SURVIVAL);
        Charters.found(server, player.getUUID(), "Repossessed");
        // Else the bonuses of all it has passed come in as it is filmed.
        TransmissionTriggers.passTo(
                server,
                Charters.readableCharterOf(server, player.getUUID())
                        .orElseThrow()
                        .id(),
                LAYER,
                Zones.count(LAYER),
                true,
                List.of());
        SuitTracks suit =
                new SuitTracks(SuitTrack.HEAT.maxTier(), SuitTrack.PRESSURE.maxTier(), SuitTrack.AIR.maxTier());
        SuitScenes.setTracks(player, suit);
        SuitScenes.setReserve(player, suit.capacity(SuitTuning.DEFAULT), true);
        player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
        player.teleportTo(level, X + 0.5, FLOOR_Y, Z - 4.5, Set.of(), 0f, 0f, true);
    }

    /** One blow as it holds, and three as it leaves, by which it breaks. */
    private void blows(ClientGameTestContext context, TestServerContext server) {
        int id = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = player(minecraftServer);
            return RecoveryUnits.send(player.level(), player).orElseThrow().getId();
        });
        await(context, id, Act.SHACKLES);
        watch(context, id, 25);
        strike(server, id);
        watch(context, id, 3);
        screenshot(context, "hulls-foot-blow");
        watch(context, id, 12);
        await(context, id, Act.CARRIES);
        watch(context, id, 14);
        screenshot(context, "hulls-foot-goes-round");
        for (int blow = 0; blow < 2; blow++) {
            strike(server, id);
            watch(context, id, 6);
        }
        screenshot(context, "hulls-foot-last-blow");
        strike(server, id);
        framesWithinTicks(context, 3, 1);
        screenshot(context, "hulls-foot-breaks");
        framesWithinTicks(context, 20, 1);
    }

    /** Films {@code ticks} ticks, the eyes on the unit. */
    private void watch(ClientGameTestContext context, int id, int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            context.runOnClient(client -> {
                LocalPlayer player = ClientSession.player(client);
                Entity unit = player.level().getEntity(id);
                if (unit != null) {
                    player.lookAt(
                            EntityAnchorArgument.Anchor.EYES, unit.position().add(0, 0.4, 0));
                }
            });
            framesWithinTicks(context, 1, 1);
        }
    }

    private static void strike(TestServerContext server, int id) {
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = player(minecraftServer);
            ServerLevel level = player.level();
            if (!(level.getEntity(id) instanceof RecoveryUnit unit)
                    || !unit.hurtServer(level, level.damageSources().playerAttack(player), 1)) {
                throw new AssertionError("the blow does not land");
            }
        });
    }

    /** Stills of a pod of {@code type}, from the seat and from behind, once a unit drinks on its roof or its side. */
    private void hull(
            ClientGameTestContext context,
            TestServerContext server,
            EntityType<PodEntity> type,
            String name,
            boolean onRoof) {
        int pod = server.computeOnServer(minecraftServer -> board(player(minecraftServer), type, X));
        ClientWait.until(
                context,
                "the client aboard",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        int id = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = player(minecraftServer);
            return RecoveryUnits.send(player.level(), TestEntities.vehicle(player, PodEntity.class))
                    .orElseThrow()
                    .getId();
        });
        await(context, id, Act.DRINKS);
        framesWithinTicks(context, 16, 1);
        screenshot(context, "hulls-" + name + "-seat");
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        framesWithinTicks(context, 6, 1);
        screenshot(context, "hulls-" + name + "-behind");
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = player(minecraftServer);
            Entity unit = Objects.requireNonNull(player.level().getEntity(id), "the unit");
            Entity ship = Objects.requireNonNull(player.level().getEntity(pod), "the pod");
            boolean isOnRoof = unit.getY() > ship.getY() + 2;
            if (isOnRoof != onRoof) {
                throw new AssertionError("it holds the " + name + (isOnRoof ? " by the roof" : " by the side"));
            }
            player.stopRiding();
            unit.discard();
            ship.discard();
            Vec3 stand = new Vec3(X + 0.5, FLOOR_Y, Z - 4.5);
            player.teleportTo(player.level(), stand.x, stand.y, stand.z, Set.of(), 0f, 0f, true);
        });
        ClientWait.arrived(context, server);
    }

    // seats-pod: every caller waits for the light of the room before the first one
    static int board(ServerPlayer player, EntityType<PodEntity> type, int x) {
        PodEntity pod = TestEntities.create(type, player.level());
        pod.setPos(x, FLOOR_Y, Z);
        PodComponents.register(
                pod,
                Charters.readableCharterOf(player.level().getServer(), player.getUUID())
                        .orElseThrow()
                        .id());
        player.level().addFreshEntity(pod);
        if (!HoldLoads.add(pod, OreRegistry.stack(OreType.IRONIUM)) || !player.startRiding(pod)) {
            throw new AssertionError("the pod takes an ore and a pilot");
        }
        return pod.getId();
    }

    static void await(ClientGameTestContext context, int id, Act act) {
        for (int ticks = 0; ticks < LONGEST; ticks++) {
            boolean there = context.computeOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
                LocalPlayer player = ClientSession.player(client);
                if (player.level().getEntity(id) instanceof RecoveryUnit unit) {
                    if (player.isPassenger()) {
                        player.setYRot(0);
                        player.setXRot(0);
                    } else {
                        player.lookAt(
                                EntityAnchorArgument.Anchor.EYES,
                                unit.position().add(0, 0.4, 0));
                    }
                    return unit.act() == act;
                }
                return false;
            });
            if (there) {
                return;
            }
            context.waitTick(); // tick-wait: the visit runs its course
        }
        throw new AssertionError("it never " + act);
    }
}
