package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectRefused;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.fuel.FuelLitres;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.ore.OreTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelItems;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** Server GameTests for the fuel can (#2275): filled at the pump for its price, emptied into any pod by hand. */
public class FuelCanTest {
    private static final float FULL = PodTuning.DEFAULT.shell().fullFuel();
    private static final float CAN = FuelTuning.DEFAULT.can().litres();
    private static final float NEAR = 0.01f;

    @GameTest
    public void aFullCanWakesAStrandedPodAndIsKept(GameTestHelper helper) {
        PodEntity pod = pod(helper, PodRegistry.POD);
        pod.setFuel(0);
        pod.setStranded(true);
        MockPlayer pourer = holding(helper, "can-pourer", FuelCan.full());

        InteractionResult result = use(pourer, pod);

        // A stock Mole's tank is the can's own 10 litres, so full.
        expect(helper, result.consumesAction(), "the pour answers %s", result);
        expect(helper, pod.fuel() == FULL, "the pod holds %s of %s", pod.fuel(), FULL);
        expect(helper, !pod.stranded(), "the pod is still stranded");
        expect(helper, held(pourer).is(FuelRegistry.FUEL_CAN), "the can is kept");
        expect(helper, FuelCan.litres(held(pourer)) == 0f, "%s L stay in it", FuelCan.litres(held(pourer)));
        expect(
                helper,
                pourer.player().getInventory().contains(stack -> stack.is(FuelRegistry.FUEL_CAN)),
                "the empty can is in the pack");
        // The messages reach the mock player after this tick.
        helper.runAfterDelay(2, () -> {
            expect(helper, told(pourer.actionBarMessages(), "can_poured_last") == 1, "told where to refill the can");
            expect(helper, told(pourer.actionBarMessages(), "can_poured") == 0, "and not what is left in it");
            helper.succeed();
        });
    }

    @GameTest
    public void aNearlyFullPodTakesWhatFitsAndTheRestStaysInTheCan(GameTestHelper helper) {
        PodEntity pod = pod(helper, PodRegistry.POD);
        float tank = PodStats.of(pod).tankLitres();
        pod.setFuel(FULL * (tank - 3f) / tank);
        MockPlayer pourer = holding(helper, "can-topper", FuelCan.full());

        use(pourer, pod);

        expect(helper, pod.fuel() == FULL, "the tank is full, holds %s", pod.fuel());
        expect(
                helper,
                Math.abs(FuelCan.litres(held(pourer)) - (CAN - 3f)) < NEAR,
                "7 L stay in the can, not %s",
                FuelCan.litres(held(pourer)));
        // Full now: a second press is no pour, so it boards as an empty hand does.
        InteractionResult again = use(pourer, pod);
        expect(helper, again == InteractionResult.PASS, "a full pod leaves the can alone, got %s", again);
        expect(helper, Math.abs(FuelCan.litres(held(pourer)) - (CAN - 3f)) < NEAR, "and takes nothing from it");
        // The messages reach the mock player after this tick.
        helper.runAfterDelay(2, () -> {
            expect(helper, told(pourer.actionBarMessages(), "can_poured") == 1, "told what is left in the can");
            expect(helper, told(pourer.actionBarMessages(), "can_poured_last") == 0, "and not to refill it");
            helper.succeed();
        });
    }

    @GameTest
    public void anEmptyCanFuelsNothingAndLetsItsPlayerBoard(GameTestHelper helper) {
        PodEntity pod = pod(helper, PodRegistry.POD);
        pod.setFuel(0);
        pod.setStranded(true);
        MockPlayer pourer = holding(helper, "can-empty", new ItemStack(FuelRegistry.FUEL_CAN));

        expect(helper, use(pourer, pod) == InteractionResult.PASS, "a dry pod is boarded with an empty can in hand");
        expect(helper, pod.stranded() && pod.fuel() == 0, "and stays dry");
        pod.setFuel(FULL / 2);
        pod.setStranded(false);
        expect(helper, use(pourer, pod) == InteractionResult.PASS, "and so is a pod that runs");
        // The messages reach the mock player after this tick.
        helper.runAfterDelay(2, () -> {
            expect(
                    helper,
                    told(pourer.chatMessages(), "can_empty") == 1,
                    "told once: by the dry pod, not by the one that runs");
            helper.succeed();
        });
    }

    /** ADR 0226: poured from outside, so not from the seat of another pod either. */
    @GameTest
    public void aCanIsNotPouredFromAnotherPodsSeat(GameTestHelper helper) {
        PodEntity dry = pod(helper, PodRegistry.POD);
        dry.setFuel(0);
        dry.setStranded(true);
        PodEntity ridden = pod(helper, PodRegistry.POD);
        MockPlayer pourer = holding(helper, "can-seated", FuelCan.full());
        expect(helper, pourer.player().startRiding(ridden, true, false), "sits in a pod of their own");

        expect(helper, use(pourer, dry) == InteractionResult.FAIL, "the pour is refused");
        expect(helper, dry.stranded() && dry.fuel() == 0, "the dry pod stays dry");
        expect(helper, FuelCan.litres(held(pourer)) == CAN, "and the can full");

        pourer.player().stopRiding();
        use(pourer, dry);
        expect(helper, !dry.stranded(), "out of the seat it pours");
        helper.succeed();
    }

    /** The disk refuses what is no fuel at all and reads too much as a full can; the wire and the code refuse both. */
    @GameTest
    public void aCanHoldsNoMoreThanItCanAndNoLessThanSome(GameTestHelper helper) {
        for (float bad : new float[] {0f, -1f, Float.NaN, CAN + 1f, Float.POSITIVE_INFINITY}) {
            CompoundTag body = new CompoundTag();
            body.putFloat("litres", bad);
            var read = FuelLitres.BODY.codec().parse(NbtOps.INSTANCE, body);
            if (bad == CAN + 1f) {
                // Saved when a can held more: read as full.
                expect(helper, read.getOrThrow().litres() == CAN, "%s L from the disk reads as %s", bad, read);
            } else {
                expect(helper, read.isError(), "%s L from the disk", bad);
            }
            ByteBuf wire = Unpooled.buffer();
            wire.writeFloat(bad);
            expect(helper, refused(() -> FuelLitres.STREAM_CODEC.decode(wire)), "%s L from the wire", bad);
        }
        expect(helper, new FuelLitres(CAN).litres() == CAN, "a full can is fine");
        helper.succeed();
    }

    private static boolean refused(Runnable make) {
        try {
            make.run();
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    /** As coal: nobody is asked whose pod it is, and a stranded tug or an ownerless derelict takes it too. */
    @GameTest
    public void anyPodTakesACanAsItTakesCoal(GameTestHelper helper) {
        MockPlayer pourer = holding(helper, "can-stranger", FuelCan.full());
        MockPlayer owner = MockPlayers.join(helper, "can-pod-owner");
        PodEntity theirs = pod(helper, PodRegistry.POD);
        PodComponents.register(theirs, found(helper, owner));
        for (PodEntity pod : new PodEntity[] {theirs, pod(helper, PodRegistry.TUG), pod(helper, PodRegistry.POD)}) {
            for (ItemStack fuel : new ItemStack[] {new ItemStack(Items.COAL), FuelCan.full()}) {
                pod.setFuel(0);
                pod.setStranded(true);
                pourer.player().setItemInHand(InteractionHand.MAIN_HAND, fuel.copy());
                use(pourer, pod);
                expect(helper, !pod.stranded() && pod.fuel() > 0, "%s wakes %s", fuel, pod.chassis());
            }
        }
        helper.succeed();
    }

    @GameTest
    public void aSpectatorPoursNothing(GameTestHelper helper) {
        PodEntity pod = pod(helper, PodRegistry.POD);
        pod.setFuel(0);
        MockPlayer watcher = holding(helper, "can-watcher", FuelCan.full());
        watcher.player().setGameMode(GameType.SPECTATOR);
        use(watcher, pod);
        expect(helper, pod.fuel() == 0 && FuelCan.litres(held(watcher)) == CAN, "a spectator pours nothing");
        helper.succeed();
    }

    /** The slot feeds the tank by itself, so a can, which empties only by a player's act, is not pod fuel. */
    @GameTest
    public void theCanIsNotFuelForTheFuelSlot(GameTestHelper helper) {
        expect(helper, !FuelCan.full().is(PodFuelItems.TAG), "a can is not in the pod_fuel tag");
        expect(helper, PodFuelItems.litresOf(FuelCan.full()).isEmpty(), "and has no litres a slot could feed");
        helper.succeed();
    }

    /**
     * What the hangar tells a crew whose wreck lies under layer 5 (#2717): one person carries two full cans, still
     * walks, and pours both into a rescue tug, the second once the first has burned.
     */
    @GameTest
    public void onePersonCarriesAndPoursTwoCans(GameTestHelper helper) {
        PodEntity tug = pod(helper, PodRegistry.TUG);
        MockPlayer pourer = holding(helper, "can-carrier", FuelCan.full());
        expect(helper, pourer.player().getInventory().add(FuelCan.full()), "the pack takes no second can");
        double slowed = OreTuning.DEFAULT.slowdown(OreEncumbrance.carriedMass(pourer.player()));
        expect(helper, slowed < 0.6, "two full cans slow a person by %s", slowed);
        float poured = 0f;
        for (int trip = 0; trip < 4; trip++) {
            tug.setFuel(0);
            if (FuelCan.litres(held(pourer)) == 0f) {
                ItemStack other = pourer.player().getInventory().getNonEquipmentItems().stream()
                        .filter(stack -> FuelCan.litres(stack) > 0f)
                        .findFirst()
                        .orElse(ItemStack.EMPTY);
                if (other.isEmpty()) {
                    break;
                }
                ItemStack inHand = other.copy();
                other.setCount(0);
                pourer.player().setItemInHand(InteractionHand.MAIN_HAND, inHand);
            }
            use(pourer, tug);
            poured += tug.fuel() / FULL * PodStats.of(tug).tankLitres();
        }
        expect(helper, Math.abs(poured - 2 * CAN) < 10 * NEAR, "two cans poured %s L into the tug", poured);
        helper.succeed();
    }

    @GameTest
    public void theCanWeighsItsFuel(GameTestHelper helper) {
        FuelTuning.Can can = FuelTuning.DEFAULT.can();
        float empty = OreEncumbrance.massOf(new ItemStack(FuelRegistry.FUEL_CAN));
        float full = OreEncumbrance.massOf(FuelCan.full());
        expect(helper, Math.abs(empty - can.emptyMass()) < NEAR, "an empty can weighs %s", empty);
        expect(helper, Math.abs(full - can.fullMass()) < NEAR, "a full can weighs %s", full);
        float coal = FuelTuning.DEFAULT.weight().coal() / 2f;
        expect(helper, full / can.litres() > 2 * coal, "a litre in a can weighs over twice a litre of coal");
        helper.succeed();
    }

    @GameTest
    public void thePumpFillsTheCanAtItsPriceALitre(GameTestHelper helper) {
        BlockPos pump = pump(helper);
        MockPlayer buyer = atPump(helper, "can-buyer", pump);
        CharterId charter = found(helper, buyer);
        TestMoney.deposit(helper.getLevel().getServer(), charter, 13);
        WorldData.with(helper.getLevel().getServer(), TownPower.TYPE, TownPowers.on(), () -> {
            expectRefused(helper, fill(buyer, pump), "filling with no can");
            expect(helper, account(helper, charter) == 13, "and nothing is charged");

            buyer.player().getInventory().add(new ItemStack(FuelRegistry.FUEL_CAN));
            expectDone(helper, fill(buyer, pump), "filling an empty can");
            ItemStack can = carried(helper, buyer);
            expect(helper, FuelCan.litres(can) == CAN, "to the brim, holds %s", FuelCan.litres(can));
            expect(helper, account(helper, charter) == 3, "for $10, left with %s", account(helper, charter));
            expectTold(helper, buyer, "can_filled", "10.0");

            expectRefused(helper, fill(buyer, pump), "filling a full can");
            expect(helper, account(helper, charter) == 3, "and nothing is charged");

            // Poured out into a pod, then filled with what the account pays for.
            PodEntity pod = pod(helper, PodRegistry.POD);
            pod.setFuel(0);
            buyer.player().getInventory().clearContent();
            buyer.player().setItemInHand(InteractionHand.MAIN_HAND, can.copy());
            use(buyer, pod);
            expectDone(helper, fill(buyer, pump), "filling with $3");
            expect(helper, FuelCan.litres(held(buyer)) == 3f, "3 L, holds %s", FuelCan.litres(held(buyer)));
            expect(helper, account(helper, charter) == 0, "for all $3");
            expectTold(helper, buyer, "can_filled_short", "3.0");
            expectRefused(helper, fill(buyer, pump), "filling from an empty account");
            expect(helper, FuelCan.litres(held(buyer)) == 3f, "and the can is as it was");
        });
        helper.succeed();
    }

    /** #2587: the button stays FILL CAN while another can has room, so a full fill says its line too. */
    @GameTest
    public void aFillWithASecondEmptyCanSaysWhatTheCanHolds(GameTestHelper helper) {
        BlockPos pump = pump(helper);
        MockPlayer buyer = atPump(helper, "can-two", pump);
        CharterId charter = found(helper, buyer);
        TestMoney.deposit(helper.getLevel().getServer(), charter, 100);
        WorldData.with(helper.getLevel().getServer(), TownPower.TYPE, TownPowers.on(), () -> {
            buyer.player().getInventory().add(new ItemStack(FuelRegistry.FUEL_CAN));
            buyer.player().getInventory().add(new ItemStack(FuelRegistry.FUEL_CAN));
            expectDone(helper, fill(buyer, pump), "filling the first can");
            expect(helper, FuelCan.toFill(buyer.player()).isPresent(), "the second still has room");
            expectTold(helper, buyer, "can_filled", "10.0");
        });
        helper.succeed();
    }

    @GameTest
    public void aCanIsSoldEmpty(GameTestHelper helper) {
        ItemStack sold = new ItemStack(RepairRegistry.item(Consumable.FUEL_CAN));
        expect(helper, sold.is(FuelRegistry.FUEL_CAN), "the pump's ware is the can");
        expect(helper, FuelCan.litres(sold) == 0f, "with no free fuel in it");
        helper.succeed();
    }

    @GameTest
    public void theLitresAreSavedAndAnUnknownVersionIsLeftAlone(GameTestHelper helper) {
        RegistryOps<Tag> ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        Tag saved = ItemStack.CODEC.encodeStart(ops, FuelCan.full()).getOrThrow();
        ItemStack loaded = ItemStack.CODEC.parse(ops, saved).getOrThrow();
        expect(helper, FuelCan.litres(loaded) == CAN, "a saved can keeps its fuel, has %s", FuelCan.litres(loaded));
        CompoundTag raw = new CompoundTag();
        raw.putInt("v", 99);
        loaded.set(FuelRegistry.FUEL_LITRES, new Versioned.Unreadable<>(raw));
        expect(helper, FuelCan.litres(loaded) == 0f, "an unreadable can pours nothing");
        BlockPos pump = pump(helper);
        MockPlayer buyer = atPump(helper, "can-newer", pump);
        CharterId charter = found(helper, buyer);
        TestMoney.deposit(helper.getLevel().getServer(), charter, 100);
        buyer.player().setItemInHand(InteractionHand.MAIN_HAND, loaded);
        WorldData.with(helper.getLevel().getServer(), TownPower.TYPE, TownPowers.on(), () -> {
            expectRefused(helper, fill(buyer, pump), "filling an unreadable can");
            expect(helper, account(helper, charter) == 100, "and charges nothing");
        });
        expect(
                helper,
                held(buyer).get(FuelRegistry.FUEL_LITRES) instanceof Versioned.Unreadable<FuelLitres> kept
                        && kept.raw().equals(raw),
                "what the other version saved is still there");
        helper.succeed();
    }

    /** The last line {@code mock} was told: the can holds {@code litres}, said as {@code name} says it. */
    private static void expectTold(GameTestHelper helper, MockPlayer mock, String name, String litres) {
        mock.readSent();
        List<Component> bar = mock.actionBarMessages();
        String said = bar.isEmpty() ? "" : bar.getLast().getString();
        String expected = Component.translatable(
                        "message.deepcharter.fuel." + name,
                        litres,
                        FuelTuning.DEFAULT.can().shownLitres())
                .getString();
        expect(helper, said.equals(expected), "the line should be '%s', was '%s'", expected, said);
    }

    /** How many of {@code lines} are the fuel message {@code name}. */
    private static long told(List<Component> lines, String name) {
        return lines.stream()
                .filter(line -> line.getContents() instanceof TranslatableContents words
                        && words.getKey().equals("message.deepcharter.fuel." + name))
                .count();
    }

    private static ItemStack held(MockPlayer mock) {
        return mock.player().getMainHandItem();
    }

    private static ItemStack carried(GameTestHelper helper, MockPlayer mock) {
        return mock.player().getInventory().getNonEquipmentItems().stream()
                .filter(stack -> stack.is(FuelRegistry.FUEL_CAN))
                .findFirst()
                .orElseThrow(() -> failure(helper, "no can in the pack"));
    }

    private static InteractionResult use(MockPlayer mock, PodEntity pod) {
        return UseEntity.on(mock.player(), pod.level(), InteractionHand.MAIN_HAND, pod);
    }

    private static Optional<TerminalRefusal> fill(MockPlayer mock, BlockPos pump) {
        return Terminals.act(mock.player(), pump, FuelCan.FILL, new CompoundTag());
    }

    private static long account(GameTestHelper helper, CharterId charter) {
        return Charters.findOrThrow(helper.getLevel().getServer(), charter)
                .orElseThrow()
                .account();
    }

    private static CharterId found(GameTestHelper helper, MockPlayer mock) {
        UUID id = mock.player().getUUID();
        expect(
                helper,
                Charters.found(
                                helper.getLevel().getServer(),
                                id,
                                "Can " + UUID.randomUUID().toString().substring(0, 8))
                        .isEmpty(),
                "founding a charter should succeed");
        return Charters.charterOfOrThrow(helper.getLevel().getServer(), id)
                .orElseThrow()
                .id();
    }

    private static MockPlayer holding(GameTestHelper helper, String name, ItemStack stack) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.player().setItemInHand(InteractionHand.MAIN_HAND, stack);
        return mock;
    }

    private static BlockPos pump(GameTestHelper helper) {
        BlockPos pump = helper.absolutePos(new BlockPos(1, 2, 1));
        helper.getLevel().setBlock(pump, TerminalTypes.FUEL_PUMP.block().defaultBlockState(), 3);
        return pump;
    }

    private static MockPlayer atPump(GameTestHelper helper, String name, BlockPos pump) {
        MockPlayer mock = holding(helper, name, ItemStack.EMPTY);
        Vec3 centre = Vec3.atCenterOf(pump);
        mock.teleportTo(
                helper.getLevel(),
                new Vec3(centre.x + 1, centre.y - mock.player().getEyeHeight(), centre.z),
                0,
                0);
        return mock;
    }

    private static PodEntity pod(GameTestHelper helper, EntityType<PodEntity> type) {
        PodEntity pod = TestEntities.create(type, helper.getLevel());
        pod.setPos(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
        return pod;
    }
}
