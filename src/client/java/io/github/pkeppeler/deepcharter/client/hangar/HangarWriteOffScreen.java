package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.client.charter.AccountText;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalNoticeLine;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.hangar.WriteOff;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jspecify.annotations.Nullable;

/**
 * Where the hangar console gives up a lost pod (#2419): one at a time, with the depth it was lost at, the debt that
 * comes of it and what goes with it, before the first press. The second press must come inside the window.
 */
public final class HangarWriteOffScreen extends CrtScreen implements TerminalViewScreen {
    private static final int MARGIN = 24;
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 4;
    private static final int BACK_WIDTH = 56;
    private static final int TURN_WIDTH = 24;
    private static final int MILLIS_PER_TICK = 50;

    private TerminalView view;
    /** The pod shown; one that is gone from the list gives way to the first. */
    private Optional<UUID> shown = Optional.empty();

    private List<String> lines = List.of();
    /** Which of how many pods is shown, on the header's line; empty for one. */
    private String count = "";
    /** The wall-clock time at which the first press lapses, 0 when there is none. */
    private long askedUntilMillis;

    private boolean confirmLocked;
    private @Nullable CrtButton writeOffButton;
    private @Nullable CrtButton before;
    private @Nullable CrtButton after;
    private final Typewriter typewriter;

    public HangarWriteOffScreen(TerminalView view) {
        super(Component.translatable("screen.deepcharter.hangar.write_off"));
        this.view = view;
        this.typewriter = typewriter(Component.empty(), new TypewriterSound());
        take(view);
    }

    private void take(TerminalView newer) {
        view = newer;
        Optional<HangarView.Asked> asked = hangar().asked();
        askedUntilMillis = asked.map(press -> System.currentTimeMillis() + press.ticksLeft() * (long) MILLIS_PER_TICK)
                .orElse(0L);
        asked.ifPresent(press -> shown = Optional.of(press.pod()));
    }

    @Override
    public boolean accepts(TerminalView other) {
        return view.pos().equals(other.pos()) && view.type().equals(other.type());
    }

    @Override
    public void update(TerminalView newer) {
        take(newer);
        rebuildWidgets();
    }

    @Override
    public Typewriter typewriter() {
        return typewriter;
    }

    private HangarView hangar() {
        return view.feature(HangarView.class).orElse(HangarView.noMole(HangarView.PaintOffer.NO_POD));
    }

    /** Where the pod shown is in the list. */
    private int index(List<HangarView.Lost> lost) {
        for (int i = 0; i < lost.size(); i++) {
            if (shown.filter(lost.get(i).pod()::equals).isPresent()) {
                return i;
            }
        }
        return 0;
    }

    @Override
    protected void layout() {
        int left = contentLeft(MARGIN);
        int closeY = contentBottom(MARGIN) - BUTTON_HEIGHT;
        writeOffButton = null;
        before = null;
        after = null;
        count = "";
        addRenderableWidget(new CrtButton(
                left,
                closeY,
                BACK_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.hangar.paint.back"),
                button -> minecraft.gui.setScreen(new HangarScreen(view))));
        List<HangarView.Lost> lost = hangar().lost();
        if (lost.isEmpty()) {
            lines = wrap(Component.translatable("screen.deepcharter.hangar.write_off.none"));
            return;
        }
        int at = index(lost);
        HangarView.Lost pod = lost.get(at);
        lines = terms(pod);
        int x = left + BACK_WIDTH + GAP;
        if (lost.size() > 1) {
            before = addRenderableWidget(turn(x, closeY, "<", lost.get(Math.floorMod(at - 1, lost.size()))));
            x += TURN_WIDTH + GAP;
            after = addRenderableWidget(turn(x, closeY, ">", lost.get((at + 1) % lost.size())));
            count = Component.translatable("screen.deepcharter.hangar.write_off.count", at + 1, lost.size())
                    .getString();
            x += TURN_WIDTH + GAP;
        }
        boolean confirms = asks(pod);
        confirmLocked = confirms && locked();
        CrtButton writeOff = new CrtButton(
                x,
                closeY,
                contentRight(MARGIN) - x,
                BUTTON_HEIGHT,
                Component.translatable(
                        confirms
                                ? "screen.deepcharter.hangar.write_off_confirm"
                                : "screen.deepcharter.hangar.write_off_for",
                        Money.format(HangarPrices.writeOff(pod.depth()))),
                button -> send(pod, confirms));
        writeOff.active = !confirmLocked;
        addRenderableWidget(writeOff);
        writeOffButton = writeOff;
    }

    private CrtButton turn(int x, int y, String label, HangarView.Lost to) {
        return new CrtButton(x, y, TURN_WIDTH, BUTTON_HEIGHT, Component.literal(label), button -> {
            shown = Optional.of(to.pod());
            rebuildWidgets();
        });
    }

    /** What giving {@code pod} up costs, why, what goes with it, and what the tow costs instead. */
    private List<String> terms(HangarView.Lost pod) {
        String kind = kind(pod.chassis());
        List<String> terms = new ArrayList<>(wrap(Component.translatable(
                "screen.deepcharter.hangar.write_off.terms",
                pod.serial().orElse(kind),
                Money.format(HangarPrices.writeOff(pod.depth())))));
        Component bare = Component.translatable("screen.deepcharter.hangar.write_off.bare", kind);
        if (pod.gone()) {
            terms.addAll(wrap(Component.translatable("screen.deepcharter.hangar.write_off.gone", pod.depth())));
            terms.addAll(wrap(bare));
            return terms;
        }
        terms.addAll(wrap(Component.translatable("screen.deepcharter.hangar.write_off.depth", pod.depth())));
        terms.addAll(wrap(Component.translatable("screen.deepcharter.hangar.write_off.lost")
                .append(" ")
                .append(bare)));
        if (pod.lies().filter(HangarView.Lies::home).isPresent()) {
            terms.addAll(wrap(Component.translatable(
                    "screen.deepcharter.hangar.write_off.home", Money.format(HangarPrices.restoringOwn(pod.depth())))));
            return terms;
        }
        MutableComponent tow = Component.translatable(
                "screen.deepcharter.hangar.write_off.tow",
                Money.format(HangarPrices.tug() + HangarPrices.restoringOwn(pod.depth())));
        pod.lies()
                .ifPresent(at -> tow.append(" ")
                        .append(Component.translatable(
                                "screen.deepcharter.hangar.write_off.lies", at.x(), at.z(), at.depth())));
        terms.addAll(wrap(tow));
        return terms;
    }

    static String kind(Chassis chassis) {
        return Component.translatable("deepcharter.chassis." + chassis.id())
                .getString()
                .toUpperCase(Locale.ROOT);
    }

    private List<String> wrap(Component text) {
        return CrtText.wrap(font, text.getString(), contentWidth(MARGIN));
    }

    /** True from the first press for {@code pod} until its window lapses. */
    private boolean asks(HangarView.Lost pod) {
        return askedUntilMillis > System.currentTimeMillis()
                && hangar().asked()
                        .filter(press -> press.pod().equals(pod.pod()))
                        .isPresent();
    }

    /** True while the first press is still too new for the second. */
    private boolean locked() {
        long unlockAt = askedUntilMillis
                - (HangarView.ARM_WINDOW_TICKS - HangarView.CONFIRM_DELAY_TICKS) * (long) MILLIS_PER_TICK;
        return System.currentTimeMillis() < unlockAt;
    }

    private void send(HangarView.Lost pod, boolean confirms) {
        CompoundTag args = new CompoundTag();
        args.store(WriteOff.POD_KEY, UUIDUtil.CODEC, pod.pod());
        ClientPlayNetworking.send(new TerminalActionPayload(
                view.pos(), confirms ? HangarTerminal.CONFIRM_WRITE_OFF : HangarTerminal.WRITE_OFF, args));
    }

    /**
     * Keeps the keys on the button they are on: vanilla drops them on a rebuild, and the second press would land on the
     * first widget.
     */
    @Override
    protected void rebuildWidgets() {
        GuiEventListener focused = getFocused();
        boolean onWriteOff = focused != null && focused == writeOffButton;
        boolean onBefore = focused != null && focused == before;
        boolean onAfter = focused != null && focused == after;
        super.rebuildWidgets();
        CrtButton now = onWriteOff ? writeOffButton : onBefore ? before : onAfter ? after : null;
        if (now != null) {
            setFocused(now);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (confirmLocked && !locked()) {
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
        CrtDraw.glowText(
                graphics,
                font,
                count,
                contentRight(MARGIN) - CrtText.width(font, count),
                contentTop(MARGIN),
                tuning.phosphorColor());
        TerminalNoticeLine.draw(graphics, font, view, left, contentTop(MARGIN), contentWidth(MARGIN));
        int y = contentTop(MARGIN) + font.lineHeight + 14 + TerminalNoticeLine.height(font, view, contentWidth(MARGIN));
        int lineHeight = font.lineHeight + tuning.lineSpacing();
        for (String line : lines) {
            CrtDraw.glowText(graphics, font, line, left, y, tuning.phosphorColor());
            y += lineHeight;
        }
        y += GAP;
        String account = ClientCharter.view()
                .map(charter -> Component.translatable(
                                "screen.deepcharter.terminal.account", Money.format(charter.balance()))
                        .getString())
                .orElse("");
        CrtDraw.glowText(graphics, font, account, left, y, tuning.phosphorColor());
        int debtY = y + lineHeight;
        AccountText.debtLine()
                .ifPresent(debt ->
                        CrtDraw.glowText(graphics, font, debt.getString(), left, debtY, tuning.phosphorColor()));
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }
}
