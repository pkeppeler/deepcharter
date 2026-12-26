package io.github.pkeppeler.deepcharter.client.repair;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.charter.AccountText;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.PodSwitch;
import io.github.pkeppeler.deepcharter.client.terminal.ShownPod;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.ui.AboutTip;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.HoveredItemScreen;
import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.fuel.FuelPrices;
import io.github.pkeppeler.deepcharter.hangar.CatalystShop;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.FlueScrape;
import io.github.pkeppeler.deepcharter.repair.RepairPrices;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.repair.RepairView;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitShop;
import io.github.pkeppeler.deepcharter.suit.SuitTrack;
import io.github.pkeppeler.deepcharter.suit.SuitTracks;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * The online repair station, in two tabs under the header (#1617): REPAIRS, the work on the pod parked beside it (hull,
 * engine soot, the flue), and SUPPLIES, what it sells to the player's pack (the consumables, the restore catalysts),
 * which needs no pod. The Company Store (#2205) is the same screen with no tabs: one list of what it sells, the suit
 * tiers and the consumables. The tab last shown is remembered for the player. Each tab's list scrolls on its own:
 * only the rows that fit are buttons, the bar beside them shows there are more (#1616), and the mouse wheel, Page Up
 * and Page Down or the bar move the list. The screen never decides anything: it sends the press and the
 * server checks it, charges the account and answers with a new {@link TerminalView}.
 */
public final class RepairStationScreen extends TerminalViewScreen implements HoveredItemScreen {
    private static final int MARGIN = 24;
    private static final int COLUMN_WIDTH = 190;
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 6;
    /** On the machine panel the content is 16 pixels shorter than the plain CRT's, so the rows are 16 high (a face of 12 for capitals 6 high) and 4 apart: four still fit. */
    private static final int PANEL_BUTTON_HEIGHT = 16;

    private static final int PANEL_ROW_GAP = 4;
    private static final int CLOSE_WIDTH = 90;
    private static final int TAB_WIDTH = 70;
    private static final int[] REPAIR_STEPS = {10, 25, 50};

    /**
     * One button of the list: what it says, the action it sends, whether it can be pressed (a track at its top tier
     * cannot), what the ware does, which the tip over the list shows while the player points at it (#1645), and the
     * item it sells, whose sheet the spec sheet key opens (#1651), or null when it sells none.
     */
    private record Row(
            Component label,
            Identifier action,
            CompoundTag args,
            boolean active,
            Optional<Component> about,
            @Nullable Item item) {
        /** A row that can be pressed and says what its ware does. */
        Row(Component label, Identifier action, CompoundTag args, Component about) {
            this(label, action, args, true, Optional.of(about), null);
        }

        /** A row that sells {@code item}: pressable, saying what it does, and the spec sheet key opens its sheet. */
        static Row sells(Component label, Identifier action, CompoundTag args, Component about, Item item) {
            return new Row(label, action, args, true, Optional.of(about), item);
        }

        /** A row that cannot be pressed now, but still says what its ware does. */
        static Row inactive(Component label, Identifier action, CompoundTag args, Component about) {
            return new Row(label, action, args, false, Optional.of(about), null);
        }

        /** A row that sells nothing and says nothing: it only reports that the suit's log cannot be read. */
        static Row silent(Component label, Identifier action, CompoundTag args) {
            return new Row(label, action, args, false, Optional.empty(), null);
        }
    }

    /** One line of text beside the list, where it is drawn, in the theme's phosphor colour. */
    public record TextLine(String text, int x, int y) {}

    /** The screen's two tabs, each with its label and what it holds, which its tip says. */
    public enum Tab {
        REPAIRS,
        SUPPLIES;

        Component label() {
            return Component.translatable("screen.deepcharter.repair.tab." + name().toLowerCase(Locale.ROOT));
        }

        Component about() {
            return Component.translatable("screen.deepcharter.repair.about.tab." + name().toLowerCase(Locale.ROOT));
        }
    }

    /**
     * The tab each player last looked at while connected to this server or world, so the station opens where they left
     * it. {@link #forgetTabs} clears it when the client leaves.
     */
    private static final Map<UUID, Tab> LAST_TAB = new HashMap<>();

    /** The terminal whose screen this is: the repair station, or the Company Store. */
    private final TerminalType type;
    /** The labels of the rows as the list was last built, so {@link #tick} rebuilds it only when one changes. */
    private List<Component> builtLabels = List.of();
    /** The shown buttons of the rows that sell an item, and the item, as the list was last built. */
    private final Map<CrtButton, Item> rowItems = new HashMap<>();

    private Tab tab;
    /** Each tab's own scroll, by the tab's ordinal, so switching back finds the list where it was. */
    private final List<ScrollList> scrolls = new ArrayList<>();

    private final Typewriter typewriter;

    public RepairStationScreen(TerminalView view) {
        super(Component.translatable(typeOf(view).block().getDescriptionId()), view, MARGIN);
        this.type = typeOf(view);
        this.typewriter = typewriter(
                () -> AccountText.greeting(Component.translatable(
                        store() ? "screen.deepcharter.store.intro" : "screen.deepcharter.repair.intro")),
                new TypewriterSound());
        this.tab = store()
                ? Tab.SUPPLIES
                : playerId().map(id -> LAST_TAB.getOrDefault(id, Tab.REPAIRS)).orElse(Tab.REPAIRS);
        for (int i = 0; i < Tab.values().length; i++) {
            // A tab's scroll is asked only while that tab is shown, so it counts the rows the last layout built.
            scrolls.add(new ScrollList(
                    "screen.deepcharter.repair.scroll",
                    () -> builtLabels.size(),
                    this::visibleRows,
                    this::rebuildWidgets));
        }
    }

    private static TerminalType typeOf(TerminalView view) {
        return TerminalTypes.get(view.type())
                .orElseThrow(() -> new IllegalStateException("unknown terminal type " + view.type()));
    }

    private boolean store() {
        return type.equals(TerminalTypes.COMPANY_STORE);
    }

    /** Forgets every player's last tab: the client left the server or world. */
    public static void forgetTabs() {
        LAST_TAB.clear();
    }

    private static Optional<UUID> playerId() {
        return Optional.ofNullable(Minecraft.getInstance().player).map(LocalPlayer::getUUID);
    }

    /** Shows {@code shown}, and remembers it for the player. The Store has one list and no tabs. */
    public void showTab(Tab shown) {
        if (store()) {
            return;
        }
        tab = shown;
        playerId().ifPresent(id -> LAST_TAB.put(id, shown));
        turnPage();
    }

    private ScrollList scroll() {
        return scrolls.get(tab.ordinal());
    }

    @Override
    public Typewriter typewriter() {
        return typewriter;
    }

    /**
     * The soot rows change with no answer from the server (the soot, the balance and the scrape's countdown are
     * synced), so the list is rebuilt when a label it shows has changed.
     */
    @Override
    public void tick() {
        super.tick();
        List<Component> labels = rows(tab).stream().map(Row::label).toList();
        if (!labels.equals(builtLabels)) {
            rebuildWidgets();
        }
    }

    private List<Row> rows(Tab of) {
        return switch (of) {
            case REPAIRS -> repairRows();
            case SUPPLIES -> supplyRows();
        };
    }

    /**
     * The work on the parked pod: the hull repairs, then the soot rows. With no pod parked the hull rows say so on the
     * button and cannot be pressed, since the server would refuse them.
     */
    private List<Row> repairRows() {
        boolean parked = nearbyPod().isPresent();
        List<Row> rows = new ArrayList<>();
        for (int hp : REPAIR_STEPS) {
            long cost = hp * RepairPrices.hullPoint();
            CompoundTag args = new CompoundTag();
            args.putInt(RepairStation.HP_KEY, hp);
            rows.add(podWork(
                    parked
                            ? Component.translatable("screen.deepcharter.repair.repair", hp, Money.format(cost))
                            : Component.translatable("screen.deepcharter.repair.repair_no_pod", hp),
                    RepairStation.REPAIR,
                    args,
                    parked));
        }
        rows.add(podWork(
                Component.translatable(
                        parked ? "screen.deepcharter.repair.total" : "screen.deepcharter.repair.total_no_pod"),
                RepairStation.REPAIR_TOTAL,
                new CompoundTag(),
                parked));
        rows.addAll(sootRows());
        return rows;
    }

    /** A row of work on the parked pod: pressable only while a pod is parked, since the server refuses it otherwise. */
    private Row podWork(Component label, Identifier action, CompoundTag args, boolean parked) {
        return parked ? new Row(label, action, args, about(action)) : Row.inactive(label, action, args, about(action));
    }

    /**
     * What this terminal sells to the pack, which needs no pod: at the Store the suit tiers and its consumables, at
     * the station its own consumables, the catalysts and a row that says where the rest is sold.
     */
    private List<Row> supplyRows() {
        List<Row> rows = new ArrayList<>(store() ? suitRows() : List.of(storeRow()));
        for (Consumable consumable : Consumable.values()) {
            if (!consumable.counter().equals(type)) {
                continue;
            }
            CompoundTag args = new CompoundTag();
            args.putString(RepairStation.ITEM_KEY, consumable.itemId().toString());
            Item item = RepairRegistry.item(consumable);
            String name = new ItemStack(item).getHoverName().getString().toUpperCase(Locale.ROOT);
            Component label = consumable.perPurchase() > 1
                    ? Component.translatable(
                            "screen.deepcharter.repair.buy_pack",
                            name,
                            consumable.perPurchase(),
                            Money.format(consumable.price()))
                    : Component.translatable("screen.deepcharter.repair.buy", name, Money.format(consumable.price()));
            rows.add(Row.sells(label, RepairStation.BUY, args, about(consumable), item));
        }
        if (store()) {
            return rows;
        }
        // The catalysts a restore takes (#1679): the free one is in a wreck bay's locker, the rest are bought here.
        for (HangarTuning.Catalyst catalyst : HangarTuning.DEFAULT.catalysts()) {
            CompoundTag args = new CompoundTag();
            args.putString(CatalystShop.ORE_KEY, catalyst.ore().itemId().toString());
            ItemStack stack = OreRegistry.stack(catalyst.ore());
            rows.add(Row.sells(
                    Component.translatable(
                            "screen.deepcharter.repair.buy",
                            stack.getHoverName().getString().toUpperCase(Locale.ROOT),
                            Money.format(HangarPrices.catalystFor(catalyst.ore()))),
                    CatalystShop.BUY_CATALYST,
                    args,
                    TerminalWares.about(TerminalTypes.REPAIR_STATION, CatalystShop.ware(catalyst)),
                    stack.getItem()));
        }
        return rows;
    }

    /**
     * Where the explosives, the patches and the suit kit went (#2205): the first row, since for a player of an older
     * world it is the only notice.
     */
    private Row storeRow() {
        boolean shut = view.feature(RepairView.class).map(RepairView::storeShut).orElse(false);
        return Row.inactive(
                Component.translatable("screen.deepcharter.repair.store_hint"),
                RepairStation.BUY,
                new CompoundTag(),
                Component.translatable(
                        shut
                                ? "screen.deepcharter.repair.about.store_hint_shut"
                                : "screen.deepcharter.repair.about.store_hint"));
    }

    /**
     * The rows of the engine's soot (#1280), from the synced attachments and the charter's balance. The service row
     * shows once the nearest pod has a litre or more: what the account's money clears and costs, or, short of a litre's
     * price, the price and nothing to press. The scrape row shows only while the pod is in limp mode at the colony,
     * counting down while a scrape runs.
     */
    private List<Row> sootRows() {
        List<Row> rows = new ArrayList<>();
        Optional<PodEntity> shown = nearbyPod();
        long soot = shown.map(pod -> Math.round(EngineSoot.soot(pod))).orElse(0);
        if (soot < 1) {
            return rows;
        }
        PodEntity pod = shown.get();
        long account = ClientCharter.view().map(charter -> charter.balance()).orElse(0L);
        rows.add(EngineSoot.quote(pod, account)
                .map(quote -> new Row(
                        quote.all()
                                ? Component.translatable(
                                        "screen.deepcharter.repair.service",
                                        soot,
                                        Money.format(quote.cost().dollars()))
                                : Component.translatable(
                                        "screen.deepcharter.repair.service_part",
                                        quote.litres(),
                                        soot,
                                        Money.format(quote.cost().dollars())),
                        RepairStation.SERVICE_ENGINE,
                        new CompoundTag(),
                        about(RepairStation.SERVICE_ENGINE)))
                .orElseGet(() -> Row.inactive(
                        Component.translatable(
                                "screen.deepcharter.repair.service_unpaid", Money.format(FuelPrices.sootLitre())),
                        RepairStation.SERVICE_ENGINE,
                        new CompoundTag(),
                        about(RepairStation.SERVICE_ENGINE))));
        if (EngineSoot.limpAtColony(pod)) {
            rows.add(FlueScrape.secondsLeft(pod)
                    .map(seconds -> Row.inactive(
                            Component.translatable("screen.deepcharter.repair.scraping", seconds),
                            RepairStation.SCRAPE_FLUE,
                            new CompoundTag(),
                            about(RepairStation.SCRAPE_FLUE)))
                    .orElseGet(() -> new Row(
                            Component.translatable("screen.deepcharter.repair.scrape"),
                            RepairStation.SCRAPE_FLUE,
                            new CompoundTag(),
                            about(RepairStation.SCRAPE_FLUE))));
        }
        return rows;
    }

    /**
     * One row for each suit track (#1064): the next tier and its price, from the tracks the server sent, or the track's name and "(TOP)"
     * with nothing to press once it is fully fitted. A suit log that cannot be read shows one inactive row that says so.
     */
    private List<Row> suitRows() {
        LocalPlayer player = Minecraft.getInstance().player;
        List<Row> rows = new ArrayList<>();
        if (player == null) {
            return rows;
        }
        Optional<SuitTracks> held = Versioned.readable(player, SuitRegistry.TRACKS);
        if (held.isEmpty()) {
            rows.add(Row.silent(
                    Component.translatable("hud.deepcharter.suit.unreadable"), SuitShop.SUIT_BUY, new CompoundTag()));
            return rows;
        }
        for (SuitTrack track : SuitTrack.values()) {
            Component name = Component.translatable("hud.deepcharter.suit.track." + track.id());
            int current = held.get().tier(track);
            if (current >= track.maxTier()) {
                rows.add(Row.inactive(
                        Component.translatable("screen.deepcharter.repair.suit_top", name),
                        SuitShop.SUIT_BUY,
                        new CompoundTag(),
                        about(track)));
                continue;
            }
            CompoundTag args = new CompoundTag();
            args.putString(SuitShop.TRACK_KEY, track.id());
            args.putInt(SuitShop.TIER_KEY, current + 1);
            rows.add(new Row(
                    Component.translatable(
                            "screen.deepcharter.repair.suit",
                            name,
                            current + 1,
                            Money.format(track.price(current + 1))),
                    SuitShop.SUIT_BUY,
                    args,
                    about(track)));
        }
        return rows;
    }

    /** What a ware does: the line {@code TerminalWares} holds for it, the spec sheet's own for an item. */
    private Component about(Identifier action) {
        return TerminalWares.about(type, RepairStation.ware(action));
    }

    private Component about(Consumable consumable) {
        return TerminalWares.about(type, RepairStation.ware(consumable));
    }

    private Component about(SuitTrack track) {
        return TerminalWares.about(type, SuitShop.ware(track));
    }

    private static int buttonHeight() {
        return PanelLook.drawn() ? PANEL_BUTTON_HEIGHT : BUTTON_HEIGHT;
    }

    private static int rowGap() {
        return PanelLook.drawn() ? PANEL_ROW_GAP : GAP;
    }

    /** The y where the intro starts, below the header. */
    private int introTop() {
        return contentTop(MARGIN) + font.lineHeight + 14;
    }

    private int lineStep() {
        return font.lineHeight + CrtTuning.current().lineSpacing();
    }

    /** The intro as wrapped once it has typed out in full, one entry per line, where each is drawn. */
    public List<TextLine> introLines() {
        List<String> wrapped = CrtText.wrap(font, typewriter.text(), contentWidth(MARGIN));
        List<TextLine> lines = new ArrayList<>();
        for (int i = 0; i < wrapped.size(); i++) {
            lines.add(new TextLine(wrapped.get(i), contentLeft(MARGIN), introTop() + i * lineStep()));
        }
        return lines;
    }

    /** The y below the intro once it has typed out in full, so the list does not move while it types. */
    private int introBottom() {
        return introTop() + Math.max(introLines().size(), 1) * lineStep();
    }

    /** The y below the tab buttons, or below the account line where there are none. */
    private int headerBottom() {
        return store() ? tabY() - GAP : tabY() + buttonHeight();
    }

    /** The y where the first row starts. */
    public int listTop() {
        return headerBottom() + GAP;
    }

    /** CLOSE sits near the bottom edge, so that the list gets the space above it. */
    private int closeY() {
        return contentBottom(GAP) - buttonHeight();
    }

    /** How many rows fit between the header and CLOSE, at least one. */
    public int visibleRows() {
        int space = closeY() - rowGap() - listTop();
        return Math.max(1, (space + rowGap()) / (buttonHeight() + rowGap()));
    }

    /** The y of the tab buttons, under the account line. The Store has none. */
    private int tabY() {
        return introBottom() + GAP + font.lineHeight + GAP;
    }

    @Override
    protected void layout() {
        PodSwitch.add(
                font,
                view,
                title.getString().toUpperCase(Locale.ROOT),
                contentLeft(MARGIN),
                contentRight(MARGIN),
                contentTop(MARGIN),
                this::addRenderableWidget,
                this::addRenderableOnly);
        List<Row> rows = rows(tab);
        builtLabels = rows.stream().map(Row::label).toList();
        rowItems.clear();
        int visible = visibleRows();
        ScrollList scroll = scroll();
        scroll.beginLayout();
        int firstRow = scroll.first();
        for (Tab each : store() ? new Tab[0] : Tab.values()) {
            addRenderableWidget(new CrtButton(
                                    contentLeft(MARGIN) + each.ordinal() * (TAB_WIDTH + GAP),
                                    tabY(),
                                    TAB_WIDTH,
                                    buttonHeight(),
                                    each.label(),
                                    pressed -> showTab(each))
                            .selected(each == tab))
                    .about(each.about());
        }
        int shownRows = Math.min(rows.size() - firstRow, visible);
        scroll.placeBar(
                contentLeft(MARGIN) + COLUMN_WIDTH + GAP,
                listTop(),
                listTop() + shownRows * (buttonHeight() + rowGap()) - rowGap());
        for (int i = firstRow; i < firstRow + shownRows; i++) {
            Row row = rows.get(i);
            CrtButton button = new CrtButton(
                    contentLeft(MARGIN),
                    listTop() + (i - firstRow) * (buttonHeight() + rowGap()),
                    COLUMN_WIDTH,
                    buttonHeight(),
                    row.label(),
                    pressed -> {
                        if (soldByThePiece(row)) {
                            pressForEach(row.action(), row.args());
                        } else {
                            press(pressed, row.action(), row.args());
                        }
                    });
            row.about().ifPresent(button::about);
            button.active = row.active();
            addRenderableWidget(scroll.shown(button));
            Item item = row.item();
            if (item != null) {
                rowItems.put(button, item);
            }
        }
        addRenderableWidget(new CrtButton(
                contentLeft(MARGIN),
                closeY(),
                CLOSE_WIDTH,
                buttonHeight(),
                Component.translatable("screen.deepcharter.terminal.close"),
                button -> onClose()));
    }

    /**
     * Whether a second press of {@code row} is a second purchase of something that is used up: hull points, a catalyst,
     * an item that is consumed. A kept tool is bought once, so its row is held (#2553).
     */
    private static boolean soldByThePiece(Row row) {
        if (row.action().equals(RepairStation.BUY)) {
            return row.args()
                    .getString(RepairStation.ITEM_KEY)
                    .map(Identifier::tryParse)
                    .flatMap(Consumable::byItemId)
                    .filter(item -> item.kind() == Consumable.Kind.CONSUMED)
                    .isPresent();
        }
        return row.action().equals(RepairStation.REPAIR) || row.action().equals(CatalystShop.BUY_CATALYST);
    }

    @Override
    public @Nullable Item hoveredItem() {
        for (Map.Entry<CrtButton, Item> row : rowItems.entrySet()) {
            if (row.getKey().visible && row.getKey().isHovered()) {
                return row.getValue();
            }
        }
        return null;
    }

    /**
     * The account line, on the REPAIRS tab the hull line beside the tabs, and, when the list is longer than the screen,
     * which rows are shown, as drawn.
     */
    public List<TextLine> textLines() {
        String account = ClientCharter.view()
                .map(charter -> Component.translatable(
                                "screen.deepcharter.terminal.account", Money.format(charter.balance()))
                        .getString())
                .orElse("");
        List<TextLine> lines = new ArrayList<>();
        lines.add(new TextLine(account, contentLeft(MARGIN), introBottom() + GAP));
        if (tab == Tab.REPAIRS) {
            Component hull = nearbyPod()
                    .map(pod -> Component.translatable(
                            "screen.deepcharter.repair.hull", Math.round(pod.hull()), Math.round(pod.maxHull())))
                    .orElse(Component.translatable("screen.deepcharter.repair.no_pod"));
            lines.add(new TextLine(
                    hull.getString().toUpperCase(Locale.ROOT),
                    contentLeft(MARGIN) + Tab.values().length * (TAB_WIDTH + GAP),
                    tabY() + (buttonHeight() - font.lineHeight) / 2));
        }
        scroll().hint()
                .ifPresent(hint -> lines.add(new TextLine(
                        hint,
                        contentLeft(MARGIN) + CLOSE_WIDTH + GAP,
                        closeY() + (buttonHeight() - font.lineHeight) / 2)));
        return lines;
    }

    /** The narrator also tells which rows are shown, so that a player who cannot see the screen knows that there are more. */
    @Override
    public Component getNarrationMessage() {
        return scroll().narrate(
                        store()
                                ? super.getNarrationMessage()
                                : Component.translatable(
                                        "screen.deepcharter.repair.tab_narration",
                                        super.getNarrationMessage(),
                                        tab.label()));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return scroll().mouseScrolled(scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected Optional<ScrollList> scrolledList() {
        return Optional.of(scroll());
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return scroll().keyPressed(event, this) || super.keyPressed(event);
    }

    /** The pod the screen shows: the one the server will repair. */
    private Optional<PodEntity> nearbyPod() {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) {
            return Optional.empty();
        }
        return ShownPod.of(client.level, view);
    }

    /** The content area, which a row's tip stays inside. */
    public AboutTip.Bounds tipBounds() {
        return new AboutTip.Bounds(
                contentLeft(MARGIN),
                contentTop(MARGIN),
                contentRight(MARGIN),
                contentBottom(MARGIN),
                introTop(),
                introTop() + Math.max(introLines().size(), 1) * lineStep());
    }

    /**
     * The readouts the tip must not cover: the account, the hull and, while the list scrolls, which rows are shown and
     * its bar.
     */
    public List<AboutTip.Rect> tipReadouts() {
        List<AboutTip.Rect> readouts = new ArrayList<>(textLines().stream()
                .map(line -> AboutTip.Rect.ofText(font, line.text(), line.x(), line.y()))
                .toList());
        scrollBar().ifPresent(bar -> readouts.add(AboutTip.Rect.of(bar)));
        return readouts;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        CrtTuning tuning = CrtTuning.current();
        CrtDraw.header(
                graphics,
                font,
                PodSwitch.title(
                        font,
                        view,
                        title.getString().toUpperCase(Locale.ROOT),
                        contentLeft(MARGIN),
                        contentRight(MARGIN)),
                contentLeft(MARGIN),
                contentTop(MARGIN),
                contentRight(MARGIN));
        drawTypewriter(graphics, typewriter, contentLeft(MARGIN), introTop(), contentWidth(MARGIN));
        for (TextLine line : textLines()) {
            CrtDraw.glowText(graphics, font, line.text(), line.x(), line.y(), tuning.phosphorColor());
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        AboutTip.draw(graphics, font, this, tipBounds(), tipReadouts(), mouseX, mouseY);
    }
}
