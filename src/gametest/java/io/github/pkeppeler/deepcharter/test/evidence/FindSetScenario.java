package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetData;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetTuning;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSets;
import io.github.pkeppeler.deepcharter.colony.plinth.PlinthBlockEntity;
import io.github.pkeppeler.deepcharter.colony.plinth.PlinthRegistry;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.Find;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.ScannerHudTest;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "find-set" for #1878: three plinths on the colony's square, south of the Host. On the first the
 * claim-era tools arrive one by one (stills at one, three and five of six, the plaque reading its count and "???",
 * and one from where a player stands to place a find), then the last completes the rig and its moment plays, with the
 * members' chat line; the relics and the fossils follow, each with its moment, and a still shows the three whole
 * trophies. Then the vault the relics made, from inside its room, and a Prospector's scanner in layer 2 with the
 * rewards on: the perk's white find mark, the vault's amber mark and a heard Drifter's teal mark and line.
 */
public class FindSetScenario extends EvidenceScenario {
    /** The plinths' places, in blocks east and south of the pad's centre on the square's floor: clear of the Host. */
    private static final List<BlockPos> PLINTHS =
            List.of(new BlockPos(-8, 0, 7), new BlockPos(0, 0, 7), new BlockPos(8, 0, 7));
    /** Ticks for a placed part's chunk update to reach the client and the frame to settle. */
    private static final int SETTLE_TICKS = 10;
    /** A standing player's eye height: the camera sits there above the feet it is put at. */
    private static final double EYE = 1.62;
    /** Ticks with no transmission on screen that count as the queue being empty. */
    private static final int QUIET_TICKS = 60;

    @Override
    protected String name() {
        return "find-set";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos feet = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear");
                Charters.found(
                        server,
                        player.getUUID(),
                        "Evidence " + UUID.randomUUID().toString().substring(0, 6));
                // The square's floor is a block above the pad's centre, as the layout's anchors are (the Host's feet
                // are 5 higher, on his plinth).
                return Colony.placed(server).orElseThrow().center().above();
            });
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                for (BlockPos offset : PLINTHS) {
                    stand(server.overworld(), player, feet.offset(offset));
                }
                player.setGameMode(GameType.SPECTATOR);
            });
            Vec3 middle = Vec3.atCenterOf(feet.offset(PLINTHS.get(1))).add(0, 1.5, 0);
            Vec3 claimPlinth = Vec3.atCenterOf(feet.offset(PLINTHS.get(0))).add(0, 1.2, 0);
            Vec3 close = claimPlinth.add(1.2, 0.9, 3.8);
            teleportLooking(singleplayer, close.subtract(0, EYE, 0), close, claimPlinth);
            context.waitTicks(SETTLE_TICKS * 4); // tick-wait: the colony's chunks render before the first still
            awaitQuiet(context);
            ClientChecks.withHudHidden(context, () -> {
                screenshot(context, "find-set-empty");
                List<Find> claim = Find.of(FindKind.CLAIM_TOOLS);
                for (int i = 0; i < claim.size() - 1; i++) {
                    place(singleplayer, feet.offset(PLINTHS.get(0)), claim.get(i));
                    context.waitTicks(SETTLE_TICKS); // tick-wait: the plinth's update reaches the client
                    frame(context);
                    if (i == 0 || i == 2 || i == 4) {
                        screenshot(context, "find-set-claim-" + (i + 1) + "-of-6");
                    }
                }
                // Where a player stands to place a find: two blocks out, at eye height, the plaque at the middle.
                Vec3 plaque = Vec3.atBottomCenterOf(feet.offset(PLINTHS.get(0))).add(0, 0.5, 0.5);
                Vec3 standing = Vec3.atBottomCenterOf(
                                feet.offset(PLINTHS.get(0)).south(2))
                        .add(0, EYE, 0);
                teleportLooking(singleplayer, standing.subtract(0, EYE, 0), standing, plaque);
                context.waitTicks(SETTLE_TICKS); // tick-wait: the view from where a player stands renders
                screenshot(context, "find-set-claim-5-of-6-standing");
                teleportLooking(singleplayer, close.subtract(0, EYE, 0), close, claimPlinth);
                context.waitTicks(SETTLE_TICKS); // tick-wait: the close view renders again
            });
            // The sixth find completes the rig: the moment plays (the crank turns and the rod spins), with the chat
            // line the members are sent, so the HUD shows for it.
            place(
                    singleplayer,
                    feet.offset(PLINTHS.get(0)),
                    Find.of(FindKind.CLAIM_TOOLS).getLast());
            int moment = FindSetTuning.DEFAULT.momentTicks();
            for (int tick = 0; tick < moment; tick++) {
                context.waitTicks(1); // tick-wait: one frame a tick, the recording's frame rate
                frame(context);
                if (tick == moment / 4 || tick == moment / 2 || tick == 3 * moment / 4) {
                    screenshot(context, "find-set-claim-moment-" + (4 * tick / moment));
                }
            }
            ClientChecks.withHudHidden(context, () -> {
                screenshot(context, "find-set-claim-whole");
                Vec3 wide = middle.add(0, 5.0, 5.5);
                teleportLooking(singleplayer, wide.subtract(0, EYE, 0), wide, middle);
                context.waitTicks(SETTLE_TICKS * 2); // tick-wait: the wider view renders
                for (int set = 1; set < PLINTHS.size(); set++) {
                    FindKind kind = FindKind.values()[set];
                    for (Find find : Find.of(kind)) {
                        place(singleplayer, feet.offset(PLINTHS.get(set)), find);
                        context.waitTicks(SETTLE_TICKS / 2); // tick-wait: one part a beat, for the recording
                        frame(context);
                    }
                    tickFrames(context, FindSetTuning.DEFAULT.momentTicks());
                }
                screenshot(context, "find-set-all-whole");
            });
            vault(context, singleplayer);
            scanner(context, singleplayer);
        }
    }

    /**
     * The first colony's vault, which the whole relics set made: the camera stands in its room, the door ahead (night
     * vision for the light the sealed room has none of).
     */
    private void vault(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        GlobalPos door = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 20 * 60 * 5, 0, false, false));
            return FindSetData.get(server)
                    .vault(charter)
                    .orElseThrow(() -> new AssertionError("the whole relics set made no vault"))
                    .pos();
        });
        Vec3 doorAt = Vec3.atCenterOf(door.pos());
        Vec3 eye = doorAt.add(1.8, 1.2, 1.8);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerLevel level = server.getLevel(door.dimension());
            if (level == null) {
                throw new AssertionError("no level " + door.dimension());
            }
            Vec3 d = doorAt.subtract(eye);
            player.teleportTo(
                    level,
                    eye.x,
                    eye.y - EYE,
                    eye.z,
                    Set.of(),
                    (float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                    (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z))),
                    true);
        });
        ClientWait.until(
                context,
                "the vault's door on the client",
                client -> client.level != null
                        && client.level.getBlockState(door.pos()).is(PlinthRegistry.VAULT));
        context.waitTicks(SETTLE_TICKS * 4); // tick-wait: the room's chunk renders and its light settles
        ClientChecks.withHudHidden(context, () -> screenshot(context, "find-set-vault"));
    }

    /**
     * The scanner with the rewards on, in layer 2: a Prospector with a tier 3 scanner, the passive listener and the
     * fossil sensor. The claim tools' perk marks a find beside the pod (white), the vault is an amber mark at the
     * window's edge pointing its way, and a Drifter that moves near is a teal mark with its kind and distance.
     */
    private void scanner(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        TestServerContext server = singleplayer.getServer();
        ScannerHudTest.goToLayer(server, 2);
        ClientWait.until(context, "the client in layer 2", client -> TestLayers.clientIsIn(client, 2));
        context.waitTicks(SETTLE_TICKS * 4); // tick-wait: the layer's chunks load round the player
        BlockPos carved = RoomCarver.carveAroundFirstPlayer(server);
        ClientWait.arrived(context, server);
        ClientWait.lightSettled(context, server, 2, carved.getX(), carved.getZ(), RoomCarver.ARRIVAL_RADIUS);
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.CREATIVE);
            CharterId charter = Charters.charterOfOrThrow(minecraftServer, player.getUUID())
                    .orElseThrow()
                    .id();
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, player.level());
            pod.setPos(player.position());
            player.level().addFreshEntity(pod);
            ScannerPods.fit(minecraftServer, player, pod, 3);
            ScannerPods.fit(minecraftServer, player, pod, ComponentTrack.LISTENER, 1);
            PodComponents.install(pod, ComponentItems.mint(minecraftServer, ComponentTrack.FOSSIL_SENSOR, 1, charter));
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the pod");
            }
        });
        ClientWait.until(
                context,
                "the player riding a pod",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        awaitQuiet(context);
        ScannerHudTest.placeBesidePod(
                server, 4, -3, FindBlocks.of(FindKind.COLONY_RELICS).in(LayerBlocks.GREEN_SHALE.defaultBlockState()));
        UUID drifter = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            Drifter made = TestEntities.create(CreatureRegistry.DRIFTER, player.level());
            made.setPos(player.position().add(-6, 1, 3));
            made.setNoGravity(true);
            player.level().addFreshEntity(made);
            return made.getUUID();
        });
        // The listener hears what moves: the Drifter is held in place, moving, as the listening tests hold theirs.
        for (int tick = 0; tick < SETTLE_TICKS * 3; tick++) {
            server.runOnServer(minecraftServer -> {
                ServerPlayer player =
                        minecraftServer.getPlayerList().getPlayers().getFirst();
                if (player.level().getEntity(drifter) instanceof Drifter held) {
                    held.setPos(player.position().add(-6, 1, 3));
                    held.setDeltaMovement(0.3, 0, 0);
                }
            });
            context.waitTicks(1); // tick-wait: one hold a tick, while the scan and the listens run
        }
        screenshot(context, "find-set-scanner-rewards");
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the full view open", client -> client.gui.screen() instanceof ScannerViewScreen);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the full view draws its map
        screenshot(context, "find-set-scanner-rewards-full");
        context.getInput().pressKey(ScannerViewKeys.OPEN);
    }

    /**
     * Waits until no transmission covers the screen (the founding's welcome, a layer's relay), and none follows within
     * {@link #QUIET_TICKS}, so the stills after it show the world and the HUD.
     */
    private static void awaitQuiet(ClientGameTestContext context) {
        while (true) {
            ClientWait.until(context, "no transmission on screen", client -> !TransmissionOverlay.active());
            context.waitTicks(QUIET_TICKS); // tick-wait: a queued transmission starts within this
            if (!context.computeOnClient(client -> TransmissionOverlay.active())) {
                return;
            }
        }
    }

    /** A plinth at {@code pos}, facing south toward the camera, stood for {@code player}'s charter. */
    private static void stand(ServerLevel level, ServerPlayer player, BlockPos pos) {
        for (BlockPos clear : BlockPos.betweenClosed(pos.offset(-3, 0, -2), pos.offset(3, 4, 2))) {
            level.setBlock(clear, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        BlockState state =
                PlinthRegistry.PLINTH.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH);
        level.setBlock(pos, state, Block.UPDATE_ALL);
        state.getBlock().setPlacedBy(level, pos, state, player, new ItemStack(PlinthRegistry.PLINTH_ITEM));
    }

    /** The player places {@code find} on the plinth at {@code pos}, as a click does. */
    private static void place(TestSingleplayerContext singleplayer, BlockPos pos, Find find) {
        singleplayer.getServer().runOnServer(server -> placeOnServer(server, pos, find));
    }

    private static void placeOnServer(MinecraftServer server, BlockPos pos, Find find) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        if (!(server.overworld().getBlockEntity(pos) instanceof PlinthBlockEntity plinth)) {
            throw new AssertionError("no plinth at " + pos);
        }
        FindSets.place(player, plinth, FindRegistry.stack(find));
        CharterId charter = plinth.charter()
                .orElseThrow(() -> new AssertionError("the plinth at " + pos + " stands for no charter"));
        if (!plinth.placed().contains(find)) {
            throw new AssertionError("the plinth of " + charter + " at " + pos + " did not take " + find);
        }
    }
}
