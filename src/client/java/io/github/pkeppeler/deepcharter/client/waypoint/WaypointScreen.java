package io.github.pkeppeler.deepcharter.client.waypoint;

import io.github.pkeppeler.deepcharter.client.theme.MarkerLook;
import io.github.pkeppeler.deepcharter.client.theme.WaypointLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTextField;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.layer.Altimeter;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Add;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Change;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Remove;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Stream;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * One waypoint of the player's own (#2289): its name, its icon and how deep it lies. It places a new one, or changes or
 * removes one they have. The name is selected when it opens, so a player types over it, and Enter saves.
 */
public final class WaypointScreen extends CrtScreen {
    private static final int MARGIN = 24;
    private static final int TITLE_GAP = 12;
    private static final int GAP = 6;
    private static final int BUTTON_HEIGHT = 16;
    private static final int BUTTON_WIDTH = 62;
    private static final int MARK_HEIGHT = 18;
    private static final int MARK_GAP = 3;

    private static final String SHARED = "shared";

    private final OptionalInt id;
    private final Waypoint.Spot spot;
    private final Screen back;
    private String name;
    private WaypointMark mark;
    /** Whether REMOVE was pressed once: the second press does it. */
    private boolean removing;

    private @Nullable CrtButton save;
    /** Whether the screen has been laid out once. */
    private boolean opened;
    /** The labels of the switches as they were laid out. */
    private List<String> switches = List.of();

    private WaypointScreen(
            String title, OptionalInt id, String name, WaypointMark mark, Waypoint.Spot spot, Screen back) {
        super(Component.translatable("screen.deepcharter.waypoint." + title));
        this.id = id;
        this.name = name;
        this.mark = mark;
        this.spot = spot;
        this.back = back;
    }

    /** For a new one at {@code spot}, which the server will number {@code number}. Closes to {@code back}. */
    public WaypointScreen(int number, Waypoint.Spot spot, Screen back) {
        this(
                "new",
                OptionalInt.empty(),
                Component.translatable("screen.deepcharter.waypoint.name", number)
                        .getString(),
                WaypointMark.values()[Math.floorMod(number - 1, WaypointMark.values().length)],
                spot,
                back);
    }

    /** To change or remove {@code waypoint}. Closes to {@code back}. */
    public WaypointScreen(Waypoint waypoint, Screen back) {
        this("edit", OptionalInt.of(waypoint.id()), waypoint.name(), waypoint.mark(), waypoint.spot(), back);
    }

    /** The icon it has now, saved or not. */
    // test-seam: the client test reads which waypoint the screen opened with
    public WaypointMark mark() {
        return mark;
    }

    /** Takes {@code picked} for its icon, as a press on its button does. */
    // test-seam: the buttons of the icons have no words for the client test to find them by
    public void pick(WaypointMark picked) {
        mark = picked;
        rebuildWidgets();
    }

    private int fieldTop() {
        return contentTop(MARGIN) + font.lineHeight + TITLE_GAP + CrtTextField.FRAME;
    }

    private int marksTop() {
        return fieldTop() + font.lineHeight + CrtTextField.FRAME + GAP;
    }

    private int buttonsTop() {
        return contentBottom(MARGIN) - BUTTON_HEIGHT;
    }

    private int markWidth() {
        int marks = WaypointMark.values().length;
        return (contentWidth(MARGIN) - (marks - 1) * MARK_GAP) / marks;
    }

    private int markLeft(WaypointMark of) {
        return contentLeft(MARGIN) + of.ordinal() * (markWidth() + MARK_GAP);
    }

    @Override
    protected void layout() {
        int left = contentLeft(MARGIN);
        CrtTextField field = new CrtTextField(
                font,
                left + CrtTextField.FRAME,
                fieldTop(),
                contentWidth(MARGIN) - 2 * CrtTextField.FRAME,
                font.lineHeight,
                Component.translatable("screen.deepcharter.waypoint.hint"));
        field.setMaxLength(Waypoint.MAX_NAME);
        field.setValue(name);
        field.moveCursorToEnd(false);
        if (!opened) {
            // Only then: a click on an icon lays the screen out again, and what was typed is not to be typed over.
            opened = true;
            field.setHighlightPos(0);
        }
        field.setResponder(typed -> {
            name = typed;
            refresh();
        });
        addRenderableWidget(field);
        setFocused(field);
        for (WaypointMark each : WaypointMark.values()) {
            CrtButton button = new CrtButton(
                            markLeft(each),
                            marksTop(),
                            markWidth(),
                            MARK_HEIGHT,
                            Component.empty(),
                            pressed -> pick(each))
                    .marked(each == mark);
            addRenderableWidget(button.narration(
                    Component.translatable("screen.deepcharter.waypoint.mark." + each.getSerializedName())));
        }
        CrtButton saves = new CrtButton(
                left,
                buttonsTop(),
                BUTTON_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.waypoint.save"),
                pressed -> save());
        save = saves;
        addRenderableWidget(saves);
        addRenderableWidget(new CrtButton(
                left + BUTTON_WIDTH + GAP,
                buttonsTop(),
                BUTTON_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.waypoint.cancel"),
                pressed -> onClose()));
        if (id.isPresent()) {
            addRenderableWidget(new CrtButton(
                    contentRight(MARGIN) - BUTTON_WIDTH,
                    buttonsTop(),
                    BUTTON_WIDTH,
                    BUTTON_HEIGHT,
                    Component.translatable("screen.deepcharter.waypoint." + (removing ? "sure" : "remove")),
                    pressed -> remove()));
        }
        switches = switches();
        id.ifPresent(own -> {
            addSwitch(0, () -> ClientWaypoints.toggle(minecraft, own));
            addSwitch(1, () -> ClientWaypoints.follow(minecraft, own));
            addSwitch(2, () -> ClientWaypoints.share(own));
        });
        refresh();
    }

    /**
     * What the switches say for this waypoint now: the list's two, hide or show and track, and on a charter whether it
     * is shared with the crew; none for a new one.
     */
    private List<String> switches() {
        return id.isEmpty()
                ? List.of()
                : ClientWaypoints.find(minecraft, id.getAsInt())
                        .map(now -> Stream.of(
                                        Stream.of(now.shown() ? "hide" : "show"),
                                        Stream.of(
                                                ClientWaypoints.isFollowed(minecraft, now.id())
                                                        ? "followed"
                                                        : "follow"),
                                        Stream.of(ClientCrewWaypoints.isShared(now.id()) ? SHARED : "share")
                                                .filter(any -> ClientWaypoints.hasCrew()))
                                .flatMap(label -> label)
                                .toList())
                        .orElse(List.of());
    }

    private void addSwitch(int index, Runnable press) {
        if (index < switches.size()) {
            addRenderableWidget(new CrtButton(
                            contentLeft(MARGIN) + index * (BUTTON_WIDTH + GAP),
                            switchesTop(),
                            BUTTON_WIDTH,
                            BUTTON_HEIGHT,
                            Component.translatable("screen.deepcharter.waypoints." + switches.get(index)),
                            pressed -> press.run())
                    .selected(index > 0 && List.of("followed", SHARED).contains(switches.get(index))));
        }
    }

    private int switchesTop() {
        return marksTop() + MARK_HEIGHT + GAP + font.lineHeight + GAP;
    }

    private void refresh() {
        if (save != null) {
            save.active = refusal().isEmpty();
        }
    }

    /** Why it cannot be saved; empty when it can. */
    private Optional<Component> refusal() {
        if (Waypoint.clean(name).isEmpty()) {
            return Optional.of(Component.translatable("screen.deepcharter.waypoint.nameless"));
        }
        return id.isPresent() ? Optional.empty() : ClientWaypoints.refusal(minecraft);
    }

    private void save() {
        if (refusal().isPresent()) {
            return;
        }
        String clean = Waypoint.clean(name);
        ClientWaypoints.ask(id.isPresent() ? new Change(id.getAsInt(), clean, mark) : new Add(clean, mark, spot));
        onClose();
    }

    private void remove() {
        if (removing) {
            ClientWaypoints.ask(new Remove(id.orElseThrow()));
            onClose();
        } else {
            removing = true;
            rebuildWidgets();
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (!switches().equals(switches)) {
            rebuildWidgets();
        }
        refresh();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isConfirmation() && getFocused() instanceof CrtTextField) {
            save();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(back);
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
        int y = marksTop() + MARK_HEIGHT + GAP;
        Component depth = Component.translatable("screen.deepcharter.waypoint.depth", Altimeter.number(spot.depth()));
        CrtDraw.glowText(graphics, font, depth.getString(), left, y, tuning.phosphorColor());
        y = id.isPresent() ? switchesTop() + BUTTON_HEIGHT + GAP : switchesTop();
        List<String> why = refusal()
                .map(line -> CrtText.wrap(font, line.getString(), contentWidth(MARGIN)))
                .orElse(List.of());
        for (String line : why) {
            CrtDraw.glowText(graphics, font, line, left, y, tuning.refusalColor());
            y += font.lineHeight;
        }
        if (why.isEmpty() && switches.contains(SHARED)) {
            // Only while it is: that is when a player asks who sees it.
            String who = Component.translatable("screen.deepcharter.waypoint.shared_note")
                    .getString();
            for (String line : CrtText.wrap(font, who, contentWidth(MARGIN))) {
                CrtDraw.glowText(graphics, font, line, left, y, tuning.phosphorColor());
                y += font.lineHeight;
            }
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        // Over the buttons' faces, which the class before drew.
        int half = MarkerLook.current().iconPixels() / 2;
        for (WaypointMark each : WaypointMark.values()) {
            PlaceMarker.icon(
                    graphics,
                    MarkShapes.of(each),
                    markLeft(each) + markWidth() / 2,
                    marksTop() + MARK_HEIGHT / 2,
                    half - 1,
                    WaypointLook.current().color(each),
                    MarkerLook.current().frameColor());
        }
    }
}
