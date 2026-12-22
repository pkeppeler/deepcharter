package io.github.pkeppeler.deepcharter.client.pad;

import io.github.pkeppeler.deepcharter.charter.CharterView;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.pad.PadTerminals;
import io.github.pkeppeler.deepcharter.pad.PadTuning;
import io.github.pkeppeler.deepcharter.pad.PadView;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * Where the pads go from here and what each trip costs: the Hoist House's own screen, which also sells plates, and the
 * page the fuel pump's PADS button opens, so that a pilot presses it from the seat.
 */
public final class PadScreen extends CrtScreen implements TerminalViewScreen {
    private static final int MARGIN = 24;
    private static final int BUTTON_HEIGHT = 18;
    private static final int CLOSE_WIDTH = 100;
    private static final int BUY_WIDTH = 140;
    private static final int GAP = 4;

    private TerminalView view;
    private final Typewriter typewriter;
    private final List<CrtButton> buttons = new ArrayList<>();

    public PadScreen(TerminalView view) {
        super(Component.translatable("screen.deepcharter.pad.title"));
        this.view = view;
        this.typewriter = typewriter(Component.translatable("screen.deepcharter.pad.fare"), new TypewriterSound());
    }

    private TerminalType type() {
        return TerminalTypes.get(view.type())
                .orElseThrow(() -> new IllegalStateException("unknown terminal type " + view.type()));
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

    private List<PadView.Destination> destinations() {
        return view.feature(PadView.class).map(PadView::destinations).orElse(List.of());
    }

    /** The words on the button that goes to {@code destination}. */
    public static Component label(PadView.Destination destination) {
        long fare = destination.fare();
        if (destination.town()) {
            return Component.translatable("screen.deepcharter.pad.go_town", Money.format(fare));
        }
        return destination.name().isEmpty()
                ? Component.translatable("screen.deepcharter.pad.go_outpost", destination.layer(), Money.format(fare))
                : Component.translatable(
                        "screen.deepcharter.pad.go_shared",
                        destination.layer(),
                        destination.name(),
                        Money.format(fare));
    }

    /** The buttons of the destinations, for a test that presses one. */
    // test-seam: PadClientTest presses a destination by its place in the list
    public List<CrtButton> destinationButtons() {
        return List.copyOf(buttons);
    }

    @Override
    protected void layout() {
        buttons.clear();
        int closeY = contentBottom(MARGIN) - BUTTON_HEIGHT;
        addRenderableWidget(new CrtButton(
                contentLeft(MARGIN),
                closeY,
                CLOSE_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.terminal.close"),
                button -> onClose()));
        if (type().equals(PadRegistry.HOIST_HOUSE)) {
            addRenderableWidget(new CrtButton(
                            contentRight(MARGIN) - BUY_WIDTH,
                            closeY,
                            BUY_WIDTH,
                            BUTTON_HEIGHT,
                            Component.translatable(
                                    "screen.deepcharter.pad.buy", Money.format(PadTuning.DEFAULT.platePrice())),
                            button -> ClientPlayNetworking.send(
                                    new TerminalActionPayload(view.pos(), PadTerminals.BUY_PLATE, new CompoundTag())))
                    .about(TerminalWares.about(PadRegistry.HOIST_HOUSE, PadTerminals.BUY_PLATE.getPath())));
        }
        List<PadView.Destination> destinations = destinations();
        int top = listTop();
        int rows = Math.max(1, (closeY - GAP - top) / (BUTTON_HEIGHT + GAP));
        // One column while the list fits it, so a shared charter's long name has the whole width.
        int columns = destinations.size() > rows ? 2 : 1;
        int columnWidth = (contentWidth(MARGIN) - (columns - 1) * GAP) / columns;
        int shown = Math.min(destinations.size(), rows * columns);
        for (int i = 0; i < shown; i++) {
            PadView.Destination destination = destinations.get(i);
            buttons.add(addRenderableWidget(new CrtButton(
                    contentLeft(MARGIN) + (i % columns) * (columnWidth + GAP),
                    top + (i / columns) * (BUTTON_HEIGHT + GAP),
                    columnWidth,
                    BUTTON_HEIGHT,
                    label(destination),
                    button -> go(destination))));
        }
    }

    /** Below the header, the two lines of the intro and the account. */
    private int listTop() {
        return contentTop(MARGIN)
                + font.lineHeight
                + 14
                + 3 * (font.lineHeight + CrtTuning.current().lineSpacing())
                + GAP;
    }

    private void go(PadView.Destination destination) {
        CompoundTag args = new CompoundTag();
        args.putInt(PadTerminals.LAYER_KEY, destination.layer());
        args.putString(PadTerminals.OWNER_KEY, destination.owner().toString());
        ClientPlayNetworking.send(new TerminalActionPayload(view.pos(), PadTerminals.SEND, args));
        onClose();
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
        int below = drawTypewriter(
                graphics,
                typewriter,
                contentLeft(MARGIN),
                contentTop(MARGIN) + font.lineHeight + 14,
                contentWidth(MARGIN));
        String account = ClientCharter.view()
                .map(CharterView::balance)
                .map(balance -> Component.translatable("screen.deepcharter.terminal.account", Money.format(balance))
                        .getString())
                .orElse("");
        CrtDraw.glowText(graphics, font, account, contentLeft(MARGIN), below + GAP, tuning.phosphorColor());
        if (destinations().isEmpty()) {
            drawWrapped(graphics, Component.translatable("screen.deepcharter.pad.empty"), listTop());
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void drawWrapped(GuiGraphicsExtractor graphics, Component line, int y) {
        for (String part : CrtText.wrap(font, line.getString(), contentWidth(MARGIN))) {
            CrtDraw.glowText(
                    graphics,
                    font,
                    part,
                    contentLeft(MARGIN),
                    y,
                    CrtTuning.current().phosphorColor());
            y += font.lineHeight + CrtTuning.current().lineSpacing();
        }
    }
}
