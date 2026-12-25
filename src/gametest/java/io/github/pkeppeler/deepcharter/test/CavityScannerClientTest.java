package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook.Decal;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.VoidBelow;
import io.github.pkeppeler.deepcharter.pod.VoidBelowTuning;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientPacks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestPacks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for the cavity scanner (#1392): a pod with a thermal scanner stands on 3 rows of stone over 10 rows
 * of air, mid-way down layer 1, on the narrowest GUI (320 by 240). From the client's own blocks the scanner draws the
 * fall under the pod with its depth, in the cockpit's window and on the plain panel, and the readout carries {@code
 * VOID BELOW}, which at its widest figures keeps clear of the scanner's panel. Lifted into the air, the pod shows no
 * line.
 */
public class CavityScannerClientTest implements FabricClientGameTest {
    private static final int RADIUS = 3;
    /** The rows of stone under the pod's feet; the drill breaks through on the lowest. */
    private static final int ROOF_ROWS = 3;
    /** The rows of air under the stone, over a stone bed. */
    private static final int AIR_ROWS = 10;
    /** The fall after the drill breaks through: the bored row and the air. */
    private static final int FALL = AIR_ROWS + 1;

    private static final int FEET_Y = TestLayers.worldY(1, 100);
    /** Blocks the in-air case lifts the pod over the stone: a fall from there lands hard. */
    private static final int LIFT = 8;
    /** The narrowest GUI: a 640 by 480 window at GUI scale 2. */
    private static final int WINDOW_WIDTH = 640;

    private static final int WINDOW_HEIGHT = 480;
    private static final int GUI_SCALE = 2;
    private static final int GUI_WIDTH = WINDOW_WIDTH / GUI_SCALE;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                int roof = FEET_Y - ROOF_ROWS;
                int bed = roof - AIR_ROWS - 1;
                RoomCarver.carve(one, -RADIUS, RADIUS, bed - 2, bed, -RADIUS, RADIUS, Blocks.STONE);
                RoomCarver.carve(one, -RADIUS, RADIUS, bed + 1, roof - 1, -RADIUS, RADIUS, Blocks.AIR);
                RoomCarver.carve(one, -RADIUS, RADIUS, roof, FEET_Y - 1, -RADIUS, RADIUS, Blocks.STONE);
                RoomCarver.carve(one, -RADIUS, RADIUS, FEET_Y, FEET_Y + LIFT + 4, -RADIUS, RADIUS, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, RADIUS);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, 0.5, FEET_Y, 0.5, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(0.5, FEET_Y, 0.5);
                one.addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, ScannerTuning.DEFAULT.cavityTier());
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            long cost = Math.round(VoidBelow.dropCost(PodStats.base(), FALL));
            String wanted = "VOID BELOW  %s BLOCKS, -%s HULL: BRAKE".formatted(FALL, cost);
            ClientWait.until(
                    context,
                    "the scanner's cavity and the VOID BELOW line on the pod in layer 1",
                    client -> TestLayers.clientIsIn(client, 1)
                            && client.player != null
                            && client.player.getVehicle() instanceof PodEntity pod
                            && pod.onGround()
                            && VoidBelow.sensed(pod).isPresent()
                            && voidLine(client).isPresent());
            String shown = context.computeOnClient(client -> voidLine(client).orElseThrow());
            require(shown.equals(wanted), "the line reads '" + wanted + "': '" + shown + "'");
            VoidBelow.Cavity cavity = context.computeOnClient(
                    client -> VoidBelow.sensed(TestEntities.vehicle(ClientSession.player(client), PodEntity.class))
                            .orElseThrow());
            require(
                    cavity.rowsDown() == ROOF_ROWS && cavity.fall() == FALL,
                    "the scanner's cavity is %s rows down and an %s-block fall: %s".formatted(ROOF_ROWS, FALL, cavity));
            require(
                    context.computeOnClient(client -> client.getWindow().getGuiScaledWidth()) == GUI_WIDTH,
                    "the test runs on the narrowest GUI, " + GUI_WIDTH + " wide");
            context.computeOnClient(CavityScannerClientTest::drawnProblems).forEach(problem -> {
                throw new AssertionError(problem);
            });
            ClientPacks.enable(context, TestPacks.COCKPIT_OFF);
            try {
                context.waitTicks(5);
                List<String> plain = context.computeOnClient(client -> {
                    List<String> problems = new ArrayList<>(drawnProblems(client));
                    problems.addAll(plainReadoutProblems(client));
                    return problems;
                });
                require(plain.isEmpty(), String.join("; ", plain));
            } finally {
                ClientPacks.disable(context, TestPacks.COCKPIT_OFF);
            }
            liftedHasNoLine(context, singleplayer);
        }
    }

    /**
     * In the air there is no line, though the scanner still senses the fall: the pod, lifted {@link #LIFT} blocks over
     * the stone, would fall far enough to land hard, and HARD LANDING speaks for the fall instead.
     */
    private static void liftedHasNoLine(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            // light-settled-ok: the pilot already rides this pod, which stays tracked as it rises in its own room
            pod.setPos(0.5, FEET_Y + LIFT, 0.5);
            pod.setDeltaMovement(Vec3.ZERO);
        });
        boolean[] lineInAir = {false};
        ClientWait.until(context, "the client's pod in the air over a fall that lands hard", client -> {
            if (!(client.player != null
                    && client.player.getVehicle() instanceof PodEntity pod
                    && !pod.onGround()
                    && VoidBelow.sensed(pod).isPresent())) {
                return false;
            }
            lineInAir[0] = voidLine(client).isPresent();
            return true;
        });
        require(!lineInAir[0], "a pod in the air shows no VOID BELOW line: the HARD LANDING line speaks for the fall");
    }

    /** The readout's VOID BELOW line as the pilot reads it, or empty. Client thread. */
    private static Optional<String> voidLine(Minecraft client) {
        if (client.player == null || !(client.player.getVehicle() instanceof PodEntity pod)) {
            return Optional.empty();
        }
        return PodStatusHud.readout(client.player, pod).stream()
                .map(PodStatusHud.Line::text)
                .filter(text -> text.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("hud.deepcharter.pod.void_below"))
                .map(Component::getString)
                .findFirst();
    }

    /**
     * What is wrong with the scanner as drawn now: in the cockpit's window, or on the plain panel. It must draw the
     * {@code VOID 11} label whole inside what shows, and edge the fall's cells in the cavity's colour. Client thread.
     */
    private static List<String> drawnProblems(Minecraft client) {
        Optional<CockpitLook.Layout> seated = CockpitHud.seated(client);
        DrawnText.Frame frame = DrawnText.frame(graphics -> seated.ifPresentOrElse(
                layout -> ScannerHud.drawInWindow(graphics, client, layout.scanner()),
                () -> ScannerHud.extract(graphics, DeltaTracker.ZERO)));
        String where = seated.isPresent() ? "in the cockpit's window" : "on the plain panel";
        String label = "VOID %s M".formatted(FALL);
        List<String> problems = new ArrayList<>();
        Optional<DrawnText.Drawn> drawn =
                frame.text().stream().filter(text -> text.text().equals(label)).findFirst();
        if (drawn.isEmpty()) {
            problems.add("the scanner " + where + " draws '" + label + "', it drew "
                    + frame.text().stream().map(DrawnText.Drawn::text).toList());
        } else if (drawn.get().box().width() != client.font.width(label)) {
            problems.add("the label '" + label + "' " + where + " is cut: "
                    + drawn.get().box());
        } else {
            problems.addAll(
                    placementProblems(client, seated, where, label, drawn.get().box()));
        }
        int edge = ScannerLook.current().cavity().edgeColor();
        if (frame.fills().stream().noneMatch(fill -> fill.color() == edge)) {
            problems.add("the scanner " + where + " edges the fall's cells in the cavity's colour");
        }
        return problems;
    }

    /**
     * Where the {@code VOID n} label must sit (#1392): at the bottom left of what shows of the map, never beside the
     * fall, where it hid the cells of the rows the pod digs past (ScannerTiersClientTest's far gold). Its box starts
     * at the map's left edge plus 2, ends at or above the bottom of what shows, and stays clear of the pod's lane, the
     * columns within 1 of the pod's. The pod here has no fossil sensor, so no heard line shares the bottom.
     */
    private static List<String> placementProblems(
            Minecraft client, Optional<CockpitLook.Layout> seated, String where, String label, ClientChecks.Box box) {
        int guiWidth = client.getWindow().getGuiScaledWidth();
        int guiHeight = client.getWindow().getGuiScaledHeight();
        ScanArea area = ScannerTuning.DEFAULT.area(ScannerTuning.DEFAULT.cavityTier());
        int shownX;
        int shownBottom;
        int laneLeft;
        int laneRight;
        if (seated.isPresent()) {
            Decal window = seated.get().scanner();
            int cell = ScannerHud.windowCellSize(window, area);
            shownX = window.left(guiWidth);
            shownBottom = window.top(guiHeight) + window.height();
            laneLeft = ScannerHud.windowCellLeft(guiWidth, window, area, -1);
            laneRight = ScannerHud.windowCellLeft(guiWidth, window, area, 1) + cell;
        } else {
            int cell = ScannerHud.cellSize(guiWidth, guiHeight, area);
            shownX = ScannerHud.cellLeft(guiWidth, guiHeight, area, -area.halfWidth());
            shownBottom = ScannerHud.cellTop(guiWidth, guiHeight, area, area.up()) + area.rows() * cell;
            laneLeft = ScannerHud.cellLeft(guiWidth, guiHeight, area, -1);
            laneRight = ScannerHud.cellLeft(guiWidth, guiHeight, area, 1) + cell;
        }
        List<String> problems = new ArrayList<>();
        if (box.x() != shownX + 2) {
            problems.add("the label '%s' %s starts at the map's left edge plus 2, x %d: it is at %s"
                    .formatted(label, where, shownX + 2, box));
        }
        if (box.y() + box.height() > shownBottom) {
            problems.add("the label '%s' %s ends at or above the map's bottom, y %d: it is at %s"
                    .formatted(label, where, shownBottom, box));
        }
        if (box.x() < laneRight && box.x() + box.width() > laneLeft) {
            problems.add("the label '%s' %s stays clear of the pod's lane, x %d to %d: it is at %s"
                    .formatted(label, where, laneLeft, laneRight, box));
        }
        return problems;
    }

    /**
     * What is wrong with the plain readout on the narrowest GUI: the VOID BELOW line fits its width, and the readout
     * keeps clear of the scanner's panel. Client thread.
     */
    private static List<String> plainReadoutProblems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        // The widest the line gets: the deepest fall the probe reads and its price, with or without the action.
        int deepest = VoidBelowTuning.DEFAULT.scanBlocks();
        long price = Math.round(VoidBelow.dropCost(PodStats.base(), deepest));
        int width = Stream.of("hud.deepcharter.pod.void_below", "hud.deepcharter.pod.void_below_heavy")
                .mapToInt(key -> client.font.width(Component.translatable(key, deepest, price)))
                .max()
                .orElseThrow();
        width = Math.max(width, client.font.width(voidLine(client).orElse("")));
        List<HudKeepClear.Rect> rects =
                HudKeepClear.rects(client, GUI_WIDTH, client.getWindow().getGuiScaledHeight());
        Optional<HudKeepClear.Rect> readout =
                rects.stream().filter(rect -> rect.what().equals("pod readout")).findFirst();
        Optional<HudKeepClear.Rect> scanner = rects.stream()
                .filter(rect -> rect.what().equals("scanner panel"))
                .findFirst();
        if (readout.isEmpty() || scanner.isEmpty()) {
            return List.of("the plain HUD shows the readout and the scanner panel, it keeps clear of " + rects);
        }
        if (readout.get().x() + width > scanner.get().x()) {
            problems.add("the widest VOID BELOW line, " + width + " wide from "
                    + readout.get().x() + ", runs under the scanner's panel at "
                    + scanner.get().x());
        }
        if (readout.get().overlaps(scanner.get())) {
            problems.add("the readout " + readout.get() + " runs under the scanner's panel " + scanner.get());
        }
        return problems;
    }
}
