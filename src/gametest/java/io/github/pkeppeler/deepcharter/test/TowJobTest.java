package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.balance;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.clearFloor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.count;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.deposit;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectDone;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectRefused;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.foundTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.madeSince;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.hangar.TowJob;
import io.github.pkeppeler.deepcharter.hangar.TowJobSite;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the first tow (#2204, ADR 0214). The physical job, a stock tug down a stock Mole's bore to the
 * chamber, hooking on foot and climbing out with the wreck, is flown in the campaign world's sample, which has layer 1
 * at its real depth under the surface band. The job's rules run at the hangar console, whose test world keeps layer 1
 * as a dimension of its own.
 */
public class TowJobTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(TowJobTest.class);
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int FLIGHT_X = 26500;
    private static final int FLIGHT_Z = 26500;
    /** The pad's ground in the flight: the campaign world's colony stands about here, over sea level. */
    private static final int GROUND = 70;
    /** A Mole's footprint, the bore it drills: two blocks square. */
    private static final int BORE_WIDTH = 2;
    /** The sinking speed, blocks a tick, above which the scripted pilot brakes with the rotor. */
    private static final double BRAKE_SPEED = -0.3;
    /** Blocks between the console and the dig yard, flown level on the way out and back: a model, not flown. */
    private static final double YARD_RUN = 40;
    /** The share of the stock tug's tank the whole trip must leave. */
    private static final float SPARE_SHARE = 0.25f;

    private static final int FLIGHT_TICKS = 6000;

    private enum Leg {
        DOWN,
        HOOK,
        UP,
        DROPPED
    }

    /**
     * The whole tow at its real depth: the column is cleared of what a stock drill cannot bore, a stock tug goes down a
     * Mole's bore, its pilot gets out and hooks tug then wreck, and climbs home with fuel to spare. A wreck let go half
     * way falls back to the chamber, where it can be hooked again.
     */
    @GameTest(
            environment = CampaignEnvironments.D,
            dimension = SAMPLE,
            maxTicks = FarChunks.AWAIT_BUDGET_TICKS + FLIGHT_TICKS)
    public void aStockTugBringsTheWreckUpAMolesBoreWithFuelToSpare(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int rows = HangarTuning.DEFAULT.jobRowsDown();
        BlockPos floor = new BlockPos(FLIGHT_X, CampaignBands.LAYER_1.maxY() - rows, FLIGHT_Z);
        TowJobSite site = new TowJobSite(level, floor, GROUND - 1);
        PodEntity[] pods = {null, null};
        MockPlayer[] pilot = {null};
        Leg[] leg = {Leg.DOWN};
        float[] tank = {0f, 0f};
        Runnable end = () -> {
            if (pilot[0] != null) {
                pilot[0].leave();
            }
            for (PodEntity pod : pods) {
                if (pod != null) {
                    pod.discard();
                }
            }
        };
        FarChunks.awaitEntityTicking(helper, level, floor, () -> {
            // What a stock drill cannot bore or should not meet, planted in the column the job clears.
            BlockPos rock = new BlockPos(FLIGHT_X, floor.getY() + 20, FLIGHT_Z);
            BlockPos lava = new BlockPos(FLIGHT_X + 1, floor.getY() + 30, FLIGHT_Z);
            BlockPos gas = new BlockPos(FLIGHT_X, floor.getY() + 40, FLIGHT_Z + 1);
            level.setBlockAndUpdate(rock, HazardBlocks.COMPANY_ROCK.defaultBlockState());
            level.setBlockAndUpdate(lava, Blocks.LAVA.defaultBlockState());
            level.setBlockAndUpdate(gas, HazardBlocks.GAS_POCKET.defaultBlockState());
            site.prepare();
            for (BlockPos pos : List.of(rock, lava, gas)) {
                BlockState state = level.getBlockState(pos);
                expect(
                        helper,
                        !state.is(HazardBlocks.UNDIGGABLE)
                                && !state.is(HazardBlocks.GAS_POCKET)
                                && state.getFluidState().isEmpty(),
                        "the column is cleared at %s, holds %s",
                        pos,
                        state);
            }
            // The bore the Mole leaves, straight down the middle of the chamber to the sky.
            RoomCarver.carve(
                    level,
                    FLIGHT_X,
                    FLIGHT_X + BORE_WIDTH - 1,
                    floor.getY() + TowJobSite.HEIGHT,
                    GROUND + 6,
                    FLIGHT_Z,
                    FLIGHT_Z + BORE_WIDTH - 1,
                    Blocks.AIR);
            Vec3 spot = site.freeSpot().orElseThrow(() -> failure(helper, "the chamber has a free place"));
            PodEntity wreck = spawn(level, PodRegistry.POD, spot);
            wreck.damageHull(wreck.maxHull());
            pods[1] = wreck;
            Vec3 mouth = new Vec3(FLIGHT_X + 1.0, GROUND, FLIGHT_Z + 1.0);
            PodEntity tug = spawn(level, PodRegistry.TUG, mouth);
            pods[0] = tug;
            pilot[0] = MockPlayers.join(level.getServer(), "job-pilot", level, mouth);
            expect(helper, pilot[0].player().startRiding(tug, true, false), "the pilot boards the tug");
            tank[0] = litres(tug);
        });
        TestTicks.each(helper, () -> {
            PodEntity tug = pods[0];
            PodEntity wreck = pods[1];
            if (tug == null || tank[0] == 0f) {
                return;
            }
            try {
                expect(helper, tug.hull() > 0f, "the tug lived through the %s leg", leg[0]);
                expect(helper, tug.fuel() > 0f, "the tug ran dry on the %s leg at y %s", leg[0], tug.getY());
                switch (leg[0]) {
                    case DOWN -> {
                        pilot[0].setInput(tug.getDeltaMovement().y < BRAKE_SPEED ? Inputs.JUMP : Input.EMPTY);
                        if (tug.onGround() && tug.getY() <= floor.getY() + 0.5) {
                            pilot[0].setInput(Input.EMPTY);
                            pilot[0].player().stopRiding();
                            pilot[0].teleportTo(level, tug.position().add(0, 0, 1.5), 0f, 0f);
                            pilot[0].player()
                                    .setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
                            leg[0] = Leg.HOOK;
                        }
                    }
                    case HOOK -> {
                        expect(helper, use(pilot[0], tug) == InteractionResult.SUCCESS, "picking the tug on foot");
                        expect(helper, use(pilot[0], wreck) == InteractionResult.SUCCESS, "hooking the wreck");
                        expect(helper, PodTowing.isTowed(wreck), "the wreck is on the tug's cable");
                        expect(helper, pilot[0].player().startRiding(tug, true, false), "the pilot boards again");
                        pilot[0].setInput(Inputs.JUMP);
                        leg[0] = Leg.UP;
                    }
                    case UP -> {
                        pilot[0].setInput(Inputs.JUMP);
                        if (tank[1] == 0f && wreck.getY() > floor.getY() + 60) {
                            tank[1] = 1f;
                            PodTowing.detach(wreck);
                            leg[0] = Leg.DROPPED;
                        } else if (tug.getY() >= GROUND + 4 && wreck.getY() >= GROUND - 4) {
                            flew(helper, tug, tank[0]);
                            end.run();
                            helper.succeed();
                        }
                    }
                    case DROPPED -> {
                        pilot[0].setInput(tug.getDeltaMovement().y < BRAKE_SPEED ? Inputs.JUMP : Input.EMPTY);
                        if (tug.onGround() && tug.getY() <= floor.getY() + 0.5 && wreck.getY() <= floor.getY() + 3.5) {
                            pilot[0].setInput(Input.EMPTY);
                            pilot[0].player().stopRiding();
                            pilot[0].teleportTo(level, tug.position().add(0, 0, 1.5), 0f, 0f);
                            // The second climb is measured alone, as a trip that never dropped her: full tank again.
                            tug.setFuel(PodTuning.DEFAULT.shell().fullFuel());
                            tank[0] = litres(tug);
                            leg[0] = Leg.HOOK;
                        }
                    }
                }
            } catch (RuntimeException failed) {
                end.run();
                throw failed;
            }
        });
    }

    // Checks the fuel of the climb measured, with the way down and the level runs to and from the dig yard added.
    // What went up also went down at no more than that, since the pilot only brakes, and a level second costs the
    // moving rate.
    private static void flew(GameTestHelper helper, PodEntity tug, float full) {
        PodStats stats = PodStats.of(tug);
        float climb = full - litres(tug);
        double seconds = YARD_RUN / (PodTuning.DEFAULT.movement().horizontalSpeed() * 20.0);
        float run = (float) (2 * seconds * stats.movingLitresPerSecond());
        float trip = 2 * climb + run;
        LOGGER.info(
                "[tow-job] climb with the wreck {} L, whole trip at most {} L of a {} L tank",
                climb,
                trip,
                stats.tankLitres());
        expect(
                helper,
                climb > 0f && trip <= stats.tankLitres() * (1f - SPARE_SHARE),
                "the trip takes %s L of a %s L stock tank, leaving less than %s of it",
                trip,
                stats.tankLitres(),
                SPARE_SHARE);
    }

    private static float litres(PodEntity pod) {
        return pod.fuel() / 100f * PodStats.of(pod).tankLitres();
    }

    private static InteractionResult use(MockPlayer person, PodEntity pod) {
        return UseEntity.on(person.player(), person.player().level(), InteractionHand.MAIN_HAND, pod);
    }

    private static PodEntity spawn(ServerLevel level, net.minecraft.world.entity.EntityType<PodEntity> type, Vec3 at) {
        PodEntity pod = TestEntities.create(type, level, EntitySpawnReason.TRIGGERED);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }

    private static TowJobSite site(GameTestHelper helper) {
        return TowJobSite.of(server(helper)).orElseThrow(() -> failure(helper, "the test world has a job site"));
    }

    // The job's wrecks of member's charter that lie in the chamber.
    private static List<PodEntity> wrecksOf(GameTestHelper helper, MockPlayer member) {
        TowJobSite site = site(helper);
        return site.level()
                .getEntitiesOfClass(
                        PodEntity.class,
                        new AABB(site.floor()).inflate(8),
                        pod -> !pod.isRemoved()
                                && PodComponents.registration(pod)
                                        .map(registration -> registration
                                                .owner()
                                                .equals(charterOf(helper, member)
                                                        .id()))
                                        .orElse(false));
    }

    private static HangarView.Job job(GameTestHelper helper, MockPlayer member, BlockPos console) {
        return HangarTerminal.view(server(helper), member.player(), Optional.of(charterOf(helper, member)), console)
                .job();
    }

    // Runs body once the hangar's and the chamber's chunks tick, so a wreck laid in the chamber is found at once.
    // It is given the pods the bay held before.
    private static void inHangarAndChamber(GameTestHelper helper, Consumer<Set<UUID>> body) {
        TowJobSite site = site(helper);
        boolean[] chamber = {false};
        boolean[] done = {false};
        List<Set<UUID>> bay = new ArrayList<>();
        FarChunks.awaitEntityTicking(helper, site.level(), site.floor(), () -> chamber[0] = true);
        inTheHangar(helper, before -> bay.add(before));
        TestTicks.each(helper, () -> {
            if (chamber[0] && !bay.isEmpty() && !done[0]) {
                done[0] = true;
                body.accept(bay.getFirst());
            }
        });
    }

    private static PodEntity bringToTheBay(GameTestHelper helper, PodEntity wreck) {
        BlockPos anchor = hangarAnchor(helper);
        Entity moved = wreck.teleport(new TeleportTransition(
                server(helper).overworld(),
                Vec3.atBottomCenterOf(anchor.offset(2, 0, 2)),
                Vec3.ZERO,
                0f,
                0f,
                TeleportTransition.DO_NOTHING));
        if (!(moved instanceof PodEntity pod)) {
            throw failure(helper, "the wreck should be moved to the bay, got %s", moved);
        }
        return pod;
    }

    // One look of the job at wreck, now: it looks every few ticks of the pod's age.
    private static void look(PodEntity wreck) {
        wreck.tickCount = 0;
        PodEvents.AFTER_TICK.invoker().afterTick(wreck);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + MAX_TICKS)
    public void takingTheJobLaysOneWreckAndBringingItHomePaysTheBountyAndGivesTheFuseOnce(GameTestHelper helper) {
        inHangarAndChamber(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer hauler = member(helper, "JobHauler");
                    BlockPos console = console(helper, hauler);
                    var offered = job(helper, hauler, console);
                    expect(
                            helper,
                            offered.state() == HangarView.JobState.OFFERED && offered.depth() > 150,
                            "the console offers the job with its depth, got %s",
                            offered);
                    expectDone(helper, act(hauler.player(), console, TowJob.TAKE_JOB), "taking the job");
                    List<PodEntity> wrecks = wrecksOf(helper, hauler);
                    expect(
                            helper,
                            wrecks.size() == 1 && Wrecks.isWreck(wrecks.getFirst()),
                            "one wreck of the charter lies in the chamber: %s",
                            wrecks);
                    expectRefused(helper, act(hauler.player(), console, TowJob.TAKE_JOB), "taking it twice");
                    expect(helper, job(helper, hauler, console).freeTug(), "the first tug is free");

                    long start = balance(helper, hauler);
                    expectDone(helper, act(hauler.player(), console, HangarTerminal.BUY_TUG), "taking the free tug");
                    PodEntity tug = madeSince(helper, before).getFirst();
                    expect(helper, balance(helper, hauler) == start, "the first tug costs nothing");
                    expect(helper, !job(helper, hauler, console).freeTug(), "only the first tug is free");
                    tug.discard();
                    deposit(helper, hauler, HangarTuning.DEFAULT.tugPrice());
                    long funded = balance(helper, hauler);
                    expectDone(helper, act(hauler.player(), console, HangarTerminal.BUY_TUG), "buying another tug");
                    expect(
                            helper,
                            funded - balance(helper, hauler) == HangarTuning.DEFAULT.tugPrice(),
                            "a second tug costs its price");

                    expectLocated(helper, hauler);

                    // Using her without the cable salvages nothing and says what she is for.
                    use(hauler, wrecks.getFirst());
                    long before250 = balance(helper, hauler);
                    PodEntity home = bringToTheBay(helper, wrecks.getFirst());
                    withPayOffice(helper, false, () -> look(home));
                    expect(helper, home.isRemoved(), "the Company takes the wreck from the bay");
                    expect(
                            helper,
                            balance(helper, hauler) - before250 == HangarTuning.DEFAULT.jobBounty(),
                            "the bounty is paid once: %s to %s",
                            before250,
                            balance(helper, hauler));
                    expect(
                            helper,
                            count(hauler.player(), Building.PAY_OFFICE.fuse()) == 1,
                            "the hauler has the Pay Office fuse");
                    expectRefused(helper, act(hauler.player(), console, TowJob.TAKE_JOB), "the job a second time");
                    expect(
                            helper,
                            job(helper, hauler, console).state() == HangarView.JobState.NONE,
                            "a done job is not offered");
                    madeSince(helper, before).forEach(PodEntity::discard);
                    hauler.leave();
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + MAX_TICKS)
    public void aLaterCharterGetsTheSameJobForTheBountyAloneAndTwoCanHoldItAtOnce(GameTestHelper helper) {
        inHangarAndChamber(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer first = member(helper, "JobFirst");
                    MockPlayer second = member(helper, "JobSecond");
                    BlockPos console = console(helper, first);
                    FoundingMoleHangarTest.stand(helper, second, console);
                    expectDone(helper, act(first.player(), console, TowJob.TAKE_JOB), "the first charter's job");
                    expectDone(helper, act(second.player(), console, TowJob.TAKE_JOB), "the second charter's job");
                    PodEntity mine = wrecksOf(helper, first).getFirst();
                    PodEntity theirs = wrecksOf(helper, second).getFirst();
                    expect(
                            helper,
                            !mine.getBoundingBox().intersects(theirs.getBoundingBox()),
                            "the two wrecks do not lie in each other");
                    long start = balance(helper, second);
                    PodEntity home = bringToTheBay(helper, theirs);
                    withPayOffice(helper, true, () -> look(home));
                    expect(
                            helper,
                            balance(helper, second) - start == HangarTuning.DEFAULT.jobBounty()
                                    && count(second.player(), Building.PAY_OFFICE.fuse()) == 0,
                            "with the Pay Office open the job pays the bounty and gives no fuse");
                    expect(helper, !mine.isRemoved(), "the first charter's wreck still lies there");

                    // A wreck that leaves the world otherwise, scrapped or destroyed, opens the job again.
                    mine.discard();
                    expectDone(helper, act(first.player(), console, TowJob.TAKE_JOB), "the job again");
                    wrecksOf(helper, first).forEach(PodEntity::discard);
                    first.leave();
                    second.leave();
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    // A tier 1 locator on the charter's own pod, up the shaft from the chamber, points down to the job's wreck.
    private static void expectLocated(GameTestHelper helper, MockPlayer member) {
        TowJobSite site = site(helper);
        PodEntity pod = spawn(
                site.level(),
                PodRegistry.POD,
                Vec3.atBottomCenterOf(site.floor().above(TowJobSite.HEIGHT + 20)));
        try {
            CharterId charter = charterOf(helper, member).id();
            PodComponents.register(pod, charter);
            PodComponents.install(pod, ComponentItems.mint(server(helper), ComponentTrack.LOCATOR, 1, charter));
            WreckLocator.Reading reading = WreckLocator.locate(site.level(), pod);
            expect(
                    helper,
                    reading.found() && reading.metresDown() > 15,
                    "the locator finds the job's wreck below, read %s",
                    reading);
        } finally {
            pod.discard();
        }
    }

    // The fuse the job hands over is the one the Pay Office's real breaker takes.
    @GameTest(environment = "deepcharter-test:colony_power_chunk", maxTicks = FarChunks.AWAIT_BUDGET_TICKS + MAX_TICKS)
    public void theJobsFuseInThePayOfficesBreakerWakesIt(GameTestHelper helper) {
        inHangarAndChamber(helper, before -> {
            MinecraftServer server = server(helper);
            ColonySite.Placed colony = Colony.placed(server).orElseThrow();
            BlockPos breaker = colony.center()
                    .offset(Objects.requireNonNull(
                                    ColonyLayout.read(server)
                                            .power()
                                            .orElseThrow()
                                            .buildings()
                                            .get(Building.PAY_OFFICE.id()),
                                    "the Pay Office has a site")
                            .breaker());
            try {
                withFreshWorld(
                        helper,
                        () -> withPayOffice(helper, false, () -> {
                            foundTheHangar(helper);
                            MockPlayer hauler = member(helper, "JobBreaker");
                            BlockPos console = console(helper, hauler);
                            expectDone(helper, act(hauler.player(), console, TowJob.TAKE_JOB), "taking the job");
                            PodEntity home = bringToTheBay(
                                    helper, wrecksOf(helper, hauler).getFirst());
                            look(home);
                            ItemStack fuse = hauler.player().getInventory().getNonEquipmentItems().stream()
                                    .filter(stack -> stack.is(Building.PAY_OFFICE.fuse()))
                                    .findFirst()
                                    .orElseThrow(() -> failure(helper, "the job hands over the fuse"));
                            ItemStack held = fuse.copy();
                            fuse.setCount(0);
                            hauler.player().setItemInHand(InteractionHand.MAIN_HAND, held);
                            BuildingTest.use(server.overworld(), hauler.player(), breaker);
                            expect(
                                    helper,
                                    Buildings.isAwake(server, Building.PAY_OFFICE),
                                    "the job's fuse wakes the Pay Office");
                            expect(helper, count(hauler.player(), Building.PAY_OFFICE.fuse()) == 0, "and is used up");
                            hauler.leave();
                            clearFloor(helper);
                        }));
            } finally {
                // The breaker drew the town from the swapped state: draw it again from the world's own.
                TownLights.draw(server, TownPower.get(server));
            }
            helper.succeed();
        });
    }

    private static void withPayOffice(GameTestHelper helper, boolean awake, Runnable body) {
        BuildingPower power = new BuildingPower();
        if (awake) {
            power.wake(Building.PAY_OFFICE, 0);
        }
        WorldData.swap(server(helper)).with(BuildingPower.TYPE, power).run(body);
    }

    @GameTest
    public void theChamberIsUnderTheDigYardInTheMiddleZoneOfLayerOne(GameTestHelper helper) {
        TowJobSite site = site(helper);
        BlockPos centre = Colony.placed(server(helper)).orElseThrow().center();
        var yard = ColonyRoadTest.layoutFile(helper).getAsJsonObject("dig_yard");
        int x = site.floor().getX() - centre.getX();
        int z = site.floor().getZ() - centre.getZ();
        expect(
                helper,
                x - TowJobSite.HALF >= yard.getAsJsonArray("from").get(0).getAsInt()
                        && x + TowJobSite.HALF
                                <= yard.getAsJsonArray("to").get(0).getAsInt()
                        && z - TowJobSite.HALF
                                >= yard.getAsJsonArray("from").get(1).getAsInt()
                        && z + TowJobSite.HALF
                                <= yard.getAsJsonArray("to").get(1).getAsInt(),
                "the chamber lies under the dig yard %s, its middle at %s %s from the pad's",
                yard,
                x,
                z);
        int y = CampaignBands.LAYER_1.maxY() - HangarTuning.DEFAULT.jobRowsDown();
        expect(
                helper,
                Zones.of(1, CampaignBands.LAYER_1.minY(), CampaignBands.LAYER_1.height(), y)
                        .map(zone -> zone.index() == 1)
                        .orElse(false),
                "the chamber is in layer 1's middle zone, the Stone Benches, at y %s",
                y);
        helper.succeed();
    }
}
