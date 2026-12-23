package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD_JUMP;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;

import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.colony.ColonyBuilder;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.HaulRoadData;
import io.github.pkeppeler.deepcharter.colony.HaulRoadTuning;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.surface.SalvageLots;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #2200 on the Haul Road the world's own colony was built with: its stops stand where
 * {@link HaulRoad} says, a pod can drive it from the head to the gate, its lamps light ahead of a signed-on player
 * only, the hauler gives each player their share once, and the vein is whole again for a new one.
 */
public class HaulRoadTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 600;
    /** The grade test's site (TestSiteTable): its north-west corner and its length along X. */
    private static final int SITE_X = 131_000;

    private static final int SITE_Z = 130_000;
    private static final int SITE_LENGTH = 64;
    /** The road's own columns, as blocks either side of the road head's Z. */
    private static final int HALF_ROAD = 2;

    @GameTest(environment = "deepcharter-test:colony_road", maxTicks = MAX_TICKS)
    public void theStopsStandWhereHaulRoadSays(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        HaulRoad road = road(helper);
        onRoadLoaded(helper, level, road, () -> {
            expect(helper, road.spawnSpots().size() == 8 && road.stalls().size() == 8, "eight spots and eight bays");
            expect(
                    helper,
                    road.spawnSpots().stream()
                                    .map(HaulRoad.Spot::pos)
                                    .distinct()
                                    .count()
                            == 8,
                    "no two spawn spots share a block");
            for (HaulRoad.Spot spot : road.spawnSpots()) {
                standable(helper, level, spot.pos(), 0, 2);
            }
            for (HaulRoad.Spot stall : road.stalls()) {
                // A Mole is 1.9 wide and 2.9 tall.
                standable(helper, level, stall.pos(), 1, 3);
                standable(helper, level, stall.pos().relative(stall.facing(), 3), 1, 3);
            }
            expect(
                    helper,
                    level.getBlockState(road.terminal().pos())
                            .getBlock()
                            .getDescriptionId()
                            .endsWith("contract_terminal"),
                    "the road head's contract terminal at %s is %s",
                    road.terminal().pos(),
                    level.getBlockState(road.terminal().pos()));
            expect(
                    helper,
                    level.getBlockState(road.hauler().pos()).is(ColonyKit.HAULER_LOCKER),
                    "the hauler's toolbox at %s is %s",
                    road.hauler().pos(),
                    level.getBlockState(road.hauler().pos()));
            BlockState ore = OreRegistry.block(OreType.IRONIUM).defaultBlockState();
            long vein = BlockPos.betweenClosedStream(road.veinBox())
                    .filter(pos -> level.getBlockState(pos).equals(ore))
                    .count();
            // Four ores buy the scanner, and a crew is up to eight.
            expect(helper, vein >= 32, "the vein holds %s ore, under 4 for each of 8", vein);
            expect(helper, level.getBlockState(road.vein()).equals(ore), "no ore at %s", road.vein());
            expect(
                    helper,
                    level.getBlockState(road.shaft()).isAir()
                            && level.getBlockState(road.shaft().below()).isAir(),
                    "the old shaft under %s is filled",
                    road.shaft());
            expect(
                    helper,
                    road.shaft().getY() - road.vein().getY() <= 4,
                    "a pod falling to the vein at %s from %s would take damage",
                    road.vein(),
                    road.shaft());
            expect(helper, road.onRoad(road.roadHead().pos()) && road.onRoad(road.end()), "the road's ends");
            expect(
                    helper,
                    !road.onRoad(road.end().east())
                            && !road.onRoad(road.roadHead().pos().west()),
                    "onRoad should end where the road does");
            expect(helper, !SalvageLots.offRoad(Optional.of(road), road.end()), "a crate on the road");
            expect(
                    helper,
                    SalvageLots.offRoad(Optional.of(road), road.hauler().pos().south()),
                    "a crate off it");
            MinecraftServer server = helper.getLevel().getServer();
            WorldData.with(
                    server,
                    HaulRoadData.TYPE,
                    HaulRoadData.TYPE.constructor().get(),
                    () -> expect(
                            helper,
                            HaulRoad.of(server).isEmpty(),
                            "a colony built without a road has none to answer for"));
            helper.succeed();
        });
    }

    /**
     * A stock Mole drives off the road into the old shaft, drops to the vein with its hull whole, and flies out again past
     * the rails, the ladder and the lamp. A batch of its own: it stands in the pit the vein tests empty.
     */
    @GameTest(environment = "deepcharter-test:haul_road_drive", maxTicks = MAX_TICKS)
    public void aStockMoleDrivesIntoTheOldShaftAndFliesOut(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        HaulRoad road = road(helper);
        BoundingBox pit = road.pit();
        // Lined up with the middle of the mouth, on the road's side of it, facing it (south).
        Vec3 start = new Vec3(pit.minX() + 2, road.shaft().getY(), pit.minZ() - 5);
        double ground = road.shaft().getY();
        MockPlayer pilot = MockPlayers.join(helper, "shaft-pilot");
        pilot.player().setGameMode(GameType.SURVIVAL);
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        TestCleanups.onFinish(helper, pod::discard);
        darkenOnFinish(helper, level, road.lamps());
        int[] phase = {-1};
        FarChunks.awaitAllEntityTicking(helper, level, List.of(BlockPos.containing(start), road.shaft()), () -> {
            pilot.teleportTo(level, start, 0f, 0f);
            pod.setPos(start);
            pod.setYRot(0f);
            level.addFreshEntity(pod);
            expect(helper, pilot.player().startRiding(pod, true, false), "the pilot could not board");
            pilot.setInput(FORWARD);
            phase[0] = 0;
        });
        TestTicks.each(helper, () -> {
            Vec3 now = pod.position();
            switch (phase[0]) {
                case 0 -> {
                    // Down on the pit's floor.
                    if (now.y <= pit.minY() + 0.01 && pod.onGround()) {
                        expect(helper, pod.hull() == PodTuning.DEFAULT.shell().fullHull(), "the drop hurt the pod");
                        pilot.setInput(JUMP);
                        phase[0] = 1;
                    }
                }
                case 1 -> {
                    if (now.y >= ground + 2) {
                        pilot.setInput(FORWARD_JUMP);
                        phase[0] = 2;
                    }
                }
                case 2 -> {
                    // Out: clear of the mouth and above the road's level.
                    if (now.z > pit.maxZ() + 2.5 || now.z < pit.minZ() - 1.5) {
                        pilot.releaseInput();
                        helper.succeed();
                    }
                }
                default -> {}
            }
        });
    }

    /** A pod has no step-up, so every column of the road from its head to the pad is at one height with room above. */
    @GameTest(environment = "deepcharter-test:colony_road", maxTicks = MAX_TICKS)
    public void theRoadRunsLevelFromItsHeadToThePad(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = server.overworld();
        HaulRoad road = road(helper);
        ColonySite.Placed colony = Colony.placed(server).orElseThrow();
        onRoadLoaded(helper, level, road, () -> {
            int ground = colony.center().getY();
            BlockPos head = road.roadHead().pos();
            for (int x = head.getX(); x < colony.center().getX() - 40; x++) {
                for (int z = head.getZ() - HALF_ROAD; z <= head.getZ() + HALF_ROAD; z++) {
                    BlockPos floor = new BlockPos(x, ground, z);
                    expect(helper, solid(level, floor), "a hole in the road at %s", floor);
                    for (int up = 1; up <= 3; up++) {
                        BlockState above = level.getBlockState(floor.above(up));
                        expect(
                                helper,
                                !solid(level, floor.above(up)),
                                "%s stands in the road at %s",
                                above,
                                floor.above(up));
                    }
                }
            }
            helper.succeed();
        });
    }

    @GameTest(environment = "deepcharter-test:colony_road", maxTicks = MAX_TICKS)
    public void theLampsLightAheadOfASignedOnPlayerOnly(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = server.overworld();
        HaulRoad road = road(helper);
        AbsoluteWrites.restoreOnFinish(helper);
        BlockPos head = road.roadHead().pos();
        List<BlockPos> near = road.lamps().stream()
                .filter(lamp -> lamp.getX() - head.getX() <= HaulRoadTuning.DEFAULT.lampsAhead())
                .toList();
        BlockPos far = road.lamps().getLast();
        darkenOnFinish(helper, level, near);
        MockPlayer walker = MockPlayers.join(helper, "road-walker");
        walker.player().setGameMode(GameType.SURVIVAL);
        boolean[] arrived = {false};
        onRoadLoaded(helper, level, road, () -> {
            expect(helper, near.size() > 1, "the road head has no lamps ahead of it");
            walker.teleportTo(level, Vec3.atBottomCenterOf(head), -90, 0);
            helper.runAfterDelay(40, () -> {
                expect(helper, near.stream().noneMatch(lamp -> lit(level, lamp)), "an unsigned player lit a lamp");
                charter(helper, walker.player());
                arrived[0] = true;
            });
        });
        long[] since = {-1};
        TestTicks.each(helper, () -> {
            if (!arrived[0]) {
                return;
            }
            long lit = near.stream().filter(lamp -> lit(level, lamp)).count();
            if (since[0] < 0 && lit > 0) {
                since[0] = helper.getTick();
                expect(helper, lit == 1, "the lamps should come on one by one, %s came at once", lit);
            }
            if (lit == near.size()) {
                expect(helper, !lit(level, far), "the far end of the road lit for a player at its head");
                helper.succeed();
            }
        });
    }

    @GameTest
    public void eachPlayerTakesTheirShareFromTheHaulerOnce(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldData.swap(server)
                .with(TownPower.TYPE, new TownPower())
                .with(HaulRoadData.TYPE, HaulRoadData.TYPE.constructor().get())
                .run(() -> {
                    BlockPos box = helper.absolutePos(new BlockPos(1, 1, 1));
                    helper.setBlock(new BlockPos(1, 1, 1), ColonyKit.HAULER_LOCKER.defaultBlockState());
                    MockPlayer first = player(helper, "first-finder", box);
                    use(helper, first.player(), box);
                    expect(helper, count(first.player(), TownFuse.ITEM) == 1, "the gate fuse for a dark town");
                    expect(helper, count(first.player(), FuelRegistry.FUEL_CAN) == 1, "and a fuel can");
                    expect(helper, count(first.player(), Items.LANTERN) == 1, "and a lamp");
                    use(helper, first.player(), box);
                    expect(helper, count(first.player(), TownFuse.ITEM) == 1, "no second fuse for one who has it");
                    // A lost fuse is replaced; the rest of the share is not.
                    first.player().getInventory().clearContent();
                    use(helper, first.player(), box);
                    expect(helper, count(first.player(), TownFuse.ITEM) == 1, "a lost fuse is replaced");
                    expect(helper, count(first.player(), FuelRegistry.FUEL_CAN) == 0, "nobody takes a second can");
                    // Seven more, the last of whom comes to a box much used.
                    for (int i = 0; i < 7; i++) {
                        MockPlayer late = player(helper, "late-finder-" + i, box);
                        use(helper, late.player(), box);
                        expect(helper, count(late.player(), FuelRegistry.FUEL_CAN) == 1, "a can for every player");
                        expect(helper, count(late.player(), TownFuse.ITEM) == 1, "and a fuse while it is dark");
                    }
                    // A pack with no room takes nothing, and the share is still there once there is room.
                    MockPlayer laden = player(helper, "laden-finder", box);
                    Inventory pack = laden.player().getInventory();
                    for (int slot = 0; slot < pack.getNonEquipmentItems().size(); slot++) {
                        pack.setItem(slot, new ItemStack(Items.DIRT, 64));
                    }
                    pack.setItem(0, ItemStack.EMPTY);
                    use(helper, laden.player(), box);
                    expect(helper, pack.getItem(0).isEmpty(), "a share too large for the pack should not be split");
                    pack.clearContent();
                    use(helper, laden.player(), box);
                    expect(helper, count(laden.player(), FuelRegistry.FUEL_CAN) == 1, "the share waits for room");
                });
        helper.succeed();
    }

    /** With the town powered there is no fuse to give, and the box stops showing one. */
    @GameTest
    public void aPoweredTownTakesTheFuseOutOfTheToolbox(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldData.swap(server)
                .with(TownPower.TYPE, new TownPower())
                .with(HaulRoadData.TYPE, HaulRoadData.TYPE.constructor().get())
                .with(TransmissionData.TYPE, new TransmissionData())
                .with(CharterData.TYPE, new CharterData())
                .run(() -> {
                    BlockPos box = helper.absolutePos(new BlockPos(1, 1, 1));
                    helper.setBlock(new BlockPos(1, 1, 1), ColonyKit.HAULER_LOCKER.defaultBlockState());
                    MockPlayer finder = player(helper, "lit-finder", box);
                    charter(helper, finder.player());
                    expect(helper, Terminals.powerOn(finder.player()), "the town should power");
                    use(helper, finder.player(), box);
                    expect(helper, count(finder.player(), TownFuse.ITEM) == 0, "no fuse for a lit town");
                    expect(helper, count(finder.player(), FuelRegistry.FUEL_CAN) == 1, "the can all the same");
                    expect(
                            helper,
                            !helper.getLevel().getBlockState(box).getValue(TextureProperties.ACTIVE),
                            "the box should show no fuse");
                });
        helper.succeed();
    }

    /**
     * The grade on ground shaped with a rise, a dip and a stalk: the area comes out level with clear air over it, and
     * the land round it meets it with no step over a block.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void theGradeLevelsARiseADipAndAStalk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        AbsoluteWrites.restoreOnFinish(helper);
        List<FarChunks.At> chunks =
                FarChunks.overBlocks(level, SITE_X - 16, SITE_Z - 16, SITE_X + SITE_LENGTH + 16, SITE_Z + 48);
        FarChunks.whenBlocksLoaded(helper, chunks, () -> {
            int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, SITE_X, SITE_Z) - 1;
            BoundingBox area = new BoundingBox(SITE_X + 16, y, SITE_Z + 16, SITE_X + 47, y, SITE_Z + 18);
            BlockState rock = Blocks.SANDSTONE.defaultBlockState();
            // The rise and the dip run well past the area on both sides, so the banks cut into them are the grade's.
            BlockPos.betweenClosed(SITE_X + 20, y + 1, SITE_Z + 2, SITE_X + 25, y + 5, SITE_Z + 34)
                    .forEach(pos -> level.setBlockAndUpdate(pos, rock));
            BlockPos.betweenClosed(SITE_X + 30, y - 2, SITE_Z + 2, SITE_X + 35, y, SITE_Z + 34)
                    .forEach(pos -> level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
            BlockPos.betweenClosed(SITE_X + 40, y + 1, SITE_Z + 17, SITE_X + 40, y + 4, SITE_Z + 17)
                    .forEach(pos -> level.setBlockAndUpdate(pos, rock));
            // A pad centred well off the site, so none of it counts as pad.
            ColonyBuilder.level(level, new BlockPos(SITE_X - 200, y, SITE_Z), List.of(area));
            for (BlockPos column : BlockPos.betweenClosed(area.minX(), y, area.minZ(), area.maxX(), y, area.maxZ())) {
                expect(helper, solid(level, column), "a hole at %s", column);
                for (int up = 1; up <= 6; up++) {
                    expect(helper, !solid(level, column.above(up)), "something stands over %s", column);
                }
            }
            // Through the middle of the rise and of the dip, out across the bank.
            for (int x : new int[] {SITE_X + 22, SITE_X + 32}) {
                for (int z = area.minZ() - 8; z < area.maxZ() + 8; z++) {
                    int here = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                    int next = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z + 1);
                    expect(helper, Math.abs(here - next) <= 1, "a step of %s at %s %s", next - here, x, z);
                }
            }
            helper.succeed();
        });
    }

    /**
     * A batch of its own: it empties the vein the other tests of the road count. In turn: a whole vein marks nobody; an
     * empty one stays empty while a pod is below it, and while one is parked in the pit; it fills once they are gone;
     * and the same player does not get a second fill.
     */
    @GameTest(environment = "deepcharter-test:haul_road_vein", maxTicks = MAX_TICKS)
    public void theVeinFillsOnceForAPlayerAndNeverOverAPod(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        HaulRoad road = road(helper);
        AbsoluteWrites.restoreOnFinish(helper);
        darkenOnFinish(helper, level, road.lamps());
        BlockState ore = OreRegistry.block(OreType.IRONIUM).defaultBlockState();
        MockPlayer late = MockPlayers.join(helper, "road-late-joiner");
        late.player().setGameMode(GameType.SURVIVAL);
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        TestCleanups.onFinish(helper, pod::discard);
        BoundingBox vein = road.veinBox();
        // A hollow two by two and three tall under the vein, where a pod that bored through it stands.
        BlockPos hollow = new BlockPos(vein.minX(), vein.minY() - 4, vein.minZ());
        int[] step = {-1};
        int[] since = {0};
        FarChunks.awaitAllEntityTicking(helper, level, List.of(road.shaft(), hollow), () -> {
            charter(helper, late.player());
            late.teleportTo(level, Vec3.atBottomCenterOf(road.shaft().relative(Direction.NORTH, 6)), 0, 0);
            step[0] = 0;
        });
        TestTicks.each(helper, () -> {
            if (step[0] < 0 || ++since[0] < 30) {
                return;
            }
            boolean whole = BlockPos.betweenClosedStream(vein)
                    .allMatch(pos -> level.getBlockState(pos).equals(ore));
            boolean empty = BlockPos.betweenClosedStream(vein)
                    .allMatch(pos -> level.getBlockState(pos).isAir());
            switch (step[0]) {
                case 0 -> {
                    expect(helper, whole, "the vein should start whole");
                    BlockPos.betweenClosed(hollow, hollow.offset(1, 2, 1))
                            .forEach(pos -> level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
                    pod.setPos(hollow.getX() + 1, hollow.getY(), hollow.getZ() + 1);
                    level.addFreshEntity(pod);
                    mine(level, vein);
                }
                case 1 -> {
                    expect(helper, empty, "a pod under the vein was buried");
                    pod.setPos(vein.minX() + 1, vein.maxY() + 1, vein.minZ() + 1);
                }
                case 2 -> {
                    expect(helper, empty, "a pod parked in the pit had the vein filled under it");
                    pod.discard();
                }
                case 3 -> {
                    expect(helper, whole, "the vein should fill once nobody is below the road");
                    mine(level, vein);
                }
                default -> {
                    expect(helper, empty, "one player had a second fill");
                    helper.succeed();
                }
            }
            step[0]++;
            since[0] = 0;
        });
    }

    private static void mine(ServerLevel level, BoundingBox vein) {
        BlockPos.betweenClosedStream(vein).forEach(pos -> level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
    }

    /**
     * Puts {@code lamps} out when the test ends. A server tick lights them, outside what {@code restoreOnFinish}
     * follows,
     * and a later build of the colony must find them as it left them.
     */
    private static void darkenOnFinish(GameTestHelper helper, ServerLevel level, List<BlockPos> lamps) {
        TestCleanups.onFinish(
                helper,
                () -> lamps.forEach(lamp -> {
                    BlockState state = level.getBlockState(lamp);
                    if (state.is(ColonyBlocks.COMPANY_LAMP)) {
                        level.setBlockAndUpdate(lamp, state.setValue(TextureProperties.ACTIVE, false));
                    }
                }));
    }

    private static HaulRoad road(GameTestHelper helper) {
        return HaulRoad.of(helper.getLevel().getServer())
                .orElseThrow(() -> failure(helper, "the world's colony has no Haul Road"));
    }

    /** Runs {@code body} once the road's chunks, from its head to the pad, hold their blocks. */
    private static void onRoadLoaded(GameTestHelper helper, ServerLevel level, HaulRoad road, Runnable body) {
        BlockPos head = road.roadHead().pos();
        int end = road.lamps().getLast().getX() + 48;
        FarChunks.whenBlocksLoaded(
                helper, FarChunks.overBlocks(level, head.getX() - 16, head.getZ() - 24, end, head.getZ() + 24), body);
    }

    private static void standable(GameTestHelper helper, ServerLevel level, BlockPos feet, int aside, int tall) {
        for (int x = -aside; x <= aside; x++) {
            for (int z = -aside; z <= aside; z++) {
                BlockPos floor = feet.offset(x, -1, z);
                expect(helper, solid(level, floor), "no floor at %s", floor);
                for (int up = 1; up <= tall; up++) {
                    BlockState above = level.getBlockState(floor.above(up));
                    expect(helper, !solid(level, floor.above(up)), "%s is in the way at %s", above, floor.above(up));
                }
            }
        }
    }

    private static boolean solid(ServerLevel level, BlockPos pos) {
        return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    private static boolean lit(ServerLevel level, BlockPos lamp) {
        BlockState state = level.getBlockState(lamp);
        return state.is(ColonyBlocks.COMPANY_LAMP) && state.getValue(TextureProperties.ACTIVE);
    }

    private static MockPlayer player(GameTestHelper helper, String name, BlockPos by) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.teleportTo(helper.getLevel(), Vec3.atBottomCenterOf(by.south(2)), 180, 0);
        return mock;
    }

    private static void charter(GameTestHelper helper, ServerPlayer player) {
        String name = "Road " + UUID.randomUUID().toString().substring(0, 8);
        expect(
                helper,
                Charters.found(helper.getLevel().getServer(), player.getUUID(), name)
                        .isEmpty(),
                "could not found %s",
                name);
    }

    private static void use(GameTestHelper helper, ServerPlayer player, BlockPos pos) {
        helper.getLevel()
                .getBlockState(pos)
                .useWithoutItem(
                        helper.getLevel(), player, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    private static int count(ServerPlayer player, net.minecraft.world.item.Item item) {
        return player.getInventory().getNonEquipmentItems().stream()
                .filter(stack -> stack.is(item))
                .mapToInt(ItemStack::getCount)
                .sum();
    }
}
