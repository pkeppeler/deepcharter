package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.test.evidence.ScanMarksScenario;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for the big view's {@code HEARD} and {@code VOID} lines (#2160), on the narrowest GUI: with lava all
 * along the lower rows of the scan, where the lines would stand, neither is ever written over it, in the plain view or
 * at any scale of the remembered map.
 */
public class ScanMarksLinesClientTest implements FabricClientGameTest {
    private static final int GUI_SCALE = 2;
    private static final int FEET_Y = TestLayers.worldY(1, 100);
    /** The highest row of lava, under the cave's bed. */
    private static final int LAVA_TOP = FEET_Y - 18;

    private static final int LAVA_BOTTOM = FEET_Y - 32;
    /** More scales than the map's ladder has. */
    private static final int SCALES = 16;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.getInput().resizeWindow(320 * GUI_SCALE, 240 * GUI_SCALE);
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            context.waitTicks(40);
            ScanMarksScenario.stage(context, singleplayer);
            try {
                lay(context, singleplayer);
                plainView(context);
                rememberedMap(context, singleplayer);
            } finally {
                ScanMarksScenario.release();
            }
        }
    }

    private static void lay(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            BlockPos.betweenClosed(new BlockPos(0, LAVA_BOTTOM, -24), new BlockPos(0, LAVA_TOP, 24))
                    .forEach(pos -> one.setBlock(pos, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS));
        });
        ClientWait.until(
                context,
                "the lava on the client",
                client -> client.level != null
                        && client.level
                                .getBlockState(new BlockPos(0, LAVA_TOP, 24))
                                .is(Blocks.LAVA));
        context.waitTicks(ScannerTuning.DEFAULT.rescanTicks() + 2);
    }

    private static void plainView(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ScannerViewScreen.class);
        context.waitTicks(2);
        context.takeScreenshot("scan-marks-lines-plain");
        List<String> over = context.computeOnClient(client -> {
            ScannerViewScreen view = ClientSession.screen(client, ScannerViewScreen.class);
            int lavaUp = LAVA_TOP
                    - TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                            .blockPosition()
                            .getY();
            return overLava(
                    view,
                    (x, y) ->
                            view.cellAt(x, y).filter(cell -> cell[1] <= lavaUp).isPresent());
        });
        require(over.isEmpty(), "the plain view writes over lava: " + over);
        require(
                context.computeOnClient(client -> lines(ClientSession.screen(client, ScannerViewScreen.class))
                                .size())
                        == 2,
                "both lines still have room over the lava");
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the plain view closed", client -> client.gui.screen() == null);
    }

    private static void rememberedMap(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            ScannerPods.mapParts(false).forEach(part -> ScannerPods.fit(server, player, pod, part, 1));
        });
        ClientWait.until(
                context,
                "the map parts on the client's pod",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && MapFeatures.of(pod).outlines());
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ClientWait.until(
                context,
                "the whole remembered map",
                client ->
                        !ClientSession.screen(client, ExploredViewScreen.class).loading());
        // The scan's own view: the pod faces south.
        context.runOnClient(
                client -> ClientSession.screen(client, ExploredViewScreen.class).enlarge(2));
        List<String> over = new ArrayList<>();
        for (int scale = 0; scale < SCALES; scale++) {
            int at = scale;
            context.runOnClient(client ->
                    ClientSession.screen(client, ExploredViewScreen.class).zoomTo(at));
            context.waitTicks(2);
            over.addAll(context.computeOnClient(client -> {
                ExploredViewScreen map = ClientSession.screen(client, ExploredViewScreen.class);
                return overLava(
                                map,
                                (x, y) -> map.scanFrame()
                                                .filter(frame -> x >= frame.left()
                                                        && x < frame.right()
                                                        && y >= frame.top()
                                                        && y < frame.bottom())
                                                .isPresent()
                                        && map.blockAt(x, y)
                                                .filter(pos -> pos.getY() <= LAVA_TOP && pos.getY() >= LAVA_BOTTOM)
                                                .filter(pos -> Math.abs(pos.getZ()) <= 24)
                                                .isPresent())
                        .stream()
                        .map(line -> "scale " + at + ": " + line)
                        .toList();
            }));
        }
        require(over.isEmpty(), "the map writes over lava: " + over);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    private static List<DrawnText.Drawn> lines(Screen screen) {
        return DrawnText.of(screen, -1, -1).stream()
                .filter(text -> text.text().startsWith("VOID ") || text.text().startsWith("ARMOR STAND"))
                .toList();
    }

    /** The lines of {@code screen} with a pixel that {@code lava} says lies on lava. */
    private static List<String> overLava(Screen screen, BiPredicate<Double, Double> lava) {
        List<String> over = new ArrayList<>();
        for (DrawnText.Drawn line : lines(Objects.requireNonNull(screen))) {
            boolean covers = false;
            for (int x = line.box().x(); x < line.box().right(); x++) {
                for (int y = line.box().y(); y < line.box().y() + line.box().height(); y++) {
                    covers |= lava.test(x + 0.5, y + 0.5);
                }
            }
            if (covers) {
                over.add(line.text() + " at " + line.box());
            }
        }
        return over;
    }
}
