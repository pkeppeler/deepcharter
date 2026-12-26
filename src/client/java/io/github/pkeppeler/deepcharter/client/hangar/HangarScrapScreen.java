package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.terminal.TerminalNotices;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Where the hangar console asks before it scraps a wreck (#2499): the pod it would take apart, what drops at it, where
 * its hold goes, what restoring it would cost instead, and that a chassis the hangar does not sell is gone for good.
 * With no wreck it can scrap, it says why. Every figure is the server's view's.
 */
public final class HangarScrapScreen extends HangarAskScreen {
    private static final String KEY = "screen.deepcharter.hangar.scrap.";

    /** How many of the question's first lines say that the pod is gone for good. */
    private int warned;

    public HangarScrapScreen(TerminalView view) {
        super(Component.translatable(KEY + "title"), view);
        readAsked();
    }

    @Override
    Optional<HangarView.Asked> asked(HangarView hangar) {
        return hangar.scrap().asked();
    }

    @Override
    Identifier cancel() {
        return HangarTerminal.CANCEL_SCRAP;
    }

    @Override
    Component back() {
        // With no press to take back or go on with, there is nothing to cancel.
        boolean done = scrapped() || hangar().scrap().wreck().left().isPresent();
        return Component.translatable(done ? "screen.deepcharter.hangar.paint.back" : KEY + "cancel");
    }

    @Override
    int warnedLines() {
        return warned;
    }

    /**
     * Whether a scrap has just happened here: the console's good news says so. A question is opened without the
     * console's earlier lines, so the news is this screen's own.
     */
    private boolean scrapped() {
        return view.notices().stream().anyMatch(TerminalNotices::isGood);
    }

    @Override
    List<String> body(int x, int closeY) {
        warned = 0;
        return hangar().scrap().wreck().map(this::why, scrap -> {
            String serial = scrap.restore()
                    .serial()
                    .orElseGet(() -> kind(scrap.restore().chassis()));
            addAsk(
                    scrap.pod(),
                    x,
                    closeY,
                    Component.translatable(KEY + "button", serial),
                    Component.translatable(KEY + "confirm", serial),
                    HangarTerminal.SCRAP_WRECK,
                    HangarTerminal.CONFIRM_SCRAP);
            return question(scrap, serial, textBottom(scrap.pod(), closeY));
        });
    }

    /**
     * Why nothing can be scrapped, unless the console's answer above has said something already: one reason at a time.
     */
    private List<String> why(Component reason) {
        return view.notices().isEmpty() && !refused()
                ? wrap(Component.literal(reason.getString().toUpperCase(Locale.ROOT)))
                : List.of();
    }

    /**
     * What is lost comes first, then what comes back, then the other way out. The parts are named one by one where
     * there is room, and counted where there is not; the blank line goes last.
     */
    private List<String> question(HangarView.Scrap scrap, String serial, int bottom) {
        Chassis chassis = scrap.restore().chassis();
        List<String> loss = new ArrayList<>();
        if (chassis.equals(Chassis.MOLE)) {
            loss.addAll(wrap(Component.translatable(KEY + "terms", serial)));
            loss.addAll(wrap(nextMole(scrap)));
        } else {
            loss.addAll(wrap(Component.translatable(KEY + "gone", serial, kind(chassis))));
            warned = loss.size();
            loss.addAll(wrap(Component.translatable(KEY + "terms_gone")));
        }
        String names = scrap.parts().stream()
                .map(part -> Component.translatable(
                                KEY + "part",
                                Component.translatable("deepcharter.upgrade.track."
                                        + part.track().id()),
                                part.tier())
                        .getString())
                .collect(Collectors.joining(", "));
        List<String> named = wrap(
                scrap.parts().isEmpty()
                        ? Component.translatable(KEY + "drops_none")
                        : Component.translatable(KEY + "drops", names));
        List<String> counted = scrap.parts().isEmpty()
                ? named
                : wrap(Component.translatable(KEY + "drops_count", scrap.parts().size()));
        List<String> carried = wrap(Component.translatable(KEY + (scrap.crewPack() ? "hold_crew" : "hold")));
        List<String> restore = wrap(instead(scrap.restore()));
        int room = (bottom - top()) / lineHeight();
        for (List<String> drops : List.of(named, counted)) {
            List<String> all = joined(List.of(loss, drops, carried, List.of(""), restore));
            if (all.size() <= room) {
                return all;
            }
        }
        return joined(List.of(loss, counted, carried, restore));
    }

    private static List<String> joined(List<List<String>> parts) {
        return parts.stream().flatMap(List::stream).toList();
    }

    /** What the next Mole of the pilot whose place the wreck holds costs after the scrap. */
    private static Component nextMole(HangarView.Scrap scrap) {
        return switch (scrap.place()) {
            case YOURS ->
                Component.translatable(KEY + "next_yours", Money.format(HangarPrices.newMole(scrap.nextMoleDepth())));
            case MEMBERS ->
                Component.translatable(KEY + "next_members", Money.format(HangarPrices.newMole(scrap.nextMoleDepth())));
            case NONE -> Component.translatable(KEY + "no_place");
        };
    }

    /** What restoring the wreck costs: a find of a bigger chassis takes its ore too, and no debt. */
    private static Component instead(HangarView.Restore restore) {
        if (restore.own() || restore.chassis().equals(Chassis.MOLE)) {
            return Component.translatable(KEY + "restore", Money.format(restore.dollars()));
        }
        HangarTuning.Catalyst catalyst =
                HangarTuning.DEFAULT.restoreCost(restore.chassis()).catalyst().orElseThrow();
        return Component.translatable(
                KEY + "restore_catalyst",
                Money.format(restore.dollars()),
                catalyst.count(),
                OreRegistry.stack(catalyst.ore()).getHoverName().getString().toUpperCase(Locale.ROOT));
    }
}
