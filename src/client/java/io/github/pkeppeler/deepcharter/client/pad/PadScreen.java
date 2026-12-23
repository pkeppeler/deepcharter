package io.github.pkeppeler.deepcharter.client.pad;

import io.github.pkeppeler.deepcharter.charter.CharterView;
import io.github.pkeppeler.deepcharter.client.charter.AccountText;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalNoticeLine;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.AboutTip;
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
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * Where the pads go from here and what each trip costs: the Hoist House's own screen, which also sells plates, and the
 * page the fuel pump's PADS button opens, so that a pilot presses it from the seat. A row the server would refuse is
 * greyed and says why; a refused press leaves the page open; a press that starts the count closes it.
 */
public final class PadScreen extends CrtScreen implements TerminalViewScreen {
    private static final int MARGIN = 24;
    private static final int BUTTON_HEIGHT = 18;
    private static final int CLOSE_WIDTH = 80;
    private static final int BUY_WIDTH = 124;
    private static final int GAP = 4;
    /** Rows of the header: the intro's two lines, the account, who goes and why nobody can. */
    private static final int HEAD_LINES = 5;

    private TerminalView view;
    /** The notices the page was opened with: a press's refusal is this page's alone, and may soon be untrue. */
    private final List<Component> openedWith;

    private final Typewriter typewriter;
    private final List<CrtButton> buttons = new ArrayList<>();
    private int page;

    public PadScreen(TerminalView view) {
        super(Component.translatable("screen.deepcharter.pad.title"));
        this.view = view;
        this.openedWith = view.notices();
        this.typewriter = typewriter(Component.translatable("screen.deepcharter.pad.fare"), new TypewriterSound());
    }

    /** True on the Hoist House's own terminal, false on the page a fuel pump opened. */
    private boolean atDesk() {
        return view.type().equals(PadRegistry.HOIST_HOUSE.id());
    }

    /** Why nobody can go from here, or empty. */
    private Optional<Component> blockedLine() {
        return pads().flatMap(PadView::blocked).map(key -> Component.translatable("message.deepcharter.pad." + key));
    }

    /** Why the desk sells no plate, or empty. */
    private Optional<Component> deskLine() {
        return pads().flatMap(PadView::desk).map(key -> Component.translatable("message.deepcharter.pad.desk." + key));
    }

    @Override
    public boolean accepts(TerminalView other) {
        return view.pos().equals(other.pos()) && view.type().equals(other.type());
    }

    @Override
    public void update(TerminalView newer) {
        view = newer;
        if (pads().map(PadView::departing).orElse(false)) {
            minecraft.gui.setScreen(null);
            return;
        }
        rebuildWidgets();
    }

    @Override
    public Typewriter typewriter() {
        return typewriter;
    }

    private Optional<PadView> pads() {
        return view.feature(PadView.class);
    }

    private List<PadView.Destination> destinations() {
        return pads().map(PadView::destinations).orElse(List.of());
    }

    /** The words on the button that goes to {@code destination}. */
    private static Component label(PadView.Destination destination) {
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

    /** Why the button to {@code destination} is greyed, or empty when it is not. */
    private Optional<Component> greyed(PadView.Destination destination) {
        Optional<Component> blocked = blockedLine();
        if (blocked.isPresent()) {
            return blocked;
        }
        return destination.tooDear()
                ? Optional.of(Component.translatable(
                        "message.deepcharter.pad.cannot_pay_fare", Money.format(destination.fare())))
                : Optional.empty();
    }

    /** The buttons of the destinations on this page, for a test that presses one. */
    // test-seam: PadClientTest and the pad-trip scenario press a destination by its place in the list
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
                button -> close()));
        if (atDesk()) {
            Optional<Component> why = deskLine();
            CrtButton buy = addRenderableWidget(new CrtButton(
                    contentRight(MARGIN) - BUY_WIDTH,
                    closeY,
                    BUY_WIDTH,
                    BUTTON_HEIGHT,
                    Component.translatable("screen.deepcharter.pad.buy", Money.format(PadTuning.DEFAULT.platePrice())),
                    button -> ClientPlayNetworking.send(
                            new TerminalActionPayload(view.pos(), PadTerminals.BUY_PLATE, new CompoundTag()))));
            buy.about(why.orElseGet(
                    () -> TerminalWares.about(PadRegistry.HOIST_HOUSE, PadTerminals.BUY_PLATE.getPath())));
            buy.active = why.isEmpty();
        }
        List<PadView.Destination> destinations = destinations();
        int top = listTop();
        int rows = Math.max(1, (closeY - GAP - top) / (BUTTON_HEIGHT + GAP));
        // One column while the list fits, then two, then pages. A shared charter's long name keeps the whole width.
        int half = (contentWidth(MARGIN) - GAP) / 2;
        boolean narrow = destinations.stream().allMatch(found -> font.width(label(found)) <= half - 2 * GAP);
        int columns = destinations.size() > rows && narrow ? 2 : 1;
        int perPage = rows * columns;
        int pages = Math.max(1, Math.ceilDiv(destinations.size(), perPage));
        page = Math.min(page, pages - 1);
        if (pages > 1) {
            addRenderableWidget(new CrtButton(
                    contentLeft(MARGIN) + CLOSE_WIDTH + GAP,
                    closeY,
                    contentWidth(MARGIN) - CLOSE_WIDTH - GAP - (atDesk() ? BUY_WIDTH + GAP : 0),
                    BUTTON_HEIGHT,
                    Component.translatable("screen.deepcharter.pad.more", page + 1, pages),
                    button -> {
                        page = (page + 1) % pages;
                        rebuildWidgets();
                    }));
        }
        int columnWidth = (contentWidth(MARGIN) - (columns - 1) * GAP) / columns;
        for (int i = 0; i < perPage && page * perPage + i < destinations.size(); i++) {
            PadView.Destination destination = destinations.get(page * perPage + i);
            CrtButton row = addRenderableWidget(new CrtButton(
                    contentLeft(MARGIN) + (i % columns) * (columnWidth + GAP),
                    top + (i / columns) * (BUTTON_HEIGHT + GAP),
                    columnWidth,
                    BUTTON_HEIGHT,
                    label(destination),
                    button -> go(destination)));
            Optional<Component> why = greyed(destination);
            why.ifPresent(row::about);
            row.active = why.isEmpty();
            buttons.add(row);
        }
    }

    /** The room the view's notices take under the header, a refused press's reason among them. */
    private int noticeHeight() {
        return TerminalNoticeLine.height(font, view, contentWidth(MARGIN));
    }

    /** Below the header and its lines. */
    private int listTop() {
        return contentTop(MARGIN)
                + font.lineHeight
                + 14
                + noticeHeight()
                + (HEAD_LINES + (AccountText.debtLine().isPresent() ? 1 : 0))
                        * (font.lineHeight + CrtTuning.current().lineSpacing())
                + GAP;
    }

    private void close() {
        if (atDesk()) {
            onClose();
        } else {
            // Back to the pump, built from the newest view.
            minecraft.gui.setScreen(new FuelPumpScreen(
                    new TerminalView(view.pos(), view.type(), view.feature(), openedWith, view.pods())));
        }
    }

    private void go(PadView.Destination destination) {
        CompoundTag args = new CompoundTag();
        args.putInt(PadTerminals.LAYER_KEY, destination.layer());
        args.putString(PadTerminals.OWNER_KEY, destination.owner().toString());
        args.putLong(PadTerminals.FARE_KEY, destination.fare());
        ClientPlayNetworking.send(new TerminalActionPayload(view.pos(), PadTerminals.SEND, args));
    }

    /** Who would go: the person alone, or the pod by its serial and those aboard besides. */
    private Component who() {
        String pod = pads().map(PadView::pod).orElse("");
        if (pod.isEmpty()) {
            return Component.translatable("screen.deepcharter.pad.on_foot");
        }
        int others = pads().map(PadView::aboard).orElse(0);
        return switch (others) {
            case 0 -> Component.translatable("screen.deepcharter.pad.pod", pod);
            case 1 -> Component.translatable("screen.deepcharter.pad.pod_one", pod);
            default -> Component.translatable("screen.deepcharter.pad.pod_crew", others, pod);
        };
    }

    /** That the way home on foot would be borrowed, or empty. */
    private Optional<Component> debtFareLine() {
        boolean onFoot = pads().map(found -> found.pod().isEmpty()).orElse(false);
        long balance = ClientCharter.view().map(CharterView::balance).orElse(0L);
        return onFoot && destinations().stream().anyMatch(found -> found.town() && found.fare() > balance)
                ? Optional.of(Component.translatable("screen.deepcharter.pad.on_debt"))
                : Optional.empty();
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
        TerminalNoticeLine.draw(graphics, font, view, contentLeft(MARGIN), contentTop(MARGIN), contentWidth(MARGIN));
        int introTop = contentTop(MARGIN) + font.lineHeight + 14 + noticeHeight();
        int below = drawTypewriter(graphics, typewriter, contentLeft(MARGIN), introTop, contentWidth(MARGIN));
        int step = font.lineHeight + tuning.lineSpacing();
        String account = ClientCharter.view()
                .map(CharterView::balance)
                .map(balance -> Component.translatable("screen.deepcharter.terminal.account", Money.format(balance))
                        .getString())
                .orElse("");
        int y = below + GAP;
        CrtDraw.glowText(graphics, font, account, contentLeft(MARGIN), y, tuning.phosphorColor());
        Optional<Component> debt = AccountText.debtLine();
        int whoY = y + step;
        if (debt.isPresent()) {
            CrtDraw.glowText(graphics, font, debt.get().getString(), contentLeft(MARGIN), whoY, tuning.phosphorColor());
            whoY += step;
        }
        CrtDraw.glowText(graphics, font, who().getString(), contentLeft(MARGIN), whoY, tuning.phosphorColor());
        int sayY = whoY + step;
        // The desk's greyed button says why on the page too, not only under the pointer.
        Optional<Component> say = blockedLine()
                .or(() -> atDesk() ? deskLine() : Optional.empty())
                .or(() -> destinations().isEmpty()
                        ? Optional.of(Component.translatable("screen.deepcharter.pad.empty"))
                        : debtFareLine());
        say.ifPresent(line -> {
            int at = sayY;
            for (String part : CrtText.wrap(font, line.getString(), contentWidth(MARGIN))) {
                CrtDraw.glowText(graphics, font, part, contentLeft(MARGIN), at, tuning.phosphorColor());
                at += step;
            }
        });
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        AboutTip.draw(
                graphics,
                font,
                this,
                new AboutTip.Bounds(
                        contentLeft(MARGIN),
                        contentTop(MARGIN),
                        contentRight(MARGIN),
                        contentBottom(MARGIN),
                        introTop,
                        below),
                List.of(),
                mouseX,
                mouseY);
    }
}
