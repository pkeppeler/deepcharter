package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.balance;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.clearFloor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.count;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.deposit;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.foundTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.madeSince;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectRefused;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveState;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.hangar.TowJob;
import io.github.pkeppeler.deepcharter.hangar.TowJobData;
import io.github.pkeppeler.deepcharter.hangar.TowJobSite;
import io.github.pkeppeler.deepcharter.hangar.TowObjective;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.CueLines;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.SharedEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TownBayEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the first tow (#2204, ADR 0214). The physical job, a stock tug down an old shaft, hooking on
 * foot by the clicks a player makes and climbing out with the wreck, is flown in the campaign world's sample, which has
 * layer 1 at its real depth under the surface band. The job's rules run at the hangar console, whose test world keeps
 * layer 1 as a dimension of its own ({@code TowJobStandIn}).
 */
public class TowJobTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(TowJobTest.class);
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int FLIGHT_X = 26500;
    private static final int FLIGHT_Z = 26500;
    /** The pad's ground in the flight: the campaign world's colony stands about here, over sea level. */
    private static final int GROUND = 70;
    /** The sinking speed, blocks a tick, above which the scripted pilot brakes with the rotor. */
    private static final double BRAKE_SPEED = -0.4;
    /** Blocks between the console and the yard, flown level on the way out and back: a model, not flown. */
    private static final double YARD_RUN = 40;
    /** The share of the stock tug's tank the whole trip must leave. */
    private static final float SPARE_SHARE = 0.25f;

    private static final int FLIGHT_TICKS = 6000;
    private static final int JOB_TICKS = FarChunks.AWAIT_BUDGET_TICKS + MAX_TICKS + 400;
    /** Ticks a shaft's cut and its wreck may take to show. */
    private static final int CUT_TICKS = 200;

    private enum Leg {
        DOWN,
        HOOK,
        UP,
        DROPPED
    }

    @GameTest(
            environment = CampaignEnvironments.D,
            dimension = SAMPLE,
            maxTicks = FarChunks.AWAIT_BUDGET_TICKS + FLIGHT_TICKS)
    public void aStockTugBringsTheWreckUpTheOldShaftWithFuelToSpare(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int floorY = CampaignBands.LAYER_1.maxY() - HangarTuning.DEFAULT.jobRowsDown();
        TowJobSite site = new TowJobSite(
                0, level, new BlockPos(FLIGHT_X, GROUND, FLIGHT_Z), new BlockPos(FLIGHT_X, floorY, FLIGHT_Z));
        PodEntity[] pods = {null, null};
        MockPlayer[] pilot = {null};
        Leg[] leg = {Leg.DOWN};
        float[] tank = {0f, 0f};
        // The first fall is free until this far under the pad's ground; then the rotor is held until the tug stops.
        int holdFrom = GROUND - 150;
        double[] stoppedAt = {Double.NaN};
        double[] fastest = {0};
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
        FarChunks.awaitEntityTicking(helper, level, site.floor(), () -> {
            solidGround(site);
            refusals(helper, site);
            // What a stock drill cannot bore or should not meet, in the shaft the job cuts.
            BlockPos rock = new BlockPos(FLIGHT_X, floorY + 20, FLIGHT_Z);
            BlockPos lava = new BlockPos(FLIGHT_X + 2, floorY + 30, FLIGHT_Z);
            level.setBlockAndUpdate(rock, HazardBlocks.COMPANY_ROCK.defaultBlockState());
            level.setBlockAndUpdate(lava, Blocks.LAVA.defaultBlockState());
            expect(helper, site.clear(), "natural ground, ore and fluid do not refuse a shaft");
            cut(site);
            expect(helper, level.getBlockState(rock).isAir(), "company rock in the shaft is cut away");
            BlockState wall = level.getBlockState(lava);
            expect(
                    helper,
                    wall.getFluidState().isEmpty() && !wall.isAir(),
                    "lava beside the shaft is sealed: %s",
                    wall);
            expect(helper, !site.clear(), "a cut shaft is not clear to cut again: its mouth stands there");
            PodEntity wreck = spawn(level, PodRegistry.POD, site.wreckPos());
            wreck.damageHull(wreck.maxHull());
            pods[1] = wreck;
            Vec3 over = new Vec3(FLIGHT_X + 0.5, GROUND + 3, FLIGHT_Z + 0.5);
            PodEntity tug = spawn(level, PodRegistry.TUG, over);
            pods[0] = tug;
            pilot[0] = MockPlayers.join(level.getServer(), "job-pilot", level, over);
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
                boolean landed = tug.onGround() && tug.getY() <= floorY + 0.5;
                switch (leg[0]) {
                    case DOWN, DROPPED -> {
                        double sink = tug.getDeltaMovement().y;
                        fastest[0] = Math.min(fastest[0], sink);
                        boolean held = leg[0] == Leg.DOWN && Double.isNaN(stoppedAt[0]) && tug.getY() <= holdFrom;
                        if (held && sink >= 0) {
                            stoppedAt[0] = tug.getY();
                            LOGGER.info(
                                    "[tow-job] a fall at {} m/s, held 150 m down, stops {} m over the floor",
                                    -20 * fastest[0],
                                    stoppedAt[0] - floorY);
                        }
                        boolean falling = leg[0] == Leg.DOWN && Double.isNaN(stoppedAt[0]) && tug.getY() > holdFrom;
                        boolean brake = !falling && (held || sink < BRAKE_SPEED);
                        pilot[0].setInput(brake ? Inputs.JUMP : Input.EMPTY);
                        if (landed && wreck.getY() <= floorY + 3.5) {
                            expect(
                                    helper,
                                    leg[0] != Leg.DOWN || stoppedAt[0] > floorY + 1,
                                    "the held rotor stops the fall before the floor, stopped at y %s",
                                    stoppedAt[0]);
                            pilot[0].setInput(Input.EMPTY);
                            pilot[0].player().stopRiding();
                            pilot[0].teleportTo(level, tug.position().add(2, 0, 0), 90f, 0f);
                            pilot[0].player()
                                    .setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
                            if (leg[0] == Leg.DROPPED) {
                                // The second climb is measured alone, as a trip that never dropped her.
                                tug.setFuel(PodTuning.DEFAULT.shell().fullFuel());
                                tank[0] = litres(tug);
                            }
                            leg[0] = Leg.HOOK;
                        }
                    }
                    case HOOK -> {
                        expect(helper, use(pilot[0], tug) == InteractionResult.SUCCESS, "picking the tug on foot");
                        expect(helper, use(pilot[0], wreck) == InteractionResult.SUCCESS, "hooking the wreck");
                        expect(helper, PodTowing.isTowed(wreck), "the wreck is on the tug's cable");
                        // The cable is still in the hand: a plain click on the towing tug boards it.
                        click(helper, pilot[0], tug);
                        expect(helper, pilot[0].player().getVehicle() == tug, "a click with the cable boards the tug");
                        expect(helper, PodTowing.isTowed(wreck), "and the wreck stays hooked");
                        pilot[0].setInput(Inputs.JUMP);
                        leg[0] = Leg.UP;
                    }
                    case UP -> {
                        pilot[0].setInput(Inputs.JUMP);
                        if (tank[1] == 0f && wreck.getY() > floorY + 60) {
                            tank[1] = 1f;
                            // The cable comes off by a click on the towed pod.
                            pilot[0].player().stopRiding();
                            expect(helper, use(pilot[0], wreck) == InteractionResult.SUCCESS, "taking the cable off");
                            expect(helper, !PodTowing.isTowed(wreck), "the wreck is let go half way up");
                            expect(helper, pilot[0].player().startRiding(tug, true, false), "the pilot boards again");
                            leg[0] = Leg.DROPPED;
                        } else if (tug.getY() >= GROUND + 3 && wreck.getY() >= GROUND - 6) {
                            flew(helper, tug, tank[0]);
                            end.run();
                            helper.succeed();
                        }
                    }
                }
            } catch (RuntimeException failed) {
                end.run();
                throw failed;
            }
        });
    }

    // Stone from under the chamber to the pad's ground, and open air over it, as the colony's pad stands.
    private static void solidGround(TowJobSite site) {
        BlockPos floor = site.floor();
        RoomCarver.carve(
                site.level(),
                floor.getX() - 6,
                floor.getX() + 6,
                floor.getY() - 3,
                site.mouth().getY(),
                floor.getZ() - 5,
                floor.getZ() + 5,
                Blocks.STONE);
        RoomCarver.carve(
                site.level(),
                floor.getX() - 6,
                floor.getX() + 6,
                site.mouth().getY() + 1,
                site.mouth().getY() + 8,
                floor.getZ() - 5,
                floor.getZ() + 5,
                Blocks.AIR);
    }

    // What refuses a shaft: a player's block, a block entity, a hole dug in the yard, and anything alive.
    private static void refusals(GameTestHelper helper, TowJobSite site) {
        ServerLevel level = site.level();
        expect(helper, site.clear(), "whole ground is clear to cut");
        for (BlockState built : List.of(Blocks.COBBLESTONE.defaultBlockState(), Blocks.CHEST.defaultBlockState())) {
            BlockPos at = site.floor().above(20);
            level.setBlockAndUpdate(at, built);
            expect(helper, !site.clear(), "%s under the yard refuses a shaft", built);
            level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
        }
        BlockPos hole = site.mouth().below(2);
        level.setBlockAndUpdate(hole, Blocks.AIR.defaultBlockState());
        expect(helper, !site.clear(), "a hole dug in the yard refuses a shaft");
        level.setBlockAndUpdate(hole, Blocks.STONE.defaultBlockState());
        PodEntity parked =
                spawn(level, PodRegistry.POD, Vec3.atBottomCenterOf(site.mouth().above()));
        expect(helper, !site.clear(), "a pod parked on the spot refuses a shaft");
        parked.discard();
        BlockPos gallery = gallery(site);
        PodEntity miner = spawn(level, PodRegistry.POD, Vec3.atBottomCenterOf(gallery));
        expect(helper, !site.clear(), "a pod parked in a gallery half way down refuses a shaft");
        miner.discard();
        RoomCarver.carve(
                level,
                gallery.getX() - 4,
                gallery.getX() + 4,
                gallery.getY(),
                gallery.getY() + 3,
                gallery.getZ() - 1,
                gallery.getZ() + 1,
                Blocks.STONE);
        expect(helper, site.clear(), "and it is clear again without them");
    }

    // A player's gallery across the shaft, forty rows over the chamber: air to park in, rock under it.
    private static BlockPos gallery(TowJobSite site) {
        BlockPos at = new BlockPos(
                site.mouth().getX(), site.floor().getY() + 40, site.mouth().getZ());
        RoomCarver.carve(
                site.level(),
                at.getX() - 4,
                at.getX() + 4,
                at.getY(),
                at.getY() + 3,
                at.getZ() - 1,
                at.getZ() + 1,
                Blocks.AIR);
        return at;
    }

    private static void cut(TowJobSite site) {
        site.cutMouth();
        for (int y = site.mouth().getY(); y >= site.bottom(); y--) {
            site.cutRow(y);
        }
    }

    // Checks the fuel of the climb measured, with the way down and the level runs to and from the yard added.
    // What went up also went down at no more than that, since the pilot only brakes, and a level second costs
    // the moving rate.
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

    // A right-click as the server runs it: the mods' handlers, then the entity's own use when they pass.
    private static void click(GameTestHelper helper, MockPlayer person, PodEntity pod) {
        InteractionResult result = use(person, pod);
        expect(helper, result == InteractionResult.PASS, "the click is left to the pod, got %s", result);
        pod.interact(person.player(), InteractionHand.MAIN_HAND, Vec3.ZERO);
    }

    private static PodEntity spawn(ServerLevel level, EntityType<PodEntity> type, Vec3 at) {
        PodEntity pod = TestEntities.create(type, level, EntitySpawnReason.TRIGGERED);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }

    private static TowJobSite firstSite(GameTestHelper helper) {
        List<TowJobSite> sites = TowJobSite.all(server(helper));
        expect(helper, !sites.isEmpty(), "the test world has shafts to cut");
        return sites.getFirst();
    }

    // The stand-in ground the shafts are cut in and the job's records, both new: an earlier test's shafts are filled.
    // The yard lies under the dig yard, where other tests dive, so the ground is put back when this test ends (#2334).
    private static void freshYard(GameTestHelper helper) {
        server(helper).getDataStorage().computeIfAbsent(TowJobData.TYPE).forget();
        // Cut progress is kept by shaft, so a test that died mid-cut would leave the next one a half-cut shaft.
        TowJob.forgetCutting();
        List<TowJobSite> sites = TowJobSite.all(server(helper));
        TowJobSite first = sites.getFirst();
        TowJobSite last = sites.getLast();
        ServerLevel level = first.level();
        int x1 = first.floor().getX() - 6;
        int x2 = last.floor().getX() + 6;
        int z1 = first.floor().getZ() - 5;
        int z2 = last.floor().getZ() + 5;
        int ground = first.mouth().getY();
        level.getEntitiesOfClass(
                        Entity.class,
                        new AABB(x1, first.floor().getY() - 3, z1, x2 + 1, ground + 8, z2 + 1),
                        entity -> !(entity instanceof ServerPlayer))
                .forEach(Entity::discard);
        putBackWhenDone(helper, level, x1, x2, first.floor().getY() - 3, ground + 8, z1, z2);
        RoomCarver.carve(level, x1, x2, first.floor().getY() - 3, ground, z1, z2, Blocks.STONE);
        RoomCarver.carve(level, x1, x2, ground + 1, ground + 8, z1, z2, Blocks.AIR);
    }

    // Keeps the yard and the shell the carve seals round it, and puts them back when the test ends, rails, shafts and
    // whatever stands there gone. The game cuts those on a server tick, which no write guard sees.
    private static void putBackWhenDone(
            GameTestHelper helper, ServerLevel level, int x1, int x2, int y1, int y2, int z1, int z2) {
        Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        BlockPos.betweenClosed(x1 - 1, y1 - 1, z1 - 1, x2 + 1, y2 + 1, z2 + 1)
                .forEach(pos -> before.put(pos.immutable(), level.getBlockState(pos)));
        AABB box = new AABB(x1 - 1, y1 - 1, z1 - 1, x2 + 2, y2 + 2, z2 + 2);
        TestCleanups.onFinish(helper, () -> {
            level.getEntitiesOfClass(Entity.class, box, entity -> !(entity instanceof ServerPlayer))
                    .forEach(Entity::discard);
            before.forEach((pos, state) -> {
                if (level.getBlockState(pos) != state) {
                    level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            });
            level.getServer().getDataStorage().computeIfAbsent(TowJobData.TYPE).forget();
        });
    }

    // The later parts of a test: each waits for something and then runs, one at a time, from the test's one tick
    // callback, which may register no other.
    private static final class Steps {
        private @Nullable BooleanSupplier ready;
        private @Nullable Runnable then;
        private String what = "";
        private long since;

        void when(GameTestHelper helper, String awaited, BooleanSupplier condition, Runnable body) {
            what = awaited;
            since = helper.getTick();
            ready = condition;
            then = body;
        }

        void run(GameTestHelper helper) {
            BooleanSupplier condition = ready;
            Runnable body = then;
            if (condition == null || body == null) {
                return;
            }
            if (!condition.getAsBoolean()) {
                expect(helper, helper.getTick() - since < CUT_TICKS, "timed out waiting for %s", what);
                return;
            }
            ready = null;
            then = null;
            body.run();
        }
    }

    // Runs body once the hangar's and the shafts' chunks tick, with the pods the bay held before.
    private static void inHangarAndYard(GameTestHelper helper, BiConsumer<Set<UUID>, Steps> body) {
        List<TowJobSite> sites = TowJobSite.all(server(helper));
        ServerLevel level = firstSite(helper).level();
        boolean[] yard = {false};
        boolean[] done = {false};
        List<Set<UUID>> bay = new ArrayList<>();
        Steps steps = new Steps();
        // The corners too: a shaft is claimed and cut only while every chunk under it ticks its entities.
        List<BlockPos> corners = sites.stream()
                .flatMap(site -> Stream.of(-1, 1)
                        .flatMap(east -> Stream.of(-1, 1)
                                .map(south -> site.floor()
                                        .offset(
                                                east * (TowJobSite.CHAMBER_HALF_EAST + 1),
                                                0,
                                                south * (TowJobSite.CHAMBER_HALF_SOUTH + 1)))))
                .toList();
        FarChunks.awaitAllEntityTicking(helper, level, corners, () -> yard[0] = true);
        inTheHangar(helper, before -> bay.add(before));
        TestTicks.each(helper, () -> {
            // A chunk ticks entities a little before it has loaded the ones saved in it.
            boolean loaded = corners.stream().allMatch(at -> level.areEntitiesLoaded(ChunkPos.pack(at)));
            if (yard[0] && loaded && !bay.isEmpty() && !done[0]) {
                done[0] = true;
                freshYard(helper);
                body.accept(bay.getFirst(), steps);
            }
            steps.run(helper);
        });
    }

    private static long said(List<Component> lines, String key) {
        return lines.stream()
                .filter(line -> line.getContents() instanceof TranslatableContents told
                        && told.getKey().equals(key))
                .count();
    }

    // The job's wrecks of a charter that lie in the shafts.
    private static List<PodEntity> wrecksOf(GameTestHelper helper, CharterId charter) {
        List<PodEntity> wrecks = new ArrayList<>();
        for (TowJobSite site : TowJobSite.all(server(helper))) {
            wrecks.addAll(site.level()
                    .getEntitiesOfClass(
                            PodEntity.class,
                            new AABB(site.floor()).inflate(3),
                            pod -> !pod.isRemoved()
                                    && PodComponents.registration(pod)
                                            .map(registration ->
                                                    registration.owner().equals(charter))
                                            .orElse(false)));
        }
        return wrecks;
    }

    private static PodEntity wreckOf(GameTestHelper helper, CharterId charter) {
        List<PodEntity> wrecks = wrecksOf(helper, charter);
        if (wrecks.size() != 1) {
            throw failure(helper, "one wreck of the charter lies in the shafts, found %s", wrecks.size());
        }
        return wrecks.getFirst();
    }

    private static boolean ownedBy(PodEntity pod, CharterId charter) {
        return PodComponents.registration(pod)
                .map(registration -> registration.owner().equals(charter))
                .orElse(false);
    }

    // Other tests share the bay: only the member's own pods go.
    private static void discardOwn(GameTestHelper helper, Set<UUID> before, MockPlayer member) {
        madeSince(helper, before).stream()
                .filter(pod -> ownedBy(pod, idOf(helper, member)))
                .forEach(PodEntity::discard);
    }

    private static CharterId idOf(GameTestHelper helper, MockPlayer member) {
        return charterOf(helper, member).id();
    }

    // Runs then once every charter's wreck is laid.
    private static void whenLaid(GameTestHelper helper, Steps steps, Runnable then, MockPlayer... members) {
        steps.when(
                helper,
                "the shaft to be cut and the wreck laid",
                () -> Arrays.stream(members)
                        .noneMatch(
                                member -> wrecksOf(helper, idOf(helper, member)).isEmpty()),
                then);
    }

    private static void reachLayerOne(GameTestHelper helper, MockPlayer member) {
        // The messages down there are filed unpaid first, or their bonuses would join the pay this test counts (#2752).
        TransmissionTriggers.passTo(server(helper), idOf(helper, member), 5, Zones.count(5) - 1, true, List.of());
        Charters.recordDeepestPoint(server(helper), idOf(helper, member), 2000);
        expect(helper, charterOf(helper, member).deepestPoint() == 2000, "recording the depth works");
    }

    private static HangarView.Job job(GameTestHelper helper, MockPlayer member, BlockPos console) {
        return HangarTerminal.view(server(helper), member.player(), Optional.of(charterOf(helper, member)), console)
                .job();
    }

    private static PodEntity bringToTheBay(GameTestHelper helper, PodEntity wreck) {
        Vec3 bay = Vec3.atBottomCenterOf(hangarAnchor(helper).offset(2, 0, 2));
        return moved(helper, wreck, server(helper).overworld(), bay);
    }

    private static PodEntity tugOf(GameTestHelper helper, Set<UUID> before, MockPlayer member) {
        List<PodEntity> tugs = madeSince(helper, before).stream()
                .filter(pod -> pod.chassis().isTug() && ownedBy(pod, idOf(helper, member)))
                .toList();
        if (tugs.size() != 1) {
            throw failure(helper, "one tug of theirs is in the bay, found %s", tugs);
        }
        return tugs.getFirst();
    }

    // A record that holds the shaft, with the job open and nothing else of it used.
    private static TowJobData.Job holding(CharterId charter, Optional<UUID> wreck, int spot) {
        return new TowJobData.Job(
                charter, wreck, false, false, Optional.of(spot), false, Optional.empty(), false, Optional.empty());
    }

    // Every shaft held, by charters of nobody and with no wreck to let go.
    private static TowJobData allHeld(GameTestHelper helper) {
        TowJobData full = new TowJobData();
        for (TowJobSite site : TowJobSite.all(server(helper))) {
            full.put(holding(new CharterId(UUID.randomUUID()), Optional.empty(), site.spot()));
        }
        return full;
    }

    // One look of the job at a wreck, now: it looks every few ticks of the pod's age.
    private static void look(PodEntity wreck) {
        wreck.tickCount = 0;
        PodEvents.AFTER_TICK.invoker().afterTick(wreck);
    }

    private static void notTurnedUp(GameTestHelper helper) {
        FuseFinds.get(server(helper)).forget(Building.PAY_OFFICE);
    }

    private static void withPayOffice(GameTestHelper helper, boolean awake, Runnable body) {
        BuildingPower power = new BuildingPower();
        if (awake) {
            power.wake(Building.PAY_OFFICE, 0);
        }
        WorldData.swap(server(helper)).with(BuildingPower.TYPE, power).run(body);
    }

    @GameTest(environment = TownBayEnvironments.TOW_JOB, maxTicks = JOB_TICKS)
    public void aCharterTowsItsWreckHomeByTugAndIsPaidOnceAndNoOtherActionTakesTheWreck(GameTestHelper helper) {
        inHangarAndYard(
                helper,
                (before, steps) -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer hauler = member(helper, "JobHauler");
                    BlockPos console = console(helper, hauler);
                    expect(
                            helper,
                            job(helper, hauler, console).state() == HangarView.JobState.NONE,
                            "a charter that has not drilled down to layer 1 sees no job");
                    expectRefused(helper, act(hauler.player(), console, TowJob.TAKE_JOB), "taking it before that");
                    reachLayerOne(helper, hauler);
                    notTurnedUp(helper);
                    HangarView.Job offered = job(helper, hauler, console);
                    expect(
                            helper,
                            offered.state() == HangarView.JobState.OFFERED && offered.depth() > 0 && offered.fuse(),
                            "then the console offers it with its depth and the fuse, got %s",
                            offered);
                    expectDone(helper, act(hauler.player(), console, TowJob.TAKE_JOB), "taking the job");
                    expectRefused(helper, act(hauler.player(), console, TowJob.TAKE_JOB), "taking it twice");
                    expect(helper, job(helper, hauler, console).freeTug(), "the first tug is free");
                    whenLaid(
                            helper,
                            steps,
                            () -> withFreshWorld(helper, () -> towHome(helper, steps, hauler, before)),
                            hauler);
                }));
    }

    // Takes the free tug, tries every other way to take the wreck, then tows it into the bay and docks.
    private static void towHome(GameTestHelper helper, Steps steps, MockPlayer hauler, Set<UUID> before) {
        foundTheHangar(helper);
        BlockPos console = console(helper, hauler);
        PodEntity wreck = wreckOf(helper, idOf(helper, hauler));
        expect(helper, Wrecks.isWreck(wreck), "it is a wreck");
        expectLocated(helper, hauler);
        use(hauler, wreck);

        long start = balance(helper, hauler);
        expectDone(helper, act(hauler.player(), console, HangarTerminal.BUY_TUG), "taking the free tug");
        PodEntity tug = tugOf(helper, before, hauler);
        expect(helper, balance(helper, hauler) == start, "the first tug costs nothing");
        expect(helper, !job(helper, hauler, console).freeTug(), "only the first tug is free");

        // Beside the console she is in every hangar action's reach, and none of them takes her.
        PodEntity near = bringToTheBay(helper, wreck);
        near.setPos(Vec3.atBottomCenterOf(console.offset(3, 0, 0)));
        deposit(helper, hauler, 1_000);
        long funded = balance(helper, hauler);
        for (var action : List.of(HangarTerminal.RESTORE_WRECK, HangarTerminal.MOVE_PARTS)) {
            expectRefused(helper, act(hauler.player(), console, action), action.getPath() + " on the job's wreck");
        }
        for (var action : List.of(HangarTerminal.SCRAP_WRECK, HangarTerminal.CONFIRM_SCRAP)) {
            expectRefused(
                    helper,
                    MoleSlotTest.press(hauler, console, action, near.getUUID()),
                    action.getPath() + " on the job's wreck");
        }
        expectRefused(
                helper,
                MoleSlotTest.press(hauler, console, HangarTerminal.WRITE_OFF, near.getUUID()),
                "writing off the job's wreck");
        expect(helper, Wrecks.isWreck(near) && !near.isRemoved(), "she is still a wreck");
        expect(helper, balance(helper, hauler) == funded, "and nothing was paid for");
        expect(helper, HoldLoads.add(near, OreRegistry.stack(OreType.IRONIUM)), "a stowed stack");
        PodLining.modify(near, state -> LiningStocks.state(0, 7, 0, false, false));

        BlockPos anchor = hangarAnchor(helper);
        tug.setPos(Vec3.atBottomCenterOf(anchor).add(0, 6, 0));
        near.setPos(Vec3.atBottomCenterOf(anchor).add(1, 3, 0));
        PodTowing.attach(tug, near);
        notTurnedUp(helper);
        expect(helper, hauler.player().startRiding(tug, true, false), "the pilot boards the tug");
        look(near);
        expect(helper, !near.isRemoved(), "a wreck on a tug's cable waits for the tug to dock");
        PodEvents.AFTER_TICK.invoker().afterTick(tug);
        steps.when(helper, "the tug to dock", tug::isRemoved, () -> {
            look(near);
            expect(helper, !near.isRemoved(), "the wreck's pay waits until the tug's lines are read");
            steps.when(
                    helper,
                    "the wreck to be delivered",
                    near::isRemoved,
                    () -> delivered(helper, hauler, before, funded));
        });
    }

    private static void delivered(GameTestHelper helper, MockPlayer hauler, Set<UUID> before, long funded) {
        BlockPos anchor = hangarAnchor(helper);
        expect(
                helper,
                balance(helper, hauler) - funded == HangarTuning.DEFAULT.jobBounty(),
                "the pay comes once: %s to %s",
                funded,
                balance(helper, hauler));
        expect(helper, count(hauler.player(), Building.PAY_OFFICE.fuse()) == 1, "the hauler has the fuse");
        expect(
                helper,
                FuseFinds.get(server(helper)).turnedUp(Building.PAY_OFFICE),
                "so the upgrade terminal sells a replacement from now on");
        expect(
                helper,
                !server(helper)
                        .overworld()
                        .getEntitiesOfClass(
                                ItemEntity.class,
                                new AABB(anchor).inflate(12),
                                item -> item.getItem().is(OreRegistry.item(OreType.IRONIUM)))
                        .isEmpty(),
                "what was stowed in her is left behind, not taken with her");
        expect(
                helper,
                server(helper)
                                .overworld()
                                .getEntitiesOfClass(
                                        ItemEntity.class,
                                        new AABB(anchor).inflate(12),
                                        item -> item.getItem().is(SlagBrick.item()))
                                .stream()
                                .mapToInt(item -> item.getItem().getCount())
                                .sum()
                        == 7,
                "so is the brick a member put in her rack");
        withFreshWorld(helper, () -> {
            BlockPos again = console(helper, hauler);
            expectRefused(helper, act(hauler.player(), again, TowJob.TAKE_JOB), "the job a second time");
            expect(helper, job(helper, hauler, again).state() == HangarView.JobState.NONE, "done is not offered");
            clearFloor(helper);
        });
        discardOwn(helper, before, hauler);
        server(helper)
                .overworld()
                .getEntitiesOfClass(ItemEntity.class, new AABB(anchor).inflate(8))
                .forEach(Entity::discard);
        hauler.leave();
        helper.succeed();
    }

    // Another charter's tug docking is no reason to hold this charter's pay back (#2484).
    @GameTest(environment = TownBayEnvironments.TOW_JOB_DOCKING, maxTicks = JOB_TICKS)
    public void anotherChartersDockingTugDoesNotHoldBackTheJobsPay(GameTestHelper helper) {
        inHangarAndYard(
                helper,
                (before, steps) -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer hauler = member(helper, "JobWaiting");
                    MockPlayer other = member(helper, "JobDocking");
                    BlockPos console = console(helper, hauler);
                    FoundingMoleHangarTest.stand(helper, other, console);
                    reachLayerOne(helper, hauler);
                    expectDone(helper, act(hauler.player(), console, TowJob.TAKE_JOB), "the job");
                    whenLaid(helper, steps, () -> dockThenDeliver(helper, steps, hauler, other), hauler);
                }));
    }

    private static void dockThenDeliver(GameTestHelper helper, Steps steps, MockPlayer hauler, MockPlayer other) {
        PodEntity tug = spawn(server(helper).overworld(), PodRegistry.TUG, Vec3.atBottomCenterOf(hangarAnchor(helper)));
        dockEmpty(helper, steps, other, tug, () -> {
            long start = balance(helper, hauler);
            PodEntity home = bringToTheBay(helper, wreckOf(helper, idOf(helper, hauler)));
            // #2482: a part a member fitted to her on the way is theirs, and stays when she is taken.
            CharterId charter = idOf(helper, hauler);
            PodComponents.install(home, ComponentItems.mint(server(helper), ComponentTrack.DRILL, 1, charter));
            PartLabel fitted = PodComponents.partOf(home, ComponentTrack.DRILL).orElseThrow();
            look(home);
            List<ItemEntity> left = server(helper)
                    .overworld()
                    .getEntitiesOfClass(
                            ItemEntity.class,
                            new AABB(hangarAnchor(helper)).inflate(12),
                            item -> ComponentItems.labelOf(item.getItem()).equals(Optional.of(fitted)));
            expect(helper, left.size() == 1, "the part fitted to the job's wreck should be left, got %s", left);
            left.forEach(Entity::discard);
            expect(
                    helper,
                    home.isRemoved() && balance(helper, hauler) - start == HangarTuning.DEFAULT.jobBounty(),
                    "the wreck is paid for at once: removed %s, paid %s",
                    home.isRemoved(),
                    balance(helper, hauler) - start);
            hauler.leave();
            other.leave();
            clearFloor(helper);
            helper.succeed();
        });
    }

    // A tier 1 locator on the charter's own pod, up the shaft from the chamber, points down to the job's wreck.
    private static void expectLocated(GameTestHelper helper, MockPlayer member) {
        TowJobSite site = TowJobSite.all(server(helper)).stream()
                .filter(found -> !found.level()
                        .getEntitiesOfClass(PodEntity.class, new AABB(found.floor()).inflate(3))
                        .isEmpty())
                .findFirst()
                .orElseThrow(() -> failure(helper, "no shaft holds a wreck"));
        PodEntity pod = spawn(
                site.level(),
                PodRegistry.POD,
                Vec3.atBottomCenterOf(site.floor().above(TowJobSite.HEIGHT + 20)));
        try {
            CharterId charter = idOf(helper, member);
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

    @GameTest(environment = TownBayEnvironments.TOW_JOB_REOPENED, maxTicks = JOB_TICKS)
    public void aLostWreckReopensTheJobAndALaterCharterIsPaidWithoutTheFuse(GameTestHelper helper) {
        inHangarAndYard(
                helper,
                (before, steps) -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer first = member(helper, "JobFirst");
                    MockPlayer second = member(helper, "JobSecond");
                    MockPlayer away = member(helper, "JobAway");
                    BlockPos console = console(helper, first);
                    FoundingMoleHangarTest.stand(helper, second, console);
                    FoundingMoleHangarTest.stand(helper, away, console);
                    reachLayerOne(helper, away);
                    expectDone(helper, act(away.player(), console, TowJob.TAKE_JOB), "the third charter's job");
                    reachLayerOne(helper, first);
                    reachLayerOne(helper, second);
                    expectDone(helper, act(first.player(), console, TowJob.TAKE_JOB), "the first charter's job");
                    expectDone(helper, act(second.player(), console, TowJob.TAKE_JOB), "the second charter's job");
                    whenLaid(
                            helper,
                            steps,
                            () -> withFreshWorld(helper, () -> lost(helper, steps, first, second, away, before)),
                            first,
                            second,
                            away);
                }));
    }

    private static void lost(
            GameTestHelper helper,
            Steps steps,
            MockPlayer first,
            MockPlayer second,
            MockPlayer away,
            Set<UUID> before) {
        foundTheHangar(helper);
        BlockPos console = console(helper, first);
        FoundingMoleHangarTest.stand(helper, second, console);
        PodEntity mine = wreckOf(helper, idOf(helper, first));
        PodEntity theirs = wreckOf(helper, idOf(helper, second));
        expect(helper, !mine.getBoundingBox().intersects(theirs.getBoundingBox()), "each has a shaft of its own");
        expectDone(helper, act(first.player(), console, HangarTerminal.BUY_TUG), "the free tug");
        discardOwn(helper, before, first);

        // Unloaded with its chunk, a wreck is only away.
        FoundingMoleHangarTest.stand(helper, away, console);
        wreckOf(helper, idOf(helper, away)).setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        expectRefused(helper, act(away.player(), console, TowJob.TAKE_JOB), "the job while the wreck is away");
        away.leave();

        // Destroyed, it opens the job again, and the free tug stays used.
        PodEntity third = wreckOf(helper, idOf(helper, second));
        third.discard();
        expectDone(helper, act(second.player(), console, TowJob.TAKE_JOB), "the job again after a lost wreck");

        long start = balance(helper, first);
        mine.discard();
        expectDone(helper, act(first.player(), console, TowJob.TAKE_JOB), "the job again");
        expect(helper, !job(helper, first, console).freeTug(), "and its tug is not free");
        whenLaid(
                helper,
                steps,
                () -> {
                    PodEntity laid = wreckOf(helper, idOf(helper, first));
                    PodEntity inBay = bringToTheBay(helper, laid);
                    PodEntity mole = spawn(
                            server(helper).overworld(),
                            PodRegistry.POD,
                            inBay.position().add(3, 0, 0));
                    mole.setOnGround(true);
                    PodTowing.attach(mole, inBay);
                    withPayOffice(helper, true, () -> look(inBay));
                    mole.discard();
                    expect(
                            helper,
                            inBay.isRemoved()
                                    && balance(helper, first) - start == HangarTuning.DEFAULT.jobBounty()
                                    && count(first.player(), Building.PAY_OFFICE.fuse()) == 0,
                            "with the Pay Office open the job pays and gives no fuse");
                    owedFuse(helper, steps, second);
                    first.leave();
                },
                first,
                second);
    }

    // Delivered with no member there, the fuse is owed, and handed to the next member in the hangar. A cable to a tug
    // that is gone holds nothing.
    private static void owedFuse(GameTestHelper helper, Steps steps, MockPlayer member) {
        PodEntity laid = wreckOf(helper, idOf(helper, member));
        // Down in the chamber's level, the member is not where the wreck is delivered.
        member.teleportTo((ServerLevel) laid.level(), laid.position(), 0, 0);
        PodEntity inBay = bringToTheBay(helper, laid);
        PodEntity tug = spawn(
                server(helper).overworld(), PodRegistry.TUG, inBay.position().add(3, 0, 0));
        PodTowing.attach(tug, inBay);
        tug.discard();
        notTurnedUp(helper);
        withPayOffice(helper, false, () -> look(inBay));
        expect(helper, inBay.isRemoved(), "a wreck on a cable to nothing is home");
        expect(helper, count(member.player(), Building.PAY_OFFICE.fuse()) == 0, "nobody was there to be handed it");
        member.teleportTo(server(helper).overworld(), Vec3.atBottomCenterOf(hangarAnchor(helper)), 0, 0);
        steps.when(
                helper,
                "the owed fuse to be handed over in the hangar",
                () -> count(member.player(), Building.PAY_OFFICE.fuse()) > 0,
                () -> {
                    member.leave();
                    clearFloor(helper);
                    helper.succeed();
                });
    }

    // The fuse the job hands over is the one the Pay Office's real breaker takes.
    @GameTest(environment = SharedEnvironments.COLONY_POWER_CHUNK, maxTicks = JOB_TICKS)
    public void theJobsFuseInThePayOfficesBreakerWakesIt(GameTestHelper helper) {
        inHangarAndYard(
                helper,
                (before, steps) -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer hauler = member(helper, "JobBreaker");
                    BlockPos console = console(helper, hauler);
                    notTurnedUp(helper);
                    knock(helper, hauler);
                    reachLayerOne(helper, hauler);
                    knock(helper, hauler);
                    expectDone(helper, act(hauler.player(), console, TowJob.TAKE_JOB), "taking the job");
                    knock(helper, hauler);
                    whenLaid(
                            helper,
                            steps,
                            () -> {
                                String shut = Building.PAY_OFFICE.doorLineKey();
                                for (String key : List.of(shut + ".reach", shut + ".job", shut + ".taken")) {
                                    expect(
                                            helper,
                                            hauler.actionBarMessages().stream()
                                                    .anyMatch(line -> line.getContents()
                                                                    instanceof TranslatableContents told
                                                            && told.getKey().equals(key)),
                                            "the breaker should have said %s, it said %s",
                                            key,
                                            hauler.actionBarMessages());
                                }
                                wakeWithIt(helper, hauler);
                            },
                            hauler);
                }));
    }

    // An empty hand on the Pay Office's breaker, in a lit town where it is shut.
    private static void knock(GameTestHelper helper, MockPlayer mock) {
        MinecraftServer server = server(helper);
        WorldData.swap(server)
                .with(TownPower.TYPE, TownPowers.on())
                .run(() -> withPayOffice(
                        helper, false, () -> BuildingTest.use(server.overworld(), mock.player(), breaker(helper))));
    }

    private static BlockPos breaker(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        return Colony.placed(server)
                .orElseThrow()
                .center()
                .offset(Objects.requireNonNull(
                                ColonyLayout.read(server)
                                        .power()
                                        .orElseThrow()
                                        .buildings()
                                        .get(Building.PAY_OFFICE.id()),
                                "the Pay Office has a site")
                        .breaker());
    }

    private static void wakeWithIt(GameTestHelper helper, MockPlayer hauler) {
        MinecraftServer server = server(helper);
        BlockPos breaker = breaker(helper);
        PodEntity home = bringToTheBay(helper, wreckOf(helper, idOf(helper, hauler)));
        notTurnedUp(helper);
        try {
            WorldData.swap(server)
                    .with(TownPower.TYPE, TownPowers.on())
                    .run(() -> withPayOffice(helper, false, () -> {
                        // Back from the breaker: the fuse is handed to somebody in the hangar.
                        hauler.teleportTo(server.overworld(), Vec3.atBottomCenterOf(hangarAnchor(helper)), 0, 0);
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
                    }));
        } finally {
            // The breaker drew the town from the swapped state: draw it again from the world's own.
            TownLights.draw(server, TownPower.get(server));
        }
        hauler.leave();
        clearFloor(helper);
        helper.succeed();
    }

    // With every shaft held and nobody to free one from, the console says so.
    @GameTest(maxTicks = JOB_TICKS)
    public void withNoShaftFreeTheConsoleSaysSo(GameTestHelper helper) {
        inHangarAndYard(helper, (before, steps) -> {
            TowJobData full = allHeld(helper);
            withFreshWorld(helper, () -> {
                foundTheHangar(helper);
                MockPlayer late = member(helper, "JobLate");
                BlockPos console = console(helper, late);
                reachLayerOne(helper, late);
                WorldData.swap(server(helper))
                        .with(TowJobData.TYPE, full)
                        .run(() -> expectRefused(
                                helper, act(late.player(), console, TowJob.TAKE_JOB), "a job with no shaft free"));
                late.leave();
                clearFloor(helper);
            });
            helper.succeed();
        });
    }

    // Somebody in the shaft stops the cut, before it starts and half way down, over a restart too.
    @GameTest(environment = "deepcharter-test:tow_job_c", maxTicks = JOB_TICKS)
    public void theCutWaitsForWhoeverIsInTheShaft(GameTestHelper helper) {
        inHangarAndYard(
                helper,
                (before, steps) -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer digger = member(helper, "JobDigger");
                    console(helper, digger);
                    reachLayerOne(helper, digger);
                    steps.when(
                            helper,
                            "the offer",
                            () -> said(digger.chatMessages(), "deepcharter.hangar.job.offer") > 0,
                            () -> parkBeforeTheCut(helper, steps, digger));
                }));
    }

    private static void parkBeforeTheCut(GameTestHelper helper, Steps steps, MockPlayer digger) {
        TowJobSite site = firstSite(helper);
        BlockPos console = console(helper, digger);
        BlockPos gallery = gallery(site);
        withFreshWorld(helper, () -> {
            foundTheHangar(helper);
            expectDone(helper, act(digger.player(), console, TowJob.TAKE_JOB), "the job");
        });
        PodEntity parked = spawn(site.level(), PodRegistry.POD, Vec3.atBottomCenterOf(gallery));
        long since = helper.getTick();
        BlockPos rail = site.mouth().offset(0, 2, TowJobSite.SHAFT_HALF + 1);
        steps.when(helper, "the cut to wait", () -> helper.getTick() - since > 20, () -> {
            expect(helper, site.level().getBlockState(rail).isAir(), "nothing is cut with a pod down there");
            expect(
                    helper,
                    job(helper, digger, console).state() == HangarView.JobState.CLEARING,
                    "and the console says the shaft is being cleared");
            parked.discard();
            steps.when(
                    helper,
                    "the cut to begin",
                    () -> !site.level().getBlockState(rail).isAir(),
                    () -> parkDuringTheCut(helper, steps, digger, site, gallery));
        });
    }

    private static void parkDuringTheCut(
            GameTestHelper helper, Steps steps, MockPlayer digger, TowJobSite site, BlockPos gallery) {
        ServerLevel level = site.level();
        PodEntity parked = spawn(level, PodRegistry.POD, Vec3.atBottomCenterOf(gallery));
        BlockPos placed = new BlockPos(gallery.getX(), gallery.getY() + 4, gallery.getZ());
        level.setBlockAndUpdate(placed, Blocks.CHEST.defaultBlockState());
        long since = helper.getTick();
        steps.when(helper, "the cut to reach the pod", () -> helper.getTick() - since > 60, () -> {
            stillParked(helper, parked, gallery, site, digger);
            expect(helper, level.getBlockState(placed).isAir(), "a chest placed since the check is cleared");
            expect(
                    helper,
                    !level.getEntitiesOfClass(
                                    ItemEntity.class,
                                    new AABB(site.floor()).inflate(4).expandTowards(0, 100, 0),
                                    item -> item.getItem().is(Items.CHEST))
                            .isEmpty(),
                    "and dropped, not deleted");
            TowJob.forgetCutting();
            long restarted = helper.getTick();
            steps.when(helper, "the restarted cut", () -> helper.getTick() - restarted > 30, () -> {
                stillParked(helper, parked, gallery, site, digger);
                parked.discard();
                whenLaid(
                        helper,
                        steps,
                        () -> {
                            expect(
                                    helper,
                                    wrecksOf(helper, idOf(helper, digger)).size() == 1,
                                    "one wreck is laid");
                            digger.leave();
                            clearFloor(helper);
                            helper.succeed();
                        },
                        digger);
            });
        });
    }

    private static void stillParked(
            GameTestHelper helper, PodEntity parked, BlockPos gallery, TowJobSite site, MockPlayer digger) {
        expect(
                helper,
                !parked.isRemoved() && Math.abs(parked.getY() - gallery.getY()) < 0.5,
                "the parked pod is not dropped: y %s, parked at %s",
                parked.getY(),
                gallery.getY());
        expect(helper, !site.level().getBlockState(gallery.below()).isAir(), "its floor is still there");
        expect(helper, wrecksOf(helper, idOf(helper, digger)).isEmpty(), "no wreck is laid yet");
    }

    // With every shaft taken, only one nobody can miss is let go; and the job's rules for its tug.
    @GameTest(environment = TownBayEnvironments.TOW_JOB_GIVEN_BACK, maxTicks = JOB_TICKS)
    public void aShaftIsLetGoOnlyWhenUntouchedAndTheJobsTugIsGivenBackUnused(GameTestHelper helper) {
        inHangarAndYard(
                helper,
                (before, steps) -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer presser = member(helper, "JobPresser");
                    MockPlayer holder = member(helper, "JobHolder");
                    BlockPos console = console(helper, presser);
                    FoundingMoleHangarTest.stand(helper, holder, console);
                    reachLayerOne(helper, presser);
                    TowJobSite site = firstSite(helper);
                    CharterId gone = new CharterId(UUID.randomUUID());
                    release(helper, presser, console, gone, wreck -> {}, true, "an untouched wreck, nobody online");
                    release(helper, presser, console, idOf(helper, holder), wreck -> {}, false, "its crew online");
                    release(
                            helper,
                            presser,
                            console,
                            gone,
                            wreck -> wreck.setPos(site.wreckPos().add(4, 0, 0)),
                            false,
                            "a wreck moved");
                    release(
                            helper,
                            presser,
                            console,
                            gone,
                            wreck -> expect(
                                    helper, HoldLoads.add(wreck, OreRegistry.stack(OreType.IRONIUM)), "a stowed stack"),
                            false,
                            "something stowed in it");
                    release(
                            helper,
                            presser,
                            console,
                            gone,
                            wreck -> {
                                // #2482: a member fitted a part to her where she lies and left.
                                PodComponents.register(wreck, gone);
                                PodComponents.install(
                                        wreck, ComponentItems.mint(server(helper), ComponentTrack.DRILL, 1, gone));
                            },
                            false,
                            "a part fitted to it");
                    MockPlayer near = member(helper, "JobNear");
                    near.teleportTo(site.level(), site.wreckPos().add(2, 0, 0), 0, 0);
                    release(helper, presser, console, gone, wreck -> {}, false, "a player near");
                    near.leave();
                    holder.leave();
                    tugRules(helper, steps, presser, console, before);
                }));
    }

    // Takes the job with every shaft held, the first by holder with its wreck as laid and then disturbed.
    private static void release(
            GameTestHelper helper,
            MockPlayer presser,
            BlockPos console,
            CharterId holder,
            Consumer<PodEntity> disturb,
            boolean letGo,
            String what) {
        List<TowJobSite> sites = TowJobSite.all(server(helper));
        TowJobSite site = sites.getFirst();
        BlockPos floor = site.floor();
        RoomCarver.carve(
                site.level(),
                floor.getX() - 3,
                floor.getX() + 6,
                floor.getY(),
                floor.getY() + 3,
                floor.getZ() - 2,
                floor.getZ() + 2,
                Blocks.AIR);
        PodEntity wreck = spawn(site.level(), PodRegistry.POD, site.wreckPos());
        wreck.setHull(0f);
        disturb.accept(wreck);
        TowJobData full = new TowJobData();
        full.markCut(site.spot());
        for (TowJobSite taken : sites) {
            boolean first = taken.spot() == site.spot();
            full.put(holding(
                    first ? holder : new CharterId(UUID.randomUUID()),
                    first ? Optional.of(wreck.getUUID()) : Optional.empty(),
                    taken.spot()));
        }
        WorldData.swap(server(helper)).with(TowJobData.TYPE, full).run(() -> {
            Optional<TerminalRefusal> result = act(presser.player(), console, TowJob.TAKE_JOB);
            if (letGo) {
                expectDone(helper, result, what);
                expect(helper, wreck.isRemoved(), "%s: the old wreck goes", what);
            } else {
                expectRefused(helper, result, what);
                expect(helper, !wreck.isRemoved(), "%s: the wreck stays", what);
            }
        });
        wreck.discard();
    }

    private static void tugRules(
            GameTestHelper helper, Steps steps, MockPlayer presser, BlockPos console, Set<UUID> before) {
        MinecraftServer server = server(helper);
        expectDone(helper, act(presser.player(), console, HangarTerminal.TAKE_MOLE), "a working Mole");
        expectRefused(
                helper,
                act(presser.player(), console, HangarTerminal.BUY_TUG),
                "a paid tug while the job with its free one is on offer");

        // With no shaft to be had the job cannot be taken, so a tug is sold for a crewmate's wreck.
        deposit(helper, presser, 1_000);
        long funded = balance(helper, presser);
        WorldData.swap(server)
                .with(TowJobData.TYPE, allHeld(helper))
                .run(() -> expectDone(
                        helper, act(presser.player(), console, HangarTerminal.BUY_TUG), "a tug with no shaft free"));
        expect(
                helper,
                funded - balance(helper, presser) == HangarTuning.DEFAULT.tugPrice(),
                "at its price, got %s",
                funded - balance(helper, presser));
        tugOf(helper, before, presser).discard();

        expectDone(helper, act(presser.player(), console, TowJob.TAKE_JOB), "the job");
        expectDone(helper, act(presser.player(), console, HangarTerminal.BUY_TUG), "the free tug");
        PodEntity tug = tugOf(helper, before, presser);
        expect(helper, !job(helper, presser, console).freeTug(), "the free tug is out");

        TowJobSite site = firstSite(helper);
        PodEntity below = moved(helper, tug, site.level(), site.wreckPos());
        expectDone(helper, act(presser.player(), console, HangarTerminal.BUY_TUG), "a second tug, no cap");
        tugOf(helper, before, presser).discard();

        BlockPos anchor = hangarAnchor(helper);
        PodEntity up = moved(
                helper, below, server.overworld(), Vec3.atBottomCenterOf(anchor).add(0, 40, 0));
        dockEmpty(helper, steps, presser, up, () -> {
            freeAgain(helper, presser, console);
            buyAndDockAgain(helper, steps, presser, console, before);
        });
    }

    // Out of the bay and back with nothing in tow, its pilot aboard: it docks.
    private static void dockEmpty(GameTestHelper helper, Steps steps, MockPlayer pilot, PodEntity tug, Runnable then) {
        Vec3 bay = Vec3.atBottomCenterOf(hangarAnchor(helper));
        tug.setPos(bay.add(0, 40, 0));
        PodEvents.AFTER_TICK.invoker().afterTick(tug);
        tug.setPos(bay.add(0, 1, 0));
        expect(helper, pilot.player().startRiding(tug, true, false), "the pilot boards the tug");
        steps.when(helper, "the empty tug to dock", tug::isRemoved, then);
    }

    // The next tug is free again, and the docked one left no cable behind, on the floor or on its pilot.
    private static void freeAgain(GameTestHelper helper, MockPlayer presser, BlockPos console) {
        // Docking put its pilot out in the bay, away from the console.
        FoundingMoleHangarTest.stand(helper, presser, console);
        withFreshWorld(helper, () -> {
            foundTheHangar(helper);
            expect(helper, job(helper, presser, console).freeTug(), "the next tug is free again");
        });
        expect(helper, cablesOnTheFloor(helper) == 0, "no cable in the bay, got %s", cablesOnTheFloor(helper));
        expect(helper, count(presser.player(), PodRegistry.TOW_CABLE) == 0, "and none on the pilot");
    }

    private static int cablesOnTheFloor(GameTestHelper helper) {
        return server(helper)
                .overworld()
                .getEntitiesOfClass(
                        ItemEntity.class,
                        new AABB(hangarAnchor(helper)).inflate(HangarTuning.DEFAULT.bayRadius() + 4),
                        item -> item.getItem().is(PodRegistry.TOW_CABLE))
                .size();
    }

    // A second round is as the first. A third, with the cable taken out of the hold, uses the free tug up.
    private static void buyAndDockAgain(
            GameTestHelper helper, Steps steps, MockPlayer presser, BlockPos console, Set<UUID> before) {
        withFreshWorld(helper, () -> {
            foundTheHangar(helper);
            expectDone(helper, act(presser.player(), console, HangarTerminal.BUY_TUG), "the free tug again");
        });
        // With something in its hold, a free tug's docking line says both: the next is free, and pick it up.
        PodEntity loaded = tugOf(helper, before, presser);
        loaded.cargo().stow(loaded, HoldReason.GEAR, new ItemStack(Items.COAL));
        AABB floor = new AABB(hangarAnchor(helper)).inflate(HangarTuning.DEFAULT.bayRadius() + 4);
        TestCleanups.onFinish(
                helper,
                () -> server(helper)
                        .overworld()
                        .getEntitiesOfClass(
                                ItemEntity.class, floor, item -> item.getItem().is(Items.COAL))
                        .forEach(ItemEntity::discard));
        dockEmpty(helper, steps, presser, loaded, () -> {
            expect(
                    helper,
                    CueLines.told(presser.actionBarMessages(), "deepcharter.hangar.tug_left_free") > 0,
                    "a free tug that left a load should say so, was told %s",
                    presser.actionBarMessages());
            freeAgain(helper, presser, console);
            withFreshWorld(helper, () -> {
                foundTheHangar(helper);
                expectDone(helper, act(presser.player(), console, HangarTerminal.BUY_TUG), "a third");
            });
            // The cable in the pilot's pack, as the line tells them to take it, goes with the tug as well.
            PodEntity packed = tugOf(helper, before, presser);
            expect(
                    helper,
                    packed.cargo().takeOne(packed, HoldReason.GEAR, PodRegistry.TOW_CABLE),
                    "its cable is taken out");
            presser.player().getInventory().add(new ItemStack(PodRegistry.TOW_CABLE));
            dockEmpty(helper, steps, presser, packed, () -> {
                freeAgain(helper, presser, console);
                towOtherThenDock(helper, steps, presser, console, before);
            });
        });
    }

    // A free tug that has towed any other wreck is used up, cable and all.
    private static void towOtherThenDock(
            GameTestHelper helper, Steps steps, MockPlayer presser, BlockPos console, Set<UUID> before) {
        withFreshWorld(helper, () -> {
            foundTheHangar(helper);
            expectDone(helper, act(presser.player(), console, HangarTerminal.BUY_TUG), "the free tug once more");
        });
        PodEntity busy = tugOf(helper, before, presser);
        PodEntity other = spawn(
                server(helper).overworld(), PodRegistry.POD, busy.position().add(3, 0, 0));
        other.setHull(0f);
        PodTowing.attach(busy, other);
        busy.tickCount = 0;
        PodEvents.AFTER_TICK.invoker().afterTick(busy);
        PodTowing.detach(other);
        other.discard();
        dockEmpty(helper, steps, presser, busy, () -> {
            FoundingMoleHangarTest.stand(helper, presser, console);
            withFreshWorld(helper, () -> {
                foundTheHangar(helper);
                expect(helper, !job(helper, presser, console).freeTug(), "a tug used on another wreck is used up");
                expectDone(helper, act(presser.player(), console, HangarTerminal.BUY_TUG), "a paid one");
            });
            {
                PodEntity bare = tugOf(helper, before, presser);
                expect(
                        helper,
                        bare.cargo().takeOne(bare, HoldReason.GEAR, PodRegistry.TOW_CABLE),
                        "its cable is taken out");
                dockEmpty(helper, steps, presser, bare, () -> {
                    long funded = balance(helper, presser);
                    FoundingMoleHangarTest.stand(helper, presser, console);
                    withFreshWorld(helper, () -> {
                        foundTheHangar(helper);
                        expect(helper, !job(helper, presser, console).freeTug(), "a tug without its cable is used up");
                        expectDone(helper, act(presser.player(), console, HangarTerminal.BUY_TUG), "a tug for money");
                    });
                    expect(
                            helper,
                            funded - balance(helper, presser) == HangarTuning.DEFAULT.tugPrice(),
                            "the next one costs its price, got %s",
                            funded - balance(helper, presser));
                    discardOwn(helper, before, presser);
                    presser.leave();
                    clearFloor(helper);
                    helper.succeed();
                });
            }
        });
    }

    private static PodEntity moved(GameTestHelper helper, PodEntity pod, ServerLevel level, Vec3 to) {
        Entity moved =
                pod.teleport(new TeleportTransition(level, to, Vec3.ZERO, 0f, 0f, TeleportTransition.DO_NOTHING));
        if (!(moved instanceof PodEntity there)) {
            throw failure(helper, "the pod should be moved, got %s", moved);
        }
        return there;
    }

    @GameTest(environment = "deepcharter-test:tow_job_f", maxTicks = JOB_TICKS)
    public void aFuelledTugOutOfTheLoadedWorldIsNotCalledDry(GameTestHelper helper) {
        inHangarAndYard(
                helper,
                (before, steps) -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = server(helper);
                    WorldData.swap(server)
                            .with(TowJobData.TYPE, new TowJobData())
                            .run(() -> {
                                MockPlayer hauler = member(helper, "FarTug");
                                BlockPos console = console(helper, hauler);
                                reachLayerOne(helper, hauler);
                                expectDone(helper, act(hauler.player(), console, TowJob.TAKE_JOB), "the job");
                                expectDone(helper, act(hauler.player(), console, HangarTerminal.BUY_TUG), "a tug");
                                tugOf(helper, before, hauler).setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                                noLine(helper, hauler, "the only tug, fuelled, out of the loaded world");
                                discardOwn(helper, before, hauler);
                                hauler.leave();
                            });
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    // ADR 0208: the job's steps are on the objective line, for the one doing it and not for a crewmate by.
    @GameTest(environment = "deepcharter-test:tow_job_e", maxTicks = JOB_TICKS)
    public void theObjectiveLineNamesEachStepToTheOneDoingIt(GameTestHelper helper) {
        inHangarAndYard(
                helper,
                (before, steps) -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer hauler = member(helper, "JobLine");
                    MockPlayer friend = MockPlayers.join(helper, "JobFriend");
                    MinecraftServer server = server(helper);
                    expect(
                            helper,
                            Charters.apply(server, friend.player().getUUID(), idOf(helper, hauler))
                                    .isEmpty(),
                            "the friend applies");
                    expect(
                            helper,
                            Charters.approve(
                                            server,
                                            hauler.player().getUUID(),
                                            friend.player().getUUID())
                                    .isEmpty(),
                            "and is taken on");
                    BlockPos console = console(helper, hauler);
                    reachLayerOne(helper, hauler);
                    notTurnedUp(helper);
                    noLine(helper, hauler, "before the job is taken");
                    // A tug of their own, bought before the job: dry, the free one they are owed is the way on.
                    expectDone(helper, act(hauler.player(), console, HangarTerminal.BUY_TUG), "a paid tug");
                    PodEntity paid = tugOf(helper, before, hauler);
                    paid.setStranded(true);
                    expectDone(helper, act(hauler.player(), console, TowJob.TAKE_JOB), "the job");
                    line(helper, hauler, "get_tug", "the only tug dry, the free one still owed");
                    paid.discard();
                    line(helper, hauler, "get_tug", "no tug yet");
                    noLine(helper, friend, "a friend by, with no tug and no cable");
                    friend.player().getInventory().add(new ItemStack(PodRegistry.TOW_CABLE));
                    noLine(helper, friend, "a crewmate in town with a cable");
                    FoundingMoleHangarTest.stand(helper, friend, console);
                    expectDone(helper, act(friend.player(), console, HangarTerminal.TAKE_MOLE), "their own Mole");
                    PodEntity theirs = Hangar.moleOf(
                                    server(helper), friend.player().getUUID())
                            .orElseThrow(() -> failure(helper, "their Mole is in the bay"));
                    theirs.damageHull(theirs.maxHull());
                    noLine(helper, friend, "the owner of a wrecked Mole in town with a cable");
                    theirs.discard();
                    friend.player().getInventory().clearContent();
                    hauler.player().getInventory().add(new ItemStack(PodRegistry.TOW_CABLE));
                    line(helper, hauler, "get_tug", "the taker with a cable and no tug");
                    hauler.player().getInventory().clearContent();
                    whenLaid(
                            helper,
                            steps,
                            () -> {
                                withFreshWorld(helper, () -> {
                                    foundTheHangar(helper);
                                    walkTheLines(helper, hauler, friend, before);
                                });
                                helper.succeed();
                            },
                            hauler);
                }));
    }

    private static void walkTheLines(GameTestHelper helper, MockPlayer hauler, MockPlayer friend, Set<UUID> before) {
        MinecraftServer server = server(helper);
        BlockPos console = console(helper, hauler);
        TowJobSite site = firstSite(helper);
        PodEntity wreck = wreckOf(helper, idOf(helper, hauler));
        expectDone(helper, act(hauler.player(), console, HangarTerminal.BUY_TUG), "the free tug");
        PodEntity tug = tugOf(helper, before, hauler);
        line(helper, hauler, "board", "the tug is in the bay");
        hauler.player().getInventory().add(new ItemStack(PodRegistry.TOW_CABLE));
        line(helper, hauler, "board", "in the bay with the cable in the pack");
        hauler.player().getInventory().clearContent();
        hauler.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
        line(helper, hauler, "board_cable", "in the bay with the cable in hand");
        hauler.player().getInventory().clearContent();
        expect(helper, hauler.player().startRiding(tug, true, false), "boarding");
        line(helper, hauler, "dive", "at the controls, above ground");

        hauler.player().stopRiding();
        PodEntity below = moved(helper, tug, site.level(), Vec3.atBottomCenterOf(site.floor()));
        hauler.teleportTo(site.level(), Vec3.atBottomCenterOf(site.floor().offset(2, 0, 0)), 0, 0);
        expect(helper, hauler.player().startRiding(below, true, false), "boarding below");
        below.setOnGround(false);
        line(helper, hauler, "brake", "falling down the shaft");
        below.setOnGround(true);
        line(helper, hauler, "take_cable", "landed, seated, no cable");
        below.setStranded(true);
        expect(
                helper,
                ObjectiveLine.decide(server, hauler.player())
                        .filter(verdict -> verdict.state() == ObjectiveState.DRIVING_DRY)
                        .isPresent(),
                "a dry tug says so, before the job");
        below.setStranded(false);
        hauler.player().getInventory().add(new ItemStack(PodRegistry.TOW_CABLE));
        line(helper, hauler, "get_out", "landed with the cable");
        hauler.player().stopRiding();
        line(helper, hauler, "hook", "on foot with the cable");
        hauler.player().getInventory().clearContent();
        line(helper, hauler, "sneak_cable", "on foot without it");
        PodTowing.attach(below, wreck);
        below.setStranded(true);
        line(helper, hauler, "bring_fuel", "the tug dry with the wreck on its cable, no fuel in the pack");
        below.setStranded(false);
        PodTowing.detach(wreck);
        noLine(helper, friend, "a friend, whatever the hauler does");
        hauler.player().setPos(Vec3.atBottomCenterOf(hangarAnchor(helper)));
        hauler.teleportTo(server.overworld(), Vec3.atBottomCenterOf(hangarAnchor(helper)), 0, 0);
        line(helper, hauler, "tug_down", "the tug down the shaft, its owner in the yard");
        below.setStranded(true);
        line(helper, hauler, "new_tug", "the only tug dry, the free one had");
        expect(
                helper,
                TowObjective.of(server, hauler.player())
                        .flatMap(TowObjective::where)
                        .isPresent(),
                "the line for a dry tug has a target");
        hauler.player().getInventory().add(new ItemStack(Items.COAL));
        line(helper, hauler, "fill_tug", "the only tug dry, with fuel in the pack");
        hauler.player().getInventory().clearContent();
        below.setStranded(false);
        hauler.teleportTo(site.level(), Vec3.atBottomCenterOf(site.floor().offset(2, 0, 0)), 0, 0);
        droppedWreck(helper, hauler, friend, site, below, wreck);
        friend.teleportTo(site.level(), Vec3.atBottomCenterOf(site.floor().offset(2, 0, 1)), 0, 0);
        friend.player().getInventory().add(new ItemStack(PodRegistry.TOW_CABLE));
        line(helper, friend, "hook", "a crewmate in the chamber with a cable");
        friend.player().getInventory().clearContent();

        FoundingMoleHangarTest.stand(helper, hauler, console);
        expectDone(helper, act(hauler.player(), console, HangarTerminal.BUY_TUG), "another tug");
        PodEntity next =
                moved(helper, tugOf(helper, before, hauler), site.level(), Vec3.atBottomCenterOf(site.floor()));
        hauler.teleportTo(site.level(), Vec3.atBottomCenterOf(site.floor().offset(2, 0, 0)), 0, 0);
        // The new tug lies in the shaft too, so the wreck put back there is looked up by its id.
        PodEntity back = TestEntities.require(site.level(), wreck.getUUID(), PodEntity.class);
        data(helper)
                .put(new TowJobData.Job(
                        idOf(helper, hauler),
                        Optional.of(back.getUUID()),
                        false,
                        true,
                        Optional.of(site.spot()),
                        false,
                        Optional.empty(),
                        true,
                        Optional.of(hauler.player().getUUID())));
        PodTowing.attach(next, back);
        line(helper, hauler, "board", "hooked, on foot");
        expect(helper, hauler.player().startRiding(next, true, false), "boarding to climb");
        line(helper, hauler, "climb_hatch", "hooked, at the controls");
        Vec3 hooked = back.position();
        back.setPos(hooked.add(0, 40, 0));
        expect(
                helper,
                ObjectiveLine.decide(server(helper), hauler.player())
                        .filter(verdict -> verdict.state() == ObjectiveState.TOW_STUCK)
                        .isPresent(),
                "a job's wreck that lags is not told as hooked");
        back.setPos(hooked);
        hauler.player().stopRiding();
        PodTowing.detach(back);

        // Delivered with the fuse owed, then carried.
        TowJobData data = data(helper);
        UUID taker = hauler.player().getUUID();
        data.put(new TowJobData.Job(
                idOf(helper, hauler),
                Optional.empty(),
                true,
                true,
                Optional.empty(),
                true,
                Optional.empty(),
                true,
                Optional.of(taker)));
        line(helper, hauler, "fuse_owed", "owed");
        expect(helper, hauler.player().startRiding(next, true, false), "boarding with the fuse owed");
        noLine(helper, hauler, "the fuse is for somebody on foot");
        hauler.player().stopRiding();
        data.put(new TowJobData.Job(
                idOf(helper, hauler),
                Optional.empty(),
                true,
                true,
                Optional.empty(),
                false,
                Optional.empty(),
                true,
                Optional.of(taker)));
        noLine(helper, hauler, "done, with no fuse in the pack");
        hauler.player().getInventory().add(new ItemStack(Building.PAY_OFFICE.fuse()));
        withPayOffice(helper, false, () -> line(helper, hauler, "fit_fuse", "carrying the fuse"));
        hauler.player().getInventory().clearContent();
        next.discard();
        back.discard();
        discardOwn(helper, before, hauler);
        hauler.leave();
        friend.leave();
        clearFloor(helper);
    }

    // The wreck unhooked in the yard: the line points at it, not down the shaft. Then the job's tug as somebody else's.
    private static void droppedWreck(
            GameTestHelper helper,
            MockPlayer hauler,
            MockPlayer friend,
            TowJobSite site,
            PodEntity tug,
            PodEntity wreck) {
        MinecraftServer server = server(helper);
        Vec3 yard = Vec3.atBottomCenterOf(hangarAnchor(helper)).add(30, 0, 0);
        PodEntity lying = moved(helper, wreck, server.overworld(), yard);
        PodEntity up = moved(helper, tug, server.overworld(), yard.add(40, 0, 0));
        hauler.teleportTo(server.overworld(), yard.add(40, 0, 2), 0, 0);
        expect(helper, hauler.player().startRiding(up, true, false), "boarding away from it");
        line(helper, hauler, "fly_to_wreck", "the wreck dropped in the yard");
        hauler.player().stopRiding();
        up.setPos(yard.add(4, 0, 0));
        hauler.teleportTo(server.overworld(), yard.add(2, 0, 2), 0, 0);
        line(helper, hauler, "sneak_cable", "at the dropped wreck with the tug");
        hauler.player().getInventory().add(new ItemStack(PodRegistry.TOW_CABLE));
        line(helper, hauler, "hook", "and with the cable");
        hauler.player().getInventory().clearContent();

        // The wreck in the bay, off its cable: nothing to say while the pay is coming.
        lying.setPos(Vec3.atBottomCenterOf(hangarAnchor(helper)));
        noLine(helper, hauler, "the wreck is home");
        lying.setPos(yard);

        TowJobData data = server.getDataStorage().computeIfAbsent(TowJobData.TYPE);
        data.put(new TowJobData.Job(
                idOf(helper, hauler),
                Optional.of(lying.getUUID()),
                false,
                true,
                Optional.of(site.spot()),
                false,
                Optional.of(up.getUUID()),
                true,
                Optional.of(friend.player().getUUID())));
        friend.player().getInventory().clearContent();
        friend.teleportTo(server.overworld(), Vec3.atBottomCenterOf(hangarAnchor(helper)), 0, 0);
        noLine(helper, friend, "the taker while a crewmate has the job's tug");
        // A tug the crewmate bought once the free one was gone counts too, when it has left the bay.
        data.put(new TowJobData.Job(
                idOf(helper, hauler),
                Optional.of(lying.getUUID()),
                false,
                true,
                Optional.of(site.spot()),
                false,
                Optional.empty(),
                true,
                Optional.of(friend.player().getUUID())));
        PodTug.markLaunched(up);
        noLine(helper, friend, "the taker while a crewmate flies a tug of their own");
        up.setStranded(true);
        line(helper, friend, "get_tug", "that tug dry and left");
        up.setStranded(false);
        Vec3 away = up.position();
        up.setPos(Vec3.atBottomCenterOf(hangarAnchor(helper)));
        line(helper, friend, "get_tug", "that tug back in the bay with nobody aboard");
        up.setPos(away);
        up.discard();
        line(helper, friend, "get_tug", "the job's tug destroyed");
        moved(helper, lying, site.level(), site.wreckPos());
    }

    private static TowJobData data(GameTestHelper helper) {
        return server(helper).getDataStorage().computeIfAbsent(TowJobData.TYPE);
    }

    private static void line(GameTestHelper helper, MockPlayer member, String key, String when) {
        Optional<TowObjective> found = TowObjective.of(server(helper), member.player());
        String got = found.map(step -> step.text().getContents() instanceof TranslatableContents words
                        ? words.getKey().replace("deepcharter.objective.tow_job.", "")
                        : "?")
                .orElse("nothing");
        expect(helper, got.equals(key), "%s: the line should be %s, got %s", when, key, got);
        expect(
                helper,
                ObjectiveLine.decide(server(helper), member.player())
                        .filter(verdict -> verdict.state() == ObjectiveState.TOW_JOB)
                        .isPresent(),
                "%s: and it is the objective line",
                when);
    }

    private static void noLine(GameTestHelper helper, MockPlayer member, String when) {
        Optional<TowObjective> found = TowObjective.of(server(helper), member.player());
        expect(helper, found.isEmpty(), "%s: no line of the job, got %s", when, found);
    }

    @GameTest
    public void theJobsRecordSurvivesASaveAndAnotherVersionIsKeptAndNeverThrows(GameTestHelper helper) {
        TowJobData data = new TowJobData();
        data.put(new TowJobData.Job(
                new CharterId(UUID.randomUUID()),
                Optional.of(UUID.randomUUID()),
                false,
                true,
                Optional.of(3),
                true,
                Optional.of(UUID.randomUUID()),
                true,
                Optional.of(UUID.randomUUID())));
        data.markCut(2);
        Tag saved = TowJobData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        TowJobData loaded = TowJobData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        expect(
                helper,
                saved.equals(
                        TowJobData.CODEC.encodeStart(NbtOps.INSTANCE, loaded).getOrThrow()),
                "a save and a load keep the record: %s",
                saved);
        expect(helper, loaded.isCut(2), "a cut shaft is still cut after a load");
        CompoundTag other = ((CompoundTag) saved).copy();
        other.putInt("version", TowJobData.VERSION + 1);
        TowJobData kept = TowJobData.CODEC.parse(NbtOps.INSTANCE, other).getOrThrow();
        expect(
                helper,
                other.equals(TowJobData.CODEC.encodeStart(NbtOps.INSTANCE, kept).getOrThrow()),
                "another version is written back as it was read");
        MockPlayer player = member(helper, "JobUnread");
        try {
            WorldData.swap(server(helper)).with(TowJobData.TYPE, kept).run(() -> {
                expect(
                        helper,
                        job(helper, player, helper.absolutePos(BlockPos.ZERO)).state() == HangarView.JobState.NONE,
                        "an unreadable record offers nothing");
                PodEntity pod =
                        spawn(helper.getLevel(), PodRegistry.POD, Vec3.atCenterOf(helper.absolutePos(BlockPos.ZERO)));
                pod.setHull(0f);
                look(pod);
                pod.discard();
            });
            helper.succeed();
        } finally {
            player.leave();
        }
    }

    @GameTest
    public void theShaftsOpenInsideTheStripedYardAndEndInLayerOnesMiddleZone(GameTestHelper helper) {
        BlockPos centre = Colony.placed(server(helper)).orElseThrow().center();
        var yard = ColonyRoadTest.layoutFile(helper).getAsJsonObject("dig_yard");
        List<TowJobSite> sites = TowJobSite.all(server(helper));
        expect(
                helper,
                sites.size() == HangarTuning.DEFAULT.jobSpotColumns() * HangarTuning.DEFAULT.jobSpotRows(),
                "there are the tuned shafts, got %s",
                sites.size());
        int ring = TowJobSite.SHAFT_HALF + 1;
        for (TowJobSite site : sites) {
            int x = site.mouth().getX() - centre.getX();
            int z = site.mouth().getZ() - centre.getZ();
            expect(
                    helper,
                    x - ring >= yard.getAsJsonArray("from").get(0).getAsInt()
                            && x + ring <= yard.getAsJsonArray("to").get(0).getAsInt()
                            && z - ring >= yard.getAsJsonArray("from").get(1).getAsInt()
                            && z + ring <= yard.getAsJsonArray("to").get(1).getAsInt(),
                    "shaft %s opens inside the yard %s, at %s %s from the pad's middle",
                    site.spot(),
                    yard,
                    x,
                    z);
        }
        expect(helper, sites.getFirst().mouth().getX() < centre.getX(), "the yard is west of town");
        int y = CampaignBands.LAYER_1.maxY() - HangarTuning.DEFAULT.jobRowsDown();
        expect(
                helper,
                Zones.of(1, CampaignBands.LAYER_1.minY(), CampaignBands.LAYER_1.height(), y)
                        .map(zone -> zone.index() == 1)
                        .orElse(false),
                "the chamber is in layer 1's middle zone, the Stone Benches, at y %s",
                y);
        expect(helper, TestLayers.level(server(helper), 1) == sites.getFirst().level(), "the stand-in's shafts");
        helper.succeed();
    }
}
