package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.client.charter.AccountText;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.PodSwitch;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.theme.PodPaintLook;
import io.github.pkeppeler.deepcharter.client.ui.AboutTip;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.market.Money;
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

    private TerminalView view;
    private List<String> lines = List.of();
    /** Where the account line was last drawn, which a tip must not cover. */
    private int accountY;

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
        int left = contentLeft(MARGIN);
        PodSwitch.add(
                font,
                view,
                title.getString().toUpperCase(Locale.ROOT),
                contentLeft(MARGIN),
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
        HangarView.PaintOffer offer = offer();
        Optional<PodChoice.Option> pod = view.pods().current();
        lines = CrtText.wrap(font, status(offer, pod), contentWidth(MARGIN));
        boolean takesPaint = offer == HangarView.PaintOffer.FREE || offer == HangarView.PaintOffer.REPAINT;
        PodPaintLook look = PodPaintLook.current();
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
                            Component.literal(paintName(paint)),
                            pressed -> paint(paint))
                    .swatch(look.colorOf(paint), look.swatchBorderColor());
            boolean worn = takesPaint
                    && pod.flatMap(PodChoice.Option::paint)
                            .filter(paint::equals)
                            .isPresent();
            button.active = takesPaint && !worn;
            button.selected(worn);
            if (takesPaint) {
                // A repaint spends on one click, so the row names the pod, the paint and the price before the press.
                String serial = pod.orElseThrow().serial().toUpperCase(Locale.ROOT);
                Component name = Component.translatable(paint.nameKey());
                button.about(
                        worn
                                ? Component.translatable("screen.deepcharter.hangar.paint.about_worn", serial, name)
                                : offer == HangarView.PaintOffer.FREE
                                        ? Component.translatable(
                                                "screen.deepcharter.hangar.paint.about_free", serial, name)
                                        : Component.translatable(
                                                "screen.deepcharter.hangar.paint.about_price",
                                                serial,
                                                name,
                                                Money.format(HangarTuning.DEFAULT.repaintPrice())));
            }
            addRenderableWidget(button);
        }
    }

    private HangarView.PaintOffer offer() {
        return view.feature(HangarView.class).map(HangarView::paint).orElse(HangarView.PaintOffer.NO_POD);
    }

    private static String paintName(HullPaint paint) {
        return Component.translatable(paint.nameKey()).getString().toUpperCase(Locale.ROOT);
    }

    /** What the pod wears and what a pick costs, or why the pod the console serves takes no paint. */
    private String status(HangarView.PaintOffer offer, Optional<PodChoice.Option> pod) {
        String serial =
                pod.map(shown -> shown.serial().toUpperCase(Locale.ROOT)).orElse("");
        return switch (offer) {
            case NO_POD ->
                Component.translatable("screen.deepcharter.hangar.paint.no_pod").getString();
            case UNREGISTERED ->
                Component.translatable("screen.deepcharter.hangar.paint.unregistered")
                        .getString();
            case WRECK ->
                Component.translatable("screen.deepcharter.hangar.paint.wreck", serial)
                        .getString();
            case UNREADABLE ->
                Component.translatable("screen.deepcharter.hangar.paint.unreadable", serial)
                        .getString();
            case FREE, REPAINT -> {
                String wears = Component.translatable(
                                "screen.deepcharter.hangar.paint.wears",
                                serial,
                                pod.flatMap(PodChoice.Option::paint)
                                        .map(HangarPaintScreen::paintName)
                                        .orElse(""))
                        .getString();
                String price = offer == HangarView.PaintOffer.FREE
                        ? Component.translatable("screen.deepcharter.hangar.paint.free")
                                .getString()
                        : Component.translatable(
                                        "screen.deepcharter.hangar.paint.price",
                                        Money.format(HangarTuning.DEFAULT.repaintPrice()))
                                .getString();
                yield wears + " " + price;
            }
        };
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
                PodSwitch.title(
                        font,
                        view,
                        title.getString().toUpperCase(Locale.ROOT),
                        contentLeft(MARGIN),
                        contentRight(MARGIN)),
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
                .map(charter -> Component.translatable(
                                "screen.deepcharter.terminal.account", Money.format(charter.balance()))
                        .getString())
                .orElse("");
        CrtDraw.glowText(graphics, font, account, left, y + GAP, tuning.phosphorColor());
        accountY = y + GAP;
        AccountText.debtLine()
                .ifPresent(debt -> CrtDraw.glowText(
                        graphics, font, debt.getString(), left, accountY + lineHeight, tuning.phosphorColor()));
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        AboutTip.draw(graphics, font, this, tipBounds(), tipReadouts(), Optional.of(tipSpare()), mouseX, mouseY);
    }

    /** The content area, which a paint's tip stays inside. */
    public AboutTip.Bounds tipBounds() {
        int introY = contentTop(MARGIN) + font.lineHeight + 14;
        return new AboutTip.Bounds(
                contentLeft(MARGIN),
                contentTop(MARGIN),
                contentRight(MARGIN),
                contentBottom(MARGIN),
                introY,
                introY + lines.size() * (font.lineHeight + CrtTuning.current().lineSpacing()));
    }

    /** The empty strip beside BACK, where a tip may go, and BACK itself, which it stays off where it can. */
    public AboutTip.Spare tipSpare() {
        int closeY = contentBottom(MARGIN) - BUTTON_HEIGHT;
        int left = contentLeft(MARGIN) + BACK_WIDTH + GAP;
        return new AboutTip.Spare(
                new AboutTip.Rect(left, closeY, contentRight(MARGIN) - left, BUTTON_HEIGHT),
                new AboutTip.Rect(contentLeft(MARGIN), closeY, BACK_WIDTH, BUTTON_HEIGHT));
    }

    /** The readouts a tip must not cover: the status lines and the account. */
    public List<AboutTip.Rect> tipReadouts() {
        List<AboutTip.Rect> readouts = new ArrayList<>();
        int y = contentTop(MARGIN) + font.lineHeight + 14;
        for (String line : lines) {
            readouts.add(AboutTip.Rect.ofText(font, line, contentLeft(MARGIN), y));
            y += font.lineHeight + CrtTuning.current().lineSpacing();
        }
        readouts.add(new AboutTip.Rect(contentLeft(MARGIN), accountY, contentWidth(MARGIN), font.lineHeight));
        AccountText.debtLine()
                .ifPresent(debt -> readouts.add(new AboutTip.Rect(
                        contentLeft(MARGIN),
                        accountY + font.lineHeight + CrtTuning.current().lineSpacing(),
                        contentWidth(MARGIN),
                        font.lineHeight)));
        return readouts;
    }
}
