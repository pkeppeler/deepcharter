package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesData;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.Zones;
import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A player in the real world who comes down on a placed Note's zone (#2760), until the game sets it for their charter.
 */
public final class PlacedNoteScene {
    /** Rows they sink at each step, as a pod that bores. */
    private static final int STEP = 1;

    private static final int STEPS = 400;

    private PlacedNoteScene() {}

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    /** The first player founds a charter and is made to outlast the rock. */
    public static void prepare(TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.setPermanentlyInvulnerable(true);
            player.setGameMode(GameType.SURVIVAL);
            player.setNoGravity(true);
            Charters.found(server, player.getUUID(), "Pell, Orrin and Dace").ifPresent(refusal -> {
                throw new AssertionError("founding was refused: " + refusal);
            });
        });
    }

    /**
     * Sinks through the rock over {@code note}'s zone at the column {@code x}, {@code z}, and returns where it is set.
     */
    public static BlockPos comeDown(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PlacedNote note, int x, int z) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel level = TestLayers.level(server, note.layer());
            Zones.Span rows = note.rows(TestLayers.band(level, note.layer()));
            int over = note == PlacedNote.HYMN ? rows.high() - 4 : rows.high() + 36;
            player(server).teleportTo(x + 0.5, over, z + 0.5);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        for (int step = 0; step < STEPS; step++) {
            Optional<BlockPos> set = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = player(server);
                Optional<BlockPos> at = place(server, player.getUUID(), note);
                Zones.Span rows = note.rows(TestLayers.band(player.level(), note.layer()));
                if (at.isEmpty() && player.getBlockY() > rows.low() + 8) {
                    // arrived-ok: a row down, in chunks the player already holds
                    player.teleportTo(player.getX(), player.getY() - STEP, player.getZ());
                }
                return at;
            });
            if (set.isPresent()) {
                return set.get();
            }
            context.waitTicks(6); // tick-wait: a bore's pace, in which the server looks once
        }
        throw new AssertionError("no " + note + " was set at " + x + ", " + z);
    }

    private static Optional<BlockPos> place(MinecraftServer server, UUID player, PlacedNote note) {
        return Charters.charterOfOrThrow(server, player)
                .flatMap(charter -> PlacedNotesData.placeOf(server, charter.id(), note))
                .map(place -> place.sheet().at().pos());
    }

    /** A column on Convoy Nine's line near its head, from which nobody sees the ground there. */
    public static BlockPos overTheConvoy(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> {
            ConvoyNine.Stop stop = ConvoyNine.line(TestLayers.level(server, ConvoyNine.LAYER))
                    .stops()
                    .get(6);
            return new BlockPos(stop.x(), 0, stop.z());
        });
    }

    /**
     * Where a body {@code wide} and {@code high} fits, {@code least} to {@code most} blocks from {@code at}, with the
     * way to it open from {@code eye} blocks over its feet: the nearest to {@code least} and to the row of {@code at}.
     */
    public static Vec3 standBy(
            ServerLevel level, Vec3 at, double wide, double high, double eye, double least, double most) {
        ServerPlayer player = player(level.getServer());
        BlockPos middle = BlockPos.containing(at);
        int reach = (int) most;
        return BlockPos.betweenClosedStream(middle.offset(-reach, -3, -reach), middle.offset(reach, 5, reach))
                .map(Vec3::atBottomCenterOf)
                .filter(feet -> feet.distanceTo(at) >= least && feet.distanceTo(at) <= most)
                .filter(feet -> level.noBlockCollision(null, AABB.ofSize(feet.add(0, high / 2, 0), wide, high, wide)))
                .filter(feet -> level.clip(new ClipContext(
                                        feet.add(0, eye, 0),
                                        at,
                                        ClipContext.Block.VISUAL,
                                        ClipContext.Fluid.NONE,
                                        player))
                                .getType()
                        == HitResult.Type.MISS)
                .min(Comparator.comparingDouble(feet -> feet.distanceTo(at) + 2 * Math.abs(feet.y - at.y)))
                .orElseThrow(() -> new AssertionError("nobody can stand by " + at));
    }
}
