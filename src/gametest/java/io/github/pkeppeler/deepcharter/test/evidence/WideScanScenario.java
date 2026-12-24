package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TopScanner;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evidence scenario "wide-scan" for #2291: a Badger stands in layer 1 of a real seed, facing east, and is given
 * scanner 3, 4 and 5 in turn. After each the explored map is shot, and the recording is the box of tier 5 filling in.
 */
public class WideScanScenario extends EvidenceScenario {
    private static final Logger LOGGER = LoggerFactory.getLogger(WideScanScenario.class);
    private static final String SEED = "deepcharter-design-tour";
    /** Away from the colony. */
    private static final int X = 400;

    private static final int Z = 400;
    private static final int DEPTH_IN_LAYER = 90;
    /** Longer than two scans of sheets. */
    private static final int SHEET_TICKS = 60;

    /** The recording's frames, and the ticks between them: a first box takes about 134 ticks. */
    private static final int FILL_FRAMES = 80;

    private static final int TICKS_A_FRAME = 2;

    @Override
    protected String name() {
        return "wide-scan";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed(SEED))
                .create()) {
            awaitWorld(context);
            TestServerContext server = singleplayer.getServer();
            BlockPos stand = server.computeOnServer(minecraft -> {
                ServerPlayer player = minecraft.getPlayerList().getPlayers().getFirst();
                ServerLevel level = TestLayers.level(minecraft, 1);
                BlockPos at = new BlockPos(X, TestLayers.band(level, 1).maxY() - DEPTH_IN_LAYER, Z);
                player.setGameMode(GameType.CREATIVE);
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                player.teleportTo(level, X + 0.5, at.getY(), Z + 0.5, Set.of(), -90f, 0f, true);
                return at;
            });
            ClientWait.arrived(context, server);
            int podId = server.computeOnServer(
                    minecraft -> board(minecraft.getPlayerList().getPlayers().getFirst(), stand));
            context.waitTicks(40);
            context.runOnClient(client -> TopScanner.allow(clientPod(podId)));
            context.getInput().resizeWindow(1280, 720);
            fit(context, server, 3);
            shots(context, "tier-3", stand);
            fit(context, server, 4);
            context.waitTicks(20);
            shot(context, "00-cockpit-tier-4");
            shots(context, "tier-4", stand);

            context.getInput().resizeWindow(854, 480);
            open(context, screen -> {
                screen.enlarge(3);
                screen.showAllDepths(false);
                screen.zoomTo(4);
                screen.moveTo(stand);
            });
            server.runOnServer(
                    minecraft -> fit(minecraft.getPlayerList().getPlayers().getFirst(), 5));
            for (int i = 0; i < FILL_FRAMES; i++) {
                context.waitTicks(TICKS_A_FRAME - 1);
                frame(context);
            }
            close(context);
            context.getInput().resizeWindow(1280, 720);
            context.waitTicks(SHEET_TICKS);
            shot(context, "00-cockpit-tier-5");
            shots(context, "tier-5", stand);
        }
    }

    private static PodEntity clientPod(int id) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null && level.getEntity(id) instanceof PodEntity pod) {
            return pod;
        }
        throw new AssertionError("the client has no pod " + id);
    }

    private static int board(ServerPlayer player, BlockPos stand) {
        ServerLevel level = player.level();
        PodEntity pod = TestEntities.create(PodRegistry.BADGER, level);
        for (BlockPos pos : BlockPos.betweenClosed(stand.offset(-2, 0, -2), stand.offset(2, 3, 2))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        pod.setPos(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        pod.setYRot(Direction.EAST.toYRot());
        pod.setFuel(100f);
        pod.setNoGravity(true);
        TopScanner.allow(pod);
        level.addFreshEntity(pod); // arrived-ok: the caller waited for the player to arrive
        for (ComponentTrack track : List.of(
                ComponentTrack.LIGHTS,
                ComponentTrack.MAP_MEMORY,
                ComponentTrack.MAP_ABOVE,
                ComponentTrack.MAP_OUTLINES)) {
            ScannerPods.fit(level.getServer(), player, pod, track, 1);
        }
        if (!player.startRiding(pod)) {
            throw new AssertionError("the player could not mount the pod");
        }
        return pod.getId();
    }

    private static void fit(ServerPlayer player, int tier) {
        ScannerPods.fit(player.level().getServer(), player, TestEntities.vehicle(player, PodEntity.class), tier);
    }

    private static void fit(ClientGameTestContext context, TestServerContext server, int tier) {
        server.runOnServer(
                minecraft -> fit(minecraft.getPlayerList().getPlayers().getFirst(), tier));
        context.waitTicks(SHEET_TICKS);
    }

    /** The three views, each enlarged in turn, with the cuts through the pod. */
    private void shots(ClientGameTestContext context, String tier, BlockPos stand) {
        open(context, screen -> {
            screen.showAllDepths(false);
            screen.zoomTo(4);
            screen.moveTo(stand);
            screen.enlarge(1);
        });
        shot(context, tier + "-1-the-way-it-faces");
        context.runOnClient(client -> screen(client.gui.screen()).enlarge(2));
        shot(context, tier + "-2-across-it");
        context.runOnClient(client -> screen(client.gui.screen()).enlarge(3));
        shot(context, tier + "-3-from-above");
        close(context);
    }

    private static void open(ClientGameTestContext context, Consumer<ExploredViewScreen> set) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the explored map open", client -> client.gui.screen() instanceof ExploredViewScreen);
        context.runOnClient(client -> set.accept(screen(client.gui.screen())));
        context.waitTicks(SHEET_TICKS);
    }

    private static void close(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the explored map closed", client -> client.gui.screen() == null);
    }

    /** Larger than an evidence frame: the map is judged at the size it is played at. */
    private void shot(ClientGameTestContext context, String name) {
        context.waitTicks(10);
        LOGGER.info("wide-scan: {}", name);
        context.takeScreenshot(
                TestScreenshotOptions.of(name).withSize(1280, 720).withDestinationDir(screenshotsDir()));
    }

    private static ExploredViewScreen screen(@Nullable Screen screen) {
        if (screen instanceof ExploredViewScreen explored) {
            return explored;
        }
        throw new AssertionError("the explored map is not open: " + screen);
    }
}
