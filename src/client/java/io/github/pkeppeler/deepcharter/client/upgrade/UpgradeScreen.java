package io.github.pkeppeler.deepcharter.client.upgrade;

import io.github.pkeppeler.deepcharter.client.charter.AccountText;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueState;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeConsoleScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.PodSwitch;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.ui.AboutTip;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.FuseSale;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HardRockTuning;
import io.github.pkeppeler.deepcharter.pod.HotRockTuning;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodPressTuning;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import io.github.pkeppeler.deepcharter.upgrade.TierRefusal;
import io.github.pkeppeler.deepcharter.upgrade.TrackOffer;
import io.github.pkeppeler.deepcharter.upgrade.UpgradePrices;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeStat;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * The online screen of the upgrade terminal. The left column lists the tracks, closing their rows up to fit the screen,
 * with the tier now installed. Each track's row, and each row of the chosen track, says what the track does in the
 * {@link AboutTip} (#1693). The right column says what the pod has fitted and what the next tier gains in numbers
 * (#1440, {@link TrackOffer}), then lists the tiers for sale with their prices. A find set's
 * track has no row, only a line naming its set, which opens the unit's catalogue page. Each tier row follows the
 * server's own rule ({@link TierRefusal#of}, through {@link TrackOffer}). The screen decides nothing: the server checks
 * every purchase, and answers with a new {@link UpgradeView}.
 *
 * <p>While a building is still shut, FUSES beside CLOSE turns the right column into the fuses the terminal sells
 * (#2205), which need no pod; a player with no pod parked sees them at once.
 *
 * <p>It asks the server for the parked pod when it opens, because the generic {@link TerminalView} carries none.
 */
public final class UpgradeScreen extends TerminalViewScreen {
    /** The layer of the hot rock, which the radiator's note names. */
    private static final int HOT_LAYER = CampaignBands.LAYERS.indexOf(CampaignBands.LAYER_6) + 1;

    private static final int MARGIN = 16;
    /**
     * The rows are this far apart. The track list scrolls when the tracks do not fit under the header, so a part track added later never squeezes the rows: only the
     * tracks that fit are buttons, and the mouse wheel, Page Up and Page Down, or Down and Tab from the last row, move the list.
     */
    private static final int PITCH = 16;
    /** The plain CRT outlines each button, so its rows need a gap; a panel button has an edge of its own and its rows touch, which gives each label the room. */
    private static final int ROW_GAP = 2;

    private static final int LIST_TOP = 62;
    /** A label's room in its button: {@code buttonPad} and {@link PanelLook#LABEL_MARGIN}, 4 each side. */
    private static final int LABEL_ROOM = 8;

    private static final int TRACK_WIDTH = 104;
    private static final int TIER_MAX_WIDTH = 250;
    private static final int COLUMN_GAP = 6;
    /** The gap each side of the track list's scroll bar. */
    private static final int BAR_GAP = 2;

    private static final int CLOSE_WIDTH = 70;

    /** Space between the text over the tiers and the first tier. */
    private static final int TEXT_GAP = 2;

    /** A line the screen draws itself, where the last layout put it. */
    private record Text(String text, int x, int y) {}

    private ComponentTrack selected = ComponentTrack.values()[0];
    /** Whether a part that is of no use yet was asked for once: a second press buys it. */
    private boolean confirming;
    /** Whether the last layout shows the fuses in the right column. */
    private boolean showsFuses;
    /** The fuse rows' labels as last laid out, so {@link #tick} rebuilds them when the account or the pack changes. */
    private List<Component> builtFuses = List.of();
    /** Whether the player asked for the fuses or the parts; empty until they do, and then the pod decides. */
    private Optional<Boolean> fusesAsked = Optional.empty();
    /** True once the first view with a pod has chosen the track the screen opens on. */
    private boolean opened;
    /** Where the scroll hint is drawn, beside Close: set by the last layout. */
    private int hintX;

    private int hintY;
    /** The chosen track's fitted part, next gain and note, or the fuses' lines: set by the last layout. */
    private List<Text> texts = List.of();

    /** What a tip leaves uncovered besides the text: set by the last layout. */
    private List<AboutTip.Rect> kept = List.of();

    /** The chosen track's row, while the list shows it: set by the last layout. */
    private @Nullable CrtButton chosenRow;

    private final ScrollList scroll = new ScrollList(
            "screen.deepcharter.upgrade.scroll",
            () -> ComponentTrack.values().length,
            this::visibleTracks,
            this::rebuildWidgets);
    private final Typewriter typewriter;

    public UpgradeScreen(TerminalView view) {
        super(Component.translatable("block.deepcharter.upgrade_terminal"), view, MARGIN);
        this.typewriter = typewriter(
                () -> AccountText.greeting(Component.translatable(
                        showsFuses ? "screen.deepcharter.upgrade.intro.fuses" : "screen.deepcharter.upgrade.intro")),
                new TypewriterSound());
    }

    /**
     * The parked pod as the server sent it with the view. A powered upgrade terminal carries it; the screen draws "no
     * pod" if it is missing.
     */
    public Optional<UpgradeView> upgrade() {
        return view.feature(UpgradeView.class);
    }

    @Override
    public Typewriter typewriter() {
        return typewriter;
    }

    /** The y of the first row: the same distance below the top of the content as before the panel. */
    private int listTop() {
        return contentTop(MARGIN) + LIST_TOP - MARGIN;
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
        openOnScannerWithoutOne();
        int left = contentLeft(MARGIN);
        int rowGap = PanelLook.drawn() ? 0 : ROW_GAP;
        int rowHeight = PITCH - rowGap;
        int visible = visibleTracks();
        scroll.beginLayout();
        texts = new ArrayList<>();
        kept = new ArrayList<>();
        chosenRow = null;
        int trackWidth = Math.max(TRACK_WIDTH, widestTrackLabel() + LABEL_ROOM);
        // A list that scrolls takes its bar between the tracks and the tiers (#1616), BAR_GAP from each, so the tiers
        // give up only what the bar needs past the column gap. The column's lines glow past their x, so the column
        // starts that much further on and its drawn text, not only its buttons, clears the bar by BAR_GAP (#1791).
        int barX = left + trackWidth + BAR_GAP;
        int tierX = scroll.scrolls()
                ? Math.max(
                        left + trackWidth + COLUMN_GAP,
                        barX + CrtTuning.current().scrollBarWidth() + BAR_GAP + CrtDraw.GLOW_REACH)
                : left + trackWidth + COLUMN_GAP;
        int tierWidth = Math.min(contentRight(MARGIN) - tierX, TIER_MAX_WIDTH);
        Optional<UpgradeView.Pod> shownPod = upgrade().flatMap(UpgradeView::pod);
        // Close sits under the tallest column any track of this pod has, so it stays put whichever track is chosen and
        // however many tracks the left column holds.
        int closeY = shownPod.map(shown -> Arrays.stream(ComponentTrack.values())
                                .mapToInt(track -> column(TrackOffer.of(shown, track), tierWidth)
                                        .bottom())
                                .max()
                                .orElse(listTop()))
                        .orElse(listTop())
                + rowGap;
        List<FuseRow> shut = shutBuildings();
        // With no pod parked there are no parts to choose, so the fuses are what the screen has.
        boolean showFuses = !shut.isEmpty() && (shownPod.isEmpty() || fusesAsked.orElse(false));
        showsFuses = showFuses;
        builtFuses = shut.stream().map(this::fuseLabel).toList();
        // The lines saying where fuses turn up show only when CLOSE still fits under all of them; each row's tip has
        // its own.
        boolean showWhere =
                showFuses && fuseColumnBottom(shut, tierWidth, true) + rowGap + rowHeight <= contentBottom(MARGIN);
        if (showFuses) {
            closeY = Math.max(closeY, fuseColumnBottom(shut, tierWidth, showWhere) + rowGap);
        }
        hintX = tierX + CLOSE_WIDTH + COLUMN_GAP;
        hintY = closeY + (rowHeight - font.lineHeight) / 2;
        addRenderableWidget(new CrtButton(
                tierX,
                closeY,
                CLOSE_WIDTH,
                rowHeight,
                Component.translatable("screen.deepcharter.terminal.close"),
                button -> onClose()));
        if (showFuses) {
            layoutFuses(shut, tierX, tierWidth, rowHeight, showWhere);
        }
        if (shownPod.isEmpty()) {
            return;
        }
        UpgradeView.Pod pod = shownPod.get();
        if (pod.tug() && !TrackOffer.of(pod, selected).takes()) {
            // A rescue tug takes a fuel tank only (#1627): its screen opens on the tank.
            selected = ComponentTrack.FUEL_TANK;
        }
        int shownTracks = Math.min(visible, ComponentTrack.values().length - scroll.first());
        scroll.placeBar(barX, listTop(), listTop() + shownTracks * PITCH - rowGap);
        if (!shut.isEmpty()) {
            // Under the tracks, which give up a row for it, so it never crowds CLOSE and the scroll hint.
            CrtButton page = addRenderableWidget(new CrtButton(
                    left,
                    listTop() + shownTracks * PITCH,
                    trackWidth,
                    rowHeight,
                    Component.translatable(
                            showFuses ? "screen.deepcharter.upgrade.parts" : "screen.deepcharter.upgrade.fuses"),
                    button -> {
                        fusesAsked = Optional.of(!showFuses);
                        turnPage();
                    }));
            kept.add(AboutTip.Rect.of(page));
        }
        for (UpgradeView.Slot slot : pod.slots()) {
            ComponentTrack track = slot.track();
            // A track the pod cannot take (every part but the tank on a rescue tug, #1627) shows no tier: "DRILL  --".
            Component label = TrackOffer.of(pod, track).takes()
                    ? Component.translatable("screen.deepcharter.upgrade.track", trackName(track), slot.installed())
                    : Component.translatable("screen.deepcharter.upgrade.track.not_taken", trackName(track));
            if (track.ordinal() < scroll.first() || track.ordinal() >= scroll.first() + visible) {
                continue;
            }
            CrtButton trackButton = addRenderableWidget(scroll.shown(new CrtButton(
                            left,
                            listTop() + (track.ordinal() - scroll.first()) * PITCH,
                            trackWidth,
                            rowHeight,
                            label,
                            pressed -> select(track))
                    .marked(track == selected && !showFuses)
                    .about(about(track))));
            // On a tug it is dimmed too: it can never be chosen. Elsewhere a track the pod cannot take (the passive
            // listener on a Mole, #1028) can be chosen, so its column says why and offers nothing.
            trackButton.active = TrackOffer.of(pod, track).takes() || !pod.tug();
            if (track == selected) {
                chosenRow = trackButton;
            }
        }
        if (showFuses) {
            return;
        }
        TrackOffer offer = TrackOffer.of(pod, selected);
        Column column = column(offer, tierWidth);
        int y = listTop();
        for (String line : column.lines()) {
            texts.add(new Text(line, tierX, y));
            y += lineStep();
        }
        int row = column.rowsTop();
        // A tier row's vanilla tooltip opens beside the row, so no tip goes anywhere in the column from the first row
        // down: it goes over the greeting.
        kept.add(new AboutTip.Rect(tierX, row, tierWidth, contentBottom(MARGIN) - row));
        OptionalLong account = ClientCharter.view()
                .map(charter -> OptionalLong.of(charter.balance()))
                .orElse(OptionalLong.empty());
        long balance = account.orElse(0L);
        for (TrackOffer.Row shown : offer.rows()) {
            int tier = shown.tier();
            long price = offer.price(shown);
            // What the account lacks for a tier the terminal would otherwise sell this pod.
            boolean buyable =
                    account.isPresent() && shown.forSale() && !pod.serial().isEmpty();
            long missing = buyable ? Math.max(0, price - balance) : 0;
            Row wording = row(offer, shown, price, missing, tierWidth);
            ComponentTrack track = selected;
            CrtButton button = addRenderableWidget(new CrtButton(
                    tierX, row, tierWidth, rowHeight, wording.label(), pressed -> buy(pressed, track, tier)));
            button.about(about(track));
            wording.tip().ifPresent(tip -> button.setTooltip(Tooltip.create(tip)));
            // An unregistered pod (no serial) takes no parts: they would be void.
            button.active = shown.forSale() && balance >= price && !pod.serial().isEmpty();
            row += PITCH;
        }
        Optional<Component> unlock = offer.lockLine();
        if (unlock.isPresent()) {
            ComponentTrack track = selected;
            Component label =
                    fitting(List.of(unlock.get(), offer.lockLineShort().orElseThrow()), tierWidth);
            CrtButton recipe = addRenderableWidget(
                    new CrtButton(tierX, row, tierWidth, rowHeight, label, pressed -> openRecipe(track)));
            recipe.about(about(track));
            // The recipe console needs room of its own; a screen too small for it keeps the line as words.
            recipe.active = RecipeConsoleScreen.fits(width, height);
            row += PITCH;
        }
        int noteY = row;
        for (String line : note(offer, tierWidth)) {
            texts.add(new Text(line, tierX, noteY));
            noteY += font.lineHeight;
        }
    }

    /** A shut building's row: its fuse, and whether the terminal sells it yet. */
    private record FuseRow(Building building, boolean forSale) {}

    private List<FuseRow> shutBuildings() {
        return upgrade().map(UpgradeView::fuses).orElse(List.of()).stream()
                .flatMap(fuse ->
                        Building.byId(fuse.building()).stream().map(building -> new FuseRow(building, fuse.forSale())))
                .toList();
    }

    private List<String> fuseIntro(int tierWidth) {
        return wrap(Component.translatable("screen.deepcharter.upgrade.fuses.intro"), tierWidth);
    }

    private static Component whereFuseTurnsUp(Building building) {
        return Component.translatable("screen.deepcharter.upgrade.fuse.where." + building.id());
    }

    /** The lines under a row that cannot be bought yet, where its fuse turns up; none unless {@code shown}. */
    private List<String> fuseWhere(FuseRow row, int tierWidth, boolean shown) {
        return !shown || row.forSale() ? List.of() : wrap(whereFuseTurnsUp(row.building()), tierWidth);
    }

    private int fuseColumnBottom(List<FuseRow> shut, int tierWidth, boolean showWhere) {
        int where = shut.stream()
                .mapToInt(row -> fuseWhere(row, tierWidth, showWhere).size())
                .sum();
        return listTop() + (fuseIntro(tierWidth).size() + where) * lineStep() + TEXT_GAP + shut.size() * PITCH;
    }

    /** One row for each shut building's fuse, under the line that says what a fuse is for. */
    private void layoutFuses(List<FuseRow> shut, int tierX, int tierWidth, int rowHeight, boolean showWhere) {
        int y = listTop();
        for (String line : fuseIntro(tierWidth)) {
            texts.add(new Text(line, tierX, y));
            y += lineStep();
        }
        y += TEXT_GAP;
        for (FuseRow row : shut) {
            Building building = row.building();
            CrtButton button = new CrtButton(
                    tierX, y, tierWidth, rowHeight, fuseLabel(row), pressed -> buyFuse(pressed, building));
            button.setTooltip(Tooltip.create(
                    row.forSale()
                            ? TerminalWares.about(TerminalTypes.UPGRADE_TERMINAL, FuseSale.ware(building))
                            : whereFuseTurnsUp(building)));
            button.active = row.forSale() && !carried(building) && balance() >= building.fusePrice();
            kept.add(AboutTip.Rect.of(addRenderableWidget(button)));
            y += PITCH;
            for (String line : fuseWhere(row, tierWidth, showWhere)) {
                texts.add(new Text(line, tierX, y));
                y += lineStep();
            }
        }
    }

    /** A fuse row's label: its price, or why it cannot be bought now. */
    private Component fuseLabel(FuseRow row) {
        Building building = row.building();
        String name = new ItemStack(building.fuse()).getHoverName().getString().toUpperCase(Locale.ROOT);
        if (carried(building)) {
            return Component.translatable("screen.deepcharter.upgrade.fuse.carried", name);
        }
        if (!row.forSale()) {
            return Component.translatable("screen.deepcharter.upgrade.fuse.not_yet", name);
        }
        long shortfall = building.fusePrice() - balance();
        return shortfall > 0
                ? Component.translatable("screen.deepcharter.upgrade.fuse.short", name, Money.format(shortfall))
                : Component.translatable("screen.deepcharter.upgrade.fuse", name, Money.format(building.fusePrice()));
    }

    private static boolean carried(Building building) {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && player.getInventory().contains(stack -> stack.is(building.fuse()));
    }

    private static long balance() {
        return ClientCharter.view().map(charter -> charter.balance()).orElse(0L);
    }

    /** The pack and the account change with no new view, so the rows are rebuilt when a label would differ. */
    @Override
    public void tick() {
        super.tick();
        if (showsFuses
                && !shutBuildings().stream().map(this::fuseLabel).toList().equals(builtFuses)) {
            rebuildWidgets();
        }
    }

    private void buyFuse(Button button, Building building) {
        CompoundTag args = new CompoundTag();
        args.putString(FuseSale.BUILDING_KEY, building.id());
        press(button, FuseSale.BUY, args);
    }

    /**
     * A pod with no working scanner opens on the scanner, the first thing a new player can buy (#2195); any other
     * opens on the first track. A later view leaves the player's choice alone.
     */
    private void openOnScannerWithoutOne() {
        Optional<UpgradeView.Pod> pod = upgrade().flatMap(UpgradeView::pod);
        if (opened || pod.isEmpty()) {
            return;
        }
        opened = true;
        if (TrackOffer.of(pod.get(), ComponentTrack.SCANNER).held() == 0) {
            selected = ComponentTrack.SCANNER;
            scroll.openAt(selected.ordinal());
        }
    }

    /**
     * The right column of a track: the lines over its tiers (what is fitted, the next tier's gain),
     * wrapped to the column, then a row for each tier above the one held ({@link TrackOffer#rows}) and the unit's line,
     * then its note.
     */
    private record Column(List<String> lines, int rowsTop, int bottom) {}

    private Column column(TrackOffer offer, int tierWidth) {
        List<String> lines = new ArrayList<>();
        lines.addAll(wrap(offer.fittedLine(), tierWidth));
        offer.nextLine().ifPresent(next -> lines.addAll(wrap(next, tierWidth)));
        // Over the rows: a tier row's tooltip opens under it, and would cover a line there.
        lines.addAll(powerLines(offer, tierWidth));
        lines.addAll(needLines(offer, tierWidth));
        int rows = offer.rows().size() + (offer.lockLine().isPresent() ? 1 : 0);
        int rowsTop = listTop() + lines.size() * lineStep() + TEXT_GAP;
        return new Column(
                lines, rowsTop, rowsTop + rows * PITCH + note(offer, tierWidth).size() * font.lineHeight);
    }

    /**
     * Why a tier past the pod's cap is not for sale: the chassis that takes it, or none yet; {@code wording} "_short".
     */
    private static Component refusal(Optional<Chassis> needs, String wording) {
        return needs.<Component>map(chassis -> Component.translatable(
                        "screen.deepcharter.upgrade.over_cap.needs" + wording,
                        TierRefusal.chassisName(chassis).getString().toUpperCase(Locale.ROOT)))
                .orElseGet(() -> Component.translatable("screen.deepcharter.upgrade.over_cap.none" + wording));
    }

    /** A tier row's label, and what its tooltip adds when the row is too narrow for all of it. */
    private record Row(Component label, Optional<Component> tip) {}

    /**
     * A tier's row, by the server's own rule ({@link TierRefusal#of}): for sale, naming the part it trades in and the
     * credit (#1661); locked behind the tier below (#1610); or above the cap, naming the chassis that takes it (#1672).
     * A row for sale over a part of the charter's carries the list price, the credit and what is paid in its tooltip,
     * whatever its label had room for. An engine row also says what the part lifts (#1544) at the tier the pod works
     * it at, and when no wording leaves it room the lift goes to the tooltip. A tier the account cannot pay for says
     * how much it lacks (#2195), and a locked row too narrow to say why gives it in the tooltip. A scanner tier that
     * scans more than one slice says so in its tooltip, whatever its state (#2291).
     */
    private Row row(TrackOffer offer, TrackOffer.Row shown, long price, long missing, int tierWidth) {
        int tier = shown.tier();
        int held = offer.held();
        List<Component> wordings = new ArrayList<>();
        List<Component> tips = new ArrayList<>();
        if (offer.track() == ComponentTrack.SCANNER) {
            if (ScannerTuning.DEFAULT.scansAllRound(tier)) {
                tips.add(Component.translatable("screen.deepcharter.upgrade.scan_all_round.tip"));
            } else if (ScannerTuning.DEFAULT.scansAcross(tier)) {
                tips.add(Component.translatable("screen.deepcharter.upgrade.scan_across.tip"));
            }
        }
        switch (shown.state()) {
            case FOR_SALE -> {
                if (confirming) {
                    wordings.add(Component.translatable("screen.deepcharter.upgrade.alone", Money.format(price)));
                    wordings.add(Component.translatable("screen.deepcharter.upgrade.alone_short", Money.format(price)));
                    tips.add(Component.translatable("screen.deepcharter.upgrade.alone.tip"));
                }
                if (held > 0) {
                    long credit = UpgradePrices.tradeIn(offer.track(), held);
                    for (Component note : List.of(
                            Component.translatable("screen.deepcharter.upgrade.trade_in", held, Money.format(credit)),
                            Component.translatable(
                                    "screen.deepcharter.upgrade.trade_in_short", held, Money.format(credit)))) {
                        wordings.add(Component.translatable(
                                "screen.deepcharter.upgrade.buy", tier, Money.format(price), note));
                    }
                    tips.add(Component.translatable(
                            "screen.deepcharter.upgrade.trade_in.tip",
                            Money.format(price + credit),
                            held,
                            Money.format(credit),
                            Money.format(price)));
                }
                wordings.add(Component.translatable("screen.deepcharter.upgrade.buy", tier, Money.format(price), ""));
            }
            case LOCKED -> {
                Component why = Component.translatable(
                        "screen.deepcharter.upgrade.locked.order", tier, Money.format(price), held + 1);
                if (CrtText.width(font, why.getString()) > tierWidth - LABEL_ROOM) {
                    tips.add(why);
                }
                wordings.add(why);
                wordings.add(Component.translatable(
                        "screen.deepcharter.upgrade.locked.order_short", tier, Money.format(price)));
            }
            case NEEDS_PART -> {
                Component needed = TierRefusal.needed(offer.track());
                Component why = Component.translatable(
                        "screen.deepcharter.upgrade.locked.part", tier, Money.format(price), needed);
                if (CrtText.width(font, why.getString()) > tierWidth - LABEL_ROOM) {
                    tips.add(why);
                }
                wordings.add(why);
                wordings.add(Component.translatable(
                        "screen.deepcharter.upgrade.locked.order_short", tier, Money.format(price)));
            }
            case OVER_CAP -> {
                // The price comes before the refusal, so a tier past the pod's cap still says what it will cost
                // (#1507); a row too narrow takes the short refusal, and at last the unpriced one.
                Optional<Chassis> needs = Chassis.smallestTaking(tier);
                for (String wording : List.of("", "_short")) {
                    wordings.add(Component.translatable(
                            "screen.deepcharter.upgrade.over_cap", tier, Money.format(price), refusal(needs, wording)));
                }
                wordings.add(Component.translatable(
                        "screen.deepcharter.upgrade.over_cap.unpriced", tier, refusal(needs, "")));
            }
        }
        // An engine row says what it lifts and a tank row what it holds, in this pod: a rescue tug's tank holds its own
        // share (#1627). An over-cap row works nothing in this pod, so it says neither.
        boolean engine = offer.track() == ComponentTrack.ENGINE;
        boolean tank = offer.track() == ComponentTrack.FUEL_TANK;
        if (!(engine || tank) || shown.state() == TrackOffer.Row.State.OVER_CAP) {
            if (missing > 0) {
                return shortRow(tier, price, missing, tradeInNote(offer), tips, tierWidth);
            }
            return new Row(fitting(wordings, tierWidth), joined(tips));
        }
        String amount = engine
                ? PodLoad.shownEngineLift(Math.min(tier, offer.cap()))
                : UpgradeStat.TANK.written(tier, offer.lean().tank()).getString();
        String extra = engine ? "screen.deepcharter.upgrade.lifts" : "screen.deepcharter.upgrade.holds";
        if (missing > 0) {
            // The figure before the trade-in: the row keeps what it can of both.
            List<Component> suffixes = new ArrayList<>();
            Component figure = Component.translatable(extra, amount);
            tradeInNote(offer).forEach(note -> suffixes.add(figure.copy().append(note)));
            suffixes.add(figure);
            suffixes.addAll(tradeInNote(offer));
            Row row = shortRow(tier, price, missing, suffixes, tips, tierWidth);
            if (!row.label().getString().contains(figure.getString())) {
                tips.add(Component.translatable(extra + ".tip", amount));
                return new Row(row.label(), joined(tips));
            }
            return row;
        }
        List<Component> withAmount = new ArrayList<>();
        for (Component wording : wordings) {
            withAmount.add(wording.copy().append(Component.translatable(extra, amount)));
        }
        // A row for sale shortens TIER to T before it drops the figure: a four-digit price with its separator (#1717)
        // leaves a tug's tank row too narrow for "BUY TIER 3  $1,125  HOLDS 15.4 L" on the 320-wide GUI.
        if (shown.state() == TrackOffer.Row.State.FOR_SALE) {
            withAmount.add(Component.translatable("screen.deepcharter.upgrade.buy_short", tier, Money.format(price))
                    .append(Component.translatable(extra, amount)));
        }
        Optional<Component> roomy = withAmount.stream()
                .filter(wording -> CrtText.width(font, wording.getString()) <= tierWidth - LABEL_ROOM)
                .findFirst();
        if (roomy.isPresent()) {
            return new Row(roomy.get(), joined(tips));
        }
        tips.add(Component.translatable(extra + ".tip", amount));
        return new Row(fitting(wordings, tierWidth), joined(tips));
    }

    /** The short note of the part a purchase trades in and its credit, when it trades one in. */
    private static List<Component> tradeInNote(TrackOffer offer) {
        int held = offer.held();
        return held == 0
                ? List.of()
                : List.of(Component.translatable(
                        "screen.deepcharter.upgrade.trade_in_short",
                        held,
                        Money.format(UpgradePrices.tradeIn(offer.track(), held))));
    }

    /**
     * A tier for sale that the account cannot pay for: its price and what is missing, on the row (#2195), with the
     * first of {@code suffixes} that leaves them room, or none of them.
     */
    private Row shortRow(
            int tier, long price, long missing, List<Component> suffixes, List<Component> tips, int tierWidth) {
        tips.add(Component.translatable("screen.deepcharter.upgrade.short.tip", Money.format(missing)));
        List<Component> bare = List.of(
                Component.translatable(
                        "screen.deepcharter.upgrade.short", tier, Money.format(price), Money.format(missing)),
                Component.translatable(
                        "screen.deepcharter.upgrade.short_narrow", tier, Money.format(price), Money.format(missing)));
        List<Component> wordings = new ArrayList<>();
        for (Component suffix : suffixes) {
            bare.forEach(row -> wordings.add(row.copy().append(suffix)));
        }
        wordings.addAll(bare);
        return new Row(fitting(wordings, tierWidth), joined(tips));
    }

    private static Optional<Component> joined(List<Component> lines) {
        if (lines.isEmpty()) {
            return Optional.empty();
        }
        MutableComponent tip = Component.empty();
        for (int i = 0; i < lines.size(); i++) {
            tip.append(i == 0 ? Component.empty() : Component.literal("\n")).append(lines.get(i));
        }
        return Optional.of(tip);
    }

    /**
     * The first of {@code wordings}, longest first, that leaves its room in a row of the tier column, or else the
     * last.
     */
    private Component fitting(List<Component> wordings, int tierWidth) {
        return wordings.stream()
                .filter(wording -> CrtText.width(font, wording.getString()) <= tierWidth - LABEL_ROOM)
                .findFirst()
                .orElse(wordings.getLast());
    }

    private List<String> wrap(Component text, int tierWidth) {
        return CrtText.wrap(font, text.getString(), tierWidth);
    }

    private int lineStep() {
        return font.lineHeight + CrtTuning.current().lineSpacing();
    }

    /** How many tracks fit between the header and the bottom of the content, at least one and at most all of them. */
    public int visibleTracks() {
        int space = contentBottom(MARGIN) - listTop() + (PanelLook.drawn() ? 0 : ROW_GAP);
        int rows = space / PITCH - (shutBuildings().isEmpty() ? 0 : 1);
        return Mth.clamp(rows, 1, ComponentTrack.values().length);
    }

    /** The narrator also tells which tracks are shown, so that a player who cannot see the screen knows that there are more. */
    @Override
    public Component getNarrationMessage() {
        return scroll.narrate(super.getNarrationMessage());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return scroll.mouseScrolled(scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /**
     * The left edge of the right column's drawn lines, halo included, as the last layout placed them; empty when it
     * placed none. The halo is {@link CrtDraw#GLOW_REACH}, the reach {@link CrtDraw#glowText} draws it with.
     */
    // test-seam: the layout test holds the column's text clear of the track list's scroll bar (#1791), and the lines
    // are drawn, not widgets a test can find
    public OptionalInt columnTextLeft() {
        return texts.stream().mapToInt(text -> text.x() - CrtDraw.GLOW_REACH).min();
    }

    @Override
    protected Optional<ScrollList> scrolledList() {
        return Optional.of(scroll);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return scroll.keyPressed(event, this) || super.keyPressed(event);
    }

    /**
     * How {@code track}'s label fits the tuned column: past {@link #TRACK_WIDTH}, the column grows and narrows every
     * tier row beside it.
     */
    // test-seam: the lang-fit gate (#1559) measures every track name against the tuned column
    public static TextFit trackLabelFit(Font font, ComponentTrack track) {
        int room = TRACK_WIDTH - LABEL_ROOM;
        return new TextFit(
                CrtText.width(font, trackLabel(track)) - room,
                "a track row whose label has " + room + " px (the column would grow)");
    }

    /** {@code track}'s row at its highest tier: the widest its label gets. */
    private static String trackLabel(ComponentTrack track) {
        return Component.translatable("screen.deepcharter.upgrade.track", trackName(track), track.maxTier())
                .getString();
    }

    /** The widest track label in the terminal font, so that its button can leave the label its room however the names are worded. */
    // lang-fit: upgrade_track
    private int widestTrackLabel() {
        return Arrays.stream(ComponentTrack.values())
                .mapToInt(track -> CrtText.width(font, trackLabel(track)))
                .max()
                .orElse(0);
    }

    private static Component about(ComponentTrack track) {
        return TerminalWares.about(TerminalTypes.UPGRADE_TERMINAL, UpgradeTerminal.ware(track));
    }

    private static String trackName(ComponentTrack track) {
        return Component.translatable("deepcharter.upgrade.track." + track.id()).getString();
    }

    private void select(ComponentTrack track) {
        selected = track;
        confirming = false;
        fusesAsked = Optional.of(false);
        turnPage();
        // The rebuild drops the focus. A player on the keys stays on the row, and so keeps its tip.
        if (Minecraft.getInstance().getLastInputType().isKeyboard() && chosenRow != null) {
            setFocused(chosenRow);
        }
    }

    /** Opens the catalogue page of the track's unit over this screen, which comes back when the console closes. */
    private void openRecipe(ComponentTrack track) {
        Minecraft.getInstance()
                .gui
                .setScreen(new RecipeConsoleScreen(this, PartUnits.unit(track), CatalogueState.Mode.RECIPES));
    }

    /** The crew map shows a pilot who is alone on their charter nothing, so it asks twice of them. */
    private static boolean isOfNoUseYet(ComponentTrack track) {
        return track == ComponentTrack.MAP_CREW
                && ClientCharter.view().filter(charter -> charter.people() <= 1).isPresent();
    }

    private void buy(Button button, ComponentTrack track, int tier) {
        if (!confirming && isOfNoUseYet(track)) {
            confirming = true;
            spend(button);
            rebuildWidgets();
            return;
        }
        confirming = false;

        CompoundTag args = new CompoundTag();
        args.putString(UpgradeTerminal.TRACK_KEY, track.id());
        args.putInt(UpgradeTerminal.TIER_KEY, tier);
        press(button, UpgradeTerminal.BUY, args);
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
        int below = drawTypewriter(graphics, typewriter, contentLeft(MARGIN), introTop(), contentWidth(MARGIN));
        CrtDraw.glowText(graphics, font, status(), contentLeft(MARGIN), statusTop(below), tuning.phosphorColor());
        scroll.hint()
                .filter(_ -> upgrade().flatMap(UpgradeView::pod).isPresent())
                .ifPresent(hint -> CrtDraw.glowText(graphics, font, hint, hintX, hintY, tuning.phosphorColor()));
        for (Text text : texts) {
            CrtDraw.glowText(graphics, font, text.text(), text.x(), text.y(), tuning.phosphorColor());
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        if (AboutTip.pointed(this, mouseX, mouseY).isPresent()) {
            AboutTip.draw(graphics, font, this, tipBounds(), tipReadouts(), mouseX, mouseY);
        }
    }

    private int introTop() {
        return contentTop(MARGIN) + font.lineHeight + 10;
    }

    /** The y of the pod and account line, under a greeting that ends at {@code below}. */
    private int statusTop(int below) {
        return Math.max(below, refusalBottom() + 1);
    }

    /** The y under the greeting once it has typed out in full. */
    private int introBottom() {
        int lines = CrtText.wrap(font, typewriter.text(), contentWidth(MARGIN)).size();
        return introTop() + Math.max(lines, 1) * lineStep();
    }

    /** The content area, which a row's tip stays inside. */
    public AboutTip.Bounds tipBounds() {
        return new AboutTip.Bounds(
                contentLeft(MARGIN),
                contentTop(MARGIN),
                contentRight(MARGIN),
                contentBottom(MARGIN),
                introTop(),
                introBottom());
    }

    /** What the tip must not cover: the pod and account line, the column, the page button and the scroll hint. */
    public List<AboutTip.Rect> tipReadouts() {
        List<AboutTip.Rect> readouts = new ArrayList<>(kept);
        readouts.add(AboutTip.Rect.ofText(font, status(), contentLeft(MARGIN), statusTop(introBottom())));
        for (Text text : texts) {
            readouts.add(AboutTip.Rect.ofText(font, text.text(), text.x(), text.y()));
        }
        scroll.hint().ifPresent(hint -> readouts.add(AboutTip.Rect.ofText(font, hint, hintX, hintY)));
        scrollBar().ifPresent(bar -> readouts.add(AboutTip.Rect.of(bar)));
        return readouts;
    }

    /** What the building the track's part needs says while it is shut; empty otherwise. */
    private List<String> powerLines(TrackOffer offer, int tierWidth) {
        return upgrade()
                .flatMap(shown -> shown.shutBuildingFor(offer.track()))
                .map(building -> wrap(
                        Component.translatable(
                                "screen.deepcharter.upgrade.needs_power",
                                building.title().getString().toUpperCase(Locale.ROOT)),
                        tierWidth))
                .orElse(List.of());
    }

    /**
     * What else the part needs before it works; empty for a track that needs nothing, a pod that cannot take it and one
     * that has the part it works over.
     */
    private List<String> needLines(TrackOffer offer, int tierWidth) {
        String key = "screen.deepcharter.upgrade.need." + offer.track().id();
        boolean met = offer.track().needs().isPresent() && offer.hasNeeded();
        return offer.takes() && !met && Language.getInstance().has(key)
                ? wrap(Component.translatable(key), tierWidth)
                : List.of();
    }

    /**
     * What the chosen track's top tier does that its price does not say, one string for each line; none for a track
     * with no note (#712: the heat shield's pack-first order), and none for a pod that cannot take the track, since it
     * speaks of a part this pod cannot have (#1028).
     */
    private List<String> note(TrackOffer offer, int tierWidth) {
        return partNote(offer).stream()
                .flatMap(line -> wrap(Component.literal(line), tierWidth).stream())
                .toList();
    }

    private List<String> partNote(TrackOffer offer) {
        String key = "screen.deepcharter.upgrade.note." + offer.track().id();
        // Of layer 5's hard rock and layer 6's hot rock only a pod hears that takes the drill for that rock, or stops
        // one tier short of it and gets that deep.
        int drill = offer.track() == ComponentTrack.DRILL
                ? HardRockTuning.DEFAULT.drillTier()
                : offer.track() == ComponentTrack.RADIATOR ? HardRockTuning.DEFAULT.scoriaTier() : 0;
        if (offer.cap() < drill - 1) {
            return List.of();
        }
        if (!offer.takes() || !Language.getInstance().has(key)) {
            return List.of();
        }
        // A note may name the scanner's full view key, as bound (#1507), the cells a canister quenches (#1666), what a
        // full larger slag rack holds and weighs (#2311), the drill hard rock asks for and how much faster it is
        // (#2563, #2717), the key of the pod's screen, or the spoil a brick takes and the seconds of a batch (#2508);
        // the other notes take no argument.
        String viewKey =
                ScannerViewKeys.OPEN.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT);
        int bricks = PodLining.rackSize(ComponentTrack.BRICK_RACK.maxTier());
        String weight = OreEncumbrance.shown(OreEncumbrance.tenths(bricks * PodLiningTuning.DEFAULT.brickMass()));
        String podKey = Minecraft.getInstance()
                .options
                .keyInventory
                .getTranslatedKeyMessage()
                .getString()
                .toUpperCase(Locale.ROOT);
        if (offer.track() == ComponentTrack.RADIATOR) {
            return hotRockNote(key, offer);
        }
        return List.of(Component.translatable(
                        key,
                        viewKey,
                        PodCoolantTuning.DEFAULT.quenchesPerCanister(),
                        bricks,
                        weight,
                        HardRockTuning.DEFAULT.drillTier(),
                        HardRockTuning.DEFAULT.slower(),
                        podKey,
                        PodLiningTuning.DEFAULT.spoilPerBrick(),
                        String.format(Locale.ROOT, "%.1f", PodPressTuning.DEFAULT.batchSeconds()),
                        HardRockTuning.DEFAULT.scoriaTier())
                .getString()
                .split("\n"));
    }

    /** What layer 6 does to this pod with the radiator it has, and with the next tier that it takes. */
    private List<String> hotRockNote(String key, TrackOffer offer) {
        TrackOffer hull = TrackOffer.of(upgrade().flatMap(UpgradeView::pod).orElseThrow(), ComponentTrack.HULL);
        float most = hull.lean().of(UpgradeStat.HULL)
                * UpgradeStat.HULL.value(hull.slot().effective()).orElseThrow();
        int now = offer.slot().effective();
        int next = now + 1;
        HotRockTuning tuning = HotRockTuning.DEFAULT;
        boolean best = next > Math.min(offer.cap(), offer.track().maxTier());
        return List.of(Component.translatable(
                        best ? key + ".best" : key,
                        Mth.ceil(tuning.cost(now, most)),
                        Mth.ceil(tuning.cost(next, most)),
                        next,
                        Math.round(LayerTuning.DEFAULT.lavaTimes(HOT_LAYER, Float.MAX_VALUE)))
                .getString()
                .split("\n"));
    }

    /** The pod, its tier cap and the account, or why there is no pod. */
    private String status() {
        if (showsFuses) {
            return ClientCharter.view()
                    .map(charter -> Component.translatable(
                                    "screen.deepcharter.terminal.account", Money.format(charter.balance()))
                            .getString())
                    .orElse("");
        }
        Optional<UpgradeView> shown = upgrade();
        if (shown.isEmpty() || shown.get().pod().isEmpty()) {
            return Component.translatable(
                            shown.isPresent() && shown.get().foreignPod()
                                    ? "screen.deepcharter.upgrade.foreign_pod"
                                    : "screen.deepcharter.upgrade.no_pod")
                    .getString();
        }
        String account = ClientCharter.view()
                .map(charter -> Component.translatable(
                                "screen.deepcharter.terminal.account", Money.format(charter.balance()))
                        .getString())
                .orElse("");
        UpgradeView.Pod pod = shown.get().pod().get();
        Component line = pod.serial().isEmpty()
                ? Component.translatable("screen.deepcharter.upgrade.pod_unregistered", pod.cap())
                : Component.translatable("screen.deepcharter.upgrade.pod", pod.serial(), pod.cap());
        return line.getString() + "   " + account;
    }
}
