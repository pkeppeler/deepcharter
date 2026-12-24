package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.continuity.ContinuityScreen;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySpawns;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.PlayerDeaths;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSources;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "spawn" for #2223: where a new player's first ten seconds happen. A real client joins a new world
 * and nothing moves it: the first still is what it sees. It then walks out of the office's door with the forward key,
 * dies, and comes back. The HUD is shown, as a player has it.
 */
public class SpawnScenario extends EvidenceScenario {
    /** The door is four columns west of the spot. */
    private static final double AT_THE_DOOR = 3.6;

    private static final double OUTSIDE = 6;
    private static final int FRAMES_HELD = 20;

    @Override
    protected String name() {
        return "spawn";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            awaitWorld(context);
            BlockPos office = singleplayer
                    .getServer()
                    .computeOnServer(server -> Colony.anchor(server, ColonyAnchor.CONTINUITY_OFFICE)
                            .orElseThrow(() -> new AssertionError("the colony was not built")));
            EvidenceWorld.pin(context, singleplayer);
            singleplayer.getConnection().waitForChunksDownload();
            ClientWait.worldDrawn(context);
            expectOnTheFloor(context, office, "joining");
            hold(context);
            screenshot(context, "spawn-1-the-first-view");

            walkWest(context, office.getX() + 0.5 - AT_THE_DOOR);
            hold(context);
            screenshot(context, "spawn-2-from-the-office-door");
            walkWest(context, office.getX() + 0.5 - OUTSIDE);
            float health = context.computeOnClient(
                    client -> ClientSession.player(client).getHealth());
            float full = context.computeOnClient(
                    client -> ClientSession.player(client).getMaxHealth());
            if (health != full) {
                throw new AssertionError("walking out cost health: " + health + " of " + full);
            }
            hold(context);
            screenshot(context, "spawn-3-outside");

            // A fast run would still hold the player's own spot for them, and move them aside.
            singleplayer.getServer().runOnServer(server -> ColonySpawns.forgetPromises());
            PlayerDeaths.strikeUntilDead(context, singleplayer, DamageSources::generic);
            context.runOnClient(client -> ClientSession.player(client).respawn());
            ClientWait.until(
                    context,
                    "the Continuity Event closed and the player alive",
                    client -> client.gui.screen() == null && client.player != null && client.player.isAlive());
            expectOnTheFloor(context, office, "a death");
            singleplayer.getConnection().waitForChunksDownload();
            ClientWait.worldDrawn(context);
            hold(context);
            screenshot(context, "spawn-4-back-after-a-death");

            // This player arrives last of four: they step out, three arrive, and they take the spot that is left.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(
                        server.overworld(),
                        office.getX() + 0.5 - OUTSIDE,
                        office.getY(),
                        office.getZ() + 0.5,
                        Set.of(),
                        0f,
                        0f,
                        true);
                ColonySpawns.forgetPromises();
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                float door = ColonySpawns.OFFICE_DOOR.toYRot();
                for (int i = 1; i <= 3; i++) {
                    MockPlayers.join(server, "Miner" + i, server.overworld(), arrivalSpot(server, office), door);
                }
                Vec3 last = arrivalSpot(server, office);
                server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(server.overworld(), last.x, last.y, last.z, Set.of(), door, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            ClientWait.until(
                    context,
                    "the three others in view",
                    client -> ClientLight.clientLevel(client).players().size() == 4);
            hold(context);
            screenshot(context, "spawn-5-the-last-of-four");

            // A wreck, far enough out that the office is not where the pod stood.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
                pod.setPos(player.position().add(-OUTSIDE, 0, 0));
                server.overworld().addFreshEntity(pod);
                if (!player.startRiding(pod, true, false)) {
                    throw new AssertionError("the player could not board the pod");
                }
                pod.damageHull(pod.maxHull());
            });
            ClientWait.screen(context, ContinuityScreen.class);
            context.runOnClient(client -> ClientSession.player(client).respawn());
            ClientWait.until(
                    context,
                    "the Continuity Event closed and the player alive",
                    client -> client.gui.screen() == null && client.player != null && client.player.isAlive());
            singleplayer.getConnection().waitForChunksDownload();
            ClientWait.worldDrawn(context);
            hold(context);
            screenshot(context, "spawn-6-back-after-a-wreck");
        }
    }

    private static Vec3 arrivalSpot(MinecraftServer server, BlockPos office) {
        CompletableFuture<Vec3> spot = ColonySpawns.firstArrival(
                server.overworld(), office, () -> CompletableFuture.failedFuture(new AssertionError()));
        server.managedBlock(spot::isDone);
        return spot.join();
    }

    private static void expectOnTheFloor(ClientGameTestContext context, BlockPos office, String when) {
        ClientWait.until(
                context,
                "the player on the office floor after " + when + " at " + office.toShortString(),
                client -> ClientSession.player(client).blockPosition().equals(office)
                        && ClientSession.player(client).onGround(),
                client -> "a player at " + ClientSession.player(client).position());
    }

    private void walkWest(ClientGameTestContext context, double x) {
        context.getInput().holdKey(options -> options.keyUp);
        while (context.computeOnClient(client -> ClientSession.player(client).getX()) > x) {
            tickFrames(context, 1);
        }
        context.getInput().releaseKey(options -> options.keyUp);
    }

    private void hold(ClientGameTestContext context) {
        tickFrames(context, FRAMES_HELD);
    }
}
