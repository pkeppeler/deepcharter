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
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.give;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.madeSince;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.stand;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.MoleSlotTest.data;
import static io.github.pkeppeler.deepcharter.test.MoleSlotTest.fileWriteOff;
import static io.github.pkeppeler.deepcharter.test.MoleSlotTest.joinCharter;
import static io.github.pkeppeler.deepcharter.test.MoleSlotTest.stash;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterBooks;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTether;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.records.RecordsData;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.PlayLogRecords;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #2196: the Company issues each player one Mole, free, and no charter change issues a second; a
 * player with no money gets their Mole back by tug or by write-off on debt; half of every sale pays the debt,
 * which stays with the charter; and worlds saved before either rule still load.
 */
public class MoleDebtTest {
    private static long debt(GameTestHelper helper, MockPlayer mock) {
        return charterOf(helper, mock).debt();
    }

    /** Stands {@code mock} in town and issues their free Mole, which must work; returns it. */
    private static PodEntity issue(GameTestHelper helper, Set<UUID> before, MockPlayer mock) {
        stand(helper, mock, hangarAnchor(helper));
        int made = madeSince(helper, before).size();
        expect(helper, MoleIssue.issue(server(helper), mock.player()), "a Mole should be issued");
        List<PodEntity> pods = madeSince(helper, before);
        expect(helper, pods.size() == made + 1, "one new pod, got %s", pods.size() - made);
        return pods.getLast();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void eachMemberIsIssuedOneFreeMoleOnceTheyAreInTown(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer director = member(helper, "Issue Director");
                    MockPlayer crew = MockPlayers.join(helper, "Issue Crew");
                    joinCharter(helper, director, crew);

                    stand(helper, director, hangarAnchor(helper).offset(500, 0, 0));
                    expect(
                            helper,
                            !MoleIssue.issue(server, director.player()),
                            "a player far from town is not issued yet");
                    PodEntity first = issue(helper, before, director);
                    PodEntity second = issue(helper, before, crew);

                    expect(
                            helper,
                            !first.getUUID().equals(second.getUUID())
                                    && data(helper)
                                            .slotOf(crew.player().getUUID())
                                            .map(HangarData.Slot::pod)
                                            .equals(Optional.of(second.getUUID())),
                            "each member holds their own Mole");
                    expect(
                            helper,
                            !MoleIssue.issue(server, director.player()) && !MoleIssue.issue(server, crew.player()),
                            "no second Mole");
                    expect(helper, debt(helper, director) == 0, "an issued Mole is free");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPlayerSignedOnWhileOfflineIsIssuedAMoleWhenTheyLogIn(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer director = member(helper, "Open Director");
                    UUID joiner = UUID.randomUUID();
                    expect(
                            helper,
                            Charters.signOn(
                                            server,
                                            joiner,
                                            charterOf(helper, director).id())
                                    .isEmpty(),
                            "an open charter signs an offline player on");
                    expect(helper, data(helper).slotOf(joiner).isEmpty(), "nothing is issued while they are away");

                    MockPlayer back = MockPlayers.join(helper, "Latecomer", joiner);
                    issue(helper, before, back);

                    expect(helper, data(helper).slotOf(joiner).isPresent(), "their Mole is theirs on login");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void leavingRejoiningOrFoundingAnotherCharterIssuesNoSecondMole(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer pilot = member(helper, "Hopper");
                    UUID id = pilot.player().getUUID();
                    PodEntity mole = issue(helper, before, pilot);
                    CharterId first = charterOf(helper, pilot).id();

                    expect(helper, Charters.leave(server, id).isEmpty(), "leaving");
                    expect(helper, Charters.revive(server, id, first).isEmpty(), "rejoining by revival");
                    expect(helper, !MoleIssue.issue(server, pilot.player()), "rejoining issues nothing");

                    expect(helper, Charters.leave(server, id).isEmpty(), "leaving again");
                    expect(helper, Charters.found(server, id, "Hopper Again").isEmpty(), "founding a second charter");
                    expect(helper, !MoleIssue.issue(server, pilot.player()), "a second charter issues nothing");
                    BlockPos console = console(helper, pilot);
                    expectRefused(
                            helper,
                            act(pilot.player(), console, HangarTerminal.TAKE_MOLE),
                            "buying a Mole while the old charter's holds the place");

                    // Destroyed for good: the place is free, and the next one is bought, not issued.
                    mole.discard();
                    stand(helper, pilot, hangarAnchor(helper));
                    expect(helper, !MoleIssue.issue(server, pilot.player()), "a lost Mole is not issued again");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /**
     * The flight to the wreck is stood in: the pods are moved by hand. {@code RescueTugTest} measures that a stock tug
     * reaches the floor of layer 1 and back, and the m2-rescue-tug scenario flies it.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPlayerWithNoMoneyBringsAWreckedMoleBackByTug(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer pilot = member(helper, "Broke Tower");
                    PodEntity mole = issue(helper, before, pilot);
                    BlockPos console = console(helper, pilot);
                    drain(helper, pilot);
                    mole.setPos(helper.absoluteVec(new Vec3(5.5, 2, 200.5)));
                    mole.setFuel(0f);
                    mole.damageHull(mole.maxHull());
                    expectRefused(
                            helper,
                            act(pilot.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring a wreck that is not home");
                    long tugPrice = HangarTuning.DEFAULT.tugPrice();
                    long restore = HangarTuning.DEFAULT.newMolePrice();

                    expectDone(helper, act(pilot.player(), console, HangarTerminal.BUY_TUG), "a tug with $0");
                    PodEntity tug = madeSince(helper, before).stream()
                            .filter(made -> made.chassis().isTug())
                            .findFirst()
                            .orElseThrow();
                    expect(
                            helper,
                            tug.cargo().takeAll(tug, HoldReason.DUMPED).stream()
                                    .anyMatch(stack -> stack.is(PodRegistry.TOW_CABLE)),
                            "the tug carries its tow cable");
                    expect(helper, debt(helper, pilot) == tugPrice, "the tug is owed: %s", debt(helper, pilot));

                    tug.setPos(mole.position().add(0, 0, 4));
                    PodTowing.attach(tug, mole);
                    expect(helper, PodTowing.isTowed(mole), "the wreck is on the tug's cable");
                    PodTowing.detach(mole);
                    mole.setPos(helper.absoluteVec(new Vec3(5.5, 2, 5.5)));
                    CharterId restorer = charterOf(helper, pilot).id();
                    RecordsData records = RecordsData.get(helper.getLevel().getServer());
                    int salvaged = records.tally(restorer).salvaged();
                    expectDone(
                            helper,
                            act(pilot.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring with $0, on debt");
                    List<CompoundTag> restored = PlayLogRecords.of(server(helper), "losses", pilot.player());
                    expect(
                            helper,
                            restored.stream()
                                    .anyMatch(loss ->
                                            loss.getStringOr("outcome", "").equals("restored")
                                                    && loss.getLongOr("cost", 0) == restore),
                            "the play log should hold the restore, got %s",
                            restored);
                    expect(
                            helper,
                            records.tally(restorer).salvaged() == salvaged + 1,
                            "the records board counts a restored wreck");

                    expect(
                            helper,
                            !Wrecks.isWreck(mole)
                                    && mole.hull() > 0f
                                    && mole.fuel() == PodTuning.DEFAULT.shell().fullFuel(),
                            "the Mole works again, with a full tank to earn with");
                    expect(
                            helper,
                            balance(helper, pilot) == 0 && debt(helper, pilot) == tugPrice + restore,
                            "both are owed: %s",
                            charterOf(helper, pilot));
                    tug.discard();
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPlayerWithNoMoneyGetsAFuelledMoleByWriteOff(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer pilot = member(helper, "Broke Writer");
                    PodEntity mole = issue(helper, before, pilot);
                    BlockPos console = console(helper, pilot);
                    drain(helper, pilot);
                    mole.setPos(helper.absoluteVec(new Vec3(5.5, 2, 200.5)));
                    mole.setFuel(0f);
                    mole.damageHull(mole.maxHull());
                    // Brought home, here to an outpost's hall, before it is written off: the write-off is what happened
                    // to it (#2317).
                    BlockPos hall = helper.absolutePos(new BlockPos(5, 1, 9));
                    mole.setPos(Vec3.atBottomCenterOf(hall.above()));
                    Outpost outpost = new Outpost(
                            charterOf(helper, pilot).id(), 1, helper.getLevel().dimension(), hall);
                    WorldData.with(
                            server(helper),
                            OutpostData.TYPE,
                            SuitScenes.dataWith(outpost),
                            () -> PlayLog.poll(server(helper)));
                    List<CompoundTag> towed = PlayLogRecords.of(server(helper), "losses", pilot.player());
                    expect(
                            helper,
                            towed.stream()
                                    .anyMatch(loss ->
                                            loss.getStringOr("outcome", "").equals("towed_home")),
                            "the play log should see the tow, got %s",
                            towed);

                    fileWriteOff(helper, pilot, console);

                    PodEntity next = madeSince(helper, before).stream()
                            .filter(made -> !made.isRemoved())
                            .findFirst()
                            .orElseThrow();
                    expect(
                            helper,
                            !Wrecks.isWreck(next)
                                    && next.fuel() == PodTuning.DEFAULT.shell().fullFuel()
                                    && debt(helper, pilot) == HangarTuning.DEFAULT.writeOffCost(),
                            "a working, fuelled Mole for $2,000 of debt: %s",
                            charterOf(helper, pilot));
                    expect(helper, !MoleIssue.issue(server(helper), pilot.player()), "and there is only one");
                    // The play log has the loss as given up, at the price of the write-off (#2317).
                    List<CompoundTag> losses = PlayLogRecords.of(server(helper), "losses", pilot.player());
                    expect(
                            helper,
                            losses.stream()
                                    .anyMatch(loss -> loss.getStringOr("outcome", "")
                                                    .equals("given_up")
                                            && loss.getLongOr("cost", 0) == HangarTuning.DEFAULT.writeOffCost()),
                            "the play log should hold the write-off, got %s",
                            losses);
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /** A wreck nobody was flying, whose owner is away, has no clock: the play log writes no loss for it (#2317). */
    @GameTest(maxTicks = MAX_TICKS)
    public void aWreckWhoseOwnerIsAwayIsNoLossInThePlayLog(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer pilot = member(helper, "Away Owner");
                    PodEntity mole = issue(helper, before, pilot);
                    ServerPlayer owner = pilot.player();
                    pilot.leave();
                    mole.damageHull(mole.maxHull());
                    List<CompoundTag> losses = PlayLogRecords.of(server(helper), "losses", owner);
                    expect(helper, losses.isEmpty(), "no loss without its owner's clock, got %s", losses);
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aSecondPressWithinTheConfirmDelayWritesNothingOff(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer pilot = member(helper, "Double Clicker");
                    PodEntity mole = issue(helper, before, pilot);
                    BlockPos console = console(helper, pilot);
                    mole.damageHull(mole.maxHull());

                    expectDone(helper, act(pilot.player(), console, HangarTerminal.WRITE_OFF), "arming");
                    expectDone(
                            helper, act(pilot.player(), console, HangarTerminal.CONFIRM_WRITE_OFF), "the second click");
                    expect(
                            helper,
                            !mole.isRemoved() && debt(helper, pilot) == 0,
                            "a double click writes nothing off and owes nothing");

                    HangarTerminal.ageArming(pilot.player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
                    expectDone(helper, act(pilot.player(), console, HangarTerminal.CONFIRM_WRITE_OFF), "confirming");
                    expect(helper, mole.isRemoved(), "a press after the delay writes it off");
                    clearFloor(helper);
                    helper.runAfterDelay(3, () -> {
                        long sold = pilot.soundsHeard().stream()
                                .filter(DeepSound.UI_PURCHASE.event().location()::equals)
                                .count();
                        expect(
                                helper,
                                sold == 1,
                                "arming and a too early press are silent, giving up sounds once: %s",
                                sold);
                        helper.succeed();
                    });
                }));
    }

    /**
     * A screen's clock can lapse before a lagging server's window, and its button then reads Write Off again. That
     * press arms anew and gives nothing up (#2217).
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPlainPressOnAStillArmedWriteOffGivesNothingUp(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer pilot = member(helper, "Lagged Pilot");
                    PodEntity mole = issue(helper, before, pilot);
                    BlockPos console = console(helper, pilot);
                    mole.damageHull(mole.maxHull());

                    expectDone(helper, act(pilot.player(), console, HangarTerminal.WRITE_OFF), "arming");
                    // Past the delay and inside the server's window.
                    HangarTerminal.ageArming(pilot.player().getUUID(), HangarView.ARM_WINDOW_TICKS - 1);
                    expectDone(helper, act(pilot.player(), console, HangarTerminal.WRITE_OFF), "a plain press");
                    HangarView view = HangarTerminal.view(
                            server(helper),
                            pilot.player(),
                            Charters.readableCharterOf(
                                    server(helper), pilot.player().getUUID()),
                            console);
                    expect(
                            helper,
                            !mole.isRemoved()
                                    && debt(helper, pilot) == 0
                                    && view.armedTicksLeft() == HangarView.ARM_WINDOW_TICKS,
                            "a plain press arms anew: %s",
                            view);
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /** A new mock player who is crew of {@code charter}, and in no other. */
    private static MockPlayer crewOf(GameTestHelper helper, CharterId charter, String name) {
        MockPlayer mock = member(helper, name);
        UUID id = mock.player().getUUID();
        expect(helper, Charters.leave(server(helper), id).isEmpty(), "leaving their own charter");
        expect(helper, Charters.signOn(server(helper), id, charter).isEmpty(), "joining");
        return mock;
    }

    /** Boards {@code pod} and steps out again; false when the pod refuses them. */
    private static boolean boards(MockPlayer mock, PodEntity pod) {
        boolean boarded = mock.player().startRiding(pod);
        mock.player().stopRiding();
        return boarded;
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aRemovedPlayerStillUsesTheirOwnMoleAndNoOtherUntilTheySignOn(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer boss = member(helper, "Remover");
                    CharterId first = charterOf(helper, boss).id();
                    MockPlayer pilot = crewOf(helper, first, "Removed");
                    PodEntity mole = issue(helper, before, pilot);
                    PodEntity bosses = issue(helper, before, boss);
                    MockPlayer stranger = member(helper, "Stranger");
                    expect(
                            helper,
                            Charters.leave(server, stranger.player().getUUID()).isEmpty(),
                            "a stranger in no charter");
                    mole.cargo().tryAdd(mole, HoldReason.MINED, new ItemStack(OreRegistry.item(OreType.IRONIUM), 3));
                    expect(helper, pilot.player().startRiding(mole), "boarding as crew");

                    UUID id = pilot.player().getUUID();
                    expect(
                            helper,
                            Charters.remove(server, boss.player().getUUID(), id).isEmpty(),
                            "removing");
                    pilot.player().stopRiding();
                    expect(helper, pilot.player().startRiding(mole), "they climb out and back in");

                    expect(helper, PodMenu.open(pilot.player(), mole).isEmpty(), "their hold opens");
                    PodMenu menu = (PodMenu) pilot.player().containerMenu;
                    menu.clicked(menu.holdSlot(0).index, 0, ContainerInput.THROW, pilot.player());
                    expect(helper, mole.cargo().count(OreType.IRONIUM) == 2, "and jettisons from the seat");
                    pilot.player().closeContainer();
                    mole.setHull(mole.maxHull() / 2);
                    ItemStack nanobots = new ItemStack(RepairRegistry.item(Consumable.HULL_NANOBOTS));
                    pilot.player().setItemInHand(InteractionHand.MAIN_HAND, nanobots);
                    nanobots.use(helper.getLevel(), pilot.player(), InteractionHand.MAIN_HAND);
                    expect(helper, mole.hull() > mole.maxHull() / 2, "their consumable works on it");
                    pilot.player().stopRiding();

                    expect(helper, !boards(pilot, bosses), "no other Mole of the old charter");
                    expect(helper, !boards(stranger, mole), "and no other player in no charter");
                    expect(helper, boards(boss, mole), "the old charter's crew may still use it until it moves");

                    expect(helper, Charters.found(server, id, "After Removal").isEmpty(), "founding");
                    expect(helper, owner(mole).equals(charterOf(helper, pilot).id()), "the Mole moves with them");
                    expect(helper, boards(pilot, mole) && !boards(boss, mole), "and is theirs alone now");
                    helper.runAfterDelay(2, () -> {
                        expect(
                                helper,
                                pilot.chatMessages().stream()
                                        .anyMatch(line -> line.getString().startsWith("Your Mole stays yours: ")),
                                "a Mole's owner reads that it stays theirs, got %s",
                                pilot.chatMessages());
                        helper.succeed();
                    });
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPlayerWhoLeftOrWasRemovedWhileAwayBoardsTheirOwnMole(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer boss = member(helper, "Keeper");
                    CharterId first = charterOf(helper, boss).id();
                    MockPlayer leaver = crewOf(helper, first, "Leaver");
                    PodEntity left = issue(helper, before, leaver);
                    expect(
                            helper,
                            Charters.leave(server, leaver.player().getUUID()).isEmpty(),
                            "leaving");
                    expect(helper, boards(leaver, left), "a leaver still boards their Mole");

                    MockPlayer away = crewOf(helper, first, "Absent");
                    PodEntity parked = issue(helper, before, away);
                    UUID id = away.player().getUUID();
                    away.leave();
                    expect(
                            helper,
                            Charters.remove(server, boss.player().getUUID(), id).isEmpty(),
                            "removing");
                    MockPlayer back = MockPlayers.join(helper, "Absent", id);
                    // Away from the town the Mole was issued in, on foot.
                    stand(helper, back, hangarAnchor(helper).offset(12, 0, 0));
                    expect(helper, boards(back, parked), "removed while offline, they still board their Mole");
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theOwnerOfAWreckedMoleIsToldToSignOnToRestoreIt(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer boss = member(helper, "Salvor");
                    MockPlayer pilot = crewOf(helper, charterOf(helper, boss).id(), "Wrecked");
                    PodEntity mole = issue(helper, before, pilot);
                    mole.damageHull(mole.maxHull());
                    expect(
                            helper,
                            Charters.remove(
                                            server,
                                            boss.player().getUUID(),
                                            pilot.player().getUUID())
                                    .isEmpty(),
                            "removing");
                    helper.runAfterDelay(2, () -> {
                        expect(
                                helper,
                                pilot.chatMessages().stream()
                                        .anyMatch(
                                                line -> line.getString().startsWith("Your wrecked Mole stays yours.")),
                                "a wreck's owner is not told to drive it, got %s",
                                pilot.chatMessages());
                        helper.succeed();
                    });
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void anUnreadableHangarRecordRefusesAPlayerInNoCharterAndThrowsNothing(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer pilot = member(helper, "Unrecorded");
                    PodEntity mole = issue(helper, before, pilot);
                    expect(
                            helper,
                            Charters.leave(server, pilot.player().getUUID()).isEmpty(),
                            "leaving");
                    // The charter went dormant with its last member: its pods are anyone's, so a second keeps it alive.
                    MockPlayer keeper = member(helper, "Recorder");
                    PodComponents.transfer(mole, charterOf(helper, keeper).id());
                    expect(helper, boards(pilot, mole), "a readable record lets its holder in");

                    CompoundTag future = ((CompoundTag) HangarData.CODEC
                                    .encodeStart(NbtOps.INSTANCE, HangarData.get(server))
                                    .getOrThrow())
                            .copy();
                    future.putInt("version", UnreadableChecks.FUTURE_VERSION);
                    WorldData.replace(
                            server,
                            HangarData.TYPE,
                            HangarData.CODEC.parse(NbtOps.INSTANCE, future).getOrThrow());
                    expect(helper, !boards(pilot, mole), "an unreadable record refuses them");
                    expect(helper, PodMenu.open(pilot.player(), mole).isPresent(), "and its hold");
                    expect(
                            helper,
                            Optional.of(PodTether.Refusal.NOT_ALLOWED)
                                    .equals(PodTether.clipRefusal(pilot.player(), mole)),
                            "and its winch, with nothing thrown");
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPlayersMoleGoesWithThemToAnotherCharter(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer pilot = member(helper, "Mover");
                    UUID id = pilot.player().getUUID();
                    PodEntity mole = issue(helper, before, pilot);
                    String serial =
                            PodComponents.registration(mole).orElseThrow().serial();
                    CharterId first = charterOf(helper, pilot).id();
                    PodComponents.install(
                            mole, ComponentItems.stackOf(ComponentTrack.DRILL, new PartLabel(1, first, "DR-1")));
                    mole.cargo().tryAdd(mole, HoldReason.MINED, new ItemStack(OreRegistry.item(OreType.IRONIUM), 3));

                    expect(helper, Charters.leave(server, id).isEmpty(), "leaving");
                    expect(helper, owner(mole).equals(first), "leaving alone moves nothing");
                    expect(helper, Charters.found(server, id, "Moved On").isEmpty(), "founding another");
                    CharterId second = charterOf(helper, pilot).id();
                    expect(
                            helper,
                            owner(mole).equals(second)
                                    && PodComponents.registration(mole)
                                            .orElseThrow()
                                            .serial()
                                            .equals(serial),
                            "the Mole goes with them and keeps its serial %s",
                            serial);
                    expect(
                            helper,
                            PodComponents.effectiveTier(mole, ComponentTrack.DRILL) == 0
                                    && mole.cargo().count(OreType.IRONIUM) == 3,
                            "the first charter's part is void on the second, and the hold goes along");

                    expect(helper, Charters.leave(server, id).isEmpty(), "leaving again");
                    expect(helper, Charters.revive(server, id, first).isEmpty(), "going back");
                    expect(
                            helper,
                            owner(mole).equals(first) && PodComponents.effectiveTier(mole, ComponentTrack.DRILL) == 1,
                            "the part counts again on the charter that bought it");

                    // A wreck goes along too, and the console of the new charter takes it.
                    mole.damageHull(mole.maxHull());
                    BlockPos console = console(helper, pilot);
                    expectDone(helper, act(pilot.player(), console, HangarTerminal.WRITE_OFF), "arming");
                    expect(helper, Charters.leave(server, id).isEmpty(), "leaving a third time");
                    expect(helper, Charters.found(server, id, "Third Time").isEmpty(), "founding a third");
                    HangarView view = HangarTerminal.view(
                            server, pilot.player(), Charters.readableCharterOf(server, id), console);
                    expect(
                            helper,
                            view.mole() == HangarView.MoleState.WRECKED && view.armedTicksLeft() == 0,
                            "the wreck is theirs on the new charter, and the old terms are disarmed: %s",
                            view);
                    expectDone(helper, act(pilot.player(), console, HangarTerminal.WRITE_OFF), "arming anew");
                    HangarTerminal.ageArming(id, HangarView.CONFIRM_DELAY_TICKS);
                    expectDone(helper, act(pilot.player(), console, HangarTerminal.CONFIRM_WRITE_OFF), "writing off");
                    expect(helper, mole.isRemoved(), "the wreck that moved is written off");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aMoleAwayWhenItsOwnerMovesIsRegisteredWhenItLoads(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer pilot = member(helper, "Far Mover");
                    UUID id = pilot.player().getUUID();
                    PodEntity mole = issue(helper, before, pilot);
                    mole.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);

                    expect(helper, Charters.leave(server, id).isEmpty(), "leaving");
                    expect(
                            helper,
                            Charters.found(server, id, "Moved While Away").isEmpty(),
                            "founding another");
                    ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(mole, helper.getLevel());

                    expect(
                            helper,
                            owner(mole).equals(charterOf(helper, pilot).id()),
                            "a pod that was away takes its owner's charter when it loads");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theLastMemberOfACharterInDebtCannotLeaveIt(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer director = member(helper, "Owing Director");
                    MockPlayer crew = MockPlayers.join(helper, "Owing Crew");
                    joinCharter(helper, director, crew);
                    UUID directorId = director.player().getUUID();
                    CharterId charter = charterOf(helper, director).id();
                    expect(helper, TestMoney.borrow(server, charter, 2_000).isEmpty(), "borrowing");

                    expect(
                            helper,
                            Charters.leave(server, crew.player().getUUID()).isEmpty(),
                            "one of two may leave a debt with the other");
                    expect(
                            helper,
                            Charters.leave(server, directorId).equals(Optional.of(CharterRefusal.OWES_DEBT)),
                            "the last one may not");
                    expect(helper, charterOf(helper, director).id().equals(charter), "and is still on the charter");

                    expect(helper, TestMoney.sell(server, charter, 4_000).isEmpty(), "selling");
                    expect(helper, Charters.leave(server, directorId).isEmpty(), "with the debt paid they may leave");
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aReplacementTheBayCouldNotTakeArrivesOnceThereIsRoom(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer pilot = member(helper, "Full Bay");
                    UUID id = pilot.player().getUUID();
                    PodEntity mole = issue(helper, before, pilot);
                    BlockPos console = console(helper, pilot);
                    mole.setPos(helper.absoluteVec(new Vec3(5.5, 2, 200.5)));
                    mole.damageHull(mole.maxHull());
                    fillTheBay(helper);
                    fileWriteOff(helper, pilot, console);
                    expect(
                            helper,
                            data(helper).slotOf(id).isEmpty() && data(helper).isDue(id),
                            "with no place in the bay, the Mole is due");
                    expect(helper, !MoleIssue.issue(server, pilot.player()), "the bay is still full");

                    madeSince(helper, before).forEach(PodEntity::discard);
                    issue(helper, before, pilot);
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aWriteOffNeverDestroysAPilotsPack(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Pack Writer");
                    UUID id = owner.player().getUUID();
                    PodEntity mole = issue(helper, before, owner);
                    BlockPos console = console(helper, owner);
                    mole.damageHull(mole.maxHull());
                    stash(mole, id, new ItemStack(Items.DIAMOND, 5));

                    fileWriteOff(helper, owner, console);

                    expect(
                            helper,
                            mole.isRemoved() && owner.player().getInventory().countItem(Items.DIAMOND) == 5,
                            "a loaded wreck hands the pack back before it goes");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aWrittenOffWreckAwayIsKeptWhileAPacksOwnerIsAway(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Gone Writer");
                    UUID id = owner.player().getUUID();
                    PodEntity mole = issue(helper, before, owner);
                    BlockPos console = console(helper, owner);
                    mole.damageHull(mole.maxHull());
                    stash(mole, UUID.randomUUID(), new ItemStack(Items.DIAMOND, 5));
                    mole.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    fileWriteOff(helper, owner, console);
                    owner.leave();

                    PodEntity back =
                            TestEntities.create(PodRegistry.POD, helper.getLevel(), EntitySpawnReason.TRIGGERED);
                    back.setUUID(mole.getUUID());
                    back.setHull(0f);
                    back.setPos(helper.absoluteVec(new Vec3(5.5, 2, 5.5)));
                    stash(back, UUID.randomUUID(), new ItemStack(Items.DIAMOND, 5));
                    helper.getLevel().addFreshEntity(back);
                    expect(
                            helper,
                            !back.isRemoved()
                                    && data(helper).state().condemned().contains(mole.getUUID()),
                            "with its pilot and the writer away, the wreck keeps the pack");

                    MockPlayer returned = MockPlayers.join(helper, "Gone Writer", id);
                    ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(back, helper.getLevel());
                    expect(
                            helper,
                            back.isRemoved()
                                    && returned.player().getInventory().countItem(Items.DIAMOND) == 5
                                    && data(helper).state().condemned().isEmpty(),
                            "the writer is handed it, and the wreck goes");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void movingAwayAndBackNeverMendsOrFuelsTheMole(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    List<MockPlayer> pilots = new ArrayList<>();
                    for (boolean away : new boolean[] {false, true}) {
                        MinecraftServer server = server(helper);
                        MockPlayer pilot = member(helper, away ? "Far Patcher" : "Patcher");
                        UUID id = pilot.player().getUUID();
                        pilots.add(pilot);
                        PodEntity mole = issue(helper, before, pilot);
                        CharterId first = charterOf(helper, pilot).id();
                        for (ComponentTrack track : List.of(ComponentTrack.HULL, ComponentTrack.FUEL_TANK)) {
                            PodComponents.install(
                                    mole, ComponentItems.stackOf(track, new PartLabel(2, first, "P-" + track.id())));
                        }
                        mole.damageHull(mole.maxHull() / 2);
                        mole.setFuel(mole.fuel() / 2);
                        float hull = mole.hull();
                        float fuel = mole.fuel();
                        float share = hull / mole.maxHull();

                        if (away) {
                            mole.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                        }
                        expect(helper, Charters.leave(server, id).isEmpty(), "leaving");
                        expect(
                                helper,
                                Charters.found(server, id, "Patch " + away).isEmpty(),
                                "founding another");
                        if (away) {
                            ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(mole, helper.getLevel());
                        }
                        expect(
                                helper,
                                Math.abs(mole.hull() / mole.maxHull() - share) < 0.001f,
                                "the hull keeps its share without the part: %s of %s",
                                mole.hull(),
                                mole.maxHull());
                        expect(helper, Charters.leave(server, id).isEmpty(), "leaving again");
                        expect(helper, Charters.revive(server, id, first).isEmpty(), "going back");
                        if (away) {
                            ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(mole, helper.getLevel());
                        }
                        expect(
                                helper,
                                mole.hull() <= hull + 0.01f && mole.fuel() <= fuel + 0.01f,
                                "neither rose: hull %s from %s, fuel %s from %s",
                                mole.hull(),
                                hull,
                                mole.fuel(),
                                fuel);
                        expect(helper, Charters.leave(server, id).isEmpty(), "leaving once more");
                        expect(helper, Charters.revive(server, id, first).isEmpty(), "rejoining the same charter");
                        mole.discard();
                    }
                    clearFloor(helper);
                    // A mock reads its chat on its own tick. Told once for each real move, away and back, and nothing
                    // for rejoining the charter the Mole is already with.
                    helper.runAfterDelay(2, () -> {
                        for (MockPlayer pilot : pilots) {
                            long told = movedLines(pilot);
                            expect(helper, told == 2, "told of each move and of no rejoin, got %s", told);
                        }
                        helper.succeed();
                    });
                }));
    }

    /** A player signed on while offline is told their Mole moved at their next login, once (#2217). */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPlayerSignedOnWhileOfflineIsToldAtTheirNextLogin(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer director = member(helper, "Night Director");
                    MockPlayer pilot = member(helper, "Night Hire");
                    UUID id = pilot.player().getUUID();
                    PodEntity mole = issue(helper, before, pilot);
                    CharterId target = charterOf(helper, director).id();
                    expect(helper, Charters.leave(server, id).isEmpty(), "leaving");
                    expect(helper, Charters.apply(server, id, target).isEmpty(), "applying");
                    pilot.leave();
                    expect(
                            helper,
                            Charters.approve(server, director.player().getUUID(), id)
                                    .isEmpty(),
                            "approving an offline applicant");
                    MockPlayer back = MockPlayers.join(helper, "Night Hire", id);
                    // The same login handlers run again, in the body: a delayed step would run with the world's own
                    // records back in place.
                    ServerPlayConnectionEvents.JOIN
                            .invoker()
                            .onPlayReady(
                                    back.player().connection, ServerPlayNetworking.getSender(back.player()), server);
                    helper.runAfterDelay(3, () -> {
                        expect(helper, movedLines(back) == 1, "told once over two logins, got %s", movedLines(back));
                        mole.discard();
                        back.leave();
                        clearFloor(helper);
                        helper.succeed();
                    });
                }));
    }

    private static long movedLines(MockPlayer pilot) {
        return pilot.chatMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("deepcharter.hangar.mole_came"))
                .count();
    }

    private static CharterId owner(PodEntity pod) {
        return PodComponents.registration(pod).orElseThrow().owner();
    }

    /** Parks Moles in the bay until it has no free place. */
    private static void fillTheBay(GameTestHelper helper) {
        ServerLevel overworld = server(helper).overworld();
        for (Optional<Vec3> slot = Hangar.freeSlot(overworld, hangarAnchor(helper), Chassis.MOLE);
                slot.isPresent();
                slot = Hangar.freeSlot(overworld, hangarAnchor(helper), Chassis.MOLE)) {
            PodEntity filler = TestEntities.create(PodRegistry.POD, overworld, EntitySpawnReason.TRIGGERED);
            filler.setPos(slot.get());
            overworld.addFreshEntity(filler);
        }
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void onlyAMoleRestoreGoesOnDebt(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer pilot = member(helper, "Broke Prospector");
                    BlockPos console = console(helper, pilot);
                    PodEntity wreck = helper.spawn(PodRegistry.PROSPECTOR, new Vec3(5.5, 2, 5.5));
                    PodComponents.register(wreck, charterOf(helper, pilot).id());
                    wreck.damageHull(wreck.maxHull());
                    give(pilot.player(), OreRegistry.item(OreType.EINSTEINIUM), 1);

                    expectRefused(
                            helper,
                            act(pilot.player(), console, HangarTerminal.RESTORE_WRECK),
                            "a Prospector restore with $0");

                    expect(helper, debt(helper, pilot) == 0 && Wrecks.isWreck(wreck), "nothing was lent");
                    wreck.discard();
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void halfOfEverySaleAtTheProcessorPaysTheDebtUntilItIsClear(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    MinecraftServer server = server(helper);
                    MockPlayer seller = member(helper, "Debtor");
                    console(helper, seller);
                    BlockPos processor = helper.absolutePos(new BlockPos(1, 2, 1));
                    TerminalBlock.place(
                            helper.getLevel(),
                            processor,
                            TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(),
                            3);
                    CharterId charter = charterOf(helper, seller).id();
                    long price = OreType.GOLDIUM.value();
                    // Owes one dollar more than half of one sale, so the first sale leaves a dollar.
                    long owed = (price + 1) / 2 + 1;
                    expect(helper, TestMoney.spendOnDebt(server, charter, owed).isEmpty(), "borrowing");

                    give(seller.player(), OreRegistry.item(OreType.GOLDIUM), 1);
                    expectDone(helper, act(seller.player(), processor, OreProcessor.SELL_INVENTORY), "selling");
                    expect(
                            helper,
                            balance(helper, seller) == price / 2 && debt(helper, seller) == 1,
                            "half, rounded up, paid the debt: %s",
                            charterOf(helper, seller));

                    give(seller.player(), OreRegistry.item(OreType.GOLDIUM), 1);
                    expectDone(helper, act(seller.player(), processor, OreProcessor.SELL_INVENTORY), "selling again");
                    expect(
                            helper,
                            balance(helper, seller) == price / 2 + price - 1 && debt(helper, seller) == 0,
                            "the last dollar is paid and the rest is the charter's: %s",
                            charterOf(helper, seller));
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest
    public void aDebtSurvivesASaveAndALoadAndAnOlderWorldOwesNothing(GameTestHelper helper) {
        CharterData data = new CharterData();
        UUID director = UUID.randomUUID();
        CharterId id = CharterId.random();
        expect(helper, data.found(director, "Ledger", id).isEmpty(), "founding");
        expect(helper, CharterBooks.spendOnDebt(data, id, 700).isEmpty(), "borrowing");
        CompoundTag saved = (CompoundTag)
                CharterData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        Charter loaded = CharterData.CODEC
                .parse(NbtOps.INSTANCE, saved)
                .getOrThrow()
                .find(id)
                .orElseThrow();
        expect(helper, loaded.debt() == 700, "the debt is saved: %s", loaded);

        CompoundTag older = saved.copy();
        older.putInt("version", 4);
        older.getListOrEmpty("charters").getCompoundOrEmpty(0).remove("debt");
        CharterData read = CharterData.CODEC.parse(NbtOps.INSTANCE, older).getOrThrow();
        expect(
                helper,
                read.isReadable()
                        && read.find(id).orElseThrow().debt() == 0
                        && read.find(id).orElseThrow().open() == loaded.open()
                        && loaded.open(),
                "a version 4 charter keeps its open setting and owes nothing: %s",
                read.find(id));
        helper.succeed();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aWorldWhoseMolesPredateTheIssueRecordIssuesNoneToTheirOwners(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer pilot = member(helper, "Old Hand");
                    UUID id = pilot.player().getUUID();
                    issue(helper, before, pilot);
                    CompoundTag saved = ((CompoundTag) HangarData.CODEC
                                    .encodeStart(NbtOps.INSTANCE, data(helper))
                                    .getOrThrow())
                            .copy();
                    saved.putInt("version", 4);
                    saved.remove("issued");
                    saved.remove("writers");

                    HangarData old =
                            HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();

                    expect(
                            helper,
                            old.isReadable() && old.state().issued().equals(List.of(id)),
                            "a player with a place reads as issued: %s",
                            old.state().issued());
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void scrappingAnIssuedMoleYieldsNothing(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer pilot = member(helper, "Scrap Hire");
                    PodEntity mole = issue(helper, before, pilot);
                    BlockPos console = console(helper, pilot);
                    mole.setPos(helper.absoluteVec(new Vec3(5.5, 2, 5.5)));
                    mole.damageHull(mole.maxHull());
                    long funds = balance(helper, pilot);
                    pilot.player().getInventory().clearContent();

                    expectDone(helper, act(pilot.player(), console, HangarTerminal.SCRAP_WRECK), "scrapping");

                    expect(helper, pilot.player().getInventory().isEmpty(), "nothing comes to the pack");
                    expect(helper, balance(helper, pilot) == funds, "and no money");
                    deposit(helper, pilot, 1);
                    stand(helper, pilot, hangarAnchor(helper));
                    expect(
                            helper,
                            !MoleIssue.issue(server(helper), pilot.player()),
                            "a scrapped Mole is not issued again");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /** Takes whatever the account holds, so the charter has $0. */
    private static void drain(GameTestHelper helper, MockPlayer mock) {
        long held = balance(helper, mock);
        if (held > 0) {
            expect(
                    helper,
                    TestMoney.spend(server(helper), charterOf(helper, mock).id(), held)
                            .isEmpty(),
                    "emptying the account");
        }
    }
}
