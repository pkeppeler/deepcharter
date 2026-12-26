package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * The repair station sells the catalysts that restores take (#1679), one at a time, at {@link
 * HangarPrices#catalyst}. Each wreck bay's locker holds the first for free; this is the way to a second restore, to a
 * locker that was sold or looted, and to a world whose lockers were opened before they held one. The price is
 * above the ore's sale value, so selling a catalyst and buying it back always loses money. Every refusal comes before
 * the spend.
 */
public final class CatalystShop {
    /** Buy one of the catalyst ore {@code args.ore}, an ore item id. */
    public static final Identifier BUY_CATALYST = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "buy_catalyst");

    public static final String ORE_KEY = "ore";

    private CatalystShop() {}

    static void init() {
        TerminalActions.register(TerminalTypes.REPAIR_STATION, BUY_CATALYST, CatalystShop::buy);
        for (HangarTuning.Catalyst catalyst : HangarTuning.DEFAULT.catalysts()) {
            TerminalWares.register(
                    TerminalTypes.REPAIR_STATION,
                    BUY_CATALYST,
                    ware(catalyst),
                    "screen.deepcharter.hangar.about.catalyst."
                            + catalyst.ore().itemId().getPath());
        }
    }

    /** The ware id of a catalyst the station sells. */
    public static String ware(HangarTuning.Catalyst catalyst) {
        return "catalyst:" + catalyst.ore().itemId().getPath();
    }

    private static Optional<Component> buy(TerminalAction.Context context) {
        Optional<Identifier> ore = context.args().getString(ORE_KEY).map(Identifier::tryParse);
        Optional<HangarTuning.Catalyst> catalyst = HangarTuning.DEFAULT.catalysts().stream()
                .filter(sold -> ore.isPresent() && sold.ore().itemId().equals(ore.get()))
                .findFirst();
        if (catalyst.isEmpty()) {
            return Optional.of(Component.translatable("message.deepcharter.repair.unknown_item"));
        }
        ItemStack stack = OreRegistry.stack(catalyst.get().ore());
        Inventory inventory = context.player().getInventory();
        // Checked first: add() keeps only what fits, and the money is not given back.
        if (inventory.getFreeSlot() < 0 && inventory.getSlotWithRemainingSpace(stack) < 0) {
            return Optional.of(Component.translatable("message.deepcharter.repair.no_room"));
        }
        Optional<CharterRefusal> unpaid = Charters.spend(
                context.server(),
                context.charter().orElseThrow().id(),
                HangarPrices.catalyst(catalyst.get().ore()).price());
        if (unpaid.isPresent()) {
            return Optional.of(unpaid.get().message());
        }
        inventory.add(stack);
        // Not stack.getItem(): add() empties the stack.
        Terminals.say(
                context.player(),
                Terminals.packed(
                        context.player(), OreRegistry.item(catalyst.get().ore())));
        return Optional.empty();
    }
}
