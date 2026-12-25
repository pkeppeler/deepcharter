package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.ContainerScreenFields.intField;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterTuning;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractState;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminalTuning;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractView;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.client.continuity.ContinuityScreen;
import io.github.pkeppeler.deepcharter.client.handbook.ClientNotes;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookNote;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueState;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeConsoleScreen;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.SpecSheetScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarPaintScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarWriteOffScreen;
import io.github.pkeppeler.deepcharter.client.market.LinesButton;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.outpost.IncidentReportScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtMenuScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.client.ui.WaypointRow;
import io.github.pkeppeler.deepcharter.client.ui.WaypointsScreen;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointScreen;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.market.ProcessorView;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.market.WorkOrdersView;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.IncidentReportPayload;
import io.github.pkeppeler.deepcharter.outpost.OutpostHabitability;
import io.github.pkeppeler.deepcharter.outpost.OutpostRiskNotices;
import io.github.pkeppeler.deepcharter.outpost.OutpostRiskNotices.Unattended;
import io.github.pkeppeler.deepcharter.outpost.Ratings;
import io.github.pkeppeler.deepcharter.outpost.VisitCause;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.pad.PadView;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.records.RecordsTerminal;
import io.github.pkeppeler.deepcharter.records.RecordsView;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairView;
import io.github.pkeppeler.deepcharter.suit.OutpostRisks;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeatureProbe;
import io.github.pkeppeler.deepcharter.terminal.TerminalNotices;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.CatalogueFixtures;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.CrtDemoScreen;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.DrawnText.Drawn;
import io.github.pkeppeler.deepcharter.test.support.HangarViews;
import io.github.pkeppeler.deepcharter.test.support.HeardSounds;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import io.github.pkeppeler.deepcharter.test.support.ShippedNotes;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionLogPayload;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradePrices;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeView;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import io.github.pkeppeler.deepcharter.waypoint.WaypointState;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.ClientRecipeBook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest for #381: every mod screen fits the default window (854 x 480 at GUI scale 2, so 427 x 240), with the
 * largest realistic content. Each widget lies inside the screen and no two widgets overlap; a failure names the screen,
 * the widget and the overflow in pixels.
 *
 * <p>The screens are found, not listed. The terminal screens come from {@link TerminalTypes#all()} through {@link
 * TerminalScreens#create}, so a new terminal is built the way the game builds it (the generic {@code TerminalScreen} is
 * the online one of a type that registers none; a dead terminal opens no screen); the
 * container screens come from the menu types the mod registered and the screen each registered with {@code
 * MenuScreens}. A terminal type that adds a feature, or a menu type, with no fixture below fails the test and says so,
 * so a new one cannot be skipped. Only the screens nothing registers are named by hand ({@link #standalone}), and
 * {@code tools/tests/test_screen_layout_gate.py} fails when a screen class is neither registered nor named in this
 * file.
 *
 * <p>The text a screen draws itself ({@code graphics.text}, {@code CrtDraw.glowText}) is checked too (#411): {@link
 * DrawnText} renders the screen once into a recorder, and each string must lie inside the screen (or inside a declared
 * scroll region) and must not overlap an interactive widget. Text a widget draws on itself is the widget's, and is left
 * out. A failure names the screen, the string and the overflow in pixels. The typewriters are finished first, so the
 * full text is drawn.
 *
 * <p>No screen needs a scroll region declared: the repair station builds buttons for the rows that fit only, so its
 * widgets are checked as they are. The handbook is paged and the work order list pages, and each page is a variant
 * here.
 */
public class ScreenLayoutClientTest implements FabricClientGameTest {
    private static final int WIDTH = 427;
    /** The narrowest GUI, where the pod switch is checked again ({@link #checkNarrow}). */
    private static final int NARROW_WIDTH = 320;
    /** The cases that show the pod switch of {@link #pods}. */
    private static final Pattern SWITCHED =
            Pattern.compile("(fuel_pump|repair_station|upgrade_terminal|hangar_console) online(, longest risk line)?"
                    + "|hangar paint shop, (free|repaint|wreck|unregistered|unreadable)");
    /** The serial common to the pods of {@link #pods}, by which the switch is found. */
    private static final String FIXTURE_SERIAL = "PROSPECTOR-999";

    private static final int HEIGHT = 240;
    private static final BlockPos POS = new BlockPos(0, 64, 0);
    /** The processor's sheets the narrow pass has opened, by the key of the button that opens each. */
    private static final Set<String> NARROW_SHEETS = new HashSet<>();
    /** A step that types out any intro in one go. */
    private static final double TYPING_SECONDS = 3600;
    /** The longest a charter or player name can be. */
    private static final int NAME_LENGTH = CharterTuning.DEFAULT.maxNameLength();
    /** A balance with as many digits as an account is likely to show. */
    private static final long BALANCE = 999_999_999L;
    /** How many times the paged order sheet lists each work order: more rows than one page of it holds at {@link #HEIGHT}. */
    private static final int ORDER_SHEET_ENTRIES = 5;

    private static final int LONG_CREW = 12;
    private static final int PLAYER_NAME_LENGTH = 16;

    /** One thing to check after a screen is open: a track chosen, a page turned. */
    private record Variant(String name, VariantStep step) {}

    /** Puts the open screen in a state, and returns the layout problems the step itself found in the states it passed through (usually none). */
    @FunctionalInterface
    private interface VariantStep {
        List<String> apply(ClientGameTestContext context, Screen screen);
    }

    /**
     * A screen to open and the states to check it in. {@code screen} runs on the client thread.
     *
     * @param scrollRegions rectangles the screen scrolls its content in, if it scrolls by design. A widget that lies inside a region is not
     *                      held to the screen edge: the region is what the screen vouches for. A widget outside every region still is.
     */
    private record Case(String name, Supplier<Screen> screen, List<Variant> variants, List<Box> scrollRegions) {
        Case(String name, Supplier<Screen> screen) {
            this(name, screen, List.of(), List.of());
        }

        Case(String name, Supplier<Screen> screen, List<Variant> variants) {
            this(name, screen, variants, List.of());
        }

        /** This case for a screen that scrolls its content in {@code regions}. */
        Case scrolls(List<Box> regions) {
            return new Case(name, screen, variants, List.copyOf(regions));
        }
    }

    /** What a terminal type's online view carries, at its largest. A type that registers a feature must have one. */
    private static Map<TerminalType, TerminalFeature> features() {
        Map<TerminalType, TerminalFeature> features = new LinkedHashMap<>();
        features.put(
                HangarTerminal.TYPE,
                HangarViews.of(HangarView.MoleState.WRECKED, HangarView.PaintOffer.REPAINT, HangarView.Job.NONE));
        // The way to town on offer (#2201), so each role is laid out with its button.
        features.put(ContractTerminal.TYPE, new ContractView(true));
        features.put(TerminalTypes.UPGRADE_TERMINAL, upgradeView());
        features.put(TerminalTypes.REPAIR_STATION, new RepairView(true));
        List<WorkOrdersView.Entry> orders = new ArrayList<>();
        for (WorkOrder order : WorkOrder.values()) {
            orders.add(new WorkOrdersView.Entry(order, Math.max(0, order.quantity() - 1), order.repeatable() ? 99 : 0));
        }
        features.put(
                TerminalTypes.ORE_PROCESSOR,
                new ProcessorView(
                        new WorkOrdersView(true, orders, true),
                        OreType.byPrice().stream()
                                .map(ore -> new ProcessorView.Hold(ore, 99999))
                                .toList(),
                        Optional.of(new ProcessorView.Bricks(999, 999, 9999)),
                        ProcessorView.Sales.NONE));
        features.put(RecordsTerminal.TYPE, recordsView());
        // PADS on the pump, and the Hoist House's page with more places than one of its pages holds.
        features.put(TerminalTypes.FUEL_PUMP, padView());
        features.put(PadRegistry.HOIST_HOUSE, padView());
        return features;
    }

    /** Every outpost of this charter and of three that share, at the longest name and a dear fare, from a full pod. */
    private static PadView padView() {
        List<PadView.Destination> destinations = new ArrayList<>();
        for (int crew = 0; crew < 4; crew++) {
            for (int layer = 1; layer <= 3; layer++) {
                String name = crew == 0 ? "" : "W".repeat(NAME_LENGTH);
                destinations.add(new PadView.Destination(false, layer, UUID.randomUUID(), name, 9999, crew == 3));
            }
        }
        return new PadView(
                true, false, destinations, Optional.empty(), "PROSPECTOR-9999", 2, Optional.of("all_plated"));
    }

    /** The Hoist House page for a person on foot at an outpost whose fare home is more than they have. */
    private static TerminalView onDebtView() {
        PadView.Destination home = new PadView.Destination(true, 0, UUID.randomUUID(), "", 9999, false);
        PadView view = new PadView(true, false, List.of(home), Optional.empty(), "", 0, Optional.empty());
        return new TerminalView(POS, PadRegistry.HOIST_HOUSE.id(), Optional.of(view), List.of(), PodChoice.NONE);
    }

    /** More charters than a screen holds, with the longest names and figures, each count marked late. */
    private static RecordsView recordsView() {
        List<RecordsView.Entry> entries = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            entries.add(new RecordsView.Entry(
                    "W".repeat(CharterTuning.DEFAULT.maxNameLength()),
                    true,
                    4_096,
                    Optional.of(99_999_999L),
                    Optional.of(999),
                    Optional.of(999),
                    Optional.of(8),
                    true,
                    i == 0));
        }
        return new RecordsView(entries);
    }

    /**
     * A pod with nothing fitted and a cap below the best tiers: each track offers its tier 1, shows the tiers over it
     * locked, and the tiers above the cap carry the longest labels.
     */
    private static UpgradeView upgradeView() {
        List<UpgradeView.Slot> slots = new ArrayList<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            slots.add(new UpgradeView.Slot(track, 0, 0));
        }
        return new UpgradeView(
                Optional.of(new UpgradeView.Pod("PROSPECTOR-9999", 3, false, true, slots)),
                false,
                List.of(new UpgradeView.Fuse("pay_office", true)));
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        checkTheGateSeesAnOverflow(context);
        List<String> problems = new ArrayList<>();
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            List<Case> cases = new ArrayList<>();
            cases.addAll(terminalCases());
            cases.addAll(menuCases());
            cases.addAll(standalone());
            try {
                for (Case screenCase : cases) {
                    check(context, screenCase, problems);
                }
                for (Case screenCase : cases) {
                    if (SWITCHED.matcher(screenCase.name()).matches()) {
                        checkNarrow(context, screenCase, problems);
                    }
                }
                // With no charter the balance is 0, so the pads page says the way home would be borrowed.
                checkNarrow(
                        context, new Case("way home on debt", () -> TerminalScreens.create(onDebtView())), problems);
            } finally {
                // The recipe console's case taught the client's book the nanobots' recipe: it goes again.
                context.runOnClient(client -> {
                    ClientRecipeBook book = ClientSession.player(client).getRecipeBook();
                    book.remove(CatalogueFixtures.nanobots().id());
                    book.rebuildCollections();
                });
            }
            checkWithACharter(context, world, problems);
            context.setScreen(() -> null);
            System.out.println("[screen-layout] checked " + cases.size() + " screens at " + WIDTH + " x " + HEIGHT
                    + ": " + cases.stream().map(Case::name).toList());
        }
        require(
                NARROW_SHEETS.equals(
                        Set.of("screen.deepcharter.processor.prices", "screen.deepcharter.processor.orders")),
                "the narrow pass must open the processor's price sheet and order sheet, it opened " + NARROW_SHEETS);
        require(
                problems.isEmpty(),
                problems.size() + " layout problem(s) at the default window or at " + NARROW_WIDTH + ":\n"
                        + String.join("\n", problems));
    }

    /** The gate must fail on a screen that overflows, or a green run says nothing. */
    private static void checkTheGateSeesAnOverflow(ClientGameTestContext context) {
        List<String> problems = new ArrayList<>();
        List<String> scrolled = new ArrayList<>();
        List<String> drawn = new ArrayList<>();
        context.runOnClient(client -> {
            Screen text = new DrawnTextFixtureScreen();
            text.init(WIDTH, HEIGHT);
            drawn.addAll(problemsOf("text fixture", text, List.of()));
            Screen screen = new OverflowFixtureScreen();
            screen.init(WIDTH, HEIGHT);
            problems.addAll(problemsOf("fixture", screen, List.of()));
            Screen scrolling = new ScrollFixtureScreen();
            scrolling.init(WIDTH, HEIGHT);
            scrolled.addAll(problemsOf(
                    "scroll fixture",
                    scrolling,
                    new Case("scroll fixture", ScrollFixtureScreen::new)
                            .scrolls(List.of(SCROLL_REGION))
                            .scrollRegions()));
        });
        require(
                drawn.size() == 2,
                "the text fixture should give 2 problems (one string leaves the screen, one under a button; the"
                        + " button's own label and the string inside the screen are fine), got "
                        + drawn);
        require(
                drawn.get(0).contains("text fixture")
                        && drawn.get(0).contains("text 'PAST THE EDGE'")
                        && drawn.get(0).contains("px past the right edge"),
                "a problem names the screen, the string and the overflow in pixels, got " + drawn.get(0));
        require(
                drawn.get(1).contains("text 'UNDER'") && drawn.get(1).contains("overlaps 'ON ITS OWN'"),
                "a problem names the string and the widget under it, got " + drawn.get(1));
        List<String> overloads = new ArrayList<>();
        List<String> scissored = new ArrayList<>();
        context.runOnClient(client -> {
            Screen all = new OverloadsFixtureScreen();
            all.init(WIDTH, HEIGHT);
            overloads.addAll(problemsOf("overloads fixture", all, List.of()));
            Screen scissor = new ScissorFixtureScreen();
            scissor.init(WIDTH, HEIGHT);
            DrawnText.of(scissor).forEach(text -> scissored.add(text.text()));
        });
        require(
                overloads.size() == OVERLOAD_STRINGS.size(),
                "every overload of text and centeredText is recorded: expected " + OVERLOAD_STRINGS.size()
                        + " problems, got " + overloads.size() + ": " + overloads);
        for (String string : OVERLOAD_STRINGS) {
            require(
                    overloads.stream()
                            .anyMatch(problem -> problem.contains("text '" + string + "'")
                                    && problem.contains("past the right edge")),
                    "the string '" + string + "' past the edge is reported, got " + overloads);
        }
        require(
                scissored.equals(List.of("IN")),
                "a scissor under a translate is read in screen space: only 'IN' is inside it, got " + scissored);
        require(
                problems.size() == 2,
                "the overflowing fixture should give 2 problems (one leaves the screen, one overlap), got " + problems);
        require(
                problems.get(0).contains("fixture")
                        && problems.get(0).contains("'WIDE'")
                        && problems.get(0).contains("10 px past the right edge"),
                "a problem names the screen, the widget and the overflow in pixels, got " + problems.get(0));
        require(
                problems.get(1).contains("'WIDE' overlaps 'UNDER' by 20 x 10 px"),
                "an overlap names both widgets and the pixels, got " + problems.get(1));
        require(
                scrolled.size() == 1
                        && scrolled.getFirst().contains("'OUT'")
                        && scrolled.getFirst().contains("20 px past the right edge"),
                "past the edge inside the scroll region passes, outside it fails: expected one problem, about 'OUT',"
                        + " got "
                        + scrolled);
    }

    /** Text 20 pixels past the right edge, text on a button of its own, and a string inside the screen: only the first two are problems, and a button's own label is not. */
    private static final class DrawnTextFixtureScreen extends Screen {
        DrawnTextFixtureScreen() {
            super(Component.literal("text fixture"));
        }

        @Override
        protected void init() {
            addRenderableWidget(new CrtButton(100, 100, 80, 20, Component.literal("ON ITS OWN"), button -> {}));
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            graphics.text(font, "FINE", 10, 10, 0xFFFFFFFF);
            CrtDraw.glowText(graphics, font, "PAST THE EDGE", WIDTH - 20, 40, 0xFFFFFFFF);
            graphics.text(font, "UNDER", 110, 105, 0xFFFFFFFF);
            super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        }
    }

    /** The strings {@link OverloadsFixtureScreen} draws, one for each overload of {@code text} and {@code centeredText} the recorder overrides. */
    private static final List<String> OVERLOAD_STRINGS = List.of("S5", "S6", "F5", "F6", "C5", "C6", "K1", "K2", "K3");

    /**
     * One string past the right edge through every overload the recorder overrides. If an update routes one of them around the recorder, the
     * gate goes blind to it, and the count of problems drops below {@link #OVERLOAD_STRINGS}.
     */
    private static final class OverloadsFixtureScreen extends Screen {
        OverloadsFixtureScreen() {
            super(Component.literal("overloads fixture"));
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            int x = WIDTH - 5;
            graphics.text(font, "S5", x, 10, 0xFFFFFFFF);
            graphics.text(font, "S6", x, 30, 0xFFFFFFFF, false);
            graphics.text(font, Component.literal("F5").getVisualOrderText(), x, 50, 0xFFFFFFFF);
            graphics.text(font, Component.literal("F6").getVisualOrderText(), x, 70, 0xFFFFFFFF, false);
            graphics.text(font, Component.literal("C5"), x, 90, 0xFFFFFFFF);
            graphics.text(font, Component.literal("C6"), x, 110, 0xFFFFFFFF, false);
            graphics.centeredText(font, "K1", WIDTH, 130, 0xFFFFFFFF);
            graphics.centeredText(font, Component.literal("K2"), WIDTH, 150, 0xFFFFFFFF);
            graphics.centeredText(font, Component.literal("K3").getVisualOrderText(), WIDTH, 170, 0xFFFFFFFF);
        }
    }

    /**
     * A scissor drawn under a translation: vanilla pushes it transformed by the pose, so it covers x 100 to 140 on the screen. "IN" is drawn at
     * local x 0 (screen x 100, inside it) and stays; "OUT" at local x 100 (screen x 200, outside it) is clipped away. A scissor kept raw (0 to 40)
     * would drop "IN" and keep nothing.
     */
    private static final class ScissorFixtureScreen extends Screen {
        ScissorFixtureScreen() {
            super(Component.literal("scissor fixture"));
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            graphics.pose().pushMatrix();
            graphics.pose().translate(100f, 0f);
            graphics.enableScissor(0, 50, 40, 90);
            graphics.text(font, "IN", 0, 60, 0xFFFFFFFF);
            graphics.text(font, "OUT", 100, 60, 0xFFFFFFFF);
            graphics.disableScissor();
            graphics.pose().popMatrix();
        }
    }

    /** A button 10 pixels past the right edge, and two that overlap by 20 x 10 pixels. */
    private static final class OverflowFixtureScreen extends Screen {
        OverflowFixtureScreen() {
            super(Component.literal("fixture"));
        }

        @Override
        protected void init() {
            addRenderableWidget(Button.builder(Component.literal("WIDE"), button -> {})
                    .bounds(WIDTH - 90, 10, 100, 20)
                    .build());
            addRenderableWidget(Button.builder(Component.literal("UNDER"), button -> {})
                    .bounds(WIDTH - 110, 20, 40, 20)
                    .build());
        }
    }

    /** Where {@link ScrollFixtureScreen} scrolls: it reaches 50 pixels past the right edge. */
    private static final Box SCROLL_REGION = new Box(WIDTH - 30, 100, 80, 60);

    /** Two buttons 20 pixels past the right edge: one inside the declared scroll region, one below it. */
    private static final class ScrollFixtureScreen extends Screen {
        ScrollFixtureScreen() {
            super(Component.literal("scroll fixture"));
        }

        @Override
        protected void init() {
            addRenderableWidget(Button.builder(Component.literal("IN"), button -> {})
                    .bounds(WIDTH - 20, 110, 40, 20)
                    .build());
            addRenderableWidget(Button.builder(Component.literal("OUT"), button -> {})
                    .bounds(WIDTH - 20, 200, 40, 20)
                    .build());
        }
    }

    private static void check(ClientGameTestContext context, Case screenCase, List<String> problems) {
        Screen screen = context.computeOnClient(client -> screenCase.screen().get());
        context.setScreen(() -> screen);
        ClientWait.until(context, "the " + screenCase.name() + " screen", client -> client.gui.screen() == screen);
        problems.addAll(context.computeOnClient(client -> sizeProblem(screenCase.name(), screen)));
        problems.addAll(
                context.computeOnClient(client -> problemsOf(screenCase.name(), screen, screenCase.scrollRegions())));
        narrow(context, screenCase.name(), screen, screenCase.scrollRegions(), problems);
        System.out.println("[screen-layout] " + screenCase.name() + ": "
                + screen.getClass().getSimpleName() + ", "
                + context.computeOnClient(
                        client -> ClientChecks.visibleWidgets(screen).size()) + " widgets");
        for (Variant variant : screenCase.variants()) {
            problems.addAll(variant.step().apply(context, screen));
            String name = screenCase.name() + " / " + variant.name();
            problems.addAll(context.computeOnClient(client -> problemsOf(name, screen, screenCase.scrollRegions())));
            narrow(context, name, screen, screenCase.scrollRegions(), problems);
        }
    }

    /**
     * The open {@code screen} laid out again at the narrowest GUI (#2167), with whatever its state holds, and on the
     * ore processor the sheets that open from there; then back at the default window.
     */
    private static void narrow(
            ClientGameTestContext context, String name, Screen screen, List<Box> scrollRegions, List<String> problems) {
        String narrow = name + " at " + NARROW_WIDTH;
        problems.addAll(context.computeOnClient(client -> {
            screen.resize(NARROW_WIDTH, HEIGHT);
            return problemsOf(narrow, screen, scrollRegions);
        }));
        if (screen instanceof OreProcessorScreen) {
            narrowSheet(context, narrow, screen, "screen.deepcharter.processor.prices", problems);
            narrowSheet(context, narrow, screen, "screen.deepcharter.processor.orders", problems);
        }
        context.runOnClient(client -> screen.resize(WIDTH, HEIGHT));
    }

    /** The processor's sheet behind the button {@code key} names, if the screen offers it, each of its pages. */
    private static void narrowSheet(
            ClientGameTestContext context, String name, Screen screen, String key, List<String> problems) {
        String open =
                context.computeOnClient(client -> Component.translatable(key).getString());
        if (!context.computeOnClient(client -> offers(screen, open))) {
            return;
        }
        context.clickScreenButton(open);
        NARROW_SHEETS.add(key);
        for (int page = 1; ; page++) {
            String shown = name + " / " + open + " page " + page;
            problems.addAll(context.computeOnClient(client -> problemsOf(shown, screen, List.of())));
            if (!context.computeOnClient(client -> offers(screen, ">"))) {
                break;
            }
            context.clickScreenButton(">");
        }
        // The page is the screen's own state: leave it on the first, where the case's own steps expect it.
        while (context.computeOnClient(client -> offers(screen, "<"))) {
            context.clickScreenButton("<");
        }
        context.clickScreenButton(context.computeOnClient(client ->
                Component.translatable("screen.deepcharter.processor.back").getString()));
    }

    /** Whether {@code screen} shows a button labelled {@code label} that takes a press. */
    private static boolean offers(Screen screen, String label) {
        return ClientChecks.buttons(screen).stream()
                .anyMatch(button -> button.visible
                        && button.active
                        && button.getMessage().getString().equals(label));
    }

    /**
     * The pod switch at the narrowest GUI (#1601): each screen with the three-pod fixture's switch is laid out again at
     * {@value #NARROW_WIDTH} x {@value #HEIGHT}, where the longest serial and paint name must still clear the title,
     * and the switch's swatch, which no drawn-text check sees, must stand on no text.
     */
    private static void checkNarrow(ClientGameTestContext context, Case screenCase, List<String> problems) {
        Screen screen = context.computeOnClient(client -> screenCase.screen().get());
        context.setScreen(() -> screen);
        ClientWait.until(context, "the " + screenCase.name() + " screen", client -> client.gui.screen() == screen);
        String name = screenCase.name() + " at " + NARROW_WIDTH;
        problems.addAll(context.computeOnClient(client -> {
            screen.resize(NARROW_WIDTH, HEIGHT);
            List<String> found = new ArrayList<>(problemsOf(name, screen, screenCase.scrollRegions()));
            if (SWITCHED.matcher(screenCase.name()).matches()) {
                found.addAll(swatchProblems(name, screen));
            }
            return found;
        }));
        System.out.println("[screen-layout] " + name + ": the pod switch checked");
    }

    /** Text drawn where the pod switch's swatch stands, left of the switch's button. Client thread. */
    private static List<String> swatchProblems(String name, Screen screen) {
        Font font = Minecraft.getInstance().font;
        List<Button> switches = ClientChecks.buttons(screen).stream()
                .filter(button -> button.getMessage().getString().contains(FIXTURE_SERIAL))
                .toList();
        if (switches.isEmpty()) {
            return List.of(name + ": no pod switch naming " + FIXTURE_SERIAL);
        }
        Button button = switches.getFirst();
        int size = CrtDraw.swatchSize(font);
        int top = button.getY() + (button.getHeight() - font.lineHeight) / 2 - 1;
        Box swatch = new Box(button.getX() - CrtDraw.SWATCH_GAP - size, top, size, size);
        List<String> found = new ArrayList<>();
        for (Drawn drawn : DrawnText.of(screen)) {
            if (ClientChecks.overlaps(drawn.box(), swatch)) {
                found.add(name + ": text '" + drawn.shortText() + "' lies under the pod switch's swatch at " + swatch);
            }
        }
        return found;
    }

    private static List<String> sizeProblem(String name, Screen screen) {
        return screen.width == WIDTH && screen.height == HEIGHT
                ? List.of()
                : List.of(name + ": the test window is 854 x 480 at GUI scale 2, a screen of " + WIDTH + " x " + HEIGHT
                        + ", got " + screen.width + " x " + screen.height);
    }

    /**
     * Every way the screen's widgets (and, for a container screen, its panel and slots) leave the window or overlap. A widget inside one of
     * {@code scrollRegions} may reach past the screen edge. Client thread.
     */
    private static List<String> problemsOf(String name, Screen screen, List<Box> scrollRegions) {
        List<String> problems = new ArrayList<>();
        for (AbstractWidget widget : ClientChecks.visibleWidgets(screen)) {
            if (scrollRegions.stream().noneMatch(region -> contains(region, Box.of(widget)))) {
                ClientChecks.boxLeavesScreen(screen, ClientChecks.describe(widget), Box.of(widget))
                        .ifPresent(problem -> problems.add(name + ": " + problem));
            }
            if (widget instanceof Button button) {
                ClientChecks.labelClipped(button).ifPresent(problem -> problems.add(name + ": " + problem));
            }
            // A two-line button's lines are what it draws, not its label.
            if (widget instanceof LinesButton button) {
                Font font = Minecraft.getInstance().font;
                int room = CrtButton.labelRoom(button.getWidth());
                button.lines().stream()
                        .filter(line -> CrtText.width(font, line) > room)
                        .forEach(line -> problems.add(name + ": the line '" + line + "' is "
                                + (CrtText.width(font, line) - room) + " px wider than its button"));
            }
        }
        List<AbstractWidget> interactive = ClientChecks.interactiveWidgets(screen);
        for (int i = 0; i < interactive.size(); i++) {
            ClientChecks.widgetOverlaps(interactive.get(i), interactive.subList(i + 1, interactive.size()))
                    .ifPresent(problem -> problems.add(name + ": " + problem));
        }
        finishTyping(screen);
        List<Box> parked = parkedSlots(screen);
        for (Drawn drawn : DrawnText.of(screen)) {
            if (parked.stream().anyMatch(slot -> overlaps(slot, drawn.box()))) {
                continue;
            }
            if (scrollRegions.stream().noneMatch(region -> contains(region, drawn.box()))) {
                DrawnText.leavesScreen(screen, drawn).ifPresent(problem -> problems.add(name + ": " + problem));
            }
            DrawnText.underWidget(drawn, interactive).ifPresent(problem -> problems.add(name + ": " + problem));
        }
        if (screen instanceof AbstractContainerScreen<?> container) {
            int left = intField(container, "leftPos");
            int top = intField(container, "topPos");
            ClientChecks.boxLeavesScreen(
                            screen,
                            "the panel",
                            new Box(left, top, intField(container, "imageWidth"), intField(container, "imageHeight")))
                    .ifPresent(problem -> problems.add(name + ": " + problem));
            for (Slot slot : container.getMenu().slots) {
                if (screen instanceof PodScreen pod && !pod.shows(slot)) {
                    continue;
                }
                ClientChecks.boxLeavesScreen(screen, "slot " + slot.index, new Box(left + slot.x, top + slot.y, 16, 16))
                        .ifPresent(problem -> problems.add(name + ": " + problem));
            }
        }
        return problems;
    }

    /** A typewriter draws the text it has revealed, so the layout is checked with all of it revealed: a step long enough to type any intro. The screen keeps its typewriters in a private map. */
    private static void finishTyping(Screen screen) {
        if (screen instanceof CrtMenuScreen<?> menu) {
            menu.typewriter().advance(TYPING_SECONDS);
            return;
        }
        if (!(screen instanceof CrtScreen)) {
            return;
        }
        try {
            Field field = CrtScreen.class.getDeclaredField("typewriters");
            field.setAccessible(true);
            ((Map<?, ?>) field.get(screen)).keySet().forEach(writer -> ((Typewriter) writer).advance(TYPING_SECONDS));
        } catch (ReflectiveOperationException e) {
            throw new LinkageError("CrtScreen has no field typewriters; the gate reads it by name", e);
        }
    }

    /**
     * The slots of the pod screen's other view, which its narrow layout parks far off the screen: the only boxes the
     * screen-edge rule passes over.
     */
    private static List<Box> parkedSlots(Screen screen) {
        if (!(screen instanceof PodScreen pod)) {
            return List.of();
        }
        int left = intField(pod, "leftPos");
        int top = intField(pod, "topPos");
        return pod.getMenu().slots.stream()
                .filter(slot -> !pod.shows(slot))
                .map(slot -> new Box(left + slot.x, top + slot.y, 16, 16))
                .toList();
    }

    private static boolean overlaps(Box one, Box other) {
        return other.x() < one.right()
                && other.right() > one.x()
                && other.y() < one.bottom()
                && other.bottom() > one.y();
    }

    private static boolean contains(Box region, Box box) {
        return box.x() >= region.x()
                && box.y() >= region.y()
                && box.right() <= region.right()
                && box.bottom() <= region.bottom();
    }

    private static List<Case> terminalCases() {
        Map<TerminalType, TerminalFeature> features = features();
        List<Case> cases = new ArrayList<>();
        for (TerminalType type : TerminalTypes.all()) {
            if (!type.id().getNamespace().equals(DeepCharter.MOD_ID)) {
                continue; // the gametest mod registers terminals of its own to test the framework
            }
            boolean registers = TerminalFeatureProbe.registersFeature(type);
            require(
                    registers == features.containsKey(type),
                    "terminal " + type.id()
                            + (registers
                                    ? " adds a view feature but has no fixture in ScreenLayoutClientTest.features()"
                                    : " has a fixture there but registers no feature"));
            String id = type.id().getPath();
            TerminalView online = onlineView(type, features);
            List<Variant> variants = List.of();
            if (type == ContractTerminal.TYPE) {
                // The server's state arrives after the screen is open, so each role is a variant of the open screen.
                variants = contractStates().stream()
                        .<Variant>map(state -> new Variant("role " + state.role(), (context, screen) -> {
                            context.runOnClient(client -> ((ContractScreen) screen).show(state));
                            return List.of();
                        }))
                        .collect(Collectors.toCollection(ArrayList::new));
                variants.add(new Variant("crew list, more than fit", ScreenLayoutClientTest::longCrewList));
            } else if (type == TerminalTypes.UPGRADE_TERMINAL) {
                variants = Stream.concat(upgradeTrackVariants(false).stream(), Stream.of(fuseVariant()))
                        .toList();
            } else if (type == TerminalTypes.REPAIR_STATION) {
                variants = List.of(new Variant("supplies", (context, screen) -> {
                    context.clickScreenButton("SUPPLIES");
                    return List.of();
                }));
            } else if (type == TerminalTypes.ORE_PROCESSOR) {
                // WITHDRAW ORE swaps the sheet for the list of ores, here all seven at the largest count.
                variants = List.of(new Variant("withdraw list", (context, screen) -> {
                    context.clickScreenButton("WITHDRAW ORE");
                    return List.of();
                }));
            }
            cases.add(new Case(id + " online", () -> TerminalScreens.create(online), variants));
            if (type == TerminalTypes.UPGRADE_TERMINAL) {
                TerminalView voided =
                        new TerminalView(POS, type.id(), Optional.of(voidPartsView()), List.of(), PodChoice.NONE);
                cases.add(new Case(
                        id + " online, void top parts over the cap",
                        () -> TerminalScreens.create(voided),
                        Stream.concat(upgradeTrackVariants(true).stream(), Stream.of(fuseVariant()))
                                .toList()));
                TerminalView allShut =
                        new TerminalView(POS, type.id(), Optional.of(fiveFusesView()), List.of(), PodChoice.NONE);
                cases.add(new Case(
                        id + " online, five fuses none for sale",
                        () -> TerminalScreens.create(allShut),
                        List.of(fuseVariant())));
            }
            if (type == TerminalTypes.FUEL_PUMP || type == TerminalTypes.ORE_PROCESSOR) {
                TerminalView risky = riskyView(online);
                cases.add(new Case(id + " online, longest risk line", () -> TerminalScreens.create(risky)));
            }
        }
        return cases;
    }

    /**
     * The online view of {@code type} at its largest, with the switch of three pods of the longest serials and paint
     * names: the fixture the pod-colours scenario shows the narrow switch with.
     */
    // test-seam: the pod-colours evidence scenario stills the layout gate's own fixture at 320 and 427
    public static TerminalView longestSwitchView(TerminalType type) {
        return onlineView(type, features());
    }

    /** The online view of {@code type}, its feature and its pod switch (#1657) at their largest. */
    private static TerminalView onlineView(TerminalType type, Map<TerminalType, TerminalFeature> features) {
        return new TerminalView(POS, type.id(), Optional.ofNullable(features.get(type)), List.of(), pods(type));
    }

    /**
     * What a pod terminal's switch offers at its longest: a parked pod of each of several charters' longest serials,
     * the last one served, so the switch reads its highest place.
     */
    private static PodChoice pods(TerminalType type) {
        List<PodChoice.Option> parked = List.of(
                new PodChoice.Option(UUID.randomUUID(), "PROSPECTOR-9999", Optional.of(HullPaint.PLUM)),
                new PodChoice.Option(UUID.randomUUID(), "PROSPECTOR-9998", Optional.of(HullPaint.SAND)),
                new PodChoice.Option(UUID.randomUUID(), "PROSPECTOR-9997", Optional.of(HullPaint.COBALT)));
        boolean servesOne = type == TerminalTypes.FUEL_PUMP
                || type == TerminalTypes.REPAIR_STATION
                || type == TerminalTypes.UPGRADE_TERMINAL
                || type == HangarTerminal.TYPE;
        return servesOne ? new PodChoice(parked, Optional.of(parked.getLast().id())) : PodChoice.NONE;
    }

    /**
     * {@code online} with the risk lines the outposts' two terminals draw under the header: the longest each can say, a
     * whole shell short on every axis it is judged on, and, on the pump, an unattended hall with every risk (ADR 0135).
     */
    private static TerminalView riskyView(TerminalView online) {
        return new TerminalView(
                POS,
                online.type(),
                online.feature(),
                Stream.concat(
                                OutpostRisks.lines(
                                        Optional.of(new Ratings(5, 5, 5, 5)),
                                        new OutpostHabitability.Status(false, 442, 442, OutpostHabitability.AXES))
                                        .stream(),
                                online.type().equals(TerminalTypes.FUEL_PUMP.id())
                                        ? OutpostRiskNotices.lines(new Unattended(9999, 442, true, 9999)).stream()
                                        : Stream.<Component>empty())
                        .toList(),
                online.pods());
    }

    /**
     * The ore processor draws its account line only for a player on a charter, and the order rows sit under that line, so its online cases
     * are checked again once the player has founded one (#993: the risk line pushed the line under the rows). Every work order is listed.
     * With the risk line no row fits under the account line, so the heading opens the order sheet; that case lists each order several times,
     * so the sheet has more than one page, and each page, with its pager beside BACK, is checked.
     */
    private static void checkWithACharter(
            ClientGameTestContext context, TestSingleplayerContext world, List<String> problems) {
        world.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            require(
                    Charters.found(server, player.getUUID(), "W".repeat(NAME_LENGTH))
                            .isEmpty(),
                    "founding the charter should succeed");
        });
        ClientWait.until(
                context,
                "the new charter on the client",
                client -> ClientCharter.view().isPresent(),
                client -> "no charter");
        // With nothing in the account every row for sale says what it lacks, the longest rows there are (#2167).
        TerminalView shop = onlineView(TerminalTypes.UPGRADE_TERMINAL, features());
        check(
                context,
                new Case(
                        "upgrade_terminal online, nothing to spend",
                        () -> TerminalScreens.create(shop),
                        upgradeTrackVariants(false)),
                problems);
        world.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            require(TestMoney.deposit(server, charter, BALANCE).isEmpty(), "the deposit should succeed");
        });
        ClientWait.until(
                context,
                "the account line showing the deposit",
                client -> OreProcessorScreen.accountLine().endsWith("$" + Money.format(BALANCE)),
                client -> "account line '" + OreProcessorScreen.accountLine() + "'");
        TerminalView online = onlineView(TerminalTypes.ORE_PROCESSOR, features());
        TerminalView risky = withOrderSheetPages(riskyView(online));
        check(context, new Case("ore_processor online, on a charter", () -> TerminalScreens.create(online)), problems);
        TerminalView named = withParkedHolds(online);
        check(
                context,
                new Case(
                        "ore_processor online, the parked holds named, on a charter",
                        () -> TerminalScreens.create(named)),
                problems);
        check(
                context,
                new Case(
                        "ore_processor online, longest risk line, more orders than a page, on a charter",
                        () -> TerminalScreens.create(risky),
                        List.of(new Variant("every page of the order sheet", ScreenLayoutClientTest::everyOrderPage))),
                problems);
        checkInDebt(context, world, problems);
    }

    /**
     * A charter in debt (#2196): every terminal says so in the line it opens with, at the default GUI and the
     * narrowest.
     */
    private static void checkInDebt(
            ClientGameTestContext context, TestSingleplayerContext world, List<String> problems) {
        world.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            require(TestMoney.borrow(server, charter, BALANCE).isEmpty(), "borrowing should succeed");
        });
        ClientWait.until(
                context,
                "the debt on the client",
                client ->
                        ClientCharter.view().map(charter -> charter.debt() > 0).orElse(false),
                client -> "charter " + ClientCharter.view());
        for (TerminalType type : TerminalTypes.all()) {
            if (!type.id().getNamespace().equals(DeepCharter.MOD_ID)) {
                continue;
            }
            TerminalView online = onlineView(type, features());
            String name = type.id().getPath() + " online, in debt";
            check(context, new Case(name, () -> TerminalScreens.create(online)), problems);
            problems.addAll(context.computeOnClient(
                    client -> debtLineMissing(name, Objects.requireNonNull(client.gui.screen(), name))));
            context.runOnClient(
                    client -> Objects.requireNonNull(client.gui.screen(), name).resize(NARROW_WIDTH, HEIGHT));
            problems.addAll(context.computeOnClient(client ->
                    problemsOf(name + " at 320", Objects.requireNonNull(client.gui.screen(), name), List.of())));
        }
        // The pads' page after a refused press, the owing charter's debt line under it, at the narrowest GUI.
        Component holder = Component.translatable("screen.deepcharter.pad.carries_them", "W".repeat(16), "Cicatrium");
        Component refused = Component.translatable("screen.deepcharter.pad.carries_more", holder, 2);
        List<PadView.Destination> two = padView().destinations().subList(0, 2);
        TerminalView noticed = new TerminalView(
                POS,
                PadRegistry.HOIST_HOUSE.id(),
                Optional.of(new PadView(
                        true, false, two, Optional.empty(), "PROSPECTOR-9999", 2, Optional.of("all_plated"))),
                List.of(refused),
                PodChoice.NONE);
        checkNarrow(
                context, new Case("pads page, refused press in debt", () -> TerminalScreens.create(noticed)), problems);
    }

    /** A terminal of a charter in debt that draws no line saying so. Run on the client thread, typed out. */
    private static List<String> debtLineMissing(String name, Screen screen) {
        String start =
                Component.translatable("screen.deepcharter.terminal.debt", "").getString();
        String word = start.substring(0, start.indexOf(' ') + 1);
        return DrawnText.of(screen).stream().anyMatch(line -> line.text().startsWith(word))
                ? List.of()
                : List.of(name + " shows no debt line");
    }

    /**
     * {@code view} with the notice the processor shows with several pods parked (#1657), at its longest: two of the
     * longest serials and the count of the rest.
     */
    private static TerminalView withParkedHolds(TerminalView view) {
        return new TerminalView(
                view.pos(),
                view.type(),
                view.feature(),
                List.of(TerminalNotices.good(Component.translatable(
                        "deepcharter.market.notice.pods_more", "PROSPECTOR-9999", "PROSPECTOR-9998", 99))),
                view.pods());
    }

    /**
     * Opens the order sheet from its heading and checks each page, the pager beside BACK among its buttons, turning with the pager while it
     * can. The view lists more orders than a page holds, so there is a second page.
     */
    private static List<String> everyOrderPage(ClientGameTestContext context, Screen screen) {
        context.clickScreenButton("WORK ORDERS");
        require(
                context.computeOnClient(client -> ((OreProcessorScreen) screen).showingOrders()),
                "WORK ORDERS opens the order sheet");
        List<String> problems = new ArrayList<>();
        int listed = ORDER_SHEET_ENTRIES * WorkOrder.values().length;
        for (int page = 1; page <= listed; page++) {
            int shown = page;
            problems.addAll(context.computeOnClient(
                    client -> problemsOf("ore_processor order sheet / page " + shown, screen, List.of())));
            if (!context.computeOnClient(client -> ClientChecks.buttons(screen).stream()
                    .anyMatch(button ->
                            button.active && button.getMessage().getString().equals(">")))) {
                require(
                        page >= 2,
                        "the order sheet lists " + listed + " orders on one page; the pager was never laid out");
                return problems;
            }
            context.clickScreenButton(">");
        }
        throw new AssertionError("the order sheet turned more pages than it lists orders");
    }

    /** {@code view} with each work order listed {@link #ORDER_SHEET_ENTRIES} times, more than one page of the order sheet holds. */
    private static TerminalView withOrderSheetPages(TerminalView view) {
        ProcessorView processor = view.feature(ProcessorView.class).orElseThrow();
        List<WorkOrdersView.Entry> orders = new ArrayList<>();
        for (int i = 0; i < ORDER_SHEET_ENTRIES; i++) {
            orders.addAll(processor.orders().orders());
        }
        return new TerminalView(
                view.pos(),
                view.type(),
                Optional.of(new ProcessorView(
                        new WorkOrdersView(true, orders, true),
                        processor.cargo(),
                        processor.bricks(),
                        ProcessorView.Sales.NONE)),
                view.notices(),
                view.pods());
    }

    /** The contract terminal at each role, with the longest names and as many rows as it lists. */
    private static List<ContractState> contractStates() {
        String name = "W".repeat(NAME_LENGTH);
        List<ContractState.Listing> listings = Collections.nCopies(
                ContractTerminalTuning.DEFAULT.listedRows(), new ContractState.Listing(name, false));
        List<String> names = Collections.nCopies(ContractTerminalTuning.DEFAULT.applicantRows(), name);
        int total = listings.size() + 5;
        List<String> revivable = Collections.nCopies(ContractTerminalTuning.DEFAULT.revivableRows(), name);
        return List.of(
                new ContractState(
                        ContractState.Role.NONE,
                        "",
                        listings,
                        total,
                        revivable,
                        revivable.size() + 2,
                        List.of(),
                        0,
                        false,
                        false,
                        Optional.of("screen.deepcharter.contract.refused"),
                        ContractState.Crew.NONE),
                new ContractState(
                        ContractState.Role.APPLICANT,
                        name,
                        List.of(),
                        0,
                        List.of(),
                        0,
                        List.of(),
                        0,
                        false,
                        false,
                        Optional.empty(),
                        ContractState.Crew.NONE),
                new ContractState(
                        ContractState.Role.CREW,
                        name,
                        List.of(),
                        0,
                        List.of(),
                        0,
                        List.of(),
                        0,
                        false,
                        false,
                        Optional.empty(),
                        ContractState.Crew.NONE),
                new ContractState(
                        ContractState.Role.DIRECTOR,
                        name,
                        List.of(),
                        0,
                        List.of(),
                        0,
                        names,
                        total,
                        false,
                        false,
                        Optional.empty(),
                        longCrew()));
    }

    /** A crew of more than any window lists, with the longest names, one removal armed. */
    private static ContractState.Crew longCrew() {
        List<ContractState.Member> members = new ArrayList<>();
        for (int i = 0; i < LONG_CREW; i++) {
            members.add(new ContractState.Member(new UUID(0, i), (i == 0 ? "M" : "W").repeat(PLAYER_NAME_LENGTH)));
        }
        return new ContractState.Crew(
                members, Optional.of(new ContractState.Armed(new UUID(0, 0), true)), ContractState.ARM_WINDOW_TICKS);
    }

    /** Opens the Director's crew list, open charter and all, and checks it again at {@value #NARROW_WIDTH} wide. */
    private static List<String> longCrewList(ClientGameTestContext context, Screen screen) {
        context.runOnClient(client -> ((ContractScreen) screen)
                .show(new ContractState(
                        ContractState.Role.DIRECTOR,
                        "W".repeat(NAME_LENGTH),
                        List.of(),
                        0,
                        List.of(),
                        0,
                        List.of(),
                        0,
                        false,
                        true,
                        Optional.of("deepcharter.charter.refusal.not_your_crew"),
                        longCrew())));
        context.clickScreenButton("CREW LIST (" + LONG_CREW + ")");
        return context.computeOnClient(client -> {
            int width = screen.width;
            int height = screen.height;
            screen.resize(NARROW_WIDTH, HEIGHT);
            List<String> found = problemsOf("contract crew list at " + NARROW_WIDTH, screen, List.of());
            screen.resize(width, height);
            return found;
        });
    }

    /**
     * Every track with its best tier fitted, void (another charter's part) and over the cap: the longest fitted line,
     * "FITTED  TIER 6  (WORKS AS TIER 3)  (VOID)", over every tier for sale.
     */
    private static UpgradeView voidPartsView() {
        List<UpgradeView.Slot> slots = new ArrayList<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            slots.add(new UpgradeView.Slot(track, track.maxTier(), 0));
        }
        return new UpgradeView(
                Optional.of(new UpgradeView.Pod("PROSPECTOR-9999", 3, false, true, slots)),
                false,
                List.of(new UpgradeView.Fuse("pay_office", false)));
    }

    /** The fuse column at its longest (#2193's five buildings), where no fuse is for sale yet. */
    private static UpgradeView fiveFusesView() {
        return new UpgradeView(
                upgradeView().pod(), false, Collections.nCopies(5, new UpgradeView.Fuse("pay_office", false)));
    }

    /**
     * Chooses each track in turn: the right column lists that track's tiers, so its length changes. {@code topFitted}
     * says the fixture has every track at its best tier, which the track buttons show.
     */
    private static List<Variant> upgradeTrackVariants(boolean topFitted) {
        List<Variant> variants = new ArrayList<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            variants.add(new Variant("track " + track.id() + " chosen", (context, screen) -> {
                // The screen offers no way to choose a track but its button, whose label is this lang key with the
                // track's name and installed tier.
                String label = context.computeOnClient(client -> Component.translatable(
                                "screen.deepcharter.upgrade.track",
                                Component.translatable("deepcharter.upgrade.track." + track.id())
                                        .getString(),
                                topFitted ? track.maxTier() : 0)
                        .getString());
                UpgradeScreen upgrade = (UpgradeScreen) screen;
                context.runOnClient(client -> UpgradeShown.reveal(upgrade, track));
                context.clickScreenButton(label);
                ClientWait.until(context, "the track " + track.id(), client -> UpgradeShown.isChosen(upgrade, track));
                return List.of();
            }));
        }
        return variants;
    }

    /** The right column as FUSES turns it (#2205), for a fuse on sale and one not yet, at 427 and at 320 wide. */
    private static Variant fuseVariant() {
        return new Variant("fuses", (context, screen) -> {
            context.clickScreenButton("FUSES");
            context.waitTicks(1); // tick-wait: the rebuilt column is laid out on the next tick
            List<String> problems =
                    new ArrayList<>(context.computeOnClient(client -> problemsOf("fuses", screen, List.of())));
            context.runOnClient(client -> screen.resize(NARROW_WIDTH, HEIGHT));
            problems.addAll(context.computeOnClient(client -> problemsOf("fuses at 320", screen, List.of())));
            context.runOnClient(client -> screen.resize(WIDTH, HEIGHT));
            context.clickScreenButton("PARTS");
            return problems;
        });
    }

    /** One screen for each menu type the mod registered, built with the screen constructor it registered with {@code MenuScreens}. */
    private static List<Case> menuCases() {
        Map<MenuType<?>, MenuFixture> fixtures = new LinkedHashMap<>();
        // The pod screen is one size whatever the pod: a big hold turns pages. Its largest is the biggest bay there
        // is, so every hold slot shows and so do the page buttons.
        int bay = Math.round(PodTuning.Cargo.DEFAULT.slots()
                * UpgradeTuning.DEFAULT.ratio(ComponentTrack.CARGO_BAY, ComponentTrack.CARGO_BAY.maxTier()));
        fixtures.put(
                PodMenu.TYPE,
                new MenuFixture(
                        id -> {
                            PodMenu menu = new PodMenu(
                                    id,
                                    ClientSession.player(Minecraft.getInstance())
                                            .getInventory(),
                                    new PodMenu.Opening(-1, false));
                            // The hold's size, as the server sends it.
                            menu.setData(PodMenu.CAPACITY, bay);
                            // A stack in each store, so their slots show.
                            menu.hopperSlot(0).set(new ItemStack(Items.STONE, 64));
                            menu.rackSlot(0).set(new ItemStack(SlagBrick.item(), 24));
                            return menu;
                        },
                        "pod screen, hold of " + bay,
                        Component.literal("PROSPECTOR-0001")));
        Map<?, ?> constructors = menuConstructors();
        List<Case> cases = new ArrayList<>();
        for (MenuType<?> type : BuiltInRegistries.MENU) {
            Identifier id =
                    Objects.requireNonNull(BuiltInRegistries.MENU.getKey(type), "a registered menu type has a key");
            if (!id.getNamespace().equals(DeepCharter.MOD_ID)) {
                continue;
            }
            MenuFixture fixture = Objects.requireNonNull(
                    fixtures.get(type),
                    () -> "menu " + id
                            + " has no fixture in ScreenLayoutClientTest.menuCases(): add the menu at its largest");
            require(constructors.containsKey(type), "menu " + id + " registered no screen with MenuScreens");
            cases.add(new Case(
                    "menu " + id.getPath() + ", " + fixture.what(),
                    () -> menuScreen(
                            Objects.requireNonNull(constructors.get(type), "constructors.get(type) is absent"),
                            fixture.menu().apply(1),
                            fixture.title())));
        }
        require(
                fixtures.size() == cases.size(),
                "a fixture names a menu the mod did not register: " + fixtures.keySet());
        return cases;
    }

    /** A menu at its largest, and the title the server opens it with. */
    private record MenuFixture(IntFunction<AbstractContainerMenu> menu, String what, Component title) {}

    /** Vanilla keeps the registered screen constructors in a private map and exposes no way to read it. */
    private static Map<?, ?> menuConstructors() {
        try {
            Field field = MenuScreens.class.getDeclaredField("SCREENS");
            field.setAccessible(true);
            return (Map<?, ?>) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new LinkageError(
                    "MenuScreens has no field SCREENS; the gate reads the registered screens from it", e);
        }
    }

    private static Screen menuScreen(Object constructor, AbstractContainerMenu menu, Component title) {
        try {
            Class<?> type = Class.forName("net.minecraft.client.gui.screens.MenuScreens$ScreenConstructor");
            Method create = type.getMethod("create", AbstractContainerMenu.class, Inventory.class, Component.class);
            create.setAccessible(true);
            Minecraft client = Minecraft.getInstance();
            return (Screen) create.invoke(
                    constructor, menu, ClientSession.player(client).getInventory(), title);
        } catch (ReflectiveOperationException e) {
            throw new LinkageError("could not build a menu screen", e);
        }
    }

    /** The incident report with the most lines the server sends, each the longest it can be: dear items, a count of five digits. */
    private static IncidentReportPayload longestIncidentReport() {
        List<IncidentReportPayload.Line> lines = new ArrayList<>();
        Identifier[] items = {
            Identifier.parse("minecraft:enchanted_golden_apple"),
            Identifier.parse("minecraft:netherite_upgrade_smithing_template")
        };
        for (int i = 0; i < IncidentReportPayload.MAX_LINES; i++) {
            lines.add(new IncidentReportPayload.Line(
                    items[i % items.length],
                    99999,
                    IncidentReportPayload.Kind.values()[i % IncidentReportPayload.Kind.values().length]));
        }
        return new IncidentReportPayload(1, 99999, lines, 99, 99, List.of(VisitCause.values()));
    }

    /** A waypoint with the longest distances a row holds; {@code own} has the longest name a player can give. */
    private static WaypointRow farthestWaypoint(boolean own) {
        Component name = own
                ? Component.literal("W".repeat(Waypoint.MAX_NAME))
                : Component.translatable("deepcharter.hangar.wreck_marker");
        PlaceMarker.Shape shape = (dx, dy, half) -> dx == dy;
        return new WaypointRow(
                name,
                -1,
                shape,
                Optional.of(new PlaceMarker.Target(name, -1, shape, Vec3.ZERO, 2000, -2000)),
                true,
                true,
                own,
                () -> {},
                () -> {},
                Optional.empty(),
                own ? Optional.of(back -> {}) : Optional.empty());
    }

    /** The longest name a player can have. */
    private static final String CREWMATE = "W".repeat(16);

    /** However narrow the row, it says whose the waypoint is: a crewmate's has no screen of its own to say it. */
    private static List<String> namesTheCrewmate(ClientGameTestContext context, Screen screen) {
        return context.computeOnClient(client -> {
            List<String> problems = new ArrayList<>();
            for (int width : new int[] {screen.width, NARROW_WIDTH}) {
                int[] before = {screen.width, screen.height};
                screen.resize(width, screen.height);
                List<String> drawn =
                        DrawnText.of(screen).stream().map(Drawn::text).toList();
                if (drawn.stream().noneMatch(text -> text.endsWith(", by " + CREWMATE))) {
                    problems.add("a crewmate's waypoint without its owner at " + width + " wide: " + drawn);
                }
                screen.resize(before[0], before[1]);
            }
            return problems;
        });
    }

    /** One that a crewmate shares, with the longest names, for a player who has no room for a copy. */
    private static WaypointRow crewsWaypoint() {
        WaypointRow like = farthestWaypoint(true);
        return new WaypointRow(
                Component.translatable("screen.deepcharter.waypoints.crews", like.name(), CREWMATE),
                like.colour(),
                like.shape(),
                like.target(),
                true,
                false,
                false,
                () -> {},
                () -> {},
                Optional.of(new WaypointRow.Keep(like.name().getString(), CREWMATE, false, false, () -> {})),
                Optional.empty());
    }

    /** The list with the wreck and {@code own} waypoints, and the longest line over its foot. */
    private static WaypointsScreen waypoints(int own) {
        List<WaypointRow> rows = Stream.of(
                        Stream.of(farthestWaypoint(false)),
                        Stream.of(crewsWaypoint()).limit(own),
                        Stream.generate(() -> farthestWaypoint(true)).limit(own))
                .flatMap(row -> row)
                .toList();
        Component refusal = Component.translatable(
                "screen.deepcharter.waypoints.locked",
                Money.format(UpgradePrices.listed(ComponentTrack.MAP_MEMORY, 1)));
        return new WaypointsScreen(
                () -> rows, () -> new WaypointsScreen.Adding(Optional.of(refusal), back -> {}), Optional.empty());
    }

    /** The screens nothing registers: the handbook, opened from a key, the UI kit's demo, and the Continuity Event's, opened at a death. */
    private static List<Case> standalone() {
        List<Case> cases = new ArrayList<>();
        cases.add(new Case("ui demo", CrtDemoScreen::new));
        // The largest numbers there are; the buttons show only once the laugh ends, so the variants wait for them, then
        // show DISCONNECT. Built outside a death, the screen is not the live sequence: it plays none of the sequence's
        // sounds, which nothing would ever stop.
        AtomicReference<@Nullable HeardSounds> heard = new AtomicReference<>();
        cases.add(new Case(
                "continuity event",
                () -> {
                    Minecraft client = Minecraft.getInstance();
                    heard.set(HeardSounds.listen(
                            client, sound -> sound.getIdentifier().getPath().startsWith("continuity.")));
                    return new ContinuityScreen(ClientSession.player(client), 99999, 9999);
                },
                List.of(new Variant("its buttons", (context, screen) -> {
                    ClientWait.until(
                            context,
                            "RETURN TO WORK shown",
                            client -> !ClientChecks.visibleWidgets(screen).isEmpty());
                    HeardSounds sequence =
                            Objects.requireNonNull(heard.get(), "<listening since the screen was built>");
                    context.runOnClient(client -> sequence.close());
                    List<Identifier> sequenceSounds = sequence.started().stream()
                            .map(SoundInstance::getIdentifier)
                            .toList();
                    require(
                            sequenceSounds.isEmpty(),
                            "a Continuity Event screen that is not the live sequence plays nothing, it played "
                                    + sequenceSounds);
                    RealInput.key(context, InputConstants.KEY_ESCAPE, 0);
                    return List.of();
                }))));
        cases.add(new Case("incident report", () -> new IncidentReportScreen(longestIncidentReport(), null)));
        // The waypoint list (#2262), empty and with the longest distances its row holds.
        WaypointsScreen.Adding adding = new WaypointsScreen.Adding(Optional.empty(), back -> {});
        cases.add(new Case("waypoints, empty", () -> new WaypointsScreen(List::of, () -> adding, Optional.empty())));
        cases.add(new Case("waypoints, the wreck", () -> waypoints(0)));
        cases.add(new Case(
                "waypoints, as many as there can be",
                () -> waypoints(WaypointState.MOST),
                List.of(new Variant("whose each is", ScreenLayoutClientTest::namesTheCrewmate))));
        // One of the player's own (#2289): the longest name, with why it cannot be saved.
        Waypoint own =
                new Waypoint(1, "W".repeat(Waypoint.MAX_NAME), WaypointMark.RING, new Waypoint.Spot(0, 2000, 0), true);
        cases.add(new Case("waypoint, new", () -> new WaypointScreen(1, own.spot(), new CrtDemoScreen())));
        cases.add(new Case("waypoint, changed", () -> new WaypointScreen(own, new CrtDemoScreen())));
        // The hangar console's paint shop (#1601): the longest serials on the switch, with every line the shop can show
        // for the pod it serves.
        TerminalView hangar = onlineView(HangarTerminal.TYPE, features());
        for (HangarView.PaintOffer offer : HangarView.PaintOffer.values()) {
            HangarView paint = HangarViews.of(HangarView.MoleState.NONE, offer, HangarView.Job.NONE);
            PodChoice pods = offer == HangarView.PaintOffer.NO_POD ? PodChoice.NONE : hangar.pods();
            cases.add(new Case(
                    "hangar paint shop, " + offer.name().toLowerCase(Locale.ROOT),
                    () -> new HangarPaintScreen(new TerminalView(
                            hangar.pos(),
                            hangar.type(),
                            Optional.<TerminalFeature>of(paint),
                            hangar.notices(),
                            pods))));
        }
        // The console in each place the Mole and the first tow can stand (#2167), with the dearest wreck to restore.
        Map<String, HangarView> states = new LinkedHashMap<>();
        for (HangarView.MoleState mole : HangarView.MoleState.values()) {
            states.put(
                    "mole " + mole, dearest(HangarViews.of(mole, HangarView.PaintOffer.REPAINT, HangarView.Job.NONE)));
        }
        for (HangarView.JobState state : HangarView.JobState.values()) {
            HangarView.Job job = new HangarView.Job(state, HangarViews.DEEP, false, true);
            states.put(
                    "job " + state,
                    dearest(HangarViews.of(HangarView.MoleState.WORKING, HangarView.PaintOffer.REPAINT, job)));
            states.put(
                    "job " + state + ", mole wrecked",
                    HangarViews.of(HangarView.MoleState.WRECKED, HangarView.PaintOffer.REPAINT, job));
            // A free tug and a fuse still to come have a button and a line of their own.
            HangarView.Job waiting = new HangarView.Job(state, HangarViews.DEEP, true, false);
            states.put(
                    "job " + state + ", free tug, no fuse",
                    dearest(HangarViews.of(HangarView.MoleState.WORKING, HangarView.PaintOffer.REPAINT, waiting)));
        }
        states.forEach((state, shown) -> cases.add(new Case(
                "hangar console, " + state,
                () -> TerminalScreens.create(new TerminalView(
                        hangar.pos(),
                        hangar.type(),
                        Optional.<TerminalFeature>of(shown),
                        hangar.notices(),
                        hangar.pods())))));
        // Its write-off (#2419): nothing to give up, and several pods at their longest, asked and not.
        HangarView.Lost badger = HangarViews.lost(Chassis.BADGER, "BADGER-0001", false);
        HangarView several = HangarViews.losing(
                List.of(
                        HangarViews.lost(Chassis.MOLE, "MOLE-9999", true),
                        badger,
                        HangarViews.lost(Chassis.PROSPECTOR, "PROSPECTOR-9999", false)),
                Optional.empty());
        Map.of(
                        "nothing lost",
                        HangarViews.losing(List.of(), Optional.empty()),
                        "several",
                        several,
                        "asked",
                        HangarViews.asked(several, badger, HangarView.ARM_WINDOW_TICKS))
                .forEach((state, losses) -> cases.add(new Case(
                        "hangar write-off, " + state,
                        () -> new HangarWriteOffScreen(new TerminalView(
                                hangar.pos(),
                                hangar.type(),
                                Optional.<TerminalFeature>of(losses),
                                hangar.notices(),
                                hangar.pods())))));
        // The longest sheet there is: a part with a stock tier and six bought ones.
        cases.add(new Case(
                "comms log",
                () -> new TransmissionLogScreen(new TransmissionLogPayload(
                        TransmissionCatalog.all().stream().map(Transmission::id).toList(),
                        "W".repeat(NAME_LENGTH),
                        "W".repeat(NAME_LENGTH)))));
        cases.add(new Case(
                "comms log, no charter",
                () -> new TransmissionLogScreen(new TransmissionLogPayload(List.of(), "", "the Director"))));
        cases.add(new Case("spec sheet", () -> new SpecSheetScreen(ComponentItems.item(ComponentTrack.DRILL))));
        // The recipe console a chest's R opens, at the longest recipe of the fixtures: the nanobots' 3 x 3 grid and
        // long name.
        cases.add(new Case("recipe console", () -> {
            ClientRecipeBook book =
                    ClientSession.player(Minecraft.getInstance()).getRecipeBook();
            book.add(CatalogueFixtures.nanobots());
            book.rebuildCollections();
            return new RecipeConsoleScreen(
                    null, RepairRegistry.item(Consumable.HULL_NANOBOTS), CatalogueState.Mode.RECIPES);
        }));
        // The notes the game ships, all found: the longest real one is what the page must hold.
        List<HandbookNote> notes =
                ShippedNotes.ids().stream().map(ClientNotes::entry).toList();
        cases.add(new Case(
                "handbook",
                () -> {
                    return new HandbookScreen(
                            ShippedHandbook.everyChapterFull(Minecraft.getInstance()), id -> true, id -> {}, notes);
                },
                handbookVariants(notes)));
        return cases;
    }

    /** {@code view} with the bought Badger to restore, the longest price the console's button can name. */
    private static HangarView dearest(HangarView view) {
        return new HangarView(
                view.mole(),
                99,
                view.lost(),
                view.asked(),
                Optional.of(new HangarView.Restore(Chassis.BADGER, Optional.of("BADGER-9999"), false, 0)),
                view.paint(),
                view.job());
    }

    /** More sheets than the handbook has; past it, Next is going round in circles. */
    private static final int HANDBOOK_MAX_SHEETS = 500;

    /**
     * Every sheet of the handbook, every chapter full so each has all its text, walked with Next from the cover, so a
     * page whose text runs on to more sheets is checked on each; then the Notes tab with its list and with a Note open.
     */
    private static List<Variant> handbookVariants(List<HandbookNote> notes) {
        List<Variant> variants = new ArrayList<>();
        variants.add(new Variant(
                "every sheet",
                (context, screen) -> context.computeOnClient(client -> {
                    HandbookScreen handbook = (HandbookScreen) screen;
                    List<String> problems = new ArrayList<>();
                    handbook.goTo(0);
                    AbstractWidget next = ClientChecks.visibleWidgets(handbook).stream()
                            .filter(widget -> widget.getMessage()
                                    .getString()
                                    .equals(Component.translatable("deepcharter.handbook.screen.next")
                                            .getString()))
                            .findFirst()
                            .orElseThrow(() -> new AssertionError("the handbook shows no Next button"));
                    for (int sheet = 1; ; sheet++) {
                        require(sheet <= HANDBOOK_MAX_SHEETS, "Next never reaches the end of the handbook");
                        for (int tick = 0; tick < HandbookScreenTuning.current().flipTicks(); tick++) {
                            handbook.tick();
                        }
                        problems.addAll(problemsOf("handbook / sheet " + sheet, handbook, List.of()));
                        if (!next.active) {
                            return problems;
                        }
                        handbook.mouseClicked(
                                new MouseButtonEvent(
                                        next.getX() + 2,
                                        next.getY() + 2,
                                        new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)),
                                false);
                    }
                })));
        variants.add(new Variant("notes tab", (context, screen) -> {
            context.runOnClient(client -> ((HandbookScreen) screen).showNotes());
            return List.of();
        }));
        variants.add(new Variant("every note open", (context, screen) -> {
            HandbookScreen handbook = (HandbookScreen) screen;
            List<String> problems = new ArrayList<>();
            for (HandbookNote note : notes) {
                context.runOnClient(client -> handbook.openNote(note.id()));
                for (int sheet = 0; sheet < context.computeOnClient(client -> handbook.noteSheets()); sheet++) {
                    int turned = sheet;
                    context.runOnClient(client -> handbook.turnNote(turned));
                    problems.addAll(context.computeOnClient(client -> problemsOf(
                            "handbook / note " + note.number() + ", sheet " + (turned + 1), handbook, List.of())));
                }
            }
            return problems;
        }));
        return variants;
    }
}
