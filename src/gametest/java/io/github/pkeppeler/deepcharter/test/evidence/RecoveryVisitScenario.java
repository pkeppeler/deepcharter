package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit.Act;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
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
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evidence scenario "recovery-visit" (#930): a Recovery unit comes down a bore into a chamber of layer 6's rock, to a
 * person on foot, to a pod seen from its seat, and to the same pod seen from behind. The log names the frame at which
 * each act begins, to cut the clips by.
 */
public class RecoveryVisitScenario extends EvidenceScenario {
    private static final Logger LOGGER = LoggerFactory.getLogger(RecoveryVisitScenario.class);
    private static final int LAYER = 6;
    private static final int X = 3800;
    private static final int Z = 3600;
    private static final int FLOOR_Y = TestLayers.worldY(LAYER, 60);
    private static final int HALF = 7;
    private static final int RISE = 7;
    private static final int BORE = 46;
    private static final int CHAT_FADE_TICKS = 220;
    private static final int LONGEST = 1400;
    /** Ticks into an act at which its still is taken. */
    private static final int STILL = 16;

    private static final int LIT = 11;
    private static final int RECEIPT_TICKS = 100;
    /** Ticks after the chime at which a player's first has been explained in the chat. */
    private static final int EXPLAINED = 90;

    /** Degrees down of the view from behind the pod. */
    private static final float BEHIND_PITCH = 20;

    private int frames;

    @Override
    protected String name() {
        return "recovery-visit";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getServer().runOnServer(server -> {
                ServerLevel level = TestLayers.level(server, LAYER);
                RoomCarver.carve(
                        level,
                        X - HALF - 3,
                        X + HALF + 3,
                        FLOOR_Y - 3,
                        FLOOR_Y + BORE + 3,
                        Z - HALF - 3,
                        Z + HALF + 3,
                        LayerBlocks.SCORIA);
                RoomCarver.carve(level, X - HALF, X + HALF, FLOOR_Y, FLOOR_Y + RISE, Z - HALF, Z + HALF, Blocks.AIR);
                RoomCarver.carve(level, X - 1, X, FLOOR_Y + RISE, FLOOR_Y + BORE, Z - 1, Z, Blocks.AIR);
                light(level, X, FLOOR_Y + 2, Z, HALF);
                ServerPlayer player = player(server.getPlayerList());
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
                // The first visit takes the whole fee, the second what is left, and the third finds nothing.
                TestMoney.deposit(
                        server,
                        Charters.readableCharterOf(server, player.getUUID())
                                .orElseThrow()
                                .id(),
                        1750);
                // What a crew wears that comes this deep: a unit leaves a failing suit alone.
                SuitTracks suit =
                        new SuitTracks(SuitTrack.HEAT.maxTier(), SuitTrack.PRESSURE.maxTier(), SuitTrack.AIR.maxTier());
                SuitScenes.setTracks(player, suit);
                SuitScenes.setReserve(player, suit.capacity(SuitTuning.DEFAULT), true);
                player.teleportTo(level, X + 0.5, FLOOR_Y, Z - 4.5, Set.of(), 0f, 0f, true);
            });
            ClientWait.lightSettled(context, world.getServer(), LAYER, X, Z, HALF);
            ClientWait.arrived(context, world.getServer());
            context.runOnClient(client -> {
                client.options.showSubtitles().set(true);
                ObjectiveHud.toggle();
            });
            context.waitTicks(CHAT_FADE_TICKS); // tick-wait: the join lines fade from chat before the clip
            try {
                world.getServer()
                        .runOnServer(server ->
                                player(server.getPlayerList()).getInventory().add(OreRegistry.stack(OreType.IRONIUM)));
                visit(context, world, "foot");
                world.getServer().runOnServer(server -> board(player(server.getPlayerList())));
                ClientWait.until(
                        context,
                        "the client aboard",
                        client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
                context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
                visit(context, world, "seat");
                world.getServer()
                        .runOnServer(
                                server -> load(TestEntities.vehicle(player(server.getPlayerList()), PodEntity.class)));
                context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
                visit(context, world, "behind");
                // The receipt of a visit to an empty account.
                framesWithinTicks(context, RECEIPT_TICKS, 1);
                screenshot(context, "visit-behind-receipt");
            } finally {
                PodChase.setAutomatic(false);
                context.runOnClient(client -> {
                    client.options.showSubtitles().set(false);
                    client.options.setCameraType(CameraType.FIRST_PERSON);
                });
            }
        }
    }

    /** The light a river of lava gives, without the river: in the corners of a room {@code half} blocks each way. */
    static void light(ServerLevel level, int x, int y, int z, int half) {
        for (int east : new int[] {x - half, x + half}) {
            for (int south : new int[] {z - half, z + half}) {
                level.setBlock(
                        new BlockPos(east, y, south),
                        Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LIT),
                        Block.UPDATE_ALL);
            }
        }
    }

    private static ServerPlayer player(PlayerList players) {
        return players.getPlayers().getFirst();
    }

    private static void board(ServerPlayer player) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
        pod.setPos(X, FLOOR_Y, Z);
        PodComponents.register(
                pod,
                Charters.readableCharterOf(player.level().getServer(), player.getUUID())
                        .orElseThrow()
                        .id());
        player.level().addFreshEntity(pod);
        load(pod);
        if (!player.startRiding(pod)) {
            throw new AssertionError("the player could not board the pod");
        }
    }

    private static void load(PodEntity pod) {
        if (!HoldLoads.add(pod, OreRegistry.stack(OreType.IRONIUM))
                || !HoldLoads.add(pod, OreRegistry.stack(OreType.GOLDIUM))) {
            throw new AssertionError("the hold takes two ores");
        }
    }

    /** Films one visit whole, with a still of each act. */
    private void visit(ClientGameTestContext context, TestSingleplayerContext world, String where) {
        int id = world.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server.getPlayerList());
            Optional<RecoveryUnit> unit = player.getVehicle() instanceof PodEntity pod
                    ? RecoveryUnits.send(player.level(), pod)
                    : RecoveryUnits.send(player.level(), player);
            return unit.orElseThrow(() -> new AssertionError("no unit is sent")).getId();
        });
        Optional<Act> last = Optional.empty();
        int since = 0;
        for (int ticks = 0; ticks < LONGEST; ticks += 2) {
            Optional<Act> act = context.computeOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
                Entity unit = ClientSession.player(client).level().getEntity(id);
                if (!(unit instanceof RecoveryUnit seen)) {
                    return Optional.empty();
                }
                Vec3 middle = seen.position().add(0, 0.4, 0);
                LocalPlayer player = ClientSession.player(client);
                if (player.isPassenger()) {
                    // Ahead over the drill, as a pilot sits.
                    player.setYRot(0);
                    player.setXRot(client.options.getCameraType().isFirstPerson() ? 0 : BEHIND_PITCH);
                } else {
                    player.lookAt(EntityAnchorArgument.Anchor.EYES, middle);
                }
                return Optional.of(seen.act());
            });
            if (act.isEmpty() && last.isPresent()) {
                return;
            }
            since = act.equals(last) ? since + 2 : 0;
            if (since == 0) {
                LOGGER.info("[recovery-visit] {} {} from frame {}", where, act, frames + 1);
            }
            last = act;
            framesWithinTicks(context, 2, 1);
            frames += 2;
            if (since == EXPLAINED && act.equals(Optional.of(Act.COMES))) {
                screenshot(context, "visit-" + where + "-first");
                smallStill(context, "visit-" + where + "-first-320");
            }
            if (since == STILL && act.isPresent()) {
                String still = "visit-" + where + "-" + act.get().name().toLowerCase(Locale.ROOT);
                screenshot(context, still);
                if (act.get() == Act.SHACKLES || act.get() == Act.DRINKS) {
                    smallStill(context, still + "-320");
                }
            }
        }
        throw new AssertionError(where + ": the visit does not end");
    }
}
