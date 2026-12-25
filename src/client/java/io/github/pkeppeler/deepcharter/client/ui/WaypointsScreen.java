package io.github.pkeppeler.deepcharter.client.ui;

import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.theme.MarkerLook;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/**
 * The waypoint list (#2262, #2289): one row for each {@link WaypointRow} with its icon, name, how far across and down
 * or up, a switch that shows or hides it and one that gives it the line under the objective. A name that is underlined
 * opens its own screen. The button at the foot marks where the player stands. The key that opened it, or Esc, closes
 * it, back to the map when it was opened there.
 */
public final class WaypointsScreen extends CrtScreen {
    private static final int MARGIN = 24;
    private static final int ROW_HEIGHT = 26;
    /** The height of a row whose two buttons stand one over the other. */
    private static final int STACKED_ROW_HEIGHT = 42;

    private static final int SHOW_WIDTH = 40;
    private static final int FOLLOW_WIDTH = 50;
    private static final int NEW_WIDTH = 72;
    private static final int BUTTON_HEIGHT = 16;
    private static final int GAP = 6;
    private static final int TITLE_GAP = 14;

    /** The room the words keep before a row's buttons are stacked: the longest distance's. */
    private static final int WORDS_ROOM = 170;

    /**
     * The button for a new waypoint.
     *
     * @param refusal why there can be none now; empty when there can
     * @param add opens the screen for it, over the given one
     */
    public record Adding(Optional<Component> refusal, Consumer<Screen> add) {}

    /** What of the list the buttons were laid out for. */
    private record Laid(
            List<Component> names,
            List<Boolean> shown,
            List<Boolean> followed,
            List<Boolean> shared,
            List<Optional<List<Boolean>>> keep,
            Optional<Component> no) {}

    private final Supplier<List<WaypointRow>> entries;
    private final Supplier<Adding> adding;
    private final Optional<Screen> back;
    private Laid laid = new Laid(List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty());
    private final ScrollList list = new ScrollList(
            "screen.deepcharter.waypoints.scroll", () -> entries().size(), this::rowsShown, this::rebuildWidgets);

    /**
     * @param entries the rows, asked for on every frame
     * @param adding the button for a new one
     * @param back the map it was opened from
     */
    public WaypointsScreen(Supplier<List<WaypointRow>> entries, Supplier<Adding> adding, Optional<Screen> back) {
        super(Component.translatable("screen.deepcharter.waypoints.title"));
        this.entries = entries;
        this.adding = adding;
        this.back = back;
    }

    private List<WaypointRow> entries() {
        return entries.get();
    }

    private Laid now() {
        List<WaypointRow> rows = entries();
        return new Laid(
                rows.stream().map(WaypointRow::name).toList(),
                rows.stream().map(WaypointRow::shown).toList(),
                rows.stream().map(WaypointRow::followed).toList(),
                rows.stream().map(WaypointRow::shared).toList(),
                rows.stream()
                        .map(row -> row.keep().map(keep -> List.of(keep.room(), keep.kept())))
                        .toList(),
                adding.get().refusal());
    }

    /** The width beside a row's icon, on a content {@code contentWidth} wide, scroll bar left out. */
    private static int besideIcon(int contentWidth) {
        return contentWidth
                - MarkerLook.current().iconPixels()
                - GAP
                - CrtTuning.current().scrollBarWidth()
                - GAP;
    }

    /** Whether a row's two buttons stand one over the other, as a narrow screen has no room for them side by side. */
    private static boolean stacked(int contentWidth) {
        return besideIcon(contentWidth) - SHOW_WIDTH - FOLLOW_WIDTH - 2 * GAP < WORDS_ROOM;
    }

    /** The width a row's words have. */
    private static int wordsRoom(int contentWidth) {
        return besideIcon(contentWidth) - FOLLOW_WIDTH - GAP - (stacked(contentWidth) ? 0 : SHOW_WIDTH + GAP);
    }

    private int rowHeight() {
        return stacked(contentWidth(MARGIN)) ? STACKED_ROW_HEIGHT : ROW_HEIGHT;
    }

    private int listTop() {
        return contentTop(MARGIN) + font.lineHeight + TITLE_GAP;
    }

    private int rowTop(int row) {
        return listTop() + (row - list.first()) * rowHeight();
    }

    private int rowsShown() {
        return Math.max(1, (noteTop() - GAP - listTop()) / rowHeight());
    }

    private int footTop() {
        return contentBottom(MARGIN) - BUTTON_HEIGHT;
    }

    private int noteTop() {
        return footTop() - GAP - note().size() * font.lineHeight;
    }

    /** The lines over the foot: why there can be no new one, or how to change one and take one of the crew's. */
    private List<String> note() {
        List<Component> lines = new ArrayList<>();
        adding.get().refusal().ifPresentOrElse(lines::add, () -> {
            if (entries().stream().anyMatch(row -> row.edit().isPresent())) {
                lines.add(Component.translatable("screen.deepcharter.waypoints.edit_hint"));
            }
            if (entries().stream().anyMatch(row -> row.keep().isPresent())) {
                lines.add(Component.translatable("screen.deepcharter.waypoints.keep_hint"));
            }
        });
        return lines.stream()
                .flatMap(line -> CrtText.wrap(font, line.getString(), contentWidth(MARGIN)).stream())
                .toList();
    }

    @Override
    protected void layout() {
        laid = now();
        list.beginLayout();
        List<WaypointRow> rows = entries();
        int bar = contentRight(MARGIN) - CrtTuning.current().scrollBarWidth();
        list.placeBar(bar, listTop(), listTop() + rowsShown() * rowHeight() - GAP);
        boolean stacked = stacked(contentWidth(MARGIN));
        int last = Math.min(rows.size(), list.first() + rowsShown());
        for (int row = list.first(); row < last; row++) {
            WaypointRow entry = rows.get(row);
            int top = rowTop(row);
            int followLeft = bar - GAP - FOLLOW_WIDTH;
            int buttonTop = stacked ? top : top + (ROW_HEIGHT - GAP - BUTTON_HEIGHT) / 2;
            entry.edit().ifPresent(edit -> addRenderableWidget(nameButton(entry, edit, top)));
            CrtButton show = new CrtButton(
                    stacked ? followLeft : followLeft - GAP - SHOW_WIDTH,
                    buttonTop,
                    stacked ? FOLLOW_WIDTH : SHOW_WIDTH,
                    BUTTON_HEIGHT,
                    Component.translatable("screen.deepcharter.waypoints." + (entry.shown() ? "hide" : "show")),
                    button -> entry.toggle().run());
            addRenderableWidget(show.narration(said(show.getMessage(), entry)));
            String label = entry.keep()
                    .map(keep -> keep.kept() ? "kept" : "keep")
                    .orElse(entry.followed() ? "followed" : "follow");
            CrtButton follow = new CrtButton(
                            followLeft,
                            stacked ? top + BUTTON_HEIGHT + 1 : buttonTop,
                            FOLLOW_WIDTH,
                            BUTTON_HEIGHT,
                            Component.translatable("screen.deepcharter.waypoints." + label),
                            button -> entry.keep()
                                    .map(WaypointRow.Keep::take)
                                    .orElse(entry.follow())
                                    .run())
                    .selected(entry.followed());
            follow.active = entry.keep().map(WaypointRow.Keep::active).orElse(true);
            addRenderableWidget(list.shown(follow.narration(said(follow.getMessage(), entry))));
        }
        Adding add = adding.get();
        CrtButton create = new CrtButton(
                contentLeft(MARGIN),
                footTop(),
                NEW_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.waypoints.new"),
                button -> add.add().accept(this));
        create.active = add.refusal().isEmpty();
        addRenderableWidget(create);
    }

    private CrtButton nameButton(WaypointRow entry, Consumer<Screen> edit, int top) {
        String name = cut(entry);
        return new CrtButton(
                        wordsLeft(),
                        top,
                        CrtText.width(font, name),
                        font.lineHeight + 1,
                        Component.literal(name),
                        button -> edit.accept(this))
                .link()
                .narration(entry.name());
    }

    private static Component said(Component label, WaypointRow entry) {
        return Component.literal(label.getString() + ", " + entry.name().getString());
    }

    private int wordsLeft() {
        return contentLeft(MARGIN) + MarkerLook.current().iconPixels() + GAP;
    }

    /**
     * The name of {@code entry} as it fits its row, with a shared one of the player's own marked. One of their own is
     * whole on its own screen. A crewmate's has none, so there the waypoint's name is cut and not whose it is.
     */
    private String cut(WaypointRow entry) {
        int room = wordsRoom(contentWidth(MARGIN));
        String whole = entry.name().getString();
        if (entry.shared()) {
            return yoursShared(CrtText.cut(font, whole, room - CrtText.width(font, yoursShared(""))));
        }
        if (entry.keep().isEmpty() || CrtText.width(font, whole) <= room) {
            return CrtText.cut(font, whole, room);
        }
        WaypointRow.Keep crews = entry.keep().get();
        String name = CrtText.cut(font, crews.waypoint(), room - CrtText.width(font, by("", crews.owner())));
        return by(name, crews.owner());
    }

    private static String yoursShared(String waypoint) {
        return Component.translatable("screen.deepcharter.waypoints.yours_shared", waypoint)
                .getString();
    }

    private static String by(String waypoint, String owner) {
        return Component.translatable("screen.deepcharter.waypoints.crews", waypoint, owner)
                .getString();
    }

    @Override
    public void tick() {
        super.tick();
        if (!now().equals(laid)) {
            rebuildWidgets();
        }
    }

    @Override
    protected Optional<ScrollList> scrolledList() {
        return Optional.of(list);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return list.mouseScrolled(scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (ScannerViewKeys.OPEN.matches(event)) {
            onClose();
            return true;
        }
        return list.keyPressed(event, this) || super.keyPressed(event);
    }

    @Override
    public void onClose() {
        Screen map = back.orElse(null);
        minecraft.gui.setScreen(map);
    }

    /** How a row's words, the widest {@code distance}, fit beside its switches. {@code contentWidth} is all it has. */
    // test-seam: the client test measures the row at the narrowest GUI, which the window need not have
    public static TextFit rowFit(Font font, Component name, Component distance, int contentWidth) {
        int room = wordsRoom(contentWidth);
        int widest = Math.max(CrtText.width(font, name.getString()), CrtText.width(font, distance.getString()));
        return new TextFit(widest - room, room + " px");
    }

    /** The content's width on a GUI {@code guiWidth} wide, as this screen lays it out. */
    // test-seam: the client test measures the row at the narrowest GUI
    public int contentWidthOn(int guiWidth) {
        return contentWidth(MARGIN) - width + guiWidth;
    }

    @Override
    public Component getNarrationMessage() {
        List<String> said = new ArrayList<>(List.of(super.getNarrationMessage().getString()));
        for (WaypointRow entry : entries()) {
            said.add(entry.name().getString() + ", " + whereabouts(entry).getString());
        }
        return list.narrate(Component.literal(String.join(". ", said)));
    }

    private static Component whereabouts(WaypointRow entry) {
        return entry.target()
                .map(PlaceMarker.Target::distance)
                .orElseGet(() -> Component.translatable("screen.deepcharter.waypoints.elsewhere"));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        CrtTuning tuning = CrtTuning.current();
        int left = contentLeft(MARGIN);
        CrtDraw.header(
                graphics,
                font,
                title.getString().toUpperCase(Locale.ROOT),
                left,
                contentTop(MARGIN),
                contentRight(MARGIN));
        List<WaypointRow> rows = entries();
        if (rows.isEmpty()) {
            int y = listTop();
            for (String line : CrtText.wrap(
                    font,
                    Component.translatable("screen.deepcharter.waypoints.empty").getString(),
                    contentWidth(MARGIN))) {
                CrtDraw.glowText(graphics, font, line, left, y, tuning.phosphorColor());
                y += font.lineHeight + tuning.lineSpacing();
            }
        }
        int half = MarkerLook.current().iconPixels() / 2;
        int last = Math.min(rows.size(), list.first() + rowsShown());
        for (int row = list.first(); row < last; row++) {
            WaypointRow entry = rows.get(row);
            int top = rowTop(row);
            // A hidden one is an outline in the dim colour, as well as its button saying so.
            PlaceMarker.icon(
                    graphics,
                    entry.shown() ? entry.shape() : PlaceMarker.hollow(entry.shape()),
                    left + half,
                    top + font.lineHeight / 2,
                    half,
                    entry.shown() ? entry.colour() : tuning.dimColor(),
                    0);
            if (entry.edit().isEmpty()) {
                CrtDraw.glowText(graphics, font, cut(entry), wordsLeft(), top, tuning.phosphorColor());
            }
            CrtDraw.glowText(
                    graphics,
                    font,
                    whereabouts(entry).getString(),
                    wordsLeft(),
                    top + font.lineHeight + 3,
                    tuning.phosphorColor());
        }
        int y = noteTop();
        for (String line : note()) {
            CrtDraw.glowText(graphics, font, line, left, y, tuning.phosphorColor());
            y += font.lineHeight;
        }
        foot(graphics, tuning);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    /** Beside the button at the foot: which rows are shown when there are more, else the keys that close the list. */
    private void foot(GuiGraphicsExtractor graphics, CrtTuning tuning) {
        String words = list.hint()
                .orElseGet(() -> Component.translatable(
                                back.isPresent()
                                        ? "screen.deepcharter.waypoints.hint_back"
                                        : "screen.deepcharter.waypoints.hint",
                                ScannerViewKeys.OPEN.getTranslatedKeyMessage())
                        .getString());
        CrtDraw.glowText(
                graphics,
                font,
                words,
                contentRight(MARGIN) - CrtText.width(font, words),
                footTop() + (BUTTON_HEIGHT - font.lineHeight) / 2,
                tuning.phosphorColor());
    }
}
