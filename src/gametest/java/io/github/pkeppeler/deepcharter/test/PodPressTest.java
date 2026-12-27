package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodPress;
import io.github.pkeppeler.deepcharter.pod.PodPressTuning;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Server GameTests for the brick press (#2508): a crewmate at rest in a pod presses the button of the pod's screen, by
 * the menu's own {@code clickMenuButton}, which the button's packet runs. A batch turns spoil into slag brick at the
 * processor's price and nothing else starts one; whatever ends it early leaves the rest as spoil.
 */
public class PodPressTest {
    private static final AtomicInteger PLAYERS = new AtomicInteger();
    private static final int BATCH = PodPressTuning.DEFAULT.batch();
    private static final int EACH = PodPressTuning.DEFAULT.ticksPerBrick();
    private static final int PRICE = PodLiningTuning.DEFAULT.spoilPerBrick();
    private static final int FULL_HOPPER = PodLiningTuning.DEFAULT.spoilCapacity();
    private static final int RACK = PodLining.rackSize(0);
    private static final int SLAB_WIDTH = 6;
    /** Ticks for the pod to stand on the floor before the button is pressed. */
    private static final int SETTLE = 10;

    private record Rig(PodEntity pod, List<MockPlayer> crew) {
        MockPlayer pilot() {
            return crew.getFirst();
        }

        int spoil() {
            return PodLining.of(pod).spoil();
        }

        int racked() {
            return PodLining.of(pod).bricks();
        }
    }

    /** A pod of a charter at rest on a stone floor, with a hopper of {@code spoil}, a press and its crew aboard. */
    private static Rig rig(GameTestHelper helper, EntityType<PodEntity> type, int crew, int spoil, int racked) {
        for (int x = 0; x < SLAB_WIDTH; x++) {
            for (int z = 0; z < SLAB_WIDTH; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
        List<MockPlayer> aboard = new ArrayList<>();
        for (int i = 0; i < crew; i++) {
            MockPlayer mock = MockPlayers.join(helper, "Press" + PLAYERS.incrementAndGet());
            TestCleanups.onFinish(helper, mock::leave);
            mock.player().setGameMode(GameType.SURVIVAL);
            aboard.add(mock);
        }
        ServerPlayer founder = aboard.getFirst().player();
        CharterId charter = TestCharters.found(helper, helper.getLevel().getServer(), founder);
        for (MockPlayer mate : aboard.subList(1, crew)) {
            TestCharters.join(helper, helper.getLevel().getServer(), charter, founder, mate.player());
        }
        PodEntity pod = helper.spawn(type, 3, 2, 3);
        TestCleanups.onFinish(helper, pod::discard);
        PodComponents.register(pod, charter);
        pod.setFuel(100f);
        ScannerPods.fit(helper.getLevel().getServer(), founder, pod, ComponentTrack.SPOIL_HOPPER, 1);
        ScannerPods.fit(helper.getLevel().getServer(), founder, pod, ComponentTrack.BRICK_PRESS, 1);
        PodLining.modify(pod, state -> LiningStocks.state(spoil, racked, 0, false, false));
        for (MockPlayer mock : aboard) {
            mock.teleportTo(helper.getLevel(), pod.position(), 0f, 0f);
            expect(helper, mock.player().startRiding(pod, true, false), "a crewmate could not board");
        }
        return new Rig(pod, aboard);
    }

    private static PodMenu screen(GameTestHelper helper, Rig rig, MockPlayer who) {
        Optional<Component> refused = PodMenu.open(who.player(), rig.pod());
        expect(helper, refused.isEmpty(), "the crew should open the pod's screen: %s", refused);
        return (PodMenu) who.player().containerMenu;
    }

    /** Presses the button and closes the screen; the refusal it showed, if any. */
    private static Optional<Component> press(GameTestHelper helper, Rig rig, MockPlayer who) {
        PodMenu menu = screen(helper, rig, who);
        menu.clickMenuButton(who.player(), PodMenu.PRESS_BRICK);
        Optional<Component> refusal = menu.refusal();
        who.player().closeContainer();
        return refusal;
    }

    private static int packed(MockPlayer mock) {
        return mock.player().getInventory().countItem(SlagBrick.item());
    }

    /** Torches in every slot of the pack. */
    private static void fillPack(MockPlayer mock) {
        for (int slot = 0;
                slot < mock.player().getInventory().getNonEquipmentItems().size();
                slot++) {
            mock.player().getInventory().setItem(slot, new ItemStack(Items.TORCH, 64));
        }
    }

    /** At the processor's price, a brick every 8 ticks, each heard, and nothing more once the batch is done. */
    @GameTest(maxTicks = 300)
    public void onePressMakesOneBatchAtTheProcessorsPriceAndNothingStartsAnother(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.POD, 1, FULL_HOPPER, 0);
        List<Integer> at = new ArrayList<>();
        int[] seen = {0};
        TestTicks.each(helper, () -> {
            if (rig.racked() > seen[0]) {
                seen[0] = rig.racked();
                at.add(rig.pod().tickCount);
            }
        });
        helper.startSequence()
                .thenIdle(SETTLE + 3 * EACH)
                .thenExecute(() -> {
                    expect(
                            helper,
                            rig.racked() == 0 && !PodPress.of(rig.pod()).working(),
                            "a pod at rest with spoil and a press pressed %s bricks that nobody asked for",
                            rig.racked());
                    Optional<Component> refusal = press(helper, rig, rig.pilot());
                    expect(helper, refusal.isEmpty(), "the press refused: %s", refusal);
                })
                .thenIdle(BATCH * EACH + 5 * EACH)
                .thenExecute(() -> {
                    expect(
                            helper,
                            rig.racked() == BATCH && rig.spoil() == FULL_HOPPER - BATCH * PRICE,
                            "one press makes %s bricks for %s spoil: %s bricks, %s spoil left",
                            BATCH,
                            BATCH * PRICE,
                            rig.racked(),
                            rig.spoil());
                    List<Integer> gaps = new ArrayList<>();
                    for (int i = 1; i < at.size(); i++) {
                        gaps.add(at.get(i) - at.get(i - 1));
                    }
                    expect(
                            helper,
                            at.size() == BATCH && gaps.stream().allMatch(gap -> gap == EACH),
                            "a brick every %s ticks, gaps %s",
                            EACH,
                            gaps);
                    long heard = rig.pilot().soundsHeardAtPlaces().stream()
                            .filter(sound -> sound.id()
                                            .equals(DeepSound.POD_BRICK_PRESS
                                                    .event()
                                                    .location())
                                    && sound.at().closerThan(rig.pod().position(), 2))
                            .count();
                    expect(helper, heard == BATCH, "the press is heard for each brick, %s times", heard);
                    said(helper, rig.pilot(), Component.translatable("deepcharter.pod.press.done", BATCH, rig.spoil()));
                    expect(
                            helper,
                            rig.pilot().actionBarMessages().stream()
                                    .noneMatch(line ->
                                            line.getString().equals(progress(1).getString())),
                            "the pilot's readout counts the batch, so the action bar does not");
                })
                .thenSucceed();
    }

    private static Component progress(int made) {
        return Component.translatable("deepcharter.pod.press.progress", made, BATCH);
    }

    private static void said(GameTestHelper helper, MockPlayer mock, Component... lines) {
        List<String> said =
                mock.actionBarMessages().stream().map(Component::getString).toList();
        for (Component line : lines) {
            expect(helper, said.contains(line.getString()), "'%s' was not said, but %s", line.getString(), said);
        }
    }

    /**
     * Presses, runs {@code cut} once two bricks are out, and checks that the batch ends there: spoil and bricks add up,
     * no brick comes after, and the crewmate is told why.
     */
    private static void cutShort(GameTestHelper helper, Rig rig, Consumer<Rig> cut, PodPress.Halt why) {
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    Optional<Component> refusal = press(helper, rig, rig.pilot());
                    expect(helper, refusal.isEmpty(), "the press refused: %s", refusal);
                })
                .thenWaitUntil(() -> expect(helper, rig.racked() == 2, "%s bricks of 2", rig.racked()))
                .thenExecute(() -> cut.accept(rig))
                .thenIdle(4 * EACH)
                .thenExecute(() -> {
                    // The lining's own bricks come out of the rack.
                    int made = rig.racked() + PodLining.of(rig.pod()).used();
                    expect(
                            helper,
                            made == 2 && rig.spoil() == FULL_HOPPER - 2 * PRICE,
                            "the rest should stay spoil: %s bricks, %s spoil",
                            made,
                            rig.spoil());
                    expect(helper, !PodPress.of(rig.pod()).working(), "the batch still runs");
                    said(
                            helper,
                            rig.pilot(),
                            Component.translatable("deepcharter.pod.press.halted", 2, BATCH, why.line()));
                    rig.pilot().releaseInput();
                })
                .thenIdle(4 * EACH)
                .thenExecute(() -> expect(
                        helper,
                        rig.spoil() == FULL_HOPPER - 2 * PRICE,
                        "at rest again the pod went on by itself: %s spoil",
                        rig.spoil()))
                .thenSucceed();
    }

    @GameTest(maxTicks = 300)
    public void drivingOffEndsTheBatch(GameTestHelper helper) {
        cutShort(
                helper,
                rig(helper, PodRegistry.POD, 1, FULL_HOPPER, 0),
                rig -> rig.pilot().setInput(Inputs.FORWARD),
                PodPress.Halt.MOVING);
    }

    /** The drill takes a slab's time before the pod sinks into it: the held key ends the batch at once. */
    @GameTest(maxTicks = 300)
    public void drillingEndsTheBatch(GameTestHelper helper) {
        cutShort(
                helper,
                rig(helper, PodRegistry.POD, 1, FULL_HOPPER, 0),
                rig -> rig.pilot().setInput(Inputs.SPRINT),
                PodPress.Halt.MOVING);
    }

    /** Nobody drives here: something shoves the pod sideways along the floor. */
    @GameTest(maxTicks = 300)
    public void aPodThatIsMovedEndsTheBatch(GameTestHelper helper) {
        cutShort(
                helper,
                rig(helper, PodRegistry.POD, 1, FULL_HOPPER, 0),
                rig -> rig.pod().setPos(rig.pod().position().add(0.5, 0, 0)),
                PodPress.Halt.MOVING);
    }

    @GameTest(maxTicks = 300)
    public void leavingTheSeatEndsTheBatch(GameTestHelper helper) {
        cutShort(
                helper,
                rig(helper, PodRegistry.POD, 1, FULL_HOPPER, 0),
                rig -> rig.pilot().player().stopRiding(),
                PodPress.Halt.NOT_ABOARD);
    }

    @GameTest(maxTicks = 300)
    public void anEmptyTankEndsTheBatch(GameTestHelper helper) {
        cutShort(
                helper,
                rig(helper, PodRegistry.POD, 1, FULL_HOPPER, 0),
                rig -> rig.pod().setFuel(0f),
                PodPress.Halt.NO_POWER);
    }

    @GameTest(maxTicks = 300)
    public void aWreckEndsTheBatch(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.POD, 1, FULL_HOPPER, 0);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> press(helper, rig, rig.pilot()))
                .thenWaitUntil(() -> expect(helper, rig.racked() == 2, "%s bricks of 2", rig.racked()))
                .thenExecute(() -> rig.pod().damageHull(1000f))
                .thenIdle(4 * EACH)
                .thenExecute(() -> expect(
                        helper,
                        rig.racked() == 2
                                && rig.spoil() == FULL_HOPPER - 2 * PRICE
                                && !PodPress.of(rig.pod()).working(),
                        "a wreck keeps 2 bricks and the rest as spoil: %s and %s",
                        rig.racked(),
                        rig.spoil()))
                .thenSucceed();
    }

    /** The ring round the pod is open, so the lining key starts one: the arm and the press never both work. */
    @GameTest(maxTicks = 300)
    public void liningEndsTheBatchAndNoneStartsWhileItWorks(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.POD, 1, FULL_HOPPER, 0);
        cutShort(
                helper,
                rig,
                cut -> {
                    PodLining.toggle(cut.pilot().player());
                    expect(helper, PodLining.working(cut.pod()), "the pod should be lining");
                    expect(
                            helper,
                            press(helper, cut, cut.pilot()).isEmpty(),
                            "a press during the batch says nothing: it runs until its next look");
                },
                PodPress.Halt.LINING);
    }

    /** The rack first, then the pack of whoever works the press, then a stop that says why. */
    @GameTest(maxTicks = 400)
    public void aFullRackSendsBricksToThePackOfWhoeverPressesAndAFullPackEndsIt(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.PROSPECTOR, 2, FULL_HOPPER, RACK - 3);
        MockPlayer rider = rig.crew().get(1);
        fillPack(rider);
        rider.player().getInventory().setItem(4, new ItemStack(SlagBrick.item(), 64 - 2));
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    Optional<Component> refusal = press(helper, rig, rider);
                    expect(helper, refusal.isEmpty(), "a rider works the press too, refused: %s", refusal);
                })
                .thenIdle((BATCH + 2) * EACH)
                .thenExecute(() -> {
                    expect(
                            helper,
                            rig.racked() == RACK && packed(rider) == 64 && packed(rig.pilot()) == 0,
                            "3 to the rack and 2 to the rider's pack: rack %s, rider %s, pilot %s",
                            rig.racked(),
                            packed(rider),
                            packed(rig.pilot()));
                    expect(
                            helper,
                            rig.spoil() == FULL_HOPPER - 5 * PRICE,
                            "5 bricks took %s spoil",
                            FULL_HOPPER - rig.spoil());
                    said(
                            helper,
                            rider,
                            Component.translatable("deepcharter.pod.press.progress", 4, 5),
                            Component.translatable("deepcharter.pod.press.done_full", 5, 2));
                    expect(
                            helper,
                            press(helper, rig, rider).equals(Optional.of(PodPress.Halt.NO_ROOM.line())),
                            "a press with no place for a brick says so");
                    expect(
                            helper,
                            press(helper, rig, rig.pilot()).isEmpty(),
                            "the pilot has room in the pack, so the press works for them");
                })
                .thenIdle((BATCH + 2) * EACH)
                .thenExecute(() -> {
                    expect(
                            helper,
                            packed(rig.pilot()) == BATCH && packed(rider) == 64,
                            "the pilot's batch goes to the pilot: %s, rider %s",
                            packed(rig.pilot()),
                            packed(rider));
                    said(
                            helper,
                            rig.pilot(),
                            Component.translatable("deepcharter.pod.press.done_pack", BATCH, BATCH, rig.spoil()));
                })
                .thenSucceed();
    }

    /** A renamed brick stacks with no other, so it is no room: a batch counted on it took spoil for nothing. */
    @GameTest(maxTicks = 200)
    public void aRenamedBrickInAFullPackIsNoRoom(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.POD, 1, FULL_HOPPER, RACK - 3);
        fillPack(rig.pilot());
        ItemStack renamed = new ItemStack(SlagBrick.item());
        renamed.set(DataComponents.CUSTOM_NAME, Component.literal("Keepsake"));
        rig.pilot().player().getInventory().setItem(4, renamed);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(
                        () -> expect(helper, press(helper, rig, rig.pilot()).isEmpty(), "the rack has room"))
                .thenIdle((BATCH + 2) * EACH)
                .thenExecute(() -> {
                    expect(
                            helper,
                            rig.racked() == RACK && packed(rig.pilot()) == 1 && rig.spoil() == FULL_HOPPER - 3 * PRICE,
                            "3 bricks for the spoil of 3: rack %s, pack %s, spoil %s",
                            rig.racked(),
                            packed(rig.pilot()),
                            rig.spoil());
                    said(
                            helper,
                            rig.pilot(),
                            Component.translatable("deepcharter.pod.press.halted", 3, 3, PodPress.Halt.NO_ROOM.line()));
                    expectHalt(helper, rig, PodPress.Halt.NO_ROOM);
                })
                .thenSucceed();
    }

    /** With no other room, a stack of plain brick in the off hand is filled up. */
    @GameTest(maxTicks = 200)
    public void theOffHandsStackTakesWhatFitsOnIt(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.POD, 1, FULL_HOPPER, RACK);
        fillPack(rig.pilot());
        rig.pilot().player().getInventory().setItem(Inventory.SLOT_OFFHAND, new ItemStack(SlagBrick.item(), 64 - 4));
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(
                        () -> expect(helper, press(helper, rig, rig.pilot()).isEmpty(), "the off hand has room"))
                .thenIdle((BATCH + 2) * EACH)
                .thenExecute(() -> {
                    expect(
                            helper,
                            packed(rig.pilot()) == 64 && rig.spoil() == FULL_HOPPER - 4 * PRICE,
                            "4 bricks to the off hand: %s there, %s spoil",
                            packed(rig.pilot()),
                            rig.spoil());
                    said(helper, rig.pilot(), Component.translatable("deepcharter.pod.press.done_full", 4, 4));
                })
                .thenSucceed();
    }

    /** The dead keep their seat for a while, with an emptied pack that respawning throws away. */
    @GameTest(maxTicks = 300)
    public void deathInTheSeatEndsTheBatch(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.POD, 1, FULL_HOPPER, RACK);
        ServerPlayer pilot = rig.pilot().player();
        int after = FULL_HOPPER - 2 * PRICE;
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(
                        () -> expect(helper, press(helper, rig, rig.pilot()).isEmpty(), "the pack has room"))
                .thenWaitUntil(() -> expect(helper, rig.spoil() == after, "%s spoil of %s", rig.spoil(), after))
                .thenExecute(() -> {
                    pilot.kill(helper.getLevel());
                    expect(helper, pilot.getVehicle() == rig.pod(), "the dead pilot should still be seated");
                })
                .thenIdle(3 * EACH)
                .thenExecute(() -> expect(
                        helper,
                        rig.spoil() == after && !PodPress.of(rig.pod()).working(),
                        "the press went on for a dead pilot: %s spoil, not %s",
                        rig.spoil(),
                        after))
                .thenSucceed();
    }

    /** A rider who leaves the charter while seated may not use its stores any more. */
    @GameTest(maxTicks = 300)
    public void leavingTheCharterEndsTheBatch(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.PROSPECTOR, 2, FULL_HOPPER, 0);
        MockPlayer rider = rig.crew().get(1);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> expect(helper, press(helper, rig, rider).isEmpty(), "a rider works the press"))
                .thenWaitUntil(() -> expect(helper, rig.racked() == 2, "%s bricks of 2", rig.racked()))
                .thenExecute(() -> {
                    Optional<CharterRefusal> refused = Charters.leave(
                            helper.getLevel().getServer(), rider.player().getUUID());
                    expect(helper, refused.isEmpty(), "the rider should leave the charter: %s", refused);
                    expect(helper, rider.player().getVehicle() == rig.pod(), "the rider should still be seated");
                })
                .thenIdle(4 * EACH)
                .thenExecute(() -> {
                    expect(
                            helper,
                            rig.racked() == 2 && rig.spoil() == FULL_HOPPER - 2 * PRICE,
                            "the rest should stay spoil: %s bricks, %s spoil",
                            rig.racked(),
                            rig.spoil());
                    said(
                            helper,
                            rider,
                            Component.translatable(
                                    "deepcharter.pod.press.halted", 2, BATCH, PodPress.Halt.NOT_YOURS.line()));
                })
                .thenSucceed();
    }

    /** A pod that slid on its last tick, and a towed one however still it lies, are refused at the button. */
    @GameTest(maxTicks = 200)
    public void aSlidingPodAndATowedOneAreRefusedAtTheButton(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.POD, 1, FULL_HOPPER, 0);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    rig.pod().setPos(rig.pod().position().add(0.3, 0, 0));
                    expectHalt(helper, rig, PodPress.Halt.MOVING);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    PodEntity tower = helper.spawn(PodRegistry.POD, 0, 2, 0);
                    TestCleanups.onFinish(helper, tower::discard);
                    PodTowing.attach(tower, rig.pod());
                    expect(helper, PodTowing.isTowed(rig.pod()), "the pod should be on the cable");
                    expectHalt(helper, rig, PodPress.Halt.MOVING);
                    PodTowing.detach(rig.pod());
                    expect(helper, press(helper, rig, rig.pilot()).isEmpty(), "off the cable at rest it presses");
                })
                .thenSucceed();
    }

    /**
     * Lava beside a pod whose rack is empty: the lining key's line names the press and the pod screen's key, and doing
     * what it says covers the lava. With no spoil to press it sends the pilot to town as before.
     */
    @GameTest(maxTicks = 400)
    public void theLineAtLavaPointsAtThePressAndItsFixCoversTheLava(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.POD, 1, FULL_HOPPER, 0);
        // Lava in the ring under the pod's feet, shut in by rock: it stays put, as in a wall about to be opened.
        BlockPos lava = new BlockPos(4, 1, 2);
        for (Direction side : Direction.values()) {
            helper.setBlock(lava.relative(side), Blocks.STONE);
        }
        helper.setBlock(lava, Blocks.LAVA);
        String fix = Component.translatable("deepcharter.pod.lining.out_press", Component.keybind("key.inventory"))
                .getString();
        ServerPlayer pilot = rig.pilot().player();
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    PodLining.modify(rig.pod(), state -> LiningStocks.withSpoil(state, 0));
                    PodLining.toggle(pilot);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    expect(
                            helper,
                            rig.pilot().actionBarMessages().stream()
                                    .noneMatch(line -> line.getString().equals(fix)),
                            "with no spoil the press is no fix");
                    PodLining.modify(rig.pod(), state -> LiningStocks.withSpoil(state, FULL_HOPPER));
                    PodLining.toggle(pilot);
                    expect(helper, !PodLining.working(rig.pod()), "there is no brick to line with");
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    said(
                            helper,
                            rig.pilot(),
                            Component.translatable(
                                    "deepcharter.pod.lining.out_press", Component.keybind("key.inventory")));
                    expect(helper, press(helper, rig, rig.pilot()).isEmpty(), "the press works beside the lava");
                })
                .thenIdle((BATCH + 1) * EACH)
                .thenExecute(() -> {
                    PodLining.toggle(pilot);
                    expect(helper, PodLining.working(rig.pod()), "with bricks aboard the pilot lines");
                })
                .thenWaitUntil(() -> expect(
                        helper,
                        helper.getBlockState(lava).is(SlagBrick.BLOCK),
                        "the lava is %s",
                        helper.getBlockState(lava)))
                .thenSucceed();
    }

    /** On a tow cable, and for a pilot who left the pod's charter, the press refuses: the line sends neither to it. */
    @GameTest(maxTicks = 200)
    public void theLineAtLavaNamesNoPressThatWouldRefuse(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.PROSPECTOR, 2, FULL_HOPPER, 0);
        ServerPlayer pilot = rig.pilot().player();
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    PodEntity tower = helper.spawn(PodRegistry.POD, 0, 2, 0);
                    TestCleanups.onFinish(helper, tower::discard);
                    PodTowing.attach(tower, rig.pod());
                    PodLining.toggle(pilot);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    expectSentToTown(helper, rig, 1);
                    PodTowing.detach(rig.pod());
                    Optional<CharterRefusal> refused =
                            Charters.leave(helper.getLevel().getServer(), pilot.getUUID());
                    expect(helper, refused.isEmpty(), "the pilot should leave the charter: %s", refused);
                    expect(helper, rig.pod().getControllingPassenger() == pilot, "the pilot should still be seated");
                    PodLining.toggle(pilot);
                })
                .thenIdle(3)
                .thenExecute(() -> expectSentToTown(helper, rig, 2))
                .thenSucceed();
    }

    /** The lining key has said {@code lines} lines, each of them about town: with the Brickworks awake or not. */
    private static void expectSentToTown(GameTestHelper helper, Rig rig, int lines) {
        List<String> town = Stream.of("deepcharter.pod.lining.out", "deepcharter.pod.lining.out_shut")
                .map(key -> Component.translatable(key).getString())
                .toList();
        List<String> said = rig.pilot().actionBarMessages().stream()
                .map(Component::getString)
                .toList();
        expect(
                helper,
                said.size() == lines && town.containsAll(said),
                "the lining key said %s, not %s lines about town",
                said,
                lines);
    }

    /** A hopper with less than a batch in it gives what it has, and an odd block stays. */
    @GameTest(maxTicks = 200)
    public void aShortHopperMakesAShortBatch(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.POD, 1, 3 * PRICE + 1, 0);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    press(helper, rig, rig.pilot());
                    expect(
                            helper,
                            PodPress.of(rig.pod()).batch() == 3,
                            "a batch of %s",
                            PodPress.of(rig.pod()).batch());
                })
                .thenIdle(5 * EACH)
                .thenExecute(() -> {
                    expect(
                            helper,
                            rig.racked() == 3 && rig.spoil() == 1,
                            "3 bricks and 1 spoil: %s and %s",
                            rig.racked(),
                            rig.spoil());
                    said(helper, rig.pilot(), Component.translatable("deepcharter.pod.press.done", 3, 1));
                    expect(
                            helper,
                            press(helper, rig, rig.pilot()).equals(Optional.of(PodPress.Halt.NO_SPOIL.line())),
                            "one spoil makes no brick, and the screen says so");
                })
                .thenSucceed();
    }

    /** Each thing that is missing is named at the button, and nothing is pressed. */
    @GameTest(maxTicks = 200)
    public void theButtonSaysWhatIsMissing(GameTestHelper helper) {
        Rig bare = rig(helper, PodRegistry.POD, 1, FULL_HOPPER, 0);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    ServerPlayer pilot = bare.pilot().player();
                    PodEntity pod = bare.pod();
                    pilot.stopRiding();
                    expectHalt(helper, bare, PodPress.Halt.NOT_ABOARD);
                    pilot.startRiding(pod, true, false);
                    pod.setFuel(0f);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    expectHalt(helper, bare, PodPress.Halt.NO_POWER);
                    PodEntity plain = helper.spawn(PodRegistry.POD, 3, 2, 3);
                    TestCleanups.onFinish(helper, plain::discard);
                    bare.pod().discard();
                    ServerPlayer pilot = bare.pilot().player();
                    PodComponents.register(
                            plain,
                            PodComponents.registration(bare.pod()).orElseThrow().owner());
                    pilot.startRiding(plain, true, false);
                    Rig without = new Rig(plain, bare.crew());
                    expectHalt(helper, without, PodPress.Halt.NO_PRESS);
                    ScannerPods.fit(helper.getLevel().getServer(), pilot, plain, ComponentTrack.BRICK_PRESS, 1);
                    expectHalt(helper, without, PodPress.Halt.NO_HOPPER);
                })
                .thenSucceed();
    }

    private static void expectHalt(GameTestHelper helper, Rig rig, PodPress.Halt halt) {
        Optional<Component> said = press(helper, rig, rig.pilot());
        expect(
                helper,
                said.equals(Optional.of(halt.line())) && !PodPress.of(rig.pod()).working(),
                "%s should be said, was %s",
                halt,
                said);
    }

    @GameTest
    public void anUnreadableHopperPressesNothingAndIsLeftAsItIs(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.POD, 1, FULL_HOPPER, 0);
        helper.runAfterDelay(SETTLE, () -> {
            UnreadableChecks.makeUnreadable(rig.pod(), PodLining.STATE);
            UnreadableChecks.assertNoThrow(
                    helper,
                    "brick press",
                    Map.of("the button", () -> expectHalt(helper, rig, PodPress.Halt.UNREADABLE)));
            helper.succeed();
        });
    }
}
