package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.records.RecordsScreen;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.records.RecordsTerminal;
import io.github.pkeppeler.deepcharter.records.RecordsView;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;

/**
 * Client test for #2207: the records board holds one charter or twelve with the longest names, at the default window
 * and at the smallest GUI the game supports, and scrolls to the last of them.
 */
@SuppressWarnings("UnstableApiUsage")
public class RecordsClientTest implements FabricClientGameTest {
    private static final int CHARTERS = 12;
    private static final String LONG_NAME = "WWWWWWWWWWWWWWWWWWWWWWWWWWWW";

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getConnection().waitForChunksRender();
            int scale =
                    context.computeOnClient(client -> client.options.guiScale().get());
            try {
                for (int[] size : new int[][] {{854, 480, 2}, {640, 480, 2}, {1708, 960, 4}}) {
                    check(context, 0, size[0] + "x" + size[1]);
                    context.getInput().resizeWindow(size[0], size[1]);
                    context.runOnClient(client -> client.options.guiScale().set(size[2]));
                    String window = size[0] + "x" + size[1] + " at GUI scale " + size[2];
                    check(context, 1, window);
                    check(context, CHARTERS, window);
                }
                theFootFollowsTheDebt(context, singleplayer);
            } finally {
                context.getInput().resizeWindow(854, 480);
                context.runOnClient(client -> client.options.guiScale().set(scale));
                context.setScreen(() -> null);
            }
        }
    }

    /** A debt that changes while the board is open reaches its foot, with no new view from the server. */
    private static void theFootFollowsTheDebt(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        CharterId charter = singleplayer.getServer().computeOnServer(server -> {
            UUID player = server.getPlayerList().getPlayers().getFirst().getUUID();
            if (Charters.found(server, player, "Debtors").isPresent()) {
                throw new AssertionError("founding should succeed");
            }
            CharterId id =
                    Charters.charterOfOrThrow(server, player).orElseThrow().id();
            if (TestMoney.borrow(server, id, 500).isPresent()) {
                throw new AssertionError("the loan should be made");
            }
            return id;
        });
        TerminalView view = new TerminalView(
                BlockPos.ZERO,
                RecordsTerminal.TYPE.id(),
                Optional.of(new RecordsView(entries(1))),
                List.of(),
                PodChoice.NONE);
        context.setScreen(() -> TerminalScreens.create(view));
        ClientWait.screen(context, RecordsScreen.class);
        RecordsScreen screen = context.computeOnClient(client -> ClientSession.screen(client, RecordsScreen.class));
        ClientWait.until(
                context,
                "the foot saying $500 is owed",
                client -> String.join(" ", screen.footLines()).contains("$500"),
                client -> "foot " + screen.footLines());
        singleplayer.getServer().runOnServer(server -> {
            if (TestMoney.borrow(server, charter, 250).isPresent()) {
                throw new AssertionError("the second loan should be made");
            }
        });
        ClientWait.until(
                context,
                "the foot following the debt to $750",
                client -> String.join(" ", screen.footLines()).contains("$750"),
                client -> "foot " + screen.footLines());
    }

    private static void check(ClientGameTestContext context, int charters, String window) {
        TerminalView view = new TerminalView(
                BlockPos.ZERO,
                RecordsTerminal.TYPE.id(),
                Optional.of(new RecordsView(entries(charters))),
                List.of(),
                PodChoice.NONE);
        context.setScreen(() -> TerminalScreens.create(view));
        context.waitTicks(2); // tick-wait: the screen lays out when it opens
        RecordsScreen screen = context.computeOnClient(client -> ClientSession.screen(client, RecordsScreen.class));
        if (!context.computeOnClient(client -> screen.layoutFits())) {
            throw new AssertionError("the board does not fit at " + window);
        }
        List<String> first = context.computeOnClient(client -> screen.shownLines());
        if (charters == 0) {
            if (!first.isEmpty()) {
                throw new AssertionError("a board with no charters lists none, got " + first);
            }
            return;
        }
        // The last one founded is the reader's: it is marked, and on screen as the board opens.
        if (first.stream().noneMatch(line -> line.startsWith("> " + charters + " "))) {
            throw new AssertionError("the reader's own charter is marked and shown, got " + first);
        }
        context.takeScreenshot("records-%d-%s".formatted(charters, window.replace(' ', '-')));
        if (charters > 1) {
            if (!context.computeOnClient(client -> screen.footLines())
                    .getFirst()
                    .startsWith("*")) {
                throw new AssertionError("a late count says from when");
            }
            for (int i = 0; i < charters; i++) {
                context.getInput().scroll(1);
            }
            context.waitTicks(2); // tick-wait: the wheel turns over frames
            List<String> last = context.computeOnClient(client -> screen.shownLines());
            if (last.stream().noneMatch(line -> line.startsWith("1 "))) {
                throw new AssertionError("the wheel reaches the first charter at " + window + ", got " + last);
            }
            context.takeScreenshot("records-%d-%s-end".formatted(charters, window.replace(' ', '-')));
        }
    }

    /** Charters with the longest names and the widest figures; all but the first are older than the board. */
    private static List<RecordsView.Entry> entries(int count) {
        List<RecordsView.Entry> entries = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            String name = (i + " " + LONG_NAME + "WWWW").substring(0, 32);
            entries.add(new RecordsView.Entry(
                    name,
                    i % 3 == 0,
                    4_096,
                    Optional.of(99_999_999L),
                    Optional.of(999),
                    Optional.of(999),
                    Optional.of(8),
                    i != 1,
                    i == count));
        }
        return entries;
    }
}
