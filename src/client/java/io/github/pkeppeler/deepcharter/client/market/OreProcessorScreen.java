package io.github.pkeppeler.deepcharter.client.market;

import io.github.pkeppeler.deepcharter.charter.CharterView;
import io.github.pkeppeler.deepcharter.charter.SaleSplit;
import io.github.pkeppeler.deepcharter.client.charter.AccountText;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalNoticeLine;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.PanelButton;
import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.market.ProcessorView;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.market.WorkOrders;
import io.github.pkeppeler.deepcharter.market.WorkOrdersView;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

/**
 * The online screen of the ore processor: the price of each ore, the charter's account, the two "sell all" buttons
 * and, at the foot of the price column, the two buttons that use a pod's spoil: slag brick and salvage crates. Where
 * the slag brick is (the parked pods' racks and the pack) sits on the title's row, so the result of MAKE SLAG BRICK
 * stays on screen. A button
 * only asks the server; the server decides, and the account shown is the one it last synced, so it changes when a sale goes through.
 *
 * <p>While the charter owes, each sell button and order row says how the money would divide, and after a sale the
 * greeting's line says how it did (#2277). Both ask {@link SaleSplit}, as the sale does.
 *
 * <p>WITHDRAW ORE swaps the sheet for a list of the ores the parked pods hold, each with buttons that move 1, 10 or all of it into the pack (#536). BACK returns to the sheet.
 *
 * <p>When not one order row fits between the account line and WITHDRAW ORE (a risk line and a wrapped intro take the room, #993), the work order
 * heading becomes a button that swaps the sheet for the orders alone, paged, with BACK.
 */
public final class OreProcessorScreen extends TerminalViewScreen {
    private static final int MARGIN = 24;
    private static final int BUTTON_WIDTH = OrderRowButton.WIDTH;
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 6;
    private static final int CLOSE_WIDTH = 90;
    /**
     * The width of each of the three amount buttons of an ore row, which sit at the right edge with the ore's name and
     * count to their left.
     */
    private static final int AMOUNT_WIDTH = 56;
    /** The amount buttons' width with their short wording, for a row whose ore and count need the room. */
    private static final int AMOUNT_SHORT_WIDTH = 36;

    private static final int PAGER_WIDTH = 16;
    /** What the pager takes beside the heading, gaps included. */
    private static final int PAGER_ROOM = 3 * GAP + 2 * PAGER_WIDTH;
    /** The pixels kept between the pager and the bottom row of buttons. */
    private static final int ROW_CLEARANCE = 2;
    /** The room a button keeps round its label, on each side. */
    private static final int LABEL_PAD = 4;
    /** The space kept between the order rows and what is above and below them. */
    private static final int ORDER_GAP = 3;

    private static final int ORDER_ROW_GAP = 2;

    private final Typewriter typewriter;
    /** True once the sheet's line has typed out, so that a sale's longer line never blanks the prices as it types. */
    private boolean greeted;
    /** The charter's debt at the last layout: the sell buttons and order rows are made again when it changes. */
    private long builtDebt;

    private final List<String> drawnMoreOrders = new ArrayList<>();
    /** The order rows of the page on screen, remade by {@link #layout()}. */
    private final List<OrderRowButton> orderRows = new ArrayList<>();

    private int page;
    private int pages = 1;
    /** True while the sheet is the list of ores to withdraw. */
    private boolean withdrawing;
    /**
     * True while the sheet is the work orders alone, opened from the heading when no row fits under the account line.
     */
    private boolean showingOrders;
    /** True when the last layout made the work order heading a button, so the heading is not drawn as text under it. */
    private boolean headingIsButton;
    /** True while the sheet is the price list alone, opened from PRICES when the list does not fit the right column. */
    private boolean showingPrices;
    /** The main sheet's left column width, as the last layout chose it ({@link #layout}). */
    private int leftWidth = BUTTON_WIDTH;
    /** Whether the last layout drew the price list in the right column, rather than a PRICES button to its sheet. */
    private boolean pricesInline = true;
    /** The ores listed by the last layout of the withdraw list and the y of each, for the text beside its buttons. */
    private final List<ProcessorView.Hold> listedHolds = new ArrayList<>();

    private final List<Integer> holdRows = new ArrayList<>();
    /** The key of the withdraw rows' ore and count line, as the last layout chose it to fit. */
    private String rowKey = "screen.deepcharter.processor.withdraw_row";

    private final ScrollList holds = new ScrollList(
            "screen.deepcharter.processor.withdraw_scroll",
            () -> cargo().size(),
            this::holdsPerPage,
            this::rebuildWidgets);

    /** True when the last layout of the main sheet dropped PAYS from the order rows' progress line to fit. */
    private boolean shortOrders;

    public OreProcessorScreen(TerminalView view) {
        super(Component.translatable(TerminalTypes.ORE_PROCESSOR.block().getDescriptionId()), view, MARGIN);
        this.typewriter = typewriter(
                () -> saleResult()
                        .orElseGet(() ->
                                AccountText.greeting(Component.translatable("screen.deepcharter.processor.intro"))),
                new TypewriterSound());
    }

    @Override
    public Typewriter typewriter() {
        return typewriter;
    }

    /** The slag brick as the server last sent it, or empty while the Brickworks is shut (#2206). */
    private Optional<ProcessorView.Bricks> bricks() {
        return view.feature(ProcessorView.class).flatMap(ProcessorView::bricks);
    }

    /**
     * Where the slag brick is, as the server last sent it: the parked pods' racks against their size, and the pack.
     * MAKE SLAG BRICK changes it, so the result stays on screen after the passing line (#1649). The long form names
     * the brick; on a screen too narrow for it beside the title, the short form. Of several pods, one whose rack holds
     * more than it takes is named with its own count; where its serial is too long too, only its chassis is cut, to the
     * first letter (P-0001): each chassis counts from 1. The line below has the first two pods' serials whole. Empty
     * while the Brickworks is shut.
     */
    public String bricksLine() {
        Optional<ProcessorView.Bricks> held = bricks();
        if (held.isEmpty()) {
            return "";
        }
        ProcessorView.Bricks bricks = held.get();
        int room = contentWidth(MARGIN) - CrtText.width(font, title.getString().toUpperCase(Locale.ROOT)) - GAP;
        return Stream.of(
                        bricksLine(bricks, "", UnaryOperator.identity()),
                        bricksLine(bricks, "_short", UnaryOperator.identity()))
                .filter(line -> CrtText.width(font, line) <= room)
                .findFirst()
                .orElseGet(() -> bricksLine(bricks, "_short", OreProcessorScreen::shortSerial));
    }

    private static String shortSerial(String serial) {
        int number = serial.lastIndexOf('-');
        return number < 1 ? serial : serial.charAt(0) + serial.substring(number);
    }

    private static String bricksLine(ProcessorView.Bricks bricks, String form, UnaryOperator<String> serial) {
        // Beside other pods a rack over its size speaks for itself: the sum would hide which pod it is.
        Optional<ProcessorView.OverRack> over =
                bricks.over().filter(rack -> !rack.serial().isEmpty() && rack.size() != bricks.rackSize());
        if (over.isPresent()) {
            return Component.translatable(
                            "screen.deepcharter.processor.bricks_over" + form,
                            serial.apply(over.get().serial()),
                            over.get().racked(),
                            over.get().size(),
                            bricks.carried())
                    .getString()
                    .toUpperCase(Locale.ROOT);
        }
        Component line = bricks.rackSize() > 0
                ? Component.translatable(
                        "screen.deepcharter.processor.bricks" + form,
                        bricks.racked(),
                        bricks.rackSize(),
                        bricks.carried())
                : Component.translatable("screen.deepcharter.processor.bricks_no_pod" + form, bricks.carried());
        return line.getString().toUpperCase(Locale.ROOT);
    }

    @Override
    public void tick() {
        super.tick();
        greeted |= typewriter.done();
        // Another member's sale or purchase moves the debt with no view for this screen.
        if (debt() != builtDebt) {
            rebuildWidgets();
        }
    }

    /** What the charter owes, as the server last synced it. */
    private static long debt() {
        return ClientCharter.view().map(CharterView::debt).orElse(0L);
    }

    private ProcessorView.Sales sales() {
        return view.feature(ProcessorView.class).map(ProcessorView::sales).orElse(ProcessorView.Sales.NONE);
    }

    /** What the sale or order reward this view answers brought in and how it divided (#2277). */
    private Optional<Component> saleResult() {
        return sales().last().map(last -> {
            SaleSplit split = last.split();
            return split.stillOwed() > 0
                    ? Component.translatable(
                            last.order() ? "screen.deepcharter.processor.paid" : "screen.deepcharter.processor.sold",
                            Money.format(split.amount()),
                            Money.format(split.toAccount()),
                            Money.format(split.toDebt()),
                            Money.format(split.stillOwed()))
                    : Component.translatable(
                            last.order()
                                    ? "screen.deepcharter.processor.paid_cleared"
                                    : "screen.deepcharter.processor.sold_cleared",
                            Money.format(split.amount()),
                            Money.format(split.toAccount()),
                            Money.format(split.toDebt()));
        });
    }

    /**
     * The lines a sell button for {@code total} may draw, best first: one split line with the total, then the total
     * beside the label, then the split over two lines. Just the label while the charter owes nothing or there is
     * nothing to sell.
     */
    private List<List<String>> sellForms(String key, long total) {
        String label = Component.translatable(key).getString();
        long owed = debt();
        if (owed <= 0 || total <= 0) {
            return List.of(List.of(label));
        }
        SaleSplit split = SaleSplit.of(total, owed);
        String withTotal = Component.translatable(
                        "screen.deepcharter.processor.split_total",
                        Money.format(total),
                        Money.format(split.toAccount()),
                        Money.format(split.toDebt()))
                .getString();
        String labelTotal = Component.translatable(
                        "screen.deepcharter.processor.sell_total", label, Money.format(total))
                .getString();
        String you = Component.translatable(
                        "screen.deepcharter.processor.split_you", Money.format(total), Money.format(split.toAccount()))
                .getString();
        String toDebt = Component.translatable("screen.deepcharter.processor.split_debt", Money.format(split.toDebt()))
                .getString();
        return List.of(List.of(label, withTotal), List.of(labelTotal, splitLine(split)), List.of(label, you, toDebt));
    }

    private int widest(List<String> lines) {
        return lines.stream().mapToInt(line -> CrtText.width(font, line)).max().orElse(0);
    }

    /** The lines a sell button draws in the left column as it is now. */
    private List<String> sellLines(String key, long total) {
        List<List<String>> forms = sellForms(key, total);
        int room = leftWidth - 2 * LABEL_PAD;
        return forms.stream().filter(form -> widest(form) <= room).findFirst().orElse(forms.getLast());
    }

    /** How a work order's pay would divide, in the sell buttons' words; empty while the charter owes nothing. */
    private Optional<String> orderSplit(WorkOrdersView.Entry entry) {
        if (entry.done() || debt() <= 0) {
            return Optional.empty();
        }
        return Optional.of(splitLine(SaleSplit.of(entry.order().reward(), debt())));
    }

    private static String splitLine(SaleSplit split) {
        return Component.translatable(
                        "screen.deepcharter.processor.split",
                        Money.format(split.toAccount()),
                        Money.format(split.toDebt()))
                .getString();
    }

    /** A sell button of {@code lines}: its label, and under it, while the charter owes, how the sale divides. */
    private void addSellButton(int y, String key, List<String> lines, Identifier action) {
        Component label = Component.translatable(key);
        if (lines.size() == 1) {
            addRenderableWidget(new CrtButton(
                    contentLeft(MARGIN),
                    y,
                    leftWidth,
                    BUTTON_HEIGHT,
                    label,
                    button -> press(button, action, new CompoundTag())));
            return;
        }
        addRenderableWidget(new LinesButton(
                contentLeft(MARGIN),
                y,
                leftWidth,
                label,
                lines,
                1,
                button -> press(button, action, new CompoundTag())));
    }

    /** The room a sell button needs for its best wording, or for its narrowest; 0 when neither shows a split. */
    private int splitWidth(boolean best) {
        int widest = 0;
        for (List<List<String>> forms : List.of(
                sellForms("screen.deepcharter.processor.sell_cargo", sales().cargo()),
                sellForms("screen.deepcharter.processor.sell_inventory", sales().carried()))) {
            if (forms.getFirst().size() > 1) {
                int need = best
                        ? widest(forms.getFirst())
                        : forms.stream().mapToInt(this::widest).min().orElseThrow();
                widest = Math.max(widest, need + 2 * LABEL_PAD);
            }
        }
        return widest;
    }

    /** The text of the account line, empty when the player is on no charter. */
    public static String accountLine() {
        return ClientCharter.view()
                .map(charter -> Component.translatable(
                                "screen.deepcharter.processor.account", Money.format(charter.balance()))
                        .getString())
                .orElse("");
    }

    @Override
    protected void layout() {
        orderRows.clear();
        headingIsButton = false;
        builtDebt = debt();
        if (withdrawing()) {
            layoutWithdrawal();
            return;
        }
        if (showingOrders()) {
            layoutOrderSheet();
            return;
        }
        if (showingPrices()) {
            layoutPriceSheet();
            return;
        }
        chooseColumns();
        int left = contentLeft(MARGIN);
        int closeY = contentBottom(MARGIN) - BUTTON_HEIGHT;
        // The Brickworks' two buttons are not there while it is shut (#2206). CLOSE gives up width before PRESS CRATE
        // does, down to its own label, so a narrow left column keeps both.
        boolean brickworks = bricks().isPresent();
        int pressNeed = labelWidth("screen.deepcharter.processor.press") + 2 * LABEL_PAD;
        int closeWidth = Math.max(
                labelWidth("screen.deepcharter.processor.close") + 2 * LABEL_PAD,
                Math.min(CLOSE_WIDTH, brickworks ? leftWidth - GAP - pressNeed : leftWidth));
        addRenderableWidget(new CrtButton(
                left,
                closeY,
                closeWidth,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.close"),
                button -> super.onClose()));
        List<String> carried = sellLines("screen.deepcharter.processor.sell_inventory", sales().carried());
        List<String> hold = sellLines("screen.deepcharter.processor.sell_cargo", sales().cargo());
        int inventoryY = closeY - GAP - LinesButton.heightOf(carried);
        addSellButton(inventoryY, "screen.deepcharter.processor.sell_inventory", carried, OreProcessor.SELL_INVENTORY);
        int cargoY = inventoryY - GAP - LinesButton.heightOf(hold);
        addSellButton(cargoY, "screen.deepcharter.processor.sell_cargo", hold, OreProcessor.SELL_CARGO);
        if (brickworks) {
            layoutBrickworks(left, closeY, closeWidth);
        }
        if (!pricesInline) {
            addRenderableWidget(new CrtButton(
                    rightColumn(),
                    accountTop(),
                    contentRight(MARGIN) - rightColumn(),
                    BUTTON_HEIGHT,
                    Component.translatable("screen.deepcharter.processor.prices"),
                    button -> showPrices(true)));
        }
        int withdrawY = cargoY - GAP - BUTTON_HEIGHT;
        addRenderableWidget(new CrtButton(
                left,
                withdrawY,
                leftWidth,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.withdraw"),
                button -> startWithdrawing()));
        layoutOrders(withdrawY);
    }

    /** MAKE SLAG BRICK and PRESS CRATE, on the close button's row. */
    private void layoutBrickworks(int left, int closeY, int closeWidth) {
        // Not beside the cargo button: the prices run down the right column to there and past it, and a button on that
        // row hides the last of them.
        addRenderableWidget(new CrtButton(
                rightColumn(),
                closeY,
                contentRight(MARGIN) - rightColumn(),
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.fuse"),
                button -> press(button, OreProcessor.FUSE_SPOIL, new CompoundTag())));
        // On the close button's row, between the two: the right column above it holds the prices, the heading and
        // the pager.
        int pressLeft = left + closeWidth + GAP;
        addRenderableWidget(new CrtButton(
                pressLeft,
                closeY,
                rightColumn() - GAP - pressLeft,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.press"),
                button -> press(button, OreProcessor.PRESS_CRATES, new CompoundTag())));
    }

    /** Escape on the withdraw, order or price sheet goes where its BACK does. */
    @Override
    public void onClose() {
        if (withdrawing) {
            stopWithdrawing();
        } else if (showingOrders) {
            showOrders(false);
        } else if (showingPrices) {
            showPrices(false);
        } else {
            super.onClose();
        }
    }

    private void startWithdrawing() {
        withdrawing = true;
        turnPage();
    }

    private void stopWithdrawing() {
        withdrawing = false;
        turnPage();
    }

    /** The price list as drawn, top to bottom: each ore and what this terminal pays for one, dearest first (#1445). */
    public List<String> priceLines() {
        // The server pays the price of the band the terminal stands in, in the level that is the client's own.
        Level level = Objects.requireNonNull(
                Objects.requireNonNull(minecraft, "a screen draws once it is open").level,
                "a processor screen opens in a world");
        return OreType.byPrice().stream()
                .map(ore -> Component.translatable(
                                "screen.deepcharter.processor.price",
                                Component.translatable(OreRegistry.item(ore).getDescriptionId())
                                        .getString()
                                        .toUpperCase(Locale.ROOT),
                                Money.format(
                                        OutpostRates.orePrice(level, view.pos().getY(), ore)))
                        .getString())
                .toList();
    }

    /**
     * Whether the main sheet fits its screen (#1685, #1885): every button's label inside its button, the price list
     * (when it is drawn there) inside the right column's width, and the work order heading with its pager above the
     * bottom row and inside the right edge. {@code OreProcessorClientTest} asserts it at each window size it opens, so
     * a ladder or a label that outgrows the screen fails there, before it reaches a player.
     */
    // test-seam: OreProcessorClientTest asserts the layout, whose geometry is private to this screen
    public boolean layoutFits() {
        for (var child : children()) {
            if (child instanceof PanelButton button
                    && child instanceof AbstractWidget widget
                    && button.panelLabelWidth(font) + 2 * LABEL_PAD > widget.getWidth()) {
                return false;
            }
        }
        // The pager is there only when the orders take more than a page; the heading's text always is.
        int headingRight = rightColumn() + CrtText.width(font, orderHeading()) + (pages > 1 ? PAGER_ROOM : 0);
        boolean heading = headingRowBottom(headingTop()) <= priceRoomBottom() && headingRight <= contentRight(MARGIN);
        return heading && (!pricesInline || rightColumn() + widestPrice() <= contentRight(MARGIN));
    }

    /** Whether the last layout drew the price list in the right column, rather than PRICES and its sheet. */
    // test-seam: OreProcessorClientTest asserts the list is on the sheet at the default window
    public boolean pricesInline() {
        return pricesInline;
    }

    /** The ore in the cargo of the pods parked here, as the server last sent it. */
    public List<ProcessorView.Hold> cargo() {
        return view.feature(ProcessorView.class).map(ProcessorView::cargo).orElse(List.of());
    }

    /** True while the sheet is the list of ores to withdraw. */
    public boolean withdrawing() {
        return withdrawing;
    }

    /** True while the sheet is the work orders alone. */
    public boolean showingOrders() {
        return showingOrders;
    }

    private void showOrders(boolean shown) {
        showingOrders = shown;
        turnPage();
    }

    /** True while the sheet is the price list alone. */
    public boolean showingPrices() {
        return showingPrices;
    }

    private void showPrices(boolean shown) {
        showingPrices = shown;
        turnPage();
    }

    /**
     * Chooses the main sheet's columns (#1685, #1885). The left column takes the standard button width, narrowed only
     * as far as the right column needs for the price list and the work order heading with its pager, and no narrower
     * than its own widest label. The price list is drawn in the right column when it fits there, across and down to the
     * heading above the bottom row; otherwise PRICES stands in its place and opens the list as a sheet of its own.
     */
    private void chooseColumns() {
        int heading = CrtText.width(font, widestHeading()) + PAGER_ROOM;
        shortOrders = false;
        // A narrow screen drops the word PAYS before the orders squeeze the heading or the button under the prices.
        int rightNeed = Math.max(heading, labelWidth("screen.deepcharter.processor.fuse") + 2 * LABEL_PAD);
        shortOrders = contentWidth(MARGIN) - 2 * GAP - leftLabelsWidth() < rightNeed;
        int leftNeed = leftLabelsWidth();
        int inlineLeft = contentWidth(MARGIN) - 2 * GAP - Math.max(widestPrice(), heading);
        leftWidth = Math.max(leftNeed, Math.min(BUTTON_WIDTH, inlineLeft));
        // The line about the shut office goes under the heading, so the prices keep its room too or fold away.
        pricesInline = inlineLeft >= leftNeed
                && headingRowBottom(pricesBottom() + GAP) + moreOrdersHeight() <= priceRoomBottom();
        if (!pricesInline) {
            leftWidth = Math.max(leftNeed, Math.min(BUTTON_WIDTH, contentWidth(MARGIN) - 2 * GAP - heading));
        }
        // The left column takes what the right can spare to say the sale's split in full (#2277).
        int spare = contentWidth(MARGIN)
                - 2 * GAP
                - Math.max(pricesInline ? Math.max(widestPrice(), heading) : heading, rightNeed);
        leftWidth = Math.max(leftWidth, Math.min(Math.min(splitWidth(true), BUTTON_WIDTH), spare));
    }

    /** The widest label the left column's buttons and order rows draw, with the room round it. */
    private int leftLabelsWidth() {
        int widest = 0;
        for (String key : List.of(
                "screen.deepcharter.processor.sell_inventory",
                "screen.deepcharter.processor.sell_cargo",
                "screen.deepcharter.processor.withdraw")) {
            widest = Math.max(widest, labelWidth(key) + 2 * LABEL_PAD);
        }
        for (WorkOrdersView.Entry entry : listedOrders()) {
            int text = Math.max(CrtText.width(font, titleLine(entry)), CrtText.width(font, progressLine(entry)));
            int split = orderSplit(entry).map(line -> CrtText.width(font, line)).orElse(0);
            widest = Math.max(widest, Math.max(text, split) + 2 * LABEL_PAD);
        }
        return Math.max(widest, splitWidth(false));
    }

    private int labelWidth(String key) {
        return CrtText.width(font, Component.translatable(key).getString());
    }

    private int widestPrice() {
        return priceLines().stream()
                .mapToInt(line -> CrtText.width(font, line))
                .max()
                .orElse(0);
    }

    /** The heading at its widest: with a page count of two digits each. */
    private String widestHeading() {
        return Component.translatable("screen.deepcharter.processor.orders_page", 99, 99)
                .getString();
    }

    /** The bottom of the work order heading's row when its line is at {@code top}: the pager, centred on the line. */
    private int headingRowBottom(int top) {
        return top + (font.lineHeight - BUTTON_HEIGHT) / 2 + BUTTON_HEIGHT;
    }

    /** How low the right column's prices and heading (its pager) may reach: just clear of the bottom row of buttons. */
    private int priceRoomBottom() {
        return contentBottom(MARGIN) - BUTTON_HEIGHT - ROW_CLEARANCE;
    }

    /** The price sheet: what the list says, the list in as many columns as the width holds, and BACK. */
    private void layoutPriceSheet() {
        addRenderableWidget(new CrtButton(
                contentLeft(MARGIN),
                contentBottom(MARGIN) - BUTTON_HEIGHT,
                CLOSE_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.back"),
                button -> showPrices(false)));
    }

    /** Draws the price sheet's list, column by column, dearest first. */
    private void extractPriceSheet(GuiGraphicsExtractor graphics, CrtTuning tuning) {
        CrtDraw.glowText(
                graphics,
                font,
                Component.translatable("screen.deepcharter.processor.prices_heading")
                        .getString(),
                contentLeft(MARGIN),
                underHeader(),
                tuning.phosphorColor());
        for (SheetRow row : sheetRows()) {
            // The bright phosphor, as the heading: the dim green reads weakly over the scanlines at 320 x 240.
            CrtDraw.glowText(graphics, font, row.line(), row.x(), row.y(), tuning.phosphorColor());
        }
    }

    /** A line of the price sheet and where it is drawn. */
    private record SheetRow(String line, int x, int y) {}

    /**
     * The price sheet's lines, column by column, in as many columns as the width holds. Each column is as wide as its
     * own longest line: the dear ores of the deep layers have the longest names and prices, and stand together.
     */
    private List<SheetRow> sheetRows() {
        List<String> lines = priceLines();
        for (int columns = lines.size(); columns > 1; columns--) {
            List<SheetRow> rows = sheetRows(lines, columns);
            if (rows.stream().allMatch(row -> row.x() + CrtText.width(font, row.line()) <= contentRight(MARGIN))) {
                return rows;
            }
        }
        return sheetRows(lines, 1);
    }

    private List<SheetRow> sheetRows(List<String> lines, int columns) {
        int perColumn = Math.ceilDiv(lines.size(), columns);
        List<SheetRow> rows = new ArrayList<>();
        int x = contentLeft(MARGIN);
        int widest = 0;
        for (int i = 0; i < lines.size(); i++) {
            int row = i % perColumn;
            if (i > 0 && row == 0) {
                x += widest + 3 * GAP;
                widest = 0;
            }
            rows.add(new SheetRow(lines.get(i), x, sheetRowsTop() + row * priceStep()));
            widest = Math.max(widest, CrtText.width(font, lines.get(i)));
        }
        return rows;
    }

    // test-seam: OreProcessorClientTest asserts the price sheet's geometry, which is private to this screen
    public boolean priceSheetFits() {
        int backTop = contentBottom(MARGIN) - BUTTON_HEIGHT;
        return sheetRows().stream()
                .allMatch(row -> row.x() + CrtText.width(font, row.line()) <= contentRight(MARGIN)
                        && row.y() + font.lineHeight <= backTop);
    }

    /** How many ore rows fit between the heading and the back button. */
    private int holdsPerPage() {
        return Math.max(1, (contentBottom(MARGIN) - BUTTON_HEIGHT - GAP - holdsTop()) / (BUTTON_HEIGHT + GAP));
    }

    /** The y of the first ore row, under the heading that says what the list does, however many lines it wraps to. */
    private int holdsTop() {
        int headingLines = CrtText.wrap(
                        font,
                        Component.translatable("screen.deepcharter.processor.withdraw_heading")
                                .getString(),
                        contentWidth(MARGIN))
                .size();
        return underHeader()
                + headingLines * (font.lineHeight + CrtTuning.current().lineSpacing())
                + GAP;
    }

    /** The wording of every row: the amount buttons' width and label keys, and the key of the ore and count line. */
    private record Amounts(int width, String one, String ten, String all, String row) {
        static final List<Amounts> WIDEST_FIRST = List.of(
                new Amounts(
                        AMOUNT_WIDTH,
                        "screen.deepcharter.processor.withdraw_one",
                        "screen.deepcharter.processor.withdraw_ten",
                        "screen.deepcharter.processor.withdraw_all",
                        "screen.deepcharter.processor.withdraw_row"),
                new Amounts(
                        AMOUNT_SHORT_WIDTH,
                        "screen.deepcharter.processor.withdraw_one_short",
                        "screen.deepcharter.processor.withdraw_ten_short",
                        "screen.deepcharter.processor.withdraw_all_short",
                        "screen.deepcharter.processor.withdraw_row"),
                new Amounts(
                        AMOUNT_SHORT_WIDTH,
                        "screen.deepcharter.processor.withdraw_one_short",
                        "screen.deepcharter.processor.withdraw_ten_short",
                        "screen.deepcharter.processor.withdraw_all_short",
                        "screen.deepcharter.processor.withdraw_row_short"));
    }

    /**
     * The first wording, longest first, under which the ore and count of every row in the list fit left of the
     * buttons: the count is what the player reads the row for. Long buttons (TAKE ONE), then short ones (ONE), then
     * also the row without "IN CARGO", which the heading already says. The last is used even if a row still does not
     * fit.
     */
    private Amounts amounts(List<ProcessorView.Hold> rows, int right) {
        for (Amounts wording : Amounts.WIDEST_FIRST) {
            int room = right - 3 * wording.width() - 2 * GAP - GAP - contentLeft(MARGIN);
            if (rows.stream().allMatch(hold -> CrtText.width(font, rowLabel(hold, wording.row())) <= room)) {
                return wording;
            }
        }
        return Amounts.WIDEST_FIRST.getLast();
    }

    /** A row's ore and its count in the cargo, as drawn left of its buttons, in the wording {@code key}. */
    private static String rowLabel(ProcessorView.Hold hold, String key) {
        return Component.translatable(
                        key,
                        Component.translatable(OreRegistry.item(hold.ore()).getDescriptionId())
                                .getString()
                                .toUpperCase(Locale.ROOT),
                        hold.count())
                .getString();
    }

    /** The withdraw list: a row for each ore the parked pods hold, with the three amounts, and BACK. */
    private void layoutWithdrawal() {
        int left = contentLeft(MARGIN);
        int backY = contentBottom(MARGIN) - BUTTON_HEIGHT;
        addRenderableWidget(new CrtButton(
                left,
                backY,
                CLOSE_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.back"),
                button -> stopWithdrawing()));
        listedHolds.clear();
        holdRows.clear();
        holds.beginLayout();
        List<ProcessorView.Hold> all = cargo();
        int shown = Math.min(holdsPerPage(), all.size() - holds.first());
        // A list that scrolls keeps the room for its bar at the right of the rows (#1616).
        int barWidth = CrtTuning.current().scrollBarWidth();
        int barRoom = holds.scrolls() ? barWidth + GAP : 0;
        holds.placeBar(contentRight(MARGIN) - barWidth, holdsTop(), holdsTop() + shown * (BUTTON_HEIGHT + GAP) - GAP);
        // Chosen over every row, not the ones shown, so the wording holds still while the list scrolls.
        Amounts amounts = amounts(all, contentRight(MARGIN) - barRoom);
        rowKey = amounts.row();
        int width = amounts.width();
        for (int row = 0; row < shown; row++) {
            ProcessorView.Hold hold = all.get(holds.first() + row);
            int y = holdsTop() + row * (BUTTON_HEIGHT + GAP);
            listedHolds.add(hold);
            holdRows.add(y);
            int x = contentRight(MARGIN) - barRoom - 3 * width - 2 * GAP;
            addRenderableWidget(holds.shown(new CrtButton(
                    x,
                    y,
                    width,
                    BUTTON_HEIGHT,
                    Component.translatable(amounts.one()),
                    button -> withdraw(button, hold.ore(), 1))));
            addRenderableWidget(new CrtButton(
                    x + width + GAP,
                    y,
                    width,
                    BUTTON_HEIGHT,
                    Component.translatable(amounts.ten()),
                    button -> withdraw(button, hold.ore(), 10)));
            addRenderableWidget(new CrtButton(
                    x + 2 * (width + GAP),
                    y,
                    width,
                    BUTTON_HEIGHT,
                    Component.translatable(amounts.all()),
                    button -> withdraw(button, hold.ore(), hold.count())));
        }
    }

    private void withdraw(Button button, OreType ore, int count) {
        CompoundTag args = new CompoundTag();
        args.putString(OreProcessor.ORE_KEY, ore.itemId().getPath());
        args.putInt(OreProcessor.COUNT_KEY, count);
        press(button, OreProcessor.WITHDRAW_ORE, args);
    }

    /**
     * The text of the withdraw list: what it does, then the ore and its count in the cargo of each row shown, or the
     * line that says there is none.
     */
    public List<String> withdrawLines() {
        List<String> lines = new ArrayList<>();
        lines.add(Component.translatable("screen.deepcharter.processor.withdraw_heading")
                .getString());
        if (cargo().isEmpty()) {
            lines.add(Component.translatable("screen.deepcharter.processor.withdraw_none")
                    .getString());
        }
        for (ProcessorView.Hold hold : listedHolds) {
            lines.add(rowLabel(hold, rowKey));
        }
        return lines;
    }

    @Override
    public Component getNarrationMessage() {
        if (withdrawing()) {
            return holds.narrate(super.getNarrationMessage());
        }
        String more = showingPrices() ? "" : String.join(" ", moreOrdersLines());
        return more.isEmpty()
                ? super.getNarrationMessage()
                : Component.literal(super.getNarrationMessage().getString() + ". " + more);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return (withdrawing() && holds.mouseScrolled(scrollY)) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected Optional<ScrollList> scrolledList() {
        return withdrawing() ? Optional.of(holds) : Optional.empty();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return (withdrawing() && holds.keyPressed(event, this)) || super.keyPressed(event);
    }

    /**
     * The order rows sit above the withdraw button, in the room between it and the account line, so their number is bounded by the
     * screen: as many rows as fit. The orders beyond a page are reached with the pager, beside the heading, under the prices. When not
     * one row fits, the heading is a button to the order sheet instead.
     */
    private void layoutOrders(int withdrawY) {
        int room = withdrawY - ORDER_GAP - (accountTop() + font.lineHeight + ORDER_GAP);
        int perPage = rowsIn(room);
        if (perPage == 0) {
            pages = 1;
            if (!listedOrders().isEmpty()) {
                headingIsButton = true;
                addRenderableWidget(new CrtButton(
                        rightColumn(),
                        headingTop() + (font.lineHeight - BUTTON_HEIGHT) / 2,
                        contentRight(MARGIN) - rightColumn(),
                        BUTTON_HEIGHT,
                        Component.translatable("screen.deepcharter.processor.orders"),
                        button -> showOrders(true)));
            }
            return;
        }
        layoutOrderPage(withdrawY - ORDER_GAP - perPage * orderRowPitch() + ORDER_ROW_GAP, perPage);
    }

    /** The order sheet: the heading, the rows of a page under it, and BACK with the pager beside it. */
    private void layoutOrderSheet() {
        int left = contentLeft(MARGIN);
        int backY = contentBottom(MARGIN) - BUTTON_HEIGHT;
        addRenderableWidget(new CrtButton(
                left,
                backY,
                CLOSE_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.back"),
                button -> showOrders(false)));
        int perPage = Math.max(1, rowsIn(backY - GAP - sheetRowsTop()));
        layoutOrderPage(sheetRowsTop(), perPage);
    }

    /**
     * The y of the first line under the header: the intro (after the notice), the order sheet's heading, the withdraw
     * list's text.
     */
    private int underHeader() {
        return contentTop(MARGIN) + font.lineHeight + 14;
    }

    private int sheetRowsTop() {
        return underHeader() + font.lineHeight + GAP;
    }

    /** How many order rows fit in {@code room} pixels, none when it is too short for one. */
    private int rowsIn(int room) {
        return Math.max(0, (room + ORDER_ROW_GAP) / orderRowPitch());
    }

    /** From one order row to the next: a row is taller while the charter owes, for the line that splits its pay. */
    private int orderRowPitch() {
        return (debt() > 0 ? OrderRowButton.TALL_HEIGHT : OrderRowButton.HEIGHT) + ORDER_ROW_GAP;
    }

    /**
     * The order rows of the page on screen, {@code perPage} to a page from {@code rowsTop} down, and the pager when
     * there is more than one page.
     */
    private void layoutOrderPage(int rowsTop, int perPage) {
        List<WorkOrdersView.Entry> listed = listedOrders();
        pages = Math.max(1, (listed.size() + perPage - 1) / perPage);
        page = Math.clamp(page, 0, pages - 1);
        int first = page * perPage;
        int rowY = rowsTop;
        for (WorkOrdersView.Entry entry : listed.subList(first, Math.min(listed.size(), first + perPage))) {
            Component deliver = Component.translatable(
                    "screen.deepcharter.processor.deliver",
                    entry.order().oreName().getString().toUpperCase(Locale.ROOT));
            Optional<String> split = orderSplit(entry);
            OrderRowButton row = new OrderRowButton(
                    contentLeft(MARGIN),
                    rowY,
                    showingOrders() ? BUTTON_WIDTH : leftWidth,
                    deliver,
                    Stream.concat(Stream.of(titleLine(entry), progressLine(entry)), split.stream())
                            .toList(),
                    !entry.done(),
                    button -> deliver(button, entry.order()));
            if (entry.order().repeatable()) {
                row.setTooltip(Tooltip.create(Component.translatable("screen.deepcharter.processor.order_repeat_tip")));
            }
            orderRows.add(row);
            addRenderableWidget(row);
            rowY += orderRowPitch();
        }
        if (pages > 1) {
            // On the order sheet beside BACK; on the main sheet on the heading's row, after its text, so that the pager
            // does not sit in the fuse button's row.
            int pagerY = showingOrders()
                    ? contentBottom(MARGIN) - BUTTON_HEIGHT
                    : headingTop() + (font.lineHeight - BUTTON_HEIGHT) / 2;
            int pagerX = showingOrders()
                    ? contentLeft(MARGIN) + CLOSE_WIDTH + GAP
                    : Math.min(
                            rightColumn() + CrtText.width(font, orderHeading()) + GAP * 2,
                            contentRight(MARGIN) - 2 * PAGER_WIDTH - GAP);
            CrtButton previous = addRenderableWidget(new CrtButton(
                    pagerX, pagerY, PAGER_WIDTH, BUTTON_HEIGHT, Component.literal("<"), button -> pageOrders(-1)));
            previous.active = page > 0;
            CrtButton next = addRenderableWidget(new CrtButton(
                    pagerX + PAGER_WIDTH + GAP,
                    pagerY,
                    PAGER_WIDTH,
                    BUTTON_HEIGHT,
                    Component.literal(">"),
                    button -> pageOrders(1)));
            next.active = page < pages - 1;
        }
    }

    private void pageOrders(int by) {
        page += by;
        stepPage();
    }

    /**
     * The y of the account line, which is below the intro in full. Fixed, so that the rows do not move while the intro
     * types.
     */
    private int accountTop() {
        int introLines =
                CrtText.wrap(font, typewriter.text(), contentWidth(MARGIN)).size();
        return underHeader()
                + noticeHeight()
                + introLines * (font.lineHeight + CrtTuning.current().lineSpacing())
                + GAP * 2;
    }

    /** The other sheets have a heading in the greeting's place. */
    @Override
    protected Optional<Component> keptOfGreeting() {
        return onMainSheet() ? super.keptOfGreeting() : Optional.empty();
    }

    private boolean onMainSheet() {
        return !withdrawing() && !showingOrders() && !showingPrices();
    }

    /** The view's risk line, which everything below it moves down by. The other sheets leave it out. */
    @Override
    protected int noticeHeight() {
        return onMainSheet() ? TerminalNoticeLine.height(font, view, contentWidth(MARGIN)) : 0;
    }

    private int rightColumn() {
        return contentLeft(MARGIN) + leftWidth + 2 * GAP;
    }

    private int pricesBottom() {
        return accountTop() + OreType.values().length * priceStep();
    }

    /**
     * The pitch of the price lines: the font's own line, which keeps a pixel between rows. Since #1685 the column holds
     * every ore of the ladder, which no longer fits at the looser pitch above the work order heading.
     */
    private int priceStep() {
        return font.lineHeight;
    }

    /** The y of the work order heading: under the prices, or under PRICES when the list is a sheet of its own. */
    private int headingTop() {
        return pricesInline ? pricesBottom() + GAP : accountTop() + BUTTON_HEIGHT + GAP;
    }

    private Optional<WorkOrdersView> orders() {
        return view.feature(ProcessorView.class).map(ProcessorView::orders);
    }

    /** Every order the charter is offered, done or not: a done order keeps its (inactive) row. */
    private List<WorkOrdersView.Entry> listedOrders() {
        // Open ones first, so that on a sheet of one row a new order is not behind a finished one.
        return orders().map(WorkOrdersView::orders).orElse(List.of()).stream()
                .sorted(Comparator.comparing(WorkOrdersView.Entry::done))
                .toList();
    }

    /** The first line of an order's row: its title, with the rounds filled of a repeatable one. */
    private static String titleLine(WorkOrdersView.Entry entry) {
        String title =
                Component.translatable(entry.order().titleKey()).getString().toUpperCase(Locale.ROOT);
        return entry.rounds() == 0
                ? title
                : Component.translatable("screen.deepcharter.processor.order_rounds", title, entry.rounds())
                        .getString();
    }

    /** The second line of an order's row: what is in, what it takes and what it pays. */
    private String progressLine(WorkOrdersView.Entry entry) {
        if (entry.done()) {
            return Component.translatable("screen.deepcharter.processor.order_done")
                    .getString();
        }
        return Component.translatable(
                        shortOrders ? "screen.deepcharter.processor.order_short" : "screen.deepcharter.processor.order",
                        entry.delivered(),
                        entry.order().quantity(),
                        entry.order().oreName().getString().toUpperCase(Locale.ROOT),
                        Money.format(entry.order().reward()))
                .getString();
    }

    /** The line saying the Personnel Office has more orders, wrapped to where it goes; empty when it is not said. */
    private List<String> moreOrdersLines() {
        if (orders().filter(WorkOrdersView::officeShut).isEmpty()) {
            return List.of();
        }
        return CrtText.wrap(
                font,
                Component.translatable("screen.deepcharter.processor.more_orders")
                        .getString(),
                showingOrders() ? contentWidth(MARGIN) : contentRight(MARGIN) - rightColumn());
    }

    /** What the line about the shut office takes under the main sheet's heading, with the gap over it. */
    private int moreOrdersHeight() {
        int lines = moreOrdersLines().size();
        return lines == 0 ? 0 : ORDER_GAP + lines * font.lineHeight;
    }

    /** Where {@link #moreOrdersLines} go: under the order sheet's rows, or under the heading in the right column. */
    private int moreOrdersTop() {
        return showingOrders()
                ? sheetRowsTop() + orderRows.size() * orderRowPitch() + GAP
                : headingRowBottom(headingTop()) + ORDER_GAP;
    }

    private void extractMoreOrders(GuiGraphicsExtractor graphics, CrtTuning tuning) {
        int x = showingOrders() ? contentLeft(MARGIN) : rightColumn();
        int y = moreOrdersTop();
        for (String line : moreOrdersLines()) {
            CrtDraw.glowText(graphics, font, line, x, y, tuning.phosphorColor());
            drawnMoreOrders.add(line);
            y += font.lineHeight;
        }
    }

    /** What the last frame drew about the shut office. */
    // test-seam: OreProcessorClientTest reads what reached the screen
    public List<String> drawnMoreOrders() {
        return List.copyOf(drawnMoreOrders);
    }

    /** The heading of the work order block, with the page when the orders take more than one. */
    public String orderHeading() {
        if (pages <= 1) {
            return Component.translatable("screen.deepcharter.processor.orders").getString();
        }
        String full = Component.translatable("screen.deepcharter.processor.orders_page", page + 1, pages)
                .getString();
        // The page numbers alone where the word and the pager do not both fit, as beside a long order at 320 wide.
        boolean fits =
                showingOrders() || rightColumn() + CrtText.width(font, full) + PAGER_ROOM <= contentRight(MARGIN);
        return fits
                ? full
                : Component.translatable("screen.deepcharter.processor.orders_page_short", page + 1, pages)
                        .getString();
    }

    private void deliver(Button button, WorkOrder order) {
        CompoundTag args = new CompoundTag();
        args.putString(WorkOrders.ORDER_KEY, order.id().toString());
        press(button, WorkOrders.DELIVER, args);
    }

    /**
     * The lines of the work order block: its heading, then a title line and a progress line for each row on this page,
     * or one line saying they are unavailable.
     */
    public List<String> orderLines() {
        Optional<WorkOrdersView> orders = orders();
        if (orders.isEmpty()) {
            return List.of();
        }
        if (!orders.get().readable()) {
            return List.of(Component.translatable("screen.deepcharter.processor.orders_unreadable")
                    .getString());
        }
        List<String> lines = new ArrayList<>();
        lines.add(orderHeading());
        for (OrderRowButton row : orderRows) {
            lines.addAll(row.lines());
        }
        return lines;
    }

    /** What the list does, then the ore of each row at the left of its buttons, or the line that says there is none. */
    private void extractWithdrawal(GuiGraphicsExtractor graphics, CrtTuning tuning) {
        List<String> lines = withdrawLines();
        int y = underHeader();
        // The heading stands in the greeting's place, so it gives way to a refusal as it does; so on the order sheet.
        for (String line : saying() ? List.<String>of() : CrtText.wrap(font, lines.getFirst(), contentWidth(MARGIN))) {
            CrtDraw.glowText(graphics, font, line, contentLeft(MARGIN), y, tuning.phosphorColor());
            y += font.lineHeight + tuning.lineSpacing();
        }
        if (cargo().isEmpty()) {
            CrtDraw.glowText(
                    graphics,
                    font,
                    lines.get(1),
                    contentLeft(MARGIN),
                    holdsTop(),
                    PanelLook.dimText(tuning.dimColor()));
        }
        for (int row = 0; row < listedHolds.size(); row++) {
            CrtDraw.glowText(
                    graphics,
                    font,
                    lines.get(1 + row),
                    contentLeft(MARGIN),
                    holdRows.get(row) + (BUTTON_HEIGHT - font.lineHeight) / 2,
                    tuning.phosphorColor());
        }
        holds.hint()
                .ifPresent(hint -> CrtDraw.glowText(
                        graphics,
                        font,
                        hint,
                        contentLeft(MARGIN) + CLOSE_WIDTH + GAP,
                        contentBottom(MARGIN) - BUTTON_HEIGHT + (BUTTON_HEIGHT - font.lineHeight) / 2,
                        tuning.phosphorColor()));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        CrtTuning tuning = CrtTuning.current();
        drawnMoreOrders.clear();
        CrtDraw.header(
                graphics,
                font,
                title.getString().toUpperCase(Locale.ROOT),
                contentLeft(MARGIN),
                contentTop(MARGIN),
                contentRight(MARGIN));
        if (withdrawing()) {
            extractWithdrawal(graphics, tuning);
            super.extractRenderState(graphics, mouseX, mouseY, partialTick);
            return;
        }
        if (showingPrices()) {
            extractPriceSheet(graphics, tuning);
            super.extractRenderState(graphics, mouseX, mouseY, partialTick);
            return;
        }
        if (showingOrders()) {
            List<String> lines = orderLines();
            if (!lines.isEmpty() && !saying()) {
                CrtDraw.glowText(
                        graphics, font, lines.getFirst(), contentLeft(MARGIN), underHeader(), tuning.phosphorColor());
            }
            extractMoreOrders(graphics, tuning);
            super.extractRenderState(graphics, mouseX, mouseY, partialTick);
            return;
        }
        TerminalNoticeLine.draw(graphics, font, view, contentLeft(MARGIN), contentTop(MARGIN), contentWidth(MARGIN));
        String bricks = bricksLine();
        CrtDraw.glowText(
                graphics,
                font,
                bricks,
                contentRight(MARGIN) - CrtText.width(font, bricks),
                contentTop(MARGIN),
                // Amber, as on the pod screen, while a rack holds more than it takes.
                bricks().flatMap(ProcessorView.Bricks::over).isPresent()
                        ? tuning.refusalColor()
                        : tuning.phosphorColor());
        drawTypewriter(graphics, typewriter, contentLeft(MARGIN), underHeader() + noticeHeight(), contentWidth(MARGIN));
        int top = accountTop();
        CrtDraw.glowText(graphics, font, accountLine(), contentLeft(MARGIN), top, tuning.phosphorColor());
        if (greeted) {
            int y = top;
            int x = rightColumn();
            for (String price : pricesInline ? priceLines() : List.<String>of()) {
                CrtDraw.glowText(graphics, font, price, x, y, PanelLook.dimText(tuning.dimColor()));
                y += priceStep();
            }
            // The rows are buttons; only the heading (or the reason there are none) is text.
            List<String> lines = orderLines();
            if (!lines.isEmpty() && !headingIsButton) {
                CrtDraw.glowText(graphics, font, lines.getFirst(), x, headingTop(), tuning.phosphorColor());
            }
            extractMoreOrders(graphics, tuning);
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }
}
