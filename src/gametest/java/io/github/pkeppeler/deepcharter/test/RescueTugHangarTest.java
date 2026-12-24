package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.balance;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.clearFloor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.deposit;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectDone;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectRefused;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.foundTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.madeSince;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1627, the rescue tug at the hangar (ADR 0129): it is bought at the console for its price,
 * holds no Mole place and is one per member until it docks or is lost; it docks only once it has left the bay, drops
 * what it carries and lets its wreck go in the console's reach. {@link RescueTugTest} has the tug's own rules.
 */
public class RescueTugHangarTest {
    /** Ticks a tug that has not left the bay is watched, to show it does not dock. */
    private static final int STAY_TICKS = 30;
    /** Blocks over the bay's floor the tug is lifted to: out of the bay, so the hangar marks it launched. */
    private static final int LIFT = 6;
    /** Ticks a launched tug has to fall back to the floor and dock. */
    private static final int DOCK_TICKS = 80;
    /** Ticks after the dock in which the mock has recorded its line and the tug is gone. */
    private static final int MESSAGE_TICKS = 4;

    @GameTest(maxTicks = MAX_TICKS)
    public void aMemberBuysOneTugAtATimeForItsPriceAndItHoldsNoPlace(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer buyer = member(helper, "TugBuyer");
                    BlockPos console = console(helper, buyer);
                    long price = HangarTuning.DEFAULT.tugPrice();
                    long start = balance(helper, buyer);
                    if (start >= price) {
                        expect(
                                helper,
                                TestMoney.spend(
                                                server(helper),
                                                charterOf(helper, buyer).id(),
                                                start - price + 1)
                                        .isEmpty(),
                                "emptying the account to a dollar short should work");
                    } else {
                        deposit(helper, buyer, price - 1 - start);
                    }
                    expectDone(
                            helper,
                            act(buyer.player(), console, HangarTerminal.BUY_TUG),
                            "buying a tug a dollar short, on debt");
                    List<PodEntity> made = madeSince(helper, before);
                    expect(
                            helper,
                            made.size() == 1 && made.getFirst().getType() == PodRegistry.TUG,
                            "the purchase makes one tug in the bay, made %s",
                            made);
                    PodEntity tug = made.getFirst();
                    expect(
                            helper,
                            PodComponents.registration(tug)
                                    .map(registration -> registration
                                            .owner()
                                            .equals(charterOf(helper, buyer).id()))
                                    .orElse(false),
                            "the tug is the buyer's charter's");
                    expect(
                            helper,
                            tug.fuel() == PodTuning.DEFAULT.shell().fullFuel() && !PodTug.launched(tug),
                            "a bought tug is full and has not left the bay, has %s%%",
                            tug.fuel());
                    expect(
                            helper,
                            balance(helper, buyer) == 0
                                    && charterOf(helper, buyer).debt() == 1,
                            "the tug cost $%s, the dollar the account lacked owed: %s",
                            price,
                            charterOf(helper, buyer));
                    expect(
                            helper,
                            tug.cargo().takeAll(tug, HoldReason.DUMPED).stream()
                                    .anyMatch(stack -> stack.is(PodRegistry.TOW_CABLE)),
                            "the tug comes with a tow cable aboard");
                    HangarData data = HangarData.readable(server(helper))
                            .orElseThrow(() -> failure(helper, "the hangar data is unreadable"));
                    expect(
                            helper,
                            data.slotOf(buyer.player().getUUID()).isEmpty()
                                    && data.slotHolding(tug.getUUID()).isEmpty()
                                    && !data.held(charterOf(helper, buyer).id()).contains(tug.getUUID()),
                            "a tug holds no Mole place and is no pod of the charter's count");
                    expect(
                            helper,
                            data.tugOf(buyer.player().getUUID())
                                    .map(HangarData.Tug::pod)
                                    .filter(tug.getUUID()::equals)
                                    .isPresent(),
                            "the hangar records the buyer's tug out");
                    // One tug out for each member: a second, with money for it, is refused.
                    deposit(helper, buyer, price);
                    expectRefused(
                            helper,
                            act(buyer.player(), console, HangarTerminal.BUY_TUG),
                            "a second tug while one is out");
                    expect(helper, madeSince(helper, before).size() == 1, "the refused purchase makes no tug");
                    // The buyer's free Mole is still theirs to take: the tug took no place.
                    expectDone(
                            helper,
                            act(buyer.player(), console, HangarTerminal.TAKE_MOLE),
                            "taking a Mole beside a tug");
                    // The tug goes, and the record with it: another can be bought.
                    tug.discard();
                    expect(
                            helper,
                            data.tugOf(buyer.player().getUUID()).isEmpty(),
                            "a tug that leaves the world frees its buyer's record");
                    expectDone(
                            helper,
                            act(buyer.player(), console, HangarTerminal.BUY_TUG),
                            "buying a tug once the first is gone");
                    expect(
                            helper,
                            TerminalWares.of(HangarTerminal.TYPE).stream()
                                    .anyMatch(ware -> ware.action().equals(HangarTerminal.BUY_TUG)),
                            "the console sells the tug as a ware, with its line");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /**
     * The operator's release frees a tug the hangar never saw leave: a member with a tug out and no Mole place is
     * released, not refused as holding nothing, and can buy a tug again.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void theOperatorsReleaseFreesATugTheHangarNeverSawLeave(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer pilot = member(helper, "TugStranded");
                    BlockPos console = console(helper, pilot);
                    long price = HangarTuning.DEFAULT.tugPrice();
                    deposit(helper, pilot, 2 * price);
                    expectDone(helper, act(pilot.player(), console, HangarTerminal.BUY_TUG), "buying a tug");
                    PodEntity tug = madeSince(helper, before).getFirst();
                    // Unloaded with a far chunk, as a tug stranded deep is: the record stays, so no tug can be bought.
                    tug.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    HangarData data = HangarData.readable(server)
                            .orElseThrow(() -> failure(helper, "the hangar data is unreadable"));
                    expect(
                            helper,
                            data.tugOf(pilot.player().getUUID()).isPresent()
                                    && data.slotOf(pilot.player().getUUID()).isEmpty(),
                            "an unloaded tug keeps its record, and its pilot holds no Mole place");
                    expectRefused(
                            helper,
                            act(pilot.player(), console, HangarTerminal.BUY_TUG),
                            "a second tug while the stranded one is out");
                    server.getCommands()
                            .performPrefixedCommand(
                                    server.createCommandSourceStack(), "deepcharter hangar release TugStranded");
                    // A refusal ("holds nothing") would leave the record: its absence is the release.
                    expect(
                            helper,
                            data.tugOf(pilot.player().getUUID()).isEmpty(),
                            "the operator's release frees a tug-only record rather than refusing it");
                    expectDone(
                            helper,
                            act(pilot.player(), console, HangarTerminal.BUY_TUG),
                            "buying a tug once the stranded one is released");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /** Releasing a stranded tug frees the tug alone: the member's Mole place stays, so no second free Mole (#2217). */
    @GameTest(maxTicks = MAX_TICKS)
    public void theOperatorsReleaseOfATugKeepsTheMole(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer pilot = member(helper, "TugAndMole");
                    BlockPos console = console(helper, pilot);
                    deposit(helper, pilot, HangarTuning.DEFAULT.tugPrice());
                    expectDone(helper, act(pilot.player(), console, HangarTerminal.TAKE_MOLE), "taking the free Mole");
                    expectDone(helper, act(pilot.player(), console, HangarTerminal.BUY_TUG), "buying a tug");
                    server.getCommands()
                            .performPrefixedCommand(
                                    server.createCommandSourceStack(), "deepcharter hangar release TugAndMole");
                    HangarData data = HangarData.readable(server)
                            .orElseThrow(() -> failure(helper, "the hangar data is unreadable"));
                    expect(helper, data.tugOf(pilot.player().getUUID()).isEmpty(), "the tug is freed");
                    expect(
                            helper,
                            data.slotOf(pilot.player().getUUID()).isPresent()
                                    && !data.isDue(pilot.player().getUUID()),
                            "the Mole place stays and no free Mole is due");
                    expectRefused(
                            helper,
                            act(pilot.player(), console, HangarTerminal.TAKE_MOLE),
                            "a second Mole after releasing a tug");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /** The free Mole costs nothing, so it does not sound bought (#2217). */
    @GameTest(maxTicks = MAX_TICKS)
    public void theFreeMoleDoesNotSoundBought(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer pilot = member(helper, "QuietHire");
                    BlockPos console = console(helper, pilot);
                    expectDone(helper, act(pilot.player(), console, HangarTerminal.TAKE_MOLE), "taking the free Mole");
                    helper.runAfterDelay(MESSAGE_TICKS, () -> {
                        expect(
                                helper,
                                !pilot.soundsHeard()
                                                .contains(DeepSound.UI_PURCHASE
                                                        .event()
                                                        .location())
                                        && pilot.soundsHeard()
                                                .contains(DeepSound.UI_CONFIRM
                                                        .event()
                                                        .location()),
                                "a free Mole confirms without the purchase sound, heard %s",
                                pilot.soundsHeard());
                        helper.succeed();
                    });
                }));
    }

    /** A rescue tug goes with its pilot to a new charter, loaded or not, so they can still board it (#2217). */
    @GameTest(maxTicks = MAX_TICKS)
    public void aTugFollowsItsOwnerToANewCharter(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    for (boolean away : new boolean[] {false, true}) {
                        MockPlayer pilot = member(helper, away ? "Far Tugger" : "Tugger");
                        UUID id = pilot.player().getUUID();
                        BlockPos console = console(helper, pilot);
                        deposit(helper, pilot, HangarTuning.DEFAULT.tugPrice());
                        expectDone(helper, act(pilot.player(), console, HangarTerminal.BUY_TUG), "buying a tug");
                        UUID tugId = HangarData.readable(server)
                                .flatMap(data -> data.tugOf(id))
                                .orElseThrow(() -> failure(helper, "no tug on record"))
                                .pod();
                        PodEntity tug = madeSince(helper, before).stream()
                                .filter(pod -> pod.getUUID().equals(tugId))
                                .findFirst()
                                .orElseThrow(() -> failure(helper, "the tug is not in the bay"));
                        if (away) {
                            tug.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                        }
                        expect(helper, Charters.leave(server, id).isEmpty(), "leaving");
                        expect(
                                helper,
                                Charters.found(server, id, "Tug After " + away).isEmpty(),
                                "founding another");
                        if (away) {
                            ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(tug, server.overworld());
                        }
                        Charter after = charterOf(helper, pilot);
                        expect(
                                helper,
                                PodComponents.registration(tug)
                                        .map(registration ->
                                                registration.owner().equals(after.id()))
                                        .orElse(false),
                                "the tug is the new charter's (away: %s): %s",
                                away,
                                PodComponents.registration(tug));
                        tug.discard();
                    }
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /**
     * The hangar's data of version 2, saved before the tugs were recorded, reads as no tug out, and a tug out survives
     * a save and a load of version 3.
     */
    @GameTest
    public void hangarDataBeforeTheTugsReadsAsNoTugOutAndATugOutSurvivesASave(GameTestHelper helper) {
        CompoundTag saved = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, new HangarData())
                        .getOrThrow())
                .copy();
        saved.remove("tugs");
        saved.putInt("version", 2);
        HangarData older = HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        expect(
                helper,
                older.isReadable() && older.state().tugs().isEmpty(),
                "version 2 data reads, with no tug out: %s",
                older.isReadable() ? older.state().tugs() : "unreadable");
        UUID player = UUID.randomUUID();
        UUID pod = UUID.randomUUID();
        CompoundTag withTug = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, new HangarData())
                        .getOrThrow())
                .copy();
        CompoundTag out = new CompoundTag();
        out.putIntArray("player", UUIDUtil.uuidToIntArray(player));
        out.putIntArray("pod", UUIDUtil.uuidToIntArray(pod));
        ListTag tugs = new ListTag();
        tugs.add(out);
        withTug.put("tugs", tugs);
        HangarData now = HangarData.CODEC.parse(NbtOps.INSTANCE, withTug).getOrThrow();
        HangarData reloaded = HangarData.CODEC
                .parse(
                        NbtOps.INSTANCE,
                        HangarData.CODEC.encodeStart(NbtOps.INSTANCE, now).getOrThrow())
                .getOrThrow();
        expect(
                helper,
                reloaded.tugOf(player).map(HangarData.Tug::pod).equals(Optional.of(pod)),
                "a tug out survives a save and a load, read %s",
                reloaded.state().tugs());
        helper.succeed();
    }

    /** Version 6, saved before owed move notices: its Mole and its tug are kept, and nothing is owed (#2217). */
    @GameTest
    public void hangarDataOfVersionSixKeepsItsMoleAndTug(GameTestHelper helper) {
        UUID player = UUID.randomUUID();
        UUID molePod = UUID.randomUUID();
        UUID tugPod = UUID.randomUUID();
        CompoundTag saved = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, new HangarData())
                        .getOrThrow())
                .copy();
        saved.putInt("version", 6);
        CompoundTag mole = new CompoundTag();
        mole.putIntArray("player", UUIDUtil.uuidToIntArray(player));
        mole.putIntArray("pod", UUIDUtil.uuidToIntArray(molePod));
        mole.putBoolean("wrecked", false);
        ListTag moles = new ListTag();
        moles.add(mole);
        saved.put("moles", moles);
        CompoundTag tug = new CompoundTag();
        tug.putIntArray("player", UUIDUtil.uuidToIntArray(player));
        tug.putIntArray("pod", UUIDUtil.uuidToIntArray(tugPod));
        ListTag tugs = new ListTag();
        tugs.add(tug);
        saved.put("tugs", tugs);
        HangarData older = HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        expect(
                helper,
                older.isReadable()
                        && older.slotOf(player).map(HangarData.Slot::pod).equals(Optional.of(molePod))
                        && older.tugOf(player).map(HangarData.Tug::pod).equals(Optional.of(tugPod))
                        && older.state().owedMoveNotices().isEmpty(),
                "version 6 keeps the Mole and the tug and owes nothing");
        helper.succeed();
    }

    /**
     * Wherever a tug docks, a wreck on its cable is in the console's reach, so the console can restore what a tug
     * brings home. A retune of the bay, the console's place or the cable that breaks this fails here.
     */
    @GameTest
    public void aDockedTugAlwaysLeavesItsWreckInTheConsolesReach(GameTestHelper helper) {
        expect(
                helper,
                Hangar.farthestDockedWreck() <= HangarTuning.DEFAULT.wreckRadius(),
                "a docked tug's wreck can be %s blocks from the console, which restores within %s",
                Hangar.farthestDockedWreck(),
                HangarTuning.DEFAULT.wreckRadius());
        helper.succeed();
    }

    /**
     * A tug in the bay stays while it has not left. Lifted out of the bay, the hangar marks it launched; back on the
     * floor it docks: the pilot steps out and is told, the fuel slot's coal comes back in the bay, the wreck comes off
     * the cable, and the tug is gone.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + STAY_TICKS + DOCK_TICKS + 40)
    public void aTugThatLeavesTheBayAndComesBackDocksAndIsUsedUp(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        BlockPos anchor = Colony.anchor(server(helper), ColonyAnchor.HANGAR)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        PodEntity[] pods = {null, null};
        MockPlayer[] pilot = {null};
        Vec3[] slot = {Vec3.ZERO};
        int[] age = {0};
        int[] dockedAt = {-1};
        Runnable end = () -> {
            if (pilot[0] != null) {
                pilot[0].leave();
            }
            for (PodEntity pod : pods) {
                if (pod != null) {
                    pod.discard();
                }
            }
            level.getEntitiesOfClass(ItemEntity.class, new AABB(BlockPos.containing(slot[0])).inflate(3))
                    .forEach(ItemEntity::discard);
        };
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> {
            slot[0] = Hangar.freeSlot(level, anchor, Chassis.TUG)
                    .orElseThrow(() -> failure(helper, "the bay has no free place for a tug"));
            pods[0] = TestEntities.create(PodRegistry.TUG, level);
            pods[0].setPos(slot[0]);
            level.addFreshEntity(pods[0]);
            pods[1] = TestEntities.create(PodRegistry.POD, level);
            pods[1].setPos(slot[0].add(0, 3, 0));
            level.addFreshEntity(pods[1]);
            pods[1].damageHull(pods[1].maxHull());
            PodTowing.attach(pods[0], pods[1]);
            PodFuelSlot.container(pods[0]).setItem(0, new ItemStack(Items.COAL, 3));
            pilot[0] = MockPlayers.join(server(helper), "tug-docker", level, slot[0]);
            expect(helper, pilot[0].player().startRiding(pods[0], true, false), "the pilot boards the tug");
        });
        TestTicks.each(helper, () -> {
            PodEntity tug = pods[0];
            if (tug == null) {
                return;
            }
            try {
                age[0]++;
                if (age[0] < STAY_TICKS) {
                    expect(helper, !tug.isRemoved() && !PodTug.launched(tug), "a tug that never left the bay stays");
                    return;
                }
                if (age[0] == STAY_TICKS) {
                    // Up out of the bay, as if it had flown off: the hangar marks it launched as it ticks there.
                    tug.setPos(slot[0].add(0, LIFT, 0));
                    return;
                }
                if (dockedAt[0] < 0) {
                    if (tug.isRemoved()) {
                        dockedAt[0] = age[0];
                    } else {
                        expect(
                                helper,
                                age[0] < STAY_TICKS + DOCK_TICKS,
                                "a launched tug back on the bay's floor should dock, it is at %s, launched %s",
                                tug.position(),
                                PodTug.launched(tug));
                    }
                    return;
                }
                if (age[0] < dockedAt[0] + MESSAGE_TICKS) {
                    return;
                }
                PodEntity wreck = pods[1];
                expect(helper, !PodTowing.isTowed(wreck), "the wreck comes off the cable when the tug docks");
                expect(helper, !wreck.isRemoved(), "the wreck stays in the bay to be restored or scrapped");
                expect(helper, pilot[0].player().getVehicle() == null, "the pilot steps out of a docked tug");
                expect(
                        helper,
                        pilot[0].actionBarMessages().stream()
                                .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                                        && contents.getKey().equals("deepcharter.hangar.tug_docked")),
                        "the pilot is told the tug docked with its wreck, was told %s",
                        pilot[0].actionBarMessages());
                // The coal drops where the tug stood, and the pilot stepping out there picks it straight up.
                int onFloor = level
                        .getEntitiesOfClass(ItemEntity.class, new AABB(BlockPos.containing(slot[0])).inflate(3))
                        .stream()
                        .filter(item -> item.getItem().is(Items.COAL))
                        .mapToInt(item -> item.getItem().getCount())
                        .sum();
                int carried = pilot[0].player().getInventory().countItem(Items.COAL);
                expect(
                        helper,
                        onFloor + carried == 3,
                        "the fuel slot's 3 coal come back in the bay, %s on the floor and %s with the pilot",
                        onFloor,
                        carried);
                end.run();
                helper.succeed();
            } catch (RuntimeException failed) {
                end.run();
                throw failed;
            }
        });
    }
}
