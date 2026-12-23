package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * The upgrade terminal sells a fuse for a building that is still shut (#2205), so a lost one never blocks. It needs no
 * pod. It is a replacement: a building's fuse is for sale only once it has turned up in the dig ({@link FuseFinds}),
 * or once the buyer's charter has gone past where it turns up ({@link #wentPast}). It refuses a buy that would do
 * nothing: a building that is awake, and a fuse the buyer already carries.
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

    /** The fuses sold before anything has turned them up. */
    private static Set<Building> soldFromTheStart() {
        Set<Building> early = EnumSet.noneOf(Building.class);
        early.add(Building.PAY_OFFICE); // #2204 (the first tow) deletes this line
        return early;
    }

    /** Whether the terminal sells {@code building}'s fuse to {@code charter}, asked in {@code level}. */
    public static boolean forSale(ServerLevel level, Charter charter, Building building) {
        return Buildings.stands(level.getServer(), building) && forSale(level, charter, building, soldFromTheStart());
    }

    private static boolean forSale(ServerLevel level, Charter charter, Building building, Set<Building> early) {
        return early.contains(building)
                || FuseFinds.get(level.getServer()).turnedUp(building)
                || wentPast(level, charter, layerOf(building));
    }

    /**
     * Whether {@code charter} has gone past the layer a fuse turns up in, as {@code level} lays the chain out: it has
     * reached the layer below it. A world with no layer for the fuse to turn up in sells it once the charter has
     * reached that world's last layer, because a fuse is never a story lock. Where the fuse's own layer is the last
     * one there is no going past it, so only turning up opens the sale; no building planned so far is there. Never
     * throws.
     */
    // test-seam: BuildingTest asks for fuses in layers no building's is in yet
    public static boolean wentPast(Level level, Charter charter, int fuseLayer) {
        int last = LayerChain.layerCount(level);
        if (last == 0) {
            return true;
        }
        return fuseLayer != last && charter.deepestPoint() >= LayerChain.topDepth(level, Math.min(fuseLayer + 1, last));
    }

    /** The layer {@code building}'s fuse turns up in. */
    private static int layerOf(Building building) {
        return FuseFinds.where(building)
                .map(where -> switch (where) {
                    case FuseFinds.Where.Dig dig -> dig.layer();
                    case FuseFinds.Where.Crate crate -> crate.layer();
                })
                // One found another way: the Pay Office's is aboard the first tow's wreck (#2204), in layer 1.
                .orElse(1);
    }

    private static Optional<Component> buy(TerminalAction.Context context) {
        return buy(context, soldFromTheStart());
    }

    /** As the action {@link #BUY}, selling {@code early} before anything has turned them up. */
    // test-seam: BuildingTest asks as the terminal will once #2204 has taken the Pay Office out of soldFromTheStart
    public static Optional<Component> buy(TerminalAction.Context context, Set<Building> early) {
        Optional<Building> named = context.args().getString(BUILDING_KEY).flatMap(Building::byId);
        if (named.isEmpty() || !Buildings.stands(context.server(), named.get())) {
            return refusal("unknown");
        }
        Building building = named.get();
        if (!Buildings.isReadable(context.server())) {
            return refusal("unreadable");
        }
        if (Buildings.isAwake(context.server(), building)) {
            return refusal("awake");
        }
        Charter charter = context.charter().orElseThrow();
        if (!forSale(context.player().level(), charter, building, early)) {
            return refusal("not_yet." + building.id());
        }
        Inventory inventory = context.player().getInventory();
        if (inventory.contains(stack -> stack.is(building.fuse()))) {
            return refusal("carried");
        }
        if (inventory.getFreeSlot() < 0) {
            return refusal("no_room");
        }
        Optional<CharterRefusal> unpaid = Charters.spend(context.server(), charter.id(), building.fusePrice());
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
