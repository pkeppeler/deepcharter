package io.github.pkeppeler.deepcharter.client.market;

import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalNoticeLine;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.market.OrePriceTooltip;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.market.ProcessorView;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.market.WorkOrders;
import io.github.pkeppeler.deepcharter.market.WorkOrdersView;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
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
 * <p>WITHDRAW ORE swaps the sheet for a list of the ores the parked pods hold, each with buttons that move 1, 10 or all of it into the pack (#536). BACK returns to the sheet.
 *
 * <p>When not one order row fits between the account line and WITHDRAW ORE (a risk line and a wrapped intro take the room, #993), the work order
 * heading becomes a button that swaps the sheet for the orders alone, paged, with BACK.
 */
public final class OreProcessorScreen extends CrtScreen implements TerminalViewScreen {
    private static final int MARGIN = 24;
    private static final int BUTTON_WIDTH = OrderRowButton.WIDTH;
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 6;
    private static final int CLOSE_WIDTH = 90;
    /** The width of each of the three amount buttons of an ore row, which sit at the right edge with the ore's name and count to their left. */
    private static final int AMOUNT_WIDTH = 56;
    /** The amount buttons' width with their short wording, for a row whose ore and count need the room. */
    private static final int AMOUNT_SHORT_WIDTH = 36;

    private static final int PAGER_WIDTH = 24;
    /** The space kept between the order rows and what is above and below them. */
    private static final int ORDER_GAP = 3;

    private static final int ORDER_ROW_GAP = 2;
    private static final int ORDER_ROW_PITCH = OrderRowButton.HEIGHT + ORDER_ROW_GAP;

    private TerminalView view;
    private final Typewriter typewriter;
    /** The order rows of the page on screen, remade by {@link #layout()}. */
    private final List<OrderRowButton> orderRows = new ArrayList<>();

    private int page;
    private int pages = 1;
    /** True while the sheet is the list of ores to withdraw. */
    private boolean withdrawing;
    /** True while the sheet is the work orders alone, opened from the heading when no row fits under the account line. */
    private boolean showingOrders;
    /** True when the last layout made the work order heading a button, so the heading is not drawn as text under it. */
    private boolean headingIsButton;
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

    public OreProcessorScreen(TerminalView view) {
        super(Component.translatable(TerminalTypes.ORE_PROCESSOR.block().getDescriptionId()));
        this.view = view;
        this.typewriter =
                typewriter(Component.translatable("screen.deepcharter.processor.intro"), new TypewriterSound());
    }

    @Override
    public boolean accepts(TerminalView other) {
        return view.pos().equals(other.pos()) && view.type().equals(other.type());
    }

    @Override
    public void update(TerminalView newer) {
        view = newer;
        rebuildWidgets();
    }

    public TerminalView view() {
        return view;
    }

    @Override
    public Typewriter typewriter() {
        return typewriter;
    }

    /**
     * Where the slag brick is, as the server last sent it: the parked pods' racks against their size, and the pack.
     * MAKE SLAG BRICK changes it, so the result stays on screen after the passing line (#1649). The long form names
     * the brick; on a screen too narrow for it beside the title, the short form.
     */
    public String bricksLine() {
        ProcessorView.Bricks bricks =
                view.feature(ProcessorView.class).map(ProcessorView::bricks).orElse(new ProcessorView.Bricks(0, 0, 0));
        String full = bricksLine(bricks, "");
        int room = contentWidth(MARGIN) - CrtText.width(font, title.getString().toUpperCase(Locale.ROOT)) - GAP;
        return CrtText.width(font, full) <= room ? full : bricksLine(bricks, "_short");
    }

    private static String bricksLine(ProcessorView.Bricks bricks, String form) {
        Component line = bricks.rackSize() > 0
                ? Component.translatable(
                        "screen.deepcharter.processor.bricks" + form,
                        bricks.racked(),
                        bricks.rackSize(),
                        bricks.carried())
                : Component.translatable("screen.deepcharter.processor.bricks_no_pod" + form, bricks.carried());
        return line.getString().toUpperCase(Locale.ROOT);
    }

    /** The text of the account line, empty when the player is on no charter. */
    public static String accountLine() {
        return ClientCharter.view()
                .map(charter -> Component.translatable("screen.deepcharter.processor.account", charter.balance())
                        .getString())
                .orElse("");
    }

    @Override
    protected void layout() {
        orderRows.clear();
        headingIsButton = false;
        if (withdrawing()) {
            layoutWithdrawal();
            return;
        }
        if (showingOrders()) {
            layoutOrderSheet();
            return;
        }
        int left = contentLeft(MARGIN);
        int closeY = contentBottom(MARGIN) - BUTTON_HEIGHT;
        addRenderableWidget(new CrtButton(
                left,
                closeY,
                CLOSE_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.close"),
                button -> onClose()));
        int inventoryY = closeY - GAP - BUTTON_HEIGHT;
        addRenderableWidget(new CrtButton(
                left,
                inventoryY,
                BUTTON_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.sell_inventory"),
                button -> sell(OreProcessor.SELL_INVENTORY)));
        int cargoY = inventoryY - GAP - BUTTON_HEIGHT;
        addRenderableWidget(new CrtButton(
                left,
                cargoY,
                BUTTON_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.sell_cargo"),
                button -> sell(OreProcessor.SELL_CARGO)));
        // Not beside the cargo button: the prices run down the right column to there and past it, and a button on that
        // row hides the last of them.
        addRenderableWidget(new CrtButton(
                rightColumn(),
                closeY,
                Math.min(BUTTON_WIDTH, contentRight(MARGIN) - rightColumn()),
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.fuse"),
                button -> sell(OreProcessor.FUSE_SPOIL)));
        // On the close button's row, between the two: the right column above it holds the prices, the heading and
        // the pager.
        int pressLeft = left + CLOSE_WIDTH + GAP;
        addRenderableWidget(new CrtButton(
                pressLeft,
                closeY,
                rightColumn() - GAP - pressLeft,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.press"),
                button -> sell(OreProcessor.PRESS_CRATES)));
        int withdrawY = cargoY - GAP - BUTTON_HEIGHT;
        addRenderableWidget(new CrtButton(
                left,
                withdrawY,
                BUTTON_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.processor.withdraw"),
                button -> startWithdrawing()));
        layoutOrders(withdrawY);
    }

    private void startWithdrawing() {
        withdrawing = true;
        rebuildWidgets();
    }

    private void stopWithdrawing() {
        withdrawing = false;
        rebuildWidgets();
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
                                OrePriceTooltip.dollars(
                                        OutpostRates.orePrice(level, view.pos().getY(), ore)))
                        .getString())
                .toList();
    }

    /**
     * Whether the price list and the order heading's row under it (with its pager) fit above the bottom row of
     * buttons (#1685). Every ore of the ladder is listed, so a ladder that grows past the room fails here, in
     * {@code OreProcessorClientTest}, before it reaches a player: see mechanics.md, The ore ladder, for the plan.
     */
    // test-seam: OreProcessorClientTest asserts the layout, whose geometry is private to this screen
    public boolean priceListFits() {
        // The pager sits centred on the heading's line, as layoutOrderPage places it.
        int pagerBottom = headingTop() + (font.lineHeight - BUTTON_HEIGHT) / 2 + BUTTON_HEIGHT;
        return pagerBottom <= contentBottom(MARGIN) - BUTTON_HEIGHT;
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
        rebuildWidgets();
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
                    button -> withdraw(hold.ore(), 1))));
            addRenderableWidget(new CrtButton(
                    x + width + GAP,
                    y,
                    width,
                    BUTTON_HEIGHT,
                    Component.translatable(amounts.ten()),
                    button -> withdraw(hold.ore(), 10)));
            addRenderableWidget(new CrtButton(
                    x + 2 * (width + GAP),
                    y,
                    width,
                    BUTTON_HEIGHT,
                    Component.translatable(amounts.all()),
                    button -> withdraw(hold.ore(), hold.count())));
        }
    }

    private void withdraw(OreType ore, int count) {
        CompoundTag args = new CompoundTag();
        args.putString(OreProcessor.ORE_KEY, ore.itemId().getPath());
        args.putInt(OreProcessor.COUNT_KEY, count);
        ClientPlayNetworking.send(new TerminalActionPayload(view.pos(), OreProcessor.WITHDRAW_ORE, args));
    }

    /** The text of the withdraw list: what it does, then the ore and its count in the cargo of each row shown, or the line that says there is none. */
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
        return withdrawing() ? holds.narrate(super.getNarrationMessage()) : super.getNarrationMessage();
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
                        Math.min(BUTTON_WIDTH, contentRight(MARGIN) - rightColumn()),
                        BUTTON_HEIGHT,
                        Component.translatable("screen.deepcharter.processor.orders"),
                        button -> showOrders(true)));
            }
            return;
        }
        layoutOrderPage(withdrawY - ORDER_GAP - perPage * ORDER_ROW_PITCH + ORDER_ROW_GAP, perPage);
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

    /** The y of the first line under the header: the intro (after the notice), the order sheet's heading, the withdraw list's text. */
    private int underHeader() {
        return contentTop(MARGIN) + font.lineHeight + 14;
    }

    private int sheetRowsTop() {
        return underHeader() + font.lineHeight + GAP;
    }

    /** How many order rows fit in {@code room} pixels, none when it is too short for one. */
    private static int rowsIn(int room) {
        return Math.max(0, (room + ORDER_ROW_GAP) / ORDER_ROW_PITCH);
    }

    /** The order rows of the page on screen, {@code perPage} to a page from {@code rowsTop} down, and the pager when there is more than one page. */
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
            OrderRowButton row = new OrderRowButton(
                    contentLeft(MARGIN),
                    rowY,
                    deliver,
                    Component.translatable(entry.order().titleKey()).getString().toUpperCase(Locale.ROOT),
                    progressLine(entry),
                    !entry.done(),
                    button -> deliver(entry.order()));
            orderRows.add(row);
            addRenderableWidget(row);
            rowY += ORDER_ROW_PITCH;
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
                    pagerX, pagerY, PAGER_WIDTH, BUTTON_HEIGHT, Component.literal("<"), button -> turnPage(-1)));
            previous.active = page > 0;
            CrtButton next = addRenderableWidget(new CrtButton(
                    pagerX + PAGER_WIDTH + GAP,
                    pagerY,
                    PAGER_WIDTH,
                    BUTTON_HEIGHT,
                    Component.literal(">"),
                    button -> turnPage(1)));
            next.active = page < pages - 1;
        }
    }

    private void turnPage(int by) {
        page += by;
        rebuildWidgets();
    }

    /** The y of the account line, which is below the intro in full. Fixed, so that the rows do not move while the intro types. */
    private int accountTop() {
        int introLines =
                CrtText.wrap(font, typewriter.text(), contentWidth(MARGIN)).size();
        return underHeader()
                + noticeHeight()
                + introLines * (font.lineHeight + CrtTuning.current().lineSpacing())
                + GAP * 2;
    }

    /** The room the view's risk line takes under the header, which everything below it moves down by. */
    private int noticeHeight() {
        return TerminalNoticeLine.height(font, view, contentWidth(MARGIN));
    }

    private int rightColumn() {
        return contentLeft(MARGIN) + BUTTON_WIDTH + 2 * GAP;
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

    /** The y of the work order heading, under the prices. */
    private int headingTop() {
        // The right column has no room to spare (#1685: it lists every ore): the heading sits one gap under the prices.
        return pricesBottom() + GAP;
    }

    private Optional<WorkOrdersView> orders() {
        return view.feature(ProcessorView.class).map(ProcessorView::orders);
    }

    /** Every order the charter is offered, done or not: a done order keeps its (inactive) row. */
    private List<WorkOrdersView.Entry> listedOrders() {
        return orders().map(WorkOrdersView::orders).orElse(List.of());
    }

    /** The second line of an order's row. */
    private static String progressLine(WorkOrdersView.Entry entry) {
        if (entry.done()) {
            return Component.translatable("screen.deepcharter.processor.order_done")
                    .getString();
        }
        String ore = entry.order().oreName().getString().toUpperCase(Locale.ROOT);
        return entry.rounds() == 0
                ? Component.translatable(
                                "screen.deepcharter.processor.order",
                                entry.delivered(),
                                entry.order().quantity(),
                                ore)
                        .getString()
                : Component.translatable(
                                "screen.deepcharter.processor.order_repeat",
                                entry.delivered(),
                                entry.order().quantity(),
                                ore,
                                entry.rounds())
                        .getString();
    }

    /** The heading of the work order block, with the page when the orders take more than one. */
    public String orderHeading() {
        return pages > 1
                ? Component.translatable("screen.deepcharter.processor.orders_page", page + 1, pages)
                        .getString()
                : Component.translatable("screen.deepcharter.processor.orders").getString();
    }

    private void sell(Identifier action) {
        ClientPlayNetworking.send(new TerminalActionPayload(view.pos(), action, new CompoundTag()));
    }

    private void deliver(WorkOrder order) {
        CompoundTag args = new CompoundTag();
        args.putString(WorkOrders.ORDER_KEY, order.id().toString());
        ClientPlayNetworking.send(new TerminalActionPayload(view.pos(), WorkOrders.DELIVER, args));
    }

    /** The lines of the work order block: its heading, then a title line and a progress line for each row on this page, or one line saying they are unavailable. */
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
            lines.add(row.title());
            lines.add(row.progress());
        }
        return lines;
    }

    /** What the list does, then the ore of each row at the left of its buttons, or the line that says there is none. */
    private void extractWithdrawal(GuiGraphicsExtractor graphics, CrtTuning tuning) {
        List<String> lines = withdrawLines();
        int y = underHeader();
        for (String line : CrtText.wrap(font, lines.getFirst(), contentWidth(MARGIN))) {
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
        if (showingOrders()) {
            List<String> lines = orderLines();
            if (!lines.isEmpty()) {
                CrtDraw.glowText(
                        graphics, font, lines.getFirst(), contentLeft(MARGIN), underHeader(), tuning.phosphorColor());
            }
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
                tuning.phosphorColor());
        drawTypewriter(graphics, typewriter, contentLeft(MARGIN), underHeader() + noticeHeight(), contentWidth(MARGIN));
        int top = accountTop();
        CrtDraw.glowText(graphics, font, accountLine(), contentLeft(MARGIN), top, tuning.phosphorColor());
        if (typewriter.done()) {
            int y = top;
            int x = rightColumn();
            for (String price : priceLines()) {
                CrtDraw.glowText(graphics, font, price, x, y, PanelLook.dimText(tuning.dimColor()));
                y += priceStep();
            }
            // The rows are buttons; only the heading (or the reason there are none) is text.
            List<String> lines = orderLines();
            if (!lines.isEmpty() && !headingIsButton) {
                CrtDraw.glowText(graphics, font, lines.getFirst(), x, headingTop(), tuning.phosphorColor());
            }
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }
}
