package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SNEAK;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.menu.MenuRefusalPayload;
import io.github.pkeppeler.deepcharter.menu.SlottedMenu;
import io.github.pkeppeler.deepcharter.menu.SlottedMenu.RuleSlot;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodMovedPayload;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartFitting;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import io.github.pkeppeler.deepcharter.upgrade.UnitTier;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;

/**
 * Server GameTests for #1270 (ADR 0102): the pod screen. Only the pod's charter opens it, by sneak and use or by the
 * key from a seat; a unit dragged or shift-clicked into its track's slot is fitted and stays, a wrong one is refused
 * with a reason; the slots show bought tiers; fuel goes into the fuel slot, at most a stack, and feeds the tank as it
 * has room; the hold moves items both ways up to the cargo bay's size; and no item is made or lost on close, with two
 * viewers, or when the pod goes while the screen is open. Walking away, leaving the seat or losing the pod closes it.
 *
 * <p>The clicks are the server menu's own {@code clicked}, which the click packet runs.
 */
public class PodScreenTest {
    private static final AtomicInteger PLAYERS = new AtomicInteger();
    /** The inside of a slot, where its item is drawn: two slots closer than this overlap. */
    private static final int SLOT_INSIDE = 16;

    /** The pod's charter's player and the pod, beside each other; both go when the test ends, however it ends. */
    private record Scene(MockPlayer mock, ServerPlayer player, PodEntity pod, CharterId charter) {
        void clean() {
            mock.leave();
            pod.discard();
        }
    }

    private static MockPlayer join(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "Pod" + PLAYERS.incrementAndGet());
        TestCleanups.onFinish(helper, mock::leave);
        mock.player().setGameMode(GameType.SURVIVAL);
        return mock;
    }

    private static void standBy(MockPlayer mock, PodEntity pod) {
        mock.teleportTo((ServerLevel) pod.level(), pod.position().add(2, 0, 0), 0f, 0f);
    }

    private static Scene scene(GameTestHelper helper) {
        MockPlayer mock = join(helper);
        CharterId charter = TestCharters.found(helper, helper.getLevel().getServer(), mock.player());
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        TestCleanups.onFinish(helper, pod::discard);
        PodComponents.register(pod, charter);
        standBy(mock, pod);
        return new Scene(mock, mock.player(), pod, charter);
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

    private static void shiftClickFromInventory(PodMenu menu, ServerPlayer player, Item item) {
        click(menu, player, SlotClicks.inventorySlot(menu, item).index, ContainerInput.QUICK_MOVE);
    }

    private static int held(ServerPlayer player, Item item) {
        return SettlingRooms.count(player.getInventory(), item);
    }

    /** How many of {@code item} the pod's hold has, in all its slots. */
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

    // ---- opening ----

    @GameTest
    public void sneakAndUseOpensThePodScreenForItsCharterWithoutBoarding(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            scene.mock().setInput(SNEAK);
            InteractionResult result =
                    UseEntity.on(scene.player(), scene.pod().level(), InteractionHand.MAIN_HAND, scene.pod());
            expect(
                    helper,
                    result.consumesAction() && scene.player().containerMenu instanceof PodMenu,
                    "sneak and use should open the pod screen, got %s with %s",
                    result,
                    scene.player().containerMenu);
            expect(
                    helper,
                    !scene.pod().getPassengers().contains(scene.player()),
                    "opening the screen must not board the pod");
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    @GameTest
    public void aPlayerOutsideThePodsCharterCannotOpenIt(GameTestHelper helper) {
        Scene scene = scene(helper);
        MockPlayer stranger = join(helper);
        MockPlayer drifter = join(helper);
        try {
            TestCharters.found(helper, helper.getLevel().getServer(), stranger.player());
            standBy(stranger, scene.pod());
            standBy(drifter, scene.pod());
            stranger.setInput(SNEAK);
            UseEntity.on(stranger.player(), scene.pod().level(), InteractionHand.MAIN_HAND, scene.pod());
            expect(
                    helper,
                    stranger.player().containerMenu == stranger.player().inventoryMenu,
                    "another charter's player must not open the screen, opened %s",
                    stranger.player().containerMenu);
            Optional<Component> refusal = PodMenu.open(drifter.player(), scene.pod());
            expect(
                    helper,
                    refusal.isPresent() && drifter.player().containerMenu == drifter.player().inventoryMenu,
                    "a player on no charter must not open the screen, refusal %s, open %s",
                    refusal,
                    drifter.player().containerMenu);
            helper.succeed();
        } finally {
            stranger.leave();
            drifter.leave();
            scene.clean();
        }
    }

    @GameTest
    public void theInventoryKeyOpensTheScreenOfThePodTheSenderSitsIn(GameTestHelper helper) {
        Scene scene = scene(helper);
        expect(helper, scene.player().startRiding(scene.pod(), true, false), "the crew should board");
        scene.player()
                .connection
                .handlePlayerCommand(new ServerboundPlayerCommandPacket(
                        scene.player(), ServerboundPlayerCommandPacket.Action.OPEN_INVENTORY));
        helper.succeedWhen(() -> {
            expect(
                    helper,
                    scene.player().containerMenu instanceof PodMenu,
                    "the inventory key should open the pod screen, open %s",
                    scene.player().containerMenu);
        });
    }

    // ---- parts ----

    @GameTest
    public void aUnitShiftClickedIntoItsSlotIsFittedAndStays(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            scene.player().getInventory().add(new ItemStack(PartUnits.unit(ComponentTrack.DRILL)));
            PodMenu menu = open(helper, scene.player(), scene.pod());
            Item unit = PartUnits.unit(ComponentTrack.DRILL);
            shiftClickFromInventory(menu, scene.player(), unit);
            Optional<PartLabel> fitted = PodComponents.partOf(scene.pod(), ComponentTrack.DRILL, scene.charter());
            expect(
                    helper,
                    fitted.map(PartLabel::tier).equals(Optional.of(1)) && held(scene.player(), unit) == 0,
                    "the drill unit should be fitted at tier 1 and spent, fitted %s, %s units held",
                    fitted,
                    held(scene.player(), unit));
            menu.broadcastChanges();
            ItemStack shown = menu.partSlot(ComponentTrack.DRILL).getItem();
            expect(
                    helper,
                    ComponentItems.trackOf(shown).equals(Optional.of(ComponentTrack.DRILL)),
                    "the drill slot should show the fitted part, shows %s",
                    shown);
            click(menu, scene.player(), menu.partSlot(ComponentTrack.DRILL).index, ContainerInput.QUICK_MOVE);
            click(menu, scene.player(), menu.partSlot(ComponentTrack.DRILL).index, ContainerInput.PICKUP);
            menu.broadcastChanges();
            expect(
                    helper,
                    menu.getCarried().isEmpty()
                            && held(scene.player(), ComponentItems.item(ComponentTrack.DRILL)) == 0
                            && PodComponents.partOf(scene.pod(), ComponentTrack.DRILL)
                                    .isPresent(),
                    "a fitted part never comes back out, carried %s",
                    menu.getCarried());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /** #2482: a loose part goes in as a unit does, a track with no unit included, and a better one packs the worse. */
    @GameTest
    public void aLoosePartShiftClickedIntoItsSlotIsFittedAndABetterOnePacksTheOld(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            MinecraftServer server = helper.getLevel().getServer();
            PodMenu menu = open(helper, scene.player(), scene.pod());
            for (ComponentTrack track : List.of(ComponentTrack.DRILL, ComponentTrack.RETURN_GAUGE)) {
                for (int tier = 1; tier <= 2; tier++) {
                    scene.player().getInventory().add(ComponentItems.mint(server, track, tier, scene.charter()));
                    menu.broadcastChanges();
                    shiftClickFromInventory(menu, scene.player(), ComponentItems.item(track));
                    Optional<PartLabel> fitted = PodComponents.partOf(scene.pod(), track, scene.charter());
                    expect(
                            helper,
                            fitted.map(PartLabel::tier).equals(Optional.of(tier))
                                    && held(scene.player(), ComponentItems.item(track)) == tier - 1
                                    && inHold(scene.pod(), ComponentItems.item(track)) == 0,
                            "the tier %s %s part should be fitted and the old one packed, fitted %s",
                            tier,
                            track,
                            fitted);
                }
                scene.player().getInventory().clearContent();
                menu.broadcastChanges();
            }
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /** #2482: the screen refuses a loose part as the click on the pod does, and a fitted void part drops at the pod. */
    @GameTest
    public void aLoosePartIsRefusedInTheScreenAndGoesOverAVoidPart(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            MinecraftServer server = helper.getLevel().getServer();
            CharterId other = new CharterId(UUID.randomUUID());
            PodMenu menu = open(helper, scene.player(), scene.pod());
            int slot = menu.partSlot(ComponentTrack.DRILL).index;
            for (ItemStack refused : List.of(
                    ComponentItems.mint(server, ComponentTrack.DRILL, 1, other),
                    ComponentItems.mint(server, ComponentTrack.DRILL, 3, scene.charter()))) {
                menu.setCarried(refused.copy());
                click(menu, scene.player(), slot, ContainerInput.PICKUP);
                expect(
                        helper,
                        menu.refusal().isPresent()
                                && !menu.getCarried().isEmpty()
                                && PodComponents.partOf(scene.pod(), ComponentTrack.DRILL)
                                        .isEmpty(),
                        "%s should be refused and kept, refusal %s",
                        ComponentItems.labelOf(refused),
                        menu.refusal());
            }
            ItemStack theirs = ComponentItems.mint(server, ComponentTrack.DRILL, 1, other);
            PartLabel voided = ComponentItems.labelOf(theirs).orElseThrow();
            PodComponents.installAndDropReplaced(scene.pod(), theirs);
            menu.broadcastChanges();
            menu.setCarried(ComponentItems.mint(server, ComponentTrack.DRILL, 1, scene.charter()));
            click(menu, scene.player(), slot, ContainerInput.PICKUP);
            List<ItemEntity> lying = helper.getLevel()
                    .getEntitiesOfClass(ItemEntity.class, new AABB(scene.pod().blockPosition()).inflate(3));
            expect(
                    helper,
                    menu.getCarried().isEmpty()
                            && PodComponents.partOf(scene.pod(), ComponentTrack.DRILL, scene.charter())
                                    .isPresent()
                            && lying.size() == 1
                            && ComponentItems.labelOf(lying.getFirst().getItem())
                                    .equals(Optional.of(voided)),
                    "the void part should drop at the pod, got %s",
                    lying);
            lying.forEach(ItemEntity::discard);
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /** #2482: with no free slot the old part lies at the pilot's feet until it is picked up. */
    @GameTest
    public void aLoosePartOverAFullPackDropsTheOldOneAtThePilotsFeet(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            MinecraftServer server = helper.getLevel().getServer();
            PodComponents.installAndDropReplaced(
                    scene.pod(), ComponentItems.mint(server, ComponentTrack.DRILL, 1, scene.charter()));
            PodMenu menu = open(helper, scene.player(), scene.pod());
            Inventory inventory = scene.player().getInventory();
            for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
                inventory.setItem(slot, new ItemStack(Items.DIRT, 64));
            }
            menu.setCarried(ComponentItems.mint(server, ComponentTrack.DRILL, 2, scene.charter()));
            click(menu, scene.player(), menu.partSlot(ComponentTrack.DRILL).index, ContainerInput.PICKUP);
            List<ItemEntity> lying = helper.getLevel()
                    .getEntitiesOfClass(
                            ItemEntity.class, new AABB(scene.player().blockPosition()).inflate(1));
            expect(
                    helper,
                    lying.size() == 1
                            && ComponentItems.labelOf(lying.getFirst().getItem())
                                    .map(label -> label.tier() == 1)
                                    .orElse(false)
                            && lying.getFirst().getAge() < 0,
                    "the tier 1 drill should lie at the pilot's feet for good, got %s",
                    lying);
            lying.forEach(ItemEntity::discard);
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    @GameTest
    public void aUnitDraggedOntoItsSlotIsFitted(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            scene.player().getInventory().add(new ItemStack(PartUnits.unit(ComponentTrack.CARGO_BAY)));
            PodMenu menu = open(helper, scene.player(), scene.pod());
            Item unit = PartUnits.unit(ComponentTrack.CARGO_BAY);
            click(menu, scene.player(), SlotClicks.inventorySlot(menu, unit).index, ContainerInput.PICKUP);
            click(menu, scene.player(), menu.partSlot(ComponentTrack.CARGO_BAY).index, ContainerInput.PICKUP);
            expect(
                    helper,
                    menu.getCarried().isEmpty()
                            && PodComponents.partOf(scene.pod(), ComponentTrack.CARGO_BAY, scene.charter())
                                    .isPresent(),
                    "a dragged cargo bay unit should be fitted, carried %s",
                    menu.getCarried());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    @GameTest
    public void aWrongUnitIsRefusedWithAReasonAndKept(GameTestHelper helper) {
        Scene scene = scene(helper);
        Component already = PartFitting.Refusal.ALREADY_FITTED.message(ComponentTrack.HULL, 1);
        scene.mock().announceChannel(MenuRefusalPayload.TYPE);
        Item drill = PartUnits.unit(ComponentTrack.DRILL);
        Item hull = PartUnits.unit(ComponentTrack.HULL);
        scene.player().getInventory().add(new ItemStack(drill));
        scene.player().getInventory().add(new ItemStack(hull));
        PodComponents.installAndDropReplaced(
                scene.pod(),
                ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.HULL, 2, scene.charter()));
        PodMenu menu = open(helper, scene.player(), scene.pod());

        click(menu, scene.player(), SlotClicks.inventorySlot(menu, drill).index, ContainerInput.PICKUP);
        click(menu, scene.player(), menu.partSlot(ComponentTrack.SCANNER).index, ContainerInput.PICKUP);
        expect(
                helper,
                menu.getCarried().is(drill)
                        && menu.refusal().isPresent()
                        && PodComponents.partOf(scene.pod(), ComponentTrack.SCANNER)
                                .isEmpty(),
                "a drill unit dropped on the scanner slot is refused and kept, carried %s, refusal %s",
                menu.getCarried(),
                menu.refusal());
        menu.setCarried(ItemStack.EMPTY);
        scene.player().getInventory().add(new ItemStack(drill));

        shiftClickFromInventory(menu, scene.player(), hull);
        expect(
                helper,
                menu.refusal().equals(Optional.of(already))
                        && held(scene.player(), hull) == 1
                        && inHold(scene.pod(), hull) == 0
                        && PodComponents.partOf(scene.pod(), ComponentTrack.HULL)
                                .map(PartLabel::tier)
                                .equals(Optional.of(2)),
                "a hull unit over a bought hull is refused with the reason and stays in the pack, not the hold:"
                        + " refusal %s, %s held, %s in the hold",
                menu.refusal(),
                held(scene.player(), hull),
                inHold(scene.pod(), hull));
        helper.succeedWhen(() -> {
            expect(
                    helper,
                    scene.mock().payloadsOf(MenuRefusalPayload.class).stream()
                            .anyMatch(payload -> payload.reason().equals(already)),
                    "the server sends its refusal to the client's menu, sent %s",
                    scene.mock().payloadsOf(MenuRefusalPayload.class));
        });
    }

    @GameTest
    public void theSlotsShowTheBoughtTiersAndTheirCondition(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            MinecraftServer server = helper.getLevel().getServer();
            PodComponents.installAndDropReplaced(
                    scene.pod(), ComponentItems.mint(server, ComponentTrack.ENGINE, 3, scene.charter()));
            PodComponents.installAndDropReplaced(
                    scene.pod(), ComponentItems.mint(server, ComponentTrack.LIGHTS, 2, scene.charter()));
            PodMenu menu = open(helper, scene.player(), scene.pod());
            menu.broadcastChanges();
            Optional<PartLabel> engine =
                    ComponentItems.labelOf(menu.partSlot(ComponentTrack.ENGINE).getItem());
            Optional<PartLabel> lights =
                    ComponentItems.labelOf(menu.partSlot(ComponentTrack.LIGHTS).getItem());
            expect(
                    helper,
                    engine.map(PartLabel::tier).equals(Optional.of(3))
                            && lights.map(PartLabel::tier).equals(Optional.of(2))
                            && menu.partSlot(ComponentTrack.DRILL).getItem().isEmpty(),
                    "the slots should show the bought tier 3 engine and tier 2 lights and an empty drill, show %s, %s",
                    engine,
                    lights);
            // A Mole works a part at tier 2 at most.
            expect(
                    helper,
                    menu.condition(ComponentTrack.ENGINE).equals(Optional.of(PodMenu.Condition.CAPPED))
                            && menu.condition(ComponentTrack.LIGHTS).equals(Optional.of(PodMenu.Condition.WORKING))
                            && menu.condition(ComponentTrack.DRILL).isEmpty(),
                    "the engine is held to the Mole's cap and the lights work, got %s and %s",
                    menu.condition(ComponentTrack.ENGINE),
                    menu.condition(ComponentTrack.LIGHTS));
            // #1672: the tooltip names the tier fitted and the tier it works at, and what the engine lifts here: the
            // part's own "Lifts" line is its full tier's.
            List<Component> engineLines = List.of(
                    Component.translatable("screen.deepcharter.pod.condition.capped", 3, 2),
                    Component.translatable("screen.deepcharter.pod.condition.capped_lift", PodLoad.shownEngineLift(2)));
            expect(
                    helper,
                    menu.conditionLines(ComponentTrack.ENGINE).equals(engineLines)
                            && menu.conditionLines(ComponentTrack.LIGHTS)
                                    .equals(List.of(
                                            Component.translatable("screen.deepcharter.pod.condition.working"))),
                    "the capped engine's tooltip should say %s, said %s",
                    engineLines,
                    menu.conditionLines(ComponentTrack.ENGINE));
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    // ---- fuel ----

    @GameTest
    public void fuelGoesInAtMostAStackAndFeedsTheTankAsItHasRoom(GameTestHelper helper) {
        Scene scene = scene(helper);
        PodEntity pod = scene.pod();
        pod.setFuel(0f);
        ServerPlayer player = scene.player();
        player.getInventory().add(new ItemStack(Items.COAL, 16));
        PodMenu menu = open(helper, player, pod);
        shiftClickFromInventory(menu, player, Items.COAL);
        player.getInventory().add(new ItemStack(Items.COAL, 4));
        shiftClickFromInventory(menu, player, Items.COAL);
        int slotted = menu.fuelSlot().getItem().getCount();
        expect(
                helper,
                slotted <= 16 && slotted + inHold(pod, Items.COAL) == 20 && held(player, Items.COAL) == 0,
                "the fuel slot holds at most the 16 of a stack and the rest goes to the hold: %s slotted, %s held,"
                        + " %s in the hold",
                slotted,
                held(player, Items.COAL),
                inHold(pod, Items.COAL));
        float tank = PodStats.of(pod).tankLitres();
        float full = PodTuning.DEFAULT.shell().fullFuel();
        helper.succeedWhen(() -> {
            float litres = pod.fuel() / full * tank;
            int fed = 16 - menu.fuelSlot().getItem().getCount();
            expect(
                    helper,
                    fed > 0 && Math.abs(litres - fed * 2f) < 0.01f && tank - litres < 2f,
                    "the slot feeds the tank 2 L a coal until it has no room for another: %s coal fed, %s of %s L",
                    fed,
                    litres,
                    tank);
            menu.broadcastChanges();
            expect(
                    helper,
                    menu.fuelTenths() == Math.round(litres * 10f) && menu.tankTenths() == Math.round(tank * 10f),
                    "the gauge reads the tank: %s and %s tenths for %s of %s L",
                    menu.fuelTenths(),
                    menu.tankTenths(),
                    litres,
                    tank);
        });
    }

    @GameTest
    public void anOldOversizedStackDroppedOnTheFuelSlotLeavesTheRestOnTheCursor(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            // A coal stack saved at 64 before #1280 keeps its count; the slot still holds a stack of 16.
            PodMenu menu = open(helper, scene.player(), scene.pod());
            scene.pod().setFuel(PodTuning.DEFAULT.shell().fullFuel());
            menu.setCarried(new ItemStack(Items.COAL, 64));
            click(menu, scene.player(), menu.fuelSlot().index, ContainerInput.PICKUP);
            expect(
                    helper,
                    menu.fuelSlot().getItem().getCount() == 16
                            && menu.getCarried().getCount() == 48,
                    "the slot takes 16 and the cursor keeps 48, slot %s, cursor %s",
                    menu.fuelSlot().getItem(),
                    menu.getCarried());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    @GameTest
    public void theFuelSlotTakesOnlyPodFuel(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            PodMenu menu = open(helper, scene.player(), scene.pod());
            menu.setCarried(new ItemStack(Items.DIRT, 3));
            click(menu, scene.player(), menu.fuelSlot().index, ContainerInput.PICKUP);
            expect(
                    helper,
                    menu.fuelSlot().getItem().isEmpty()
                            && menu.getCarried().is(Items.DIRT)
                            && menu.refusal().isPresent(),
                    "dirt is refused by the fuel slot with a reason, slot %s, refusal %s",
                    menu.fuelSlot().getItem(),
                    menu.refusal());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    // ---- hold ----

    @GameTest
    public void aFullBayRefusesOreFromThePackAndDropsNoneOnTheFloor(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            ServerPlayer player = scene.player();
            PodEntity pod = scene.pod();
            int slots = PodStats.of(pod).cargoSlots();
            for (int i = 0; i < slots; i++) {
                expect(
                        helper,
                        HoldLoads.add(pod, OreRegistry.stack(OreType.IRONIUM)),
                        "the bay should take ore number %s of %s",
                        i,
                        slots);
            }
            player.getInventory().add(OreRegistry.stack(OreType.GOLDIUM));
            PodMenu menu = open(helper, player, pod);

            // Shift-click, a drag over slots past the bay, and a number key over one: none puts the ore in.
            shiftClickFromInventory(menu, player, OreRegistry.item(OreType.GOLDIUM));
            int packIndex = SlotClicks.inventorySlot(menu, OreRegistry.item(OreType.GOLDIUM)).index;
            click(menu, player, packIndex, ContainerInput.PICKUP);
            expect(helper, menu.getCarried().is(OreRegistry.item(OreType.GOLDIUM)), "the ore should be on the cursor");
            int charitable = 0;
            menu.clicked(
                    AbstractContainerMenu.SLOT_CLICKED_OUTSIDE,
                    AbstractContainerMenu.getQuickcraftMask(AbstractContainerMenu.QUICKCRAFT_HEADER_START, charitable),
                    ContainerInput.QUICK_CRAFT,
                    player);
            for (int window = slots; window < slots + 2; window++) {
                menu.clicked(
                        menu.holdSlot(window).index,
                        AbstractContainerMenu.getQuickcraftMask(
                                AbstractContainerMenu.QUICKCRAFT_HEADER_CONTINUE, charitable),
                        ContainerInput.QUICK_CRAFT,
                        player);
            }
            menu.clicked(
                    AbstractContainerMenu.SLOT_CLICKED_OUTSIDE,
                    AbstractContainerMenu.getQuickcraftMask(AbstractContainerMenu.QUICKCRAFT_HEADER_END, charitable),
                    ContainerInput.QUICK_CRAFT,
                    player);
            click(menu, player, packIndex, ContainerInput.PICKUP);
            menu.broadcastChanges();
            expect(
                    helper,
                    menu.getCarried().isEmpty()
                            && held(player, OreRegistry.item(OreType.GOLDIUM)) == 1
                            && pod.cargo().count(OreType.GOLDIUM) == 0,
                    "a drag over slots past the bay places nothing: carried %s, %s held",
                    menu.getCarried(),
                    held(player, OreRegistry.item(OreType.GOLDIUM)));
            int hotbarKey =
                    player.getInventory().findSlotMatchingItem(new ItemStack(OreRegistry.item(OreType.GOLDIUM)));
            expect(helper, hotbarKey >= 0 && hotbarKey < 9, "the ore should sit in the hotbar, slot %s", hotbarKey);
            menu.clicked(menu.holdSlot(slots).index, hotbarKey, ContainerInput.SWAP, player);
            menu.broadcastChanges();
            expect(
                    helper,
                    held(player, OreRegistry.item(OreType.GOLDIUM)) == 1
                            && pod.cargoUsed() == slots
                            && pod.cargo().count(OreType.GOLDIUM) == 0,
                    "a number key over a slot past the bay takes nothing: %s held, %s used of %s",
                    held(player, OreRegistry.item(OreType.GOLDIUM)),
                    pod.cargoUsed(),
                    slots);
            List<ItemEntity> onTheFloor = helper.getLevel()
                    .getEntitiesOfClass(ItemEntity.class, pod.getBoundingBox().inflate(6));
            expect(helper, onTheFloor.isEmpty(), "no ore is dropped on the floor, found %s", onTheFloor);
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    @GameTest
    public void theHoldMovesItemsBothWaysLikeAChest(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            ServerPlayer player = scene.player();
            PodEntity pod = scene.pod();
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
            player.getInventory().add(new ItemStack(Items.DIRT, 32));
            player.getInventory().add(new ItemStack(Items.TORCH, 5));
            PodMenu menu = open(helper, player, pod);

            shiftClickFromInventory(menu, player, Items.DIRT);
            expect(
                    helper,
                    inHold(pod, Items.DIRT) == 32 && held(player, Items.DIRT) == 0 && pod.cargoUsed() == 2,
                    "shift-click puts the dirt in the hold beside the ore: %s in the hold, %s used",
                    inHold(pod, Items.DIRT),
                    pod.cargoUsed());
            click(menu, player, SlotClicks.inventorySlot(menu, Items.TORCH).index, ContainerInput.PICKUP);
            click(menu, player, menu.holdSlot(4).index, ContainerInput.PICKUP);
            expect(
                    helper,
                    pod.cargo().stackAt(4).is(Items.TORCH) && menu.getCarried().isEmpty(),
                    "a dragged stack lands in the slot it is dropped on, slot 4 holds %s",
                    pod.cargo().stackAt(4));

            click(menu, player, menu.holdSlot(0).index, ContainerInput.QUICK_MOVE);
            menu.broadcastChanges();
            expect(
                    helper,
                    held(player, OreRegistry.item(OreType.GOLDIUM)) == 1
                            && pod.cargo().entries().isEmpty()
                            && menu.refusal().isEmpty(),
                    "ore moves from the hold to the pack with no refusal (ADR 0110): %s held, %s in the hold, refusal %s",
                    held(player, OreRegistry.item(OreType.GOLDIUM)),
                    pod.cargo().entries().size(),
                    menu.refusal());
            shiftClickFromInventory(menu, player, OreRegistry.item(OreType.GOLDIUM));
            expect(
                    helper,
                    held(player, OreRegistry.item(OreType.GOLDIUM)) == 0
                            && pod.cargo().entries().size() == 1,
                    "and back: %s held, %s ore in the hold",
                    held(player, OreRegistry.item(OreType.GOLDIUM)),
                    pod.cargo().entries().size());
            int dirtSlot = -1;
            for (int i = 0; i < PodMenu.HOLD_WINDOW; i++) {
                if (menu.holdSlot(i).getItem().is(Items.DIRT)) {
                    dirtSlot = i;
                }
            }
            click(menu, player, menu.holdSlot(dirtSlot).index, ContainerInput.QUICK_MOVE);
            expect(
                    helper,
                    held(player, Items.DIRT) == 32 && inHold(pod, Items.DIRT) == 0 && pod.cargoUsed() == 2,
                    "shift-click takes the dirt back, %s held, %s used",
                    held(player, Items.DIRT),
                    pod.cargoUsed());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    @GameTest
    public void stowedFuelWeighsInTheHold(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            PodMenu menu = open(helper, scene.player(), scene.pod());
            menu.setCarried(new ItemStack(Items.CHARCOAL, 16));
            click(menu, scene.player(), menu.holdSlot(0).index, ContainerInput.PICKUP);
            float expected = OreEncumbrance.massOf(new ItemStack(Items.CHARCOAL, 16));
            expect(
                    helper,
                    expected > 0f && Math.abs(scene.pod().cargoMass() - expected) < 1e-4f,
                    "16 charcoal in the hold weigh %s, the pod's cargo mass is %s",
                    expected,
                    scene.pod().cargoMass());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    @GameTest
    public void aBundleInTheHoldThatGainsFuelWeighsMore(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            PodMenu menu = open(helper, scene.player(), scene.pod());
            menu.setCarried(new ItemStack(Items.BUNDLE));
            click(menu, scene.player(), menu.holdSlot(0).index, ContainerInput.PICKUP);
            float empty = scene.pod().cargoMass();
            menu.setCarried(new ItemStack(Items.CHARCOAL, 4));
            click(menu, scene.player(), menu.holdSlot(0).index, ContainerInput.PICKUP);
            float expected = OreEncumbrance.massOf(scene.pod().cargo().stackAt(0));
            expect(
                    helper,
                    menu.getCarried().isEmpty()
                            && expected > empty
                            && Math.abs(scene.pod().cargoMass() - expected) < 1e-4f,
                    "4 charcoal put in the bundle in the hold make it weigh %s, up from %s; the pod's cargo mass is %s",
                    expected,
                    empty,
                    scene.pod().cargoMass());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    @GameTest
    public void theHoldIsAsBigAsTheCargoBay(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            ServerPlayer player = scene.player();
            PodEntity pod = scene.pod();
            PodMenu menu = open(helper, player, pod);
            int stock = PodStats.of(pod).cargoSlots();
            menu.broadcastChanges();
            expect(helper, menu.capacity() == stock, "the hold shows %s slots, the bay has %s", menu.capacity(), stock);
            menu.setCarried(new ItemStack(Items.DIRT));
            click(menu, player, menu.holdSlot(stock).index, ContainerInput.PICKUP);
            expect(
                    helper,
                    menu.getCarried().is(Items.DIRT) && menu.refusal().isPresent(),
                    "a slot past the bay's %s takes nothing, refusal %s",
                    stock,
                    menu.refusal());
            for (int i = 0; i < stock; i++) {
                menu.setCarried(new ItemStack(Items.STONE));
                click(menu, player, menu.holdSlot(i).index, ContainerInput.PICKUP);
            }
            menu.setCarried(ItemStack.EMPTY);
            player.getInventory().add(new ItemStack(Items.DIRT));
            shiftClickFromInventory(menu, player, Items.DIRT);
            expect(
                    helper,
                    held(player, Items.DIRT) == 1 && inHold(pod, Items.DIRT) == 0,
                    "a full hold takes nothing more, as a full chest: %s held, %s in the hold",
                    held(player, Items.DIRT),
                    inHold(pod, Items.DIRT));

            player.getInventory().add(new ItemStack(PartUnits.unit(ComponentTrack.CARGO_BAY)));
            shiftClickFromInventory(menu, player, PartUnits.unit(ComponentTrack.CARGO_BAY));
            menu.broadcastChanges();
            int bigger = PodStats.of(pod).cargoSlots();
            shiftClickFromInventory(menu, player, Items.DIRT);
            expect(
                    helper,
                    bigger > stock && menu.capacity() == bigger && inHold(pod, Items.DIRT) == 1,
                    "a cargo bay unit fitted in the screen grows the hold to %s at once, shows %s, %s dirt stowed",
                    bigger,
                    menu.capacity(),
                    inHold(pod, Items.DIRT));
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    @GameTest
    public void aVersionOneOreBayLoadsIntoTheFirstHoldSlots(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        pod.discard();
        CompoundTag tag = output.buildResult();
        tag.putInt("cargo_version", 1);
        // Version 1 saved each ore with its mass, one after another, and no slot.
        ListTag entries = tag.getListOrEmpty("cargo");
        float[] masses = {3f, 4f};
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = (CompoundTag) entries.get(i);
            entry.remove("slot");
            entry.putFloat("mass", masses[i]);
        }
        PodEntity loaded = (PodEntity) EntityType.create(
                        PodRegistry.POD,
                        TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag),
                        level,
                        EntitySpawnReason.LOAD)
                .orElseThrow(() -> failure(helper, "the version 1 pod did not load"));
        try {
            expect(
                    helper,
                    loaded.cargo().isReadable()
                            && loaded.cargo().stackAt(0).is(OreRegistry.item(OreType.GOLDIUM))
                            && loaded.cargo().stackAt(1).is(OreRegistry.item(OreType.IRONIUM))
                            && OreEncumbrance.massOf(loaded.cargo().stackAt(0)) == 3f
                            && loaded.cargoMass() == 7f
                            && loaded.cargoUsed() == 2,
                    "the ore bay should load into hold slots 0 and 1 with its masses on the stacks, got %s, %s, mass"
                            + " %s",
                    loaded.cargo().stackAt(0),
                    loaded.cargo().stackAt(1),
                    loaded.cargoMass());
            helper.succeed();
        } finally {
            loaded.discard();
        }
    }

    // ---- a better unit on a fitted slot, and a shift-click that says why (#2412) ----

    /**
     * Shift-clicks {@code item} from the pack as the client predicts it and then as the server makes it, and fails when
     * a slot or the pack differs between them.
     */
    private static void predictedShiftClick(GameTestHelper helper, PodMenu menu, Scene scene, Item item) {
        ServerPlayer player = scene.player();
        List<ItemStack> pack = copies(player.getInventory());
        PodMenu predicting = new PodMenu(
                7, player.getInventory(), new PodMenu.Opening(scene.pod().getId(), false));
        predicting.setData(PodMenu.CAPACITY, menu.capacity());
        for (int i = 0; i < menu.ruleSlots().size(); i++) {
            predicting.ruleSlots().get(i).set(menu.ruleSlots().get(i).getItem().copy());
        }
        predicting.clicked(SlotClicks.inventorySlot(predicting, item).index, 0, ContainerInput.QUICK_MOVE, player);
        List<ItemStack> predictedPack = copies(player.getInventory());
        List<ItemStack> predicted = predicting.ruleSlots().stream()
                .map(slot -> slot.getItem().copy())
                .toList();
        for (int i = 0; i < pack.size(); i++) {
            player.getInventory().setItem(i, pack.get(i));
        }
        shiftClickFromInventory(menu, player, item);
        menu.broadcastChanges();
        expect(
                helper,
                same(predictedPack, copies(player.getInventory())),
                "the client predicts the pack %s, the server has %s",
                predictedPack,
                copies(player.getInventory()));
        for (int i = 0; i < predicted.size(); i++) {
            RuleSlot slot = menu.ruleSlots().get(i);
            // A fitted part is minted on the server: the client cannot know its stamp.
            expect(
                    helper,
                    // The part slots are first in the menu.
                    i < ComponentTrack.values().length || ItemStack.matches(predicted.get(i), slot.getItem()),
                    "the client predicts %s in slot %s, the server has %s",
                    predicted.get(i),
                    slot.getContainerSlot(),
                    slot.getItem());
        }
    }

    private static boolean same(List<ItemStack> first, List<ItemStack> second) {
        return first.size() == second.size()
                && IntStream.range(0, first.size()).allMatch(i -> ItemStack.matches(first.get(i), second.get(i)));
    }

    private static List<ItemStack> copies(Inventory inventory) {
        List<ItemStack> copies = new ArrayList<>();
        for (ItemStack stack : inventory) {
            copies.add(stack.copy());
        }
        return copies;
    }

    @GameTest
    public void aShiftClickIntoAFullHoldSaysSo(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            PodEntity pod = scene.pod();
            int size = PodStats.of(pod).cargoSlots();
            for (int i = 0; i < size; i++) {
                pod.cargo().setAt(pod, HoldReason.BY_HAND, i, new ItemStack(Items.STICK, 64));
            }
            scene.player().getInventory().add(new ItemStack(Items.TORCH, 5));
            PodMenu menu = open(helper, scene.player(), pod);
            predictedShiftClick(helper, menu, scene, Items.TORCH);
            expect(
                    helper,
                    held(scene.player(), Items.TORCH) == 5
                            && inHold(pod, Items.TORCH) == 0
                            && menu.refusal()
                                    .equals(Optional.of(
                                            Component.translatable("deepcharter.pod.screen.refusal.hold_full", size))),
                    "a full hold takes nothing and says it is full: %s in the pack, refusal %s",
                    held(scene.player(), Items.TORCH),
                    menu.refusal());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    private static ItemStack drillUnit(int tier) {
        ItemStack unit = new ItemStack(PartUnits.unit(ComponentTrack.DRILL));
        if (tier > 1) {
            unit.set(PartUnits.UNIT_TIER, new UnitTier(tier));
        }
        return unit;
    }

    /** The pod's charter's player with a tier 1 drill fitted on the pod. */
    private static Scene drilled(GameTestHelper helper) {
        Scene scene = scene(helper);
        PodComponents.installAndDropReplaced(
                scene.pod(),
                ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.DRILL, 1, scene.charter()));
        return scene;
    }

    private static int drillTier(Scene scene) {
        return PodComponents.partOf(scene.pod(), ComponentTrack.DRILL, scene.charter())
                .map(PartLabel::tier)
                .orElse(0);
    }

    /** As in a use on the pod, a player in creative keeps the unit. */
    @GameTest
    public void aPlayerInCreativeKeepsTheUnitThatFits(GameTestHelper helper) {
        for (boolean fitted : new boolean[] {false, true}) {
            Scene scene = fitted ? drilled(helper) : scene(helper);
            try {
                ServerPlayer player = scene.player();
                player.setGameMode(GameType.CREATIVE);
                player.getInventory().clearContent();
                player.getInventory().setItem(0, drillUnit(fitted ? 2 : 1));
                PodMenu menu = open(helper, player, scene.pod());
                shiftClickFromInventory(menu, player, PartUnits.unit(ComponentTrack.DRILL));
                expect(
                        helper,
                        drillTier(scene) == (fitted ? 2 : 1) && held(player, PartUnits.unit(ComponentTrack.DRILL)) == 1,
                        "creative fits tier %s and keeps the unit, %s held",
                        drillTier(scene),
                        held(player, PartUnits.unit(ComponentTrack.DRILL)));
            } finally {
                scene.clean();
            }
        }
        helper.succeed();
    }

    /** The off-hand key and a right click put one unit on the slot as the other gestures do. */
    @GameTest
    public void theOffHandKeyAndARightClickUseExactlyOneUnit(GameTestHelper helper) {
        Item unit = PartUnits.unit(ComponentTrack.DRILL);
        for (boolean offHand : new boolean[] {true, false}) {
            Scene scene = drilled(helper);
            try {
                ServerPlayer player = scene.player();
                player.getInventory().clearContent();
                ItemStack two = drillUnit(2);
                two.setCount(2);
                player.getInventory().setItem(offHand ? Inventory.SLOT_OFFHAND : 0, two);
                PodMenu menu = open(helper, player, scene.pod());
                int part = menu.partSlot(ComponentTrack.DRILL).index;
                if (offHand) {
                    menu.clicked(part, Inventory.SLOT_OFFHAND, ContainerInput.SWAP, player);
                } else {
                    click(menu, player, SlotClicks.inventorySlot(menu, unit).index, ContainerInput.PICKUP);
                    menu.clicked(part, 1, ContainerInput.PICKUP, player);
                }
                int left = held(player, unit)
                        + (menu.getCarried().is(unit) ? menu.getCarried().getCount() : 0);
                expect(
                        helper,
                        drillTier(scene) == 2 && left == 1,
                        "%s fits tier %s and leaves %s of two units",
                        offHand ? "the off-hand key" : "a right click",
                        drillTier(scene),
                        left);
            } finally {
                scene.clean();
            }
        }
        helper.succeed();
    }

    /** Another charter's part is void on this pod: a unit swaps it out, and it drops at the pod for its owners. */
    @GameTest
    public void aUnitOverAVoidPartDropsItAtThePodAndSaysSo(GameTestHelper helper) {
        Scene scene = scene(helper);
        MockPlayer stranger = join(helper);
        MinecraftServer server = helper.getLevel().getServer();
        CharterId other = TestCharters.found(helper, server, stranger.player());
        PodEntity pod = scene.pod();
        PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.DRILL, 1, other));
        ServerPlayer player = scene.player();
        player.getInventory().setItem(0, drillUnit(1));
        scene.mock().announceChannel(PodMovedPayload.TYPE);
        PodMenu menu = open(helper, player, pod);
        shiftClickFromInventory(menu, player, PartUnits.unit(ComponentTrack.DRILL));
        menu.broadcastChanges();
        long dropped = helper
                .getLevel()
                .getEntitiesOfClass(ItemEntity.class, pod.getBoundingBox().inflate(4))
                .stream()
                .map(ItemEntity::getItem)
                .filter(stack -> ComponentItems.trackOf(stack).equals(Optional.of(ComponentTrack.DRILL)))
                .count();
        expect(
                helper,
                dropped == 1 && drillTier(scene) == 1 && held(player, PartUnits.unit(ComponentTrack.DRILL)) == 0,
                "the void part should drop and the unit be used: %s dropped, tier %s",
                dropped,
                drillTier(scene));
        Component line = Component.translatable(
                "screen.deepcharter.pod.swapped_void", Component.translatable("item.deepcharter.part_drill"));
        helper.succeedWhen(() -> {
            List<Component> said = scene.mock().payloadsOf(PodMovedPayload.class).stream()
                    .map(PodMovedPayload::line)
                    .toList();
            expect(helper, said.contains(line), "the screen should be told '%s', was told %s", line, said);
        });
    }

    @GameTest
    public void aBetterUnitSwapsInByClickShiftClickAndNumberKey(GameTestHelper helper) {
        for (ContainerInput input : List.of(ContainerInput.PICKUP, ContainerInput.QUICK_MOVE, ContainerInput.SWAP)) {
            Scene scene = drilled(helper);
            try {
                ServerPlayer player = scene.player();
                player.getInventory().setItem(0, drillUnit(2));
                PodMenu menu = open(helper, player, scene.pod());
                int part = menu.partSlot(ComponentTrack.DRILL).index;
                int pack = SlotClicks.inventorySlot(menu, PartUnits.unit(ComponentTrack.DRILL)).index;
                if (input == ContainerInput.PICKUP) {
                    click(menu, player, pack, ContainerInput.PICKUP);
                }
                if (input == ContainerInput.QUICK_MOVE) {
                    predictedShiftClick(helper, menu, scene, PartUnits.unit(ComponentTrack.DRILL));
                } else {
                    menu.clicked(part, 0, input, player);
                }
                expect(
                        helper,
                        drillTier(scene) == 2
                                && held(player, PartUnits.unit(ComponentTrack.DRILL)) == 0
                                && menu.getCarried().isEmpty()
                                && menu.refusal().isEmpty(),
                        "a tier 2 unit should fit over tier 1 by %s: tier %s, cursor %s, refusal %s",
                        input,
                        drillTier(scene),
                        menu.getCarried(),
                        menu.refusal());
            } finally {
                scene.clean();
            }
        }
        helper.succeed();
    }

    @GameTest
    public void aUnitThatWouldNotFitOverThePartSaysWhyAndIsKept(GameTestHelper helper) {
        Scene scene = drilled(helper);
        try {
            ServerPlayer player = scene.player();
            player.getInventory().setItem(0, drillUnit(3));
            PodMenu menu = open(helper, player, scene.pod());
            Optional<Component> why = PartFitting.check(
                            player, scene.pod(), new PartFitting.Fittable(ComponentTrack.DRILL, 3, Optional.empty()))
                    .map(refusal -> refusal.message(ComponentTrack.DRILL, 3));
            predictedShiftClick(helper, menu, scene, PartUnits.unit(ComponentTrack.DRILL));
            expect(
                    helper,
                    why.isPresent() && menu.refusal().equals(why) && drillTier(scene) == 1,
                    "a tier 3 unit on a tier 1 drill says %s, said %s",
                    why,
                    menu.refusal());
            int pack = SlotClicks.inventorySlot(menu, PartUnits.unit(ComponentTrack.DRILL)).index;
            click(menu, player, pack, ContainerInput.PICKUP);
            click(menu, player, menu.partSlot(ComponentTrack.DRILL).index, ContainerInput.PICKUP);
            expect(
                    helper,
                    menu.refusal().equals(why) && !menu.getCarried().isEmpty() && drillTier(scene) == 1,
                    "a click says the same and keeps the unit on the cursor, says %s",
                    menu.refusal());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /**
     * A hold over its bay's size (#2267) with units on the pod screen: a better part of any track still swaps in, a
     * bigger bay too, a worse bay is refused with its reason and kept, and no stack of the hold is lost by any of it.
     */
    @GameTest
    public void unitsSwapOverAHoldPastItsSizeAndNoneOfItIsLost(GameTestHelper helper) {
        Scene scene = drilled(helper);
        try {
            ServerPlayer player = scene.player();
            PodEntity pod = scene.pod();
            Item bay = PartUnits.unit(ComponentTrack.CARGO_BAY);
            PodComponents.installAndDropReplaced(
                    pod,
                    ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.CARGO_BAY, 1, scene.charter()));
            int held = PodStats.of(pod).cargoSlots() + 8;
            for (int slot = 0; slot < held; slot++) {
                pod.cargo().setAt(pod, HoldReason.BY_HAND, slot, new ItemStack(Items.STICK));
            }
            player.getInventory().setItem(0, drillUnit(2));
            PodMenu menu = open(helper, player, pod);
            menu.broadcastChanges();
            predictedShiftClick(helper, menu, scene, PartUnits.unit(ComponentTrack.DRILL));
            expect(
                    helper,
                    drillTier(scene) == 2
                            && inHold(pod, Items.STICK) == held
                            && menu.refusal().isEmpty(),
                    "a better drill fits: tier %s, %s of %s stacks, refusal %s",
                    drillTier(scene),
                    inHold(pod, Items.STICK),
                    held,
                    menu.refusal());

            ItemStack better = new ItemStack(bay);
            better.set(PartUnits.UNIT_TIER, new UnitTier(2));
            player.getInventory().setItem(0, better);
            shiftClickFromInventory(menu, player, bay);
            menu.broadcastChanges();
            int size = PodStats.of(pod).cargoSlots();
            expect(
                    helper,
                    held(player, bay) == 0 && size < held && inHold(pod, Items.STICK) == held,
                    "a tier 2 bay of %s fits over tier 1 and the %s stacks stay: %s",
                    size,
                    held,
                    inHold(pod, Items.STICK));

            player.getInventory().setItem(0, new ItemStack(bay));
            predictedShiftClick(helper, menu, scene, bay);
            expect(
                    helper,
                    menu.refusal()
                                    .equals(Optional.of(
                                            PartFitting.Refusal.ALREADY_FITTED.message(ComponentTrack.CARGO_BAY, 1)))
                            && held(player, bay) == 1
                            && PodStats.of(pod).cargoSlots() == size
                            && inHold(pod, Items.STICK) == held,
                    "a worse bay is refused with its reason and kept, and %s stacks stay: refusal %s, %s stacks",
                    held,
                    menu.refusal(),
                    inHold(pod, Items.STICK));

            player.getInventory().setItem(0, new ItemStack(Items.TORCH, 5));
            predictedShiftClick(helper, menu, scene, Items.TORCH);
            expect(
                    helper,
                    held(player, Items.TORCH) == 5 && menu.refusal().equals(Optional.of(PodCargo.overLine(held, size))),
                    "the hold takes nothing else and says why: %s",
                    menu.refusal());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    // ---- the strongbox (#1878) ----

    /** {@code pod} with a colony strongbox fitted for {@code charter}. */
    private static void fitStrongbox(GameTestHelper helper, PodEntity pod, CharterId charter) {
        PodComponents.install(
                pod, ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.STRONGBOX, 1, charter));
        expect(helper, PodStrongbox.fitted(pod), "the strongbox did not fit");
    }

    private static ItemStack inStrongbox(PodEntity pod, int index) {
        return PodStrongbox.readable(pod).orElseThrow().slots().get(index);
    }

    /**
     * The strongbox's four slots, a row over the hold's right end: a click puts a stack in and takes it out, a stack
     * dropped on a like stack merges in place, a shift-click from a slot sends it to the pack, and a shift-click from
     * the pack never lands in them, not even when the hold is full.
     */
    @GameTest
    public void theStrongboxTakesAndGivesByClickAndMergesInPlace(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            ServerPlayer player = scene.player();
            PodEntity pod = scene.pod();
            fitStrongbox(helper, pod, scene.charter());
            player.getInventory().add(new ItemStack(Items.EMERALD, 20));
            PodMenu menu = open(helper, player, pod);
            expect(helper, menu.strongboxShown(), "a fitted strongbox's slots do not show");
            expect(helper, PodStrongbox.SLOTS == 4, "the strongbox has %s slots, not 4", PodStrongbox.SLOTS);
            for (int i = 0; i < 4; i++) {
                expect(
                        helper,
                        menu.strongboxSlot(i).x == 275 + 18 * i && menu.strongboxSlot(i).y == 72,
                        "strongbox slot %s is at %s, %s",
                        i,
                        menu.strongboxSlot(i).x,
                        menu.strongboxSlot(i).y);
            }

            click(menu, player, SlotClicks.inventorySlot(menu, Items.EMERALD).index, ContainerInput.PICKUP);
            // Keep 12 on the cursor; the other 8 go back to the pack, to be merged in next.
            player.getInventory().add(menu.getCarried().split(8));
            click(menu, player, menu.strongboxSlot(1).index, ContainerInput.PICKUP);
            expect(
                    helper,
                    inStrongbox(pod, 1).is(Items.EMERALD)
                            && inStrongbox(pod, 1).getCount() == 12
                            && menu.getCarried().isEmpty(),
                    "a click puts the stack in the strongbox: slot 1 holds %s",
                    inStrongbox(pod, 1));
            click(menu, player, SlotClicks.inventorySlot(menu, Items.EMERALD).index, ContainerInput.PICKUP);
            click(menu, player, menu.strongboxSlot(1).index, ContainerInput.PICKUP);
            expect(
                    helper,
                    inStrongbox(pod, 1).getCount() == 20 && menu.getCarried().isEmpty(),
                    "a like stack merges in place: slot 1 holds %s",
                    inStrongbox(pod, 1));

            int slots = PodStats.of(pod).cargoSlots();
            for (int i = 0; i < slots; i++) {
                HoldLoads.add(pod, OreRegistry.stack(OreType.IRONIUM));
            }
            player.getInventory().add(new ItemStack(Items.DIRT, 5));
            shiftClickFromInventory(menu, player, Items.DIRT);
            expect(
                    helper,
                    held(player, Items.DIRT) == 5
                            && !inStrongbox(pod, 0).is(Items.DIRT)
                            && !inStrongbox(pod, 2).is(Items.DIRT),
                    "a shift-click from the pack with the hold full went to the strongbox");

            click(menu, player, menu.strongboxSlot(1).index, ContainerInput.QUICK_MOVE);
            expect(
                    helper,
                    held(player, Items.EMERALD) == 20
                            && !PodStrongbox.readable(pod).orElseThrow().holdsAnything(),
                    "a shift-click sends the strongbox's stack to the pack: %s held, the box %s",
                    held(player, Items.EMERALD),
                    PodStrongbox.readable(pod).orElseThrow().held());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /**
     * A strongbox moved off the pod keeps its slots showing while they hold something: they refuse a new stack and
     * give back what they hold. A wreck while the screen is open sends the box home (the slots are empty after and a
     * click takes nothing).
     */
    @GameTest
    public void aStrongboxWithItsPartGoneGivesBackAndAWreckWhileOpenLeavesNothing(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            ServerPlayer player = scene.player();
            PodEntity pod = scene.pod();
            fitStrongbox(helper, pod, scene.charter());
            pod.setAttached(
                    PodStrongbox.STATE, Versioned.of(PodStrongbox.EMPTY.with(0, new ItemStack(Items.EMERALD, 6))));
            PodEntity other = helper.spawn(PodRegistry.POD, 4, 1, 4);
            TestCleanups.onFinish(helper, other::discard);
            PodComponents.register(other, scene.charter());
            PodComponents.moveBetterParts(pod, other, scene.charter());
            expect(helper, !PodStrongbox.fitted(pod), "the strongbox did not move");
            player.getInventory().add(new ItemStack(Items.DIRT, 3));
            PodMenu menu = open(helper, player, pod);
            expect(helper, menu.strongboxShown(), "slots that still hold something do not show");
            click(menu, player, SlotClicks.inventorySlot(menu, Items.DIRT).index, ContainerInput.PICKUP);
            click(menu, player, menu.strongboxSlot(1).index, ContainerInput.PICKUP);
            expect(
                    helper,
                    inStrongbox(pod, 1).isEmpty() && menu.getCarried().is(Items.DIRT),
                    "a strongbox with no part took %s",
                    inStrongbox(pod, 1));
            menu.setCarried(ItemStack.EMPTY);
            click(menu, player, menu.strongboxSlot(0).index, ContainerInput.PICKUP);
            expect(
                    helper,
                    menu.getCarried().is(Items.EMERALD) && menu.getCarried().getCount() == 6,
                    "the part gone, its stack does not come back: carried %s",
                    menu.getCarried());
            menu.setCarried(ItemStack.EMPTY);
            expect(helper, !menu.strongboxShown(), "empty slots with no part still show");

            fitStrongbox(helper, pod, scene.charter());
            pod.setAttached(
                    PodStrongbox.STATE, Versioned.of(PodStrongbox.EMPTY.with(2, new ItemStack(Items.EMERALD, 4))));
            pod.damageHull(pod.maxHull());
            click(menu, player, menu.strongboxSlot(2).index, ContainerInput.PICKUP);
            expect(
                    helper,
                    menu.getCarried().isEmpty()
                            && !PodStrongbox.readable(pod).orElseThrow().holdsAnything(),
                    "a wreck while open left %s in the box and %s on the cursor",
                    PodStrongbox.readable(pod).orElseThrow().held(),
                    menu.getCarried());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /**
     * The strongbox's saved form: it survives a save and a load; a literal version 1 body loads; an unreadable one
     * (a later version) is written back as it was read, and shows and takes nothing.
     */
    @GameTest
    public void theStrongboxSurvivesASaveReadsItsVersionOneBodyAndKeepsAnUnreadableOne(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        pod.setAttached(PodStrongbox.STATE, Versioned.of(PodStrongbox.EMPTY.with(3, new ItemStack(Items.EMERALD, 5))));
        PodEntity loaded = reload(helper, pod);
        expect(
                helper,
                PodStrongbox.readable(loaded)
                                .map(box -> box.slots().get(3).getCount())
                                .orElse(0)
                        == 5,
                "the loaded strongbox holds %s",
                loaded.getAttached(PodStrongbox.STATE));
        loaded.discard();

        CompoundTag body = new CompoundTag();
        body.putInt("version", 1);
        ListTag slots = new ListTag();
        CompoundTag emerald = new CompoundTag();
        emerald.putString("id", "minecraft:emerald");
        emerald.putInt("count", 7);
        slots.add(emerald);
        slots.add(new CompoundTag());
        slots.add(new CompoundTag());
        slots.add(new CompoundTag());
        body.put("slots", slots);
        Versioned<PodStrongbox> read = PodStrongbox.CODEC
                .parse(level.registryAccess().createSerializationContext(NbtOps.INSTANCE), body)
                .getOrThrow();
        expect(
                helper,
                read instanceof Versioned.Readable<PodStrongbox> current
                        && current.value().slots().get(0).is(Items.EMERALD)
                        && current.value().slots().get(0).getCount() == 7
                        && current.value().held().size() == 1,
                "the version 1 body read as %s",
                read);

        PodEntity future = helper.spawn(PodRegistry.POD, 2, 2, 2);
        UnreadableChecks.makeUnreadable(future, PodStrongbox.STATE);
        PodEntity again = reload(helper, future);
        try {
            expect(
                    helper,
                    again.getAttached(PodStrongbox.STATE) instanceof Versioned.Unreadable<PodStrongbox>,
                    "an unreadable strongbox did not survive a save: %s",
                    again.getAttached(PodStrongbox.STATE));
            helper.succeed();
        } finally {
            again.discard();
        }
    }

    /** Saves {@code pod}, discards it and loads a new pod from what it wrote. */
    private static PodEntity reload(GameTestHelper helper, PodEntity pod) {
        ServerLevel level = helper.getLevel();
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        pod.discard();
        return (PodEntity) EntityType.create(
                        PodRegistry.POD,
                        TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()),
                        level,
                        EntitySpawnReason.LOAD)
                .orElseThrow(() -> failure(helper, "the saved pod did not load"));
    }

    // ---- no dupes ----

    @GameTest
    public void closingWithAStackOnTheCursorGivesItBackAndChangesNothingElse(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            ServerPlayer player = scene.player();
            player.getInventory().add(new ItemStack(Items.DIRT, 10));
            player.getInventory().add(new ItemStack(Items.COAL, 8));
            PodMenu menu = open(helper, player, scene.pod());
            scene.pod().setFuel(PodTuning.DEFAULT.shell().fullFuel());
            shiftClickFromInventory(menu, player, Items.COAL);
            click(menu, player, SlotClicks.inventorySlot(menu, Items.DIRT).index, ContainerInput.PICKUP);
            click(menu, player, menu.holdSlot(2).index, ContainerInput.PICKUP);
            click(menu, player, menu.holdSlot(2).index, ContainerInput.PICKUP);
            int carried = menu.getCarried().getCount();
            player.closeContainer();
            expect(
                    helper,
                    player.containerMenu == player.inventoryMenu
                            && held(player, Items.DIRT) == 10
                            && inHold(scene.pod(), Items.DIRT) == 0
                            && carried == 10,
                    "the carried 10 dirt return to the pack and the hold keeps none: %s held, %s in the hold",
                    held(player, Items.DIRT),
                    inHold(scene.pod(), Items.DIRT));
            PodMenu again = open(helper, player, scene.pod());
            expect(
                    helper,
                    again.fuelSlot().getItem().getCount() == 8 && held(player, Items.COAL) == 0,
                    "the fuel slot keeps its 8 coal over a close and a reopen, holds %s",
                    again.fuelSlot().getItem());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    @GameTest
    public void twoViewersShareOneHoldAndNothingIsMadeOrLost(GameTestHelper helper) {
        Scene scene = scene(helper);
        MockPlayer second = join(helper);
        try {
            TestCharters.join(helper, helper.getLevel().getServer(), scene.charter(), scene.player(), second.player());
            standBy(second, scene.pod());
            ServerPlayer pilot = scene.player();
            ServerPlayer crew = second.player();
            pilot.getInventory().add(new ItemStack(Items.DIRT, 10));
            crew.getInventory().add(new ItemStack(Items.STONE, 7));
            pilot.getInventory().add(new ItemStack(Items.COAL, 5));
            scene.pod().setFuel(PodTuning.DEFAULT.shell().fullFuel());
            PodMenu outside = open(helper, pilot, scene.pod());
            // The coal is in the fuel slot before the second screen opens, so a copy per screen would show it twice.
            shiftClickFromInventory(outside, pilot, Items.COAL);
            PodMenu inside = open(helper, crew, scene.pod());

            shiftClickFromInventory(outside, pilot, Items.DIRT);
            inside.broadcastChanges();
            click(inside, crew, inside.holdSlot(0).index, ContainerInput.PICKUP);
            click(outside, pilot, outside.holdSlot(0).index, ContainerInput.PICKUP);
            expect(
                    helper,
                    inside.getCarried().getCount() == 10 && outside.getCarried().isEmpty(),
                    "one viewer takes the dirt and the other finds the slot empty: %s and %s",
                    inside.getCarried(),
                    outside.getCarried());
            click(inside, crew, inside.holdSlot(0).index, ContainerInput.PICKUP);
            click(inside, crew, inside.fuelSlot().index, ContainerInput.QUICK_MOVE);
            click(outside, pilot, outside.fuelSlot().index, ContainerInput.QUICK_MOVE);
            pilot.closeContainer();
            crew.closeContainer();
            int dirt = held(pilot, Items.DIRT) + held(crew, Items.DIRT) + inHold(scene.pod(), Items.DIRT);
            int coal = held(pilot, Items.COAL) + held(crew, Items.COAL);
            expect(
                    helper,
                    dirt == 10 && coal == 5 && held(crew, Items.STONE) == 7,
                    "two viewers made or lost nothing: %s dirt, %s coal, %s stone",
                    dirt,
                    coal,
                    held(crew, Items.STONE));
            helper.succeed();
        } finally {
            second.leave();
            scene.clean();
        }
    }

    @GameTest
    public void aPodRemovedOrUnloadedWhileOpenGivesNothingAndTakesNothing(GameTestHelper helper) {
        List<Entity.RemovalReason> reasons =
                List.of(Entity.RemovalReason.DISCARDED, Entity.RemovalReason.UNLOADED_TO_CHUNK);
        List<String> problems = new ArrayList<>();
        for (Entity.RemovalReason reason : reasons) {
            Scene scene = scene(helper);
            try {
                ServerPlayer player = scene.player();
                PodEntity pod = scene.pod();
                pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
                player.getInventory().add(new ItemStack(Items.DIRT, 4));
                player.getInventory().add(new ItemStack(Items.COAL, 3));
                PodMenu menu = open(helper, player, pod);
                shiftClickFromInventory(menu, player, Items.DIRT);
                shiftClickFromInventory(menu, player, Items.COAL);
                player.getInventory().add(new ItemStack(Items.STONE, 2));
                pod.remove(reason);
                click(menu, player, menu.holdSlot(0).index, ContainerInput.PICKUP);
                click(menu, player, menu.fuelSlot().index, ContainerInput.QUICK_MOVE);
                ItemStack fromHold = menu.getCarried().copy();
                menu.setCarried(ItemStack.EMPTY);
                shiftClickFromInventory(menu, player, Items.STONE);
                if (!fromHold.isEmpty()
                        || held(player, Items.DIRT) != 0
                        || held(player, Items.COAL) != 0
                        || held(player, Items.STONE) != 2
                        || menu.stillValid(player)) {
                    problems.add(reason + ": carried " + fromHold + ", held " + held(player, Items.DIRT) + " dirt "
                            + held(player, Items.COAL) + " coal " + held(player, Items.STONE) + " stone, valid "
                            + menu.stillValid(player));
                }
            } finally {
                scene.clean();
            }
        }
        expect(helper, problems.isEmpty(), "a gone pod must give and take nothing: %s", problems);
        helper.succeed();
    }

    // ---- closing ----

    @GameTest
    public void walkingAwayClosesTheScreen(GameTestHelper helper) {
        Scene scene = scene(helper);
        PodMenu menu = open(helper, scene.player(), scene.pod());
        expect(helper, menu.stillValid(scene.player()), "the screen is valid beside the pod");
        scene.mock().teleportTo(helper.getLevel(), scene.pod().position().add(20, 0, 0), 0f, 0f);
        expect(helper, !menu.stillValid(scene.player()), "out of reach, the screen is no longer valid");
        helper.succeedWhen(() -> {
            expect(
                    helper,
                    scene.player().containerMenu == scene.player().inventoryMenu,
                    "the player's next tick closes it, open %s",
                    scene.player().containerMenu);
        });
    }

    @GameTest
    public void leavingTheSeatClosesAScreenOpenedFromIt(GameTestHelper helper) {
        Scene scene = scene(helper);
        expect(helper, scene.player().startRiding(scene.pod(), true, false), "the crew should board");
        PodMenu menu = open(helper, scene.player(), scene.pod());
        expect(helper, menu.stillValid(scene.player()), "the screen is valid in the seat");
        scene.player().stopRiding();
        standBy(scene.mock(), scene.pod());
        expect(helper, !menu.stillValid(scene.player()), "out of the seat, a screen opened from it is not valid");
        helper.succeedWhen(() -> {
            expect(
                    helper,
                    scene.player().containerMenu == scene.player().inventoryMenu,
                    "the player's next tick closes it, open %s",
                    scene.player().containerMenu);
        });
    }

    @GameTest
    public void aRemovedPodClosesTheScreen(GameTestHelper helper) {
        Scene scene = scene(helper);
        PodMenu menu = open(helper, scene.player(), scene.pod());
        scene.pod().discard();
        expect(helper, !menu.stillValid(scene.player()), "with the pod gone, the screen is not valid");
        helper.succeedWhen(() -> {
            expect(
                    helper,
                    scene.player().containerMenu == scene.player().inventoryMenu,
                    "the player's next tick closes it, open %s",
                    scene.player().containerMenu);
        });
    }

    @GameTest
    public void everyTrackHasALockedSlotWithAGhost(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            PodMenu menu = open(helper, scene.player(), scene.pod());
            List<ComponentTrack> wrong = new ArrayList<>();
            for (ComponentTrack track : ComponentTrack.values()) {
                SlottedMenu.RuleSlot slot = menu.partSlot(track);
                // A part with no unit (the listener, the return gauge) takes nothing: the terminal fits it.
                boolean fits = track.hasUnit()
                        ? slot.rule().fits().test(new ItemStack(PartUnits.unit(track)))
                        : !slot.rule().fits().test(new ItemStack(ComponentItems.item(track)));
                if (!slot.rule().locks() || slot.rule().ghost().isEmpty() || !fits) {
                    wrong.add(track);
                }
            }
            expect(
                    helper,
                    wrong.isEmpty(),
                    "these tracks' slots do not lock, show a ghost and take the unit: %s",
                    wrong);
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    // ---- the offhand (#1670) ----

    /**
     * The offhand slot sits beside the pack, as in the vanilla inventory, and moves items as vanilla's does: a click
     * puts a stack in and takes it out, a shift-click sends it back to the pack (not into the hold), and the swap-hands
     * key over a pack slot swaps that slot with the offhand.
     */
    @GameTest
    public void theOffhandSlotTakesAndGivesByClickShiftClickAndTheSwapKey(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            ServerPlayer player = scene.player();
            player.getInventory().add(new ItemStack(Items.TORCH, 4));
            PodMenu menu = open(helper, scene.player(), scene.pod());
            Slot offhand = menu.offhandSlot();
            expect(
                    helper,
                    offhand.container == player.getInventory() && offhand.getContainerSlot() == Inventory.SLOT_OFFHAND,
                    "the offhand slot shows the player's offhand, it shows slot %s of %s",
                    offhand.getContainerSlot(),
                    offhand.container);

            click(menu, player, SlotClicks.inventorySlot(menu, Items.TORCH).index, ContainerInput.PICKUP);
            click(menu, player, offhand.index, ContainerInput.PICKUP);
            expect(
                    helper,
                    player.getOffhandItem().is(Items.TORCH)
                            && player.getOffhandItem().getCount() == 4
                            && menu.getCarried().isEmpty(),
                    "a click puts the torches in the offhand, it holds %s",
                    player.getOffhandItem());

            click(menu, player, offhand.index, ContainerInput.QUICK_MOVE);
            expect(
                    helper,
                    player.getOffhandItem().isEmpty()
                            && held(player, Items.TORCH) == 4
                            && inHold(scene.pod(), Items.TORCH) == 0,
                    "a shift-click sends the offhand to the pack, not the hold: offhand %s, %s in the hold",
                    player.getOffhandItem(),
                    inHold(scene.pod(), Items.TORCH));

            menu.clicked(
                    SlotClicks.inventorySlot(menu, Items.TORCH).index,
                    Inventory.SLOT_OFFHAND,
                    ContainerInput.SWAP,
                    player);
            expect(
                    helper,
                    player.getOffhandItem().is(Items.TORCH)
                            && player.getOffhandItem().getCount() == 4,
                    "the swap-hands key over the torches moves them to the offhand, it holds %s",
                    player.getOffhandItem());

            click(menu, player, offhand.index, ContainerInput.PICKUP);
            expect(
                    helper,
                    player.getOffhandItem().isEmpty() && menu.getCarried().is(Items.TORCH),
                    "a click takes the torches out of the offhand, the cursor holds %s",
                    menu.getCarried());
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /**
     * A shift-click from the hold or the fuel slot goes to the pack's 36 slots, never into the offhand: not when it is
     * empty, and not when it holds the same item with room on its stack while the pack has room too.
     */
    @GameTest
    public void aShiftClickFromTheHoldOrTheFuelSlotNeverLandsInTheOffhand(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            ServerPlayer player = scene.player();
            PodEntity pod = scene.pod();
            PodMenu menu = open(helper, player, pod);

            pod.cargo().setAt(pod, HoldReason.BY_HAND, 0, new ItemStack(Items.TORCH, 4));
            click(menu, player, menu.holdSlot(0).index, ContainerInput.QUICK_MOVE);
            expect(
                    helper,
                    player.getOffhandItem().isEmpty() && held(player, Items.TORCH) == 4,
                    "torches shift-clicked from the hold go to the pack, not the empty offhand: offhand %s, %s held",
                    player.getOffhandItem(),
                    held(player, Items.TORCH));

            player.getInventory().clearContent();
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TORCH, 1));
            pod.cargo().setAt(pod, HoldReason.BY_HAND, 0, new ItemStack(Items.TORCH, 4));
            click(menu, player, menu.holdSlot(0).index, ContainerInput.QUICK_MOVE);
            expect(
                    helper,
                    player.getOffhandItem().getCount() == 1 && held(player, Items.TORCH) == 5,
                    "torches shift-clicked from the hold skip the offhand's torch stack: offhand %s, %s held",
                    player.getOffhandItem(),
                    held(player, Items.TORCH));

            player.getInventory().clearContent();
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.COAL, 1));
            pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            menu.fuelSlot().set(new ItemStack(Items.COAL, 4));
            click(menu, player, menu.fuelSlot().index, ContainerInput.QUICK_MOVE);
            expect(
                    helper,
                    player.getOffhandItem().getCount() == 1 && held(player, Items.COAL) == 5,
                    "coal shift-clicked from the fuel slot skips the offhand's coal stack: offhand %s, %s held",
                    player.getOffhandItem(),
                    held(player, Items.COAL));
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /** No slot of the screen sits on another: the offhand fits between the pack and the hold. */
    @GameTest
    public void noTwoSlotsOfTheScreenOverlap(GameTestHelper helper) {
        Scene scene = scene(helper);
        try {
            PodMenu menu = open(helper, scene.player(), scene.pod());
            List<String> overlaps = new ArrayList<>();
            for (int i = 0; i < menu.slots.size(); i++) {
                Slot a = menu.slots.get(i);
                for (Slot b : menu.slots.subList(i + 1, menu.slots.size())) {
                    if (Math.abs(a.x - b.x) < SLOT_INSIDE && Math.abs(a.y - b.y) < SLOT_INSIDE) {
                        overlaps.add(a.index + " at " + a.x + "," + a.y + " and " + b.index + " at " + b.x + "," + b.y);
                    }
                }
            }
            expect(helper, overlaps.isEmpty(), "these slots overlap: %s", overlaps);
            helper.succeed();
        } finally {
            scene.clean();
        }
    }
}
