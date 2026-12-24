package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractActions;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveState;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.SpareFuel;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreTuning;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoadLamps;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The critical path of #2201: one new player from the road head to the start of their first dive, each step done once
 * with the real action, against the minute marks of the epic's target table (#2193). A step that needs a second try
 * fails on its own check. What a test cannot drive in its time, the walk and the drive to town, is modelled from the
 * road's real distances at a walk and at the Mole's unsprinted speed, and each action of a new player is given
 * {@value #ACTION_SECONDS} seconds to find and do. The drill and the climb out are measured.
 */
public class ArrivalPathTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ArrivalPathTest.class);

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 3_000;
    private static final double WALK_BLOCKS_PER_SECOND = 4.317;
    private static final int ACTION_SECONDS = 8;
    private static final int TICKS_PER_SECOND = 20;
    /** The most a Mole may wait for its bay to have its pod once its owner stands by the pool. */
    private static final int ISSUE_TICKS = 40;
    /** The most drilling the vein may take for a haul that pays the scanner. */
    private static final int DRILL_TICKS = 20 * TICKS_PER_SECOND;

    private static final int CLIMB_TICKS = 15 * TICKS_PER_SECOND;

    /** The minute marks of the target table. Its minutes are rounded: the hauler at 67 s is inside its mark. */
    private static final int HAULER_BY = 1 * 60 + 30;

    private static final int POOL_BY = 3 * 60;
    private static final int VEIN_BY = 5 * 60;
    private static final int TOWN_BY = 8 * 60;
    private static final int SCANNER_BY = 10 * 60;
    private static final int DIVE_BY = 12 * 60;

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static BlockPos anchor(GameTestHelper helper, ColonyAnchor anchor) {
        ColonySite.Placed colony =
                ColonySite.get(server(helper)).placed().orElseThrow(() -> failure(helper, "the colony is not built"));
        return TestColony.anchor(colony, anchor);
    }

    /** Where the path is, and what it has cost so far. */
    private static final class Path {
        int step;
        int ticks;
        double seconds;
        boolean chunks;

        @Nullable
        MockPlayer joined;

        @Nullable
        PodEntity boarded;

        /** The hull after the flight out, which the repair bill is for. */
        float hull;

        MockPlayer mock() {
            return Objects.requireNonNull(joined, "signed on in step 0");
        }

        PodEntity pod() {
            return Objects.requireNonNull(boarded, "found in step 2");
        }

        void act(int actions) {
            seconds += actions * ACTION_SECONDS;
        }
    }

    @GameTest(environment = "deepcharter-test:road_path", maxTicks = MAX_TICKS)
    public void aNewPlayerReachesTheFirstDiveWithinTheTargetTable(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        HaulRoad road =
                HaulRoad.of(server(helper)).orElseThrow(() -> failure(helper, "the test colony has no Haul Road"));
        BlockPos upgrade = anchor(helper, ColonyAnchor.UPGRADE_TERMINAL);
        BlockPos processor = anchor(helper, ColonyAnchor.ORE_PROCESSOR);
        List<BlockPos> wanted =
                new ArrayList<>(road.stalls().stream().map(HaulRoad.Spot::pos).toList());
        BlockPos pump = anchor(helper, ColonyAnchor.FUEL_PUMP);
        BlockPos station = anchor(helper, ColonyAnchor.REPAIR_STATION);
        wanted.addAll(List.of(road.terminal().pos(), road.hauler().pos(), road.shaft(), upgrade, processor));
        wanted.addAll(List.of(pump, station));
        Path path = new Path();
        int[] ready = {0};
        FarChunks.awaitEntityTicking(helper, level, wanted, index -> path.chunks = ++ready[0] == wanted.size());
        RoadLamps.darkenOnFinish(helper);
        restoreTheVeinAfter(helper, level, road);
        restoreTheToolboxAfter(helper, level, road.hauler().pos());
        TestTicks.each(helper, () -> {
            if (path.chunks) {
                step(helper, level, road, path);
            }
        });
    }

    private static void step(GameTestHelper helper, ServerLevel level, HaulRoad road, Path path) {
        switch (path.step) {
            case 0 -> signOn(helper, level, road, path);
            case 1 -> takeFromTheHauler(helper, level, road, path);
            case 2 -> walkToThePool(helper, level, road, path);
            case 3 -> fuelAndBoard(helper, level, road, path);
            case 4 -> drill(helper, path);
            case 5 -> climbOut(helper, road, path);
            case 6 -> fallBackIn(helper, road, path);
            case 7 -> driveToTown(helper, road, path);
            case 8 -> sellAndBuy(helper, level, path);
            default -> {}
        }
    }

    private static void signOn(GameTestHelper helper, ServerLevel level, HaulRoad road, Path path) {
        MockPlayer mock = MockPlayers.join(helper, "walks-the-road");
        RoadLamps.stepOffOnFinish(helper, mock);
        mock.player().setGameMode(GameType.SURVIVAL);
        Direction facing = road.terminal().facing();
        mock.teleportTo(
                level,
                Vec3.atBottomCenterOf(road.terminal().pos().relative(facing)),
                facing.getOpposite().toYRot(),
                0f);
        CompoundTag args = new CompoundTag();
        args.putString(
                ContractActions.NAME_KEY, "path " + UUID.randomUUID().toString().substring(0, 8));
        expect(
                helper,
                Terminals.act(mock.player(), road.terminal().pos(), ContractActions.FOUND, args)
                        .isEmpty(),
                "one press signs on at the road head");
        path.joined = mock;
        expectLine(helper, mock.player(), ObjectiveState.ROAD_HAULER, "road.hauler");
        path.act(1);
        path.seconds += walk(road.spawnSpots().getFirst().pos(), road.terminal().pos());
        path.step = 1;
    }

    private static void takeFromTheHauler(GameTestHelper helper, ServerLevel level, HaulRoad road, Path path) {
        BlockPos box = road.hauler().pos();
        ServerPlayer player = path.mock().player();
        path.mock()
                .teleportTo(
                        level,
                        Vec3.atBottomCenterOf(box.relative(road.hauler().facing())),
                        road.hauler().facing().getOpposite().toYRot(),
                        0f);
        path.seconds += walk(road.terminal().pos(), box);
        // The gate fuse is in the toolbox only while the town is dark.
        WorldData.with(
                server(helper),
                TownPower.TYPE,
                new TownPower(),
                () -> level.getBlockState(box)
                        .useWithoutItem(
                                level, player, new BlockHitResult(Vec3.atCenterOf(box), Direction.UP, box, false)));
        expect(
                helper,
                count(player, FuelRegistry.FUEL_CAN) == 1 && count(player, TownFuse.ITEM) == 1,
                "one click gives the can and the gate fuse, the pack holds %s",
                player.getInventory().getNonEquipmentItems());
        expectLine(helper, player, ObjectiveState.ROAD_FUEL, "road.fuel");
        path.act(1);
        mark(helper, path, "the hauler", HAULER_BY);
        path.step = 2;
    }

    private static void walkToThePool(GameTestHelper helper, ServerLevel level, HaulRoad road, Path path) {
        ServerPlayer player = path.mock().player();
        BlockPos bay = road.stalls().getFirst().pos();
        if (path.ticks == 0) {
            path.mock().teleportTo(level, Vec3.atBottomCenterOf(bay.relative(Direction.SOUTH, 5)), 180f, 0f);
            // With the hauler's full can, which slows the walker (#2275).
            double free = walk(road.hauler().pos(), bay);
            double laden = free
                    / (1 - OreTuning.DEFAULT.slowdown(FuelTuning.DEFAULT.can().fullMass()));
            LOGGER.info("[arrival-path] hauler to motor pool: {} s with a full can, {} s without", laden, free);
            path.seconds += laden;
        }
        Optional<PodEntity> pod = HangarData.get(server(helper))
                .slotOf(player.getUUID())
                // entity-query: the bays are await-ticked above, so the lookup finds a pod added there
                .map(slot -> level.getEntity(slot.pod()))
                .filter(PodEntity.class::isInstance)
                .map(PodEntity.class::cast);
        if (pod.isEmpty()) {
            expect(helper, ++path.ticks <= ISSUE_TICKS, "no Mole in the bays %s ticks after arriving", ISSUE_TICKS);
            return;
        }
        path.boarded = pod.get();
        path.seconds += path.ticks / (double) TICKS_PER_SECOND;
        path.ticks = 0;
        mark(helper, path, "the motor pool", POOL_BY);
        path.step = 3;
    }

    private static void fuelAndBoard(GameTestHelper helper, ServerLevel level, HaulRoad road, Path path) {
        ServerPlayer player = path.mock().player();
        PodEntity pod = path.pod();
        ItemStack can = player.getInventory().getNonEquipmentItems().stream()
                .filter(stack -> stack.is(FuelRegistry.FUEL_CAN))
                .findFirst()
                .orElseThrow(() -> failure(helper, "no fuel can in the pack"));
        player.setItemInHand(InteractionHand.MAIN_HAND, can.copy());
        can.setCount(0);
        UseEntityCallback.EVENT
                .invoker()
                .interact(player, level, InteractionHand.MAIN_HAND, pod, new EntityHitResult(pod));
        expect(helper, player.getMainHandItem().is(FuelRegistry.FUEL_CAN), "the poured can is kept in the hand");
        float left = FuelCan.litres(player.getMainHandItem());
        expect(helper, left < 2, "one press pours the hauler's can, %s L stay in it", left);
        expect(helper, litres(pod) >= 9, "the Mole holds %s L after the hauler's can", litres(pod));
        expectLine(helper, player, ObjectiveState.ROAD_BOARD, "meet_the_mole.board_mole");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setYRot(pod.getYRot() + 180f);
        pod.interact(player, InteractionHand.MAIN_HAND, pod.position());
        expect(helper, player.getVehicle() == pod, "the player boards their Mole");
        expect(
                helper,
                player.getYRot() == pod.getYRot(),
                "a pilot boards looking out of the front, at %s and not %s",
                player.getYRot(),
                pod.getYRot());
        path.act(2);
        // Over the lip of the old shaft: the pod takes the two by two at the pit's west corner.
        BlockPos shaft = road.shaft();
        pod.snapTo(shaft.getX() + 1.0, shaft.getY(), shaft.getZ() + 1.0, -90f, 0f);
        expectLine(helper, player, ObjectiveState.ROAD_DRILL, "road.drill");
        path.seconds += fromFirstBay(road, shaft) / mole();
        path.step = 4;
    }

    private static void drill(GameTestHelper helper, Path path) {
        PodEntity pod = path.pod();
        path.mock().setInput(Inputs.SPRINT);
        if (worth(pod) >= bill(pod)) {
            path.mock().releaseInput();
            path.seconds += path.ticks / (double) TICKS_PER_SECOND;
            LOGGER.info("[arrival-path] the vein paid ${} in {} ticks, {} L left", worth(pod), path.ticks, litres(pod));
            path.ticks = 0;
            expectLine(helper, path.mock().player(), ObjectiveState.ROAD_FLY_OUT, "road.fly_out");
            path.step = 5;
            return;
        }
        expect(
                helper,
                ++path.ticks <= DRILL_TICKS,
                "the vein paid only $%s in %s s of drilling at %s",
                worth(pod),
                DRILL_TICKS / TICKS_PER_SECOND,
                pod.position());
    }

    private static void climbOut(GameTestHelper helper, HaulRoad road, Path path) {
        PodEntity pod = path.pod();
        path.mock().setInput(Inputs.JUMP);
        if (pod.getY() < road.shaft().getY() + 1) {
            expect(helper, ++path.ticks <= CLIMB_TICKS, "the Mole did not fly out of the shaft, at %s", pod.position());
            return;
        }
        path.mock().releaseInput();
        expectLine(helper, path.mock().player(), ObjectiveState.ROAD_TOWN, "road.drive");
        // Ore from the shallow vein is not yet the way down.
        expect(
                helper,
                !HandbookProgress.completedFor(
                                server(helper), path.mock().player().getUUID())
                        .contains(Identifier.parse("deepcharter:handbook/fuel_is_life/drill_down")),
                "the vein's ore must not tick the dig to ore");
        path.seconds += path.ticks / (double) TICKS_PER_SECOND;
        path.ticks = 0;
        path.act(2);
        mark(helper, path, "the vein drilled and left", VEIN_BY);
        path.hull = pod.hull();
        path.step = 6;
    }

    /** A dented Mole that falls from the rim to the floor of its own shaft is still standing (#2256). */
    private static void fallBackIn(GameTestHelper helper, HaulRoad road, Path path) {
        PodEntity pod = path.pod();
        BlockPos shaft = road.shaft();
        if (path.ticks++ == 0) {
            pod.snapTo(shaft.getX() + 1.0, shaft.getY() + 2.0, shaft.getZ() + 1.0, -90f, 0f);
            return;
        }
        if (!pod.onGround()) {
            expect(helper, path.ticks <= CLIMB_TICKS, "the Mole did not come to rest, at %s", pod.position());
            return;
        }
        LOGGER.info(
                "[arrival-path] fell {} blocks back in, hull {} of {}",
                shaft.getY() + 2 - pod.blockPosition().getY(),
                pod.hull(),
                pod.maxHull());
        expect(helper, pod.hull() > 0f, "a fall back into the shaft must leave the Mole standing");
        pod.setHull(path.hull);
        path.ticks = 0;
        path.step = 7;
    }

    private static void driveToTown(GameTestHelper helper, HaulRoad road, Path path) {
        PodEntity pod = path.pod();
        BlockPos processor = anchor(helper, ColonyAnchor.ORE_PROCESSOR);
        double drive = Math.sqrt(road.shaft().distSqr(processor));
        double seconds = drive / mole();
        path.seconds += seconds;
        float burnt = PodStats.of(pod).movingLitresPerSecond() * (float) seconds;
        pod.setFuel(pod.fuel()
                - burnt
                        / PodStats.of(pod).tankLitres()
                        * PodTuning.DEFAULT.shell().fullFuel());
        LOGGER.info("[arrival-path] drive of {} blocks, {} L left", (int) drive, litres(pod));
        // The gate's fuse, one action, on the way in.
        path.act(1);
        mark(helper, path, "the town lit", TOWN_BY);
        path.step = 8;
    }

    private static void sellAndBuy(GameTestHelper helper, ServerLevel level, Path path) {
        ServerPlayer player = path.mock().player();
        PodEntity pod = path.pod();
        BlockPos processor = anchor(helper, ColonyAnchor.ORE_PROCESSOR);
        BlockPos upgrade = anchor(helper, ColonyAnchor.UPGRADE_TERMINAL);
        BlockPos pump = anchor(helper, ColonyAnchor.FUEL_PUMP);
        BlockPos station = anchor(helper, ColonyAnchor.REPAIR_STATION);
        WorldData.with(server(helper), TownPower.TYPE, new TownPower(), () -> {
            expect(helper, Terminals.powerOn(player), "the fuse powers the town");
            parkAt(level, path, processor);
            SpareFuel.hand(server(helper), player);
            press(helper, player, processor, OreProcessor.SELL_CARGO, new CompoundTag(), "one press sells the haul");
            parkAt(level, path, station);
            press(helper, player, station, RepairStation.REPAIR_TOTAL, new CompoundTag(), "one press mends the hull");
            parkAt(level, path, pump);
            press(helper, player, pump, FuelPump.FILL, new CompoundTag(), "one press fills the tank");
            parkAt(level, path, upgrade);
            CompoundTag scanner = new CompoundTag();
            scanner.putString("track", ComponentTrack.SCANNER.id());
            scanner.putInt("tier", 1);
            press(helper, player, upgrade, UpgradeTerminal.BUY, scanner, "the haul buys the scanner");
        });
        path.act(4);
        mark(helper, path, "the scanner", SCANNER_BY);
        int spare = player.getInventory().countItem(FuelRegistry.BIOFUEL);
        Charter charter =
                Charters.readableCharterOf(server(helper), player.getUUID()).orElseThrow();
        LOGGER.info(
                "[arrival-path] at the dive: ${} left, hull {}, {} L, {} biofuel, {} s after the road head",
                charter.account(),
                pod.hull(),
                litres(pod),
                spare,
                (int) path.seconds);
        expect(helper, pod.hull() == pod.maxHull(), "the dive starts mended, hull %s", pod.hull());
        expect(
                helper,
                litres(pod) >= PodStats.of(pod).tankLitres() - 0.1 && spare == HangarTuning.DEFAULT.spareBiofuel(),
                "a first dive starts with a full tank and the spare in the pack, this path has %s L and %s",
                litres(pod),
                spare);
        // The dig yard is a street away: a drive, and the press on the drill.
        path.act(1);
        mark(helper, path, "the first dive", DIVE_BY);
        pod.discard();
        path.step = 9;
        helper.succeed();
    }

    private static void press(
            GameTestHelper helper,
            ServerPlayer player,
            BlockPos terminal,
            Identifier action,
            CompoundTag args,
            String what) {
        expect(helper, Terminals.act(player, terminal, action, args).isEmpty(), "%s", what);
    }

    /** What the first haul has to pay: the hull, a tank of fuel and the scanner. */
    private static long bill(PodEntity pod) {
        return (long) Math.ceil((pod.maxHull() - pod.hull()) * RepairTuning.DEFAULT.repairCostPerHp())
                + (long) Math.ceil(PodStats.of(pod).tankLitres()) * FuelTuning.DEFAULT.pricePerLitre()
                + 100;
    }

    /** The objective line of {@code player} is {@code key} under {@code deepcharter.objective.}, in {@code state}. */
    private static void expectLine(GameTestHelper helper, ServerPlayer player, ObjectiveState state, String key) {
        ObjectiveLine.Verdict verdict =
                ObjectiveLine.decide(server(helper), player).orElseThrow(() -> failure(helper, "no objective verdict"));
        String got = verdict.line()
                .map(line -> line.text().getContents() instanceof TranslatableContents words ? words.getKey() : "")
                .orElse("none");
        expect(
                helper,
                verdict.state() == state && got.equals("deepcharter.objective." + key),
                "expected %s %s, got %s %s",
                state,
                key,
                verdict.state(),
                got);
    }

    private static void parkAt(ServerLevel level, Path path, BlockPos terminal) {
        ServerPlayer player = path.mock().player();
        player.stopRiding();
        path.pod().snapTo(terminal.getX() + 2.0, terminal.getY(), terminal.getZ() + 2.0, 0f, 0f);
        path.mock().teleportTo(level, Vec3.atBottomCenterOf(terminal.offset(1, 0, 0)), 90f, 0f);
    }

    private static void mark(GameTestHelper helper, Path path, String what, int by) {
        LOGGER.info("[arrival-path] {} at {} s, mark {} s", what, (int) path.seconds, by);
        expect(helper, path.seconds <= by, "%s takes until %s s, the table allows %s s", what, path.seconds, by);
    }

    private static double walk(BlockPos from, BlockPos to) {
        return Math.sqrt(from.distSqr(to)) / WALK_BLOCKS_PER_SECOND;
    }

    private static double fromFirstBay(HaulRoad road, BlockPos shaft) {
        return Math.sqrt(road.stalls().getFirst().pos().distSqr(shaft));
    }

    /** A Mole's unsprinted speed, in blocks a second. */
    private static double mole() {
        return PodTuning.DEFAULT.movement().horizontalSpeed() * TICKS_PER_SECOND;
    }

    private static double litres(PodEntity pod) {
        return pod.fuel()
                / PodTuning.DEFAULT.shell().fullFuel()
                * PodStats.of(pod).tankLitres();
    }

    private static long worth(PodEntity pod) {
        return pod.cargo().entries().stream()
                .flatMap(entry -> OreRegistry.typeOf(entry.stack()).stream())
                .mapToLong(OreType::value)
                .sum();
    }

    private static int count(ServerPlayer player, net.minecraft.world.item.Item item) {
        return player.getInventory().getNonEquipmentItems().stream()
                .filter(stack -> stack.is(item))
                .mapToInt(ItemStack::getCount)
                .sum();
    }

    /** The first to search the toolbox takes the fuse out of it, which shows on the block. */
    private static void restoreTheToolboxAfter(GameTestHelper helper, ServerLevel level, BlockPos box) {
        @Nullable BlockState[] before = {null};
        FarChunks.awaitEntityTicking(helper, level, box, () -> before[0] = level.getBlockState(box));
        TestCleanups.onFinish(helper, () -> {
            if (before[0] != null) {
                level.setBlock(box, before[0], Block.UPDATE_CLIENTS);
            }
        });
    }

    /** The test drills the world's own vein, which other tests of the road count. */
    private static void restoreTheVeinAfter(GameTestHelper helper, ServerLevel level, HaulRoad road) {
        BlockState ore = OreRegistry.block(OreType.IRONIUM).defaultBlockState();
        TestCleanups.onFinish(
                helper,
                () -> BlockPos.betweenClosedStream(road.veinBox())
                        .filter(pos -> level.getBlockState(pos).isAir())
                        .forEach(pos -> level.setBlock(pos, ore, Block.UPDATE_CLIENTS)));
    }
}
