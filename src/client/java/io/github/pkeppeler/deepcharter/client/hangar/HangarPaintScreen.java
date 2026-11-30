package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.PaintChip;
import io.github.pkeppeler.deepcharter.client.terminal.PodSwitch;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The hangar console's paint shop (#1601): the pod its switch names, the paint it wears, what a pick costs, and a
 * button for each {@link HullPaint} with a chip of its colour. A pod's first coat is free and every later one costs the
 * tuning's repaint price; the server decides every press and answers with a new view, which this screen takes in place.
 * BACK returns to the console's main screen.
 */
public final class HangarPaintScreen extends CrtScreen implements TerminalViewScreen {
    private static final int MARGIN = 24;
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 4;
    private static final int COLUMNS = 3;
    private static final int BACK_WIDTH = 56;

    /** One paint button and the paint whose chip it carries. */
    private record PaintButton(CrtButton button, HullPaint paint) {}

    private TerminalView view;
    private List<String> lines = List.of();
    private final List<PaintButton> paintButtons = new ArrayList<>();
    private final Typewriter typewriter;

    public HangarPaintScreen(TerminalView view) {
        super(Component.translatable("screen.deepcharter.hangar.paint"));
        this.view = view;
        this.typewriter = typewriter(Component.empty(), new TypewriterSound());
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

    @Override
    public Typewriter typewriter() {
        return typewriter;
    }

    @Override
    protected void layout() {
        paintButtons.clear();
        int left = contentLeft(MARGIN);
        PodSwitch.add(
                font,
                view,
                contentRight(MARGIN),
                contentTop(MARGIN),
                this::addRenderableWidget,
                this::addRenderableOnly);
        int closeY = contentBottom(MARGIN) - BUTTON_HEIGHT;
        addRenderableWidget(new CrtButton(
                left,
                closeY,
                BACK_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.hangar.paint.back"),
                button -> minecraft.gui.setScreen(new HangarScreen(view))));
        Optional<PodChoice.Option> pod =
                view.pods().current().filter(shown -> shown.paint().isPresent());
        lines = CrtText.wrap(font, status(pod), contentWidth(MARGIN));
        HullPaint[] paints = HullPaint.values();
        int rows = (paints.length + COLUMNS - 1) / COLUMNS;
        int buttonWidth = (contentWidth(MARGIN) - (COLUMNS - 1) * GAP) / COLUMNS;
        int top = closeY - GAP - rows * (BUTTON_HEIGHT + GAP);
        for (int i = 0; i < paints.length; i++) {
            HullPaint paint = paints[i];
            CrtButton button = new CrtButton(
                    left + (i % COLUMNS) * (buttonWidth + GAP),
                    top + (i / COLUMNS) * (BUTTON_HEIGHT + GAP),
                    buttonWidth,
                    BUTTON_HEIGHT,
                    Component.translatable(paint.nameKey()),
                    pressed -> paint(paint));
            boolean worn =
                    pod.flatMap(PodChoice.Option::paint).filter(paint::equals).isPresent();
            button.active = pod.isPresent() && !worn;
            button.selected(worn);
            addRenderableWidget(button);
            paintButtons.add(new PaintButton(button, paint));
        }
    }

    /** What the pod wears and what a pick costs, or how to bring a pod that can take paint. */
    private String status(Optional<PodChoice.Option> pod) {
        if (pod.isEmpty()) {
            return Component.translatable("screen.deepcharter.hangar.paint.no_pod")
                    .getString();
        }
        String wears = Component.translatable(
                        "screen.deepcharter.hangar.paint.wears",
                        pod.get().serial().toUpperCase(Locale.ROOT),
                        Component.translatable(pod.get().paint().orElseThrow().nameKey())
                                .getString()
                                .toUpperCase(Locale.ROOT))
                .getString();
        boolean free = view.feature(HangarView.class).map(HangarView::coatFree).orElse(false);
        String price = free
                ? Component.translatable("screen.deepcharter.hangar.paint.free").getString()
                : Component.translatable(
                                "screen.deepcharter.hangar.paint.price",
                                HangarTerminal.money(HangarTuning.DEFAULT.repaintPrice()))
                        .getString();
        return wears + " " + price;
    }

    private void paint(HullPaint paint) {
        CompoundTag args = new CompoundTag();
        args.putString(HangarTerminal.PAINT_KEY, paint.id());
        ClientPlayNetworking.send(new TerminalActionPayload(view.pos(), HangarTerminal.PAINT_POD, args));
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
        int y = contentTop(MARGIN) + font.lineHeight + 14;
        int lineHeight = font.lineHeight + tuning.lineSpacing();
        for (String line : lines) {
            CrtDraw.glowText(graphics, font, line, left, y, tuning.phosphorColor());
            y += lineHeight;
        }
        String account = ClientCharter.view()
                .map(charter -> Component.translatable("screen.deepcharter.terminal.account", charter.balance())
                        .getString())
                .orElse("");
        CrtDraw.glowText(graphics, font, account, left, y + GAP, tuning.phosphorColor());
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        // Each chip goes over its button's face, left of the centred name.
        for (PaintButton shown : paintButtons) {
            CrtButton button = shown.button();
            int text = CrtText.width(font, button.getMessage().getString());
            int x = button.getX() + (button.getWidth() - text) / 2 - PaintChip.width(font);
            int chipY = button.getY() + (button.getHeight() - PaintChip.size(font)) / 2;
            PaintChip.draw(graphics, font, shown.paint(), x, chipY);
        }
    }

    /** The paint buttons, in {@link HullPaint} order, for the layout and evidence tests. */
    // test-seam: the layout test checks each paint button fits its row and names its paint
    public List<CrtButton> paintButtons() {
        return paintButtons.stream().map(PaintButton::button).toList();
    }
}
