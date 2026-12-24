package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen.Written;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Client GameTest for the explored map (#2264): what M opens with each map part, that Map memory shows what was
 * explored before it was fitted and nothing that was not, that the scan of now is told from what is remembered, that
 * the crosshair is moved by a click and by Shift and the wheel and never by a drag, that a pod outside the cut says so,
 * and that a find's worth is named. A quest popup waits until the map closes.
 */
public class ExploredViewClientTest implements FabricClientGameTest {
    private static final int[] SMALL_WINDOW = {640, 480};
    /** Out of the reach of a tier 1 scan of the gold, along the plane it lies in. */
    private static final int MOVED = 20;

    private static final int CLICK_OFFSET = 30;
    private static final int DRAG = 20;

    /** GUI pixels from the scan's frame in which a label is read as the frame's. */
    private static final int AT_EDGE = 4;

    /** Blocks to a place where nothing else is in the map. */
    private static final int FAR = 1200;

    /** More blocks than half a cut is thick. */
    private static final int OFF_THE_CUT = 7;

    private static final int[] FINDS_BESIDE = {1, 7};

    private static PodEntity pod(ServerPlayer player) {
        return TestEntities.vehicle(player, PodEntity.class);
    }

    private static void fit(TestServerContext server, ComponentTrack track) {
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            ScannerPods.fit(minecraftServer, player, pod(player), track, 1);
        });
    }

    private static ExploredViewScreen open(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the explored map open", client -> client.gui.screen() instanceof ExploredViewScreen);
        return context.computeOnClient(client -> {
            if (client.gui.screen() instanceof ExploredViewScreen screen) {
                return screen;
            }
            throw new AssertionError("the explored map closed by itself");
        });
    }

    private static void close(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    /** What the map reads at {@code pos}, which is brought to the middle of the large view. */
    private static String read(ClientGameTestContext context, ExploredViewScreen screen, BlockPos pos) {
        context.runOnClient(client -> screen.look(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
        context.waitTicks(2);
        return context.computeOnClient(client -> {
            int[] middle = screen.middle();
            return screen.hover(middle[0] + 0.5, middle[1] + 0.5)
                    .map(Component::getString)
                    .orElse("nothing");
        });
    }

    /** Whether the block in the middle of the large view is in the scan of now. */
    private static boolean scannedNow(ClientGameTestContext context, ExploredViewScreen screen) {
        return context.computeOnClient(client -> {
            int[] middle = screen.middle();
            return screen.isScannedNow(middle[0] + 0.5, middle[1] + 0.5).orElse(false);
        });
    }

    private static void fits(ClientGameTestContext context, ExploredViewScreen screen, String what) {
        for (int[] line : context.computeOnClient(client -> screen.lineWidths())) {
            require(line[0] <= line[1], "%s: a line of %d px has %d".formatted(what, line[0], line[1]));
        }
    }

    /** What the view says of a pod off its cut, or "in the cut". */
    private static String podAway(ClientGameTestContext context, ExploredViewScreen screen) {
        return context.computeOnClient(
                client -> screen.podAway().map(Component::getString).orElse("in the cut"));
    }

    private static void withoutTheParts(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(
                context,
                "the scanner's own view, with no map part",
                client -> client.gui.screen() instanceof ScannerViewScreen);
        close(context);
    }

    private static void mapMemory(ClientGameTestContext context, TestServerContext server, BlockPos gold) {
        BlockPos under = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            PodEntity pod = pod(player);
            pod.setPos(pod.position().relative(pod.getDirection().getOpposite(), MOVED));
            return gold.below(MOVED);
        });
        fit(server, ComponentTrack.MAP_MEMORY);
        context.waitTicks(5);
        ExploredViewScreen screen = open(context);
        context.waitTicks(20);
        ClientWait.until(context, "the map whole, and the loading line gone", client -> !screen.loading());
        String seen = read(context, screen, gold);
        require(seen.contains("Gold Ore"), "Map memory should show the gold scanned before it was fitted: " + seen);
        require(!scannedNow(context, screen), "gold out of the scanner's reach should be shown as remembered");
        BlockPos beside = context.computeOnClient(client -> screen.crosshair()).below();
        read(context, screen, beside);
        require(scannedNow(context, screen), "the ground under the pod should be shown as scanned now");
        String unseen = read(context, screen, under);
        require(unseen.equals("nothing"), "ground no scan has shown should read as nothing: " + unseen);
        context.takeScreenshot("explored-map-memory");

        int before = context.computeOnClient(client -> screen.large());
        server.runOnServer(minecraftServer -> {
            PodEntity pod = pod(minecraftServer.getPlayerList().getPlayers().getFirst());
            pod.setYRot(pod.getYRot() + 90f);
        });
        ClientWait.until(context, "the other side view, once the pod has turned", client -> screen.large() != before);
        context.getInput().pressKey(InputConstants.KEY_3);
        context.waitTicks(2);
        require(
                context.computeOnClient(client -> screen.large()) != 3,
                "Map memory alone should have no view from above");
        close(context);
    }

    private static void fromAbove(ClientGameTestContext context, TestServerContext server) {
        fit(server, ComponentTrack.MAP_ABOVE);
        context.waitTicks(5);
        ExploredViewScreen screen = open(context);
        context.getInput().pressKey(InputConstants.KEY_3);
        context.waitTicks(2);
        require(context.computeOnClient(client -> screen.large()) == 3, "3 should enlarge the view from above");
        context.getInput().pressKey(InputConstants.KEY_1);
        context.waitTicks(2);

        int[] middle = context.computeOnClient(client -> screen.middle());
        int scale = scale(context);
        context.getInput()
                .setCursorPos((middle[0] + CLICK_OFFSET + 0.5) * scale, (middle[1] + CLICK_OFFSET + 0.5) * scale);
        context.waitTick();
        BlockPos start = context.computeOnClient(client -> screen.crosshair());
        BlockPos under = context.computeOnClient(
                client -> screen.blockAt(middle[0] + CLICK_OFFSET + 0.5, middle[1] + CLICK_OFFSET + 0.5)
                        .orElseThrow());
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
        BlockPos clicked = context.computeOnClient(client -> screen.crosshair());
        require(
                clicked.equals(under) && !clicked.equals(start) && clicked.getZ() == start.getZ(),
                "a click should move the crosshair from %s to %s, in the same cut; it is at %s"
                        .formatted(start, under, clicked));
        context.getInput().holdKey(InputConstants.KEY_LSHIFT);
        context.getInput().scroll(1);
        context.waitTick();
        context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
        BlockPos cut = context.computeOnClient(client -> screen.crosshair());
        require(
                cut.equals(clicked.relative(Direction.SOUTH)),
                "Shift and the wheel should move the cut one block, from %s; it is at %s".formatted(clicked, cut));
        dragsAndWheel(context, screen, middle, scale);
        fits(context, screen, "with three views at the default window");
        context.takeScreenshot("explored-map-from-above-part");
        close(context);
    }

    private static void dragsAndWheel(
            ClientGameTestContext context, ExploredViewScreen screen, int[] middle, int scale) {
        BlockPos before = context.computeOnClient(client -> screen.crosshair());
        String away = podAway(context, screen);
        require(away.equals("in the cut"), "a pod one block off the cut is in it, the view says " + away);
        context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
        context.getInput().moveCursor(DRAG * scale, 0);
        context.waitTick();
        context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
        BlockPos dragged = context.computeOnClient(client -> screen.crosshair());
        require(dragged.equals(before), "a drag should only pan; the crosshair went from " + before + " to " + dragged);

        // The small view at the right: a drag that starts there leaves the large one, a click swaps them.
        int right = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth()) - 2 * DRAG;
        context.getInput().setCursorPos(right * scale, 2.0 * DRAG * scale);
        context.waitTick();
        context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
        context.getInput().moveCursor(-DRAG * scale / 2.0, 0);
        context.waitTick();
        context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
        require(context.computeOnClient(client -> screen.large()) == 1, "a drag on a small view should not swap it");
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
        require(context.computeOnClient(client -> screen.large()) == 2, "a click on a small view should enlarge it");
        context.getInput().pressKey(InputConstants.KEY_1);

        double x = middle[0] + CLICK_OFFSET + 0.5;
        double y = middle[1] + CLICK_OFFSET + 0.5;
        context.getInput().setCursorPos(x * scale, y * scale);
        context.waitTick();
        BlockPos under = context.computeOnClient(client -> screen.blockAt(x, y).orElseThrow());
        context.getInput().scroll(1);
        context.waitTick();
        BlockPos after = context.computeOnClient(client -> screen.blockAt(x, y).orElseThrow());
        require(
                under.distManhattan(after) <= 1,
                "the wheel should zoom round the pointer: %s was under it, then %s".formatted(under, after));

        context.getInput().pressKey(ScannerViewScreen.CENTRE_KEY);
        context.waitTick();
        BlockPos centred = context.computeOnClient(client -> screen.crosshair());
        context.getInput().holdKey(InputConstants.KEY_LSHIFT);
        for (int i = 0; i < OFF_THE_CUT; i++) {
            context.getInput().scroll(1);
            context.waitTick();
        }
        context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
        String off = podAway(context, screen);
        require(
                off.equals("POD %d M NORTH".formatted(OFF_THE_CUT)),
                "a cut %d blocks south of the pod at %s should say so, it says %s"
                        .formatted(OFF_THE_CUT, centred, off));
        context.takeScreenshot("explored-map-pod-off-the-cut");
        context.getInput().pressKey(ScannerViewScreen.CENTRE_KEY);
        context.waitTick();
    }

    /**
     * Puts a shaft {@code beside} blocks beside the scan's plane in the player's map, under the ground {@code ahead}
     * of the pod.
     */
    private static void digBeside(TestServerContext server, int ahead, int beside) {
        digBeside(server, ahead, beside, 8);
    }

    private static void digBeside(TestServerContext server, int ahead, int beside, int deep) {
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            PodEntity pod = pod(player);
            Direction facing = pod.getDirection();
            BlockPos middle = pod.blockPosition().relative(facing, ahead).relative(facing.getClockWise(), beside);
            ExploredProbe.dug(
                    player,
                    BlockPos.betweenClosed(
                            middle.relative(facing).below(deep),
                            middle.relative(facing, -1).below(1)));
        });
    }

    private static void requireNamed(ClientGameTestContext context, ExploredViewScreen screen, String where) {
        List<String> labels = context.computeOnClient(client -> List.copyOf(screen.labels()));
        require(
                labels.stream().anyMatch(label -> label.startsWith("3 M ")),
                where + ", the shaft 3 blocks beside the scan should say how far it is: " + labels);
        require(
                context.computeOnClient(client -> screen.distancesReadRight()),
                where + ", a distance is written beside another outline than its own: " + labels);
    }

    /**
     * The scan's frame has its name over its top edge, and no distance stands along the frame, where it would read as
     * the frame's own, without a tick.
     */
    private static void requireFrameNamed(ClientGameTestContext context, ExploredViewScreen screen, String where) {
        context.runOnClient(client -> {
            ScreenRectangle frame = screen.scanFrame().orElseThrow();
            Map<ScreenRectangle, Written> placed = screen.placed();
            int blue = ARGB.opaque(ScannerLook.current().explored().scanColor());
            require(
                    placed.entrySet().stream()
                            .anyMatch(label -> label.getValue().equals(new Written("LIVE SCAN", blue))
                                    && Math.abs(label.getKey().bottom() - frame.top()) <= AT_EDGE
                                    && Math.abs(label.getKey().left() - frame.left()) <= AT_EDGE),
                    where + ", the scan's frame " + frame
                            + " should have its name, in its own colour, at its top left: " + placed);
            placed.forEach((box, written) -> {
                String text = written.text();
                boolean inside = box.left() > frame.left()
                        && box.right() < frame.right()
                        && box.top() > frame.top()
                        && box.bottom() < frame.bottom();
                boolean ticked =
                        screen.ticks().stream().anyMatch(tick -> grown(box, 1).overlaps(tick));
                require(
                        !text.matches("\\d+ M (NORTH|SOUTH|EAST|WEST)")
                                || inside
                                || ticked
                                || !grown(box, AT_EDGE).overlaps(frame),
                        where + ", " + text + " stands at the scan's frame " + frame + " with no tick: " + box);
            });
        });
    }

    private static ScreenRectangle grown(ScreenRectangle box, int by) {
        return new ScreenRectangle(box.left() - by, box.top() - by, box.width() + 2 * by, box.height() + 2 * by);
    }

    /** With Map memory alone, a shaft beside the scan leaves the frame its name at the opening zoom, 2x, 4x and 8x. */
    private static void theFrameIsNamedWithMapMemoryAlone(ClientGameTestContext context, TestServerContext server) {
        digBeside(server, 4, 3);
        context.waitTicks(5);
        ExploredViewScreen screen = open(context);
        context.waitTicks(20);
        for (int step : new int[] {5, 4, 6, 8}) {
            context.runOnClient(client -> screen.zoomTo(step));
            context.waitTicks(3);
            requireNamed(context, screen, "with Map memory alone, at scale " + step);
            requireFrameNamed(context, screen, "with Map memory alone, at scale " + step);
        }
        close(context);
    }

    /** With gold in every other block round the pod, a tick crosses some: it is drawn over none of it. */
    private static void aTickBreaksOverOre(ClientGameTestContext context, TestServerContext server) {
        // Its ends are inside the frame, so its tick goes over some of the scan.
        digBeside(server, 4, 3, 5);
        Map<BlockPos, BlockState> before = server.computeOnServer(minecraftServer -> {
            PodEntity pod = pod(minecraftServer.getPlayerList().getPlayers().getFirst());
            Map<BlockPos, BlockState> replaced = new HashMap<>();
            for (int ahead = -6; ahead <= 6; ahead++) {
                // Over the ground too, where the tick comes in, but not on the pod.
                for (int down = Math.abs(ahead) < 3 ? 1 : -2; down <= 8; down++) {
                    BlockPos pos = pod.blockPosition()
                            .relative(pod.getDirection(), ahead)
                            .below(down);
                    if (Math.floorMod(ahead + down, 2) == 0) {
                        replaced.put(pos, pod.level().getBlockState(pos));
                        pod.level().setBlockAndUpdate(pos, Blocks.GOLD_ORE.defaultBlockState());
                    }
                }
            }
            return replaced;
        });
        context.waitTicks(30);
        ExploredViewScreen screen = open(context);
        context.runOnClient(client -> screen.zoomTo(8));
        context.waitTicks(20);
        context.takeScreenshot("explored-map-tick-over-gold");
        context.runOnClient(client -> {
            List<ScreenRectangle> ticks = screen.ticks();
            require(!ticks.isEmpty(), "the shaft beside the scan should have a tick to cross the gold");
            before.keySet()
                    .forEach(gold -> require(
                            ticks.stream().noneMatch(screen.onScreen(gold)::overlaps),
                            "a tick is drawn over the gold at " + gold));
        });
        server.runOnServer(minecraftServer -> {
            PodEntity pod = pod(minecraftServer.getPlayerList().getPlayers().getFirst());
            before.forEach(pod.level()::setBlockAndUpdate);
        });
        close(context);
        context.waitTicks(30);
    }

    /** The frame's name steps aside for the crosshair, and goes inside the frame when its top is out of view. */
    private static void theFrameNameFindsAPlace(ClientGameTestContext context, ExploredViewScreen screen) {
        BlockPos pod = context.computeOnClient(client -> screen.crosshair());
        context.runOnClient(client -> {
            ScreenRectangle frame = screen.scanFrame().orElseThrow();
            screen.moveTo(screen.blockAt(frame.left() + 10, frame.top() - 6).orElseThrow());
        });
        context.waitTicks(3);
        context.runOnClient(client -> {
            ScreenRectangle frame = screen.scanFrame().orElseThrow();
            ScreenRectangle name = frameName(screen);
            require(
                    Math.abs(name.bottom() - frame.top()) <= AT_EDGE && name.left() > frame.left() + AT_EDGE,
                    "the name should have moved along " + frame + " from the crosshair, it is at " + name);
            screen.moveTo(pod);
            screen.zoomTo(10);
            screen.look(pod.getX() + 0.5, pod.getY() - 12, pod.getZ() + 0.5);
        });
        context.waitTicks(3);
        context.runOnClient(client -> {
            ScreenRectangle frame = screen.scanFrame().orElseThrow();
            ScreenRectangle name = frameName(screen);
            require(
                    frame.top() < name.top() - 2 * AT_EDGE
                            && screen.blockAt(name.left(), name.top()).isPresent()
                            && name.bottom() < frame.bottom()
                            && name.left() >= frame.left(),
                    "with its top out of view the name should be inside " + frame + ", it is at " + name);
        });
    }

    /** Farther out than a pixel a block the scan's frame is too small to see, so its name is not written. */
    private static void theFrameHasNoNameFarOut(ClientGameTestContext context) {
        ExploredViewScreen screen = open(context);
        context.runOnClient(client -> {
            screen.enlarge(alongPod(client));
            screen.zoomTo(0);
        });
        context.waitTicks(3);
        context.runOnClient(client -> {
            ScreenRectangle frame = screen.scanFrame().orElseThrow();
            int blocks = screen.blockAt(frame.left(), frame.top())
                    .orElseThrow()
                    .distManhattan(screen.blockAt(frame.left(), frame.top() + 1).orElseThrow());
            require(blocks > 1, "the farthest zoom should be farther than a pixel a block, one is " + blocks);
            require(
                    !screen.labels().contains("LIVE SCAN"),
                    "at the farthest zoom the frame " + frame + " should have no name: " + screen.placed());
        });
        close(context);
    }

    private static ScreenRectangle frameName(ExploredViewScreen screen) {
        return screen.placed().entrySet().stream()
                .filter(label -> label.getValue().text().equals("LIVE SCAN"))
                .findFirst()
                .orElseThrow()
                .getKey();
    }

    /** A level tunnel wider than the view, at the crosshair's height, where no scan is: its distance has a place. */
    private static void aTunnelWiderThanTheViewIsNamed(ClientGameTestContext context, TestServerContext server) {
        BlockPos middle = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            PodEntity pod = pod(player);
            BlockPos far = pod.blockPosition().relative(pod.getDirection(), FAR);
            BlockPos beside = far.relative(pod.getDirection().getClockWise(), 10);
            ExploredProbe.dug(
                    player,
                    BlockPos.betweenClosed(
                            beside.relative(pod.getDirection(), -FAR / 2).below(),
                            beside.relative(pod.getDirection(), FAR / 2).above()));
            return far;
        });
        ExploredViewScreen screen = open(context);
        context.runOnClient(client -> {
            screen.enlarge(alongPod(client));
            screen.moveTo(middle.relative(alongPod(client) == 1 ? Direction.SOUTH : Direction.EAST, 6));
        });
        context.waitTicks(20);
        List<String> labels = context.computeOnClient(client -> List.copyOf(screen.labels()));
        context.takeScreenshot("explored-map-wide-tunnel");
        require(
                labels.stream().anyMatch(label -> label.startsWith("16 M ")),
                "a tunnel across the whole view should say how far it is: " + labels);
        close(context);
    }

    /** At the zoom the map opens on, and the next one out, the shaft beside the scan has its distance. */
    private static void theShaftBesideTheScanIsNamed(ClientGameTestContext context, String where) {
        ExploredViewScreen screen = open(context);
        context.waitTicks(20);
        context.runOnClient(client -> screen.enlarge(alongPod(client)));
        context.waitTicks(2);
        context.takeScreenshot("explored-map-beside-" + where.replace(' ', '-'));
        requireNamed(context, screen, where);
        requireFrameNamed(context, screen, where);
        context.getInput().scroll(-1);
        context.waitTicks(2);
        requireNamed(context, screen, where + ", one step out");
        requireFrameNamed(context, screen, where + ", one step out");
        context.runOnClient(client -> screen.zoomTo(8));
        context.waitTicks(3);
        requireFrameNamed(context, screen, where + ", at 8 pixels a block");
        theFrameNameFindsAPlace(context, screen);
        close(context);
    }

    /** A tunnel dug while the map is open and nothing else on it changes gets its distance: no old places are kept. */
    private static void aTunnelDugWithTheMapOpenIsNamed(ClientGameTestContext context, TestServerContext server) {
        ExploredViewScreen screen = open(context);
        context.runOnClient(client -> screen.enlarge(alongPod(client)));
        context.waitTicks(20);
        require(
                context.computeOnClient(client -> screen.labels()).stream()
                        .noneMatch(label -> label.startsWith("20 M ")),
                "nothing should be 20 blocks beside the scan yet");
        digBeside(server, -30, 20);
        ClientWait.until(
                context,
                "the distance of the tunnel dug with the map open",
                client -> screen.labels().stream().anyMatch(label -> label.startsWith("20 M ")),
                client -> "labels " + screen.labels());
        close(context);
    }

    /** A tier 3 scanner names a find, and the map says what it is worth, as the plain view does. */
    private static void aFindSaysItsWorth(ClientGameTestContext context, TestServerContext server) {
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            PodEntity mole = pod(player);
            // A Mole takes no tier 3 scanner.
            PodEntity prospector = TestEntities.create(PodRegistry.PROSPECTOR, player.level());
            prospector.setPos(mole.position());
            prospector.setYRot(mole.getYRot());
            player.stopRiding();
            mole.discard();
            player.level().addFreshEntity(prospector); // arrived-ok: the player rode the pod it takes the place of
            ScannerPods.fit(minecraftServer, player, prospector, 3);
            ScannerPods.fit(minecraftServer, player, prospector, ComponentTrack.MAP_MEMORY, 1);
            ScannerPods.fit(minecraftServer, player, prospector, ComponentTrack.MAP_ABOVE, 1);
            require(player.startRiding(prospector), "the player should board the Prospector");
        });
        ScannerHudTest.placeBesidePod(
                server, 2, -2, FindBlocks.of(FindKind.COLONY_RELICS).in(LayerBlocks.GREEN_SHALE.defaultBlockState()));
        BlockPos find = server.computeOnServer(minecraftServer -> {
            PodEntity pod = pod(minecraftServer.getPlayerList().getPlayers().getFirst());
            return pod.blockPosition().below(2).relative(pod.getDirection(), 2);
        });
        ClientWait.until(
                context,
                "the client aboard the Prospector",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && pod.getType() == PodRegistry.PROSPECTOR);
        // A shaft beside the scan, with a find on each side of it where its distance would be written.
        for (int ahead : FINDS_BESIDE) {
            ScannerHudTest.placeBesidePod(
                    server, ahead, -4, FindBlocks.of(FindKind.FOSSILS).in(LayerBlocks.GREEN_SHALE.defaultBlockState()));
        }
        digBeside(server, 4, 3);
        List<BlockPos> finds = server.computeOnServer(minecraftServer -> {
            PodEntity pod = pod(minecraftServer.getPlayerList().getPlayers().getFirst());
            return Arrays.stream(FINDS_BESIDE)
                    .mapToObj(ahead -> pod.blockPosition().below(4).relative(pod.getDirection(), ahead))
                    .toList();
        });
        context.waitTicks(30);
        ExploredViewScreen screen = open(context);
        context.runOnClient(client -> screen.enlarge(alongPod(client)));
        for (int step = 5; step <= 10; step++) {
            int zoom = step;
            context.runOnClient(client -> screen.zoomTo(zoom));
            context.waitTicks(5);
            requireNamed(context, screen, "at scale " + zoom);
            require(
                    context.computeOnClient(
                            client -> finds.stream().noneMatch(screen::isLabelled) && !screen.isLabelled(find)),
                    "a label lies on a find the scanner shows, at scale " + zoom);
        }
        context.takeScreenshot("explored-map-label-off-a-find");
        String name = read(context, screen, find);
        int[] middle = context.computeOnClient(client -> screen.middle());
        String worth = context.computeOnClient(client -> screen.worth(middle[0] + 0.5, middle[1] + 0.5)
                .map(Component::getString)
                .orElse("nothing"));
        require(worth.contains("$"), "the map should say what a find is worth: " + name + ", " + worth);
        context.getInput().setCursorPos((middle[0] + 0.5) * scale(context), (middle[1] + 0.5) * scale(context));
        context.waitTicks(2);
        context.takeScreenshot("explored-map-find");
        close(context);
    }

    private static int scale(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.getWindow().getGuiScale());
    }

    /** The side view that the pod's scan lies in. */
    private static int alongPod(Minecraft client) {
        PodEntity pod = client.player == null ? null : (PodEntity) client.player.getVehicle();
        return pod != null && pod.getDirection().getAxis() == Direction.Axis.Z ? 2 : 1;
    }

    private static void aPopupWaitsForTheMapToClose(ClientGameTestContext context) {
        open(context);
        StepToast popup = context.computeOnClient(client -> {
            client.gui.toastManager().clear();
            StepToast added = StepToast.of(Component.literal("A step done while the map is open."));
            client.gui.toastManager().addToast(added);
            return added;
        });
        context.waitTicks(20);
        require(
                context.computeOnClient(client -> popup.placement().isEmpty()),
                "a quest popup should not be drawn over the explored map");
        close(context);
        ClientWait.until(
                context,
                "the popup, once the map has closed",
                client -> popup.placement().isPresent());
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            TestServerContext server = singleplayer.getServer();
            context.waitTicks(20);
            ScannerHudTest.rideWithGoldAhead(context, server, 1);
            BlockPos gold = server.computeOnServer(minecraftServer -> {
                PodEntity pod = pod(minecraftServer.getPlayerList().getPlayers().getFirst());
                return pod.blockPosition()
                        .above(ScannerHudTest.GOLD_UP)
                        .relative(pod.getDirection(), ScannerHudTest.GOLD_AHEAD);
            });
            context.waitTicks(25);
            // The pod stands in a hill for most of this: a survivor would be buried before the end.
            server.runOnServer(minecraftServer ->
                    minecraftServer.getPlayerList().getPlayers().getFirst().setGameMode(GameType.CREATIVE));
            withoutTheParts(context);
            mapMemory(context, server, gold);
            aTickBreaksOverOre(context, server);
            theFrameIsNamedWithMapMemoryAlone(context, server);
            fromAbove(context, server);
            fit(server, ComponentTrack.MAP_OUTLINES);
            context.waitTicks(5);
            aTunnelWiderThanTheViewIsNamed(context, server);
            digBeside(server, 4, 3);
            // One farther off, by which the distance of the first one would be read as its own.
            digBeside(server, 14, 10);
            theShaftBesideTheScanIsNamed(context, "in the default window");
            aTunnelDugWithTheMapOpenIsNamed(context, server);
            context.getInput().resizeWindow(SMALL_WINDOW[0], SMALL_WINDOW[1]);
            context.runOnClient(client -> client.options.guiScale().set(2));
            context.waitTicks(5);
            theShaftBesideTheScanIsNamed(context, "at 320 wide");
            theFrameHasNoNameFarOut(context);
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(5);
            aFindSaysItsWorth(context, server);
            aPopupWaitsForTheMapToClose(context);

            context.getInput().resizeWindow(SMALL_WINDOW[0], SMALL_WINDOW[1]);
            context.runOnClient(client -> client.options.guiScale().set(2));
            try {
                context.waitTicks(5);
                ExploredViewScreen screen = open(context);
                fits(context, screen, "at a 320-wide GUI");
                context.getInput().pressKey(InputConstants.KEY_3);
                context.waitTick();
                fits(context, screen, "from above at a 320-wide GUI");
                context.getInput().pressKey(InputConstants.KEY_L);
                context.waitTick();
                fits(context, screen, "one level at a 320-wide GUI");
                close(context);
            } finally {
                context.getInput().resizeWindow(854, 480);
            }
            ScannerHudTest.leavePod(context, server);
        }
    }
}
