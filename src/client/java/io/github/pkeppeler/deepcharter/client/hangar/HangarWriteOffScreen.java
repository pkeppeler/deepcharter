package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.charter.CharterView;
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
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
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
    /** Where the line that says how long the second press may still come stands, over the buttons. */
    private int withinY;

    /** The account the terms show: a sale by the crew changes it while the screen is open. */
    private Optional<CharterView> shownCharter = Optional.empty();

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
        shownCharter = ClientCharter.view();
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
            lines = new ArrayList<>(wrap(Component.translatable("screen.deepcharter.hangar.write_off.none")));
            lines.addAll(account());
            return;
        }
        int at = index(lost);
        HangarView.Lost pod = lost.get(at);
        withinY = closeY - GAP - lineHeight();
        lines = terms(pod, asks(pod) ? withinY : closeY - GAP);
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

    /**
     * What giving {@code pod} up costs, why, what goes with it, what the tow costs instead, and the account. All of it
     * fits the smallest GUI; when an answer of the console takes its room there, what a player needs least for the
     * press gives way: the account, then where the wreck lies, then the tow.
     */
    private List<String> terms(HangarView.Lost pod, int bottom) {
        String kind = kind(pod.chassis());
        List<String> needed = new ArrayList<>(wrap(Component.translatable(
                "screen.deepcharter.hangar.write_off.terms",
                pod.serial().orElse(kind),
                Money.format(HangarPrices.writeOff(pod.depth())))));
        needed.addAll(wrap(Component.translatable(whereLost(pod), pod.depth())));
        Component bare = Component.translatable("screen.deepcharter.hangar.write_off.bare", kind);
        needed.addAll(wrap(
                pod.gone()
                        ? bare
                        : Component.translatable("screen.deepcharter.hangar.write_off.lost")
                                .append(" ")
                                .append(bare)));
        List<String> tow = pod.gone() ? List.of() : wrap(tow(pod));
        List<String> place = pod.lies()
                .filter(at -> !at.home())
                .map(at -> wrap(tow(pod).append(" ").append(lies(at))))
                .orElse(tow);
        List<String> price = pod.gone() ? List.of() : wrap(towPrice(pod));
        int room = (bottom - top()) / lineHeight();
        for (List<List<String>> all : List.of(
                List.of(needed, place, account()),
                List.of(needed, place),
                List.of(needed, tow),
                List.of(needed, price))) {
            List<String> lines = all.stream().flatMap(List::stream).toList();
            if (lines.size() <= room) {
                return lines;
            }
        }
        return needed;
    }

    /** The line on where {@code pod} was lost, which prices it, and what is left of it. */
    private static String whereLost(HangarView.Lost pod) {
        String key = "screen.deepcharter.hangar.write_off.";
        if (pod.depth() == 0) {
            return key + (pod.gone() ? "gone_above_ground" : "above_ground");
        }
        if (pod.gone()) {
            return key + "gone";
        }
        return key + (isHome(pod) ? "depth_home" : "depth");
    }

    /** Whether the wreck lies at the console, which restores it there. */
    private static boolean isHome(HangarView.Lost pod) {
        return pod.lies().filter(HangarView.Lies::home).isPresent();
    }

    /** What the tow costs instead, or at the console the restore alone. */
    private MutableComponent tow(HangarView.Lost pod) {
        if (isHome(pod)) {
            return Component.translatable(
                    "screen.deepcharter.hangar.write_off.home", Money.format(HangarPrices.restoringOwn(pod.depth())));
        }
        MutableComponent tow =
                Component.translatable("screen.deepcharter.hangar.write_off.tow", Money.format(towedCost(pod)));
        return belowLayerOne(pod)
                ? tow.append(" ").append(Component.translatable("screen.deepcharter.hangar.write_off.tow_fuel"))
                : tow;
    }

    /** {@link #tow} as its price alone, for where the whole line has no room (#2439). */
    private static Component towPrice(HangarView.Lost pod) {
        return isHome(pod)
                ? Component.translatable(
                        "screen.deepcharter.hangar.write_off.home_price",
                        Money.format(HangarPrices.restoringOwn(pod.depth())))
                : Component.translatable("screen.deepcharter.hangar.write_off.tow_price", Money.format(towedCost(pod)));
    }

    private static long towedCost(HangarView.Lost pod) {
        return HangarPrices.tug() + HangarPrices.restoringOwn(pod.depth());
    }

    /** Whether the wreck lies, as far as is known, below layer 1's floor. */
    private boolean belowLayerOne(HangarView.Lost pod) {
        int lies = pod.lies().map(HangarView.Lies::depth).orElse(pod.depth());
        return lies > LayerChain.topDepth(Objects.requireNonNull(minecraft.level, "a console is used in a world"), 2);
    }

    /** Where the wreck lies now. */
    private static Component lies(HangarView.Lies at) {
        return at.depth() == 0
                ? Component.translatable("screen.deepcharter.hangar.write_off.lies_above_ground", at.x(), at.z())
                : Component.translatable("screen.deepcharter.hangar.write_off.lies", at.x(), at.z(), at.depth());
    }

    /** The account and the debt; none without a charter. */
    private List<String> account() {
        return shownCharter
                .map(charter -> wrap(Component.translatable(
                        "screen.deepcharter.hangar.write_off.account",
                        Money.format(charter.balance()),
                        Money.format(charter.debt()))))
                .orElse(List.of());
    }

    private int lineHeight() {
        return font.lineHeight + CrtTuning.current().lineSpacing();
    }

    /** Where the terms start: under the header and the console's answer. */
    private int top() {
        return contentTop(MARGIN) + font.lineHeight + 14 + TerminalNoticeLine.height(font, view, contentWidth(MARGIN));
    }

    private static String kind(Chassis chassis) {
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
        if ((confirmLocked && !locked()) || !shownCharter.equals(ClientCharter.view())) {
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
        int y = top();
        for (String line : lines) {
            CrtDraw.glowText(graphics, font, line, left, y, tuning.phosphorColor());
            y += lineHeight();
        }
        if (askedUntilMillis != 0
                && hangar().lost().stream()
                        .anyMatch(pod -> shown.filter(pod.pod()::equals).isPresent() && asks(pod))) {
            long seconds = Math.ceilDiv(askedUntilMillis - System.currentTimeMillis(), 1000L);
            CrtDraw.glowText(
                    graphics,
                    font,
                    Component.translatable("screen.deepcharter.hangar.write_off.within", Math.max(1, seconds))
                            .getString(),
                    left,
                    withinY,
                    tuning.refusalColor());
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }
}
