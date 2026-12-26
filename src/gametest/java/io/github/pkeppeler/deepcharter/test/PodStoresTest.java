package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pad.PadCargo;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodStores;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

/**
 * Server GameTests for #2274: the spoil hopper and the slag rack as slots of the pod screen. Mined rock and slag brick
 * move both ways by drag and shift-click up to each limit, anything else is refused, and nothing is lost or doubled
 * with two viewers, on close, or when the pod is wrecked and salvaged. The clicks are the server menu's own
 * {@code clicked}, which the click packet runs.
 */
public class PodStoresTest {
    private static final AtomicInteger PLAYERS = new AtomicInteger();
    private static final int HOPPER_LIMIT = PodLiningTuning.DEFAULT.spoilCapacity();
    private static final int RACK_LIMIT = PodLining.rackSize(0);

    private record Scene(ServerPlayer player, PodEntity pod, CharterId charter) {}

    private static MockPlayer join(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "Store" + PLAYERS.incrementAndGet());
        TestCleanups.onFinish(helper, mock::leave);
        mock.player().setGameMode(GameType.SURVIVAL);
        return mock;
    }

    private static Scene scene(GameTestHelper helper, boolean hopper) {
        MockPlayer mock = join(helper);
        Scene scene = crewPod(helper, mock);
        PodEntity pod = scene.pod();
        if (hopper) {
            ScannerPods.fit(helper.getLevel().getServer(), mock.player(), pod, ComponentTrack.SPOIL_HOPPER, 1);
        }
        mock.teleportTo((ServerLevel) pod.level(), pod.position().add(2, 0, 0), 0f, 0f);
        return scene;
    }

    /** A pod of a charter that {@code mock} founds. */
    private static Scene crewPod(GameTestHelper helper, MockPlayer mock) {
        CharterId charter = TestCharters.found(helper, helper.getLevel().getServer(), mock.player());
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        TestCleanups.onFinish(helper, pod::discard);
        PodComponents.register(pod, charter);
        return new Scene(mock.player(), pod, charter);
    }

    private static PodMenu open(GameTestHelper helper, ServerPlayer player, PodEntity pod) {
        Optional<Component> refusal = PodMenu.open(player, pod);
        expect(helper, refusal.isEmpty(), "the pod's crew should open its screen, was refused: %s", refusal);
        if (!(player.containerMenu instanceof PodMenu menu)) {
            throw failure(helper, "the pod screen should be open, %s is", player.containerMenu);
        }
        return menu;
    }

    private static void click(PodMenu menu, ServerPlayer player, int index, ContainerInput input) {
        menu.clicked(index, 0, input, player);
    }

    private static void shiftFromPack(PodMenu menu, ServerPlayer player, Item item) {
        click(menu, player, SlotClicks.inventorySlot(menu, item).index, ContainerInput.QUICK_MOVE);
    }

    private static int packed(ServerPlayer player, Item item) {
        return SettlingRooms.count(player.getInventory(), item);
    }

    private static int inHopper(PodEntity pod, Item item) {
        return PodLining.of(pod).hopper().stream()
                .filter(stack -> stack.is(item))
                .mapToInt(ItemStack::getCount)
                .sum();
    }

    private static int inHold(PodEntity pod, Item item) {
        int count = 0;
        for (int i = 0; i < pod.cargo().reach(); i++) {
            ItemStack stack = pod.cargo().stackAt(i);
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    /** How many of {@code item} lie by the pod; every drop there is then discarded. */
    private static int takeDropped(GameTestHelper helper, PodEntity pod, Item item) {
        List<ItemEntity> drops = helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, pod.getBoundingBox().inflate(3));
        int count = drops.stream()
                .filter(drop -> drop.getItem().is(item))
                .mapToInt(drop -> drop.getItem().getCount())
                .sum();
        drops.forEach(ItemEntity::discard);
        return count;
    }

    @GameTest
    public void rockAndBrickMoveBothWaysByDragAndShiftClick(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        ServerPlayer player = scene.player();
        PodEntity pod = scene.pod();
        player.getInventory().add(new ItemStack(Items.DIRT, 10));
        player.getInventory().add(new ItemStack(SlagBrick.item(), 5));
        PodMenu menu = open(helper, player, pod);
        click(menu, player, SlotClicks.inventorySlot(menu, Items.DIRT).index, ContainerInput.PICKUP);
        click(menu, player, menu.hopperSlot(3).index, ContainerInput.PICKUP);
        shiftFromPack(menu, player, SlagBrick.item());
        expect(
                helper,
                inHopper(pod, Items.DIRT) == 10
                        && PodLining.of(pod).bricks() == 5
                        && packed(player, Items.DIRT) == 0
                        && packed(player, SlagBrick.item()) == 0
                        && menu.getCarried().isEmpty(),
                "10 dirt dragged and 5 brick shift-clicked should be in the stores, hopper %s, rack %s",
                PodLining.of(pod).spoil(),
                PodLining.of(pod).bricks());
        click(menu, player, menu.hopperSlot(3).index, ContainerInput.QUICK_MOVE);
        click(menu, player, menu.rackSlot(0).index, ContainerInput.PICKUP);
        click(menu, player, SlotClicks.inventorySlot(menu, Items.AIR).index, ContainerInput.PICKUP);
        expect(
                helper,
                PodLining.of(pod).spoil() == 0
                        && PodLining.of(pod).bricks() == 0
                        && packed(player, Items.DIRT) == 10
                        && packed(player, SlagBrick.item()) == 5,
                "both should be back in the pack, %s dirt and %s brick there",
                packed(player, Items.DIRT),
                packed(player, SlagBrick.item()));
        helper.succeed();
    }

    private static List<Integer> activeRackSlots(PodMenu menu) {
        return IntStream.range(0, PodLining.MOST_RACK_SLOTS)
                .filter(index -> menu.rackSlot(index).isActive())
                .boxed()
                .toList();
    }

    /** #2311: a larger rack shows one more slot, holds what the terminal says and fills by a shift-click. */
    @GameTest
    public void aLargerRackShowsASlotMoreAndHoldsWhatItsTierSays(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        ServerPlayer player = scene.player();
        PodEntity pod = scene.pod();
        PodMenu stock = open(helper, player, pod);
        expect(
                helper,
                activeRackSlots(stock).equals(List.of(0)) && stock.rackSize() == RACK_LIMIT,
                "a stock rack is one slot, slots %s show",
                activeRackSlots(stock));
        player.closeContainer();
        ScannerPods.fit(helper.getLevel().getServer(), player, pod, ComponentTrack.BRICK_RACK, 1);
        int size = PodLining.rackSize(1);
        player.getInventory().add(new ItemStack(SlagBrick.item(), size + 5));
        PodMenu menu = open(helper, player, pod);
        expect(
                helper,
                activeRackSlots(menu).equals(List.of(0, 1)) && menu.rackSize() == size && size == 2 * RACK_LIMIT,
                "a tier 1 rack of %s is two slots, slots %s show",
                size,
                activeRackSlots(menu));
        shiftFromPack(menu, player, SlagBrick.item());
        expect(
                helper,
                PodLining.of(pod).bricks() == size
                        && menu.rackSlot(0).getItem().getCount() == RACK_LIMIT
                        && menu.rackSlot(1).getItem().getCount() == RACK_LIMIT
                        && inHold(pod, SlagBrick.item()) == 5,
                "a shift-click fills both slots and the hold takes the rest: rack %s, hold %s, pack %s",
                PodLining.of(pod).bricks(),
                inHold(pod, SlagBrick.item()),
                packed(player, SlagBrick.item()));
        helper.succeed();
    }

    /**
     * #2311: a smaller rack after a larger one, as when the larger is moved to another pod. It keeps every brick, shows
     * them, takes none until they fit, says so, and gives them all back.
     */
    @GameTest
    public void aSmallerRackAfterALargerOneKeepsEveryBrickAndTakesNoneUntilTheyFit(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        ServerPlayer player = scene.player();
        PodEntity pod = scene.pod();
        int held = PodLining.rackSize(1);
        PodLining.modify(pod, state -> state.racking(held));
        player.getInventory().add(new ItemStack(SlagBrick.item(), 3));
        PodMenu menu = open(helper, player, pod);
        expect(
                helper,
                activeRackSlots(menu).equals(List.of(0, 1)) && menu.bricks() == held && menu.rackSize() == RACK_LIMIT,
                "a stock rack with %s bricks shows them all, slots %s with %s bricks",
                held,
                activeRackSlots(menu),
                menu.bricks());
        click(menu, player, SlotClicks.inventorySlot(menu, SlagBrick.item()).index, ContainerInput.PICKUP);
        click(menu, player, menu.rackSlot(1).index, ContainerInput.PICKUP);
        expect(
                helper,
                PodLining.of(pod).bricks() == held
                        && menu.getCarried().getCount() == 3
                        && menu.refusal().equals(Optional.of(PodLining.rackOverLine(held, RACK_LIMIT))),
                "a rack over its size takes no brick and says how many have to go: rack %s, cursor %s, refusal %s",
                PodLining.of(pod).bricks(),
                menu.getCarried(),
                menu.refusal());
        click(menu, player, SlotClicks.inventorySlot(menu, Items.AIR).index, ContainerInput.PICKUP);
        click(menu, player, menu.rackSlot(0).index, ContainerInput.QUICK_MOVE);
        click(menu, player, menu.rackSlot(1).index, ContainerInput.QUICK_MOVE);
        expect(
                helper,
                PodLining.of(pod).bricks() == 0
                        && packed(player, SlagBrick.item()) == held + 3
                        && activeRackSlots(menu).equals(List.of(0)),
                "every brick comes out and the stock slot is left: rack %s, pack %s, slots %s",
                PodLining.of(pod).bricks(),
                packed(player, SlagBrick.item()),
                activeRackSlots(menu));
        helper.succeed();
    }

    /** #2311: a shift-click at a rack over its size puts all of it in the hold, and says how many have to go. */
    @GameTest
    public void aShiftClickAtARackOverItsSizeSaysHowManyHaveToGo(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        int held = PodLining.rackSize(1);
        PodLining.modify(scene.pod(), state -> state.racking(held));
        scene.player().getInventory().add(new ItemStack(SlagBrick.item(), 10));
        PodMenu menu = open(helper, scene.player(), scene.pod());
        shiftFromPack(menu, scene.player(), SlagBrick.item());
        expect(
                helper,
                PodLining.of(scene.pod()).bricks() == held
                        && inHold(scene.pod(), SlagBrick.item()) == 10
                        && menu.refusal().equals(Optional.of(PodLining.rackOverLine(held, RACK_LIMIT))),
                "10 brick go to the hold and the screen says how many have to go: %s there, %s",
                inHold(scene.pod(), SlagBrick.item()),
                menu.refusal());
        helper.succeed();
    }

    /** #2311: bricks leave a rack from its last slot, so what is left stays in the slots a stock rack has. */
    @GameTest
    public void bricksLeaveTheRackFromItsLastSlot(GameTestHelper helper) {
        List<Integer> left = PodLining.State.EMPTY.racking(48).takingBricks(10).rack().stream()
                .map(ItemStack::getCount)
                .toList();
        List<Integer> fewer = PodLining.State.EMPTY.racking(48).takingBricks(30).rack().stream()
                .map(ItemStack::getCount)
                .toList();
        expect(
                helper,
                left.equals(List.of(24, 14)) && fewer.equals(List.of(18, 0)),
                "48 less 10 leaves 24 and 14, and less 30 leaves 18 and none: %s and %s",
                left,
                fewer);
        helper.succeed();
    }

    /** #2311: what ends a pod hands on every brick, those over the rack's size too. */
    @GameTest
    public void aPodThatIsTakenApartHandsOnTheBricksOverItsRacksSize(GameTestHelper helper) {
        Scene scene = scene(helper, false);
        int held = PodLining.rackSize(1);
        PodLining.modify(scene.pod(), state -> state.racking(held));
        int handed = PodStores.takeAll(scene.pod(), HoldReason.BY_HAND).stream()
                .filter(stack -> stack.is(SlagBrick.item()))
                .mapToInt(ItemStack::getCount)
                .sum();
        expect(
                helper,
                handed == held && PodLining.of(scene.pod()).bricks() == 0,
                "all %s bricks are handed on, %s were",
                held,
                handed);
        helper.succeed();
    }

    /** #2311: a save from before the larger rack has one rack slot: it loads with every brick. */
    @GameTest
    public void aSaveWithOneRackSlotKeepsItsBricks(GameTestHelper helper) {
        var ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        CompoundTag saved = (CompoundTag) PodLining.State.BODY
                .codec()
                .encodeStart(ops, PodLining.State.EMPTY.racking(20))
                .getOrThrow();
        ListTag rack = saved.getListOrEmpty("rack");
        while (rack.size() > 1) {
            rack.removeLast();
        }
        PodLining.State loaded = PodLining.State.BODY.codec().parse(ops, saved).getOrThrow();
        expect(
                helper,
                loaded.bricks() == 20
                        && loaded.rack().size() == PodLining.MOST_RACK_SLOTS
                        && loaded.racking(28).bricks() == 48,
                "the old rack's 20 bricks load into %s slots, %s bricks there",
                loaded.rack().size(),
                loaded.bricks());
        helper.succeed();
    }

    /** #2407: with no room in the hopper or the hold, a shift-click of rock names the store it was meant for. */
    @GameTest
    public void rockShiftClickedWithTheHopperAndTheHoldFullNamesTheHopper(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        ServerPlayer player = scene.player();
        player.getInventory().add(new ItemStack(Items.STONE, 2));
        PodMenu menu = open(helper, player, scene.pod());
        menu.hopperSlot(0).set(new ItemStack(Items.STONE, HOPPER_LIMIT));
        for (int i = 0; i < PodStats.of(scene.pod()).cargoSlots(); i++) {
            menu.holdSlot(i).set(new ItemStack(Items.STICK, 64));
        }
        shiftFromPack(menu, player, Items.STONE);
        Component full = Component.translatable("deepcharter.pod.screen.refusal.hopper_full", HOPPER_LIMIT);
        expect(
                helper,
                packed(player, Items.STONE) == 2 && menu.refusal().equals(Optional.of(full)),
                "the rock should stay and the full hopper be named, pack %s, refusal %s",
                packed(player, Items.STONE),
                menu.refusal());
        helper.succeed();
    }

    @GameTest
    public void anythingElseIsRefusedAndStaysWhereItWas(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        ServerPlayer player = scene.player();
        PodEntity pod = scene.pod();
        List<Item> refused = List.of(Items.OAK_PLANKS, OreRegistry.item(OreType.IRONIUM), SlagBrick.item());
        for (Item item : refused) {
            player.getInventory().add(new ItemStack(item, 2));
        }
        player.getInventory().add(new ItemStack(Items.STONE, 2));
        PodMenu menu = open(helper, player, pod);
        for (Item item : refused) {
            click(menu, player, SlotClicks.inventorySlot(menu, item).index, ContainerInput.PICKUP);
            click(menu, player, menu.hopperSlot(0).index, ContainerInput.PICKUP);
            expect(
                    helper,
                    menu.getCarried().is(item) && menu.refusal().isPresent(),
                    "%s is refused by the hopper and kept on the cursor, carried %s",
                    item,
                    menu.getCarried());
            click(menu, player, SlotClicks.inventorySlot(menu, Items.AIR).index, ContainerInput.PICKUP);
        }
        click(menu, player, SlotClicks.inventorySlot(menu, Items.STONE).index, ContainerInput.PICKUP);
        click(menu, player, menu.rackSlot(0).index, ContainerInput.PICKUP);
        expect(
                helper,
                menu.getCarried().is(Items.STONE)
                        && menu.refusal().isPresent()
                        && PodLining.of(pod).spoil() == 0
                        && PodLining.of(pod).bricks() == 0,
                "stone is refused by the rack, carried %s",
                menu.getCarried());
        helper.succeed();
    }

    @GameTest
    public void eachStoreStopsAtItsLimitAndKeepsTheRest(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        ServerPlayer player = scene.player();
        PodEntity pod = scene.pod();
        PodLining.modify(pod, state -> LiningStocks.state(HOPPER_LIMIT - 4, 0, 0, false, false));
        player.getInventory().add(new ItemStack(Items.DIRT, 20));
        player.getInventory().add(new ItemStack(SlagBrick.item(), RACK_LIMIT + 16));
        PodMenu menu = open(helper, player, pod);
        click(menu, player, SlotClicks.inventorySlot(menu, Items.DIRT).index, ContainerInput.PICKUP);
        click(menu, player, menu.hopperSlot(5).index, ContainerInput.PICKUP);
        expect(
                helper,
                PodLining.of(pod).spoil() == HOPPER_LIMIT && menu.getCarried().getCount() == 16,
                "a hopper with room for 4 takes 4 of 20, holds %s, carried %s",
                PodLining.of(pod).spoil(),
                menu.getCarried());
        click(menu, player, menu.hopperSlot(6).index, ContainerInput.PICKUP);
        expect(
                helper,
                PodLining.of(pod).spoil() == HOPPER_LIMIT
                        && menu.getCarried().getCount() == 16
                        && menu.refusal().isPresent(),
                "a full hopper refuses more, holds %s",
                PodLining.of(pod).spoil());
        click(menu, player, SlotClicks.inventorySlot(menu, Items.AIR).index, ContainerInput.PICKUP);
        // Full, so the shift-click passes the hopper by and the dirt goes to the hold.
        shiftFromPack(menu, player, Items.DIRT);
        expect(
                helper,
                inHold(pod, Items.DIRT) == 16 && PodLining.of(pod).spoil() == HOPPER_LIMIT,
                "a shift-click on a full hopper goes to the hold, %s there",
                inHold(pod, Items.DIRT));
        shiftFromPack(menu, player, SlagBrick.item());
        expect(
                helper,
                PodLining.of(pod).bricks() == RACK_LIMIT
                        && inHold(pod, SlagBrick.item()) + packed(player, SlagBrick.item()) == 16,
                "the rack takes %s and the rest goes on, rack %s, hold %s, pack %s",
                RACK_LIMIT,
                PodLining.of(pod).bricks(),
                inHold(pod, SlagBrick.item()),
                packed(player, SlagBrick.item()));
        helper.succeed();
    }

    @GameTest
    public void aPodWithNoHopperTakesNoRockIntoOne(GameTestHelper helper) {
        Scene scene = scene(helper, false);
        ServerPlayer player = scene.player();
        PodEntity pod = scene.pod();
        player.getInventory().add(new ItemStack(Items.DIRT, 8));
        PodMenu menu = open(helper, player, pod);
        expect(helper, !menu.hopperSlot(0).isActive(), "a pod with no hopper shows no hopper slots");
        shiftFromPack(menu, player, Items.DIRT);
        expect(
                helper,
                PodLining.of(pod).spoil() == 0 && inHold(pod, Items.DIRT) == 8,
                "the dirt goes to the hold, hopper %s",
                PodLining.of(pod).spoil());
        helper.succeed();
    }

    /** Two screens act on one set of stacks, and a screen's stale copy never undoes what the drill added since. */
    @GameTest
    public void twoViewersAndTheDrillShareOneHopper(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        ServerPlayer player = scene.player();
        PodEntity pod = scene.pod();
        MockPlayer mate = join(helper);
        TestCharters.join(helper, helper.getLevel().getServer(), scene.charter(), player, mate.player());
        mate.teleportTo((ServerLevel) pod.level(), pod.position().add(-2, 0, 0), 0f, 0f);
        PodLining.modify(pod, state -> LiningStocks.state(10, 0, 0, false, false));
        PodMenu first = open(helper, player, pod);
        PodMenu second = open(helper, mate.player(), pod);
        first.broadcastChanges();
        second.broadcastChanges();
        // The drill adds a block of stone and one of andesite while both screens are open.
        PodLining.modify(pod, state -> state.keeping(Items.STONE).orElseThrow());
        PodLining.modify(pod, state -> state.keeping(Items.ANDESITE).orElseThrow());
        click(first, player, first.hopperSlot(0).index, ContainerInput.PICKUP);
        expect(
                helper,
                first.getCarried().getCount() == 11 && inHopper(pod, Items.ANDESITE) == 1,
                "the first viewer takes all 11 stone and leaves the andesite, carried %s",
                first.getCarried());
        click(second, mate.player(), second.hopperSlot(0).index, ContainerInput.PICKUP);
        expect(
                helper,
                second.getCarried().isEmpty() && PodLining.of(pod).spoil() == 1,
                "the second viewer finds the slot empty, carried %s, hopper %s",
                second.getCarried(),
                PodLining.of(pod).spoil());
        player.closeContainer();
        expect(
                helper,
                packed(player, Items.STONE) == 11 && inHopper(pod, Items.STONE) == 0,
                "closing with stone on the cursor puts it in the pack, %s there",
                packed(player, Items.STONE));
        helper.succeed();
    }

    @GameTest
    public void qDumpsAHopperStackUnderThePod(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        PodEntity pod = scene.pod();
        PodLining.modify(pod, state -> LiningStocks.state(7, 0, 0, false, false));
        PodMenu menu = open(helper, scene.player(), pod);
        menu.clicked(menu.hopperSlot(0).index, 1, ContainerInput.THROW, scene.player());
        int dropped = takeDropped(helper, pod, Items.STONE);
        expect(
                helper,
                dropped == 7 && PodLining.of(pod).spoil() == 0,
                "Ctrl+Q drops the stack under the pod, %s dropped, hopper %s",
                dropped,
                PodLining.of(pod).spoil());
        helper.succeed();
    }

    @GameTest
    public void aWreckKeepsItsStoresForWhoSalvagesIt(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        ServerPlayer player = scene.player();
        PodEntity pod = scene.pod();
        PodLining.modify(pod, state -> LiningStocks.state(12, 5, 0, false, false));
        PodMenu menu = open(helper, player, pod);
        click(menu, player, menu.hopperSlot(0).index, ContainerInput.PICKUP);
        pod.damageHull(pod.maxHull());
        player.closeContainer();
        expect(
                helper,
                packed(player, Items.STONE) == 12 && PodLining.of(pod).bricks() == 5,
                "the stone on the cursor comes back and the wreck keeps its brick, %s stone, %s brick",
                packed(player, Items.STONE),
                PodLining.of(pod).bricks());
        PodLining.modify(pod, state -> LiningStocks.state(3, 5, 0, false, false));
        Wrecks.salvage(player, pod);
        expect(
                helper,
                packed(player, Items.STONE) == 15
                        && packed(player, SlagBrick.item()) == 5
                        && PodLining.of(pod).spoil() == 0
                        && PodLining.of(pod).bricks() == 0,
                "a salvage moves the stores to the pack: %s stone, %s brick, left %s and %s",
                packed(player, Items.STONE),
                packed(player, SlagBrick.item()),
                PodLining.of(pod).spoil(),
                PodLining.of(pod).bricks());
        helper.succeed();
    }

    /** Mined rock and slag brick weigh on a pod and never slow a walker (#2274). */
    @GameTest
    public void rockAndBrickWeighAboardAPodAndNotOnFoot(GameTestHelper helper) {
        Scene scene = scene(helper, false);
        ServerPlayer player = scene.player();
        for (int slot = 0; slot < 6; slot++) {
            player.getInventory().add(new ItemStack(Items.STONE, 64));
        }
        float walking = OreEncumbrance.carriedMass(player);
        float empty = PodEvents.extraMass(scene.pod());
        expect(helper, player.startRiding(scene.pod(), true, false), "the crew should board");
        player.getInventory().clearContent();
        player.getInventory().add(new ItemStack(Items.STONE, 64));
        player.getInventory().add(new ItemStack(SlagBrick.item(), 5));
        float aboard = PodEvents.extraMass(scene.pod()) - empty;
        float expected = 64 * PodLiningTuning.DEFAULT.spoilMass() + 5 * PodLiningTuning.DEFAULT.brickMass();
        expect(
                helper,
                walking == 0f && Math.abs(aboard - expected) < 1e-3f,
                "six stacks of stone weigh nothing on foot (%s), and a rider's stack and 5 brick %s on the pod (%s)",
                walking,
                expected,
                aboard);
        helper.succeed();
    }

    @GameTest
    public void aShiftClickMergesIntoItsKindBeforeItTakesAnEmptySlot(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        PodEntity pod = scene.pod();
        PodLining.modify(pod, state -> state.withHopper(3, new ItemStack(Items.DIRT, 5)));
        scene.player().getInventory().add(new ItemStack(Items.DIRT, 4));
        PodMenu menu = open(helper, scene.player(), pod);
        shiftFromPack(menu, scene.player(), Items.DIRT);
        expect(
                helper,
                menu.hopperSlot(3).getItem().getCount() == 9
                        && menu.hopperSlot(0).getItem().isEmpty(),
                "the dirt joins the dirt, slot 3 holds %s",
                menu.hopperSlot(3).getItem());
        helper.succeed();
    }

    @GameTest
    public void aShiftClickPastTheLimitSaysTheRestWentToTheHold(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        PodLining.modify(scene.pod(), state -> LiningStocks.state(HOPPER_LIMIT - 2, 0, 0, false, false));
        scene.player().getInventory().add(new ItemStack(Items.DIRT, 10));
        PodMenu menu = open(helper, scene.player(), scene.pod());
        shiftFromPack(menu, scene.player(), Items.DIRT);
        expect(
                helper,
                inHold(scene.pod(), Items.DIRT) == 8
                        && menu.refusal()
                                .equals(Optional.of(Component.translatable("deepcharter.pod.screen.refusal.overflow"))),
                "8 go to the hold and the screen says so: %s there, %s",
                inHold(scene.pod(), Items.DIRT),
                menu.refusal());
        helper.succeed();
    }

    /** Vanilla's merge does not ask the slot, so a hopper whose part is gone must not be routed to. */
    @GameTest
    public void aShiftClickAddsNothingToAHopperWhosePartIsGone(GameTestHelper helper) {
        Scene scene = scene(helper, false);
        PodEntity pod = scene.pod();
        PodLining.modify(pod, state -> LiningStocks.state(5, 0, 0, false, false));
        scene.player().getInventory().add(new ItemStack(Items.STONE, 4));
        PodMenu menu = open(helper, scene.player(), pod);
        expect(helper, menu.hopperSlot(0).isActive(), "the slots show while they hold something");
        shiftFromPack(menu, scene.player(), Items.STONE);
        expect(
                helper,
                PodLining.of(pod).spoil() == 5 && inHold(pod, Items.STONE) == 4,
                "the stone goes to the hold, hopper %s",
                PodLining.of(pod).spoil());
        helper.succeed();
    }

    @GameTest
    public void qDumpsTheRacksStackUnderThePod(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        PodEntity pod = scene.pod();
        PodLining.modify(pod, state -> LiningStocks.state(0, 9, 0, false, false));
        PodMenu menu = open(helper, scene.player(), pod);
        menu.clicked(menu.rackSlot(0).index, 0, ContainerInput.THROW, scene.player());
        int dropped = takeDropped(helper, pod, SlagBrick.item());
        expect(
                helper,
                dropped == 1 && PodLining.of(pod).bricks() == 8,
                "Q drops one brick under the pod, %s dropped, rack %s",
                dropped,
                PodLining.of(pod).bricks());
        helper.succeed();
    }

    /** A block lost for want of a slot, under the limit, is told once. */
    @GameTest
    public void aHopperWithEverySlotTakenKeepsNoNewKind(GameTestHelper helper) {
        PodLining.State state = PodLining.State.EMPTY;
        List<Item> kinds = BuiltInRegistries.BLOCK.stream()
                .filter(block -> block.defaultBlockState().is(SlagBrick.WASTE_ROCK))
                .map(Block::asItem)
                .limit(PodLining.HOPPER_SLOTS + 1L)
                .toList();
        expect(helper, kinds.size() > PodLining.HOPPER_SLOTS, "there are kinds enough: %s", kinds);
        for (int i = 0; i < PodLining.HOPPER_SLOTS; i++) {
            state = state.keeping(kinds.get(i)).orElseThrow();
        }
        expect(
                helper,
                state.spoil() < HOPPER_LIMIT && state.keeping(kinds.getLast()).isEmpty(),
                "a new kind has no slot, though the hopper holds only %s",
                state.spoil());
        helper.succeed();
    }

    @GameTest
    public void aSalvageWithAnUnreadableHoldStillSaysSoBesideTheStores(GameTestHelper helper) {
        MockPlayer mock = join(helper);
        ServerPlayer player = mock.player();
        PodEntity pod = crewPod(helper, mock).pod();
        PodLining.modify(pod, state -> LiningStocks.state(3, 0, 0, false, false));
        pod.damageHull(pod.maxHull());
        makeHoldUnreadable(helper, pod);
        Wrecks.salvage(player, pod);
        helper.succeedWhen(() -> {
            expect(helper, packed(player, Items.STONE) == 3, "the stores come out");
            expect(
                    helper,
                    mock.chatMessages().stream()
                            .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                                    && contents.getKey().equals("deepcharter.wreck.salvage.unreadable")),
                    "and the hold is still said to be unreadable, told %s",
                    mock.chatMessages());
        });
    }

    private static void makeHoldUnreadable(GameTestHelper helper, PodEntity pod) {
        TagValueOutput output = TagValueOutput.createWithContext(
                ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
        pod.saveWithoutId(output);
        CompoundTag saved = output.buildResult();
        saved.putInt("cargo_version", UnreadableChecks.FUTURE_VERSION);
        pod.cargo()
                .load(
                        TagValueInput.create(
                                ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), saved),
                        pod);
    }

    /** Nothing mined travels by pad (SPEC section 11), so every block the drill keeps is in the pads' tag. */
    @GameTest
    public void everyWasteRockBlockIsMinedToAPad(GameTestHelper helper) {
        List<Block> carried = BuiltInRegistries.BLOCK.stream()
                .filter(block -> block.defaultBlockState().is(SlagBrick.WASTE_ROCK)
                        && !new ItemStack(block.asItem()).is(PadCargo.MINED))
                .toList();
        expect(helper, carried.isEmpty(), "waste rock a rider could take by pad: %s", carried);
        helper.succeed();
    }

    @GameTest
    public void theMassReadoutCountsTheHopperAndTheRack(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        PodLining.modify(scene.pod(), state -> LiningStocks.state(30, 5, 0, false, false));
        PodMenu menu = open(helper, scene.player(), scene.pod());
        menu.broadcastChanges();
        int stores = OreEncumbrance.tenths(
                30 * PodLiningTuning.DEFAULT.spoilMass() + 5 * PodLiningTuning.DEFAULT.brickMass());
        expect(
                helper,
                menu.massTenths() == stores,
                "30 rock and 5 brick weigh %s tenths, the readout says %s",
                stores,
                menu.massTenths());
        helper.succeed();
    }

    @GameTest
    public void aShiftClickPastAFullRackSaysTheRestWentToTheHold(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        PodLining.modify(scene.pod(), state -> LiningStocks.state(0, RACK_LIMIT - 2, 0, false, false));
        scene.player().getInventory().add(new ItemStack(SlagBrick.item(), 10));
        PodMenu menu = open(helper, scene.player(), scene.pod());
        shiftFromPack(menu, scene.player(), SlagBrick.item());
        expect(
                helper,
                inHold(scene.pod(), SlagBrick.item()) == 8
                        && menu.refusal()
                                .equals(Optional.of(
                                        Component.translatable("deepcharter.pod.screen.refusal.rack_overflow"))),
                "8 brick go to the hold and the screen says so: %s there, %s",
                inHold(scene.pod(), SlagBrick.item()),
                menu.refusal());
        helper.succeed();
    }

    /** The drill keeps the block itself, so every block it keeps needs an item. */
    @GameTest
    public void everyWasteRockBlockHasAnItem(GameTestHelper helper) {
        List<Block> without = BuiltInRegistries.BLOCK.stream()
                .filter(block -> block.defaultBlockState().is(SlagBrick.WASTE_ROCK) && block.asItem() == Items.AIR)
                .toList();
        expect(helper, without.isEmpty(), "waste rock with no item would be lost by the drill: %s", without);
        helper.succeed();
    }

    /** The limit is on blocks in all, in any mix; a new kind with every slot taken is lost like any over the limit. */
    @GameTest
    public void theHopperKeepsAnyMixUpToItsLimit(GameTestHelper helper) {
        PodLining.State state = PodLining.State.EMPTY;
        for (int i = 0; i < HOPPER_LIMIT; i++) {
            state = state.keeping(i % 2 == 0 ? Items.STONE : Items.DIRT).orElseThrow();
        }
        expect(
                helper,
                state.spoil() == HOPPER_LIMIT && state.keeping(Items.STONE).isEmpty(),
                "%s blocks of two kinds fill it, holds %s",
                HOPPER_LIMIT,
                state.spoil());
        PodLining.State less = state.takingSpoil(HOPPER_LIMIT - 1);
        expect(helper, less.spoil() == 1, "taking all but one leaves one, got %s", less.spoil());
        helper.succeed();
    }
}
