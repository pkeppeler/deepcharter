package io.github.pkeppeler.deepcharter.client.outpost;

import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.outpost.IncidentReportPayload;
import io.github.pkeppeler.deepcharter.outpost.IncidentReportPayload.Line;
import io.github.pkeppeler.deepcharter.outpost.VisitCause;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.jspecify.annotations.Nullable;

/**
 * The incident report of an outpost: what visits did while nobody was near, typed out when a member opens its terminal on return. It
 * decides nothing. FILED closes it and goes back to the screen it opened over, the terminal's.
 */
public final class IncidentReportScreen extends CrtScreen {
    private static final int MARGIN = 24;
    private static final int BUTTON_WIDTH = 70;
    private static final int BUTTON_HEIGHT = 16;
    private static final int BODY_GAP = 14;

    private final Typewriter body;
    private final @Nullable Screen previous;

    /** Shows {@code report}; FILED returns to {@code previous}, the screen this one opened over (none when it opened over the game). */
    public IncidentReportScreen(IncidentReportPayload report, @Nullable Screen previous) {
        super(Component.translatable("screen.deepcharter.incident_report.title", report.outpost()));
        this.previous = previous;
        this.body = typewriter(bodyOf(report), new TypewriterSound());
    }

    /** What the report says, one line each: the visits, why they came, what was taken or lost, and the heaps, or that nothing was lost. */
    private static Component bodyOf(IncidentReportPayload report) {
        List<Component> lines = new ArrayList<>();
        lines.add(counted("visits", report.visits()));
        for (VisitCause cause : report.causes()) {
            lines.add(Component.translatable("screen.deepcharter.incident_report." + cause.getSerializedName()));
        }
        for (Line line : report.lines()) {
            lines.add(Component.translatable(
                    "screen.deepcharter.incident_report." + line.kind().name().toLowerCase(Locale.ROOT),
                    line.count(),
                    nameOf(line)));
        }
        if (report.more() > 0) {
            lines.add(counted("more", report.more()));
        }
        if (report.heaps() > 0) {
            lines.add(Component.translatable("screen.deepcharter.incident_report.heap", report.heaps()));
        }
        if (report.lines().isEmpty() && report.heaps() == 0) {
            lines.add(Component.translatable("screen.deepcharter.incident_report.none"));
        }
        Component joined = Component.empty();
        for (int i = 0; i < lines.size(); i++) {
            joined = joined.copy()
                    .append(i == 0 ? Component.empty() : Component.literal("\n"))
                    .append(lines.get(i));
        }
        return joined;
    }

    /** The report's line {@code name} for {@code count} of them, in its own words for one. */
    private static Component counted(String name, int count) {
        String key = "screen.deepcharter.incident_report." + name;
        return count == 1 ? Component.translatable(key + ".one") : Component.translatable(key, count);
    }

    private static Component nameOf(Line line) {
        return BuiltInRegistries.ITEM
                .getOptional(line.item())
                .<Component>map(item -> new ItemStack(item).getHoverName())
                // A block with no item of its own (fire) is counted by the block.
                .or(() -> BuiltInRegistries.BLOCK.getOptional(line.item()).map(Block::getName))
                .orElseGet(() -> Component.literal(line.item().toString()));
    }

    /** Where the report's first line is drawn, under the header. */
    private int bodyTop() {
        return contentTop(MARGIN) + font.lineHeight + BODY_GAP;
    }

    private int filedTop() {
        return contentBottom(MARGIN) - BUTTON_HEIGHT;
    }

    /**
     * How the line of {@code key} fits the width it has: the title across the content and FILED in its button; a line
     * of the body wraps. The screen must be the open one, so that it measures in the font and the frame it draws in.
     */
    // test-seam: the lang-fit gate (#2167) measures the report's lines against the room the screen lays out
    public TextFit widthFit(String key) {
        String room = "a report " + contentWidth(MARGIN) + " px wide";
        return switch (key) {
            case "screen.deepcharter.incident_report.title" ->
                new TextFit(
                        CrtText.width(font, title.getString().toUpperCase(Locale.ROOT)) - contentWidth(MARGIN), room);
            case "screen.deepcharter.incident_report.filed" ->
                new TextFit(
                        CrtText.width(font, Component.translatable(key).getString())
                                - CrtButton.labelRoom(BUTTON_WIDTH),
                        room);
            default -> TextFit.NOT_DRAWN;
        };
    }

    /** How far this report's text reaches past the top of FILED. */
    // test-seam: the lang-fit gate (#2167) measures the report at its longest against the room the screen lays out
    public TextFit depthFit() {
        int lines = CrtText.wrap(font, body.text(), contentWidth(MARGIN)).size();
        int bottom = bodyTop() + lines * (font.lineHeight + CrtTuning.current().lineSpacing());
        return new TextFit(
                bottom - filedTop(),
                "a report " + contentWidth(MARGIN) + " px wide whose text ends above FILED at y " + filedTop());
    }

    @Override
    protected void layout() {
        // lang-fit: incident_report
        addRenderableWidget(new CrtButton(
                contentLeft(MARGIN),
                filedTop(),
                BUTTON_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.incident_report.filed"),
                button -> onClose()));
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(previous);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        CrtDraw.header(
                graphics,
                font,
                title.getString().toUpperCase(Locale.ROOT),
                contentLeft(MARGIN),
                contentTop(MARGIN),
                contentRight(MARGIN));
        drawTypewriter(graphics, body, contentLeft(MARGIN), bodyTop(), contentWidth(MARGIN));
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }
}
