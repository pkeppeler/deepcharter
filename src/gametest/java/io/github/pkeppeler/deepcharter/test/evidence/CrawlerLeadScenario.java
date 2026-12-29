package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.CrawlerWreck;
import io.github.pkeppeler.deepcharter.wreck.SiphonChalk;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "crawler-lead" for #713: Roz's chalk as it is read beside a siphon pipe that the world stood in the
 * Arteries, and her Crawler past Checkpoint's gate, from the gate and from the bay's end. The Crawler's model is a
 * stand-in until its look is picked.
 */
public class CrawlerLeadScenario extends EvidenceScenario {
    private static final double EYE = 1.62;
    /** Chunks each way from the origin that are searched for a pipe. */
    private static final int SEARCHED = 16;

    @Override
    protected String name() {
        return "crawler-lead";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            awaitWorld(context);
            world.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.CREATIVE);
                player.setPermanentlyInvulnerable(true);
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
            });
            BlockPos pipe =
                    world.getServer().computeOnServer(server -> pipe(TestLayers.level(server, Checkpoint.LAYER)));
            // From past its reach first: the line fades before a cold world is drawn.
            look(context, world, Vec3.atCenterOf(pipe.offset(-21, 5, 3)), Vec3.atCenterOf(pipe.above(4)));
            settled(context);
            clear(context);
            look(context, world, Vec3.atCenterOf(pipe.offset(-9, 5, 3)), Vec3.atCenterOf(pipe.above(4)));
            ClientWait.until(context, "the chalk on the action bar", client -> isSaid(client.gui.hud, "Chalk"));
            ClientWait.until(context, "the pipe drawn", ClientWait::isWorldDrawn);
            screenshot(context, "chalk-on-a-pipe");
            Vec3 place = world.getServer()
                    .computeOnServer(server ->
                            Vec3.atLowerCornerOf(CrawlerWreck.place(TestLayers.level(server, Checkpoint.LAYER))
                                    .orElseThrow()));
            // Behind the hall's rock, so that the wreck can come unseen.
            look(context, world, place.add(0, 3, -40), place.add(0, 3, -60));
            ClientWait.until(
                    context,
                    "the wreck in the bay",
                    client -> !ClientSession.player(client)
                            .level()
                            .getEntitiesOfClass(PodEntity.class, new AABB(BlockPos.containing(place)).inflate(4))
                            .isEmpty());
            clear(context);
            look(context, world, place.add(-8.5, 4, 4.5), place.add(0, 1.2, 0));
            // The bay has no lamp of its own: a crew brings its own light, here a Hauler's come to tow.
            world.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity hauler = TestEntities.create(PodRegistry.HAULER, player.level());
                hauler.setPos(place.add(-13, 0, 0));
                hauler.setYRot(Direction.EAST.toYRot());
                player.level().addFreshEntity(hauler); // arrived-ok: the player has arrived beside it
                ScannerPods.fit(server, player, hauler, ComponentTrack.LIGHTS, 4);
                hauler.setFuel(100f);
            });
            ClientChecks.withHudHidden(context, () -> {
                settled(context);
                screenshot(context, "crawler-from-the-gate");
                frame(context);
                look(context, world, place.add(-4, 3.5, -8), place.add(0.5, 1.2, 0));
                settled(context);
                screenshot(context, "crawler-from-the-bay");
            });
        }
    }

    /** The foot of the pipe nearest the origin in the top river. */
    private static BlockPos pipe(ServerLevel level) {
        int row = SiphonChalk.rivers(level).getFirst().surface() + 1;
        for (int ring = 0; ring <= SEARCHED; ring++) {
            for (int x = -ring; x <= ring; x++) {
                for (int z = -ring; z <= ring; z++) {
                    if (Math.max(Math.abs(x), Math.abs(z)) != ring) {
                        continue;
                    }
                    level.getChunk(x, z);
                    for (BlockPos at : BlockPos.betweenClosed(x * 16, row, z * 16, x * 16 + 15, row, z * 16 + 15)) {
                        if (level.getBlockState(at).is(ColonyKit.PIPE_BRASS)) {
                            return at.immutable();
                        }
                    }
                }
            }
        }
        throw new AssertionError("no pipe within " + SEARCHED + " chunks of the origin");
    }

    private static boolean isSaid(Object hud, String start) {
        Component line = ((HudOverlayAccess) hud).deepcharter$overlayMessage();
        return line != null && line.getString().startsWith(start);
    }

    /** Clears the screen of what is no part of the picture. */
    private static void clear(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.hud.getChat().clearMessages(false);
            client.gui.toastManager().clear();
            if (ObjectiveHud.shown(client).isPresent()) {
                ObjectiveHud.toggle();
            }
        });
    }

    private static void look(ClientGameTestContext context, TestSingleplayerContext world, Vec3 eye, Vec3 target) {
        teleportLooking(world, eye.add(0, -EYE, 0), eye, target);
        ClientWait.arrived(context, world.getServer());
    }

    private static void settled(ClientGameTestContext context) {
        ClientWait.until(context, "the world drawn", ClientWait::isWorldDrawn);
        // tick-wait: a light resend redraws sections that already count as drawn
        context.waitTicks(20);
        ClientWait.until(context, "the world drawn again", ClientWait::isWorldDrawn);
    }
}
