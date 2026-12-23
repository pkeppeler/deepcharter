package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractActions;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.HaulRoadData;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.SpareFuel;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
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

    /** The minute marks of the target table. */
    private static final int HAULER_BY = 1 * 60 + 30;

    private static final int POOL_BY = 3 * 60;
    private static final int VEIN_BY = 5 * 60;
    private static final int TOWN_BY = 8 * 60;
    private static final int SCANNER_BY = 10 * 60;
    private static final int DIVE_BY = 12 * 60;

    /**
     * The fuel a first dive starts with after this path, in litres in the tank, with {@link #DIVE_START_SPARE} biofuel
     * in the slot. {@code FirstDiveTest} dives from it, and this test holds the path to at least as much.
     */
    static final double DIVE_START_TANK_LITRES = 9.0;

    static final int DIVE_START_SPARE = 3;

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
        BlockPos pump = anchor(helper, ColonyAnchor.FUEL_PUMP);
        List<BlockPos> wanted =
                new ArrayList<>(road.stalls().stream().map(HaulRoad.Spot::pos).toList());
        wanted.addAll(List.of(road.terminal().pos(), road.hauler().pos(), road.shaft(), upgrade, processor, pump));
        Path path = new Path();
        int[] ready = {0};
        FarChunks.awaitEntityTicking(helper, level, wanted, index -> path.chunks = ++ready[0] == wanted.size());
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
            case 6 -> driveToTown(helper, road, path);
            case 7 -> sellBuyFill(helper, level, path);
            default -> {}
        }
    }

    private static void signOn(GameTestHelper helper, ServerLevel level, HaulRoad road, Path path) {
        MockPlayer mock = MockPlayers.join(helper, "walks-the-road");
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
        // A fresh record: the gate fuse goes to the first in a world, and this is that player.
        WorldData.with(
                server(helper),
                HaulRoadData.TYPE,
                HaulRoadData.TYPE.constructor().get(),
                () -> level.getBlockState(box)
                        .useWithoutItem(
                                level, player, new BlockHitResult(Vec3.atCenterOf(box), Direction.UP, box, false)));
        expect(
                helper,
                count(player, FuelRegistry.BIOFUEL) == 3 && count(player, TownFuse.ITEM) == 1,
                "one click gives the fuel and the gate fuse, the pack holds %s",
                player.getInventory().getNonEquipmentItems());
        path.act(1);
        mark(helper, path, "the hauler", HAULER_BY);
        path.step = 2;
    }

    private static void walkToThePool(GameTestHelper helper, ServerLevel level, HaulRoad road, Path path) {
        ServerPlayer player = path.mock().player();
        BlockPos bay = road.stalls().getFirst().pos();
        if (path.ticks == 0) {
            path.mock().teleportTo(level, Vec3.atBottomCenterOf(bay.relative(Direction.SOUTH, 5)), 180f, 0f);
            path.seconds += walk(road.hauler().pos(), bay);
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
        ItemStack fuel = player.getInventory().getNonEquipmentItems().stream()
                .filter(stack -> stack.is(FuelRegistry.BIOFUEL))
                .findFirst()
                .orElseThrow(() -> failure(helper, "no biofuel in the pack"));
        player.setItemInHand(InteractionHand.MAIN_HAND, fuel.copy());
        fuel.setCount(0);
        for (int press = 0; press < 3; press++) {
            UseEntityCallback.EVENT
                    .invoker()
                    .interact(player, level, InteractionHand.MAIN_HAND, pod, new EntityHitResult(pod));
        }
        expect(helper, player.getMainHandItem().isEmpty(), "three presses pour the hauler's fuel");
        expect(helper, litres(pod) >= 9, "the Mole holds %s L after the hauler's fuel", litres(pod));
        expect(helper, player.startRiding(pod), "the player boards their Mole");
        path.act(4);
        // Over the lip of the old shaft: the pod takes the two by two at the pit's west corner.
        BlockPos shaft = road.shaft();
        pod.snapTo(shaft.getX() + 1.0, shaft.getY(), shaft.getZ() + 1.0, -90f, 0f);
        path.seconds += bay(road, shaft) / mole();
        path.step = 4;
    }

    private static void drill(GameTestHelper helper, Path path) {
        PodEntity pod = path.pod();
        path.mock().setInput(Inputs.SPRINT);
        if (worth(pod) >= 100) {
            path.mock().releaseInput();
            path.seconds += path.ticks / (double) TICKS_PER_SECOND;
            LOGGER.info("[arrival-path] the vein paid ${} in {} ticks, {} L left", worth(pod), path.ticks, litres(pod));
            path.ticks = 0;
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
        path.act(0);
    }

    private static void climbOut(GameTestHelper helper, HaulRoad road, Path path) {
        PodEntity pod = path.pod();
        path.mock().setInput(Inputs.JUMP);
        if (pod.getY() < road.shaft().getY() + 1) {
            expect(helper, ++path.ticks <= CLIMB_TICKS, "the Mole did not fly out of the shaft, at %s", pod.position());
            return;
        }
        path.mock().releaseInput();
        path.seconds += path.ticks / (double) TICKS_PER_SECOND;
        path.ticks = 0;
        path.act(2);
        mark(helper, path, "the vein drilled and left", VEIN_BY);
        path.step = 6;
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
        path.step = 7;
    }

    private static void sellBuyFill(GameTestHelper helper, ServerLevel level, Path path) {
        ServerPlayer player = path.mock().player();
        PodEntity pod = path.pod();
        BlockPos processor = anchor(helper, ColonyAnchor.ORE_PROCESSOR);
        BlockPos upgrade = anchor(helper, ColonyAnchor.UPGRADE_TERMINAL);
        BlockPos pump = anchor(helper, ColonyAnchor.FUEL_PUMP);
        WorldData.with(server(helper), TownPower.TYPE, new TownPower(), () -> {
            expect(helper, Terminals.powerOn(player), "the fuse powers the town");
            parkAt(level, path, processor);
            SpareFuel.hand(server(helper), player);
            expect(
                    helper,
                    Terminals.act(player, processor, OreProcessor.SELL_CARGO, new CompoundTag())
                            .isEmpty(),
                    "one press sells the haul");
            Charter charter =
                    Charters.readableCharterOf(server(helper), player.getUUID()).orElseThrow();
            expect(helper, charter.account() >= 100, "the haul pays the scanner, got $%s", charter.account());
            parkAt(level, path, upgrade);
            CompoundTag scanner = new CompoundTag();
            scanner.putString("track", ComponentTrack.SCANNER.id());
            scanner.putInt("tier", 1);
            expect(
                    helper,
                    Terminals.act(player, upgrade, UpgradeTerminal.BUY, scanner).isEmpty(),
                    "the haul buys the scanner");
            parkAt(level, path, pump);
            expect(
                    helper,
                    Terminals.act(player, pump, FuelPump.FILL, new CompoundTag())
                            .isEmpty(),
                    "what is left buys fuel");
        });
        path.act(3);
        mark(helper, path, "the scanner", SCANNER_BY);
        int spare = PodFuelSlot.container(pod).getItem(0).getCount();
        LOGGER.info(
                "[arrival-path] at the dive: {} L in the tank, {} biofuel in the slot, {} s after the road head",
                litres(pod),
                spare,
                (int) path.seconds);
        expect(
                helper,
                litres(pod) >= DIVE_START_TANK_LITRES && spare >= DIVE_START_SPARE,
                "a first dive starts with %s L and %s biofuel, this path has %s L and %s",
                DIVE_START_TANK_LITRES,
                DIVE_START_SPARE,
                litres(pod),
                spare);
        // The dig yard is a street away: a drive, and the press on the drill.
        path.act(1);
        mark(helper, path, "the first dive", DIVE_BY);
        pod.discard();
        path.step = 8;
        helper.succeed();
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

    private static double bay(HaulRoad road, BlockPos shaft) {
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
