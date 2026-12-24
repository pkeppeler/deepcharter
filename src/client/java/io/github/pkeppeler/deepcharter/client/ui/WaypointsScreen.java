package io.github.pkeppeler.deepcharter.client.ui;

import io.github.pkeppeler.deepcharter.client.theme.MarkerLook;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/**
 * The waypoint list (#2262): one row for each {@link Waypoint} with its icon, name, how far across and down or up, and
 * a switch that shows or hides it. The key that opened it, or Esc, closes it.
 */
public final class WaypointsScreen extends CrtScreen {
    private static final int MARGIN = 24;
    private static final int ROW_HEIGHT = 26;
    private static final int BUTTON_WIDTH = 46;
    private static final int BUTTON_HEIGHT = 16;
    private static final int GAP = 6;
    private static final int TITLE_GAP = 14;

    private final Supplier<List<Waypoint>> entries;
    private final KeyMapping opener;
    /** Which rows are shown, as the buttons were laid out. */
    private List<Boolean> laid = List.of();

    public WaypointsScreen(Supplier<List<Waypoint>> entries, KeyMapping opener) {
        super(Component.translatable("screen.deepcharter.waypoints.title"));
        this.entries = entries;
        this.opener = opener;
    }

    private int rowTop(int row) {
        return contentTop(MARGIN) + font.lineHeight + TITLE_GAP + row * ROW_HEIGHT;
    }

    @Override
    protected void layout() {
        List<Waypoint> rows = entries.get();
        laid = rows.stream().map(Waypoint::shown).toList();
        for (int row = 0; row < rows.size(); row++) {
            Waypoint entry = rows.get(row);
            addRenderableWidget(new CrtButton(
                    contentRight(MARGIN) - BUTTON_WIDTH,
                    rowTop(row) + (ROW_HEIGHT - GAP - BUTTON_HEIGHT) / 2,
                    BUTTON_WIDTH,
                    BUTTON_HEIGHT,
                    Component.translatable("screen.deepcharter.waypoints." + (entry.shown() ? "hide" : "show")),
                    button -> entry.toggle().run()));
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (!entries.get().stream().map(Waypoint::shown).toList().equals(laid)) {
            rebuildWidgets();
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (opener.matches(event)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    /** How the widest words of {@code entry}'s row fit beside its switch on a screen {@code contentWidth} wide. */
    // test-seam: the client test measures the row at the narrowest GUI, which the window need not have
    public static TextFit rowFit(Font font, Component name, Component distance, int contentWidth) {
        int room = contentWidth - MarkerLook.current().iconPixels() - BUTTON_WIDTH - 2 * GAP;
        int widest = Math.max(font.width(name), font.width(distance));
        return new TextFit(widest - room, room + " px");
    }

    /** The content's width on a GUI {@code guiWidth} wide, as this screen lays it out. */
    // test-seam: the client test measures the row at the narrowest GUI
    public int contentWidthOn(int guiWidth) {
        return contentWidth(MARGIN) - width + guiWidth;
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
        List<Waypoint> rows = entries.get();
        if (rows.isEmpty()) {
            int y = rowTop(0);
            for (String line : CrtText.wrap(
                    font,
                    Component.translatable("screen.deepcharter.waypoints.empty").getString(),
                    contentWidth(MARGIN))) {
                CrtDraw.glowText(graphics, font, line, left, y, tuning.phosphorColor());
                y += font.lineHeight + tuning.lineSpacing();
            }
        }
        for (int row = 0; row < rows.size(); row++) {
            Waypoint entry = rows.get(row);
            int top = rowTop(row);
            int icon = MarkerLook.current().iconPixels();
            int half = icon / 2;
            for (int dy = -half; dy <= half; dy++) {
                for (int dx = -half; dx <= half; dx++) {
                    if (entry.shape().fills(dx, dy, half)) {
                        int x = left + half + dx;
                        int y = top + font.lineHeight / 2 + dy;
                        graphics.fill(x, y, x + 1, y + 1, entry.colour());
                    }
                }
            }
            int textLeft = left + icon + GAP;
            CrtDraw.glowText(graphics, font, entry.name().getString(), textLeft, top, tuning.phosphorColor());
            entry.target()
                    .ifPresent(target -> CrtDraw.glowText(
                            graphics,
                            font,
                            target.distance().getString(),
                            textLeft,
                            top + font.lineHeight + 1,
                            tuning.phosphorColor()));
        }
        CrtDraw.glowText(
                graphics,
                font,
                Component.translatable("screen.deepcharter.waypoints.hint", opener.getTranslatedKeyMessage())
                        .getString(),
                left,
                contentBottom(MARGIN) - font.lineHeight,
                tuning.phosphorColor());
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }
}
