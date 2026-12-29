package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.charter.CharterView;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

/**
 * Where the hangar console gives up a lost pod (#2419): one at a time, with the depth it was lost at, the debt that
 * comes of it and what goes with it, before the first press.
 */
public final class HangarWriteOffScreen extends HangarAskScreen {
    private static final int TURN_WIDTH = 24;

    /** The pod shown; one that is gone from the list gives way to the first. */
    private Optional<UUID> shown = Optional.empty();

    /** Which of how many pods is shown, on the header's line; empty for one. */
    private String count = "";

    /** The account the terms show: a sale by the crew changes it while the screen is open. */
    private Optional<CharterView> shownCharter = Optional.empty();

    /** The deepest layer from which a stock tug and one full fuel can bring a wreck home. */
    private static final int ONE_CAN_TO_LAYER = 5;

    public HangarWriteOffScreen(TerminalView view) {
        super(Component.translatable("screen.deepcharter.hangar.write_off"), view);
        readAsked();
    }

    @Override
    void readAsked() {
        super.readAsked();
        asked(hangar()).ifPresent(press -> shown = Optional.of(press.pod()));
    }

    @Override
    Optional<HangarView.Asked> asked(HangarView hangar) {
        return hangar.asked();
    }

    @Override
    Identifier cancel() {
        return HangarTerminal.CANCEL_WRITE_OFF;
    }

    @Override
    Component back() {
        return Component.translatable("screen.deepcharter.hangar.paint.back");
    }

    @Override
    String headerRight() {
        return count;
    }

    @Override
    boolean stale() {
        return !shownCharter.equals(ClientCharter.view());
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
    List<String> body(int left, int closeY) {
        shownCharter = ClientCharter.view();
        count = "";
        List<HangarView.Lost> lost = hangar().lost();
        if (lost.isEmpty()) {
            List<String> none =
                    new ArrayList<>(wrap(Component.translatable("screen.deepcharter.hangar.write_off.none")));
            none.addAll(account());
            return none;
        }
        int at = index(lost);
        HangarView.Lost pod = lost.get(at);
        List<String> lines = terms(pod, textBottom(pod.pod(), closeY));
        int x = left;
        if (lost.size() > 1) {
            keep(Kept.BEFORE, turn(x, closeY, "<", lost.get(Math.floorMod(at - 1, lost.size()))));
            x += TURN_WIDTH + GAP;
            keep(Kept.AFTER, turn(x, closeY, ">", lost.get((at + 1) % lost.size())));
            count = Component.translatable("screen.deepcharter.hangar.write_off.count", at + 1, lost.size())
                    .getString();
            x += TURN_WIDTH + GAP;
        }
        addAsk(
                pod.pod(),
                x,
                closeY,
                Component.translatable(
                        "screen.deepcharter.hangar.write_off_for", Money.format(HangarPrices.writeOff(pod.depth()))),
                Component.translatable(
                        "screen.deepcharter.hangar.write_off_confirm",
                        Money.format(HangarPrices.writeOff(pod.depth()))),
                HangarTerminal.WRITE_OFF,
                HangarTerminal.CONFIRM_WRITE_OFF);
        return lines;
    }

    private CrtButton turn(int x, int y, String label, HangarView.Lost to) {
        return new CrtButton(x, y, TURN_WIDTH, BUTTON_HEIGHT, Component.literal(label), button -> {
            shown = Optional.of(to.pod());
            stepPage();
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
        if (!below(pod, 1)) {
            return tow;
        }
        // One can covers the trip to layer 5's floor and not to layer 6's (RescueTugTest).
        return tow.append(" ")
                .append(Component.translatable("screen.deepcharter.hangar.write_off.tow_fuel"
                        + (below(pod, ONE_CAN_TO_LAYER) ? "_deep" : "")));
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

    /** Whether the wreck lies, as far as is known, below the floor of {@code layer}. */
    private boolean below(HangarView.Lost pod, int layer) {
        int lies = pod.lies().map(HangarView.Lies::depth).orElse(pod.depth());
        return lies
                > LayerChain.topDepth(
                        Objects.requireNonNull(minecraft.level, "a console is used in a world"), layer + 1);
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
}
