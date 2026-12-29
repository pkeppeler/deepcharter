package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.CrawlerWreck;
import io.github.pkeppeler.deepcharter.wreck.SiphonChalk;
import java.util.List;
import java.util.function.DoublePredicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Evidence scenario "crawler-lead" for #713: Roz's chalk as it is read beside the siphon pipes that the world stood in
 * the Arteries, from the cockpit at both GUI sizes, at each distance it words by itself, and the objective line that
 * keeps it; then her Crawler past Checkpoint's gate by the light of its own lamp, a locator that reads it, and the
 * wreck on a Hauler's cable. The Crawler's model is a stand-in until its look is picked.
 */
public class CrawlerLeadScenario extends EvidenceScenario {
    private static final double EYE = 1.62;
    /** Chunks each way from the wreck that are searched for a pipe. */
    private static final int SEARCHED = 48;

    @Override
    protected String name() {
        return "crawler-lead";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            awaitWorld(context);
            CharterId charter = world.getServer().computeOnServer(CrawlerLeadScenario::ready);
            Vec3 place = world.getServer()
                    .computeOnServer(server ->
                            Vec3.atLowerCornerOf(CrawlerWreck.place(TestLayers.level(server, Checkpoint.LAYER))
                                    .orElseThrow()));
            fromTheCockpit(context, world, charter, pipe(world, place, away -> away > 150 && away < 400));
            atAPipe(context, world, pipe(world, place, away -> away > 560), "chalk-far");
            atAPipe(context, world, pipeStoodNear(world, place), "chalk-close");
            theWreck(context, world, charter, place);
        }
    }

    /** A crew with nothing else to do, so that the objective line is the Crawler's. */
    private static CharterId ready(MinecraftServer server) {
        ServerPlayer player = player(server);
        player.setGameMode(GameType.CREATIVE);
        player.setPermanentlyInvulnerable(true);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        Charters.found(server, player.getUUID(), "Lamp and Chalk");
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        HandbookChapters.all(server).stream()
                .flatMap(chapter -> chapter.value().directives().stream())
                .forEach(entry -> HandbookProgressData.get(server).complete(charter, entry.id()));
        ObjectiveMemory.change(player, memory -> memory.withFlown().withDrilled());
        TransmissionCatalog.all().forEach(sent -> TransmissionData.get(server).fire(charter, sent));
        return charter;
    }

    private void fromTheCockpit(
            ClientGameTestContext context, TestSingleplayerContext world, CharterId charter, BlockPos pipe) {
        Vec3 beside = Vec3.atBottomCenterOf(pipe.offset(-9, 3, 2));
        look(context, world, beside.add(-14, 4, 0), Vec3.atCenterOf(pipe.above(4)));
        settled(context);
        foot(world, pipe, false);
        world.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            PodEntity pod =
                    pod(server, TestEntities.create(PodRegistry.PROSPECTOR, player.level()), charter, beside, -90f);
            pod.setNoGravity(true);
            player.startRiding(pod, true, false);
        });
        ClientWait.until(
                context,
                "the pilot seated",
                client -> ClientSession.player(client).isPassenger());
        context.runOnClient(client -> {
            client.options.setCameraType(CameraType.FIRST_PERSON);
            ClientSession.player(client).setYRot(-90f);
        });
        settled(context);
        clear(context);
        foot(world, pipe, true);
        said(context);
        screenshot(context, "chalk-cockpit-427");
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(2); // tick-wait: the GUI takes the new window size on the next frame
        resizedStill(context, "chalk-cockpit-320");
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(90); // tick-wait: the line fades, and the objective line keeps it
        clear(context);
        context.waitTick();
        screenshot(context, "objective-line");
        world.getServer().runOnServer(server -> {
            PodEntity pod = TestEntities.vehicle(player(server), PodEntity.class);
            player(server).stopRiding();
            pod.discard();
        });
        ClientChecks.withHudHidden(context, () -> {
            look(context, world, Vec3.atCenterOf(pipe.offset(-3, 3, 2)), Vec3.atCenterOf(pipe.above(1)));
            settled(context);
            screenshot(context, "pipe-close-up");
        });
    }

    private void atAPipe(ClientGameTestContext context, TestSingleplayerContext world, BlockPos pipe, String still) {
        Vec3 eye = clearView(world, pipe);
        foot(world, pipe, false);
        look(context, world, eye, Vec3.atCenterOf(pipe.above(3)));
        settled(context);
        clear(context);
        foot(world, pipe, true);
        said(context);
        screenshot(context, still);
    }

    private void theWreck(ClientGameTestContext context, TestSingleplayerContext world, CharterId charter, Vec3 place) {
        // Behind the hall's rock, so that the wreck can come unseen.
        look(context, world, place.add(0, 3, -40), place.add(0, 3, -60));
        ClientWait.until(
                context,
                "the wreck in the bay",
                client -> !ClientSession.player(client)
                        .level()
                        .getEntitiesOfClass(PodEntity.class, new AABB(BlockPos.containing(place)).inflate(4))
                        .isEmpty());
        ClientChecks.withHudHidden(context, () -> {
            look(context, world, place.add(-30, 3, 1.5), place.add(0, 2, 0));
            settled(context);
            screenshot(context, "crawler-from-30-blocks");
            look(context, world, place.add(-11, 3, 1.5), place.add(0, 1.6, 0));
            settled(context);
            screenshot(context, "crawler-from-the-gate");
        });
        frame(context);
        world.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            PodEntity pod = pod(
                    server,
                    TestEntities.create(PodRegistry.PROSPECTOR, player.level()),
                    charter,
                    place.add(-30, 0, 0),
                    Direction.EAST.toYRot());
            ScannerPods.fit(server, player, pod, ComponentTrack.LOCATOR, 2);
            player.startRiding(pod, true, false);
        });
        context.waitTicks(60); // tick-wait: the locator takes its reading, and the panel shows it
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        clear(context);
        context.waitTicks(3); // tick-wait: the view changes
        screenshot(context, "locator-reads-crawler");
        world.getServer().runOnServer(server -> {
            PodEntity pod = TestEntities.vehicle(player(server), PodEntity.class);
            player(server).stopRiding();
            pod.discard();
        });
        look(context, world, place.add(-30, 7, 9), place.add(-19, 1, 0));
        settled(context);
        MockPlayer[] pilot = {null};
        world.getServer().runOnServer(server -> {
            ServerLevel level = TestLayers.level(server, Checkpoint.LAYER);
            List<PodEntity> pods =
                    level.getEntitiesOfClass(PodEntity.class, new AABB(BlockPos.containing(place)).inflate(4));
            if (pods.size() != 1) {
                throw new AssertionError("in Checkpoint's bay stand " + pods);
            }
            PodEntity wreck = pods.getFirst();
            PodEntity hauler = pod(
                    server,
                    TestEntities.create(PodRegistry.HAULER, level),
                    charter,
                    place.add(-6, 0, 0),
                    Direction.WEST.toYRot());
            pilot[0] = MockPlayers.join(server, "MockTow", level, hauler.position());
            pilot[0].player().startRiding(hauler, true, false);
            PodTowing.attach(hauler, wreck);
            pilot[0].setInput(Inputs.FORWARD);
        });
        ClientChecks.withHudHidden(context, () -> {
            for (int i = 0; i < 26; i++) {
                context.waitTicks(2); // tick-wait: the recording's pace
                frame(context);
            }
            screenshot(context, "crawler-on-the-cable");
        });
        world.getServer().runOnServer(server -> pilot[0].leave());
    }

    private static PodEntity pod(MinecraftServer server, PodEntity pod, CharterId charter, Vec3 at, float yaw) {
        ServerPlayer player = player(server);
        pod.setPos(at);
        pod.setYRot(yaw);
        player.level().addFreshEntity(pod); // arrived-ok: the player has arrived beside it
        PodComponents.register(pod, charter);
        ScannerPods.fit(server, player, pod, ComponentTrack.LIGHTS, 4);
        ScannerPods.fit(server, player, pod, ComponentTrack.SCANNER, 2);
        PodFuel.fillTank(pod);
        return pod;
    }

    /** The foot of the pipe nearest the wreck that lies as far from it as {@code far} asks. */
    private static BlockPos pipe(TestSingleplayerContext world, Vec3 place, DoublePredicate far) {
        return world.getServer().computeOnServer(server -> {
            ServerLevel level = TestLayers.level(server, Checkpoint.LAYER);
            int row = SiphonChalk.rivers(level).getFirst().surface() + 1;
            BlockPos from = BlockPos.containing(place);
            for (int ring = 0; ring <= SEARCHED; ring++) {
                for (int x = -ring; x <= ring; x++) {
                    for (int z = -ring; z <= ring; z++) {
                        if (Math.max(Math.abs(x), Math.abs(z)) != ring || !far.test(Math.hypot(x, z) * 16)) {
                            continue;
                        }
                        int chunkX = (from.getX() >> 4) + x;
                        int chunkZ = (from.getZ() >> 4) + z;
                        level.getChunk(chunkX, chunkZ);
                        for (BlockPos at : BlockPos.betweenClosed(
                                chunkX * 16, row, chunkZ * 16, chunkX * 16 + 15, row, chunkZ * 16 + 15)) {
                            if (level.getBlockState(at).is(ColonyKit.PIPE_BRASS)) {
                                return at.immutable();
                            }
                        }
                    }
                }
            }
            throw new AssertionError("no such pipe within " + SEARCHED + " chunks of the wreck");
        });
    }

    /** The pipe speaks once its foot stands: put in after its room is drawn, or the line fades before that. */
    private static void foot(TestSingleplayerContext world, BlockPos pipe, boolean stands) {
        world.getServer()
                .runOnServer(server -> TestLayers.level(server, Checkpoint.LAYER)
                        .setBlockAndUpdate(pipe, (stands ? ColonyKit.PIPE_BRASS : Blocks.AIR).defaultBlockState()));
    }

    /** Eyes in the open a few blocks from {@code pipe} with the whole lower pipe in sight. */
    private static Vec3 clearView(TestSingleplayerContext world, BlockPos pipe) {
        return world.getServer().computeOnServer(server -> {
            ServerLevel level = TestLayers.level(server, Checkpoint.LAYER);
            for (int away = 9; away >= 4; away--) {
                for (int turn = 0; turn < 16; turn++) {
                    double angle = turn * Math.PI / 8;
                    Vec3 eye = Vec3.atCenterOf(pipe).add(away * Math.cos(angle), 3, away * Math.sin(angle));
                    if (level.getBlockState(BlockPos.containing(eye)).isAir()
                            && isSeen(level, eye, pipe)
                            && isSeen(level, eye, pipe.above(4))) {
                        return eye;
                    }
                }
            }
            throw new AssertionError("no clear view of the pipe at " + pipe);
        });
    }

    private static boolean isSeen(ServerLevel level, Vec3 eye, BlockPos length) {
        BlockPos hit = level.clip(new ClipContext(
                        eye,
                        Vec3.atCenterOf(length),
                        ClipContext.Block.VISUAL,
                        ClipContext.Fluid.NONE,
                        CollisionContext.empty()))
                .getBlockPos();
        return hit.getX() == length.getX() && hit.getZ() == length.getZ();
    }

    /** This world has no pipe so near the wreck: one is stood on the river there as the world stands them. */
    private static BlockPos pipeStoodNear(TestSingleplayerContext world, Vec3 place) {
        return world.getServer().computeOnServer(server -> {
            ServerLevel level = TestLayers.level(server, Checkpoint.LAYER);
            BlockPos from = BlockPos.containing(place)
                    .atY(SiphonChalk.rivers(level).getFirst().surface() + 1);
            for (BlockPos at : BlockPos.spiralAround(from, 60, Direction.EAST, Direction.SOUTH)) {
                boolean open = !level.getFluidState(at.below()).isEmpty();
                for (int up = 0; open && up < 7; up++) {
                    open = level.getBlockState(at.above(up)).isAir();
                }
                if (!open) {
                    continue;
                }
                BlockPos foot = at.immutable();
                BlockPos.MutableBlockPos next = foot.mutable();
                while (level.getBlockState(next).isAir() && next.getY() < foot.getY() + 40) {
                    level.setBlockAndUpdate(
                            next, (next.equals(foot) ? ColonyKit.PIPE_BRASS : ColonyKit.PIPE).defaultBlockState());
                    next.move(Direction.UP);
                }
                return foot;
            }
            throw new AssertionError("no river within 60 blocks of the wreck");
        });
    }

    private static void said(ClientGameTestContext context) {
        ClientWait.until(context, "the chalk on the action bar", client -> {
            Component line = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
            return line != null && line.getString().startsWith("Chalk");
        });
        ClientWait.until(context, "the pipe drawn", ClientWait::isWorldDrawn);
    }

    /** Clears the screen of what is no part of the picture. */
    private static void clear(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.hud.setOverlayMessage(Component.empty(), false);
            client.gui.hud.getChat().clearMessages(false);
            client.gui.toastManager().clear();
            StepToast.dismissShown();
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

    private static ServerPlayer player(MinecraftServer server) {
        return SeatTakes.player(server);
    }
}
