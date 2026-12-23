package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * The upgrade terminal sells a fuse for a building that is still shut (#2205), so a lost one never blocks. It needs no
 * pod. It refuses a buy that would do nothing: a building that is awake, and a fuse the buyer already carries.
 */
public final class FuseSale {
    /** Buy the fuse of the building whose {@link Building#id} is {@code args.building}. */
    public static final Identifier BUY = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "fuse_buy");

    public static final String BUILDING_KEY = "building";

    private FuseSale() {}

    static void init() {
        TerminalActions.register(TerminalTypes.UPGRADE_TERMINAL, BUY, FuseSale::buy);
        for (Building building : Building.values()) {
            TerminalWares.register(
                    TerminalTypes.UPGRADE_TERMINAL,
                    BUY,
                    ware(building),
                    "screen.deepcharter.upgrade.about.fuse." + building.id());
        }
    }

    /** The ware id of a building's fuse. */
    public static String ware(Building building) {
        return "fuse:" + building.id();
    }

    private static Optional<Component> buy(TerminalAction.Context context) {
        Optional<Building> named = context.args().getString(BUILDING_KEY).flatMap(Building::byId);
        if (named.isEmpty()) {
            return refusal("unknown");
        }
        Building building = named.get();
        if (!Buildings.isReadable(context.server())) {
            return refusal("unreadable");
        }
        if (Buildings.isAwake(context.server(), building)) {
            return refusal("awake");
        }
        Inventory inventory = context.player().getInventory();
        if (inventory.contains(stack -> stack.is(building.fuse()))) {
            return refusal("carried");
        }
        if (inventory.getFreeSlot() < 0) {
            return refusal("no_room");
        }
        Optional<CharterRefusal> unpaid =
                Charters.spend(context.server(), context.charter().orElseThrow().id(), building.fusePrice());
        if (unpaid.isPresent()) {
            return Optional.of(unpaid.get().message());
        }
        inventory.add(new ItemStack(building.fuse()));
        return Optional.empty();
    }

    private static Optional<Component> refusal(String reason) {
        return Optional.of(Component.translatable("message.deepcharter.fuse." + reason));
    }
}
