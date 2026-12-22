package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterSidebar;
import io.github.pkeppeler.deepcharter.charter.CharterTuning;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.NumberFormat;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #1940: every charter has a row on the charters' sidebar objective, its name and its balance.
 * Founding a charter adds its row at $0, a sale at the ore processor moves the row to the new balance, a charter whose
 * last member left keeps its row, and a rebuild drops a row whose charter is gone. The sidebar slot stays as a host
 * left it, and a long name is cut without splitting an emoji (#2012). The scoreboard is the world's, shared by every
 * test, so each test reads only its own charter's row.
 */
public class CharterSidebarTest {
    @GameTest
    public void foundingAddsARowAndASaleMovesIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        RepairState fresh = new RepairState();
        WorldData.with(server, RepairState.TYPE, fresh, () -> {
            // The processor's repair waits on the fuel pump's.
            for (TerminalType type : List.of(TerminalTypes.FUEL_PUMP, TerminalTypes.ORE_PROCESSOR)) {
                type.parts().forEach(part -> fresh.insert(type, part));
            }
            MockPlayer mock = MockPlayers.join(helper, "Scorekeeper");
            ServerPlayer player = mock.player();
            player.setGameMode(GameType.SURVIVAL);
            String name = "Ledger " + UUID.randomUUID().toString().substring(0, 8);
            if (Charters.found(server, player.getUUID(), name).isPresent()) {
                throw failure(helper, "founding %s should succeed", name);
            }
            Charter founded =
                    Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
            expectRow(helper, server, founded, 0, "a new charter");
            // The test world's sidebar slot was empty when the objective was first made, so it holds the charters'.
            Objective shown = server.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
            if (shown == null || !shown.getName().equals(CharterSidebar.OBJECTIVE)) {
                throw failure(helper, "the sidebar should show the charters' accounts, got %s", shown);
            }

            BlockPos processor = helper.absolutePos(new BlockPos(2, 1, 2));
            TerminalBlock.place(
                    helper.getLevel(),
                    processor,
                    TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(),
                    3);
            Vec3 centre = Vec3.atCenterOf(processor);
            mock.teleportTo(
                    helper.getLevel(), new Vec3(centre.x + 2, centre.y - player.getEyeHeight(), centre.z), 0, 0);
            player.getInventory().add(OreRegistry.stack(OreType.GOLDIUM));
            player.getInventory().add(OreRegistry.stack(OreType.EINSTEINIUM));
            Optional<TerminalRefusal> refusal =
                    Terminals.act(player, processor, OreProcessor.SELL_INVENTORY, new CompoundTag());
            if (refusal.isPresent()) {
                throw failure(helper, "selling at the processor should succeed, was refused: %s", refusal.get());
            }
            long paid = (long) OreType.GOLDIUM.value() + OreType.EINSTEINIUM.value();
            Charter sold = Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
            if (sold.account() != paid) {
                throw failure(helper, "the sale should pay %s into the account, got %s", paid, sold.account());
            }
            expectRow(helper, server, sold, paid, "after a sale");

            // The founder leaves: the charter goes dormant with nobody on it, and its row stays.
            if (Charters.leave(server, player.getUUID()).isPresent()) {
                throw failure(helper, "the founder should be able to leave");
            }
            expectRow(helper, server, Charters.findOrThrow(server, sold.id()).orElseThrow(), paid, "a dormant charter");
        });
        helper.succeed();
    }

    /**
     * A host who removes the objective, or resets its rows, gets every charter's row back on the next change, not only
     * the changed charter's. A name past {@link CharterSidebar#NAME_CHARS} is cut, with an ellipsis. The test does all
     * its work in one tick, so no other test sees the objective missing.
     */
    @GameTest
    public void aChangeAfterAHostRemovesOrResetsTheRowsRebuildsEveryRow(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Scoreboard scoreboard = server.getScoreboard();
        String suffix = UUID.randomUUID().toString().substring(0, 4);
        Charter changed = foundOffline(helper, server, "Payer " + suffix);
        String longName = ("Longwinded Ledger Keepers " + suffix + "WWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWW")
                .substring(0, CharterTuning.DEFAULT.maxNameLength());
        Charter untouched = foundOffline(helper, server, longName);

        scoreboard.removeObjective(CharterSidebar.objective(scoreboard));
        deposit(helper, server, changed, 40);
        expectRow(helper, server, changed, 40, "after the objective was removed");
        expectRow(helper, server, untouched, 0, "an unchanged charter after the objective was removed");

        Objective objective = CharterSidebar.objective(scoreboard);
        for (PlayerScoreEntry entry : List.copyOf(scoreboard.listPlayerScores(objective))) {
            scoreboard.resetSinglePlayerScore(ScoreHolder.forNameOnly(entry.owner()), objective);
        }
        deposit(helper, server, changed, 2);
        expectRow(helper, server, changed, 42, "after the rows were reset");
        expectRow(helper, server, untouched, 0, "an unchanged charter after the rows were reset");
        helper.succeed();
    }

    /**
     * A host's own objective in the sidebar slot survives the mod remaking its objective (ADR 0173): the host removes
     * the charters' objective, a balance change makes it again, and the slot still holds the host's. Mutation run:
     * without the empty-slot guard in {@link CharterSidebar#objective} the remade objective takes the slot and this
     * fails (#2012). All in one tick, and the slot is put back after, so no other test sees the change.
     */
    @GameTest
    public void remakingTheObjectiveLeavesAHostObjectiveInTheSlot(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Scoreboard scoreboard = server.getScoreboard();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Charter charter = foundOffline(helper, server, "Host slot " + suffix);
        Objective host = scoreboard.addObjective(
                "host_" + suffix,
                ObjectiveCriteria.DUMMY,
                Component.literal("Host"),
                ObjectiveCriteria.RenderType.INTEGER,
                false,
                null);
        Runnable restore = slotRestorer(scoreboard);
        try {
            scoreboard.removeObjective(CharterSidebar.objective(scoreboard));
            scoreboard.setDisplayObjective(DisplaySlot.SIDEBAR, host);
            deposit(helper, server, charter, 5);
            expectRow(helper, server, charter, 5, "after the objective was remade");
            expectSlot(helper, scoreboard, host, "remaking the charters' objective");
        } finally {
            restore.run();
            scoreboard.removeObjective(host);
        }
        helper.succeed();
    }

    /**
     * A sidebar slot a host cleared stays clear while the charters' objective exists (ADR 0173): neither a server
     * start's rebuild nor a balance change puts the objective back in it. This pins the early return in
     * {@link CharterSidebar#objective} when the objective already exists; it does not test the empty-slot guard, which
     * runs only when the objective is made (the host-objective case above does). All in one tick, and the slot is put
     * back after, so no other test sees the change.
     */
    @GameTest
    public void aClearedSlotStaysClearAcrossARebuildAndAChange(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Scoreboard scoreboard = server.getScoreboard();
        Charter charter = foundOffline(
                helper, server, "Clear slot " + UUID.randomUUID().toString().substring(0, 8));
        Runnable restore = slotRestorer(scoreboard);
        try {
            scoreboard.setDisplayObjective(DisplaySlot.SIDEBAR, null);
            CharterSidebar.rebuild(server);
            expectSlot(helper, scoreboard, null, "a server start's rebuild");
            deposit(helper, server, charter, 5);
            expectRow(helper, server, charter, 5, "after a change with the slot cleared");
            expectSlot(helper, scoreboard, null, "a balance change");
        } finally {
            restore.run();
        }
        helper.succeed();
    }

    /** Puts the sidebar slot back on the objective it shows now, found again by name in case it was remade. */
    private static Runnable slotRestorer(Scoreboard scoreboard) {
        @Nullable Objective before = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
        @Nullable String name = before == null ? null : before.getName();
        return () -> scoreboard.setDisplayObjective(
                DisplaySlot.SIDEBAR, name == null ? null : scoreboard.getObjective(name));
    }

    private static void expectSlot(
            GameTestHelper helper, Scoreboard scoreboard, @Nullable Objective expected, String after) {
        @Nullable Objective shown = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (shown != expected) {
            throw failure(
                    helper,
                    "%s should leave the sidebar slot %s, got %s",
                    after,
                    expected == null ? "clear" : "on the host's objective " + expected.getName(),
                    shown == null ? "clear" : shown.getName());
        }
    }

    /**
     * A long name is cut by code points, so an emoji whose two UTF-16 units are the name's 13th and 14th is kept whole
     * before the ellipsis, never split into a lone surrogate (#2012). Mutation run: the old {@code substring(0, 13)}
     * cut fails it.
     */
    @GameTest
    public void aCutNameNeverSplitsAnEmoji(GameTestHelper helper) {
        String emoji = "\uD83D\uDE00";
        String name = "A".repeat(12) + emoji + "tail";
        String shown = CharterSidebar.shownName(name);
        String expected = "A".repeat(12) + emoji + "\u2026";
        if (!shown.equals(expected)) {
            throw failure(helper, "%s should be cut to %s, got %s", name, expected, shown);
        }
        helper.succeed();
    }

    private static Charter foundOffline(GameTestHelper helper, MinecraftServer server, String name) {
        UUID founder = UUID.randomUUID();
        if (Charters.found(server, founder, name).isPresent()) {
            throw failure(helper, "founding %s should succeed", name);
        }
        return Charters.charterOfOrThrow(server, founder).orElseThrow();
    }

    private static void deposit(GameTestHelper helper, MinecraftServer server, Charter charter, long amount) {
        if (Charters.deposit(server, charter.id(), amount).isPresent()) {
            throw failure(helper, "depositing %s into %s should succeed", amount, charter.name());
        }
    }

    @GameTest
    public void aRebuildDropsARowWhoseCharterIsGone(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Scoreboard scoreboard = server.getScoreboard();
        Objective objective = CharterSidebar.objective(scoreboard);
        ScoreHolder stray = ScoreHolder.forNameOnly(UUID.randomUUID().toString());
        scoreboard.getOrCreatePlayerScore(stray, objective, true).set(7);
        CharterSidebar.rebuild(server);
        if (scoreboard.getPlayerScoreInfo(stray, objective) != null) {
            throw failure(helper, "a rebuild should drop the row of a charter that does not exist");
        }
        helper.succeed();
    }

    @GameTest
    public void aCharterInDebtHasASecondRowUnderItUntilTheDebtIsPaid(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID director = UUID.randomUUID();
        String name = "Owing " + director.toString().substring(0, 6);
        if (Charters.found(server, director, name).isPresent()) {
            throw failure(helper, "founding should succeed");
        }
        Charter charter = Charters.findByName(server, name).orElseThrow();
        Scoreboard scoreboard = server.getScoreboard();
        Objective objective = CharterSidebar.objective(scoreboard);
        if (Charters.borrow(server, charter.id(), 2_000).isPresent()) {
            throw failure(helper, "borrowing should succeed");
        }
        ReadOnlyScoreInfo owed = scoreboard.getPlayerScoreInfo(CharterSidebar.debtHolder(charter), objective);
        NumberFormat format = owed == null ? null : owed.numberFormat();
        if (owed == null || format == null || !format.format(owed.value()).equals(CharterSidebar.debt(2_000))) {
            throw failure(helper, "the debt should have a row of its own, got %s", owed);
        }
        if (Charters.sell(server, charter.id(), 4_000).isPresent()) {
            throw failure(helper, "selling should succeed");
        }
        if (scoreboard.getPlayerScoreInfo(CharterSidebar.debtHolder(charter), objective) != null) {
            throw failure(helper, "a paid debt should lose its row");
        }
        helper.succeed();
    }

    /** {@code charter}'s row shows its name and {@code balance}, exactly, and sorts by it. */
    private static void expectRow(
            GameTestHelper helper, MinecraftServer server, Charter charter, long balance, String when) {
        Scoreboard scoreboard = server.getScoreboard();
        Objective objective = scoreboard.getObjective(CharterSidebar.OBJECTIVE);
        if (objective == null) {
            throw failure(helper, "%s: the charters' objective should exist", when);
        }
        ReadOnlyScoreInfo row = scoreboard.getPlayerScoreInfo(CharterSidebar.holder(charter), objective);
        if (row == null) {
            throw failure(helper, "%s: %s should have a row on the sidebar", when, charter.name());
        }
        String shown = scoreboard.listPlayerScores(objective).stream()
                .filter(entry ->
                        entry.owner().equals(CharterSidebar.holder(charter).getScoreboardName()))
                .findFirst()
                .orElseThrow()
                .ownerName()
                .getString();
        NumberFormat format = row.numberFormat();
        Component money = format == null ? Component.empty() : format.format(row.value());
        Component expectedMoney = CharterSidebar.money(balance);
        String expectedName = CharterSidebar.shownName(charter.name());
        if (codePoints(charter.name()) > CharterSidebar.NAME_CHARS
                && (codePoints(expectedName) != CharterSidebar.NAME_CHARS || !expectedName.endsWith("\u2026"))) {
            throw failure(
                    helper,
                    "%s: a long name should be cut to %s characters, got %s",
                    when,
                    CharterSidebar.NAME_CHARS,
                    expectedName);
        }
        if (row.value() != balance || !shown.equals(expectedName) || !money.equals(expectedMoney)) {
            throw failure(
                    helper,
                    "%s: the row should read %s %s (score %s), got %s %s (score %s)",
                    when,
                    expectedName,
                    expectedMoney,
                    balance,
                    shown,
                    money,
                    row.value());
        }
    }

    private static int codePoints(String text) {
        return text.codePointCount(0, text.length());
    }
}
