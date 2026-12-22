package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.market.OrderRowButton;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.terminal.RepairScreen;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.PanelButton;
import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ContainerScreenFields;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.HangarDrawn;
import io.github.pkeppeler.deepcharter.test.support.RepairRows;
import io.github.pkeppeler.deepcharter.test.support.TerminalPanelScene;
import io.github.pkeppeler.deepcharter.test.support.TerminalPanelScene.Scene;
import io.github.pkeppeler.deepcharter.test.support.TerminalPanelScreens;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for the terminal panel (#246). With no pack the panel is on and the terminal font is Unscii. Every one of the seven terminal
 * screens at the default window (427 x 240) keeps each button, each line of text and each slot (the repair screen's,
 * #1265) inside the panel's content rectangle, no button overlaps another, and no label is wider than its button in
 * the font that is drawn.
 */
public class TerminalPanelClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(TerminalPanelClientTest.class);
    /** The smallest GUI the game allows: too small for the panel, so the screens are the plain CRT. */
    private static final int SMALL_GUI_WIDTH = 320;

    private static final int SMALL_GUI_HEIGHT = 240;
    /** The plain screens' row sizes, from before the panel: the repair station's buttons, and the gap between the upgrade terminal's track rows. */
    private static final int PLAIN_REPAIR_BUTTON_HEIGHT = 20;

    private static final int PLAIN_UPGRADE_ROW_GAP = 2;
    /** Face (button less its two edges and two rims) of 8 rows for 6 rows of capitals and a clear row each side. */
    private static final int MIN_BUTTON_HEIGHT = 12;

    private static final int MIN_TWO_LINE_BUTTON = 20;
    private static final String SAMPLE = "ORE PROCESSOR ONLINE 0123456789";

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        require(context.computeOnClient(client -> PanelLook.current().enabled()), "the panel is on with no pack");
        require(
                context.computeOnClient(client -> CrtText.style().equals(Style.EMPTY) && !PanelLook.drawn()),
                "with no terminal screen open (the HUD) the text is the game's own font and the panel is not drawn");
        List<String> problems = new ArrayList<>();
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            Scene scene = singleplayer.getServer().computeOnServer(TerminalPanelScene::setUp);
            ClientWait.until(
                    context,
                    "the charter's account",
                    client -> ClientCharter.view()
                            .map(charter -> charter.balance() == TerminalPanelScene.ACCOUNT)
                            .orElse(false),
                    client -> "charter " + ClientCharter.view());
            // In debt (#2196), so each screen opens with the debt line: the fullest each gets.
            singleplayer.getServer().runOnServer(server -> {
                UUID player = server.getPlayerList().getPlayers().getFirst().getUUID();
                Charter charter = Charters.charterOfOrThrow(server, player).orElseThrow();
                require(Charters.borrow(server, charter.id(), 999_999).isEmpty(), "borrowing should succeed");
            });
            ClientWait.until(
                    context,
                    "the debt on the client",
                    client -> ClientCharter.view()
                            .map(charter -> charter.debt() > 0)
                            .orElse(false),
                    client -> "charter " + ClientCharter.view());
            for (String screen : TerminalPanelScreens.SCENE_SCREENS) {
                Screen open = TerminalPanelScreens.open(context, screen, scene, null);
                require(
                        context.computeOnClient(
                                client -> PanelLook.drawn() && !CrtText.style().equals(Style.EMPTY)),
                        "the terminal font is in force on " + screen + " with no pack");
                // A font the game cannot load (a file name with a capital, a bad size) falls back to the missing-glyph
                // font silently, so measure it.
                require(
                        context.computeOnClient(
                                client -> CrtText.width(client.font, SAMPLE) != client.font.width(SAMPLE)),
                        "Unscii draws the sample text no wider or narrower than the game's own font: the font did not load");
                checkBothSizes(context, open, screen, problems);
            }
            upgradeOnEveryChassis(context, singleplayer, scene, problems);
        }
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            BlockPos contract = singleplayer.getServer().computeOnServer(TerminalPanelScene::setUpContract);
            checkBothSizes(
                    context,
                    TerminalPanelScreens.open(context, TerminalPanelScreens.CONTRACT, null, contract),
                    TerminalPanelScreens.CONTRACT,
                    problems);
        }
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            BlockPos offline = singleplayer.getServer().computeOnServer(TerminalPanelScene::setUpOffline);
            checkBothSizes(
                    context,
                    TerminalPanelScreens.open(context, TerminalPanelScreens.GENERIC, null, offline),
                    TerminalPanelScreens.GENERIC,
                    problems);
        }
        require(problems.isEmpty(), "screens that overflow their panel:\n" + String.join("\n", problems));
    }

    /** What a pod holds when the upgrade terminal's columns are measured. */
    private enum Parts {
        BARE,
        TIER_ONE,
        /** Another charter's coolant system and scanner at the chassis' cap, which count for nothing. */
        VOID_AT_CAP
    }

    /**
     * The upgrade terminal's Close sits under the tallest column of any track, so the columns depend on the chassis and
     * on what the pod holds (#2195). For each chassis and state, every track is chosen in the panel and on the smallest
     * GUI, and Close, the rows and the notes stay inside the content.
     */
    private static void upgradeOnEveryChassis(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Scene scene, List<String> problems) {
        for (Chassis chassis : Chassis.all()) {
            int tallest = 0;
            for (Parts parts : Parts.values()) {
                String serial = singleplayer.getServer().computeOnServer(server -> park(server, scene, chassis, parts));
                context.setScreen(() -> null);
                context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.upgrade())));
                ClientWait.screen(context, UpgradeScreen.class);
                UpgradeScreen screen =
                        context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
                ClientWait.until(
                        context,
                        "the " + chassis.id() + " at the upgrade terminal",
                        client -> screen.upgrade()
                                .flatMap(UpgradeView::pod)
                                .map(pod -> pod.serial().equals(serial))
                                .orElse(false),
                        client -> "view " + screen.upgrade());
                int[] panel = context.computeOnClient(client -> new int[] {screen.width, screen.height});
                for (boolean inPanel : new boolean[] {true, false}) {
                    context.runOnClient(client ->
                            screen.resize(inPanel ? panel[0] : SMALL_GUI_WIDTH, inPanel ? panel[1] : SMALL_GUI_HEIGHT));
                    String when = chassis.id() + " " + parts + (inPanel ? "" : " at 320 x 240");
                    // One client task for all the tracks: a click a tick would double this class's time.
                    Columns columns = context.computeOnClient(client -> columns(screen, when, inPanel));
                    String summary = when + ": the tallest column is "
                            + columns.tallest().id() + ", " + columns.height() + " px";
                    LOGGER.info("[upgrade-columns] {}", summary);
                    if (!columns.problems().isEmpty()) {
                        problems.add(summary);
                        problems.addAll(columns.problems());
                    }
                    if (inPanel) {
                        tallest = Math.max(tallest, columns.height());
                    }
                }
                context.setScreen(() -> null);
            }
            LOGGER.info("[upgrade-columns] {} in the panel, tallest over every state: {} px", chassis.id(), tallest);
        }
    }

    /** The tallest column over the tracks, and what left the content. */
    private record Columns(ComponentTrack tallest, int height, List<String> problems) {}

    /** Chooses every track in turn, as a click on its row does, and checks its column. Client thread. */
    private static Columns columns(UpgradeScreen screen, String when, boolean panel) {
        List<String> problems = new ArrayList<>();
        ComponentTrack tallest = ComponentTrack.values()[0];
        int height = 0;
        for (ComponentTrack track : ComponentTrack.values()) {
            UpgradeShown.reveal(screen, track);
            String name = Component.translatable("deepcharter.upgrade.track." + track.id())
                    .getString();
            ClientChecks.buttons(screen).stream()
                    .filter(button -> button.getMessage()
                            .getString()
                            .replaceFirst("^> ", "")
                            .startsWith(name + "  "))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no row for " + track.id()))
                    .onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
            require(UpgradeShown.isChosen(screen, track), "pressing its row should choose " + track.id());
            int shown = checkColumn(screen, when + ", " + track.id(), problems, panel);
            if (shown > height) {
                height = shown;
                tallest = track;
            }
        }
        return new Columns(tallest, height, problems);
    }

    /**
     * Checks the chosen track's column and returns its height, from the first line over the tiers to the lowest row or
     * note. Client thread.
     */
    private static int checkColumn(UpgradeScreen screen, String when, List<String> problems, boolean panel) {
        checkShown(screen, when, problems, panel);
        PanelLook.Insets content = panel ? PanelLook.current().content() : new PanelLook.Insets(0, 0, 0, 0);
        int bottomEdge = screen.height - content.bottom();
        List<Button> buttons = ClientChecks.buttons(screen);
        Button close = buttons.stream()
                .filter(button -> button.getMessage()
                        .getString()
                        .endsWith(Component.translatable("screen.deepcharter.terminal.close")
                                .getString()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(when + ": no Close"));
        int tierX = close.getX();
        int top = screen.columnTextLeft().isPresent() ? Integer.MAX_VALUE : 0;
        int bottom = 0;
        for (DrawnText.Drawn line : DrawnText.of(screen)) {
            // The column's own lines: at the tiers' edge and above Close, not the header or the scroll hint.
            if (line.box().x() != tierX || line.box().y() >= close.getY() + close.getHeight()) {
                continue;
            }
            top = Math.min(top, line.box().y());
            bottom = Math.max(bottom, line.box().y() + line.box().height());
            if (line.box().y() + line.box().height() > bottomEdge) {
                problems.add(when + ": the line '" + line.text() + "' leaves the content");
            }
            ClientChecks.textUnderButton("line", line.box().x(), line.box().y(), line.text(), buttons)
                    .ifPresent(message -> problems.add(when + ": " + message));
        }
        for (Button button : buttons) {
            if (button != close && button.getX() == tierX) {
                bottom = Math.max(bottom, button.getY() + button.getHeight());
            }
        }
        return bottom - top;
    }

    /** Parks a fresh pod of {@code chassis} holding {@code parts}, the only one there, and returns its serial. */
    private static String park(MinecraftServer server, Scene scene, Chassis chassis, Parts parts) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        ServerLevel level = server.overworld();
        level.getEntitiesOfClass(PodEntity.class, new AABB(scene.upgrade()).inflate(32))
                .forEach(Entity::discard);
        EntityType<PodEntity> type = chassis.equals(Chassis.MOLE)
                ? PodRegistry.POD
                : chassis.equals(Chassis.PROSPECTOR) ? PodRegistry.PROSPECTOR : PodRegistry.BADGER;
        PodEntity pod = TestEntities.create(type, level);
        require(pod.chassis().equals(chassis), "no pod type here for the chassis " + chassis.id());
        BlockPos here = player.blockPosition();
        pod.setPos(here.getX() + 0.5, here.getY(), here.getZ() + 5.5);
        level.addFreshEntity(pod);
        PodComponents.register(pod, charter);
        for (ComponentTrack track : ComponentTrack.values()) {
            if (parts == Parts.TIER_ONE && chassis.takes(track) && track.source() == ComponentTrack.Source.SOLD) {
                PodComponents.install(pod, ComponentItems.mint(server, track, 1, charter));
            }
        }
        if (parts == Parts.VOID_AT_CAP) {
            CharterId other = CharterId.random();
            for (ComponentTrack track : List.of(ComponentTrack.COOLANT, ComponentTrack.SCANNER)) {
                PodComponents.install(
                        pod, ComponentItems.mint(server, track, Math.min(track.maxTier(), chassis.tierCap()), other));
            }
        }
        return PodComponents.registration(pod).orElseThrow().serial();
    }

    /** Checks the open {@code screen} in the panel, then at the smallest GUI, and closes it. */
    private static void checkBothSizes(
            ClientGameTestContext context, Screen screen, String name, List<String> problems) {
        context.computeOnClient(client -> check(screen, name, problems, true));
        smallGui(context, screen, name, problems);
        TerminalPanelScreens.close(context);
    }

    /**
     * Resizes {@code screen} to the smallest GUI and checks that it is the plain CRT again: no panel, the game's font, the old row sizes, and the
     * same overflow checks against the whole screen.
     */
    private static void smallGui(ClientGameTestContext context, Screen screen, String name, List<String> problems) {
        String when = name + " at " + SMALL_GUI_WIDTH + " x " + SMALL_GUI_HEIGHT;
        context.runOnClient(client -> screen.resize(SMALL_GUI_WIDTH, SMALL_GUI_HEIGHT));
        context.computeOnClient(client -> {
            require(!PanelLook.drawn(), when + ": the panel is not drawn on a GUI too small for it");
            require(CrtText.style().equals(Style.EMPTY), when + ": the text is the game's own font");
            check(screen, when, problems, false);
            List<Button> buttons = ClientChecks.buttons(screen);
            if (screen instanceof RepairStationScreen) {
                for (Button button : buttons) {
                    if (button.getHeight() != PLAIN_REPAIR_BUTTON_HEIGHT) {
                        problems.add(when + ": " + ClientChecks.labelOf(button) + " is " + button.getHeight()
                                + " high, the plain screen's buttons are " + PLAIN_REPAIR_BUTTON_HEIGHT);
                    }
                }
            }
            if (screen instanceof UpgradeScreen) {
                int trackX = buttons.stream().mapToInt(Button::getX).min().orElseThrow();
                List<Button> tracks = buttons.stream()
                        .filter(button -> button.getX() == trackX)
                        .sorted(Comparator.comparingInt(Button::getY))
                        .toList();
                for (int i = 1; i < tracks.size(); i++) {
                    int gap = tracks.get(i).getY()
                            - tracks.get(i - 1).getY()
                            - tracks.get(i - 1).getHeight();
                    if (gap != PLAIN_UPGRADE_ROW_GAP) {
                        problems.add(when + ": " + ClientChecks.labelOf(tracks.get(i)) + " is " + gap
                                + " below the row above, the plain screen's rows are " + PLAIN_UPGRADE_ROW_GAP
                                + " apart");
                    }
                }
            }
            return null;
        });
    }

    /**
     * Collects what leaves the bounds in force, or collides, on {@code screen}. With {@code panel} the bounds are the panel's content rectangle and the
     * labels keep the panel's margins and the buttons their minimum height; without it they are the whole screen, and the plain CRT
     * has always let a long label run past its button. Always returns null: it runs on the client thread.
     */
    private static @Nullable Object check(Screen screen, String when, List<String> problems, boolean panel) {
        if (screen instanceof RepairStationScreen repair) {
            // Each tab has its own list (#1617), so each is checked.
            RepairStationScreen.Tab was = RepairRows.tab(repair);
            for (RepairStationScreen.Tab tab : RepairStationScreen.Tab.values()) {
                repair.showTab(tab);
                checkShown(screen, when + " on " + tab, problems, panel);
            }
            repair.showTab(was);
            return null;
        }
        return checkShown(screen, when, problems, panel);
    }

    private static Box boxOf(ScrollList.Bar bar) {
        return new Box(bar.left(), bar.top(), bar.right() - bar.left(), bar.bottom() - bar.top());
    }

    /** The scroll bar a terminal list shows while it holds more than fits (#1616), as the screen last placed it. */
    private static Optional<ScrollList.Bar> scrollBar(Screen screen) {
        return switch (screen) {
            case RepairStationScreen repair -> repair.scrollBar();
            case UpgradeScreen upgrade -> upgrade.scrollBar();
            case OreProcessorScreen processor -> processor.scrollBar();
            default -> Optional.empty();
        };
    }

    private static @Nullable Object checkShown(Screen screen, String when, List<String> problems, boolean panel) {
        PanelLook.Insets content = panel ? PanelLook.current().content() : new PanelLook.Insets(0, 0, 0, 0);
        Box rect = new Box(
                content.left(),
                content.top(),
                screen.width - content.left() - content.right(),
                screen.height - content.top() - content.bottom());
        if (panel && rect.height() < PanelLook.MIN_CONTENT_HEIGHT) {
            problems.add(when + ": the content is " + rect.height() + " high, the screens need "
                    + PanelLook.MIN_CONTENT_HEIGHT);
        }
        List<Button> buttons = ClientChecks.buttons(screen);
        boolean pips = panel && CrtDraw.pipsFit(PanelLook.current(), Minecraft.getInstance().font, screen);
        for (Button button : buttons) {
            Box box = Box.of(button);
            if (box.x() < rect.x()
                    || box.y() < rect.y()
                    || box.right() > rect.right()
                    || box.bottom() > rect.bottom()) {
                problems.add(when + ": " + ClientChecks.labelOf(button) + " at " + box + " leaves the content " + rect);
            }
            // The label stays clear of both edges of its button, where the panel starts it (the screen draws a pip on
            // every button or on none): 4 pixels, which is
            // the sprite's 3 pixel border and a column clear of it. A two line label counts by its wider line.
            int width = button instanceof PanelButton labelled
                    ? labelled.panelLabelWidth(Minecraft.getInstance().font)
                    : CrtText.width(
                            Minecraft.getInstance().font, button.getMessage().getString());
            // A text link (#1944) draws no face: its text is the whole button, from its left edge, with an underline.
            boolean face = !(button instanceof PanelButton drawn) || drawn.drawsFace();
            int start = panel ? PanelLook.current().labelStart(button.getWidth(), width, pips) : 0;
            if (panel
                    && face
                    && (start < PanelLook.LABEL_MARGIN || start + width > button.getWidth() - PanelLook.LABEL_MARGIN)) {
                problems.add(when + ": " + ClientChecks.labelOf(button) + " is " + width + " wide, starting " + start
                        + " in a button " + button.getWidth() + " wide");
            }
            // A button's face is 4 pixels shorter than the button and a line of capitals is 6 high, so a one line label
            // needs a 12 pixel button for a clear row
            // above and below it, and a two line label (the work orders, which sit 2 and 10 pixels down) a 20
            // pixel one.
            int needed = button instanceof OrderRowButton
                    ? MIN_TWO_LINE_BUTTON
                    : face ? MIN_BUTTON_HEIGHT : Minecraft.getInstance().font.lineHeight + 2;
            if (!face && button.getWidth() < width) {
                problems.add(when + ": " + ClientChecks.labelOf(button) + " is " + width + " wide in a button "
                        + button.getWidth() + " wide");
            }
            if (panel && button.getHeight() < needed) {
                problems.add(when + ": " + ClientChecks.labelOf(button) + " is " + button.getHeight()
                        + " high, its label needs " + needed + " for a clear row above and below");
            }
            ClientChecks.widgetOverlaps(button, buttons).ifPresent(message -> problems.add(when + ": " + message));
        }
        for (String[] line : textLines(screen)) {
            int x = Integer.parseInt(line[1]);
            int y = Integer.parseInt(line[2]);
            int width = CrtText.width(Minecraft.getInstance().font, line[0]);
            Box box = new Box(x, y, width, Minecraft.getInstance().font.lineHeight);
            if (box.x() < rect.x()
                    || box.y() < rect.y()
                    || box.right() > rect.right()
                    || box.bottom() > rect.bottom()) {
                problems.add(when + ": the line '" + line[0] + "' at " + box + " leaves the content " + rect);
            }
            ClientChecks.textUnderButton("line", x, y, line[0], buttons)
                    .ifPresent(message -> problems.add(when + ": " + message));
            scrollBar(screen)
                    .map(TerminalPanelClientTest::boxOf)
                    .filter(bar -> ClientChecks.overlaps(bar, box))
                    .ifPresent(bar -> problems.add(when + ": the scroll bar " + bar + " runs under '" + line[0] + "'"));
        }
        Optional<Box> bar = scrollBar(screen).map(TerminalPanelClientTest::boxOf);
        if (bar.isPresent()) {
            Box placed = bar.get();
            if (placed.x() < rect.x()
                    || placed.y() < rect.y()
                    || placed.right() > rect.right()
                    || placed.bottom() > rect.bottom()) {
                problems.add(when + ": the scroll bar at " + placed + " leaves the content " + rect);
            }
            for (Button button : buttons) {
                if (ClientChecks.overlaps(placed, Box.of(button))) {
                    problems.add(
                            when + ": the scroll bar at " + placed + " runs under " + ClientChecks.labelOf(button));
                }
            }
        }
        if (screen instanceof AbstractContainerScreen<?> container) {
            int left = ContainerScreenFields.intField(container, "leftPos");
            int top = ContainerScreenFields.intField(container, "topPos");
            for (Slot slot : container.getMenu().slots) {
                // The slot's frame: a pixel round its 16 x 16 face.
                Box box = new Box(left + slot.x - 1, top + slot.y - 1, 18, 18);
                if (box.x() < rect.x()
                        || box.y() < rect.y()
                        || box.right() > rect.right()
                        || box.bottom() > rect.bottom()) {
                    problems.add(when + ": slot " + slot.index + " at " + box + " leaves the content " + rect);
                }
            }
        }
        return null;
    }

    /** The lines of text a screen can name the place of: text, x and y. */
    private static List<String[]> textLines(Screen screen) {
        List<String[]> lines = new ArrayList<>();
        if (screen instanceof HangarScreen hangar) {
            for (DrawnText.Drawn line : HangarDrawn.priceLines(hangar)) {
                lines.add(new String[] {
                    line.text(),
                    String.valueOf(line.box().x()),
                    String.valueOf(line.box().y())
                });
            }
        } else if (screen instanceof RepairStationScreen repair) {
            for (RepairStationScreen.TextLine line : repair.textLines()) {
                lines.add(new String[] {line.text(), String.valueOf(line.x()), String.valueOf(line.y())});
            }
            for (RepairStationScreen.TextLine line : repair.introLines()) {
                lines.add(new String[] {line.text(), String.valueOf(line.x()), String.valueOf(line.y())});
            }
        } else if (screen instanceof RepairScreen) {
            for (DrawnText.Drawn line : DrawnText.of(screen)) {
                lines.add(new String[] {
                    line.text(),
                    String.valueOf(line.box().x()),
                    String.valueOf(line.box().y())
                });
            }
        }
        return lines;
    }
}
