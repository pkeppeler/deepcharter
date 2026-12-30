package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.FixedPlace;
import io.github.pkeppeler.deepcharter.layer.FixedSites;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.HotRock;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.suit.HeatBelow;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ChatLines;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "magma-crew" (#2717): what a crew in a Hauler reads and sees on its way into layer 6. The tier 5
 * rows at the upgrade terminal, the bore out of layer 5 filmed from the seat, the lines on hot rock and the hull that
 * each slab leaves, the same at the narrowest window, an open river from its bank and from the air, and Checkpoint's
 * gate from inside the hall.
 */
public class MagmaCrewScenario extends EvidenceScenario {
    private static final int LAYER = 6;
    private static final int COLUMN = 1000;
    private static final int CHUNKS = 5;
    private static final double EYE = 1.62;
    private static final int CRUST_TOP = CampaignBands.LAYER_5.minY() + CampaignBands.crustRows();
    /** Ticks of the bore that are filmed at most, two to a frame. */
    private static final int MOST_FILMED = 600;

    @Override
    protected String name() {
        return "magma-crew";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            awaitWorld(context);
            tierFiveRows(context, world.getServer());
            theWayDown(context, world);
            ClientChecks.withHudHidden(context, () -> {
                theRiver(context, world);
                theGateFromInside(context, world);
            });
        }
    }

    // seats-pod: it parks a pod on the pad with nobody aboard, so no seat waits on the light
    private void tierFiveRows(ClientGameTestContext context, TestServerContext server) {
        BlockPos terminal = server.computeOnServer(world -> {
            BlockPos at = RefusalScene.stage(world);
            ServerPlayer player = RefusalScene.player(world);
            player.setPermanentlyInvulnerable(true);
            PodEntity hauler = TestEntities.create(PodRegistry.HAULER, world.overworld());
            hauler.setPos(player.position().add(0, 0, 5));
            world.overworld().addFreshEntity(hauler);
            for (ComponentTrack track : List.of(ComponentTrack.DRILL, ComponentTrack.RADIATOR, ComponentTrack.HULL)) {
                ScannerPods.fit(world, player, hauler, track, 4);
            }
            // The messages of the layers above are past for a crew this deep, and would cover the stills.
            TransmissionTriggers.passTo(
                    world, RefusalScene.charter(world), LAYER, Zones.count(LAYER) - 1, true, List.of());
            return at;
        });
        // tick-wait: the notes of the steps done just now leave the screen
        context.waitTicks(300);
        RefusalScene.open(context, server, terminal, TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen.class);
        for (ComponentTrack track : List.of(ComponentTrack.DRILL, ComponentTrack.RADIATOR, ComponentTrack.HULL)) {
            RefusalScene.press(context, track.name());
            context.waitTicks(40); // tick-wait: the page types itself out
            screenshot(context, "tier-5-" + track.id());
        }
        context.setScreen(() -> null);
    }

    /** Bores from the last floor of layer 5 down into the Cinder Crust, filmed, and on through hot rock. */
    private void theWayDown(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            player(server).setGameMode(GameType.SPECTATOR);
            player(server).teleportTo(server.overworld(), COLUMN, CRUST_TOP + 3, COLUMN, Set.of(), 0f, 0f, true);
        });
        ClientWait.arrived(context, world.getServer());
        world.getServer().runOnServer(server -> {
            ServerLevel level = server.overworld();
            BlockPos at = new BlockPos(COLUMN, CRUST_TOP, COLUMN);
            for (BlockPos pos : BlockPos.betweenClosed(at.offset(-6, 0, -6), at.offset(6, 8, 6))) {
                boolean wall = Math.abs(pos.getX() - at.getX()) > 4
                        || Math.abs(pos.getZ() - at.getZ()) > 4
                        || pos.getY() > at.getY() + 6;
                level.setBlock(
                        pos,
                        wall ? LayerBlocks.HORNFELS.defaultBlockState() : Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_ALL);
            }
            // Plain scoria in the pod's way, so that no lava of the layer's stops the film.
            for (BlockPos pos : BlockPos.betweenClosed(
                    at.atY(CampaignBands.LAYER_6.maxY() - 40).offset(-4, 0, -4),
                    at.atY(CampaignBands.LAYER_6.maxY()).offset(4, 0, 4))) {
                level.setBlock(pos, LayerBlocks.SCORIA.defaultBlockState(), Block.UPDATE_ALL);
            }
            ServerPlayer player = player(server);
            player.setGameMode(GameType.SURVIVAL);
            PodEntity hauler = TestEntities.create(PodRegistry.HAULER, level);
            hauler.setPos(COLUMN + 1, CRUST_TOP, COLUMN + 1);
            level.addFreshEntity(hauler); // arrived-ok: the client waited for this place as a spectator just now
            for (ComponentTrack track : ComponentTrack.values()) {
                if (hauler.chassis().takes(track)) {
                    ScannerPods.fit(server, player, hauler, track, Math.min(track.maxTier(), 4));
                }
            }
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
        context.waitTicks(300);
        context.runOnClient(client -> {
            client.gui.hud.getChat().clearMessages(false);
            TransmissionOverlay.reset();
            ClientSession.player(client).setXRot(25f);
        });
        theLinesOverTheBreach(context, world);
        context.getInput().holdKey(options -> options.keySprint);
        boolean seared = false;
        for (int filmed = 0; filmed < MOST_FILMED && !said(context, "Hot rock"); filmed += 2) {
            frame(context);
            context.waitTicks(2); // tick-wait: two ticks to a frame of the film
            if (!seared && context.computeOnClient(client -> CockpitHud.heat() > 0)) {
                // The first slab: the gauge has jumped, and the chat says why.
                screenshot(context, "first-hot-slab");
                seared = true;
            }
        }
        ClientWait.until(context, "the line on hot rock", client -> isSaid(client.gui.hud, "Hot rock"));
        tickFrames(context, 6);
        screenshot(context, "hot-rock-from-the-seat");
        int row = CampaignBands.LAYER_6.maxY() - 14;
        ClientWait.until(
                context,
                "the Hauler ten slabs down",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod && pod.getY() < row);
        screenshot(context, "hull-after-hot-rock");
        // Hull enough to bore on until the line, said every ten seconds, comes again.
        world.getServer().runOnServer(server -> {
            PodEntity hauler = TestEntities.vehicle(player(server), PodEntity.class);
            hauler.setHull(hauler.maxHull());
        });
        context.getInput().resizeWindow(320, 240);
        context.waitTicks(100); // tick-wait: the line of before the still is gone
        // The first slab once more, for this window.
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
        world.getServer().runOnServer(server -> ReadMarks.unmark(player(server), HotRock.FIRST_CUT_MARK));
        ClientWait.until(context, "the first slab's line again", client -> isInChat(client, "each slab you bore"));
        resizedStill(context, "first-hot-slab-at-320x240");
        ClientWait.until(context, "the line on hot rock again", client -> isSaid(client.gui.hud, "Hot rock"));
        context.waitTicks(6); // tick-wait: the line fades in
        resizedStill(context, "hot-rock-at-320x240");
        context.getInput().resizeWindow(854, 480);
        world.getServer().runOnServer(server -> {
            PodEntity hauler = TestEntities.vehicle(player(server), PodEntity.class);
            hauler.setHull(3.5f * HotRock.hullPerSlab(hauler, LayerBlocks.SCORIA.defaultBlockState()));
        });
        ClientWait.until(context, "the line on a low hull", client -> isSaid(client.gui.hud, "Hot rock: 80 a slab"));
        screenshot(context, "low-hull-in-hot-rock");
        context.getInput().releaseKey(options -> options.keySprint);
        context.waitTicks(20); // tick-wait: as above
        world.getServer().runOnServer(server -> {
            PodEntity hauler = TestEntities.vehicle(player(server), PodEntity.class);
            player(server).stopRiding();
            hauler.discard();
            player(server).setGameMode(GameType.SPECTATOR);
        });
    }

    /** What the pod and the suit lack for the ground below, as the pilot reads it over the last crust. */
    private void theLinesOverTheBreach(ClientGameTestContext context, TestSingleplayerContext world) {
        // The camera came here without a pod, and was told what somebody on foot is.
        world.getServer().runOnServer(server -> ReadMarks.unmark(player(server), HeatBelow.TOLD_MARK));
        ClientWait.until(
                context,
                "both lines over the breach",
                client -> isInChat(client, "Your pod needs") && isInChat(client, "your suit has"));
        screenshot(context, "over-the-breach");
        context.getInput().resizeWindow(320, 240);
        context.waitTicks(20); // tick-wait: the readouts are laid out for the new window
        resizedStill(context, "over-the-breach-at-320x240");
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(20); // tick-wait: as above
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
    }

    private static boolean isInChat(Minecraft client, String words) {
        return ChatLines.received(client).stream().anyMatch(line -> line.contains(words));
    }

    private static boolean said(ClientGameTestContext context, String start) {
        return context.computeOnClient(client -> isSaid(client.gui.hud, start));
    }

    private static boolean isSaid(Object hud, String start) {
        HudOverlayAccess bar = (HudOverlayAccess) hud;
        Component line = bar.deepcharter$overlayMessage();
        // The bar keeps the text of a line that is gone: the time left tells one that still shows.
        return line != null
                && bar.deepcharter$overlayMessageTime() > 20
                && line.getString().startsWith(start);
    }

    /** The widest open river near the column: from its bank, and from over it. */
    private void theRiver(ClientGameTestContext context, TestSingleplayerContext world) {
        BlockPos bank = world.getServer().computeOnServer(MagmaCrewScenario::bank);
        Vec3 river = world.getServer().computeOnServer(server -> middleOfLava(TestLayers.level(server, LAYER), bank));
        Vec3 eye = Vec3.atCenterOf(bank).add(0, EYE, 0);
        // Past the river's middle, so that the far bank and the pillars are in the picture.
        Vec3 away = river.subtract(eye).multiply(1, 0, 1).normalize();
        look(context, world, eye, eye.add(away.scale(14)).add(0, -3, 0));
        settled(context, "river-from-the-bank");
        Vec3 over = eye.add(0, 5, 0);
        look(context, world, over, over.add(away.scale(14)).add(0, -7, 0));
        settled(context, "river-from-the-air");
    }

    /** The place to stand, in the Arteries, with the most open lava within ten blocks at its feet. */
    private static BlockPos bank(MinecraftServer server) {
        ServerLevel level = TestLayers.level(server, LAYER);
        for (int dx = -CHUNKS; dx <= CHUNKS; dx++) {
            for (int dz = -CHUNKS; dz <= CHUNKS; dz++) {
                level.getChunk((COLUMN >> 4) + dx, (COLUMN >> 4) + dz);
            }
        }
        Zones.Span rows = Zones.span(TestLayers.band(level, LAYER), 1);
        int reach = CHUNKS * 16 - 16;
        BlockPos best = BlockPos.ZERO;
        int most = 0;
        for (int x = COLUMN - reach; x <= COLUMN + reach; x += 2) {
            for (int z = COLUMN - reach; z <= COLUMN + reach; z += 2) {
                for (int y = rows.low() + 2; y <= rows.high() - 9; y++) {
                    BlockPos at = new BlockPos(x, y, z);
                    BlockState under = level.getBlockState(at.below());
                    if (under.is(LayerBlocks.SCORIA) && level.getBlockState(at).isAir()) {
                        int lava = lavaRound(level, at);
                        if (lava > most) {
                            most = lava;
                            best = at;
                        }
                    }
                }
            }
        }
        if (most == 0) {
            throw new AssertionError("no river near " + COLUMN);
        }
        return best;
    }

    /** Cells of lava with eight open rows over them, in the row under {@code at} or the one below it. */
    private static int lavaRound(ServerLevel level, BlockPos at) {
        int lava = 0;
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-10, -2, -10), at.offset(10, -1, 10))) {
            if (level.getBlockState(pos).is(Blocks.LAVA)
                    && level.getBlockState(pos.above()).isAir()
                    && level.getBlockState(pos.above(8)).isAir()) {
                lava++;
            }
        }
        return lava;
    }

    private static Vec3 middleOfLava(ServerLevel level, BlockPos bank) {
        Vec3 sum = Vec3.ZERO;
        int lava = 0;
        for (BlockPos pos : BlockPos.betweenClosed(bank.offset(-10, -2, -10), bank.offset(10, -1, 10))) {
            if (level.getBlockState(pos).is(Blocks.LAVA)
                    && level.getBlockState(pos.above()).isAir()) {
                sum = sum.add(Vec3.atCenterOf(pos));
                lava++;
            }
        }
        return sum.scale(1.0 / lava);
    }

    /** The bay behind Checkpoint's gate, from its far end. */
    private void theGateFromInside(ClientGameTestContext context, TestSingleplayerContext world) {
        BlockPos middle = world.getServer()
                .computeOnServer(server -> FixedSites.middle(TestLayers.level(server, LAYER), FixedPlace.CHECKPOINT)
                        .orElseThrow());
        look(context, world, Vec3.atCenterOf(middle.offset(20, 5, 6)), Vec3.atCenterOf(middle.offset(0, 4, 0)));
        settled(context, "checkpoint-bay-by-its-own-light");
        world.getServer().runOnServer(server -> {
            ServerLevel level = TestLayers.level(server, LAYER);
            PodEntity hauler = TestEntities.create(PodRegistry.HAULER, level);
            hauler.setPos(Vec3.atBottomCenterOf(middle.offset(13, 0, 0)));
            hauler.setYRot(90);
            level.addFreshEntity(hauler); // arrived-ok: the player waited for this place just now
            ScannerPods.fit(server, player(server), hauler, ComponentTrack.LIGHTS, 4);
        });
        // tick-wait: the lights part sets its light block and the beam reaches full length over the pod's next ticks
        context.waitTicks(60);
        settled(context, "checkpoint-bay-and-gate");
    }

    private static void look(ClientGameTestContext context, TestSingleplayerContext world, Vec3 eye, Vec3 target) {
        teleportLooking(world, eye.add(0, -EYE, 0), eye, target);
        ClientWait.arrived(context, world.getServer());
    }

    private void settled(ClientGameTestContext context, String name) {
        ClientWait.until(context, "the world drawn for " + name, ClientWait::isWorldDrawn);
        // tick-wait: a light resend redraws sections that already count as drawn
        context.waitTicks(40);
        ClientWait.until(context, "the world drawn again for " + name, ClientWait::isWorldDrawn);
        screenshot(context, name);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return RefusalScene.player(server);
    }
}
