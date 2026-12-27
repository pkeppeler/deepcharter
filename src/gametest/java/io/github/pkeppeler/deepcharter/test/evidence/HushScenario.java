package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.creature.hush.Hush;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.BadgerWreck;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "hush" for #920: how the fight starts, alone, at the Badger's shrine in the real Quiet and by the
 * game's own light. The skin at rest over the grown-in wreck; a step that ripples it; the first cut that wakes it; it
 * comes down, holds the player and lets go of silence. The rest of the fight is "hush-cut-free" ({@link
 * HushCutFreeScenario}), so that each fits a job of the weekly run.
 */
public class HushScenario extends EvidenceScenario {
    static final double EYE = 1.62;
    /** Where the Prospector waits, blocks east of the wreck, under the bore. */
    static final int POD_EAST = 7;
    /** Blocks the flat ground before the shrine reaches south, and west of its middle. */
    private static final int APRON = 10;

    @Override
    protected String name() {
        return "hush";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            awaitWorld(context);
            HushShrineStage stage = new HushShrineStage(this);
            ClientChecks.withRenderDistance(context, HushShrineStage.RENDER_CHUNKS, () -> {
                stage.build(context, game);
                rest(context, game, stage);
                wakeAndHold(context, game, stage);
            });
        }
    }

    private void rest(ClientGameTestContext context, TestSingleplayerContext game, HushShrineStage stage) {
        screenshot(context, "hush-1-at-rest-over-the-shrine");
        stage.hold(context, 20);
        // Steps along the shrine's south side, which the skin over them answers.
        for (int step = 0; step < 24; step++) {
            double x = -7 + step * 0.4;
            look(game, stage.at(x, 8), stage.middle.add(x, 26, 1));
            context.waitTicks(2); // tick-wait: a walker's pace
            frame(context);
        }
        screenshot(context, "hush-2-a-step-ripples-it");
        frame(context);
    }

    private void wakeAndHold(ClientGameTestContext context, TestSingleplayerContext game, HushShrineStage stage) {
        look(game, stage.at(0.5, 4.6), stage.middle.add(0, 2, 0));
        stage.hold(context, 20);
        // It cuts, and goes on cutting under what comes down: the lesson, once.
        stage.until(
                context,
                game,
                "it is over the cutter",
                (player, wreck) -> player.attack(wreck),
                wreck -> lobe(wreck).depth() > 14);
        look(game, stage.at(0.5, 4.6), stage.middle.add(0.5, 14, 2));
        stage.hold(context, 5);
        screenshot(context, "hush-3-it-comes-down-on-the-noise");
        stage.until(
                context,
                game,
                "it holds the player",
                (player, wreck) -> player.attack(wreck),
                wreck -> wreck.level().players().stream().anyMatch(Hush::isHeld));
        stage.hold(context, 10);
        screenshot(context, "hush-4-it-holds-you");
        stage.until(
                context,
                game,
                "it lets go of silence",
                (player, wreck) -> {},
                wreck -> wreck.level().players().stream().noneMatch(Hush::isHeld));
        stage.hold(context, 60);
    }

    /** Generates the shrine, clears the apron before it and the bore beside it, and says where its middle stands. */
    static Vec3 shrine(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        player.getInventory().clearContent();
        ServerLevel level = TestLayers.level(server, BadgerShrine.LAYER);
        ChunkPos site = BadgerShrine.chunk(level.getSeed());
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                level.getChunk(site.x() + dx, site.z() + dz, ChunkStatus.FULL);
            }
        }
        LayerChain.Band band = TestLayers.band(level, BadgerShrine.LAYER);
        int floor = BadgerWreck.floor(level.getChunk(site.x(), site.z()), band)
                .orElseThrow(() -> new AssertionError("the shrine's chunk holds no offering"));
        BlockPos foot = BadgerShrine.at(site, POD_EAST, floor, 0);
        RoomCarver.carve(level, foot.offset(-3, -1, -2), foot.offset(2, -1, 2), Blocks.BASALT.defaultBlockState());
        RoomCarver.carve(
                level,
                foot.offset(-3, 0, -2),
                new BlockPos(
                        foot.getX() + 2, Zones.span(band, BadgerShrine.ZONE).high() + 24, foot.getZ() + 2),
                Blocks.AIR.defaultBlockState());
        // A flat apron before the shrine, so that a walk of a few steps meets no rock.
        BlockPos apron = BadgerShrine.at(site, -APRON, floor, 4);
        RoomCarver.carve(level, apron.below(), apron.offset(APRON + 6, -1, APRON), Blocks.BASALT.defaultBlockState());
        RoomCarver.carve(level, apron, apron.offset(APRON + 6, 9, APRON), Blocks.AIR.defaultBlockState());
        return Vec3.atLowerCornerOf(BadgerShrine.at(site, 0, floor, 0));
    }

    /** The Badger's wreck on the shrine whose middle is {@code middle}. */
    static PodEntity wreck(ServerLevel level, Vec3 middle) {
        List<PodEntity> wrecks = level.getEntitiesOfClass(
                PodEntity.class,
                AABB.ofSize(middle, 8, 8, 8),
                pod -> pod.chassis().equals(Chassis.BADGER));
        if (wrecks.size() != 1) {
            throw new AssertionError("one Badger wreck lies on the shrine, found " + wrecks);
        }
        return wrecks.getFirst();
    }

    static HushShape.Lobe lobe(PodEntity wreck) {
        return Hush.lobe(wreck).orElse(HushShape.Lobe.NONE);
    }

    static void look(TestSingleplayerContext game, Vec3 feet, Vec3 target) {
        Vec3 d = target.subtract(feet.add(0, EYE, 0));
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-d.y, Math.hypot(d.x, d.z)));
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.teleportTo(
                    TestLayers.level(server, BadgerShrine.LAYER), feet.x, feet.y, feet.z, Set.of(), yaw, pitch, true);
        });
    }
}
