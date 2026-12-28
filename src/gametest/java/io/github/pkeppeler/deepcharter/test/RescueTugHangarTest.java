package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.balance;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.clearFloor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.deposit;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.foundTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.madeSince;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.recordedTug;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectRefused;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.TowCablesProbe;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.test.support.CueLines;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.SharedEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1627, the rescue tug at the hangar (ADR 0129): it is bought at the console for its price,
 * holds no Mole place and has no cap (#2271), with places kept free of it for Moles; it docks only once it has left
 * the bay, drops what it carries and lets its wreck go in the console's reach. {@link RescueTugTest} has the tug's
 * own rules.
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
    /** Blocks east of the hangar anchor the warned tug hangs. */
    private static final int WARN_BLOCKS = 30;

    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = MAX_TICKS)
    public void aMemberBuysTugsWithNoCapForItsPriceAndItHoldsNoPlace(GameTestHelper helper) {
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
                    expect(helper, made.size() == 1, "the purchase makes one tug in the bay, made %s", made);
                    PodEntity tug = made.getFirst();
                    expect(helper, tug.getType() == PodRegistry.TUG, "the purchase makes a tug, made %s", made);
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
                    HangarData data = records(helper);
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
                    // No cap (#2271): a second tug is sold while the first is out, and both are on record.
                    deposit(helper, buyer, price);
                    expectDone(
                            helper,
                            act(buyer.player(), console, HangarTerminal.BUY_TUG),
                            "a second tug while one is out");
                    expect(helper, madeSince(helper, before).size() == 2, "the second purchase makes a second tug");
                    expect(
                            helper,
                            data.tugsOf(buyer.player().getUUID()).size() == 2,
                            "the hangar records both tugs, records %s",
                            data.tugsOf(buyer.player().getUUID()));
                    // The buyer's free Mole is still theirs to take: the tug took no place.
                    expectDone(
                            helper,
                            act(buyer.player(), console, HangarTerminal.TAKE_MOLE),
                            "taking a Mole beside a tug");
                    // A tug that goes takes its own record with it, and no other.
                    tug.discard();
                    expect(
                            helper,
                            data.tugsOf(buyer.player().getUUID()).size() == 1
                                    && data.tugsOf(buyer.player().getUUID()).stream()
                                            .noneMatch(record -> record.pod().equals(tug.getUUID())),
                            "a tug that leaves the world frees only its own record: %s",
                            data.tugsOf(buyer.player().getUUID()));
                    expect(
                            helper,
                            TerminalWares.of(HangarTerminal.TYPE).stream()
                                    .anyMatch(ware -> ware.action().equals(HangarTerminal.BUY_TUG)),
                            "the console sells the tug as a ware, with its line");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /** The operator's release frees a Mole place and leaves the tugs: no record of a tug blocks anything (#2271). */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = MAX_TICKS)
    public void theOperatorsReleaseFreesTheMoleAndKeepsTheTugs(GameTestHelper helper) {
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
                    HangarData data = records(helper);
                    expect(
                            helper,
                            data.slotOf(pilot.player().getUUID()).isEmpty()
                                    && data.isDue(pilot.player().getUUID()),
                            "the release frees the Mole place");
                    expect(helper, data.tugsOf(pilot.player().getUUID()).size() == 1, "the tug stays the pilot's");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /**
     * A tug driven onto a place kept for Moles never keeps a due Mole out (#2271): it is moved to a free tug place, and
     * with none it is taken back for its price. A tug with someone in it is left alone.
     */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = MAX_TICKS)
    public void tugsDrivenOntoTheMolePlacesNeverKeepADueMoleOut(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    issueTheDerelict(helper);
                    MinecraftServer server = server(helper);
                    ServerLevel level = server.overworld();
                    BlockPos anchor = hangarAnchor(helper);
                    for (boolean packed : new boolean[] {false, true}) {
                        MockPlayer owner = member(helper, packed ? "Packed Bay" : "Driven Bay");
                        BlockPos console = console(helper, owner);
                        deposit(helper, owner, 100 * HangarTuning.DEFAULT.tugPrice());
                        // One bought, then every place a Mole could stand in is taken by a tug that drove there, the
                        // bought one on the nearest.
                        expectDone(helper, act(owner.player(), console, HangarTerminal.BUY_TUG), "a tug");
                        PodEntity bought = recordedTug(helper, owner);
                        bought.setPos(bought.position().add(0, 30, 0));
                        bought.setPos(Hangar.freeSlot(level, anchor, Chassis.MOLE)
                                .orElseThrow(() -> failure(helper, "no Mole place")));
                        List<PodEntity> tugs = new ArrayList<>(List.of(bought));
                        tugs.addAll(fill(level, anchor, Chassis.MOLE, PodRegistry.TUG));
                        tugs.forEach(PodTug::markLaunched);
                        // With the bay packed, every tug place is taken too, so there is nowhere to move one.
                        if (packed) {
                            tugs.addAll(fill(level, anchor, Chassis.TUG, PodRegistry.TUG));
                        }
                        MockPlayer sitter = MockPlayers.join(helper, packed ? "sitter-packed" : "sitter");
                        Vec3 droveTo = bought.position();
                        PodEntity sat = tugs.get(1);
                        Vec3 satAt = sat.position();
                        expect(helper, sitter.player().startRiding(sat, true, false), "someone sits in a tug");
                        long had = balance(helper, owner);

                        expectDone(
                                helper,
                                act(owner.player(), console, HangarTerminal.TAKE_MOLE),
                                "a due Mole in a bay with tugs on every Mole place");
                        PodEntity mole = Hangar.moleOf(server, owner.player().getUUID())
                                .orElseThrow(() -> failure(helper, "no Mole"));
                        expect(
                                helper,
                                !sat.isRemoved() && sat.position().equals(satAt),
                                "the tug with someone in it stays where it is");
                        expect(
                                helper,
                                packed || !bought.position().equals(droveTo),
                                "with a tug place free, the bought tug is moved off the Mole place");
                        expect(
                                helper,
                                bought.isRemoved() == packed,
                                "packed %s: the bought tug on the nearest place is taken back only with nowhere to go",
                                packed);
                        expect(
                                helper,
                                balance(helper, owner) == had + (packed ? HangarTuning.DEFAULT.tugPrice() : 0),
                                "a bought tug taken back is paid back: %s from %s",
                                balance(helper, owner),
                                had);
                        sitter.leave();
                        mole.discard();
                        tugs.forEach(Entity::discard);
                    }
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /**
     * One charter cannot fill the bay for everyone (#2271): with no place free, the oldest tug that never left goes
     * back for its price. A bay that no tug can be cleared from refuses.
     */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = MAX_TICKS)
    public void aFullBayTakesBackTheOldestParkedTugAndOneFullOfMolesRefuses(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    ServerLevel level = server.overworld();
                    BlockPos anchor = hangarAnchor(helper);
                    long price = HangarTuning.DEFAULT.tugPrice();
                    MockPlayer hoarder = member(helper, "TugHoarder");
                    deposit(helper, hoarder, 100 * price);
                    BlockPos console = console(helper, hoarder);
                    HangarData data = records(helper);
                    for (int bought = 0; bought < 60; bought++) {
                        expectDone(helper, act(hoarder.player(), console, HangarTerminal.BUY_TUG), "tug " + bought);
                    }
                    int parked = data.tugsOf(hoarder.player().getUUID()).size();
                    expect(helper, parked < 60, "the bay fills, and then the oldest goes back: %s parked", parked);
                    expect(
                            helper,
                            balance(helper, hoarder) == 100 * price - parked * price,
                            "only the parked tugs are paid for: %s",
                            balance(helper, hoarder));

                    MockPlayer other = member(helper, "Latecomer");
                    deposit(helper, other, price);
                    BlockPos theirs = console(helper, other);
                    // The oldest tug has a tow stuck far out of its reach: taking it back would orphan the tow (#2578).
                    PodEntity oldest = TestEntities.require(
                            level,
                            data.tugsOf(hoarder.player().getUUID()).getFirst().pod(),
                            PodEntity.class);
                    PodEntity stuck = TestEntities.create(PodRegistry.POD, level);
                    stuck.setPos(oldest.position().add(3, 0, 0));
                    level.addFreshEntity(stuck);
                    PodTowing.attach(oldest, stuck);
                    stuck.setPos(oldest.position().add(0, 40, 0));
                    expectDone(
                            helper,
                            act(other.player(), theirs, HangarTerminal.BUY_TUG),
                            "another charter's tug in a bay full of the first's");
                    expect(helper, !oldest.isRemoved(), "the hangar took back a tug with a tow stuck out of reach");
                    // Nor one whose tow is not loaded (#2590).
                    stuck.discard();
                    GlobalPos parkedAt = GlobalPos.of(level.dimension(), oldest.blockPosition());
                    TowCablesProbe.put(
                            server,
                            UUID.randomUUID(),
                            oldest.getUUID(),
                            GlobalPos.of(
                                    level.dimension(), oldest.blockPosition().east(5000)),
                            parkedAt);
                    deposit(helper, other, price);
                    expectDone(helper, act(other.player(), theirs, HangarTerminal.BUY_TUG), "one more tug");
                    expect(helper, !oldest.isRemoved(), "the hangar took back a tug whose tow is not loaded");

                    madeSince(helper, before).forEach(Entity::discard);
                    fill(level, anchor, Chassis.MOLE, PodRegistry.POD);
                    deposit(helper, other, price);
                    expectRefused(
                            helper,
                            act(other.player(), theirs, HangarTerminal.BUY_TUG),
                            "a tug with the bay full of Moles");
                    madeSince(helper, before).forEach(Entity::discard);
                    helper.runAfterDelay(MESSAGE_TICKS, () -> {
                        expect(
                                helper,
                                CueLines.told(other.actionBarMessages(), "deepcharter.hangar.refusal.bay_full_tug") > 0,
                                "the refusal says the bay is full, heard %s",
                                other.actionBarMessages());
                        clearFloor(helper);
                        helper.succeed();
                    });
                }));
    }

    /** A full bay's refusal says so when a tug holds a place, which a crew looking for a pod would miss (#2630). */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = MAX_TICKS)
    public void aBayFullWithATugInItSaysSo(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    ServerLevel level = server(helper).overworld();
                    BlockPos anchor = hangarAnchor(helper);
                    MockPlayer buyer = member(helper, "TugSeeker");
                    deposit(helper, buyer, HangarTuning.DEFAULT.tugPrice());
                    BlockPos console = console(helper, buyer);
                    String key = "deepcharter.hangar.refusal.bay_full_tug";
                    expect(
                            helper,
                            Hangar.bayFullKey(key, level, anchor, Chassis.MOLE).equals(key),
                            "with no tug on a place the line names none");
                    List<PodEntity> tugs = fill(level, anchor, Chassis.MOLE, PodRegistry.TUG);
                    expectRefused(helper, act(buyer.player(), console, HangarTerminal.BUY_TUG), "a tug, the bay full");
                    tugs.forEach(Entity::discard);
                    helper.runAfterDelay(MESSAGE_TICKS, () -> {
                        expect(
                                helper,
                                CueLines.told(buyer.actionBarMessages(), key + "_held_by_tug") > 0,
                                "the refusal names the tug, heard %s",
                                buyer.actionBarMessages());
                        clearFloor(helper);
                        helper.succeed();
                    });
                }));
    }

    /**
     * A tug without its tow cable is not paid back (#2271): a full bay's sale leaves it, and for a due Mole it still
     * goes, with no money. Paid back, each sale would leave a cable to keep for nothing.
     */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = MAX_TICKS)
    public void aTugWithoutItsCableIsNeverPaidBack(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    issueTheDerelict(helper);
                    MinecraftServer server = server(helper);
                    ServerLevel level = server.overworld();
                    BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR)
                            .orElseThrow(() -> failure(helper, "no hangar anchor"));
                    MockPlayer owner = member(helper, "Cableless");
                    BlockPos console = console(helper, owner);
                    deposit(helper, owner, 10 * HangarTuning.DEFAULT.tugPrice());
                    expectDone(helper, act(owner.player(), console, HangarTerminal.BUY_TUG), "a tug");
                    PodEntity bought = recordedTug(helper, owner);
                    expect(
                            helper,
                            bought.cargo().takeOne(bought, HoldReason.GEAR, PodRegistry.TOW_CABLE),
                            "its cable is taken");
                    // Every other place a pod could stand in, so that only the bought tug could make room.
                    Optional<Vec3> moleSlot = Hangar.freeSlot(level, anchor, Chassis.MOLE);
                    List<PodEntity> fillers = new ArrayList<>();
                    while (moleSlot.isPresent()) {
                        PodEntity mole = TestEntities.create(PodRegistry.POD, level);
                        mole.setPos(moleSlot.get());
                        level.addFreshEntity(mole);
                        fillers.add(mole);
                        moleSlot = Hangar.freeSlot(level, anchor, Chassis.MOLE);
                    }
                    long had = balance(helper, owner);
                    expectRefused(
                            helper,
                            act(owner.player(), console, HangarTerminal.BUY_TUG),
                            "a sale that could only take back a tug with no cable");
                    expect(helper, !bought.isRemoved() && balance(helper, owner) == had, "it stays, unpaid");

                    // The same tug alone on a Mole place, the rest taken: it makes way for a due Mole.
                    expect(helper, !fillers.isEmpty(), "no Mole in the bay");
                    PodEntity blocking = fillers.getFirst();
                    Vec3 place = blocking.position();
                    blocking.discard();
                    bought.setPos(place);
                    Optional<Vec3> tugSlot = Hangar.freeSlot(level, anchor, Chassis.TUG);
                    while (tugSlot.isPresent()) {
                        PodEntity filler = TestEntities.create(PodRegistry.TUG, level);
                        filler.setPos(tugSlot.get());
                        level.addFreshEntity(filler);
                        tugSlot = Hangar.freeSlot(level, anchor, Chassis.TUG);
                    }
                    expectDone(helper, act(owner.player(), console, HangarTerminal.TAKE_MOLE), "a due Mole");
                    expect(
                            helper,
                            bought.isRemoved() && balance(helper, owner) == had,
                            "the tug goes without the money: removed %s, %s from %s",
                            bought.isRemoved(),
                            balance(helper, owner),
                            had);
                    madeSince(helper, before).forEach(Entity::discard);
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /** A dry Mole that is loaded reads as dry at the console, not as working. */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = MAX_TICKS)
    public void theConsoleSaysADryMoleIsDry(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer pilot = member(helper, "Dry Owner");
                    BlockPos console = console(helper, pilot);
                    expectDone(helper, act(pilot.player(), console, HangarTerminal.TAKE_MOLE), "the Mole");
                    PodEntity mole = Hangar.moleOf(
                                    server(helper), pilot.player().getUUID())
                            .orElseThrow(() -> failure(helper, "no Mole"));
                    mole.setFuel(0f);
                    mole.setStranded(true);
                    HangarView view = HangarTerminal.view(
                            server(helper), pilot.player(), Optional.of(charterOf(helper, pilot)), console);
                    expect(helper, view.mole() == HangarView.MoleState.DRY, "a dry Mole reads dry: %s", view);
                    mole.discard();
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /** An owed tow home survives a save and a load, is said at the next login, and version 7 data owes none. */
    @GameTest(maxTicks = MAX_TICKS)
    public void anOwedTowHomeSurvivesASaveAndIsSaidAtTheNextLogin(GameTestHelper helper) {
        CompoundTag seven = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, new HangarData())
                        .getOrThrow())
                .copy();
        seven.putInt("version", 7);
        seven.remove("owed_tow_notices");
        HangarData older = HangarData.CODEC.parse(NbtOps.INSTANCE, seven).getOrThrow();
        expect(
                helper,
                older.isReadable() && older.state().owedTowNotices().isEmpty(),
                "version 7 reads, with no tow owed");
        UUID id = UUID.randomUUID();
        UUID pod = UUID.randomUUID();
        CompoundTag owed = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, new HangarData())
                        .getOrThrow())
                .copy();
        CompoundTag mole = new CompoundTag();
        mole.putIntArray("player", UUIDUtil.uuidToIntArray(id));
        mole.putIntArray("pod", UUIDUtil.uuidToIntArray(pod));
        mole.putBoolean("wrecked", false);
        ListTag moles = new ListTag();
        moles.add(mole);
        owed.put("moles", moles);
        ListTag notices = new ListTag();
        notices.add(new IntArrayTag(UUIDUtil.uuidToIntArray(id)));
        owed.put("owed_tow_notices", notices);
        HangarData loaded = HangarData.CODEC.parse(NbtOps.INSTANCE, owed).getOrThrow();
        HangarData reloaded = HangarData.CODEC
                .parse(
                        NbtOps.INSTANCE,
                        HangarData.CODEC.encodeStart(NbtOps.INSTANCE, loaded).getOrThrow())
                .getOrThrow();
        expect(helper, reloaded.state().owedTowNotices().contains(id), "an owed tow survives a save and a load");
        WorldData.Swap swapped = WorldData.swap(server(helper)).with(HangarData.TYPE, reloaded);
        MockPlayer[] owner = {null};
        swapped.run(() -> owner[0] = MockPlayers.join(helper, "tow-login", id));
        helper.runAfterDelay(MESSAGE_TICKS, () -> {
            expect(
                    helper,
                    CueLines.told(owner[0].chatMessages(), "deepcharter.hangar.towed_home_unnamed") > 0,
                    "the login says the Mole was towed home, heard %s",
                    owner[0].chatMessages());
            expect(helper, !reloaded.state().owedTowNotices().contains(id), "and it is said once");
            owner[0].leave();
            helper.succeed();
        });
    }

    /** The free Mole costs nothing, so it does not sound bought (#2217). */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = MAX_TICKS)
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
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = MAX_TICKS)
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
                        PodEntity tug = recordedTug(helper, pilot);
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
     * #2276: a tug that docks with a working Mole in tow sets it down unharmed, still its owner's working Mole, and
     * tells the owner where it is: at once when they are online, at their next login when they are not.
     */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = MAX_TICKS)
    public void aTugDocksAWorkingMoleAndItsOwnerIsTold(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    ServerLevel level = server.overworld();
                    BlockPos anchor = hangarAnchor(helper);
                    HangarData data = records(helper);
                    MockPlayer[] homeOwner = {null};
                    for (boolean away : new boolean[] {false, true}) {
                        MockPlayer owner = member(helper, away ? "Away Owner" : "Home Owner");
                        UUID id = owner.player().getUUID();
                        expectDone(
                                helper,
                                act(owner.player(), console(helper, owner), HangarTerminal.TAKE_MOLE),
                                "the owner's Mole");
                        PodEntity mole = Hangar.moleOf(server, id)
                                .orElseThrow(() -> failure(helper, "the Mole is not in the bay"));
                        float hull = mole.hull();
                        if (!away) {
                            // Dry, so the line says how it is filled where it stands.
                            mole.setFuel(0f);
                            mole.setStranded(true);
                        }
                        Vec3 slot = Hangar.freeSlot(level, anchor, Chassis.TUG)
                                .orElseThrow(() -> failure(helper, "no place for a tug"));
                        PodEntity tug = TestEntities.create(PodRegistry.TUG, level);
                        tug.setPos(slot);
                        level.addFreshEntity(tug);
                        MockPlayer pilot = MockPlayers.join(server, away ? "tow-away" : "tow-home", level, slot);
                        expect(helper, pilot.player().startRiding(tug, true, false), "the pilot boards");
                        PodTowing.attach(tug, mole);
                        if (away) {
                            owner.leave();
                        }
                        // Out of the bay and back: the hangar marks it launched, and it docks.
                        tug.setPos(slot.add(0, LIFT, 0));
                        PodEvents.AFTER_TICK.invoker().afterTick(tug);
                        tug.setPos(slot);
                        tug.setOnGround(true);
                        // The first tick back in the bay tells the pilot; the settle wait after it is aged away.
                        PodEvents.AFTER_TICK.invoker().afterTick(tug);
                        Hangar.ageDocking(tug, HangarTuning.DEFAULT.dockSettleTicks());
                        PodEvents.AFTER_TICK.invoker().afterTick(tug);
                        expect(helper, !PodTowing.isTowed(mole), "the Mole comes off the cable");
                        expect(
                                helper,
                                !mole.isRemoved() && !Wrecks.isWreck(mole) && mole.hull() == hull,
                                "the Mole is unharmed, hull %s of %s",
                                mole.hull(),
                                hull);
                        expect(
                                helper,
                                data.slotOf(id)
                                        .filter(held ->
                                                !held.wrecked() && held.pod().equals(mole.getUUID()))
                                        .isPresent(),
                                "it stays its owner's working Mole");
                        pilot.leave();
                        if (away) {
                            expect(
                                    helper,
                                    data.state().owedTowNotices().contains(id),
                                    "an owner who is away is owed the line, owed %s",
                                    data.state().owedTowNotices());
                        } else {
                            homeOwner[0] = owner;
                        }
                        mole.discard();
                    }
                    helper.runAfterDelay(MESSAGE_TICKS, () -> {
                        expect(
                                helper,
                                CueLines.told(homeOwner[0].chatMessages(), "deepcharter.hangar.towed_home") > 0,
                                "an owner online is told where their Mole is, heard %s",
                                homeOwner[0].chatMessages());
                        expect(
                                helper,
                                homeOwner[0].chatMessages().stream()
                                        .flatMap(line -> line.getSiblings().stream())
                                        .anyMatch(part -> part.getContents() instanceof TranslatableContents contents
                                                && contents.getKey().equals("deepcharter.hangar.towed_home.fill")),
                                "a dry Mole's owner is told how to fill it, heard %s",
                                homeOwner[0].chatMessages());
                        homeOwner[0].leave();
                        clearFloor(helper);
                        helper.succeed();
                    });
                }));
    }

    /**
     * #2276: a tug's fuel gauge marks the way home, the climb and the drive to the bay, and its pilot is told once when
     * the tank nears it, in time to feed it or turn.
     */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTugsPilotIsWarnedWhenTheTankNearsTheWayHome(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        BlockPos anchor = hangarAnchor(helper);
        Vec3 high = Vec3.atBottomCenterOf(anchor).add(WARN_BLOCKS, 40, 0);
        PodEntity[] pods = {null};
        MockPlayer[] pilot = {null};
        int[] age = {0};
        Runnable end = () -> {
            if (pilot[0] != null) {
                pilot[0].leave();
            }
            if (pods[0] != null) {
                pods[0].discard();
            }
        };
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(high), () -> {
            PodEntity tug = TestEntities.create(PodRegistry.TUG, level);
            tug.setPos(high);
            tug.setNoGravity(true);
            level.addFreshEntity(tug);
            pods[0] = tug;
            pilot[0] = MockPlayers.join(server(helper), "tug-warned", level, high);
            expect(helper, pilot[0].player().startRiding(tug, true, false), "the pilot boards the tug");
        });
        TestTicks.each(helper, () -> {
            PodEntity tug = pods[0];
            if (tug == null) {
                return;
            }
            try {
                age[0]++;
                if (age[0] == ReturnGauge.REFRESH_TICKS * 2) {
                    ReturnGauge.Mark mark = ReturnGauge.mark(tug)
                            .orElseThrow(() -> failure(helper, "a tug marks the way home on its fuel gauge"));
                    float drive = drivePercent(tug, WARN_BLOCKS);
                    expect(
                            helper,
                            Math.abs(mark.percent() - drive) < 0.2f && mark.chimes(),
                            "over the pad the way home is the drive to the bay, %s%%, marked %s",
                            drive,
                            mark);
                    expect(
                            helper,
                            CueLines.told(pilot[0].actionBarMessages(), ReturnGauge.TUG_LINE)
                                            + CueLines.told(pilot[0].actionBarMessages(), ReturnGauge.TUG_SHORT_LINE)
                                    == 0,
                            "a full tank gets no warning");
                    tug.setFuel(drive * 1.22f);
                } else if (age[0] == ReturnGauge.REFRESH_TICKS * 5) {
                    expect(
                            helper,
                            CueLines.told(pilot[0].actionBarMessages(), ReturnGauge.TUG_LINE) == 1
                                    && CueLines.told(pilot[0].actionBarMessages(), ReturnGauge.TUG_SHORT_LINE) == 0,
                            "a tank nearing the mark is told once to go, was told %s",
                            pilot[0].actionBarMessages());
                    tug.setFuel(drivePercent(tug, WARN_BLOCKS) * 0.5f);
                } else if (age[0] == ReturnGauge.REFRESH_TICKS * 14) {
                    expect(
                            helper,
                            CueLines.told(pilot[0].actionBarMessages(), ReturnGauge.TUG_SHORT_LINE) == 1,
                            "a tank under the mark is told once to add coal, was told %s",
                            pilot[0].actionBarMessages());
                    expect(
                            helper,
                            CueLines.told(pilot[0].chatMessages(), ReturnGauge.TUG_MARK_LINE) == 1,
                            "the mark on the fuel bar is explained once, heard %s",
                            pilot[0].chatMessages());
                    end.run();
                    helper.succeed();
                }
            } catch (RuntimeException failed) {
                end.run();
                throw failed;
            }
        });
    }

    private static HangarData records(GameTestHelper helper) {
        return HangarData.readable(server(helper)).orElseThrow(() -> failure(helper, "the hangar data is unreadable"));
    }

    /** Stands a new {@code type} on every place of the bay that is free for {@code places}, and returns them. */
    private static List<PodEntity> fill(
            ServerLevel level, BlockPos anchor, Chassis places, EntityType<PodEntity> type) {
        List<PodEntity> filled = new ArrayList<>();
        Optional<Vec3> slot = Hangar.freeSlot(level, anchor, places);
        while (slot.isPresent()) {
            PodEntity pod = TestEntities.create(type, level);
            pod.setPos(slot.get());
            level.addFreshEntity(pod);
            filled.add(pod);
            slot = Hangar.freeSlot(level, anchor, places);
        }
        return filled;
    }

    /** The share of a tug's tank that driving {@code blocks} flat burns. */
    private static float drivePercent(PodEntity tug, double blocks) {
        PodStats stats = PodStats.of(tug);
        double ticks = blocks / stats.horizontalSpeed();
        return (float) ticks * PodFuel.drainPercentPerTick(stats, PodFuel.Activity.MOVING);
    }

    /**
     * A tug in the bay stays while it has not left. Lifted out of the bay, the hangar marks it launched; back on the
     * floor it docks: the pilot steps out and is told, the fuel slot's coal comes back in the bay, the wreck comes off
     * the cable, and the tug is gone.
     */
    @GameTest(
            environment = SharedEnvironments.TOWN_BAY,
            maxTicks = FarChunks.AWAIT_BUDGET_TICKS + STAY_TICKS + DOCK_TICKS + 40)
    public void aTugThatLeavesTheBayAndComesBackDocksAndIsUsedUp(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        BlockPos anchor = hangarAnchor(helper);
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
                        CueLines.told(pilot[0].actionBarMessages(), "deepcharter.hangar.tug_left.hold") > 0,
                        "the pilot is told the tug docked and left its load in the bay, was told %s",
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

    /**
     * A tug that has just docked stays in the world to the end of its tick, used up: the hangar neither takes it back
     * nor pays for it (#2271).
     */
    @GameTest(environment = SharedEnvironments.TOWN_BAY, maxTicks = MAX_TICKS)
    public void aTugThatHasJustDockedIsNotTakenBack(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    issueTheDerelict(helper);
                    MinecraftServer server = server(helper);
                    ServerLevel level = server.overworld();
                    BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR)
                            .orElseThrow(() -> failure(helper, "no hangar anchor"));
                    MockPlayer owner = member(helper, "Docker");
                    BlockPos console = console(helper, owner);
                    Optional<Vec3> moleSlot = Hangar.freeSlot(level, anchor, Chassis.MOLE);
                    while (moleSlot.isPresent()) {
                        PodEntity mole = TestEntities.create(PodRegistry.POD, level);
                        mole.setPos(moleSlot.get());
                        level.addFreshEntity(mole);
                        moleSlot = Hangar.freeSlot(level, anchor, Chassis.MOLE);
                    }
                    PodEntity blocking = madeSince(helper, before).stream()
                            .filter(pod -> pod.getType() == PodRegistry.POD && !Hangar.holdsMole(server, pod.getUUID()))
                            .reduce((first, last) -> last)
                            .orElseThrow(() -> failure(helper, "no Mole in the bay"));
                    Vec3 place = blocking.position();
                    blocking.discard();
                    PodEntity tug = TestEntities.create(PodRegistry.TUG, level);
                    tug.setPos(place);
                    level.addFreshEntity(tug);
                    Optional<Vec3> tugSlot = Hangar.freeSlot(level, anchor, Chassis.TUG);
                    while (tugSlot.isPresent()) {
                        PodEntity filler = TestEntities.create(PodRegistry.TUG, level);
                        filler.setPos(tugSlot.get());
                        level.addFreshEntity(filler);
                        tugSlot = Hangar.freeSlot(level, anchor, Chassis.TUG);
                    }
                    MockPlayer pilot = MockPlayers.join(helper, "docking-pilot");
                    expect(helper, pilot.player().startRiding(tug, true, false), "the pilot boards");
                    PodTug.markLaunched(tug);
                    tug.setOnGround(true);
                    PodEvents.AFTER_TICK.invoker().afterTick(tug);
                    Hangar.ageDocking(tug, HangarTuning.DEFAULT.dockSettleTicks());
                    PodEvents.AFTER_TICK.invoker().afterTick(tug);
                    expect(helper, PodTug.retiring(tug), "the tug has docked and waits for the end of the tick");
                    expectRefused(
                            helper,
                            act(owner.player(), console, HangarTerminal.TAKE_MOLE),
                            "a due Mole with the one place under a tug that has just docked");
                    pilot.leave();
                    madeSince(helper, before).forEach(Entity::discard);
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /** The first Mole a world issues is the derelict already standing in the bay, which needs no place: issue it. */
    private static void issueTheDerelict(GameTestHelper helper) {
        MockPlayer first = member(helper, "Derelict Owner");
        expectDone(helper, act(first.player(), console(helper, first), HangarTerminal.TAKE_MOLE), "the derelict");
    }
}
