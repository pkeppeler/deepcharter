package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.HangarDrawn;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Client GameTest for #222, #1595 and #1681: the hangar console shows the price of every action, the state of the
 * player's Mole and the Move Parts row inside the screen, at the GUI size of an 854 by 480 window (about 427 by 240)
 * and at 320 by 240, the smallest GUI.
 */
public class HangarClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            // The advance line shows while the charter has advance left, and is gone once it is used.
            // Each state of the player's Mole has its own status line, which must fit as the others do.
            record Shown(
                    int advanceLeft,
                    HangarView.MoleState mole,
                    int writeOffTicksLeft,
                    int armedTicksLeft,
                    String key,
                    int arguments) {}
            for (Shown shown : new Shown[] {
                new Shown(3, HangarView.MoleState.NONE, 0, 0, "screen.deepcharter.hangar.mole.none", 0),
                new Shown(0, HangarView.MoleState.WORKING, 0, 0, "screen.deepcharter.hangar.mole.working", 0),
                new Shown(3, HangarView.MoleState.WRECKED, 0, 0, "screen.deepcharter.hangar.mole.wrecked", 0),
                // Armed for five minutes, so the screen is still armed when the test has looked.
                new Shown(3, HangarView.MoleState.WRECKED, 0, 6_000, "screen.deepcharter.hangar.mole.armed", 2),
                new Shown(
                        0, HangarView.MoleState.WRITING_OFF, 24_000, 0, "screen.deepcharter.hangar.mole.writing_off", 1)
            }) {
                int advanceLeft = shown.advanceLeft();
                TerminalView view = new TerminalView(
                        BlockPos.ZERO,
                        HangarTerminal.TYPE.id(),
                        Optional.<TerminalFeature>of(new HangarView(
                                advanceLeft, shown.mole(), shown.writeOffTicksLeft(), shown.armedTicksLeft())),
                        List.of());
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
                            "with " + advanceLeft + " advance left, at " + size[0] + " by " + size[1],
                            context.computeOnClient(
                                    client -> problem(screen, advanceLeft, shown.key(), shown.arguments())));
                }
            }
            context.setScreen(() -> null);
        }
    }

    /**
     * Every button and price, advance or Mole status line lies inside the screen, a button holds its whole label, and
     * no price line is under a button.
     */
    private static Optional<String> problem(HangarScreen screen, int advanceLeft, String moleKey, int moleArguments) {
        Font font = Minecraft.getInstance().font;
        List<Button> buttons = ClientChecks.buttons(screen);
        String moveLabel =
                Component.translatable("screen.deepcharter.hangar.move_parts").getString();
        if (buttons.stream().noneMatch(button -> button.getMessage().getString().equals(moveLabel))) {
            return Optional.of("the screen has no " + moveLabel + " button (#1681)");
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
        List<DrawnText.Drawn> advanceLines = HangarDrawn.advanceLines(screen);
        List<DrawnText.Drawn> moleLines = HangarDrawn.moleLines(screen, moleKey, moleArguments);
        if (moleLines.isEmpty()) {
            return Optional.of("the screen shows no line for " + moleKey);
        }
        if (priceLines.isEmpty()) {
            return Optional.of("the screen shows no restore prices");
        }
        if (advanceLeft > 0 == advanceLines.isEmpty()) {
            return Optional.of(
                    "with " + advanceLeft + " advance left the screen shows " + advanceLines.size() + " advance lines");
        }
        if (priceLines.stream().anyMatch(advanceLines::contains)) {
            return Optional.of("the advance runs on in the price lines " + priceLines);
        }
        if (!advanceLines.isEmpty()) {
            int lastPrice =
                    priceLines.stream().mapToInt(line -> line.box().y()).max().orElseThrow();
            int firstAdvance =
                    advanceLines.stream().mapToInt(line -> line.box().y()).min().orElseThrow();
            if (firstAdvance < lastPrice + font.lineHeight) {
                return Optional.of("the advance starts at " + firstAdvance
                        + ", not on a line of its own below the prices that end at " + (lastPrice + font.lineHeight));
            }
        }
        List<DrawnText.Drawn> drawn = new ArrayList<>(priceLines);
        drawn.addAll(advanceLines);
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
