package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.TugTuning;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeStat;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeView;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Client GameTest for #1627: the upgrade terminal shows a parked rescue tug its own tank ladder and nothing else, at
 * the 320 x 240 GUI, the smallest, and at 427 x 240. With a tier 1 tank fitted, then a tier 2, the screen opens on the
 * tank, its next-tier line reads the tug's litres (9.1 -> 11.9 L, not a Mole's 13 -> 17), the row of the tier above is
 * for sale with its price and the tug's litres, and every other track is dimmed, so no row is offered that the server
 * would refuse.
 */
public class TugUpgradeClientTest implements FabricClientGameTest {
    private static final int[][] GUIS = {{427, 240}, {320, 240}};

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            // The tank tier fitted: the row for the tier above it is for sale, with its price and the tug's litres.
            for (int held = 1; held < Chassis.TUG.tierCap(); held++) {
                int fitted = held;
                TerminalView view = new TerminalView(
                        BlockPos.ZERO,
                        TerminalTypes.UPGRADE_TERMINAL.id(),
                        Optional.<TerminalFeature>of(tugView(fitted)),
                        List.of(),
                        PodChoice.NONE);
                for (int[] gui : GUIS) {
                    context.setScreen(() -> new UpgradeScreen(view));
                    UpgradeScreen screen =
                            context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
                    context.runOnClient(client -> screen.resize(gui[0], gui[1]));
                    ClientWait.until(
                            context,
                            "the upgrade screen finished typing",
                            client -> screen.typewriter().done(),
                            client -> "typewriter text '" + screen.typewriter().text() + "'");
                    ClientChecks.requireNone(
                            "a tug with a tier " + fitted + " tank at the upgrade terminal at " + gui[0] + " by "
                                    + gui[1],
                            context.computeOnClient(client -> problem(screen, fitted)));
                }
            }
            context.setScreen(() -> null);
        }
    }

    /** A registered tug with a tier {@code tank} fuel tank and nothing else, as the server's view carries it. */
    public static UpgradeView tugView(int tank) {
        List<UpgradeView.Slot> slots = new ArrayList<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            int tier = track == ComponentTrack.FUEL_TANK ? tank : 0;
            slots.add(new UpgradeView.Slot(track, tier, tier, Chassis.TUG.cap(track)));
        }
        return new UpgradeView(
                Optional.of(
                        new UpgradeView.Pod("TUG-0001", Chassis.TUG.id(), Chassis.TUG.tierCap(), true, false, slots)),
                false,
                List.of());
    }

    private static Optional<String> problem(UpgradeScreen screen, int held) {
        float share = TugTuning.DEFAULT.tankShare();
        if (!UpgradeShown.isChosen(screen, ComponentTrack.FUEL_TANK)) {
            return Optional.of("the screen should open on the fuel tank for a tug");
        }
        String next = UpgradeStat.TANK.figure(held, share) + " -> "
                + UpgradeStat.TANK.written(held + 1, share).getString();
        List<DrawnText.Drawn> drawn = DrawnText.of(screen);
        if (drawn.stream().noneMatch(line -> line.text().contains(next))) {
            return Optional.of("the next-tier line should read the tug's " + next + ", drew "
                    + drawn.stream().map(DrawnText.Drawn::text).toList());
        }
        List<Button> buttons = ClientChecks.buttons(screen);
        {
            int tier = held + 1;
            String price =
                    "$" + Money.format(UpgradeTuning.DEFAULT.priceOver(ComponentTrack.FUEL_TANK, tier, tier - 1));
            String litres = UpgradeStat.TANK.written(tier, share).getString();
            String buy = Component.translatable("screen.deepcharter.upgrade.buy", tier, "", "")
                    .getString()
                    .replace("$", "")
                    .strip();
            // A row too narrow for its figure shortens TIER to T (#1717): "BUY T3  $3,525  HOLDS 17.5 L".
            String buyShort = Component.translatable("screen.deepcharter.upgrade.buy_short", tier, "")
                    .getString()
                    .replace("$", "")
                    .strip();
            Optional<Button> row = buttons.stream()
                    .filter(button -> button.getMessage().getString().startsWith(buy)
                            || button.getMessage().getString().startsWith(buyShort + "  $"))
                    .findFirst();
            if (row.isEmpty()) {
                return Optional.of("no row sells a tier " + tier + " tank to a tug");
            }
            String label = row.get().getMessage().getString();
            if (!label.contains(price) || !label.contains(litres)) {
                return Optional.of("the tier " + tier + " tank row should carry " + price + " and the tug's " + litres
                        + ", it reads " + label);
            }
            Optional<String> clipped = ClientChecks.labelClipped(row.get());
            if (clipped.isPresent()) {
                return clipped;
            }
        }
        // Every other track shows no tier and cannot be chosen: "DRILL  --", dimmed.
        for (ComponentTrack track : ComponentTrack.values()) {
            if (track == ComponentTrack.FUEL_TANK) {
                continue;
            }
            String name = Component.translatable("deepcharter.upgrade.track." + track.id())
                    .getString();
            String notTaken = Component.translatable("screen.deepcharter.upgrade.track.not_taken", name)
                    .getString();
            for (Button button : buttons) {
                String label = button.getMessage().getString();
                if (button instanceof CrtButton
                        && label.startsWith(name + "  ")
                        && (button.active || !label.equals(notTaken))) {
                    return Optional.of("the " + track.id() + " track is offered to a tug: " + label);
                }
            }
        }
        return Optional.empty();
    }
}
