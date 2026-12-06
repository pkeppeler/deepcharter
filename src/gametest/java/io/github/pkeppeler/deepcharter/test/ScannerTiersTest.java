package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Server GameTests for #74: what a scanner slice covers and shows at each tier. */
public class ScannerTiersTest {
    /** Well above the flat test world, so every tier's dive stays inside the build limits. */
    private static final int ORIGIN_Y = TestLayers.worldY(TestLayers.SURFACE, 150);

    private static final AtomicInteger CHARTERS = new AtomicInteger();

    private static BlockPos origin(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(new BlockPos(2, 0, 2));
        return new BlockPos(at.getX(), ORIGIN_Y, at.getZ());
    }

    private static ScanSlice scan(ServerLevel level, BlockPos origin, int tier) {
        return ScanSlice.scan(level, origin, Direction.EAST, tier, Chassis.MOLE, Set.of(), ScanSlice.FindReach.NONE);
    }

    private static void place(ServerLevel level, BlockPos at, Block block) {
        if (!level.setBlock(at, block.defaultBlockState(), 2)) {
            throw new IllegalStateException("could not place " + block + " at " + at);
        }
    }

    @GameTest
    public void areaGrowsWithTier(GameTestHelper helper) {
        // #1507: tier 1 is 13 blocks across; each tier above takes the range the tier below it had before,
        // fitted to the cockpit window's whole-pixel zoom steps (tier 4 one column and row wider, so it fills the
        // window at 1 px).
        int[][] expected = {{6, 2, 8}, {24, 8, 32}, {36, 12, 48}, {49, 16, 65}, {72, 24, 96}};
        for (int tier = 1; tier <= expected.length; tier++) {
            ScanArea actual = ScannerTuning.DEFAULT.area(tier);
            ScanArea wanted = new ScanArea(expected[tier - 1][0], expected[tier - 1][1], expected[tier - 1][2]);
            if (!actual.equals(wanted)) {
                throw failure(helper, "tier %d should cover %s, covers %s", tier, wanted, actual);
            }
        }
        for (int tier : new int[] {0, expected.length + 1, -1}) {
            try {
                ScannerTuning.DEFAULT.area(tier);
            } catch (IllegalArgumentException expectedRefusal) {
                continue;
            }
            throw failure(helper, "a tier %d scanner has no area and must be refused", tier);
        }
        helper.succeed();
    }

    @GameTest
    public void aHigherTierSeesOreBeyondALowerTiersRange(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        ServerLevel level = helper.getLevel();
        BlockPos origin = origin(helper);
        // Beyond tier 1 on every side, inside tier 2.
        BlockPos far = origin.offset(20, 6, 0);
        BlockPos deep = origin.offset(-20, -30, 0);
        place(level, far, Blocks.GOLD_ORE);
        place(level, deep, Blocks.DIAMOND_ORE);
        try {
            ScanSlice one = scan(level, origin, 1);
            ScanSlice two = scan(level, origin, 2);
            for (int[] cell : new int[][] {{20, 6}, {-20, -30}}) {
                if (one.area().contains(cell[0], cell[1])) {
                    throw failure(helper, "cell %s should be outside tier 1", Arrays.toString(cell));
                }
            }
            if (!two.cell(20, 6).equals(new Cell.Ore(Blocks.GOLD_ORE))
                    || !two.cell(-20, -30).equals(new Cell.Ore(Blocks.DIAMOND_ORE))) {
                throw failure(
                        helper,
                        "tier 2 should see the gold at (20, 6) and the diamond at (-20, -30), saw %s and %s",
                        two.cell(20, 6),
                        two.cell(-20, -30));
            }
            helper.succeed();
        } finally {
            place(level, far, Blocks.AIR);
            place(level, deep, Blocks.AIR);
        }
    }

    @GameTest
    public void gasShowsFromTierThreeAndLooksLikeRockBelow(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        ServerLevel level = helper.getLevel();
        BlockPos origin = origin(helper);
        BlockPos gas = origin.offset(3, -2, 0);
        BlockPos ore = origin.offset(5, -2, 0);
        place(level, gas, HazardBlocks.GAS_POCKET);
        place(level, ore, Blocks.GOLD_ORE);
        try {
            for (int tier = 1; tier <= ComponentTrack.SCANNER.maxTier(); tier++) {
                ScanSlice slice = scan(level, origin, tier);
                Cell expectedGas = tier >= 3 ? Cell.GAS : Cell.ROCK;
                if (!slice.cell(3, -2).equals(expectedGas)) {
                    throw failure(
                            helper,
                            "a gas pocket at tier %d should read as %s, read as %s",
                            tier,
                            expectedGas,
                            slice.cell(3, -2));
                }
                if (!slice.cell(5, -2).equals(new Cell.Ore(Blocks.GOLD_ORE))) {
                    throw failure(
                            helper, "ore beside gas at tier %d should still be ore, was %s", tier, slice.cell(5, -2));
                }
            }
            helper.succeed();
        } finally {
            place(level, gas, Blocks.AIR);
            place(level, ore, Blocks.AIR);
        }
    }

    /** Water is open space at every tier: there is no water hazard yet (docs/BLOCKERS.md). */
    @GameTest
    public void waterStaysOpenSpaceAtEveryTier(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        ServerLevel level = helper.getLevel();
        BlockPos origin = origin(helper);
        BlockPos water = origin.offset(1, 0, 0);
        place(level, water, Blocks.WATER);
        try {
            for (int tier = 1; tier <= ComponentTrack.SCANNER.maxTier(); tier++) {
                ScanSlice slice = scan(level, origin, tier);
                if (!slice.cell(1, 0).equals(Cell.AIR)) {
                    throw failure(helper, "water should read as air at tier %d, read %s", tier, slice.cell(1, 0));
                }
            }
            helper.succeed();
        } finally {
            place(level, water, Blocks.AIR);
        }
    }

    /** Tier 1 keeps lava as open space, so the thermal tier is worth buying; from tier 2 a source and a flowing cell are marked. */
    @GameTest
    public void lavaIsOpenSpaceAtTierOneAndMarkedFromTheThermalTier(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        ServerLevel level = helper.getLevel();
        BlockPos origin = origin(helper);
        BlockPos source = origin.offset(5, 0, 0);
        BlockPos flowing = origin.offset(6, -3, 0);
        place(level, source, Blocks.LAVA);
        if (!level.setBlock(flowing, Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, 3), 2)) {
            throw failure(helper, "could not place flowing lava at %s", flowing);
        }
        try {
            if (ScannerTuning.DEFAULT.lavaTier() != 2) {
                throw failure(
                        helper,
                        "the thermal tier is tier 2, the best a Mole can fit, got %d",
                        ScannerTuning.DEFAULT.lavaTier());
            }
            for (int tier = 1; tier <= ComponentTrack.SCANNER.maxTier(); tier++) {
                Cell expected = tier >= 2 ? Cell.LAVA : Cell.AIR;
                ScanSlice slice = scan(level, origin, tier);
                if (!slice.cell(5, 0).equals(expected) || !slice.cell(6, -3).equals(expected)) {
                    throw failure(
                            helper,
                            "lava at tier %d should read as %s, read %s (source) and %s (flowing)",
                            tier,
                            expected,
                            slice.cell(5, 0),
                            slice.cell(6, -3));
                }
            }
            helper.succeed();
        } finally {
            place(level, source, Blocks.AIR);
            place(level, flowing, Blocks.AIR);
        }
    }

    /**
     * The slice is one block thick, but a bore is two wide, so the thermal tier marks a cell when lava is in the plane (bright) or within
     * {@link ScannerTuning#lavaSpread(Chassis)} blocks to either side of it (near). Tier 1 reads only the plane, and as open space. PR 287 measured
     * that the plane alone shows only 1 in 7 of the lava a pod touches.
     */
    @GameTest
    public void theThermalTierMarksLavaInThePlaneAndNearLavaBesideItAndTierOneDoesNot(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        ServerLevel level = helper.getLevel();
        BlockPos origin = origin(helper);
        int spread = ScannerTuning.DEFAULT.lavaSpread(Chassis.MOLE);
        if (spread != 2 || ScannerTuning.DEFAULT.lavaSpread(Chassis.PROSPECTOR) != 2) {
            throw failure(
                    helper,
                    "the thermal tier should reach 2 blocks either side of the plane for the Mole and the Prospector (a bore of 2 or 3 and a block of margin), got %d",
                    spread);
        }
        // Perpendicular to an east-facing plane is the Z axis. Each column ahead holds lava at one offset from
        // the plane.
        int[] offsets = {0, 1, 2, -1, -2, 3, -3};
        Cell[] expected = {Cell.LAVA, Cell.LAVA_NEAR, Cell.LAVA_NEAR, Cell.LAVA_NEAR, Cell.LAVA_NEAR, Cell.AIR, Cell.AIR
        };
        for (int i = 0; i < offsets.length; i++) {
            place(level, origin.offset(5 + 3 * i, -1, offsets[i]), Blocks.LAVA);
        }
        try {
            for (int tier = 1; tier <= ComponentTrack.SCANNER.maxTier(); tier++) {
                ScanSlice slice = scan(level, origin, tier);
                for (int i = 0; i < offsets.length; i++) {
                    if (!slice.area().contains(5 + 3 * i, -1)) {
                        // Tier 1 is 13 blocks across (#1507): the columns past its edge are not in its slice.
                        continue;
                    }
                    Cell want = tier >= 2 ? expected[i] : Cell.AIR;
                    Cell got = slice.cell(5 + 3 * i, -1);
                    if (!got.equals(want)) {
                        throw failure(
                                helper,
                                "lava %d blocks beside the plane at tier %d should read as %s, read %s",
                                offsets[i],
                                tier,
                                want,
                                got);
                    }
                }
            }
            helper.succeed();
        } finally {
            for (int i = 0; i < offsets.length; i++) {
                place(level, origin.offset(5 + 3 * i, -1, offsets[i]), Blocks.AIR);
            }
        }
    }

    /** One cell holds one reading: ore, or gas, in the plane wins over lava beside it, and lava in the plane over lava beside it. */
    @GameTest
    public void oreAndGasInThePlaneWinOverLavaBesideIt(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        ServerLevel level = helper.getLevel();
        BlockPos origin = origin(helper);
        BlockPos ore = origin.offset(4, -3, 0);
        BlockPos gas = origin.offset(7, -3, 0);
        BlockPos[] lava = {ore.offset(0, 0, 1), gas.offset(0, 0, -1)};
        place(level, ore, Blocks.GOLD_ORE);
        place(level, gas, HazardBlocks.GAS_POCKET);
        place(level, lava[0], Blocks.LAVA);
        place(level, lava[1], Blocks.LAVA);
        try {
            ScanSlice slice = scan(level, origin, 3);
            if (!slice.cell(4, -3).equals(new Cell.Ore(Blocks.GOLD_ORE))
                    || !slice.cell(7, -3).equals(Cell.GAS)) {
                throw failure(
                        helper,
                        "ore and gas with lava beside them should keep their own readings, read %s and %s",
                        slice.cell(4, -3),
                        slice.cell(7, -3));
            }
            helper.succeed();
        } finally {
            place(level, ore, Blocks.AIR);
            place(level, gas, Blocks.AIR);
            place(level, lava[0], Blocks.AIR);
            place(level, lava[1], Blocks.AIR);
        }
    }

    /** Lava beside ore and gas does not hide them. */
    @GameTest
    public void lavaDoesNotHideNeighbouringOreOrGas(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        ServerLevel level = helper.getLevel();
        BlockPos origin = origin(helper);
        place(level, origin.offset(4, -2, 0), Blocks.LAVA);
        place(level, origin.offset(5, -2, 0), Blocks.GOLD_ORE);
        place(level, origin.offset(6, -2, 0), HazardBlocks.GAS_POCKET);
        try {
            ScanSlice slice = scan(level, origin, 3);
            if (!slice.cell(4, -2).equals(Cell.LAVA)
                    || !slice.cell(5, -2).equals(new Cell.Ore(Blocks.GOLD_ORE))
                    || !slice.cell(6, -2).equals(Cell.GAS)) {
                throw failure(
                        helper,
                        "lava, ore and gas side by side should read as lava, gold and gas, read %s, %s, %s",
                        slice.cell(4, -2),
                        slice.cell(5, -2),
                        slice.cell(6, -2));
            }
            helper.succeed();
        } finally {
            for (int ahead = 4; ahead <= 6; ahead++) {
                place(level, origin.offset(ahead, -2, 0), Blocks.AIR);
            }
        }
    }

    @GameTest
    public void aPodScansByItsEffectiveScannerTier(GameTestHelper helper) {
        CharterId charter = charter(helper);
        CharterId other = charter(helper);
        PodEntity none = ownedPod(helper, charter);
        PodEntity one = ownedPod(helper, charter);
        PodEntity capped = ownedPod(helper, charter);
        PodEntity foreign = ownedPod(helper, charter);
        try {
            install(helper, one, 1, charter);
            install(helper, capped, 4, charter);
            install(helper, foreign, 2, other);
            ServerLevel level = helper.getLevel();
            if (ScanSlice.scan(level, none, Set.of(), ScanSlice.FindReach.NONE).isPresent()) {
                throw failure(helper, "a pod with no scanner has no slice");
            }
            if (ScanSlice.scan(level, foreign, Set.of(), ScanSlice.FindReach.NONE)
                    .isPresent()) {
                throw failure(helper, "another charter's scanner is void and gives no slice");
            }
            expectTier(helper, ScanSlice.scan(level, one, Set.of(), ScanSlice.FindReach.NONE), 1);
            // The Mole takes parts to tier 2, so a tier 4 scanner works as tier 2 and shows no gas.
            expectTier(helper, ScanSlice.scan(level, capped, Set.of(), ScanSlice.FindReach.NONE), 2);
            helper.succeed();
        } finally {
            none.discard();
            one.discard();
            capped.discard();
            foreign.discard();
        }
    }

    @GameTest
    public void aPodsSliceFollowsItsFootsAndFacing(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        CharterId charter = charter(helper);
        PodEntity pod = ownedPod(helper, charter);
        ServerLevel level = helper.getLevel();
        Direction facing = pod.getDirection();
        BlockPos at = pod.blockPosition().relative(facing, 4).below(6);
        place(level, at, Blocks.GOLD_ORE);
        try {
            install(helper, pod, 1, charter);
            ScanSlice slice = ScanSlice.scan(level, pod, Set.of(), ScanSlice.FindReach.NONE)
                    .orElseThrow();
            if (!slice.cell(4, -6).equals(new Cell.Ore(Blocks.GOLD_ORE))) {
                throw failure(
                        helper,
                        "ore 4 ahead and 6 below the pod's feet should be at (4, -6), was %s",
                        slice.cell(4, -6));
            }
            helper.succeed();
        } finally {
            place(level, at, Blocks.AIR);
            pod.discard();
        }
    }

    /** {@code hasOre} is the cheap form of "the slice holds an ore": it agrees with {@code scan} for every pod, with ore in and out of reach. */
    @GameTest
    public void hasOreAgreesWithTheScanForAFittedScanner(GameTestHelper helper) {
        CharterId charter = charter(helper);
        CharterId other = charter(helper);
        PodEntity none = ownedPod(helper, charter);
        PodEntity one = ownedPod(helper, charter);
        PodEntity two = ownedPod(helper, charter);
        PodEntity foreign = ownedPod(helper, charter);
        ServerLevel level = helper.getLevel();
        BlockPos feet = one.blockPosition();
        Direction facing = one.getDirection();
        // Past the reach of tier 1 and inside tier 2: above the 8 blocks that tier 1 sees up.
        BlockPos beyondOne =
                feet.relative(facing, 3).above(ScannerTuning.DEFAULT.area(1).up() + 2);
        BlockPos near = feet.relative(facing, 2).above(1);
        try {
            install(helper, one, 1, charter);
            install(helper, two, 2, charter);
            install(helper, foreign, 2, other);
            List<PodEntity> pods = List.of(none, one, two, foreign);
            expectAgreement(helper, level, pods, "no ore around", List.of(false, false, false, false));
            place(level, beyondOne, Blocks.GOLD_ORE);
            expectAgreement(helper, level, pods, "ore past tier 1's reach", List.of(false, false, true, false));
            place(level, near, Blocks.GOLD_ORE);
            expectAgreement(helper, level, pods, "ore in reach", List.of(false, true, true, false));
            level.setBlock(beyondOne, Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(near, Blocks.AIR.defaultBlockState(), 2);
            expectAgreement(helper, level, pods, "the ore removed", List.of(false, false, false, false));
            helper.succeed();
        } finally {
            level.setBlock(beyondOne, Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(near, Blocks.AIR.defaultBlockState(), 2);
            none.discard();
            one.discard();
            two.discard();
            foreign.discard();
        }
    }

    /** Each pod's {@code hasOre} is what {@code expected} says, and is what a walk over its {@code scan} finds. */
    private static void expectAgreement(
            GameTestHelper helper, ServerLevel level, List<PodEntity> pods, String when, List<Boolean> expected) {
        for (int index = 0; index < pods.size(); index++) {
            PodEntity pod = pods.get(index);
            boolean scanned = ScanSlice.scan(level, pod, Set.of(), ScanSlice.FindReach.NONE)
                    .map(ScannerTiersTest::holdsOre)
                    .orElse(false);
            boolean quick = ScanSlice.hasOre(level, pod);
            if (quick != scanned || quick != expected.get(index)) {
                throw failure(
                        helper,
                        "%s: pod %d hasOre was %s, the scan holds ore: %s, expected %s",
                        when,
                        index,
                        quick,
                        scanned,
                        expected.get(index));
            }
        }
    }

    private static boolean holdsOre(ScanSlice slice) {
        ScanArea area = slice.area();
        for (int ahead = -area.halfWidth(); ahead <= area.halfWidth(); ahead++) {
            for (int up = -area.down(); up <= area.up(); up++) {
                if (slice.cell(ahead, up) instanceof Cell.Ore) {
                    return true;
                }
            }
        }
        return false;
    }

    @GameTest
    public void spawnCommandFitsATierOneScannerForAPlayerOnACharter(GameTestHelper helper) {
        MockPlayer member = MockPlayers.join(helper, "scanner-member");
        MockPlayer loner = MockPlayers.join(helper, "scanner-loner");
        List<PodEntity> spawned = new ArrayList<>();
        try {
            MinecraftServer server = helper.getLevel().getServer();
            if (Charters.found(server, member.player().getUUID(), "Spawn scanner " + CHARTERS.incrementAndGet())
                    .isPresent()) {
                throw failure(helper, "could not found a charter");
            }
            CharterId charter = Charters.charterOfOrThrow(
                            server, member.player().getUUID())
                    .orElseThrow()
                    .id();
            PodEntity fitted = spawnBy(helper, member, spawned);
            PodEntity bare = spawnBy(helper, loner, spawned);
            if (!PodComponents.registration(fitted)
                            .map(PodComponents.Registration::owner)
                            .equals(Optional.of(charter))
                    || PodComponents.effectiveTier(fitted, ComponentTrack.SCANNER) != 1) {
                throw failure(
                        helper,
                        "a spawned pod should belong to the member's charter and scan at tier 1, owner %s tier %d",
                        PodComponents.registration(fitted),
                        PodComponents.effectiveTier(fitted, ComponentTrack.SCANNER));
            }
            if (PodComponents.registration(bare).isPresent()
                    || PodComponents.effectiveTier(bare, ComponentTrack.SCANNER) != 0) {
                throw failure(
                        helper,
                        "a pod spawned by a player with no charter stays bare, owner %s",
                        PodComponents.registration(bare));
            }
            helper.succeed();
        } finally {
            spawned.forEach(Entity::discard);
            member.leave();
            loner.leave();
        }
    }

    private static PodEntity spawnBy(GameTestHelper helper, MockPlayer player, List<PodEntity> spawned) {
        Vec3 at = helper.absoluteVec(new Vec3(2, 2, 2));
        player.player().setPos(at);
        try {
            helper.getLevel()
                    .getServer()
                    .getCommands()
                    .getDispatcher()
                    .execute(
                            "deepcharter pod spawn",
                            player.player()
                                    .createCommandSourceStack()
                                    .withPermission(LevelBasedPermissionSet.GAMEMASTER));
        } catch (CommandSyntaxException e) {
            throw failure(helper, "spawn should run for an op: %s", e.getMessage());
        }
        PodEntity pod = helper.getLevel()
                .getEntities(PodRegistry.POD, new AABB(at, at).inflate(1), found -> !spawned.contains(found))
                .getFirst();
        spawned.add(pod);
        return pod;
    }

    private static void expectTier(GameTestHelper helper, Optional<ScanSlice> slice, int tier) {
        if (slice.isEmpty() || slice.get().tier() != tier) {
            throw failure(helper, "expected a tier %d slice, got %s", tier, slice.map(ScanSlice::tier));
        }
    }

    private static CharterId charter(GameTestHelper helper) {
        UUID founder = UUID.randomUUID();
        if (Charters.found(helper.getLevel().getServer(), founder, "Scanner tiers " + CHARTERS.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "could not found a charter");
        }
        return Charters.charterOfOrThrow(helper.getLevel().getServer(), founder)
                .orElseThrow()
                .id();
    }

    private static PodEntity ownedPod(GameTestHelper helper, CharterId owner) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        PodComponents.register(pod, owner);
        return pod;
    }

    private static void install(GameTestHelper helper, PodEntity pod, int tier, CharterId charter) {
        PodComponents.install(
                pod, ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.SCANNER, tier, charter));
    }
}
