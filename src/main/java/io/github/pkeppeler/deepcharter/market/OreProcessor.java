package io.github.pkeppeler.deepcharter.market;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.SaleSplit;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.economy.Income;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.records.Records;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalNotices;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * The actions of the ore processor terminal: two sales of ore at {@link OutpostRates#orePrice} ({@link
 * OreType#value()} at the colony, less at depth), the withdrawal of ore from a pod's cargo into the pack (for the
 * units that ask for ore, #536), and the two uses of spoil, the Brickworks' services (#2206): the fuse into slag
 * brick and the press into salvage crates. Both are refused until the Brickworks has power. A sale is all or
 * nothing: the account is credited first, and the ore is taken once the credit went through, so a refused credit
 * (a full account) leaves the ore where it was. The terminal has already checked the player's range, the charter
 * and the town's power.
 */
public final class OreProcessor {
    /**
     * Sells the cargo of every pod the player may access parked at the processor ({@link Terminals#parkedPods}), which
     * {@link #notices} names.
     */
    public static final Identifier SELL_CARGO = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "sell_cargo");
    /** Sells every ore the player carries. */
    public static final Identifier SELL_INVENTORY =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "sell_inventory");

    /**
     * Fuses the spoil of every pod the player may access parked at the processor into slag brick, at a price for each
     * brick.
     */
    public static final Identifier FUSE_SPOIL = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "fuse_spoil");

    /**
     * Presses the spoil of every pod the player may access parked at the processor into salvage crates, at no price but
     * the spoil (#470).
     */
    public static final Identifier PRESS_CRATES = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "press_crates");

    /** Moves ore from the cargo of the pods parked at the processor into the player's pack, for no money (#536). */
    public static final Identifier WITHDRAW_ORE = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "withdraw_ore");
    /** The argument of {@link #WITHDRAW_ORE} that names the ore: the path of its item id, such as {@code bronzium}. */
    public static final String ORE_KEY = "ore";
    /** The argument of {@link #WITHDRAW_ORE} that says how many: at least 1. */
    public static final String COUNT_KEY = "count";

    /** How many pods the processor's notice names; it counts the rest. */
    private static final int NAMED_PODS = 2;

    /** Pods whose unreadable cargo was logged, so each is logged once. */
    private static final Set<PodEntity> SKIPPED_LOGGED = Collections.newSetFromMap(new WeakHashMap<>());

    /** The split of each player's last sale, until the view that answers it is made. */
    private static final Map<ServerPlayer, ProcessorView.Sales.Last> LAST_SALE = new WeakHashMap<>();

    /**
     * Who has sold the holds, or their pack, since they opened the page (#2534): a second press that finds nothing says
     * that it is sold, so that the sale does not read as failed.
     */
    private static final Set<ServerPlayer> SOLD_HOLDS = Collections.newSetFromMap(new WeakHashMap<>());

    private static final Set<ServerPlayer> SOLD_PACK = Collections.newSetFromMap(new WeakHashMap<>());

    private OreProcessor() {}

    static void register() {
        TerminalEvents.OPENED.register((server, type, player, pos) -> {
            SOLD_HOLDS.remove(player);
            SOLD_PACK.remove(player);
        });
    }

    public static Optional<Component> sellCargo(TerminalAction.Context context) {
        Charter charter = context.charter().orElseThrow();
        Level level = context.player().level();
        List<PodEntity> pods = podsAt(context, charter);
        if (pods.isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.no_pod"));
        }
        List<PodEntity> readable = new ArrayList<>();
        for (PodEntity pod : pods) {
            if (pod.cargo().isReadable()) {
                readable.add(pod);
            } else if (SKIPPED_LOGGED.add(pod)) {
                DeepCharter.LOGGER.error("Pod {}: cargo unreadable, not sold", pod.getUUID());
            }
        }
        int skipped = pods.size() - readable.size();
        if (readable.isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.unreadable_cargo"));
        }
        Tally tally = tallyHolds(level, context.pos().getY(), readable);
        if (tally.isEmpty() && skipped == 0 && SOLD_HOLDS.contains(context.player())) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.holds_sold"));
        }
        Optional<Component> refusal = credit(context, charter, tally, skipped);
        if (refusal.isEmpty()) {
            SOLD_HOLDS.add(context.player());
            MarketEvents.SELLING.invoker().onSelling(context.server(), readable);
            readable.forEach(pod -> {
                pod.cargo().dump(pod, HoldReason.SOLD);
                pod.cargo().dumpFinds(pod, HoldReason.SOLD);
            });
            MarketEvents.TAKEN.invoker().onTaken(context.server(), readable, HoldReason.SOLD, 0);
        }
        return refusal;
    }

    public static Optional<Component> sellInventory(TerminalAction.Context context) {
        Charter charter = context.charter().orElseThrow();
        Level level = context.player().level();
        Inventory inventory = context.player().getInventory();
        Tally tally = tallyPack(level, context.pos().getY(), inventory);
        if (tally.isEmpty() && SOLD_PACK.contains(context.player())) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.pack_sold"));
        }
        Optional<Component> refusal = credit(context, charter, tally, 0);
        if (refusal.isEmpty()) {
            SOLD_PACK.add(context.player());
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (OreRegistry.typeOf(stack).isPresent()
                        || FindRegistry.findOf(stack).isPresent()) {
                    inventory.setItem(slot, ItemStack.EMPTY);
                }
            }
        }
        return refusal;
    }

    /** What a sale would take: its price in dollars, and the ore and finds in it. */
    private record Tally(Income income, int count, int finds) {
        long total() {
            return income.dollars();
        }

        boolean isEmpty() {
            return count + finds == 0;
        }
    }

    /** What the cargo of {@code pods}, whose holds can be read, sells for at a terminal at {@code y}. */
    private static Tally tallyHolds(Level level, int y, List<PodEntity> pods) {
        List<Income> sold = new ArrayList<>();
        int count = 0;
        int finds = 0;
        for (PodEntity pod : pods) {
            for (PodCargo.Entry entry : pod.cargo().entries()) {
                sold.add(sale(level, y, entry.stack()));
                count += entry.stack().getCount();
            }
            // A find in the hold (#1659) sells with the ore.
            for (ItemStack find : pod.cargo().finds()) {
                sold.add(sale(level, y, find));
                finds += find.getCount();
            }
        }
        return new Tally(Income.sum(sold), count, finds);
    }

    /** What the ore and finds in {@code inventory} sell for at a terminal at {@code y}. */
    private static Tally tallyPack(Level level, int y, Inventory inventory) {
        List<Income> sold = new ArrayList<>();
        int count = 0;
        int finds = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (OreRegistry.typeOf(stack).isPresent()) {
                sold.add(sale(level, y, stack));
                count += stack.getCount();
            } else if (FindRegistry.findOf(stack).isPresent()) {
                sold.add(sale(level, y, stack));
                finds += stack.getCount();
            }
        }
        return new Tally(Income.sum(sold), count, finds);
    }

    /**
     * Notes how {@code amount}, just credited to a charter that owed {@code debtBefore}, was divided; {@code order} for
     * a work order's reward.
     */
    static void noteSale(ServerPlayer player, long amount, long debtBefore, boolean order) {
        if (debtBefore > 0) {
            LAST_SALE.put(player, new ProcessorView.Sales.Last(SaleSplit.of(amount, debtBefore), order));
        }
    }

    /**
     * Moves up to {@code count} of one ore from the cargo of the pods parked at the processor into the pack (#536). No money changes hands: a
     * kept ore is a sale forgone, which is what the units that ask for ore cost. It takes what the cargo holds and the pack has room for, in
     * the pods' order, and refuses when that is none. The arguments are the client's and are checked here.
     */
    public static Optional<Component> withdrawOre(TerminalAction.Context context) {
        Charter charter = context.charter().orElseThrow();
        Optional<OreType> ore = context.args().getString(ORE_KEY).flatMap(OreProcessor::oreNamed);
        int wanted = context.args().getInt(COUNT_KEY).orElse(0);
        if (ore.isEmpty() || wanted < 1) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.bad_withdrawal"));
        }
        List<PodEntity> pods = podsAt(context, charter);
        if (pods.isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.no_pod"));
        }
        List<PodEntity> readable =
                pods.stream().filter(pod -> pod.cargo().isReadable()).toList();
        if (readable.isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.unreadable_cargo"));
        }
        OreType kind = ore.get();
        Component name = Component.translatable(OreRegistry.item(kind).getDescriptionId());
        int held = readable.stream().mapToInt(pod -> pod.cargo().count(kind)).sum();
        if (held == 0) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.no_ore_in_cargo", name));
        }
        int room = packRoom(context.player().getInventory(), OreRegistry.item(kind));
        if (room == 0) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.no_room_for_ore", name));
        }
        int amount = Math.min(wanted, Math.min(held, room));
        int left = amount;
        for (PodEntity pod : readable) {
            if (left > 0) {
                left -= pod.cargo().take(pod, HoldReason.WITHDRAWN, kind, left);
            }
        }
        MarketEvents.TAKEN.invoker().onTaken(context.server(), readable, HoldReason.WITHDRAWN, 0);
        giveToPack(context.player(), OreRegistry.item(kind), amount);
        context.player().sendOverlayMessage(Component.translatable("deepcharter.market.withdrawn", amount, name));
        return Optional.empty();
    }

    /** The ore whose item id has the path {@code name}. */
    private static Optional<OreType> oreNamed(String name) {
        return Arrays.stream(OreType.values())
                .filter(type -> type.itemId().getPath().equals(name))
                .findFirst();
    }

    /**
     * The processor's view: the work orders, the ore in the cargo of the readable pods parked here that the player
     * may use, the slag brick in their racks beside the brick in the player's pack, and what each sale would bring in.
     * The split of a sale just made is told once, in the view that answers it. Never throws on unreadable saved data.
     */
    public static ProcessorView view(
            MinecraftServer server, ServerPlayer player, Optional<Charter> charter, BlockPos pos) {
        List<ProcessorView.Hold> cargo = new ArrayList<>();
        List<PodEntity> parked = Terminals.parkedPods(player.level(), pos, charter);
        List<PodEntity> pods =
                parked.stream().filter(pod -> pod.cargo().isReadable()).toList();
        for (OreType type : OreType.byPrice()) {
            int count = pods.stream().mapToInt(pod -> pod.cargo().count(type)).sum();
            if (count > 0) {
                cargo.add(new ProcessorView.Hold(type, count));
            }
        }
        return new ProcessorView(
                WorkOrders.view(server, player, charter, pos),
                cargo,
                Buildings.isAwake(server, Building.BRICKWORKS) ? Optional.of(bricks(player, parked)) : Optional.empty(),
                new ProcessorView.Sales(
                        tallyHolds(player.level(), pos.getY(), pods).total(),
                        tallyPack(player.level(), pos.getY(), player.getInventory())
                                .total(),
                        Optional.ofNullable(LAST_SALE.remove(player))));
    }

    /** The racked brick of the parked pods whose lining can be read, and the brick in the player's pack. */
    private static ProcessorView.Bricks bricks(ServerPlayer player, List<PodEntity> parked) {
        int racked = 0;
        int rackSize = 0;
        Optional<ProcessorView.OverRack> over = Optional.empty();
        for (PodEntity pod : parked) {
            Optional<PodLining.State> state = PodLining.readable(pod);
            if (state.isPresent()) {
                int size = PodLining.rackSize(pod);
                racked += state.get().bricks();
                rackSize += size;
                if (over.isEmpty() && PodCargo.isOver(state.get().bricks(), size)) {
                    String serial = PodComponents.registration(pod)
                            .map(PodComponents.Registration::serial)
                            .orElse("");
                    over = Optional.of(
                            new ProcessorView.OverRack(serial, state.get().bricks(), size));
                }
            }
        }
        return new ProcessorView.Bricks(
                racked, rackSize, over, player.getInventory().countItem(SlagBrick.item()));
    }

    /** What the fuse does for one pod: the bricks it can make from the pod's spoil, and where each goes. */
    private record Fusion(PodEntity pod, int makeable, int toRack, int toPack) {
        int bricks() {
            return toRack + toPack;
        }

        Fusion withPack(int toPack) {
            return new Fusion(pod, makeable, toRack, toPack);
        }
    }

    /**
     * Turns spoil into slag brick: {@link PodLiningTuning#spoilPerBrick()} spoil for a brick, and no money (#363). Each parked pod's
     * bricks go to its rack until the rack is full, and the rest to the player's pack while it has room. It makes only the bricks that
     * have somewhere to go, and refuses when that is none.
     */
    public static Optional<Component> fuseSpoil(TerminalAction.Context context) {
        if (!Buildings.isAwake(context.server(), Building.BRICKWORKS)) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.brickworks_shut"));
        }
        Charter charter = context.charter().orElseThrow();
        List<PodEntity> pods = podsAt(context, charter);
        if (pods.isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.no_pod"));
        }
        PodLiningTuning tuning = PodLiningTuning.DEFAULT;
        Inventory inventory = context.player().getInventory();
        List<Fusion> racked = new ArrayList<>();
        for (PodEntity pod : pods) {
            // A pod whose lining state cannot be read has nothing to fuse and is left as it is.
            Optional<PodLining.State> state = PodLining.readable(pod);
            if (state.isPresent()) {
                int makeable = state.get().spoil() / tuning.spoilPerBrick();
                int toRack = Math.min(
                        makeable,
                        Math.max(0, PodLining.rackSize(pod) - state.get().bricks()));
                racked.add(new Fusion(pod, makeable, toRack, 0));
            }
        }
        int packRoom = packRoom(inventory, SlagBrick.item());
        List<Fusion> fusions = new ArrayList<>();
        for (Fusion fusion : racked) {
            int toPack = Math.min(fusion.makeable() - fusion.toRack(), packRoom);
            packRoom -= toPack;
            fusions.add(fusion.withPack(toPack));
        }
        int made = fusions.stream().mapToInt(Fusion::bricks).sum();
        if (fusions.stream().mapToInt(Fusion::makeable).sum() == 0) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.no_spoil"));
        }
        if (made == 0) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.no_room"));
        }
        int rackTotal = fusions.stream().mapToInt(Fusion::toRack).sum();
        int packTotal = made - rackTotal;
        for (Fusion fusion : fusions) {
            // The state was read above, and nothing has changed it since: this cannot fail.
            PodLining.modify(
                    fusion.pod(), state -> state.fused(fusion.bricks() * tuning.spoilPerBrick(), fusion.toRack()));
        }
        giveToPack(context.player(), SlagBrick.item(), packTotal);
        context.player()
                .sendOverlayMessage(Component.translatable("deepcharter.market.fused", made, rackTotal, packTotal));
        return Optional.empty();
    }

    /** What pressing does for one pod: the crates it can make from the pod's spoil that have room in the pack. */
    private record Pressing(PodEntity pod, int crates) {}

    /**
     * Turns spoil into salvage crates (#470): {@link MarketTuning#spoilPerCrate()} spoil for a crate, and no money. The crates go to the player's
     * pack, the only place a crate can be, and breaking one drops the loot of a crate of the yard. It makes only the crates the pack has room
     * for, and refuses when that is none.
     */
    public static Optional<Component> pressCrates(TerminalAction.Context context) {
        if (!Buildings.isAwake(context.server(), Building.BRICKWORKS)) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.brickworks_shut"));
        }
        Charter charter = context.charter().orElseThrow();
        List<PodEntity> pods = podsAt(context, charter);
        if (pods.isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.no_pod"));
        }
        int spoilPerCrate = MarketTuning.DEFAULT.spoilPerCrate();
        Item crate = SurfaceBlocks.SALVAGE_CRATE.asItem();
        Inventory inventory = context.player().getInventory();
        int room = packRoom(inventory, crate);
        int makeable = 0;
        List<Pressing> pressings = new ArrayList<>();
        for (PodEntity pod : pods) {
            // A pod whose lining state cannot be read has nothing to press and is left as it is.
            Optional<PodLining.State> state = PodLining.readable(pod);
            if (state.isPresent()) {
                int fromPod = state.get().spoil() / spoilPerCrate;
                makeable += fromPod;
                int crates = Math.min(fromPod, room);
                room -= crates;
                pressings.add(new Pressing(pod, crates));
            }
        }
        if (makeable == 0) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.no_spoil_for_crate"));
        }
        int made = pressings.stream().mapToInt(Pressing::crates).sum();
        if (made == 0) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.no_room_for_crate"));
        }
        for (Pressing pressing : pressings) {
            // The state was read above, and nothing has changed it since: this cannot fail.
            PodLining.modify(pressing.pod(), state -> state.takingSpoil(pressing.crates() * spoilPerCrate));
        }
        giveToPack(context.player(), crate, made);
        int left = pods.stream()
                .flatMap(pod -> PodLining.readable(pod).stream())
                .mapToInt(PodLining.State::spoil)
                .sum();
        Terminals.say(
                context.player(),
                Component.translatable("deepcharter.market.pressed", made, made * spoilPerCrate, left));
        return Optional.empty();
    }

    /** Puts {@code count} of {@code item} in the player's pack; what does not fit is dropped at their feet. */
    private static void giveToPack(ServerPlayer player, Item item, int count) {
        if (count > 0) {
            ItemStack stack = new ItemStack(item, count);
            player.getInventory().add(stack);
            if (!stack.isEmpty()) {
                player.spawnAtLocation(player.level(), stack);
            }
        }
    }

    /** How many of {@code item} the pack can take: the room in its stacks of them and in its empty slots. */
    private static int packRoom(Inventory inventory, Item item) {
        int max = item.getDefaultMaxStackSize();
        int room = 0;
        for (ItemStack stack : inventory.getNonEquipmentItems()) {
            if (stack.isEmpty()) {
                room += max;
            } else if (stack.is(item)) {
                room += max - stack.getCount();
            }
        }
        return room;
    }

    /** Credits what {@code tally} is worth and tells the player, or returns why not. */
    private static Optional<Component> credit(
            TerminalAction.Context context, Charter charter, Tally tally, int skipped) {
        int count = tally.count();
        int finds = tally.finds();
        if (tally.isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.market.refusal.nothing_to_sell"));
        }
        Optional<Component> refusal =
                Charters.sell(context.server(), charter.id(), tally.income()).map(CharterRefusal::message);
        if (refusal.isPresent()) {
            return refusal;
        }
        long total = tally.total();
        Records.hauled(context.server(), charter.id(), total);
        noteSale(context.player(), total, charter.debt(), false);
        ServerPlayer player = context.player();
        DebtNotices.tellRepaid(context.server(), player, charter);
        Component sold;
        if (skipped > 0) {
            sold = finds > 0
                    ? Component.translatable(
                            "deepcharter.market.sold_finds_skipped", count, finds, Money.format(total), skipped)
                    : Component.translatable("deepcharter.market.sold_skipped", count, Money.format(total), skipped);
        } else {
            sold = finds > 0
                    ? Component.translatable("deepcharter.market.sold_finds", count, finds, Money.format(total))
                    : Component.translatable("deepcharter.market.sold", count, Money.format(total));
        }
        // action-bar: deepcharter.market.sold deepcharter.market.sold_finds deepcharter.market.sold_skipped
        // action-bar: deepcharter.market.sold_finds_skipped
        player.sendOverlayMessage(sold);
        return Optional.empty();
    }

    /** What {@code stack}, of an ore or a find (#1659), sells for here. */
    private static Income sale(Level level, int y, ItemStack stack) {
        Gain.Ware ware = OreRegistry.typeOf(stack)
                .map(OreType::sale)
                .orElseGet(() -> FindRegistry.findOf(stack).orElseThrow().kind().sale());
        return OutpostRates.sale(level, y, ware, stack.getCount());
    }

    /**
     * At the processor, with two or more pods parked that the player may use, which they are (#1657): unlike the pod
     * terminals, every sale, fuse, press and withdrawal here works all their holds, so the screen names them. Nothing
     * for one pod or none, or for a player with no charter, whom the actions refuse.
     */
    static List<Component> notices(
            MinecraftServer server, ServerPlayer player, Optional<Charter> charter, BlockPos pos) {
        if (charter.isEmpty() || !player.level().getBlockState(pos).is(TerminalTypes.ORE_PROCESSOR.block())) {
            return List.of();
        }
        List<PodEntity> pods = Terminals.parkedPods(player.level(), pos, charter);
        if (pods.size() < 2) {
            return List.of();
        }
        List<Component> named = pods.stream()
                .limit(NAMED_PODS)
                .map(pod -> PodComponents.registration(pod)
                        .<Component>map(registration ->
                                Component.literal(registration.serial().toUpperCase(Locale.ROOT)))
                        .orElseGet(() -> Component.translatable("screen.deepcharter.terminal.pod_unregistered")))
                .toList();
        return List.of(TerminalNotices.good(
                pods.size() == NAMED_PODS
                        ? Component.translatable("deepcharter.market.notice.pods", named.get(0), named.get(1))
                        : Component.translatable(
                                "deepcharter.market.notice.pods_more",
                                named.get(0),
                                named.get(1),
                                pods.size() - NAMED_PODS)));
    }

    private static List<PodEntity> podsAt(TerminalAction.Context context, Charter charter) {
        return Terminals.parkedPods(context.player().level(), context.pos(), Optional.of(charter));
    }
}
