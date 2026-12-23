package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.SaleSplit;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.market.ProcessorView;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * #2272, #2277: a charter's debt is said where its money is: by {@code charter info} and {@code list}, and the split of
 * a sale is the one the sale makes.
 */
public class DebtShownTest {
    @GameTest
    public void infoAndListSayWhatTheCharterOwes(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "DebtReader");
        UUID id = director.player().getUUID();
        String name = "Owes " + UUID.randomUUID().toString().substring(0, 8);
        if (Charters.found(server, id, name).isPresent()) {
            throw failure(helper, "founding %s should succeed", name);
        }
        Charter charter = Charters.charterOfOrThrow(server, id).orElseThrow();
        expectStart(
                helper, name + ": 1 person, 0 applications, account $0, deepest point", run(server, director, "info"));
        expectStart(helper, name + ": 1 person, account $0", run(server, director, "list"));

        if (Charters.borrow(server, charter.id(), 12_345).isPresent()) {
            throw failure(helper, "borrowing should succeed");
        }
        expectStart(
                helper,
                name + ": 1 person, 0 applications, account $0, owes $12,345, deepest point",
                run(server, director, "info"));
        expectStart(helper, name + ": 1 person, account $0, owes $12,345", run(server, director, "list"));

        if (Charters.leave(server, id).isEmpty()) {
            throw failure(helper, "the last member of a charter that owes should not be able to leave");
        }
        helper.succeed();
    }

    @GameTest
    public void theSplitOfAnOddPriceAndOfTheLastOfTheDebt(GameTestHelper helper) {
        // Half of $901, rounded up, pays the debt.
        expectSplit(helper, SaleSplit.of(901, 2_000), 450, 451, 1_549);
        // $200 is left of the debt, less than half of $900: the rest goes to the account.
        expectSplit(helper, SaleSplit.of(900, 200), 700, 200, 0);
        expectSplit(helper, SaleSplit.of(900, 450), 450, 450, 0);
        expectSplit(helper, SaleSplit.of(900, 0), 900, 0, 0);
        expectSplit(helper, SaleSplit.of(Long.MAX_VALUE, 1), Long.MAX_VALUE - 1, 1, 0);
        helper.succeed();
    }

    @GameTest
    public void theViewCarriesWhatASaleWouldBringInAndTellsItsSplitOnce(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldData.with(server, TownPower.TYPE, TownPowers.on(), () -> {
            MockPlayer mock = MockPlayers.join(helper, "DebtSeller");
            ServerPlayer player = mock.player();
            player.setGameMode(GameType.SURVIVAL);
            String name = "Sells " + UUID.randomUUID().toString().substring(0, 8);
            if (Charters.found(server, player.getUUID(), name).isPresent()) {
                throw failure(helper, "founding %s should succeed", name);
            }
            CharterId id = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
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
            long paid = (long) OreType.GOLDIUM.value() + OreType.EINSTEINIUM.value();
            if (Charters.borrow(server, id, 2_001).isPresent()) {
                throw failure(helper, "borrowing should succeed");
            }

            ProcessorView before = view(server, player, processor);
            if (before.sales().carried() != paid || before.sales().last().isPresent()) {
                throw failure(helper, "before the press the view carries %s and no sale, got %s", paid, before.sales());
            }
            SaleSplit expected = SaleSplit.of(paid, 2_001);
            Optional<TerminalRefusal> refusal =
                    Terminals.act(player, processor, OreProcessor.SELL_INVENTORY, new CompoundTag());
            if (refusal.isPresent()) {
                throw failure(helper, "selling should succeed, was refused: %s", refusal.get());
            }
            Charter sold = Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
            if (sold.account() != expected.toAccount() || sold.debt() != expected.stillOwed()) {
                throw failure(helper, "the sale should divide as %s shows, got %s", expected, sold);
            }
            // A mock player is sent no view, so the next one made here is the sale's own.
            ProcessorView answer = view(server, player, processor);
            if (answer.sales().carried() != 0 || !answer.sales().last().equals(Optional.of(expected))) {
                throw failure(helper, "the sale's view should say %s, got %s", expected, answer.sales());
            }
            ProcessorView later = view(server, player, processor);
            if (later.sales().last().isPresent()) {
                throw failure(helper, "the split is told in the sale's own view only, got %s", later.sales());
            }
        });
        helper.succeed();
    }

    private static ProcessorView view(MinecraftServer server, ServerPlayer player, BlockPos processor) {
        return OreProcessor.view(server, player, Charters.charterOfOrThrow(server, player.getUUID()), processor);
    }

    private static void expectSplit(
            GameTestHelper helper, SaleSplit split, long toAccount, long toDebt, long stillOwed) {
        if (split.toAccount() != toAccount || split.toDebt() != toDebt || split.stillOwed() != stillOwed) {
            throw failure(
                    helper,
                    "expected %s to the account, %s to the debt, %s owed, got %s",
                    toAccount,
                    toDebt,
                    stillOwed,
                    split);
        }
    }

    private static void expectStart(GameTestHelper helper, String expected, List<String> lines) {
        if (lines.stream().noneMatch(line -> line.startsWith(expected))) {
            throw failure(helper, "expected a line starting \"%s\", got %s", expected, lines);
        }
    }

    /** Runs {@code /deepcharter charter <arguments>} as {@code player}, a game master, and returns what it said. */
    private static List<String> run(MinecraftServer server, MockPlayer player, String arguments) {
        List<String> messages = new ArrayList<>();
        CommandSource recorder = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                messages.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        CommandSourceStack source = player.player()
                .createCommandSourceStack()
                .withPermission(LevelBasedPermissionSet.GAMEMASTER)
                .withSource(recorder);
        server.getCommands().performPrefixedCommand(source, "deepcharter charter " + arguments);
        return messages;
    }
}
