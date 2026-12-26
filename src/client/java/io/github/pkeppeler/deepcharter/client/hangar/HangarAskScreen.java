package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalNoticeLine;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * A question of the hangar console on a press that destroys a pod: what comes of it, in words, and two presses, the
 * second inside the window ({@link HangarView#ARM_WINDOW_TICKS}). The button left of them, and Escape, go back to the
 * console with nothing done. The server holds the first press; the screen only shows it.
 */
abstract class HangarAskScreen extends TerminalViewScreen {
    static final int MARGIN = 24;
    static final int BUTTON_HEIGHT = 20;
    static final int GAP = 4;
    static final int BACK_WIDTH = 56;
    private static final int MILLIS_PER_TICK = 50;

    /** The buttons that keep the keys over a rebuild. */
    enum Kept {
        ASK,
        BEFORE,
        AFTER
    }

    private List<String> lines = List.of();
    /** The wall-clock time at which the first press lapses, 0 when there is none. */
    private long askedUntilMillis;
    /** The pod the ask button is for. */
    private Optional<UUID> asking = Optional.empty();

    private boolean confirmLocked;
    /** True from a press until its answer: a double click asks or confirms once. */
    private boolean pressed;
    /** True when the server may hold a first press from this screen. */
    private boolean mayBeArmed;
    /** Where the line that says how long the second press may still come stands, over the buttons. */
    private int withinY;

    private final Map<Kept, CrtButton> kept = new EnumMap<>(Kept.class);
    private final Typewriter typewriter;

    HangarAskScreen(Component title, TerminalView view) {
        super(title, view, MARGIN);
        this.typewriter = typewriter(Component.empty(), new TypewriterSound());
    }

    /** The first press on this screen's question that the server holds. */
    abstract Optional<HangarView.Asked> asked(HangarView hangar);

    /** The press that takes this question's first press back. */
    abstract Identifier cancel();

    /** Reads the first press the view holds: a subclass calls this at the end of its constructor. */
    void readAsked() {
        askedUntilMillis = asked(hangar())
                .map(press -> System.currentTimeMillis() + press.ticksLeft() * (long) MILLIS_PER_TICK)
                .orElse(0L);
        mayBeArmed |= askedUntilMillis != 0;
    }

    /** The label of the button that leaves. */
    abstract Component back();

    /**
     * Adds this question's buttons, on the row at {@code closeY}, and returns the words above them. {@code x} is where
     * the row is free from.
     */
    abstract List<String> body(int x, int closeY);

    /** How many of the first lines of {@link #body} are a warning, drawn as one. */
    int warnedLines() {
        return 0;
    }

    /** What stands at the right of the header. */
    String headerRight() {
        return "";
    }

    /** True when something the screen shows beside the view has changed. */
    boolean stale() {
        return false;
    }

    @Override
    protected void update(TerminalView newer) {
        view = newer;
        pressed = false;
        readAsked();
        rebuildWidgets();
    }

    @Override
    public Typewriter typewriter() {
        return typewriter;
    }

    @Override
    public void onClose() {
        TerminalView left =
                new TerminalView(view.pos(), view.type(), Optional.of(hangar().unasked()), view.notices(), view.pods());
        minecraft.gui.setScreen(new HangarScreen(left));
    }

    /**
     * However the question is left, nothing stays asked: the next one starts at the first press. Where the server has
     * closed it, it would refuse the cancel for the reason it closed it, and tell the player twice.
     */
    @Override
    public void removed() {
        super.removed();
        if (mayBeArmed && !closedByServer() && ClientPlayNetworking.canSend(TerminalActionPayload.TYPE)) {
            mayBeArmed = false;
            TerminalScreens.press(new TerminalActionPayload(view.pos(), cancel(), new CompoundTag()));
        }
    }

    HangarView hangar() {
        return view.feature(HangarView.class).orElse(HangarView.noMole(HangarView.PaintOffer.NO_POD));
    }

    @Override
    protected void layout() {
        kept.clear();
        asking = Optional.empty();
        confirmLocked = false;
        int left = contentLeft(MARGIN);
        int closeY = contentBottom(MARGIN) - BUTTON_HEIGHT;
        withinY = closeY - GAP - lineHeight();
        addRenderableWidget(new CrtButton(left, closeY, BACK_WIDTH, BUTTON_HEIGHT, back(), button -> onClose()));
        lines = body(left + BACK_WIDTH + GAP, closeY);
    }

    /** The y the words must end above: the buttons, and the line on the window while the second press may come. */
    int textBottom(UUID pod, int closeY) {
        return asks(pod) ? withinY : closeY - GAP;
    }

    /** Adds the button of the two presses on {@code pod}, over the room from {@code x} to the right edge. */
    void addAsk(UUID pod, int x, int y, Component ask, Component confirm, Identifier first, Identifier second) {
        asking = Optional.of(pod);
        boolean confirms = asks(pod);
        confirmLocked = confirms && locked();
        CrtButton button =
                new CrtButton(x, y, contentRight(MARGIN) - x, BUTTON_HEIGHT, confirms ? confirm : ask, self -> {
                    mayBeArmed = true;
                    pressed = true;
                    self.active = false;
                    send(confirms ? second : first, pod);
                });
        button.active = !confirmLocked && !pressed;
        keep(Kept.ASK, button);
    }

    void keep(Kept as, CrtButton button) {
        kept.put(as, addRenderableWidget(button));
    }

    private void send(Identifier action, UUID pod) {
        CompoundTag args = new CompoundTag();
        args.store(HangarTerminal.POD_KEY, UUIDUtil.CODEC, pod);
        TerminalScreens.press(new TerminalActionPayload(view.pos(), action, args));
    }

    int lineHeight() {
        return font.lineHeight + CrtTuning.current().lineSpacing();
    }

    /** The console's answer to a press that was done. */
    @Override
    protected int noticeHeight() {
        return TerminalNoticeLine.height(font, view, contentWidth(MARGIN));
    }

    /**
     * Where the words start: under the header and the console's answer. They are no greeting to give way to a refusal,
     * so they start under it.
     */
    int top() {
        return saying() ? refusalBottom() + GAP : contentTop(MARGIN) + font.lineHeight + 14 + noticeHeight();
    }

    static String kind(Chassis chassis) {
        return Component.translatable("deepcharter.chassis." + chassis.id())
                .getString()
                .toUpperCase(Locale.ROOT);
    }

    List<String> wrap(Component text) {
        return CrtText.wrap(font, text.getString(), contentWidth(MARGIN));
    }

    /** True from the first press for {@code pod} until its window lapses. */
    private boolean asks(UUID pod) {
        return askedUntilMillis > System.currentTimeMillis()
                && asked(hangar()).filter(press -> press.pod().equals(pod)).isPresent();
    }

    /** True while the first press is still too new for the second. */
    private boolean locked() {
        long unlockAt = askedUntilMillis
                - (HangarView.ARM_WINDOW_TICKS - HangarView.CONFIRM_DELAY_TICKS) * (long) MILLIS_PER_TICK;
        return System.currentTimeMillis() < unlockAt;
    }

    /**
     * Keeps the keys on the button they are on: vanilla drops them on a rebuild, and the second press would land on the
     * first widget.
     */
    @Override
    protected void rebuildWidgets() {
        GuiEventListener focused = getFocused();
        Optional<Kept> on = kept.entrySet().stream()
                .filter(entry -> entry.getValue() == focused)
                .map(Map.Entry::getKey)
                .findFirst();
        super.rebuildWidgets();
        on.map(kept::get).ifPresent(this::setFocused);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if ((confirmLocked && !locked()) || stale()) {
            rebuildWidgets();
        }
        if (askedUntilMillis != 0 && askedUntilMillis <= System.currentTimeMillis()) {
            askedUntilMillis = 0;
            rebuildWidgets();
        }
        CrtTuning tuning = CrtTuning.current();
        int left = contentLeft(MARGIN);
        CrtDraw.header(
                graphics,
                font,
                title.getString().toUpperCase(Locale.ROOT),
                left,
                contentTop(MARGIN),
                contentRight(MARGIN));
        String right = headerRight();
        CrtDraw.glowText(
                graphics,
                font,
                right,
                contentRight(MARGIN) - CrtText.width(font, right),
                contentTop(MARGIN),
                tuning.phosphorColor());
        TerminalNoticeLine.draw(graphics, font, view, left, contentTop(MARGIN), contentWidth(MARGIN));
        int y = top();
        for (int i = 0; i < lines.size(); i++) {
            int colour = i < warnedLines() ? tuning.refusalColor() : tuning.phosphorColor();
            CrtDraw.glowText(graphics, font, lines.get(i), left, y, colour);
            y += lineHeight();
        }
        if (asking.filter(this::asks).isPresent()) {
            long seconds = Math.ceilDiv(askedUntilMillis - System.currentTimeMillis(), 1000L);
            CrtDraw.glowText(
                    graphics,
                    font,
                    Component.translatable("screen.deepcharter.hangar.confirm_within", Math.max(1, seconds))
                            .getString(),
                    left,
                    withinY,
                    tuning.refusalColor());
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }
}
