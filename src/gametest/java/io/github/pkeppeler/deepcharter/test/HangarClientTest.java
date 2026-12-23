package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.HangarDrawn;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Client GameTest for #222, #1595, #1681, #1627, #1944 and #2196: the hangar console shows the price of every action,
 * the state of the player's Mole, the button that takes a Mole, and the Move Parts and rescue tug rows, no two buttons
 * overlapping, inside the screen, at the GUI size of an 854 by 480 window (about 427 by 240) and at 320 by 240, the
 * smallest GUI.
 */
public class HangarClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            // Each state of the player's Mole has its own status line, which must fit as the others do.
            record Shown(HangarView.MoleState mole, int armedTicksLeft, String key, int arguments) {}
            for (Shown shown : new Shown[] {
                new Shown(HangarView.MoleState.NONE, 0, "screen.deepcharter.hangar.mole.none", 0),
                new Shown(HangarView.MoleState.DUE, 0, "screen.deepcharter.hangar.mole.due", 0),
                new Shown(HangarView.MoleState.WORKING, 0, "screen.deepcharter.hangar.mole.working", 0),
                new Shown(HangarView.MoleState.WRECKED, 0, "screen.deepcharter.hangar.mole.wrecked", 2),
                // Armed for five minutes, so the screen is still armed when the test has looked.
                new Shown(HangarView.MoleState.WRECKED, 6_000, "screen.deepcharter.hangar.mole.armed", 1)
            }) {
                TerminalView view = new TerminalView(
                        BlockPos.ZERO,
                        HangarTerminal.TYPE.id(),
                        Optional.<TerminalFeature>of(new HangarView(
                                shown.mole(),
                                shown.armedTicksLeft(),
                                HangarView.PaintOffer.NO_POD,
                                HangarView.Job.NONE)),
                        List.of(),
                        PodChoice.NONE);
                for (int[] size : new int[][] {{427, 240}, {320, 240}}) {
                    context.setScreen(() -> new HangarScreen(view));
                    HangarScreen screen =
                            context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
                    context.runOnClient(client -> screen.resize(size[0], size[1]));
                    ClientWait.until(
                            context,
                            "the hangar screen finished typing",
                            client -> screen.typewriter().done(),
                            client -> "typewriter text '" + screen.typewriter().text() + "'");
                    ClientChecks.requireNone(
                            "with the Mole " + shown.mole() + ", at " + size[0] + " by " + size[1],
                            context.computeOnClient(client -> problem(screen, shown.key(), shown.arguments())));
                }
            }
            armingKeepsTheKeysOnWriteOff(context);
            context.setScreen(() -> null);
        }
    }

    /**
     * The armed view rebuilds the screen: the keys stay on Write Off, now labelled as the confirm, so the second press
     * is one more Enter (#2217).
     */
    private static void armingKeepsTheKeysOnWriteOff(ClientGameTestContext context) {
        String cost = Money.format(HangarTuning.DEFAULT.writeOffCost());
        context.setScreen(() -> new HangarScreen(wrecked(0)));
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        String focused = context.computeOnClient(client -> {
            String plain = Component.translatable("screen.deepcharter.hangar.write_off", cost)
                    .getString();
            screen.setFocused(ClientChecks.buttons(screen).stream()
                    .filter(button -> button.getMessage().getString().equals(plain))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no " + plain + " button")));
            screen.update(wrecked(HangarView.ARM_WINDOW_TICKS));
            return screen.getFocused() instanceof Button button
                    ? button.getMessage().getString()
                    : String.valueOf(screen.getFocused());
        });
        String confirm = context.computeOnClient(
                client -> Component.translatable("screen.deepcharter.hangar.write_off_confirm", cost)
                        .getString());
        ClientChecks.require(focused.equals(confirm), "the keys should stay on '" + confirm + "', are on " + focused);
    }

    private static TerminalView wrecked(int armedTicksLeft) {
        return new TerminalView(
                BlockPos.ZERO,
                HangarTerminal.TYPE.id(),
                Optional.<TerminalFeature>of(new HangarView(
                        HangarView.MoleState.WRECKED,
                        armedTicksLeft,
                        HangarView.PaintOffer.NO_POD,
                        HangarView.Job.NONE)),
                List.of(),
                PodChoice.NONE);
    }

    /**
     * Every button and price or Mole status line lies inside the screen, a button holds its whole label, no price line
     * is under a button, and the prices are the hangar's: a Mole for money alone (#1609), a Prospector for money and
     * Einsteinium with no Company advance (#1679).
     */
    private static Optional<String> problem(HangarScreen screen, String moleKey, int moleArguments) {
        List<Button> buttons = ClientChecks.buttons(screen);
        String moveLabel =
                Component.translatable("screen.deepcharter.hangar.move_parts").getString();
        if (buttons.stream().noneMatch(button -> button.getMessage().getString().equals(moveLabel))) {
            return Optional.of("the screen has no " + moveLabel + " button (#1681)");
        }
        String tugLabel = Component.translatable(
                        "screen.deepcharter.hangar.buy_tug", Money.format(HangarTuning.DEFAULT.tugPrice()))
                .getString();
        if (buttons.stream().noneMatch(button -> button.getMessage().getString().equals(tugLabel))) {
            return Optional.of("the screen has no " + tugLabel + " button with the tug's price (#1627)");
        }
        for (int i = 0; i < buttons.size(); i++) {
            for (int j = i + 1; j < buttons.size(); j++) {
                Button a = buttons.get(i);
                Button b = buttons.get(j);
                if (a.getX() < b.getX() + b.getWidth()
                        && b.getX() < a.getX() + a.getWidth()
                        && a.getY() < b.getY() + b.getHeight()
                        && b.getY() < a.getY() + a.getHeight()) {
                    return Optional.of(ClientChecks.labelOf(a) + " overlaps " + ClientChecks.labelOf(b));
                }
            }
        }
        for (Button button : buttons) {
            Optional<String> problem = ClientChecks.buttonLeavesScreen(screen, button)
                    .or(() -> button.getY() < screen.headerBottom()
                            ? Optional.of(ClientChecks.labelOf(button) + " starts at " + button.getY()
                                    + ", above the header text that ends at " + screen.headerBottom())
                            : Optional.empty())
                    .or(() -> ClientChecks.labelClipped(button));
            if (problem.isPresent()) {
                return problem;
            }
        }
        List<DrawnText.Drawn> priceLines = HangarDrawn.priceLines(screen);
        List<DrawnText.Drawn> moleLines = HangarDrawn.moleLines(screen, moleKey, moleArguments);
        if (moleLines.isEmpty()) {
            return Optional.of("the screen shows no line for " + moleKey);
        }
        // A wreck's own line gives the prices of bringing it home, and the price list gives way to it.
        boolean wreck = moleKey.endsWith(".wrecked") || moleKey.endsWith(".armed");
        if (priceLines.isEmpty() && !wreck) {
            return Optional.of("the screen shows no restore prices");
        }
        String prices =
                String.join(" ", priceLines.stream().map(DrawnText.Drawn::text).toList());
        HangarTuning.RestoreCost mole = HangarTuning.DEFAULT.restoreCost(Chassis.MOLE);
        HangarTuning.RestoreCost prospector = HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR);
        String einsteinium = OreRegistry.stack(OreType.EINSTEINIUM)
                .getHoverName()
                .getString()
                .toUpperCase(Locale.ROOT);
        String cicatrium =
                OreRegistry.stack(OreType.CICATRIUM).getHoverName().getString().toUpperCase(Locale.ROOT);
        if (!wreck
                && (!prices.contains("MOLE $" + Money.format(mole.money()) + ",")
                        || !prices.contains("PROSPECTOR $" + Money.format(prospector.money()))
                        || !prices.contains(einsteinium)
                        || prices.contains(cicatrium))) {
            return Optional.of("the restore prices read '" + prices + "', not a Mole for $"
                    + Money.format(mole.money()) + " alone and a Prospector for $"
                    + Money.format(prospector.money()) + " and " + einsteinium);
        }
        if (DrawnText.of(screen).stream().anyMatch(line -> line.text().contains("ADVANCE"))) {
            return Optional.of("the screen still shows the Company's advance (#1679): " + DrawnText.of(screen));
        }
        List<DrawnText.Drawn> drawn = new ArrayList<>(priceLines);
        drawn.addAll(moleLines);
        for (DrawnText.Drawn line : drawn) {
            Optional<String> problem = ClientChecks.textLeavesScreen(
                            screen, "the price line", line.box().x(), line.box().y(), line.text())
                    .or(() -> ClientChecks.textUnderButton(
                            "the price line", line.box().x(), line.box().y(), line.text(), buttons));
            if (problem.isPresent()) {
                return problem;
            }
        }
        return Optional.empty();
    }
}
