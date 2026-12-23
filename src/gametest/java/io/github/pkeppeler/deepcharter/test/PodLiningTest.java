package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OddPods;
import io.github.pkeppeler.deepcharter.test.support.OreBlocks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestHolders;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for hand lining (#313), in the overworld test area (the drill and the layer rock are in {@code PodLiningDrillTest}).
 * Each test builds a block of stone with a 2 x 2 bore in it, x 4 to 5 and z 4 to 5, and a Mole standing on the bore's floor at y 2, so
 * the pod's slab is the cells x 4 to 5 and z 4 to 5, and the ring of cells it lines is x 3 and 6, z 3 and 6, from y 1 to 3.
 * Cells are given relative to the test, like the helper takes them.
 */
public class PodLiningTest {
    /** The structure, 10 by 10, so the block of rock round the bore fits it. */
    private static final String STRUCTURE = "deepcharter-test:pod_lining";

    private static final int ROCK = 10;
    private static final BlockPos POD_AT = new BlockPos(5, 2, 5);
    /** A cell east of the bore, in the ring, and the one behind it, in the cave the test cuts. */
    private static final int RING_EAST = 6;

    private static final int BEHIND = 7;
    /** The ticks lava needs to run through two cells: about three flow steps of 30 ticks each, with some margin. */
    private static final int FLOW_TICKS = 150;

    private static final int LINING_BUDGET_TICKS = 400;
    private static final String ATTACHMENTS_KEY = "fabric:attachments";

    private record Rig(PodEntity pod, MockPlayer pilot) {}

    /** A block of stone with the bore cut in it. */
    private static void rock(GameTestHelper helper) {
        for (int x = 0; x < ROCK; x++) {
            for (int y = 1; y <= 7; y++) {
                for (int z = 0; z < ROCK; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
            }
        }
        for (int x = 4; x <= 5; x++) {
            for (int y = 2; y <= 4; y++) {
                for (int z = 4; z <= 5; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            }
        }
    }

    /** A cave of air east of the bore, two cells wide: its first column is in the ring, and the second is behind the lining. */
    private static void caveEast(GameTestHelper helper) {
        for (int x = RING_EAST; x <= BEHIND; x++) {
            for (int y = 2; y <= 3; y++) {
                for (int z = 4; z <= 5; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            }
        }
    }

    private static List<BlockPos> ringEast() {
        List<BlockPos> cells = new ArrayList<>();
        for (int y = 2; y <= 3; y++) {
            for (int z = 4; z <= 5; z++) {
                cells.add(new BlockPos(RING_EAST, y, z));
            }
        }
        return cells;
    }

    /** The pod on the bore's floor, and a survival pilot in its seat. The pod is nobody's: anyone may use its stores. */
    private static Rig seat(GameTestHelper helper, String name, int rack) {
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(POD_AT.getX(), POD_AT.getY(), POD_AT.getZ()));
        PodLining.modify(pod, state -> new PodLining.State(0, rack, 0, false, false));
        MockPlayer pilot = MockPlayers.join(helper, name);
        pilot.player().setGameMode(GameType.SURVIVAL);
        pilot.teleportTo(helper.getLevel(), pod.position(), 0f, 0f);
        if (!pilot.player().startRiding(pod, true, false)) {
            throw failure(helper, "the pilot could not board the pod");
        }
        return new Rig(pod, pilot);
    }

    private static void carry(Rig rig, int bricks) {
        rig.pilot.player().getInventory().add(new ItemStack(SlagBrick.item(), bricks));
    }

    private static int carried(Rig rig) {
        int count = 0;
        for (int slot = 0; slot < rig.pilot.player().getInventory().getContainerSize(); slot++) {
            ItemStack stack = rig.pilot.player().getInventory().getItem(slot);
            if (stack.is(SlagBrick.item())) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static boolean isBrick(GameTestHelper helper, BlockPos relative) {
        return helper.getBlockState(relative).is(SlagBrick.BLOCK);
    }

    private static long bricksIn(GameTestHelper helper, List<BlockPos> cells) {
        return cells.stream().filter(cell -> isBrick(helper, cell)).count();
    }

    /** The positions a press would line for the whole ring, read from the plan the lining runs. */
    private static List<BlockPos> lined(PodEntity pod) {
        return PodLining.plan(pod, true).stream().map(PodLining.Cell::pos).toList();
    }

    /** The positions a press with lava in reach covers before it stops. */
    private static List<BlockPos> covered(PodEntity pod) {
        return PodLining.plan(pod, false).stream().map(PodLining.Cell::pos).toList();
    }

    /** Runs {@code done} on the first tick after the lining has ended, and fails if it does not end in time. */
    private static void whenLiningEnds(GameTestHelper helper, Rig rig, Runnable done) {
        boolean[] finished = {false};
        TestTicks.each(helper, () -> {
            if (!finished[0] && !PodLining.working(rig.pod)) {
                finished[0] = true;
                done.run();
            }
        });
    }

    /** #2213: the slag rack of the Mole a player holds is theirs while they are in no charter; no other pod's is. */
    @GameTest(structure = STRUCTURE)
    public void aPlayerInNoCharterLinesFromTheRackOfTheirOwnMoleOnly(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        Rig rig = seat(helper, "Removed liner", 8);
        UUID director = UUID.randomUUID();
        MinecraftServer server = helper.getLevel().getServer();
        String charter = "Rack " + director.toString().substring(0, 8);
        if (Charters.found(server, director, charter).isPresent()) {
            throw failure(helper, "founding the charter should succeed");
        }
        PodComponents.register(
                rig.pod, Charters.findByName(server, charter).orElseThrow().id());

        PodLining.toggle(rig.pilot.player());
        if (PodLining.working(rig.pod) || !PodLining.of(rig.pod).dry()) {
            throw failure(
                    helper, "a rider with no right to the pod should have no brick, got %s", PodLining.of(rig.pod));
        }
        TestHolders.hold(rig.pod, rig.pilot.player().getUUID());
        PodLining.toggle(rig.pilot.player());
        if (!PodLining.working(rig.pod)) {
            throw failure(helper, "the Mole's holder should line from its rack, got %s", PodLining.of(rig.pod));
        }
        helper.succeed();
    }

    /**
     * #1673: with lava in two cells of the ring, a press covers those two and stops, leaving the open cave cells of the
     * ring; a second press, with no lava left in reach, lines the whole ring. The LINING readout names the part laid.
     */
    @GameTest(structure = STRUCTURE, maxTicks = LINING_BUDGET_TICKS)
    public void aPressCoversTheLavaAndStopsAndASecondPressLinesTheRing(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        BlockPos lava = new BlockPos(3, 2, 4);
        BlockPos upperLava = new BlockPos(3, 3, 5);
        helper.setBlock(lava, Blocks.LAVA);
        helper.setBlock(upperLava, Blocks.LAVA);
        // Cells that are not open stay as they are: company rock, an ore, and plain stone.
        BlockPos companyRock = new BlockPos(4, 2, 3);
        BlockPos ore = new BlockPos(5, 3, 6);
        BlockPos stone = new BlockPos(5, 2, 3);
        helper.setBlock(companyRock, HazardBlocks.COMPANY_ROCK);
        helper.setBlock(ore, OreBlocks.of(OreType.IRONIUM));
        Rig rig = seat(helper, "Lining pilot", 20);

        List<BlockPos> lavaCells = List.of(helper.absolutePos(lava), helper.absolutePos(upperLava));
        List<BlockPos> plan = lined(rig.pod);
        List<BlockPos> expected =
                new ArrayList<>(ringEast().stream().map(helper::absolutePos).toList());
        expected.addAll(lavaCells);
        if (plan.size() != expected.size() || !plan.containsAll(expected)) {
            throw failure(
                    helper,
                    "the whole plan should be the four cave cells in the ring and the two lava cells, not %s",
                    plan);
        }
        if (!plan.subList(0, 2).containsAll(lavaCells)) {
            throw failure(helper, "the lava cells should be lined first, the plan starts with %s", plan.subList(0, 2));
        }
        List<Integer> heights = plan.stream().skip(2).map(BlockPos::getY).toList();
        if (!heights.equals(heights.stream().sorted().toList())) {
            throw failure(helper, "after the lava the lowest cells should come first, the plan is %s", plan);
        }
        List<BlockPos> cover = covered(rig.pod);
        if (cover.size() != 2 || !cover.containsAll(lavaCells)) {
            throw failure(
                    helper, "a press with lava in reach covers the two lava cells and nothing else, not %s", cover);
        }
        if (PodLining.plan(rig.pod, true).stream()
                .anyMatch(cell ->
                        cell.part() != (lavaCells.contains(cell.pos()) ? PodLining.Part.LAVA : PodLining.Part.RING))) {
            throw failure(
                    helper,
                    "the lava cells are the plan's LAVA part and the cave its RING: %s",
                    PodLining.plan(rig.pod, true));
        }

        PodLining.toggle(rig.pilot.player());
        PodLining.State begun = PodLining.of(rig.pod);
        if (!begun.working() || begun.whole() || begun.part() != PodLining.Part.LAVA) {
            throw failure(helper, "a press with lava in reach should start covering the lava, got %s", begun);
        }
        boolean[] ringStarted = {false};
        boolean[] finished = {false};
        TestTicks.each(helper, () -> {
            if (finished[0] || PodLining.working(rig.pod)) {
                return;
            }
            if (!ringStarted[0]) {
                ringStarted[0] = true;
                PodLining.State covered = PodLining.of(rig.pod);
                if (!isBrick(helper, lava) || !isBrick(helper, upperLava) || bricksIn(helper, ringEast()) != 0) {
                    throw failure(helper, "the two lava cells should be slag brick and the cave cells still open");
                }
                if (covered.used() != 2 || covered.bricks() != 18 || covered.dry()) {
                    throw failure(helper, "covering the lava takes two bricks of 20, leaving 18: got %s", covered);
                }
                if (!covered(rig.pod).isEmpty()) {
                    throw failure(helper, "covered lava leaves nothing to cover: %s", covered(rig.pod));
                }
                PodLining.toggle(rig.pilot.player());
                PodLining.State ring = PodLining.of(rig.pod);
                if (!ring.working() || !ring.whole() || ring.part() != PodLining.Part.RING) {
                    throw failure(
                            helper, "a second press with the lava covered should line the whole ring, got %s", ring);
                }
                return;
            }
            finished[0] = true;
            PodLining.State after = PodLining.of(rig.pod);
            if (bricksIn(helper, ringEast()) != 4) {
                throw failure(helper, "the second press should brick the four cave cells");
            }
            if (!helper.getBlockState(companyRock).is(HazardBlocks.COMPANY_ROCK)
                    || !helper.getBlockState(ore).is(OreBlocks.of(OreType.IRONIUM))
                    || !helper.getBlockState(stone).is(Blocks.STONE)) {
                throw failure(helper, "company rock, ore and stone must be left as they are");
            }
            if (after.used() != 4 || after.bricks() != 14 || after.dry()) {
                throw failure(helper, "the ring takes four bricks of the 18 left, leaving 14: got %s", after);
            }
            BlockPos behind = new BlockPos(BEHIND, 2, 4);
            if (!helper.getBlockState(behind).isAir()) {
                throw failure(helper, "the cave cell behind the lining is not in the ring and must stay open");
            }
            if (!lined(rig.pod).isEmpty()) {
                throw failure(helper, "a lined slab has nothing left to line");
            }
            helper.succeed();
        });
    }

    @GameTest(structure = STRUCTURE, maxTicks = LINING_BUDGET_TICKS)
    public void lavaUnderTheSlabIsLinedAndSolidRockUnderItIsNot(GameTestHelper helper) {
        rock(helper);
        // Under the slab the pod will bore next (y 1) and under that (y 0): one lava block in each, and rock in the
        // other cells.
        BlockPos next = new BlockPos(4, 1, 4);
        BlockPos beneath = new BlockPos(5, 0, 5);
        helper.setBlock(next, Blocks.LAVA);
        helper.setBlock(beneath, Blocks.LAVA);
        Rig rig = seat(helper, "Floor pilot", 20);
        List<BlockPos> plan = lined(rig.pod);
        List<BlockPos> expected = List.of(helper.absolutePos(next), helper.absolutePos(beneath));
        if (plan.size() != 2 || !plan.containsAll(expected)) {
            throw failure(helper, "the lava in the footprint under the pod, and only it, is lined: %s", plan);
        }
        PodLining.toggle(rig.pilot.player());
        whenLiningEnds(helper, rig, () -> {
            if (!isBrick(helper, next)
                    || !isBrick(helper, beneath)
                    || helper.getBlockState(new BlockPos(5, 1, 5)).is(SlagBrick.BLOCK)) {
                throw failure(helper, "both lava blocks are slag brick now, and the stone beside them is stone");
            }
            helper.succeed();
        });
    }

    /**
     * #382, changed by #400: the pilot's feet stand on the pod's floor, so they are not in the cell under the pod (a seat once hung them below it), and that
     * cell is lined; a stranger standing there blocks it.
     */
    @GameTest(structure = STRUCTURE)
    public void aStrangerInTheCellUnderThePodBlocksItButItsPilotDoesNot(GameTestHelper helper) {
        rock(helper);
        BlockPos next = new BlockPos(4, 1, 4);
        helper.setBlock(next, Blocks.LAVA);
        Rig rig = seat(helper, "Seated pilot", 20);
        AABB cell = new AABB(helper.absolutePos(next));
        if (rig.pilot.player().getBoundingBox().intersects(cell)) {
            throw failure(
                    helper,
                    "the pilot's feet should be on the pod's floor, not in the cell under the pod, %s",
                    rig.pilot.player().getBoundingBox());
        }
        if (!lined(rig.pod).contains(helper.absolutePos(next))) {
            throw failure(helper, "the cell under the pod is lined: %s", lined(rig.pod));
        }
        MockPlayer stranger = MockPlayers.join(helper, "Stranger");
        stranger.teleportTo(helper.getLevel(), helper.absoluteVec(Vec3.atBottomCenterOf(next)), 0f, 0f);
        if (lined(rig.pod).contains(helper.absolutePos(next))) {
            throw failure(
                    helper, "a stranger stands in the cell under the pod, so it is not lined: %s", lined(rig.pod));
        }
        helper.succeed();
    }

    /**
     * A seat is per chassis, and one that hangs its rider's feet below the pod's own puts the rider in the cell under the pod. No shipped seat does
     * (#400), so the test chassis does, 0.1 below: the pod's own pilot must not stop that cell from being lined.
     */
    @GameTest(structure = STRUCTURE)
    public void aRiderWhoseFeetHangBelowThePodDoesNotBlockTheCellUnderIt(GameTestHelper helper) {
        rock(helper);
        // A 4-wide bore for the test chassis, x 3 to 6 and z 3 to 6, and the pod on its corner point (5, 5): the
        // rider's box covers the cells 4 and 5.
        for (int x = 3; x <= 6; x++) {
            for (int y = 2; y <= 4; y++) {
                for (int z = 3; z <= 6; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            }
        }
        BlockPos under = new BlockPos(5, 1, 5);
        helper.setBlock(under, Blocks.LAVA);
        PodEntity pod = helper.spawn(OddPods.TYPE, new Vec3(5, 2, 5));
        MockPlayer pilot = MockPlayers.join(helper, "Low pilot");
        pilot.player().setGameMode(GameType.SURVIVAL);
        pilot.teleportTo(helper.getLevel(), pod.position(), 0f, 0f);
        if (!pilot.player().startRiding(pod, true, false)) {
            throw failure(helper, "the pilot could not board the pod");
        }
        if (!pilot.player().getBoundingBox().intersects(new AABB(helper.absolutePos(under)))) {
            throw failure(
                    helper,
                    "the pilot's feet should hang into the cell under the pod, %s, or this test shows nothing",
                    pilot.player().getBoundingBox());
        }
        if (!lined(pod).contains(helper.absolutePos(under))) {
            throw failure(
                    helper,
                    "the pod's own pilot hangs into the cell under it, and that cell is still lined: %s",
                    lined(pod));
        }
        helper.succeed();
    }

    @GameTest(structure = STRUCTURE, maxTicks = LINING_BUDGET_TICKS)
    public void aBlockThatOnlyHoldsWaterIsNotOpenAndStays(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        // A waterlogged chest in the ring holds water, and so reads as a fluid cell, but it is a block with an
        // inventory: lining must not delete it.
        BlockPos chest = new BlockPos(RING_EAST, 2, 4);
        helper.setBlock(chest, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
        Rig rig = seat(helper, "Chest pilot", 20);
        if (lined(rig.pod).contains(helper.absolutePos(chest))) {
            throw failure(helper, "a waterlogged chest is not an open cell");
        }
        PodLining.toggle(rig.pilot.player());
        whenLiningEnds(helper, rig, () -> {
            if (!helper.getBlockState(chest).is(Blocks.CHEST) || bricksIn(helper, ringEast()) != 3) {
                throw failure(
                        helper,
                        "the chest stays and the other three cave cells are lined, placed %s",
                        bricksIn(helper, ringEast()));
            }
            helper.succeed();
        });
    }

    /**
     * #1673: lava in reach that no brick can go over (another pod stands in it) starts no lining, not even of the rest
     * of the ring: the press says there is nothing to line, and the open cave cells stay open.
     */
    @GameTest(structure = STRUCTURE)
    public void lavaThatCannotBeCoveredStartsNoRingEither(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        BlockPos lava = new BlockPos(3, 2, 4);
        helper.setBlock(lava, Blocks.LAVA);
        // A second pod stands over the lava cell, its box in the rock west of the ring.
        helper.spawn(PodRegistry.POD, new Vec3(3, 2, 4));
        Rig rig = seat(helper, "Blocked pilot", 20);
        if (!covered(rig.pod).isEmpty() || lined(rig.pod).isEmpty()) {
            throw failure(
                    helper,
                    "the lava is blocked and the cave is open: cover %s, whole %s",
                    covered(rig.pod),
                    lined(rig.pod));
        }
        PodLining.toggle(rig.pilot.player());
        if (PodLining.working(rig.pod) || bricksIn(helper, ringEast()) != 0) {
            throw failure(helper, "lava that cannot be covered should start no lining, not even of the ring");
        }
        // The action bar line reaches the mock pilot's connection on a later tick.
        helper.runAfterDelay(2, () -> {
            List<String> said = rig.pilot.actionBarMessages().stream()
                    .map(PodLiningTest::keyOf)
                    .toList();
            if (!said.contains("deepcharter.pod.lining.nothing")
                    || PodLining.working(rig.pod)
                    || bricksIn(helper, ringEast()) != 0) {
                throw failure(helper, "the press should say there is nothing to line and lay nothing, said %s", said);
            }
            helper.setBlock(lava, Blocks.STONE);
            helper.succeed();
        });
    }

    @GameTest(structure = STRUCTURE)
    public void aCellHoldingAnotherPodIsNotBrickedIn(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        // A second pod stands in the cave, its box over the ring column.
        helper.spawn(PodRegistry.POD, new Vec3(BEHIND, 2, 5));
        Rig rig = seat(helper, "Neighbour pilot", 20);
        if (!lined(rig.pod).isEmpty()) {
            throw failure(helper, "the cells the other pod fills are not lined: %s", lined(rig.pod));
        }
        PodLining.toggle(rig.pilot.player());
        if (PodLining.working(rig.pod) || bricksIn(helper, ringEast()) != 0) {
            throw failure(helper, "nothing is lined round a slab whose open cells hold a pod");
        }
        helper.succeed();
    }

    @GameTest(structure = STRUCTURE)
    public void fusedClearsTheOutOfBrickLineAndPlacedDoesNot(GameTestHelper helper) {
        PodLining.State dry = new PodLining.State(10, 2, 3, false, true);
        if (dry.fused(2, 1).dry()) {
            throw failure(helper, "a fuse puts stock in the rack, which clears the out-of-brick line");
        }
        if (!dry.placed(true).dry() || !dry.placed(false).dry()) {
            throw failure(helper, "placing a brick is not new stock, so it leaves the out-of-brick line as it was");
        }
        helper.succeed();
    }

    @GameTest(structure = STRUCTURE, maxTicks = LINING_BUDGET_TICKS)
    public void aBrickGoesInEveryEightTicksAndEveryPlacementGivesFeedback(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        Rig rig = seat(helper, "Counting pilot", 20);
        PodLining.toggle(rig.pilot.player());
        List<Long> placedAt = new ArrayList<>();
        long[] seen = {0};
        boolean[] ended = {false};
        TestTicks.each(helper, () -> {
            long bricks = bricksIn(helper, ringEast());
            if (bricks > seen[0]) {
                seen[0] = bricks;
                placedAt.add(helper.getLevel().getGameTime());
            }
            if (!ended[0] && !PodLining.working(rig.pod)) {
                ended[0] = true;
                List<Long> gaps = new ArrayList<>();
                for (int i = 1; i < placedAt.size(); i++) {
                    gaps.add(placedAt.get(i) - placedAt.get(i - 1));
                }
                if (placedAt.size() != 4 || !gaps.stream().allMatch(gap -> gap == 8)) {
                    throw failure(
                            helper, "four bricks, one every 8 ticks, expected: placed at %s, gaps %s", placedAt, gaps);
                }
                List<String> progress = rig.pilot.actionBarMessages().stream()
                        .map(PodLiningTest::keyOf)
                        .toList();
                if (!progress.contains("deepcharter.pod.lining.progress")) {
                    throw failure(
                            helper,
                            "each brick should show the count used and left in the action bar, the pilot saw %s",
                            progress);
                }
                helper.succeed();
            }
        });
    }

    @GameTest(structure = STRUCTURE, maxTicks = LINING_BUDGET_TICKS)
    public void thePodHoldsStillWhileTheArmWorksAndMovesAgainAfter(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        Rig rig = seat(helper, "Still pilot", 20);
        PodStats stock = PodStats.of(rig.pod);
        if (stock.horizontalSpeed() <= 0f || stock.thrustAcceleration() <= 0f) {
            throw failure(
                    helper,
                    "an idle Mole drives and climbs, speed %s and thrust %s",
                    stock.horizontalSpeed(),
                    stock.thrustAcceleration());
        }
        PodLining.toggle(rig.pilot.player());
        PodStats lining = PodStats.of(rig.pod);
        if (lining.horizontalSpeed() != 0f || lining.thrustAcceleration() != 0f) {
            throw failure(
                    helper,
                    "a lining pod neither drives nor climbs: speed %s, thrust %s",
                    lining.horizontalSpeed(),
                    lining.thrustAcceleration());
        }
        whenLiningEnds(helper, rig, () -> {
            PodStats after = PodStats.of(rig.pod);
            if (after.horizontalSpeed() != stock.horizontalSpeed()
                    || after.thrustAcceleration() != stock.thrustAcceleration()) {
                throw failure(helper, "a pod whose lining is over drives and climbs again");
            }
            helper.succeed();
        });
    }

    @GameTest(structure = STRUCTURE, maxTicks = LINING_BUDGET_TICKS)
    public void aSecondPressStopsTheLiningWhereItStands(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        Rig rig = seat(helper, "Stopping pilot", 20);
        PodLining.toggle(rig.pilot.player());
        helper.runAfterDelay(12, () -> {
            PodLining.toggle(rig.pilot.player());
            PodLining.State stopped = PodLining.of(rig.pod);
            long placed = bricksIn(helper, ringEast());
            if (stopped.working()
                    || placed == 0
                    || placed == 4
                    || stopped.used() != placed
                    || stopped.bricks() != 20 - placed) {
                throw failure(
                        helper,
                        "a press partway stops with some bricks placed: working %s, placed %s, used %s, rack %s",
                        stopped.working(),
                        placed,
                        stopped.used(),
                        stopped.bricks());
            }
            helper.runAfterDelay(30, () -> {
                if (bricksIn(helper, ringEast()) != placed) {
                    throw failure(helper, "a stopped lining places nothing more");
                }
                helper.succeed();
            });
        });
    }

    @GameTest(structure = STRUCTURE)
    public void noBrickMeansNoLiningAndTheOutOfBrickLine(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        Rig rig = seat(helper, "Empty-handed pilot", 0);
        PodLining.toggle(rig.pilot.player());
        PodLining.State state = PodLining.of(rig.pod);
        if (state.working() || !state.dry() || bricksIn(helper, ringEast()) != 0) {
            throw failure(
                    helper,
                    "with no brick anywhere nothing starts and the pod shows it ran dry: working %s, dry %s, placed %s",
                    state.working(),
                    state.dry(),
                    bricksIn(helper, ringEast()));
        }
        helper.succeed();
    }

    @GameTest(structure = STRUCTURE)
    public void aSlabWithNothingOpenIsNotLinedAndCostsNothing(GameTestHelper helper) {
        rock(helper);
        Rig rig = seat(helper, "Walled-in pilot", 20);
        PodLining.toggle(rig.pilot.player());
        PodLining.State state = PodLining.of(rig.pod);
        if (state.working() || state.dry() || state.bricks() != 20) {
            throw failure(
                    helper,
                    "a slab in solid rock has nothing to line: working %s, dry %s, rack %s",
                    state.working(),
                    state.dry(),
                    state.bricks());
        }
        helper.succeed();
    }

    @GameTest(structure = STRUCTURE, maxTicks = LINING_BUDGET_TICKS)
    public void liningRunsDryPartwayAndLeavesTheRestUnlined(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        Rig rig = seat(helper, "Short pilot", 2);
        PodLining.toggle(rig.pilot.player());
        boolean[] ended = {false};
        TestTicks.each(helper, () -> {
            if (!ended[0] && !PodLining.working(rig.pod)) {
                ended[0] = true;
                PodLining.State state = PodLining.of(rig.pod);
                if (!state.dry() || state.bricks() != 0 || state.used() != 2 || bricksIn(helper, ringEast()) != 2) {
                    throw failure(
                            helper,
                            "two bricks line two cells and the third press finds none: dry %s, rack %s, used %s, placed %s",
                            state.dry(),
                            state.bricks(),
                            state.used(),
                            bricksIn(helper, ringEast()));
                }
                PodLining.toggle(rig.pilot.player());
                if (!PodLining.of(rig.pod).dry() || PodLining.working(rig.pod)) {
                    throw failure(helper, "pressing again with none left must not start");
                }
                carry(rig, 1);
                PodLining.toggle(rig.pilot.player());
                if (PodLining.of(rig.pod).dry() || !PodLining.working(rig.pod)) {
                    throw failure(
                            helper, "a brick in the pack starts the lining again and clears the out-of-brick line");
                }
                PodLining.toggle(rig.pilot.player());
                helper.succeed();
            }
        });
    }

    @GameTest(structure = STRUCTURE, maxTicks = LINING_BUDGET_TICKS)
    public void theRackIsUsedBeforeThePackAndEachBrickIsTakenOnce(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        Rig rig = seat(helper, "Both pilot", 2);
        carry(rig, 4);
        PodLining.toggle(rig.pilot.player());
        whenLiningEnds(helper, rig, () -> {
            PodLining.State state = PodLining.of(rig.pod);
            if (bricksIn(helper, ringEast()) != 4 || state.bricks() != 0 || carried(rig) != 2 || state.used() != 4) {
                throw failure(
                        helper,
                        "four cells take the 2 in the rack, then 2 from the pack: placed %s, rack %s, pack %s, used %s",
                        bricksIn(helper, ringEast()),
                        state.bricks(),
                        carried(rig),
                        state.used());
            }
            helper.succeed();
        });
    }

    @GameTest(structure = STRUCTURE, maxTicks = LINING_BUDGET_TICKS)
    public void anotherChartersRackIsOffLimitsAndOnlyThePackIsUsed(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        MinecraftServer server = helper.getLevel().getServer();
        Rig rig = seat(helper, "Intruder", 5);
        MockPlayer owner = MockPlayers.join(helper, "Owner");
        if (Charters.found(
                        server,
                        owner.player().getUUID(),
                        "Lining owner " + owner.player().getScoreboardName())
                .isPresent()) {
            throw failure(helper, "the owner could not found a charter");
        }
        PodComponents.register(
                rig.pod,
                Charters.charterOfOrThrow(server, owner.player().getUUID())
                        .orElseThrow()
                        .id());
        carry(rig, 2);
        PodLining.toggle(rig.pilot.player());
        whenLiningEnds(helper, rig, () -> {
            PodLining.State state = PodLining.of(rig.pod);
            if (bricksIn(helper, ringEast()) != 2 || state.bricks() != 5 || carried(rig) != 0 || !state.dry()) {
                throw failure(
                        helper,
                        "a pilot who may not use the pod's stores lines only with the pack: placed %s, rack %s, pack %s, dry %s",
                        bricksIn(helper, ringEast()),
                        state.bricks(),
                        carried(rig),
                        state.dry());
            }
            helper.succeed();
        });
    }

    @GameTest(structure = STRUCTURE, maxTicks = LINING_BUDGET_TICKS)
    public void aPassengerWhoIsNotThePilotCannotLine(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        Rig rig = seat(helper, "Real pilot", 20);
        MockPlayer outsider = MockPlayers.join(helper, "Bystander");
        outsider.player().setGameMode(GameType.SURVIVAL);
        PodLining.toggle(outsider.player());
        if (PodLining.working(rig.pod) || PodLining.of(rig.pod).bricks() != 20) {
            throw failure(helper, "a player who does not ride the pod cannot start its lining");
        }
        helper.succeed();
    }

    @GameTest(structure = STRUCTURE, maxTicks = FLOW_TICKS + 20)
    public void withoutALiningLavaBehindTheCaveFloodsTheBore(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        for (int y = 2; y <= 3; y++) {
            for (int z = 4; z <= 5; z++) {
                helper.setBlock(new BlockPos(BEHIND, y, z), Blocks.LAVA);
            }
        }
        helper.runAfterDelay(FLOW_TICKS, () -> {
            if (lavaInBore(helper) == 0) {
                throw failure(
                        helper,
                        "the control: lava behind an open cave should reach the bore, or the lined test below proves nothing");
            }
            clearLava(helper);
            helper.succeed();
        });
    }

    @GameTest(structure = STRUCTURE, maxTicks = LINING_BUDGET_TICKS + FLOW_TICKS + 20)
    public void aLinedSlabBesideALavaPocketStaysDry(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        Rig rig = seat(helper, "Dry pilot", 20);
        PodLining.toggle(rig.pilot.player());
        whenLiningEnds(helper, rig, () -> {
            for (int y = 2; y <= 3; y++) {
                for (int z = 4; z <= 5; z++) {
                    helper.setBlock(new BlockPos(BEHIND, y, z), Blocks.LAVA);
                }
            }
            helper.runAfterDelay(FLOW_TICKS, () -> {
                if (lavaInBore(helper) != 0) {
                    throw failure(
                            helper, "lava must not reach a lined slab: %s lava blocks in the bore", lavaInBore(helper));
                }
                if (bricksIn(helper, ringEast()) != 4) {
                    throw failure(
                            helper,
                            "lava must not replace a lining block, %s of 4 are left",
                            bricksIn(helper, ringEast()));
                }
                clearLava(helper);
                helper.succeed();
            });
        });
    }

    private static long lavaInBore(GameTestHelper helper) {
        return boreCells().stream()
                .filter(cell -> helper.getLevel()
                        .getFluidState(helper.absolutePos(cell))
                        .is(FluidTags.LAVA))
                .count();
    }

    private static List<BlockPos> boreCells() {
        List<BlockPos> cells = new ArrayList<>();
        for (int x = 4; x <= 5; x++) {
            for (int y = 2; y <= 4; y++) {
                for (int z = 4; z <= 5; z++) {
                    cells.add(new BlockPos(x, y, z));
                }
            }
        }
        return cells;
    }

    /** The test's lava leaves the area when it ends, or it keeps flowing into the next test that reuses these cells. */
    private static void clearLava(GameTestHelper helper) {
        for (int x = 0; x < ROCK + 2; x++) {
            for (int y = 1; y <= 7; y++) {
                for (int z = 0; z < ROCK; z++) {
                    BlockPos cell = new BlockPos(x, y, z);
                    if (helper.getLevel()
                            .getFluidState(helper.absolutePos(cell))
                            .is(FluidTags.LAVA)) {
                        helper.setBlock(cell, Blocks.AIR);
                    }
                }
            }
        }
    }

    @GameTest(structure = STRUCTURE)
    public void theLiningStockCutsLiftLikeCargoAndIsSavedWithThePod(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(POD_AT.getX(), POD_AT.getY(), POD_AT.getZ()));
        float empty = PodEvents.extraMass(pod);
        PodLining.modify(pod, state -> new PodLining.State(10, 4, 3, false, true));
        float loaded = PodEvents.extraMass(pod);
        // 10 spoil at 0.1 and 4 bricks at 0.2.
        if (empty != 0f || Math.abs(loaded - 1.8f) > 1e-4f) {
            throw failure(helper, "10 spoil and 4 bricks weigh 1.8 and an empty pod 0, got %s and %s", loaded, empty);
        }
        ServerLevel level = helper.getLevel();
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        PodEntity loadedPod = TestEntities.create(PodRegistry.POD, level);
        loadedPod.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
        if (!PodLining.of(loadedPod).equals(new PodLining.State(10, 4, 3, false, true))) {
            throw failure(helper, "the stock must survive a save and a load, got %s", PodLining.of(loadedPod));
        }
        pod.discard();
        helper.succeed();
    }

    /**
     * A pod saved before #1673 (version 1: no mode, no part) loads with its stock as a whole-ring lining and saves as
     * version 2.
     */
    @GameTest(structure = STRUCTURE)
    public void aVersionOneLiningStateLoadsAsAWholeRingAndSavesAsVersionTwo(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(POD_AT.getX(), POD_AT.getY(), POD_AT.getZ()));
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        pod.discard();
        CompoundTag old = new CompoundTag();
        old.putInt("version", 1);
        old.putInt("spoil", 10);
        old.putInt("bricks", 4);
        old.putInt("used", 3);
        old.putBoolean("working", false);
        old.putBoolean("dry", true);
        CompoundTag attachments = new CompoundTag();
        attachments.put(PodLining.STATE.identifier().toString(), old);
        CompoundTag tag = output.buildResult();
        tag.put(ATTACHMENTS_KEY, attachments);
        PodEntity loaded = TestEntities.create(PodRegistry.POD, level);
        loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
        PodLining.State read = Versioned.orThrow(loaded, PodLining.STATE);
        if (!read.equals(new PodLining.State(10, 4, 3, false, true, true, PodLining.Part.RING))) {
            throw failure(helper, "a version 1 state loads with its stock as a whole-ring lining, got %s", read);
        }
        TagValueOutput again = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        loaded.saveWithoutId(again);
        CompoundTag saved = again.buildResult()
                .getCompound(ATTACHMENTS_KEY)
                .flatMap(all -> all.getCompound(PodLining.STATE.identifier().toString()))
                .orElseThrow(() -> failure(helper, "the loaded pod saved no lining state"));
        // Pinned literally: version 2 and the two new fields by these names.
        if (saved.getIntOr("version", -1) != 2
                || !saved.getBooleanOr("whole", false)
                || !saved.getStringOr("part", "").equals("ring")) {
            throw failure(helper, "it saves back as version 2 with whole and part, got %s", saved);
        }
        helper.succeed();
    }

    @GameTest(structure = STRUCTURE)
    public void aLiningStateOfAnotherVersionIsKeptAndNeverThrows(GameTestHelper helper) {
        rock(helper);
        caveEast(helper);
        Rig rig = seat(helper, "Unreadable pilot", 20);
        UnreadableChecks.makeUnreadable(rig.pod, PodLining.STATE);
        UnreadableChecks.assertNoThrow(
                helper,
                "pod lining",
                Map.of(
                        "the key", () -> PodLining.toggle(rig.pilot.player()),
                        "the state", () -> PodLining.of(rig.pod),
                        "working", () -> PodLining.working(rig.pod),
                        "the mass", () -> PodEvents.extraMass(rig.pod),
                        "the stats", () -> PodStats.of(rig.pod)));
        if (!(rig.pod.getAttached(PodLining.STATE) instanceof Versioned.Unreadable<PodLining.State>)
                || PodLining.working(rig.pod)) {
            throw failure(helper, "unreadable lining state is left as it was read, and a pod with it never lines");
        }
        helper.succeed();
    }

    private static String keyOf(Component message) {
        return message.getContents() instanceof TranslatableContents contents ? contents.getKey() : message.getString();
    }
}
