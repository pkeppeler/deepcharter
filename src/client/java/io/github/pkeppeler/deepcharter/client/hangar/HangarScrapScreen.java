package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import net.minecraft.network.chat.Component;

/**
 * Where the hangar console asks before it scraps a wreck (#2499): the pod it would take apart, what drops at it, where
 * its hold goes, what restoring it would cost instead, and that a chassis the hangar does not sell is gone for good.
 * With no wreck it can scrap, it says why. Every figure is the server's view's.
 */
public final class HangarScrapScreen extends HangarAskScreen {
    private static final String KEY = "screen.deepcharter.hangar.scrap.";

    public HangarScrapScreen(TerminalView view) {
        super(Component.translatable(KEY + "title"), view);
        take(view);
    }

    @Override
    Optional<HangarView.Asked> asked(HangarView hangar) {
        return hangar.scrap().asked();
    }

    @Override
    Component back() {
        return Component.translatable(KEY + "cancel");
    }

    @Override
    List<String> body(int x, int closeY) {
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

    /** Why nothing can be scrapped, unless the console's answer above says so already. */
    private List<String> why(Component reason) {
        String text = reason.getString();
        boolean said = view.notices().stream().anyMatch(line -> line.getString().equals(text));
        return said ? List.of() : wrap(Component.literal(text.toUpperCase(Locale.ROOT)));
    }

    /** The parts are named one by one where there is room, and counted where there is not. */
    private List<String> question(HangarView.Scrap scrap, String serial, int bottom) {
        List<String> before = wrap(Component.translatable(KEY + "terms", serial));
        List<String> after = new ArrayList<>(wrap(Component.translatable(KEY + "hold")));
        after.addAll(wrap(instead(scrap.restore())));
        after.addAll(wrap(fate(scrap)));
        String names = scrap.parts().stream()
                .map(part -> Component.translatable(
                                KEY + "part",
                                Component.translatable("deepcharter.upgrade.track."
                                        + part.track().id()),
                                part.tier())
                        .getString())
                .collect(Collectors.joining(", "));
        Component drops = scrap.parts().isEmpty()
                ? Component.translatable(KEY + "drops_none")
                : Component.translatable(KEY + "drops", names);
        List<String> named = joined(before, wrap(drops), after);
        return named.size() <= (bottom - top()) / lineHeight() || scrap.parts().isEmpty()
                ? named
                : joined(
                        before,
                        wrap(Component.translatable(
                                KEY + "drops_count", scrap.parts().size())),
                        after);
    }

    private static List<String> joined(List<String> before, List<String> drops, List<String> after) {
        List<String> all = new ArrayList<>(before);
        all.addAll(drops);
        all.addAll(after);
        return all;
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

    /** What the scrap ends: for a Mole, what the next costs; for any other, that the hangar sells none. */
    private static Component fate(HangarView.Scrap scrap) {
        Chassis chassis = scrap.restore().chassis();
        if (!chassis.equals(Chassis.MOLE)) {
            return Component.translatable(KEY + "gone", kind(chassis));
        }
        return switch (scrap.place()) {
            case YOURS ->
                Component.translatable(KEY + "next_yours", Money.format(HangarPrices.newMole(scrap.nextMoleDepth())));
            case MEMBERS ->
                Component.translatable(KEY + "next_members", Money.format(HangarPrices.newMole(scrap.nextMoleDepth())));
            case NONE -> Component.translatable(KEY + "no_place");
        };
    }
}
