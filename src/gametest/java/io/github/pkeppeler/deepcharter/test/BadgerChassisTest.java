package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectRefused;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.BadgerTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.terminal.TerminalViewPayload;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.ShrineData;
import io.github.pkeppeler.deepcharter.wreck.ShrineWreck;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the Badger (#2164): its three seats, its tier cap, its lean toward the drill measured on real
 * pods, its restore and the parts that move onto it (the move is in {@code MovePartsTest}). Its shrine is {@code
 * BadgerShrineTest}'s.
 */
public class BadgerChassisTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(BadgerChassisTest.class);
    private static final AtomicInteger CHARTERS = new AtomicInteger();
    private static final int DRILL_MARGIN_TICKS = 1500;
    private static final int DRILL_TICKS = FarChunks.AWAIT_BUDGET_TICKS + DRILL_MARGIN_TICKS;
    /** The two bores of the lean's measure, in layer 1: a Badger's, and a Prospector's beside it. */
    private static final int BORE_X = 21000;

    private static final int PROSPECTOR_BORE_X = 21032;
    private static final int BORE_Z = 3000;
    private static final int BORE_FLOOR = TestLayers.worldY(1, 60);
    private static final int BORE_DEPTH = 3;
    private static final long PRICE = 8_000;
    private static final Item FERMIUM = OreRegistry.item(BadgerShrine.OFFERING);

    @GameTest
    public void theBadgerHasThreeSeatsAFourWideBoxAndTakesPartsUpToTierFour(GameTestHelper helper) {
        CharterId charter = charter(helper);
        PodEntity badger = helper.spawn(PodRegistry.BADGER, 3, 2, 3);
        PodEntity prospector = helper.spawn(PodRegistry.PROSPECTOR, 7, 2, 7);
        try {
            expect(
                    helper,
                    badger.chassis() == Chassis.BADGER && badger.chassis().seats() == PodSeat.OPERATOR.ordinal() + 1,
                    "a Badger has 3 seats, the third the operator's, it has %s",
                    badger.chassis());
            expect(
                    helper,
                    badger.getBbWidth() == 3.9f && badger.getBbHeight() == 2.9f,
                    "the Badger's hitbox is 3.9 x 2.9, it is %s x %s",
                    badger.getBbWidth(),
                    badger.getBbHeight());
            PodComponents.register(badger, charter);
            PodComponents.register(prospector, charter);
            for (PodEntity pod : List.of(badger, prospector)) {
                PodComponents.install(
                        pod, ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.HULL, 5, charter));
            }
            expect(
                    helper,
                    PodComponents.effectiveTier(badger, ComponentTrack.HULL) == 4
                            && PodComponents.effectiveTier(prospector, ComponentTrack.HULL) == 3,
                    "a tier 5 hull works at tier 4 on a Badger and 3 on a Prospector, it works at %s and %s",
                    PodComponents.effectiveTier(badger, ComponentTrack.HULL),
                    PodComponents.effectiveTier(prospector, ComponentTrack.HULL));
            expect(
                    helper,
                    PodStats.of(badger).maxHull() > PodStats.of(prospector).maxHull(),
                    "the Badger's tier 4 hull is stronger than the Prospector's tier 3: %s against %s",
                    PodStats.of(badger).maxHull(),
                    PodStats.of(prospector).maxHull());
            expect(
                    helper,
                    PodComponents.registration(badger).orElseThrow().serial().startsWith("BADGER-"),
                    "a Badger's serial starts with BADGER, it is %s",
                    PodComponents.registration(badger).orElseThrow().serial());
            helper.succeed();
        } finally {
            badger.discard();
            prospector.discard();
        }
    }

    /**
     * Seats are boarding order: the first aboard pilots, the second navigates and the third operates, a fourth finds no
     * seat, and when the pilot gets off the other two each move up a seat.
     */
    @GameTest
    public void threePlayersTakeThePilotsTheNavigatorsAndTheOperatorsSeatInTurn(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.BADGER, 4, 2, 4);
        MockPlayer pilot = MockPlayers.join(helper, "BadgerPilot");
        MockPlayer navigator = MockPlayers.join(helper, "BadgerNavigator");
        MockPlayer operator = MockPlayers.join(helper, "BadgerOperator");
        MockPlayer fourth = MockPlayers.join(helper, "BadgerStowaway");
        try {
            expect(
                    helper,
                    pilot.player().startRiding(pod)
                            && navigator.player().startRiding(pod)
                            && operator.player().startRiding(pod),
                    "all three seats of a Badger take a rider");
            expect(
                    helper,
                    !fourth.player().startRiding(pod) && pod.getPassengers().size() == 3,
                    "a fourth player cannot board a Badger: %s ride it",
                    pod.getPassengers().size());
            expectSeats(helper, pod, pilot.player(), navigator.player(), operator.player());
            expect(
                    helper,
                    PodSeat.isOperator(pod, operator.player()) && !PodSeat.isNavigator(pod, operator.player()),
                    "the third aboard is the operator, not a second navigator");
            pilot.player().stopRiding();
            expect(
                    helper,
                    PodSeat.find(pod, navigator.player()).equals(Optional.of(PodSeat.PILOT))
                            && PodSeat.find(pod, operator.player()).equals(Optional.of(PodSeat.NAVIGATOR))
                            && pod.getControllingPassenger() == navigator.player(),
                    "with the pilot off, the navigator pilots and the operator navigates: %s and %s",
                    PodSeat.find(pod, navigator.player()),
                    PodSeat.find(pod, operator.player()));
            helper.succeed();
        } finally {
            pod.ejectPassengers();
            pod.discard();
        }
    }

    private static void expectSeats(
            GameTestHelper helper, PodEntity pod, Player pilot, Player navigator, Player operator) {
        expect(
                helper,
                PodSeat.find(pod, pilot).equals(Optional.of(PodSeat.PILOT))
                        && PodSeat.find(pod, navigator).equals(Optional.of(PodSeat.NAVIGATOR))
                        && PodSeat.find(pod, operator).equals(Optional.of(PodSeat.OPERATOR))
                        && pod.getControllingPassenger() == pilot,
                "the first aboard pilots, the second navigates and the third operates: %s, %s and %s",
                PodSeat.find(pod, pilot),
                PodSeat.find(pod, navigator),
                PodSeat.find(pod, operator));
    }

    /**
     * The lean toward the drill (SPEC section 7), measured in the player's units: a Badger and a Prospector, each on
     * its stock drill, bore three slabs of stone at the same depth side by side, and the Badger takes its share of the
     * Prospector's time ({@link BadgerTuning#drillTimeShare}), within a tick a slab. The stats say the same.
     */
    @GameTest(maxTicks = DRILL_TICKS)
    public void aBadgerBoresEachSlabInItsShareOfAProspectorsTime(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        float share = BadgerTuning.DEFAULT.drillTimeShare();
        MockPlayer badgerPilot = MockPlayers.join(helper, "BadgerBorer");
        MockPlayer prospectorPilot = MockPlayers.join(helper, "ProspectorBorer");
        Bore badger = new Bore(level, PodRegistry.BADGER, BORE_X, badgerPilot);
        Bore prospector = new Bore(level, PodRegistry.PROSPECTOR, PROSPECTOR_BORE_X, prospectorPilot);
        badger.carve();
        prospector.carve();
        // Both rooms tick before either pod starts, so neither is timed while its chunk waits.
        int[] ready = {0};
        FarChunks.awaitEntityTicking(
                helper,
                level,
                List.of(new BlockPos(BORE_X, BORE_FLOOR, BORE_Z), new BlockPos(PROSPECTOR_BORE_X, BORE_FLOOR, BORE_Z)),
                column -> {
                    if (++ready[0] < 2) {
                        return;
                    }
                    badger.start(helper);
                    prospector.start(helper);
                    float badgerTicks = PodStats.of(badger.pod).ticksPerHardness();
                    float prospectorTicks = PodStats.of(prospector.pod).ticksPerHardness();
                    expect(
                            helper,
                            Math.abs(badgerTicks - share * prospectorTicks) < 1e-4,
                            "a Badger's drill takes %s of a Prospector's time per hardness: %s against %s",
                            share,
                            badgerTicks,
                            prospectorTicks);
                });
        TestTicks.each(helper, () -> {
            badger.check(helper);
            prospector.check(helper);
            if (badger.done < 0 || prospector.done < 0) {
                return;
            }
            long badgerTime = badger.done - badger.started;
            long prospectorTime = prospector.done - prospector.started;
            LOGGER.info(
                    "[badger-lean] {} slabs of stone: Badger {} s, Prospector {} s",
                    BORE_DEPTH,
                    badgerTime / 20.0,
                    prospectorTime / 20.0);
            expect(
                    helper,
                    Math.abs(badgerTime - share * prospectorTime) <= BORE_DEPTH + 1,
                    "a Badger bores %s slabs in %s of a Prospector's time: %s ticks against %s",
                    BORE_DEPTH,
                    share,
                    badgerTime,
                    prospectorTime);
            badger.pod.discard();
            prospector.pod.discard();
            helper.succeed();
        });
    }

    /** One pod boring {@link #BORE_DEPTH} slabs down from a room of its own, and the ticks it took. */
    private static final class Bore {
        private final ServerLevel level;
        private final int x;
        private final MockPlayer pilot;
        private final PodEntity pod;
        private long started = -1;
        private long done = -1;

        Bore(ServerLevel level, EntityType<PodEntity> type, int x, MockPlayer pilot) {
            this.level = level;
            this.pod = TestEntities.create(type, level);
            this.x = x;
            this.pilot = pilot;
        }

        void carve() {
            RoomCarver.carve(level, x - 6, x + 6, BORE_FLOOR - 8, BORE_FLOOR - 1, BORE_Z - 6, BORE_Z + 6, Blocks.STONE);
            RoomCarver.carve(level, x - 6, x + 6, BORE_FLOOR, BORE_FLOOR + 10, BORE_Z - 6, BORE_Z + 6, Blocks.AIR);
        }

        void start(GameTestHelper helper) {
            Vec3 at = new Vec3(x, BORE_FLOOR, BORE_Z);
            pilot.teleportTo(level, at, 0f, 0f);
            pod.setPos(at);
            level.addFreshEntity(pod);
            pod.setFuel(100f);
            expect(
                    helper,
                    pilot.player().startRiding(pod),
                    "the pilot could not board the %s",
                    pod.chassis().id());
            pilot.setInput(SPRINT);
            started = helper.getTick();
        }

        void check(GameTestHelper helper) {
            if (started < 0 || done >= 0) {
                return;
            }
            if (pod.getY() <= BORE_FLOOR - BORE_DEPTH + 0.01 && pod.onGround()) {
                done = helper.getTick();
                pilot.releaseInput();
            }
        }
    }

    /**
     * A Badger restores for $8,000 and 1 Fermium, takes the charter's next BADGER serial and is whole; short of the
     * Fermium it is refused and nothing is spent.
     */
    @GameTest(maxTicks = FoundingMoleHangarTest.MAX_TICKS)
    public void restoringABadgerCostsEightThousandAndOneFermiumAndRegistersIt(GameTestHelper helper) {
        FoundingMoleHangarTest.inTheHangar(
                helper,
                before -> FoundingMoleHangarTest.withFreshWorld(helper, () -> {
                    FoundingMoleHangarTest.foundTheHangar(helper);
                    MockPlayer owner = FoundingMoleHangarTest.member(helper, "BadgerRestorer");
                    BlockPos console = FoundingMoleHangarTest.console(helper, owner);
                    CharterId charter =
                            FoundingMoleHangarTest.charterOf(helper, owner).id();
                    PodEntity wreck = helper.spawn(PodRegistry.BADGER, new Vec3(6, 2, 6));
                    wreck.damageHull(wreck.maxHull());
                    FoundingMoleHangarTest.deposit(helper, owner, FoundingMoleHangarTest.RICH);

                    WorldData.with(
                            helper.getLevel().getServer(),
                            ShrineData.TYPE,
                            new ShrineData(),
                            () -> expectRefused(
                                    helper,
                                    FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                                    "restoring a Badger with no Fermium"));
                    WorldData.with(helper.getLevel().getServer(), ShrineData.TYPE, new ShrineData(), () -> {
                        ShrineWreck.serve(helper.getLevel().getServer(), CharterId.random());
                        expectRefused(
                                helper,
                                FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                                "restoring a Badger with no Fermium after another crew has had one");
                    });
                    expect(
                            helper,
                            Wrecks.isWreck(wreck)
                                    && FoundingMoleHangarTest.balance(helper, owner) == FoundingMoleHangarTest.RICH,
                            "a refused restore spends nothing and leaves the wreck: balance %s",
                            FoundingMoleHangarTest.balance(helper, owner));

                    FoundingMoleHangarTest.give(owner.player(), FERMIUM, 2);
                    expectDone(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring the Badger");
                    expect(
                            helper,
                            FoundingMoleHangarTest.balance(helper, owner) == FoundingMoleHangarTest.RICH - PRICE,
                            "restoring a Badger costs $8,000, the account holds %s",
                            FoundingMoleHangarTest.balance(helper, owner));
                    expect(
                            helper,
                            FoundingMoleHangarTest.count(owner.player(), FERMIUM) == 1,
                            "restoring a Badger uses up 1 Fermium, the player holds %s",
                            FoundingMoleHangarTest.count(owner.player(), FERMIUM));
                    expect(
                            helper,
                            !Wrecks.isWreck(wreck) && wreck.hull() == wreck.maxHull(),
                            "the restored Badger is whole: hull %s of %s",
                            wreck.hull(),
                            wreck.maxHull());
                    PodComponents.Registration registration = PodComponents.registration(wreck)
                            .orElseThrow(() -> failure(helper, "the restored Badger should be registered"));
                    expect(
                            helper,
                            registration.owner().equals(charter)
                                    && registration.serial().startsWith("BADGER-"),
                            "the Badger is registered to the restoring charter under a BADGER serial, it is %s",
                            registration);
                    wreck.discard();
                    // Another found one is the next crew's (#2551).
                    PodEntity second = helper.spawn(PodRegistry.BADGER, new Vec3(6, 2, 6));
                    second.damageHull(second.maxHull());
                    long had = FoundingMoleHangarTest.balance(helper, owner);
                    expectRefused(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring a second found Badger");
                    expectRefused(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.SCRAP_WRECK),
                            "scrapping a found Badger");
                    expect(
                            helper,
                            Wrecks.isWreck(second)
                                    && !second.isRemoved()
                                    && FoundingMoleHangarTest.count(owner.player(), FERMIUM) == 1
                                    && FoundingMoleHangarTest.balance(helper, owner) == had,
                            "a crew that has had its Badger gets nothing for another: %s dollars of %s",
                            FoundingMoleHangarTest.balance(helper, owner),
                            had);
                    second.discard();
                    FoundingMoleHangarTest.clearFloor(helper);
                    // The mock reads what the console sent it on its own tick.
                    helper.runAfterDelay(3, () -> {
                        String said =
                                owner.actionBarMessages().toString() + owner.payloadsOf(TerminalViewPayload.class);
                        String line = "'deepcharter.hangar.refusal.missing_catalyst.badger";
                        expect(
                                helper,
                                said.contains(line + "_shrine'") && said.contains(line + "'"),
                                "the shrine's Fermium is named until a charter has had a Badger, and then the rock's: %s",
                                said);
                        helper.succeed();
                    });
                }));
    }

    private static CharterId charter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID founder = UUID.randomUUID();
        if (Charters.found(server, founder, "Badger " + CHARTERS.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "founding a charter should succeed");
        }
        return Charters.charterOfOrThrow(server, founder).orElseThrow().id();
    }
}
