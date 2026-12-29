package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.RICH;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.balance;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.clearFloor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.count;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.deposit;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.foundTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.madeSince;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.pod;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.stand;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.theOneMadeBy;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectRefused;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.hangar.Scrap;
import io.github.pkeppeler.deepcharter.hangar.WriteOff;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.records.RecordsData;
import io.github.pkeppeler.deepcharter.terminal.TerminalNotices;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.HangarPods;
import io.github.pkeppeler.deepcharter.test.support.HangarViews;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.LogCapture;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestClocks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import io.github.pkeppeler.deepcharter.wreck.WreckPack;
import io.github.pkeppeler.deepcharter.wreck.WreckRegistry;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1595 (ADR 0117): each charter member has one place for one Mole, free the first time, a wreck
 * keeps its owner's place and what it holds, only scrapping at the hangar or a write-off, at once and for debt, frees
 * the place, and a world saved before the rule still loads.
 *
 * <p>Every test runs in a fresh hangar record inside the hangar's tick, as {@link FoundingMoleHangarTest} does.
 */
public class MoleSlotTest {
    /** Ticks after which the mock has recorded what the server told it. */
    private static final int MESSAGE_TICKS = 4;

    /** A refusal whose reason the player must be told: the mock records the message a tick after the action. */
    private record Told(MockPlayer mock, String reason, String what) {}

    private static void expectRefusedWith(
            GameTestHelper helper, List<Told> told, MockPlayer mock, BlockPos console, String reason, String what) {
        expectRefused(helper, act(mock.player(), console, HangarTerminal.TAKE_MOLE), what);
        told.add(new Told(mock, reason, what));
    }

    /** Ends the test a few ticks on, when every refused player has been sent the reason that was owed to them. */
    private static void finish(GameTestHelper helper, List<Told> told) {
        helper.runAfterDelay(MESSAGE_TICKS, () -> {
            for (Told owed : told) {
                expect(
                        helper,
                        owed.mock().actionBarMessages().stream()
                                .anyMatch(message -> message.getContents() instanceof TranslatableContents contents
                                        && contents.getKey().equals("deepcharter.hangar.refusal." + owed.reason())),
                        "%s should say %s, the player was told %s",
                        owed.what(),
                        owed.reason(),
                        owed.mock().actionBarMessages());
            }
            helper.succeed();
        });
    }

    /**
     * A Mole that is not its owner's first brings no spare fuel (#2254): the owner carries as much biofuel as before
     * it, and its fuel slot is empty.
     */
    private static void expectNoSpareFuel(
            GameTestHelper helper, PodEntity mole, MockPlayer owner, int before, String what) {
        int now = biofuel(owner);
        ItemStack slot = PodFuelSlot.container(mole).getItem(0);
        expect(
                helper,
                now == before && slot.isEmpty(),
                "%s should bring no biofuel: the pack held %s and holds %s, the slot %s",
                what,
                before,
                now,
                slot);
    }

    private static int biofuel(MockPlayer owner) {
        return owner.player().getInventory().countItem(FuelRegistry.BIOFUEL);
    }

    /** Takes a Mole at the console, free or bought, which must work; returns it. */
    private static PodEntity take(
            GameTestHelper helper, Set<UUID> before, MockPlayer mock, BlockPos console, String what) {
        return theOneMadeBy(
                helper,
                before,
                what,
                () -> expectDone(helper, act(mock.player(), console, HangarTerminal.TAKE_MOLE), what));
    }

    /** Moves a Mole from the bay to the floor of the test, so the console at the test's floor has it in reach. */
    private static void bringHome(GameTestHelper helper, PodEntity pod) {
        pod.setPos(helper.absoluteVec(new Vec3(5.5, 2, 5.5)));
    }

    /**
     * Scraps the wreck the console's page offers {@code mock}, with both presses as its screen sends them. With none on
     * offer, or one that the first press refuses, returns that press's refusal.
     */
    static Optional<TerminalRefusal> scrap(GameTestHelper helper, MockPlayer mock, BlockPos console) {
        Optional<HangarView.Scrap> offer =
                scrapping(helper, mock, console).wreck().right();
        if (offer.isEmpty()) {
            // The screen has no button then: a press that names no pod draws the console's reason.
            return act(mock.player(), console, HangarTerminal.SCRAP_WRECK);
        }
        UUID wreck = offer.get().pod();
        Optional<TerminalRefusal> asked = press(mock, console, HangarTerminal.SCRAP_WRECK, wreck);
        if (asked.isPresent()) {
            return asked;
        }
        Scrap.ageArming(mock.player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
        return press(mock, console, HangarTerminal.CONFIRM_SCRAP, wreck);
    }

    private static HangarView.Scrapping scrapping(GameTestHelper helper, MockPlayer mock, BlockPos console) {
        return viewOf(helper, mock, console).scrap();
    }

    /** Presses Write Off twice, as the console asks: the first arms it, the second files it. */
    static void fileWriteOff(GameTestHelper helper, MockPlayer owner, BlockPos console) {
        expectDone(helper, press(helper, owner, console, HangarTerminal.WRITE_OFF), "the arming press");
        WriteOff.ageArming(owner.player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
        expectDone(helper, press(helper, owner, console, HangarTerminal.CONFIRM_WRITE_OFF), "the confirming press");
    }

    /** One press on Write Off for the Mole that {@code owner} holds, if they hold one. */
    static Optional<TerminalRefusal> press(
            GameTestHelper helper, MockPlayer owner, BlockPos console, Identifier action) {
        UUID mole = data(helper)
                .slotOf(owner.player().getUUID())
                .map(HangarData.Slot::pod)
                .orElseGet(UUID::randomUUID);
        return press(owner, console, action, mole);
    }

    static Optional<TerminalRefusal> press(MockPlayer mock, BlockPos console, Identifier action, UUID pod) {
        CompoundTag args = new CompoundTag();
        args.store(HangarTerminal.POD_KEY, UUIDUtil.CODEC, pod);
        return Terminals.act(mock.player(), console, action, args);
    }

    static HangarData data(GameTestHelper helper) {
        return HangarData.readable(server(helper)).orElseThrow(() -> failure(helper, "the hangar data is unreadable"));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aMembersFirstMoleIsFreeAndHoldsTheirPlace(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer pilot = member(helper, "Hire");
                    BlockPos console = console(helper, pilot);

                    PodEntity mole = take(helper, before, pilot, console, "taking the first Mole");

                    expect(
                            helper,
                            PodComponents.registration(mole)
                                            .orElseThrow()
                                            .owner()
                                            .equals(charterOf(helper, pilot).id())
                                    && !Wrecks.isWreck(mole)
                                    && mole.hull() > 0f,
                            "the Mole works and belongs to the pilot's charter");
                    expect(
                            helper,
                            balance(helper, pilot) == 0
                                    && charterOf(helper, pilot).debt() == 0,
                            "the first Mole costs nothing and pays nothing: %s",
                            charterOf(helper, pilot));
                    expect(
                            helper,
                            data(helper)
                                    .slotOf(pilot.player().getUUID())
                                    .map(HangarData.Slot::pod)
                                    .equals(Optional.of(mole.getUUID())),
                            "the Mole holds the pilot's one place");
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aSecondMoleIsRefusedWhileTheFirstWorksOrIsAWreckAndAnotherMemberStillGetsOne(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer director = member(helper, "Director");
                    MockPlayer crew = MockPlayers.join(helper, "Crew");
                    crew.player().setGameMode(GameType.SURVIVAL);
                    BlockPos console = console(helper, director);
                    stand(helper, crew, console);
                    // Crew joins the director's charter, so the two share one charter and one account.
                    CharterId charter = charterOf(helper, director).id();
                    expect(
                            helper,
                            Charters.apply(server(helper), crew.player().getUUID(), charter)
                                    .isEmpty(),
                            "applying");
                    expect(
                            helper,
                            Charters.approve(
                                            server(helper),
                                            director.player().getUUID(),
                                            crew.player().getUUID())
                                    .isEmpty(),
                            "approving");
                    deposit(helper, director, RICH);

                    PodEntity first = take(helper, before, director, console, "the director's Mole");
                    long funds = balance(helper, director);
                    expectRefusedWith(
                            helper, told, director, console, "mole_held", "a second Mole while the first works");
                    expect(
                            helper,
                            balance(helper, director) == funds
                                    && madeSince(helper, before).size() == 1,
                            "the refusal takes nothing and makes no pod");

                    // The Mole is wrecked: the wreck keeps the place, so there is still no second one.
                    first.damageHull(first.maxHull());
                    expect(helper, Wrecks.isWreck(first), "the Mole is a wreck");
                    expectRefusedWith(
                            helper, told, director, console, "mole_wrecked", "a second Mole while a wreck exists");
                    expect(
                            helper,
                            madeSince(helper, before).size() == 1,
                            "no second pod was made for the wreck's owner");

                    // The place is the player's, not the charter's: the crew member takes their own.
                    PodEntity second = take(helper, before, crew, console, "the crew member's Mole");
                    expect(
                            helper,
                            !second.getUUID().equals(first.getUUID())
                                    && data(helper)
                                            .slotOf(crew.player().getUUID())
                                            .isPresent(),
                            "each member has a place of their own");
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aWreckKeepsItsPartsAndCargoThroughTheTow(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer owner = member(helper, "Salvager");
                    BlockPos console = console(helper, owner);
                    deposit(helper, owner, RICH);
                    PodEntity mole = take(helper, before, owner, console, "the Mole");
                    CharterId charter = charterOf(helper, owner).id();
                    PodComponents.install(mole, ComponentItems.mint(server, ComponentTrack.DRILL, 2, charter));
                    expect(
                            helper,
                            HoldLoads.add(mole, new ItemStack(OreRegistry.item(OreType.IRONIUM), 3)),
                            "the hold takes ore");
                    bringHome(helper, mole);

                    mole.damageHull(mole.maxHull());
                    expect(helper, Wrecks.isWreck(mole), "the Mole is a wreck");
                    expect(
                            helper,
                            PodComponents.partOf(mole, ComponentTrack.DRILL)
                                                    .orElseThrow()
                                                    .tier()
                                            == 2
                                    && mole.cargo().count(OreType.IRONIUM) == 3,
                            "the wreck keeps its fitted drill and the hold's ore");
                    expect(helper, !mole.isRemoved(), "a wreck is never removed on its own");

                    expectDone(
                            helper,
                            act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring a Mole wreck with no catalyst in the pack");
                    expect(
                            helper,
                            !Wrecks.isWreck(mole)
                                    && PodComponents.partOf(mole, ComponentTrack.DRILL)
                                                    .orElseThrow()
                                                    .tier()
                                            == 2
                                    && mole.cargo().count(OreType.IRONIUM) == 3,
                            "the restored Mole has its drill and ore, a fresh Mole would start bare");
                    expectRefusedWith(
                            helper, told, owner, console, "mole_held", "a spare Mole beside the restored one");
                    mole.discard();
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    /**
     * #2499: a scrap destroys a pod, so it asks first. One press, an old client's bare press, a confirming press with
     * no ask and the second click of a double click all leave the wreck.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aScrapThatWasNotAskedAboutScrapsNothing(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Asks First");
                    BlockPos console = console(helper, owner);
                    PodEntity mole = take(helper, before, owner, console, "the Mole");
                    PodComponents.install(
                            mole,
                            ComponentItems.mint(
                                    server(helper),
                                    ComponentTrack.DRILL,
                                    2,
                                    charterOf(helper, owner).id()));
                    PodComponents.install(
                            mole,
                            ComponentItems.mint(
                                    server(helper),
                                    ComponentTrack.BRICK_RACK,
                                    1,
                                    charterOf(helper, owner).id()));
                    // More bricks than the stock rack holds: the rack part drops at the wreck before the load is taken.
                    int bricks = PodLining.rackSize(1);
                    PodLining.modify(mole, state -> LiningStocks.state(0, bricks, 0, false, false));
                    Item brick = PodLining.readable(mole)
                            .orElseThrow()
                            .rack()
                            .getFirst()
                            .getItem();
                    wreckAt(helper, mole, 5.5, 5.5);
                    UUID player = owner.player().getUUID();

                    HangarView.Scrap offer = scrapping(helper, owner, console)
                            .wreck()
                            .right()
                            .orElseThrow(() -> failure(helper, "the console should offer to scrap the wreck"));
                    expect(
                            helper,
                            offer.pod().equals(mole.getUUID())
                                    && offer.parts()
                                            .equals(List.of(
                                                    new HangarView.Part(ComponentTrack.DRILL, 2),
                                                    new HangarView.Part(ComponentTrack.BRICK_RACK, 1)))
                                    && offer.place() == HangarView.Place.YOURS
                                    && offer.restore().own(),
                            "the offer should name the Mole, its drill and rack, and whose place it holds: %s",
                            offer);

                    expectRefused(helper, act(owner.player(), console, HangarTerminal.SCRAP_WRECK), "a bare press");
                    told.add(new Told(owner, "scrap_not_asked", "an old client's press"));
                    expectRefused(
                            helper,
                            press(owner, console, HangarTerminal.CONFIRM_SCRAP, mole.getUUID()),
                            "confirming what was never asked");
                    expectDone(
                            helper,
                            press(owner, console, HangarTerminal.SCRAP_WRECK, mole.getUUID()),
                            "the asking press");
                    expect(helper, !mole.isRemoved(), "the asking press scraps nothing");
                    expect(
                            helper,
                            scrapping(helper, owner, console).asked().isPresent(),
                            "the console's page should say the scrap is asked");
                    expectDone(
                            helper,
                            press(owner, console, HangarTerminal.CONFIRM_SCRAP, mole.getUUID()),
                            "the second click of a double click");
                    expect(helper, !mole.isRemoved(), "a double click scraps nothing");

                    Scrap.ageArming(player, HangarView.ARM_WINDOW_TICKS);
                    expectRefused(
                            helper,
                            press(owner, console, HangarTerminal.CONFIRM_SCRAP, mole.getUUID()),
                            "confirming after the window lapsed");
                    expect(helper, !mole.isRemoved(), "a lapsed ask scraps nothing");

                    expectDone(helper, scrap(helper, owner, console), "asking and then confirming");
                    expect(helper, mole.isRemoved(), "the confirmed scrap takes the wreck");
                    expect(
                            helper,
                            owner.player().getInventory().countItem(brick) == bricks,
                            "all %s bricks of the larger rack should be in the pack, it holds %s",
                            bricks,
                            owner.player().getInventory().countItem(brick));
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    /**
     * #2499: a question that is left takes its first press back, a restore does too, and the confirming press takes the
     * pod it names, whichever wreck the console would offer by itself.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aScrapTakesTheNamedWreckAndNothingThatWasTakenBack(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Two Wrecks");
                    BlockPos console = console(helper, owner);
                    PodEntity mine = take(helper, before, owner, console, "the Mole");
                    wreckAt(helper, mine, 5.5, 5.5);
                    PodEntity spare =
                            pod(helper, Optional.of(charterOf(helper, owner).id()), true);
                    spare.setPos(helper.absoluteVec(new Vec3(2.5, 2, 5.5)));
                    UUID player = owner.player().getUUID();
                    expect(
                            helper,
                            scrapping(helper, owner, console)
                                    .wreck()
                                    .right()
                                    .filter(offer -> offer.pod().equals(mine.getUUID()))
                                    .isPresent(),
                            "the console should offer the player's own Mole first");

                    ask(helper, owner, console, mine);
                    expectDone(
                            helper, act(owner.player(), console, HangarTerminal.CANCEL_SCRAP), "leaving the question");
                    expectRefused(
                            helper,
                            press(owner, console, HangarTerminal.CONFIRM_SCRAP, mine.getUUID()),
                            "confirming a scrap that was taken back");
                    expect(helper, !mine.isRemoved(), "a scrap that was taken back takes nothing");

                    ask(helper, owner, console, mine);
                    Wrecks.restore(mine, mine.maxHull());
                    mine.damageHull(mine.maxHull());
                    expectRefused(
                            helper,
                            press(owner, console, HangarTerminal.CONFIRM_SCRAP, mine.getUUID()),
                            "confirming a scrap asked before a restore");
                    told.add(new Told(owner, "scrap_not_asked", "a restore takes the ask back"));
                    expect(helper, !mine.isRemoved(), "a restore in between takes the ask back");

                    ask(helper, owner, console, spare);
                    expectDone(
                            helper,
                            press(owner, console, HangarTerminal.CONFIRM_SCRAP, spare.getUUID()),
                            "confirming the other wreck");
                    expect(
                            helper,
                            spare.isRemoved() && !mine.isRemoved(),
                            "the named wreck is scrapped and the offered one stands");

                    expectDone(
                            helper,
                            press(helper, owner, console, HangarTerminal.WRITE_OFF),
                            "the write-off's first press");
                    expectDone(
                            helper,
                            act(owner.player(), console, HangarTerminal.CANCEL_WRITE_OFF),
                            "leaving the write-off");
                    WriteOff.ageArming(player, HangarView.CONFIRM_DELAY_TICKS);
                    expectDone(
                            helper,
                            press(helper, owner, console, HangarTerminal.CONFIRM_WRITE_OFF),
                            "a confirm with nothing asked, which only asks");
                    expect(helper, !mine.isRemoved(), "a write-off that was taken back takes nothing");
                    mine.discard();
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    /**
     * #2499: a scrap's good line stays on the console's page for a while. A first press takes it off whether it is
     * accepted or not, so a refusal never stands beside news that would read as its answer.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRefusedFirstPressTakesTheLastScrapsLineOffThePage(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Old News");
                    BlockPos console = console(helper, owner);
                    PodEntity mine = take(helper, before, owner, console, "the Mole");
                    wreckAt(helper, mine, 5.5, 5.5);
                    PodEntity spare =
                            pod(helper, Optional.of(charterOf(helper, owner).id()), true);
                    spare.setPos(helper.absoluteVec(new Vec3(2.5, 2, 5.5)));

                    ask(helper, owner, console, spare);
                    expectDone(
                            helper,
                            press(owner, console, HangarTerminal.CONFIRM_SCRAP, spare.getUUID()),
                            "scrapping the spare");
                    expect(helper, saysGoodNews(helper, owner, console), "the page should say the spare was scrapped");
                    Wrecks.restore(mine, mine.maxHull());
                    expectRefused(
                            helper,
                            press(owner, console, HangarTerminal.SCRAP_WRECK, mine.getUUID()),
                            "asking to scrap a pod restored since");
                    expect(helper, !saysGoodNews(helper, owner, console), "a refused scrap keeps no earlier news");

                    mine.damageHull(mine.maxHull());
                    expectDone(helper, scrap(helper, owner, console), "scrapping the Mole");
                    expect(helper, saysGoodNews(helper, owner, console), "the page should say the Mole was scrapped");
                    expectRefused(
                            helper,
                            press(owner, console, HangarTerminal.WRITE_OFF, mine.getUUID()),
                            "writing off a pod that is gone");
                    expect(helper, !saysGoodNews(helper, owner, console), "a refused write-off keeps no earlier news");
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    private static boolean saysGoodNews(GameTestHelper helper, MockPlayer mock, BlockPos console) {
        return TerminalNotices.collect(
                        server(helper),
                        mock.player(),
                        Charters.readableCharterOf(server(helper), mock.player().getUUID()),
                        console)
                .stream()
                .anyMatch(TerminalNotices::isGood);
    }

    private static boolean crewPackOnOffer(GameTestHelper helper, MockPlayer mock, BlockPos console) {
        return scrapping(helper, mock, console)
                .wreck()
                .right()
                .filter(HangarView.Scrap::crewPack)
                .isPresent();
    }

    /** The first press on {@code wreck}, old enough to be confirmed. */
    private static void ask(GameTestHelper helper, MockPlayer mock, BlockPos console, PodEntity wreck) {
        expectDone(helper, press(mock, console, HangarTerminal.SCRAP_WRECK, wreck.getUUID()), "the asking press");
        Scrap.ageArming(mock.player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
    }

    /** #2431: a player who leaves the level or the server leaves no first press that a later question would confirm. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFirstPressIsForgottenWithThePlayerWhoLeaves(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Walks Off");
                    BlockPos console = console(helper, owner);
                    PodEntity mine = take(helper, before, owner, console, "the Mole");
                    wreckAt(helper, mine, 5.5, 5.5);
                    // Out of the console's level, and off the server, no page is left to take a first press back.
                    askBoth(helper, owner, console, mine);
                    ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL
                            .invoker()
                            .afterChangeLevel(owner.player(), helper.getLevel(), helper.getLevel());
                    expectNothingAsked(helper, owner, console, "a change of level");
                    askBoth(helper, owner, console, mine);
                    owner.leave();
                    expectNothingAsked(helper, owner, console, "leaving the server");
                    mine.discard();
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    private static void askBoth(GameTestHelper helper, MockPlayer mock, BlockPos console, PodEntity wreck) {
        ask(helper, mock, console, wreck);
        expectDone(helper, press(helper, mock, console, HangarTerminal.WRITE_OFF), "the write-off's first press");
        HangarView asked = viewOf(helper, mock, console);
        expect(
                helper,
                asked.asked().isPresent() && asked.scrap().asked().isPresent(),
                "both questions should be asked, got %s",
                asked);
    }

    private static void expectNothingAsked(GameTestHelper helper, MockPlayer mock, BlockPos console, String after) {
        HangarView left = viewOf(helper, mock, console);
        expect(
                helper,
                left.asked().isEmpty() && left.scrap().asked().isEmpty(),
                "%s should leave neither question asked, got %s",
                after,
                left);
    }

    /** #2499: between the ask and the answer the wreck may be restored or towed off: nothing is scrapped. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aWreckThatChangedSinceItWasAskedAboutIsNotScrapped(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Asks Twice");
                    BlockPos console = console(helper, owner);
                    PodEntity mole = take(helper, before, owner, console, "the Mole");
                    wreckAt(helper, mole, 5.5, 5.5);

                    ask(helper, owner, console, mole);
                    Wrecks.restore(mole, mole.maxHull());
                    expectRefused(
                            helper,
                            press(owner, console, HangarTerminal.CONFIRM_SCRAP, mole.getUUID()),
                            "scrapping a wreck that was restored since");
                    told.add(new Told(owner, "scrap_restored", "the scrap of a restored wreck"));
                    expect(helper, !mole.isRemoved(), "a restored pod is not scrapped");

                    mole.damageHull(mole.maxHull());
                    ask(helper, owner, console, mole);
                    Vec3 lay = mole.position();
                    mole.setPos(lay.add(0, HangarTuning.DEFAULT.wreckRadius() * 4, 0));
                    expectRefused(
                            helper,
                            press(owner, console, HangarTerminal.CONFIRM_SCRAP, mole.getUUID()),
                            "scrapping a wreck that was towed off since");
                    told.add(new Told(owner, "scrap_moved", "the scrap of a wreck that is gone"));
                    expect(helper, !mole.isRemoved(), "a towed wreck is not scrapped");
                    mole.setPos(lay);
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void scrappingAWreckAtTheHangarFreesThePlaceAndGivesBackItsContents(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer owner = member(helper, "Scrapper");
                    BlockPos console = console(helper, owner);
                    deposit(helper, owner, RICH);
                    PodEntity mole = take(helper, before, owner, console, "the Mole");
                    PodComponents.install(
                            mole,
                            ComponentItems.mint(
                                    server,
                                    ComponentTrack.DRILL,
                                    2,
                                    charterOf(helper, owner).id()));
                    mole.cargo().tryAdd(mole, HoldReason.MINED, new ItemStack(OreRegistry.item(OreType.IRONIUM), 3));
                    bringHome(helper, mole);

                    expectRefused(helper, scrap(helper, owner, console), "scrapping a Mole that works");
                    expect(helper, !mole.isRemoved(), "a Mole that works is not scrapped");

                    mole.damageHull(mole.maxHull());
                    // What a strongbox kept through the wreck (#1878: it could not go home) goes to the scrapper.
                    mole.setAttached(
                            PodStrongbox.STATE,
                            Versioned.of(PodStrongbox.EMPTY.with(2, new ItemStack(Items.EMERALD, 2))));
                    long before$ = balance(helper, owner);
                    RecordsData records = RecordsData.get(helper.getLevel().getServer());
                    CharterId scrapper = charterOf(helper, owner).id();
                    int salvaged = records.tally(scrapper).salvaged();
                    expectDone(helper, scrap(helper, owner, console), "scrapping the wreck");
                    // #2482: the console stays open over the action bar, so its page carries the line.
                    expect(
                            helper,
                            TerminalNotices.collect(
                                            helper.getLevel().getServer(),
                                            owner.player(),
                                            Charters.readableCharterOf(
                                                    helper.getLevel().getServer(),
                                                    owner.player().getUUID()),
                                            console)
                                    .stream()
                                    .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                                            && contents.getKey().equals("screen.deepcharter.hangar.scrap.done")),
                            "the console's page should say what was scrapped");
                    expect(
                            helper,
                            records.tally(scrapper).salvaged() == salvaged + 1,
                            "the records board counts a scrapped wreck");
                    expect(
                            helper,
                            mole.isRemoved()
                                    && data(helper)
                                            .slotOf(owner.player().getUUID())
                                            .isEmpty(),
                            "the wreck is gone and the place is free");
                    expect(helper, balance(helper, owner) == before$, "scrapping costs nothing");
                    expect(
                            helper,
                            count(owner.player(), OreRegistry.item(OreType.IRONIUM)) == 3,
                            "the hold's ore is in the owner's pack");
                    expect(
                            helper,
                            count(owner.player(), Items.EMERALD) == 2,
                            "what the strongbox kept is not in the scrapper's pack");
                    List<ItemEntity> drops = helper.getLevel()
                            .getEntitiesOfClass(
                                    ItemEntity.class, new AABB(console).inflate(HangarTuning.DEFAULT.wreckRadius()));
                    ItemStack drill = drops.stream()
                            .map(ItemEntity::getItem)
                            .filter(stack -> ComponentItems.trackOf(stack).equals(Optional.of(ComponentTrack.DRILL)))
                            .findFirst()
                            .orElseThrow(() -> failure(helper, "the fitted drill dropped as an item"))
                            .copy();
                    // #2482: one drop for each fitted track, none for a stock part, and none of them despawns.
                    List<ItemEntity> parts = drops.stream()
                            .filter(drop ->
                                    ComponentItems.trackOf(drop.getItem()).isPresent())
                            .toList();
                    expect(helper, parts.size() == 1, "a Mole with only a drill should drop one part, got %s", drops);
                    expect(helper, parts.getFirst().getAge() < 0, "a scrapped part does not despawn");
                    drops.forEach(ItemEntity::discard);
                    long funds = balance(helper, owner);
                    int carried = biofuel(owner);
                    PodEntity next = take(helper, before, owner, console, "a new Mole after the scrap");
                    expect(
                            helper,
                            funds - balance(helper, owner) == HangarPrices.newMole(0)
                                    && HangarPrices.newMole(0)
                                            >= HangarTuning.DEFAULT
                                                    .restoreCost(Chassis.MOLE)
                                                    .money(),
                            "a Mole after a scrap costs at least a restore, %s was taken",
                            funds - balance(helper, owner));
                    expectNoSpareFuel(helper, next, owner, carried, "a bought Mole");
                    // #2482: what the scrap dropped goes on the next pod of the charter it is stamped for.
                    PartLabel stamped = ComponentItems.labelOf(drill).orElseThrow();
                    owner.player().setItemInHand(InteractionHand.MAIN_HAND, drill);
                    UseEntity.on(owner.player(), next.level(), InteractionHand.MAIN_HAND, next);
                    expect(
                            helper,
                            PodComponents.partOf(next, ComponentTrack.DRILL).equals(Optional.of(stamped))
                                    && owner.player().getMainHandItem().isEmpty(),
                            "the scrapped drill fits the next Mole, got %s",
                            PodComponents.partOf(next, ComponentTrack.DRILL));
                    next.discard();
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aWriteOffDestroysTheWreckAtOnceForDebtAndBringsABareMole(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer owner = member(helper, "Writer");
                    BlockPos console = console(helper, owner);
                    long cost = HangarPrices.writeOff(0);
                    deposit(helper, owner, RICH);
                    expectRefused(
                            helper,
                            press(helper, owner, console, HangarTerminal.WRITE_OFF),
                            "a write-off with no Mole");
                    PodEntity mole = take(helper, before, owner, console, "the Mole");
                    mole.cargo().tryAdd(mole, HoldReason.MINED, new ItemStack(OreRegistry.item(OreType.IRONIUM), 3));
                    PodComponents.install(
                            mole,
                            ComponentItems.mint(
                                    server,
                                    ComponentTrack.DRILL,
                                    2,
                                    charterOf(helper, owner).id()));
                    expectRefused(
                            helper,
                            press(helper, owner, console, HangarTerminal.WRITE_OFF),
                            "a write-off of a Mole that works");
                    long funds = balance(helper, owner);
                    expect(helper, charterOf(helper, owner).debt() == 0, "a refusal costs nothing");

                    bringHome(helper, mole);
                    mole.damageHull(mole.maxHull());
                    expectDone(
                            helper,
                            press(helper, owner, console, HangarTerminal.WRITE_OFF),
                            "the first press, which only arms it");
                    expect(
                            helper,
                            armedOnly(helper, owner, console, funds) && !mole.isRemoved(),
                            "the first press takes nothing and destroys nothing");

                    // #1878: a strongbox that kept something through the wreck sends it home before the wreck goes.
                    mole.setAttached(
                            PodStrongbox.STATE,
                            Versioned.of(PodStrongbox.EMPTY.with(0, new ItemStack(Items.EMERALD, 3))));
                    WriteOff.ageArming(owner.player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
                    int carried = biofuel(owner);
                    expectDone(
                            helper,
                            press(helper, owner, console, HangarTerminal.CONFIRM_WRITE_OFF),
                            "writing off the wreck");
                    expect(
                            helper,
                            balance(helper, owner) == funds
                                    && charterOf(helper, owner).debt() == cost,
                            "the write-off is $%s of debt and takes no cash: %s",
                            cost,
                            charterOf(helper, owner));
                    List<PodEntity> arrived = madeSince(helper, before).stream()
                            .filter(made -> made != mole && !made.isRemoved())
                            .toList();
                    expect(helper, arrived.size() == 1, "a bare Mole should arrive at once, got %s", arrived);
                    PodEntity next = arrived.getFirst();
                    expect(
                            helper,
                            mole.isRemoved()
                                    && data(helper)
                                            .slotOf(owner.player().getUUID())
                                            .map(HangarData.Slot::pod)
                                            .equals(Optional.of(next.getUUID())),
                            "the wreck is gone and the new Mole holds the place");
                    expect(
                            helper,
                            !Wrecks.isWreck(next)
                                    && PodComponents.partOf(next, ComponentTrack.DRILL)
                                            .isEmpty()
                                    && next.cargo().count(OreType.IRONIUM) == 0
                                    && next.fuel() == PodTuning.DEFAULT.shell().fullFuel(),
                            "the new Mole is whole, bare and fuelled");
                    expectNoSpareFuel(helper, next, owner, carried, "a write-off's Mole");
                    expect(
                            helper,
                            helper.getLevel()
                                    .getEntitiesOfClass(
                                            ItemEntity.class,
                                            mole.getBoundingBox().inflate(4))
                                    .isEmpty(),
                            "a write-off destroys the parts and the cargo: nothing drops");
                    // The owner is told in chat, a tick or so later; checked before finish's own check, a tick on.
                    helper.runAfterDelay(
                            MESSAGE_TICKS - 1,
                            () -> expect(
                                    helper,
                                    owner.chatMessages().stream()
                                            .anyMatch(message -> message.getContents()
                                                            instanceof TranslatableContents contents
                                                    && contents.getKey().equals("deepcharter.find_set.strongbox_home")
                                                    && contents.getArgs()[1].equals(1)),
                                    "the written-off wreck's strongbox did not go home: the owner was told %s",
                                    owner.chatMessages()));
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aWriteOffOfAWreckThatIsNotLoadedCondemnsIt(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Far Writer");
                    BlockPos console = console(helper, owner);
                    PodEntity mole = take(helper, before, owner, console, "the Mole");
                    mole.damageHull(mole.maxHull());
                    // The wreck is out of the world, as in a chunk nobody has loaded.
                    mole.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    UUID pod = mole.getUUID();
                    fileWriteOff(helper, owner, console);
                    expect(
                            helper,
                            data(helper).slotHolding(pod).isEmpty()
                                    && data(helper)
                                            .slotOf(owner.player().getUUID())
                                            .isPresent()
                                    && data(helper).state().condemned().contains(pod),
                            "the new Mole holds the place and the wreck is condemned until it loads");
                    // It loads again (a stand-in for the chunk loading): it is destroyed and forgotten.
                    PodEntity back =
                            TestEntities.create(PodRegistry.POD, helper.getLevel(), EntitySpawnReason.TRIGGERED);
                    back.setUUID(pod);
                    back.setPos(helper.absoluteVec(new Vec3(5.5, 2, 5.5)));
                    helper.getLevel().addFreshEntity(back);
                    if (!back.isRemoved()) {
                        ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(back, helper.getLevel());
                    }
                    expect(
                            helper,
                            back.isRemoved() && data(helper).state().condemned().isEmpty(),
                            "the condemned wreck is destroyed when it loads");
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aWorldSavedBeforeTheOneMoleRuleLoadsAndGivesItsFoundingMoleToTheDirector(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    MinecraftServer server = server(helper);
                    Hangar.onBuilt(server, Colony.placed(server).orElseThrow());
                    PodEntity derelict = HangarPods.derelict(server).orElseThrow();
                    MockPlayer director = member(helper, "Old Director");
                    CharterId charter = charterOf(helper, director).id();

                    // The saved form of an older world: the founding Mole is repaired, and no field names a place.
                    CompoundTag saved = ((CompoundTag) HangarData.CODEC
                                    .encodeStart(NbtOps.INSTANCE, HangarData.get(server))
                                    .getOrThrow())
                            .copy();
                    saved.putBoolean("founded", true);
                    saved.put(
                            "founder",
                            CharterId.CODEC
                                    .encodeStart(NbtOps.INSTANCE, charter)
                                    .getOrThrow());
                    saved.putInt("version", 1);
                    saved.remove("moles");
                    saved.remove("condemned_wrecks");
                    saved.remove("legacy_founding_place");
                    HangarData old =
                            HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
                    expect(
                            helper,
                            old.isReadable()
                                    && old.state().moles().isEmpty()
                                    && old.state().condemned().isEmpty(),
                            "version 1 data, without the new fields, reads as no places and nothing condemned");
                    WorldData.replace(server, HangarData.TYPE, old);

                    ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(derelict, helper.getLevel());
                    expect(
                            helper,
                            data(helper)
                                    .slotOf(director.player().getUUID())
                                    .map(HangarData.Slot::pod)
                                    .equals(Optional.of(derelict.getUUID())),
                            "the founding Mole of an older world is given to the founding charter's Director when it loads");
                    ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(derelict, helper.getLevel());
                    expect(helper, data(helper).state().moles().size() == 1, "loading it again gives no second place");
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    /** Makes {@code crew} a member of the charter of {@code director}, so the two share a charter and an account. */
    static void joinCharter(GameTestHelper helper, MockPlayer director, MockPlayer crew) {
        CharterId charter = charterOf(helper, director).id();
        expect(
                helper,
                Charters.apply(server(helper), crew.player().getUUID(), charter).isEmpty(),
                "applying");
        expect(
                helper,
                Charters.approve(
                                server(helper),
                                director.player().getUUID(),
                                crew.player().getUUID())
                        .isEmpty(),
                "approving");
    }

    private static void wreckAt(GameTestHelper helper, PodEntity pod, double x, double z) {
        pod.setPos(helper.absoluteVec(new Vec3(x, 2, z)));
        pod.damageHull(pod.maxHull());
    }

    private static MockPlayer crewOf(GameTestHelper helper, MockPlayer director, BlockPos console, String name) {
        MockPlayer crew = MockPlayers.join(helper, name);
        crew.player().setGameMode(GameType.SURVIVAL);
        stand(helper, crew, console);
        joinCharter(helper, director, crew);
        return crew;
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aCharterMateCannotScrapAWreckThatHoldsAnotherMembersPlaceButTheDirectorCan(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer director = member(helper, "Scrap Director");
                    BlockPos console = console(helper, director);
                    deposit(helper, director, RICH);
                    MockPlayer crew = crewOf(helper, director, console, "Scrap Crew");
                    PodEntity directors = take(helper, before, director, console, "the Director's Mole");
                    wreckAt(helper, directors, 3.5, 3.5);

                    expectRefused(
                            helper, scrap(helper, crew, console), "a charter-mate scrapping the Director's wreck");
                    told.add(new Told(crew, "not_your_place", "the charter-mate's scrap"));
                    expect(
                            helper,
                            !directors.isRemoved()
                                    && data(helper)
                                            .slotOf(director.player().getUUID())
                                            .isPresent(),
                            "the refused scrap leaves the wreck and the place");

                    PodEntity crews = take(helper, before, crew, console, "the crew member's Mole");
                    wreckAt(helper, crews, 7.5, 7.5);
                    // Both wrecks lie in reach and the Director's is nearer: the crew member's scrap takes their own.
                    expectDone(helper, scrap(helper, crew, console), "scrapping one's own");
                    expect(
                            helper,
                            crews.isRemoved()
                                    && !directors.isRemoved()
                                    && data(helper)
                                            .slotOf(crew.player().getUUID())
                                            .isEmpty(),
                            "the caller's own wreck is chosen when a charter-mate's is nearer");

                    // The Director may scrap a member's wreck as a fallback.
                    PodEntity crews2 = take(helper, before, crew, console, "the crew member's second Mole");
                    wreckAt(helper, crews2, 7.5, 7.5);
                    directors.setPos(helper.absoluteVec(new Vec3(5.5, 2, 5.5)));
                    Wrecks.restore(directors, directors.maxHull());
                    expect(helper, !Wrecks.isWreck(directors), "the Director's Mole works again");
                    stash(crews2, crew.player().getUUID(), new ItemStack(Items.DIAMOND, 2));
                    expect(
                            helper,
                            crewPackOnOffer(helper, director, console) && !crewPackOnOffer(helper, crew, console),
                            "the page should speak of a crew pack to the Director, and not to the pilot whose it is");
                    expectDone(helper, scrap(helper, director, console), "the Director scrapping a member's wreck");
                    expect(helper, crews2.isRemoved(), "the Director scrapped the member's wreck");
                    directors.discard();
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aNearerWreckNobodyOwnsDoesNotBlockScrappingYourOwn(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Unowned Neighbour");
                    BlockPos console = console(helper, owner);
                    deposit(helper, owner, RICH);
                    PodEntity unowned = pod(helper, Optional.empty(), true);
                    unowned.setPos(helper.absoluteVec(new Vec3(2.5, 2, 3.5)));
                    PodEntity mine = take(helper, before, owner, console, "the Mole");
                    wreckAt(helper, mine, 7.5, 7.5);
                    expectDone(helper, scrap(helper, owner, console), "scrapping one's own");
                    expect(
                            helper,
                            mine.isRemoved() && !unowned.isRemoved(),
                            "the wreck nobody owns is left, and the owned one is scrapped");
                    expectRefused(helper, scrap(helper, owner, console), "scrapping only a wreck nobody owns");
                    told.add(new Told(owner, "no_scrappable_wreck", "scrapping an unowned wreck"));
                    unowned.discard();
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    static void stash(PodEntity pod, UUID pilot, ItemStack stack) {
        Versioned.modifyOrThrow(pod, WreckRegistry.PACK, pack -> {
            List<WreckPack.Entry> entries = new ArrayList<>(pack.entries());
            entries.add(new WreckPack.Entry(pilot, stack));
            return new WreckPack(entries);
        });
    }

    private static int packed(PodEntity pod, Item item) {
        return Versioned.readable(pod, WreckRegistry.PACK).orElseThrow().entries().stream()
                .filter(entry -> entry.stack().is(item))
                .mapToInt(entry -> entry.stack().getCount())
                .sum();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aDyingPilotsPackStaysInTheWreckForThemAndANobodyHomeRestoreOrScrapWaits(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer director = member(helper, "Pack Director");
                    BlockPos console = console(helper, director);
                    deposit(helper, director, RICH);
                    MockPlayer pilot = crewOf(helper, director, console, "Pack Pilot");
                    MockPlayer mate = director;
                    MockPlayer stranger = member(helper, "Pack Stranger");
                    stand(helper, stranger, console);
                    PodEntity mole = take(helper, before, pilot, console, "the Mole");
                    bringHome(helper, mole);
                    pilot.player().getInventory().add(new ItemStack(Items.DIAMOND, 5));
                    expect(helper, pilot.player().startRiding(mole, true, false), "the pilot boards their Mole");

                    mole.damageHull(mole.maxHull());
                    expect(helper, Wrecks.isWreck(mole), "the Mole is a wreck");
                    WreckPack saved =
                            Versioned.readable(mole, WreckRegistry.PACK).orElseThrow();
                    expect(
                            helper,
                            saved.entries().stream()
                                            .allMatch(entry -> entry.pilot()
                                                    .equals(pilot.player().getUUID()))
                                    && packed(mole, Items.DIAMOND) == 5,
                            "the wreck holds the pilot's 5 diamonds, under the pilot's name");
                    expect(
                            helper,
                            count(pilot.player(), Items.DIAMOND) == 0
                                    && helper.getLevel()
                                            .getEntitiesOfClass(
                                                    ItemEntity.class,
                                                    mole.getBoundingBox().inflate(8))
                                            .isEmpty(),
                            "the crew die with empty hands and nothing drops where they fell");

                    Wrecks.salvage(stranger.player(), mole);
                    Wrecks.salvage(mate.player(), mole);
                    expect(
                            helper,
                            count(stranger.player(), Items.DIAMOND) == 0
                                    && count(mate.player(), Items.DIAMOND) == 0
                                    && packed(mole, Items.DIAMOND) == 5,
                            "no one else salvaging the wreck takes the pilot's pack");

                    // The pilot is dead and so is the Mole's owner (the same player): the pack has no one to go to.
                    expectRefused(
                            helper,
                            act(mate.player(), console, HangarTerminal.RESTORE_WRECK),
                            "a charter-mate restoring a wreck whose pilot is away");
                    told.add(new Told(mate, "pack_owner_away", "the restore that waits"));
                    expect(
                            helper,
                            Wrecks.isWreck(mole) && packed(mole, Items.DIAMOND) == 5,
                            "the refused restore leaves the wreck and its pack");

                    // The Director's scrap waits too: the pack stays in the wreck, and the place stays held.
                    expectRefused(
                            helper,
                            scrap(helper, mate, console),
                            "the Director scrapping the wreck of an absent pilot");
                    told.add(new Told(mate, "pack_owner_away", "the scrap that waits"));
                    expect(
                            helper,
                            !mole.isRemoved()
                                    && packed(mole, Items.DIAMOND) == 5
                                    && data(helper).slotHolding(mole.getUUID()).isPresent()
                                    && helper.getLevel()
                                            .getEntitiesOfClass(
                                                    ItemEntity.class,
                                                    mole.getBoundingBox().inflate(8))
                                            .isEmpty(),
                            "the refused scrap leaves the wreck, its pack and the place, and drops nothing");
                    mole.discard();
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aRestoreGivesEachPlayerTheirOwnStacksAndTheHolderThoseOfAnAbsentPilot(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer holder = member(helper, "Pack Holder");
                    BlockPos console = console(helper, holder);
                    deposit(helper, holder, RICH);
                    MockPlayer pilot = crewOf(helper, holder, console, "Pack Rider");
                    MockPlayer restorer = crewOf(helper, holder, console, "Pack Restorer");
                    PodEntity mole = take(helper, before, holder, console, "the holder's Mole");
                    bringHome(helper, mole);
                    stash(mole, pilot.player().getUUID(), new ItemStack(Items.DIAMOND, 3));
                    stash(mole, holder.player().getUUID(), new ItemStack(Items.EMERALD, 2));
                    stash(mole, UUID.randomUUID(), new ItemStack(Items.COAL, 4));
                    mole.damageHull(mole.maxHull());

                    Wrecks.salvage(pilot.player(), mole);
                    expect(
                            helper,
                            count(pilot.player(), Items.DIAMOND) == 3 && packed(mole, Items.DIAMOND) == 0,
                            "a salvage gives a player their own stacks");
                    stash(mole, pilot.player().getUUID(), new ItemStack(Items.DIAMOND, 3));

                    expectDone(helper, act(restorer.player(), console, HangarTerminal.RESTORE_WRECK), "restoring");
                    expect(
                            helper,
                            count(pilot.player(), Items.DIAMOND) == 6
                                    && count(holder.player(), Items.EMERALD) == 2
                                    && count(holder.player(), Items.COAL) == 4
                                    && count(restorer.player(), Items.DIAMOND) == 0
                                    && count(restorer.player(), Items.EMERALD) == 0
                                    && count(restorer.player(), Items.COAL) == 0,
                            "each stack goes to its pilot, a gone pilot's to the holder, and none to the restorer");
                    expect(
                            helper,
                            Versioned.readable(mole, WreckRegistry.PACK)
                                    .orElseThrow()
                                    .entries()
                                    .isEmpty(),
                            "the restored Mole holds no pack");
                    mole.discard();
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void anUnreadableWreckPackIsKeptAndNeverDestroyed(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer pilot = member(helper, "Unreadable Pilot");
                    BlockPos console = console(helper, pilot);
                    deposit(helper, pilot, RICH);
                    PodEntity mole = take(helper, before, pilot, console, "the Mole");
                    bringHome(helper, mole);
                    CompoundTag raw = new CompoundTag();
                    raw.putString("future", "pack");
                    mole.setAttached(WreckRegistry.PACK, new Versioned.Unreadable<>(raw));
                    pilot.player().getInventory().add(new ItemStack(Items.DIAMOND, 5));
                    expect(helper, pilot.player().startRiding(mole, true, false), "the pilot boards");

                    mole.damageHull(mole.maxHull());
                    expect(
                            helper,
                            mole.getAttached(WreckRegistry.PACK) instanceof Versioned.Unreadable<WreckPack> kept
                                    && kept.raw().equals(raw),
                            "the unreadable saved pack is written back as it was read");
                    expect(
                            helper,
                            count(pilot.player(), Items.DIAMOND) == 0
                                    && helper
                                            .getLevel()
                                            .getEntitiesOfClass(
                                                    ItemEntity.class,
                                                    mole.getBoundingBox().inflate(8))
                                            .stream()
                                            .anyMatch(drop -> drop.getItem().is(Items.DIAMOND)),
                            "the pilot's pack drops as it did before, since nothing may be written over the saved one");
                    helper.getLevel()
                            .getEntitiesOfClass(
                                    ItemEntity.class, mole.getBoundingBox().inflate(8))
                            .forEach(ItemEntity::discard);
                    MockPlayer other = crewOf(helper, pilot, console, "Unreadable Mate");
                    Wrecks.salvage(other.player(), mole);
                    expect(
                            helper,
                            Wrecks.returnPack(
                                                    server(helper),
                                                    mole,
                                                    Optional.of(other.player().getUUID()))
                                            .isEmpty()
                                    && mole.getAttached(WreckRegistry.PACK) instanceof Versioned.Unreadable<WreckPack>,
                            "salvage and return leave an unreadable pack alone and do not throw");
                    mole.discard();
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aScrapRefusesAWreckWhosePackItCannotReadAndThePackSurvives(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Unreadable Scrapper");
                    BlockPos console = console(helper, owner);
                    deposit(helper, owner, RICH);
                    PodEntity mole = take(helper, before, owner, console, "the Mole");
                    bringHome(helper, mole);
                    mole.damageHull(mole.maxHull());
                    // A hopper and rack saved by a later build are refused the same way.
                    Runnable mend = WreckStore.LINING.spoil(helper, mole);
                    expectRefused(
                            helper, scrap(helper, owner, console), "scrapping a wreck whose hopper cannot be read");
                    told.add(new Told(owner, "wreck_unreadable", "the scrap of an unreadable hopper"));
                    expect(
                            helper,
                            !mole.isRemoved() && WreckStore.LINING.keptUnread(mole),
                            "the refused scrap leaves the wreck and its hopper as it was read");
                    mend.run();
                    // Only a downgrade makes this: a pack saved by a later build, which this one cannot read.
                    CompoundTag raw = new CompoundTag();
                    raw.putString("future", "pack");
                    mole.setAttached(WreckRegistry.PACK, new Versioned.Unreadable<>(raw));

                    expectRefused(helper, scrap(helper, owner, console), "scrapping a wreck whose pack cannot be read");
                    told.add(new Told(owner, "wreck_unreadable", "the scrap of an unreadable pack"));
                    expect(
                            helper,
                            !mole.isRemoved()
                                    && mole.getAttached(WreckRegistry.PACK)
                                            instanceof Versioned.Unreadable<WreckPack> kept
                                    && kept.raw().equals(raw)
                                    && data(helper).slotHolding(mole.getUUID()).isPresent(),
                            "the refused scrap leaves the wreck, its unreadable pack as it was read, and the place");
                    mole.discard();
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    /** What a write-off ends with the wreck (#2118): each is spoiled as a downgrade leaves it, then mended. */
    private enum WreckStore {
        HOLD,
        STRONGBOX,
        LINING,
        PACK;

        /**
         * Leaves this store as a world saved by a later build leaves it, of a version this one cannot read; returns
         * what makes it readable again, as the later build back would.
         */
        Runnable spoil(GameTestHelper helper, PodEntity pod) {
            return switch (this) {
                case HOLD -> {
                    CompoundTag readable = saved(helper, pod);
                    CompoundTag future = readable.copy();
                    future.putInt("cargo_version", UnreadableChecks.FUTURE_VERSION);
                    loadCargo(helper, pod, future);
                    yield () -> loadCargo(helper, pod, readable);
                }
                case STRONGBOX -> spoilAttachment(pod, PodStrongbox.STATE);
                case LINING -> spoilAttachment(pod, PodLining.STATE);
                case PACK -> spoilAttachment(pod, WreckRegistry.PACK);
            };
        }

        /** True while this store still holds the later build's data, unread and unchanged. */
        boolean keptUnread(PodEntity pod) {
            return switch (this) {
                case HOLD -> !pod.cargo().isReadable();
                case STRONGBOX -> keptUnread(pod, PodStrongbox.STATE);
                case LINING -> keptUnread(pod, PodLining.STATE);
                case PACK -> keptUnread(pod, WreckRegistry.PACK);
            };
        }

        private static <T> Runnable spoilAttachment(PodEntity pod, AttachmentType<Versioned<T>> type) {
            Versioned<T> readable = pod.getAttachedOrCreate(type);
            UnreadableChecks.makeUnreadable(pod, type);
            return () -> pod.setAttached(type, readable);
        }

        private static <T> boolean keptUnread(PodEntity pod, AttachmentType<Versioned<T>> type) {
            return pod.getAttached(type) instanceof Versioned.Unreadable<T> kept
                    && kept.raw().equals(UnreadableChecks.futureData());
        }

        private static CompoundTag saved(GameTestHelper helper, PodEntity pod) {
            TagValueOutput output = TagValueOutput.createWithContext(
                    ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
            pod.saveWithoutId(output);
            return output.buildResult();
        }

        private static void loadCargo(GameTestHelper helper, PodEntity pod, CompoundTag tag) {
            pod.cargo()
                    .load(
                            TagValueInput.create(
                                    ProblemReporter.DISCARDING,
                                    helper.getLevel().registryAccess(),
                                    tag),
                            pod);
        }
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aWriteOffIsRefusedBeforeItsChargeForAWreckWithAStoreItCannotRead(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Unreadable Writer");
                    BlockPos console = console(helper, owner);
                    deposit(helper, owner, RICH);
                    PodEntity mole = take(helper, before, owner, console, "the Mole");
                    mole.damageHull(mole.maxHull());
                    long funds = balance(helper, owner);
                    bringHome(helper, mole);
                    for (WreckStore store : WreckStore.values()) {
                        Runnable mend = store.spoil(helper, mole);
                        String what = "a write-off of a wreck whose " + store + " cannot be read";
                        expectRefused(helper, press(helper, owner, console, HangarTerminal.WRITE_OFF), what);
                        told.add(new Told(owner, "wreck_unreadable", what));
                        expect(
                                helper,
                                HangarViews.ticksLeft(viewOf(helper, owner, console)) == 0
                                        && balance(helper, owner) == funds
                                        && !writtenOff(helper, owner)
                                        && store.keptUnread(mole),
                                "%s arms nothing, charges nothing, destroys nothing and leaves the %s as it was read",
                                what,
                                store);
                        mend.run();
                    }

                    // Armed while readable, then unreadable before the confirming press: the press is refused too.
                    expectDone(helper, press(helper, owner, console, HangarTerminal.WRITE_OFF), "the arming press");
                    Runnable mend = WreckStore.PACK.spoil(helper, mole);
                    WriteOff.ageArming(owner.player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
                    expectRefused(
                            helper,
                            press(helper, owner, console, HangarTerminal.CONFIRM_WRITE_OFF),
                            "a confirming press on a wreck whose pack turned unreadable");
                    expect(
                            helper,
                            !writtenOff(helper, owner) && !mole.isRemoved(),
                            "the refused confirming press charges and destroys nothing");
                    mend.run();

                    // Readable again, it goes as before: the arming press still holds, so one more press writes it off.
                    WriteOff.ageArming(owner.player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
                    expectDone(
                            helper,
                            press(helper, owner, console, HangarTerminal.CONFIRM_WRITE_OFF),
                            "the confirming press");
                    expect(
                            helper,
                            writtenOff(helper, owner) && mole.isRemoved(),
                            "a readable wreck is still written off");
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aCondemnedWreckThatLoadsWithAStoreItCannotReadIsKept(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Far Downgraded Writer");
                    BlockPos console = console(helper, owner);
                    deposit(helper, owner, RICH);
                    PodEntity mole = take(helper, before, owner, console, "the Mole");
                    mole.damageHull(mole.maxHull());
                    // Saved by a later build and not loaded: the console cannot read a wreck it does not see, so the
                    // write-off goes through, and the build that reads the wreck finishes it.
                    WreckStore.PACK.spoil(helper, mole);
                    mole.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    fileWriteOff(helper, owner, console);
                    UUID pod = mole.getUUID();
                    expect(
                            helper,
                            writtenOff(helper, owner)
                                    && data(helper).state().condemned().contains(pod),
                            "a wreck that is not loaded is written off and condemned, readable or not");

                    // It loads again (a stand-in for the chunk loading) with a store saved by a later build.
                    PodEntity back =
                            TestEntities.create(PodRegistry.POD, helper.getLevel(), EntitySpawnReason.TRIGGERED);
                    back.setUUID(pod);
                    back.setHull(0f);
                    back.setPos(helper.absoluteVec(new Vec3(5.5, 2, 5.5)));
                    back.cargo().tryAdd(back, HoldReason.MINED, new ItemStack(OreRegistry.item(OreType.IRONIUM), 3));
                    LogCapture log = LogCapture.start(pod.toString());
                    boolean added = false;
                    for (WreckStore store : WreckStore.values()) {
                        Runnable mend = store.spoil(helper, back);
                        if (!added) {
                            helper.getLevel().addFreshEntity(back);
                            added = true;
                        } else {
                            ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(back, helper.getLevel());
                        }
                        expect(
                                helper,
                                !back.isRemoved()
                                        && store.keptUnread(back)
                                        && data(helper).state().condemned().contains(pod)
                                        && PodTowing.refusal(tower(helper), back)
                                                .isPresent(),
                                "a condemned wreck that loads with its %s unreadable is kept and cannot be towed, the %s as it was read,"
                                        + " and stays condemned",
                                store,
                                store);
                        expectRefused(
                                helper,
                                act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                                "restoring a written-off wreck");
                        Wrecks.salvage(owner.player(), back);
                        mend.run();
                        expect(helper, back.cargo().count(OreType.IRONIUM) == 3, "nothing is salvaged from it");
                    }
                    expect(
                            helper,
                            log.warnings().size() == WreckStore.values().length,
                            "each load of the kept wreck is logged: %s",
                            log.warnings());

                    ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(back, helper.getLevel());
                    expect(
                            helper,
                            back.isRemoved()
                                    && !data(helper).state().condemned().contains(pod),
                            "once it loads readable, the condemned wreck is destroyed and forgotten");
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    /** A working pod beside a wreck at the floor's middle, to try a cable from. */
    private static PodEntity tower(GameTestHelper helper) {
        return helper.spawn(PodRegistry.POD, new Vec3(3.5, 2, 5.5));
    }

    private static HangarView viewOf(GameTestHelper helper, MockPlayer owner, BlockPos console) {
        return HangarTerminal.view(server(helper), owner.player(), Optional.of(charterOf(helper, owner)), console);
    }

    private static boolean writtenOff(GameTestHelper helper, MockPlayer owner) {
        return charterOf(helper, owner).debt() == HangarPrices.writeOff(0);
    }

    /** True when the console shows the player's write-off armed while nothing is charged. */
    private static boolean armedOnly(GameTestHelper helper, MockPlayer owner, BlockPos console, long funds) {
        return HangarViews.ticksLeft(viewOf(helper, owner, console)) > 0
                && balance(helper, owner) == funds
                && charterOf(helper, owner).debt() == 0;
    }

    /** Each guard on the write-off's $2,000 charge (#1697). */
    @GameTest(maxTicks = MAX_TICKS)
    public void eachWreckNeedsItsOwnTwoWriteOffPressesInsideTheWindow(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Arming Owner");
                    BlockPos console = console(helper, owner);
                    deposit(helper, owner, RICH);
                    PodEntity first = take(helper, before, owner, console, "the first Mole");
                    bringHome(helper, first);
                    first.damageHull(first.maxHull());

                    long funds = balance(helper, owner);
                    expectDone(helper, press(helper, owner, console, HangarTerminal.WRITE_OFF), "the first press");
                    expect(helper, armedOnly(helper, owner, console, funds), "one press arms and charges nothing");

                    // HangarTerminal.disarm: a restore forgets the press, so the same pod wrecked again needs two.
                    expectDone(helper, act(owner.player(), console, HangarTerminal.RESTORE_WRECK), "the restore");
                    expect(helper, !Wrecks.isWreck(first), "the restored Mole works");
                    first.damageHull(first.maxHull());
                    funds = balance(helper, owner);
                    expectDone(
                            helper,
                            press(helper, owner, console, HangarTerminal.WRITE_OFF),
                            "a press on the same pod wrecked again inside the window");
                    expect(
                            helper,
                            armedOnly(helper, owner, console, funds),
                            "after a restore and a new wreck, a single press arms again instead of writing off");

                    // The window: a press after it lapses arms again, with the game time set past it for this press.
                    ServerLevel overworld = server(helper).overworld();
                    int left = HangarViews.ticksLeft(viewOf(helper, owner, console));
                    TestClocks.atGameTime(
                            overworld,
                            overworld.getGameTime() + left + 1,
                            () -> expectDone(
                                    helper,
                                    press(helper, owner, console, HangarTerminal.WRITE_OFF),
                                    "a press after the window lapsed"));
                    expect(helper, armedOnly(helper, owner, console, funds), "a press after the window lapses re-arms");

                    // Armed(pod, at): a press armed for one wreck never files another, though the window is open.
                    expectDone(helper, scrap(helper, owner, console), "scrapping it");
                    PodEntity second = take(helper, before, owner, console, "the second Mole");
                    bringHome(helper, second);
                    second.damageHull(second.maxHull());
                    funds = balance(helper, owner);
                    expectDone(
                            helper,
                            press(helper, owner, console, HangarTerminal.WRITE_OFF),
                            "a press on a new wreck while the old one's press is armed");
                    expect(
                            helper,
                            armedOnly(helper, owner, console, funds),
                            "the press armed for the scrapped wreck does not write off the new one");
                    WriteOff.ageArming(owner.player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
                    expectDone(
                            helper,
                            press(helper, owner, console, HangarTerminal.CONFIRM_WRITE_OFF),
                            "the confirming press");
                    expect(
                            helper,
                            writtenOff(helper, owner) && second.isRemoved(),
                            "the second press inside the window writes the wreck off");
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aWriteOffAnOlderBuildFiledTakesEffectWhenItsDataLoads(GameTestHelper helper) {
        UUID player = UUID.randomUUID();
        UUID pod = UUID.randomUUID();
        CharterId payer = CharterId.random();
        CompoundTag filed = new CompoundTag();
        filed.putLong("due", 4_242L);
        filed.putLong("paid", 2_000L);
        filed.store("payer", CharterId.CODEC, payer);

        HangarData paid = oldWriteOff(player, pod, 3, slot -> slot.put("write_off", filed));
        expect(
                helper,
                paid.slotOf(player).isEmpty() && paid.state().condemned().contains(pod) && paid.isDue(player),
                "a paid write-off frees the place, condemns the wreck and leaves the player due a Mole: %s",
                paid.state());
        expect(helper, paid.state().reissued().contains(player), "and that Mole is not their first: %s", paid.state());

        // The first build of the rule saved a bare due time, with no payer: the next Mole is free on any charter.
        HangarData bare = oldWriteOff(player, pod, 1, slot -> slot.putLong("write_off_due", 4_242L));
        expect(
                helper,
                bare.slotOf(player).isEmpty() && bare.state().condemned().contains(pod) && bare.isDue(player),
                "a bare due time frees the place and leaves the player due a Mole: %s",
                bare.state());
        helper.succeed();
    }

    /** A version 5 hangar, saved before reissues were recorded (#2230), loads with none, and keeps who had a Mole. */
    @GameTest
    public void aHangarSavedBeforeReissuesWereRecordedLoadsWithNone(GameTestHelper helper) {
        UUID player = UUID.randomUUID();
        CompoundTag saved = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, new HangarData())
                        .getOrThrow())
                .copy();
        saved.putInt("version", 5);
        saved.remove("reissued");
        ListTag issued = new ListTag();
        issued.add(UUIDUtil.CODEC.encodeStart(NbtOps.INSTANCE, player).getOrThrow());
        saved.put("issued", issued);
        HangarData loaded = HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        expect(
                helper,
                loaded.isReadable()
                        && loaded.state().reissued().isEmpty()
                        && !loaded.isDue(player)
                        && loaded.state().issued().equals(List.of(player)),
                "a version 5 hangar loads with no reissue and keeps its issues: %s",
                loaded.state());
        helper.succeed();
    }

    /** A hangar saved at {@code version} with one wrecked Mole, on which {@code writeOff} records the filing. */
    private static HangarData oldWriteOff(UUID player, UUID pod, int version, Consumer<CompoundTag> writeOff) {
        CompoundTag slot = new CompoundTag();
        slot.put("player", UUIDUtil.CODEC.encodeStart(NbtOps.INSTANCE, player).getOrThrow());
        slot.put("pod", UUIDUtil.CODEC.encodeStart(NbtOps.INSTANCE, pod).getOrThrow());
        slot.putBoolean("wrecked", true);
        writeOff.accept(slot);
        CompoundTag saved = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, new HangarData())
                        .getOrThrow())
                .copy();
        saved.putInt("version", version);
        ListTag moles = new ListTag();
        moles.add(slot);
        saved.put("moles", moles);
        return HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aMoleRemovedForGoodFreesItsPlaceAndAnOperatorCanFreeOne(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    MockPlayer owner = member(helper, "LostPilot");
                    BlockPos console = console(helper, owner);
                    PodEntity lost = take(helper, before, owner, console, "the Mole");
                    lost.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    expect(
                            helper,
                            data(helper).slotOf(owner.player().getUUID()).isPresent(),
                            "a Mole unloaded with its chunk keeps its place");
                    PodEntity killed = take(helper, before, member(helper, "Killed Pilot"), console, "another Mole");
                    killed.discard();
                    expect(
                            helper,
                            data(helper).slotHolding(killed.getUUID()).isEmpty(),
                            "a Mole discarded for good frees its place");

                    server.getCommands()
                            .performPrefixedCommand(
                                    server.createCommandSourceStack(), "deepcharter hangar release LostPilot");
                    expect(
                            helper,
                            data(helper).slotOf(owner.player().getUUID()).isEmpty(),
                            "the operator command frees the place");
                    int carried = biofuel(owner);
                    PodEntity released = take(helper, before, owner, console, "the released pilot's next Mole");
                    expectNoSpareFuel(helper, released, owner, carried, "a Mole after an operator release");
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aLegacyWreckedFoundingMoleGetsItsDirectorsPlaceAndADirectorWithOneKeepsIt(GameTestHelper helper) {
        List<Told> told = new ArrayList<>();
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    Hangar.onBuilt(server, Colony.placed(server).orElseThrow());
                    PodEntity derelict = HangarPods.derelict(server).orElseThrow();
                    MockPlayer director = member(helper, "Wrecked Director");
                    // The derelict is still a wreck: a legacy founding Mole that was wrecked before the rule.
                    expect(helper, Wrecks.isWreck(derelict), "the founding Mole is a wreck");
                    WorldData.replace(
                            server,
                            HangarData.TYPE,
                            legacyHangar(server, charterOf(helper, director).id()));
                    ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(derelict, helper.getLevel());
                    HangarData.Slot slot =
                            data(helper).slotOf(director.player().getUUID()).orElseThrow();
                    expect(
                            helper,
                            slot.wrecked() && slot.pod().equals(derelict.getUUID()),
                            "the wrecked founding Mole holds the Director's place, recorded as a wreck");
                    expect(helper, !data(helper).state().legacyFoundingPlace(), "the migration ran once");

                    // A Director who holds a place already keeps it, and the migration still settles.
                    MockPlayer other = member(helper, "Placed Director");
                    WorldData.replace(
                            server,
                            HangarData.TYPE,
                            legacyHangar(server, charterOf(helper, other).id()));
                    BlockPos console = console(helper, other);
                    PodEntity theirs = take(helper, before, other, console, "the Director's own Mole");
                    ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(derelict, helper.getLevel());
                    expect(
                            helper,
                            data(helper)
                                            .slotOf(other.player().getUUID())
                                            .orElseThrow()
                                            .pod()
                                            .equals(theirs.getUUID())
                                    && !data(helper).state().legacyFoundingPlace(),
                            "a Director with a place keeps it, and the migration settles");
                    theirs.discard();
                    clearFloor(helper);
                    finish(helper, told);
                }));
    }

    /** The saved form of an older world: a founded hangar of version 1 whose founder is {@code charter}. */
    private static HangarData legacyHangar(MinecraftServer server, CharterId charter) {
        CompoundTag saved = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, HangarData.get(server))
                        .getOrThrow())
                .copy();
        saved.putBoolean("founded", true);
        saved.put(
                "founder", CharterId.CODEC.encodeStart(NbtOps.INSTANCE, charter).getOrThrow());
        saved.putInt("version", 1);
        saved.remove("moles");
        saved.remove("condemned_wrecks");
        saved.remove("legacy_founding_place");
        return HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
    }
}
