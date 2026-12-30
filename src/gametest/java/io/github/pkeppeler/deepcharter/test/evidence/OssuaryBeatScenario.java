package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.layer.Beat;
import io.github.pkeppeler.deepcharter.layer.BeatTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "ossuary-beat" (#2813, ADR 0339): a pilot digs down through the bone of the Rib Vaults with the
 * game's own keys. At the first beat they hold the drill down and the hull is jarred; for the next two they
 * let go as the bars fill, pay nothing and dig on in the same slab.
 */
public class OssuaryBeatScenario extends EvidenceScenario {
    private static final int COLUMN = 1000;
    private static final int FLOOR = CampaignBands.LAYER_7.maxY() - 20;
    private static final int ROOM = 4;
    private static final int BED = 60;
    private static final int PERIOD = BeatTuning.DEFAULT.periods().getFirst();

    @Override
    protected String name() {
        return "ossuary-beat";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            awaitWorld(context);
            EvidenceWorld.pin(context, world);
            board(context, world);
            // The first slab brings Hal's word on it, and the steps done till now: both are over before the film.
            ClientWait.until(context, "a while without a beat", client -> {
                int until = beat(client).until();
                return until > 120 && until < 200;
            });
            context.getInput().holdKey(options -> options.keySprint);
            context.waitTicks(60); // tick-wait: a slab is bored
            context.getInput().releaseKey(options -> options.keySprint);
            // tick-wait: what the slab brought is shown and put away
            context.waitTicks(340);
            context.runOnClient(client -> {
                client.gui.hud.getChat().clearMessages(false);
                TransmissionOverlay.reset();
            });
            // One uncut stretch at the speed of play: the drill is held through the first beat, and let go for the
            // next two.
            ClientWait.until(
                    context, "the first beat near", client -> beat(client).until() <= 80);
            long first = context.computeOnClient(client -> beat(client).number()) + 1;
            context.getInput().holdKey(options -> options.keySprint);
            filmAtSpeed(context, 2 * PERIOD + 140, () -> {
                Beat beat = context.computeOnClient(OssuaryBeatScenario::beat);
                boolean rests = (beat.until() <= 5 && beat.number() >= first)
                        || (beat.number() > first && beat.since() < BeatTuning.DEFAULT.stroke() + 2);
                if (rests) {
                    context.getInput().releaseKey(options -> options.keySprint);
                } else {
                    context.getInput().holdKey(options -> options.keySprint);
                }
            });
            // The stills, over two more beats: one kept, one that jars.
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            still(context, "let-go", beat -> beat.until() <= 10, false);
            still(context, "the-beat-passes", Beat::strikes, false);
            still(context, "swelling", beat -> !beat.strikes() && beat.until() <= 14, true);
            still(context, "jarred", beat -> beat.strikes() && beat.since() > 5, true);
            context.getInput().releaseKey(options -> options.keySprint);
            // The smallest screen, as the next one swells.
            context.getInput().resizeWindow(640, 480);
            ClientWait.until(context, "the beat near", client -> beat(client).until() <= 16);
            resizedStill(context, "swelling-320x240");
            context.getInput().resizeWindow(854, 480);
        }
    }

    private void still(ClientGameTestContext context, String name, Predicate<Beat> asked, boolean drills) {
        if (drills) {
            context.getInput().holdKey(options -> options.keySprint);
        } else {
            context.getInput().releaseKey(options -> options.keySprint);
        }
        ClientWait.until(context, name, client -> asked.test(beat(client)));
        screenshot(context, name);
    }

    private static Beat beat(Minecraft client) {
        return Beat.at(ClientSession.player(client).level().getGameTime(), 0);
    }

    // seats-pod: the room is cut in unlit bone and the pod brings its own lamp, so no seat waits on the light
    private static void board(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            player(server).setGameMode(GameType.SPECTATOR);
            player(server).teleportTo(server.overworld(), COLUMN, FLOOR + 3, COLUMN, Set.of(), 0f, 0f, true);
        });
        ClientWait.arrived(context, world.getServer());
        world.getServer().runOnServer(server -> {
            ServerLevel level = server.overworld();
            BlockPos at = new BlockPos(COLUMN, FLOOR, COLUMN);
            for (BlockPos pos :
                    BlockPos.betweenClosed(at.offset(-ROOM - 1, -BED, -ROOM - 1), at.offset(ROOM + 1, 8, ROOM + 1))) {
                boolean open = pos.getY() >= FLOOR
                        && pos.getY() < FLOOR + 7
                        && Math.abs(pos.getX() - COLUMN) <= ROOM
                        && Math.abs(pos.getZ() - COLUMN) <= ROOM;
                level.setBlock(
                        pos,
                        open ? Blocks.AIR.defaultBlockState() : LayerBlocks.PHOSPHORITE.defaultBlockState(),
                        Block.UPDATE_ALL);
            }
            ServerPlayer player = player(server);
            player.setGameMode(GameType.SURVIVAL);
            PodEntity hauler = TestEntities.create(PodRegistry.HAULER, level);
            hauler.setPos(COLUMN + 1, FLOOR, COLUMN + 1);
            level.addFreshEntity(hauler); // arrived-ok: the client waited for this place as a spectator just now
            for (ComponentTrack track : ComponentTrack.values()) {
                if (hauler.chassis().takes(track) && track != ComponentTrack.BRACE) {
                    ScannerPods.fit(server, player, hauler, track, Math.min(track.maxTier(), 4));
                }
            }
            PodCoolant.setQuenches(hauler, PodCoolant.capacity(hauler));
            hauler.setFuel(100f);
            hauler.setHull(hauler.maxHull());
            if (!player.startRiding(hauler)) {
                throw new AssertionError("the player could not mount the Hauler");
            }
        });
        ClientWait.until(
                context,
                "the pilot in the Hauler",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        // tick-wait: what the boarding brings (steps done, hints, a transmission) is said and put away first
        context.waitTicks(60);
        context.runOnClient(client -> {
            client.gui.hud.getChat().clearMessages(false);
            TransmissionOverlay.reset();
            // A pilot this deep has no first steps left to be told.
            ObjectiveHud.toggle();
            ClientSession.player(client).setXRot(25f);
        });
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
