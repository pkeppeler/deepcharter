package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.menu.SlotRule;
import io.github.pkeppeler.deepcharter.menu.SlottedMenu;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Server GameTests for the shift-click routing of {@link SlottedMenu}, over a menu of its own (#2407). */
public class SlottedMenuTest {
    private static final Component NO_MORE = Component.literal("no more");
    private static final Component PLAIN = Component.literal("the plain slot is full");

    /** Two typed slots over one container: the first is the one under test, the second takes anything. */
    private static final class TwoSlots extends SlottedMenu {
        private final SimpleContainer typed = new SimpleContainer(2);
        private boolean firstActive = true;

        private TwoSlots(Inventory inventory, Optional<Component> first, Optional<Component> second) {
            super(MenuType.GENERIC_9x1, 1);
            addRuleSlot(
                    typed,
                    0,
                    0,
                    0,
                    SlotRule.of(stack -> true, stack -> Component.empty()).checked(stack -> first));
            addRuleSlot(
                    typed,
                    1,
                    0,
                    0,
                    SlotRule.of(stack -> true, stack -> Component.empty()).checked(stack -> second));
            addPlayerInventory(inventory, 0);
        }

        @Override
        protected boolean active(RuleSlot slot) {
            return slot.getContainerSlot() != 0 || firstActive;
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        private void shiftClickDirt(Player player) {
            clicked(SlotClicks.inventorySlot(this, Items.DIRT).index, 0, ContainerInput.QUICK_MOVE, player);
        }
    }

    private static ServerPlayer join(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        TestCleanups.onFinish(helper, mock::leave);
        ServerPlayer player = mock.player();
        player.getInventory().add(new ItemStack(Items.DIRT, 5));
        return player;
    }

    @GameTest
    public void aSlotThatHoldsAnItemAndRefusesMoreGainsNothingFromAShiftClick(GameTestHelper helper) {
        ServerPlayer player = join(helper, "slot-refuses");
        TwoSlots menu = new TwoSlots(player.getInventory(), Optional.of(NO_MORE), Optional.empty());
        menu.typed.setItem(0, new ItemStack(Items.DIRT, 2));
        menu.shiftClickDirt(player);
        expect(
                helper,
                menu.typed.getItem(0).getCount() == 2 && menu.typed.getItem(1).getCount() == 5,
                "the refusing slot should keep 2 and the next take 5, got %s and %s",
                menu.typed.getItem(0),
                menu.typed.getItem(1));
        helper.succeed();
    }

    /** A slot that is not there is not drawn: it takes nothing, and its reason is not the one the player reads. */
    @GameTest
    public void anInactiveSlotTakesNothingAndGivesNoReason(GameTestHelper helper) {
        ServerPlayer player = join(helper, "slot-inactive");
        TwoSlots takes = new TwoSlots(player.getInventory(), Optional.empty(), Optional.of(PLAIN));
        takes.firstActive = false;
        takes.shiftClickDirt(player);
        expect(helper, takes.typed.isEmpty(), "an inactive slot took %s", takes.typed.getItem(0));

        TwoSlots refuses = new TwoSlots(player.getInventory(), Optional.of(NO_MORE), Optional.of(PLAIN));
        refuses.firstActive = false;
        refuses.shiftClickDirt(player);
        expect(
                helper,
                refuses.refusal().equals(Optional.of(PLAIN)),
                "the reason should be the slot that is there, got %s",
                refuses.refusal());
        helper.succeed();
    }
}
