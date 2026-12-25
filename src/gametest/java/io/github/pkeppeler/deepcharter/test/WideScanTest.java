package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredMap;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredMaps;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading.Kind;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TopScanner;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Server GameTests for #2291 (ADR 0238): the explored map takes two sheets at right angles from a tier 4 scanner and
 * the whole box round the pod from a tier 5 one, and no scan costs a tick more than its limit. A scan ends with the
 * ride or with its scanner, and the box leaves a Tally's echo out.
 */
public class WideScanTest {
    /**
     * The most that the scans all round every pod may cost the server in one tick, however many there are: the budget
     * of 30, and 4 to finish a cube. A cube costs 1 to read, about 33 us, and 4 more to write. Raise it only with a new
     * measurement.
     */
    private static final int MOST_BOX_COST = 34;

    /** The most cells one pod's sheets may be read for in a tick, about 0.4 ms. */
    private static final int MOST_SHEET_CELLS = 1200;

    private static final int PODS = 5;

    /**
     * The most ticks that a box alone takes: 10 by 10 by 9 cubes, all loaded and all written at a cost of 5, at 30 a
     * tick. Boxes at once take that many times as long.
     */
    private static final int BOX_TICKS = 10 * 10 * 9 * 5 / 30;

    /** The ticks from the start of one box to the next, for a pod that stands still. */
    private static final int RESCAN_TICKS = 100;

    /** The most ticks a box waits for its next cubes, with {@link #MANY_PODS} scanning at once. */
    private static final int LONGEST_WAIT = 10;

    /** More pods than a budget of single cubes shares out evenly. */
    private static final int MANY_PODS = 12;

    /** Where the pod stands in the test's plot, and what lies round it, walled in so that only a scan shows it. */
    private static final BlockPos POD = new BlockPos(4, 1, 4);

    private static final BlockPos AHEAD = new BlockPos(6, 2, 4);
    private static final BlockPos BESIDE = new BlockPos(4, 2, 6);
    private static final BlockPos OTHER_SIDE = new BlockPos(4, 2, 2);
    private static final BlockPos CORNER = new BlockPos(6, 2, 6);

    private static void bury(GameTestHelper helper, BlockPos at, Block block) {
        for (Direction side : Direction.values()) {
            helper.setBlock(at.relative(side), Blocks.STONE);
        }
        helper.setBlock(at, block);
    }

    /** A pod facing east with a scanner of {@code tier}, its pilot aboard. */
    private static ServerPlayer pilot(GameTestHelper helper, String name, BlockPos at, int tier) {
        ServerPlayer player = MockPlayers.join(helper, name).player();
        player.setGameMode(GameType.SURVIVAL);
        PodEntity pod = helper.spawn(PodRegistry.POD, at);
        TopScanner.allow(pod);
        pod.setNoGravity(true);
        pod.setYRot(Direction.EAST.toYRot());
        ScannerPods.fit(helper.getLevel().getServer(), player, pod, tier);
        expect(helper, player.startRiding(pod), "%s should board", name);
        return player;
    }

    private static Optional<Kind> kind(GameTestHelper helper, ServerPlayer player, BlockPos at) {
        ExploredMap map = ExploredMaps.readable(helper.getLevel().getServer(), player.getUUID())
                .orElseThrow(() -> failure(helper, "the player's map is not read yet"));
        return map.at(helper.getLevel().dimension(), helper.absolutePos(at)).map(Reading::kind);
    }

    private static void remembers(GameTestHelper helper, ServerPlayer player, BlockPos at, Kind kind) {
        Optional<Kind> read = kind(helper, player, at);
        expect(helper, read.equals(Optional.of(kind)), "%s should be remembered as %s, it is %s", at, kind, read);
    }

    private static void unknown(GameTestHelper helper, ServerPlayer player, BlockPos at, String why) {
        Optional<Kind> read = kind(helper, player, at);
        expect(helper, read.isEmpty(), "%s should be unknown, %s: it is %s", at, why, read);
    }

    /** Tier 3 reads the sheet the pod faces along and no more; tier 4 the one across it too, and nothing between. */
    @GameTest(maxTicks = 400)
    public void tierFourReadsASecondSheetAcrossTheFirst(GameTestHelper helper) {
        for (BlockPos at : List.of(AHEAD, BESIDE, OTHER_SIDE, CORNER)) {
            bury(helper, at, Blocks.GOLD_ORE);
        }
        ServerPlayer player = pilot(helper, "TwoSheets", POD, 3);
        helper.startSequence()
                .thenWaitUntil(() -> remembers(helper, player, AHEAD, Kind.ORE))
                .thenIdle(40)
                .thenExecute(() -> {
                    unknown(helper, player, BESIDE, "tier 3 reads one sheet");
                    unknown(helper, player, OTHER_SIDE, "tier 3 reads one sheet");
                    if (player.getVehicle() instanceof PodEntity pod) {
                        ScannerPods.fit(helper.getLevel().getServer(), player, pod, 4);
                    }
                })
                .thenWaitUntil(() -> {
                    remembers(helper, player, BESIDE, Kind.ORE);
                    remembers(helper, player, OTHER_SIDE, Kind.ORE);
                })
                .thenIdle(40)
                .thenExecute(() -> unknown(helper, player, CORNER, "it lies in neither sheet"))
                .thenSucceed();
    }

    /** Lava beside one of the two sheets is a warning in it alone: the column they share does not flicker. */
    @GameTest(maxTicks = 400)
    public void theTwoSheetsDoNotWriteOverEachOther(GameTestHelper helper) {
        // Beside the sheet that runs east, and in the one that runs south.
        BlockPos lava = new BlockPos(4, 4, 5);
        bury(helper, lava, Blocks.LAVA);
        BlockPos shared = lava.north();
        ServerPlayer player = pilot(helper, "SharedColumn", POD, 4);
        int[] warned = {0};
        helper.startSequence()
                .thenWaitUntil(() -> {
                    remembers(helper, player, lava, Kind.LAVA);
                    remembers(helper, player, shared, Kind.LAVA_NEAR);
                })
                .thenExecuteFor(60, () -> {
                    remembers(helper, player, shared, Kind.LAVA_NEAR);
                    warned[0]++;
                })
                .thenExecute(() -> expect(helper, warned[0] >= 60, "looked only %d times", warned[0]))
                .thenSucceed();
    }

    /**
     * Tier 5 reads what lies in no sheet, and tells gas, finds and lava apart there. All of it lies in the first cubes
     * of the pilot's first box, so this never waits for a box to end: how long one takes depends on how many share the
     * budget. What a later box shows is held by {@link #aBlockPutBackShowsWithTheNextBox}, on a probe; that a ridden
     * pod does get its next box is held by the tests of many pods.
     */
    @GameTest(maxTicks = 1200)
    public void tierFiveReadsAllRoundThePod(GameTestHelper helper) {
        BlockPos find = new BlockPos(2, 2, 6);
        BlockPos gas = new BlockPos(2, 2, 2);
        BlockPos lava = new BlockPos(6, 2, 2);
        bury(helper, CORNER, Blocks.GOLD_ORE);
        bury(helper, gas, HazardBlocks.GAS_POCKET);
        bury(helper, lava, Blocks.LAVA);
        bury(helper, find, Blocks.STONE);
        helper.setBlock(find, FindBlocks.of(FindKind.COLONY_RELICS).in(LayerBlocks.GREEN_SHALE.defaultBlockState()));
        ServerPlayer player = pilot(helper, "AllRound", POD, 5);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    remembers(helper, player, CORNER, Kind.ORE);
                    remembers(helper, player, find, Kind.FIND);
                    remembers(helper, player, gas, Kind.GAS);
                    remembers(helper, player, lava, Kind.LAVA);
                    remembers(helper, player, lava.north(), Kind.ROCK);
                })
                .thenSucceed();
    }

    /** A cell of the box reads as the same cell of the sheet the cockpit shows, but for the warning beside lava. */
    @GameTest
    public void theBoxReadsAsTheSheetDoes(GameTestHelper helper) {
        bury(helper, AHEAD, Blocks.GOLD_ORE);
        bury(helper, new BlockPos(2, 2, 4), HazardBlocks.GAS_POCKET);
        bury(helper, new BlockPos(5, 4, 4), Blocks.LAVA);
        bury(helper, new BlockPos(4, 6, 4), Blocks.WATER);
        BlockPos origin = helper.absolutePos(POD);
        ExploredProbe sheet = ExploredProbe.empty(helper.getLevel());
        ScanSlice slice = ScanSlice.scan(
                helper.getLevel(), origin, Direction.EAST, 5, Chassis.MOLE, Set.of(), ScanSlice.FindReach.NONE);
        sheet.remember(slice, Set.of(), 0);
        ExploredProbe box = ExploredProbe.empty(helper.getLevel());
        box.scanAllRound(origin, Set.of(), 0);
        ScanArea area = slice.area();
        int solid = 0;
        for (BlockPos pos : BlockPos.betweenClosed(
                origin.offset(-area.halfWidth(), -area.down(), 0), origin.offset(area.halfWidth(), area.up(), 0))) {
            Optional<Reading> shown = sheet.at(pos);
            Optional<Reading> read = box.at(pos);
            if (shown.filter(reading -> reading.kind() == Kind.LAVA_NEAR).isPresent()) {
                continue;
            }
            // The probe's sheet takes the open air over the ground, which the recorder and the box leave out.
            boolean sky = read.isEmpty() && shown.equals(Optional.of(Reading.OPEN));
            expect(helper, sky || read.equals(shown), "%s is %s in the box and %s in the sheet", pos, read, shown);
            solid += read.filter(reading -> !reading.kind().isSpace()).isPresent() ? 1 : 0;
        }
        expect(helper, solid > 10, "only %d solid blocks were compared", solid);
        helper.succeed();
    }

    /** A second look at ground that has not changed writes nothing, sends nothing and keeps the map's size. */
    @GameTest
    public void aBoxThatHasNotChangedIsOnlyRead(GameTestHelper helper) {
        bury(helper, CORNER, Blocks.GOLD_ORE);
        BlockPos origin = helper.absolutePos(POD);
        ExploredProbe map = ExploredProbe.empty(helper.getLevel());
        int first = map.scanAllRound(origin, Set.of(), 0);
        long bytes = map.packedBytes();
        while (map.send(helper.getLevel().dimension(), origin).isPresent()) {
            // The client takes in the whole map.
        }
        int second = map.scanAllRound(origin, Set.of(), 1);
        expect(helper, second < first, "the second look cost %d, the first %d", second, first);
        expect(
                helper,
                map.packedBytes() == bytes
                        && map.send(helper.getLevel().dimension(), origin).isEmpty(),
                "a look at the same ground should change nothing, the map went from %d to %d bytes",
                bytes,
                map.packedBytes());
        helper.setBlock(CORNER, Blocks.AIR);
        int third = map.scanAllRound(origin, Set.of(), 2);
        expect(helper, third == second + 4, "one changed cube should cost 4 more than %d, it cost %d", second, third);
        expect(
                helper,
                map.send(helper.getLevel().dimension(), origin)
                        .filter(sent -> sent.cubes().size() == 1)
                        .isPresent(),
                "the one changed cube should be sent");
        helper.succeed();
    }

    /** What was dug or built since the last look shows with the next, also where the look before it showed the same. */
    @GameTest
    public void aBlockPutBackShowsWithTheNextBox(GameTestHelper helper) {
        bury(helper, CORNER, Blocks.STONE);
        BlockPos origin = helper.absolutePos(POD);
        BlockPos at = helper.absolutePos(CORNER);
        ExploredProbe map = ExploredProbe.empty(helper.getLevel());
        map.scanAllRound(origin, Set.of(), 0);
        map.stoodIn(at, 1);
        map.scanAllRound(origin, Set.of(), 2);
        expectKind(helper, map, at, Kind.ROCK, "stone put back where the player had dug");

        helper.setBlock(CORNER, Blocks.AIR);
        map.scanAllRound(origin, Set.of(), 3);
        map.saw(at, new Reading(Kind.ROCK, Blocks.STONE.defaultBlockState()), 4);
        map.scanAllRound(origin, Set.of(), 5);
        expectKind(helper, map, at, Kind.OPEN, "a block built and blown up again");
        helper.succeed();
    }

    private static void expectKind(GameTestHelper helper, ExploredProbe map, BlockPos at, Kind kind, String what) {
        Optional<Kind> read = map.at(at).map(Reading::kind);
        expect(helper, read.equals(Optional.of(kind)), "%s should be %s, it is %s", what, kind, read);
    }

    /** A scan ends with the ride: what changes round the pod after the pilot has left does not reach their map. */
    @GameTest(maxTicks = 1200)
    public void aScanEndsWhenThePilotLeaves(GameTestHelper helper) {
        ServerPlayer player = pilot(helper, "LeavesEarly", POD, 5);
        helper.startSequence()
                // Seen in the tick after it began, before any of it is read.
                .thenWaitUntil(
                        () -> expect(helper, ExploredProbe.isScanningAllRound(player), "a box should be under way"))
                .thenExecute(player::stopRiding)
                .thenIdle(2)
                .thenExecute(
                        () -> expect(helper, !ExploredProbe.isScanning(player), "the box should end with the ride"))
                .thenSucceed();
    }

    /** A box ends when another scanner is fitted: the lesser one starts its own sheets. */
    @GameTest(maxTicks = 1200)
    public void aBoxEndsWhenTheScannerIsChanged(GameTestHelper helper) {
        ServerPlayer player = pilot(helper, "ChangesScanner", POD, 5);
        helper.startSequence()
                .thenWaitUntil(
                        () -> expect(helper, ExploredProbe.isScanningAllRound(player), "a box should be under way"))
                .thenExecute(() -> {
                    if (player.getVehicle() instanceof PodEntity pod) {
                        ScannerPods.fit(helper.getLevel().getServer(), player, pod, 4);
                    }
                })
                .thenIdle(2)
                .thenExecute(() -> expect(
                        helper, !ExploredProbe.isScanningAllRound(player), "the box should end with its scanner"))
                .thenSucceed();
    }

    /** Sheets end with the ride too. */
    @GameTest(maxTicks = 400)
    public void sheetsEndWhenThePilotLeaves(GameTestHelper helper) {
        ServerPlayer player = pilot(helper, "LeavesASheet", POD, 4);
        helper.startSequence()
                .thenWaitUntil(() -> expect(helper, ExploredProbe.isScanning(player), "a sheet should be under way"))
                .thenExecute(player::stopRiding)
                .thenIdle(2)
                .thenExecute(() -> expect(helper, !ExploredProbe.isScanning(player), "it should end with the ride"))
                .thenSucceed();
    }

    /** A Tally's echo off the cockpit's sheet is left out too, or the map would tell that the ore it shows is false. */
    @GameTest
    public void anEchoIsLeftOutOfTheBox(GameTestHelper helper) {
        bury(helper, CORNER, Blocks.STONE);
        BlockPos echo = helper.absolutePos(CORNER);
        ExploredProbe map = ExploredProbe.empty(helper.getLevel());
        map.scanAllRound(helper.absolutePos(POD), Set.of(echo), 0);
        expect(
                helper,
                map.at(echo).isEmpty() && map.at(echo.below()).isPresent(),
                "the echo should be unknown and the rock under it known, they are %s and %s",
                map.at(echo),
                map.at(echo.below()));
        helper.succeed();
    }

    /**
     * The worst case: five pilots with tier 5 at once. However many scan, no tick costs the server more than the
     * limit, and each pilot still gets box after box. It waits for whole boxes, so it is a batch of its own.
     */
    @GameTest(environment = "deepcharter-test:wide_scan_five_pods", maxTicks = 3 * (PODS * BOX_TICKS + RESCAN_TICKS))
    public void fivePodsWithTheBestScannerKeepToTheLimit(GameTestHelper helper) {
        keepsToTheLimit(helper, PODS);
    }

    /** The limit is the server's: with more pods each waits longer, and none is left out. A batch of its own too. */
    @GameTest(
            environment = "deepcharter-test:wide_scan_many_pods",
            maxTicks = 3 * (MANY_PODS * BOX_TICKS + RESCAN_TICKS))
    public void manyPodsWithTheBestScannerKeepToTheSameLimit(GameTestHelper helper) {
        keepsToTheLimit(helper, MANY_PODS);
    }

    private static void keepsToTheLimit(GameTestHelper helper, int pods) {
        bury(helper, CORNER, Blocks.GOLD_ORE);
        List<ServerPlayer> pilots = new ArrayList<>();
        for (int i = 0; i < pods; i++) {
            pilots.add(pilot(helper, "Box" + pods + "Pilot" + i, POD, 5));
        }
        int[] most = {0};
        long[] turns = new long[pods];
        int[] waited = new int[pods];
        TestTicks.each(helper, () -> {
            most[0] = Math.max(most[0], ExploredProbe.boxCost());
            expect(
                    helper,
                    ExploredProbe.boxCost() <= MOST_BOX_COST,
                    "a tick's scans all round cost %d, at most %d is allowed",
                    ExploredProbe.boxCost(),
                    MOST_BOX_COST);
            for (int i = 0; i < pods; i++) {
                long turn = ExploredProbe.boxTurn(pilots.get(i));
                boolean waits = turn == turns[i] && ExploredProbe.isScanningAllRound(pilots.get(i));
                waited[i] = waits ? waited[i] + 1 : 0;
                turns[i] = turn;
                expect(helper, waited[i] <= LONGEST_WAIT, "a pod's box has waited %d ticks for its turn", waited[i]);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> pilots.forEach(pilot -> remembers(helper, pilot, CORNER, Kind.ORE)))
                // A change shows with a later scan, so each pilot has had a whole box by then.
                .thenExecute(() -> helper.setBlock(CORNER, Blocks.STONE))
                .thenWaitUntil(() -> pilots.forEach(pilot -> remembers(helper, pilot, CORNER, Kind.ROCK)))
                .thenExecute(
                        () -> expect(helper, most[0] > 0, "no pod scanned all round: a tick cost %d at most", most[0]))
                .thenSucceed();
    }

    /** A sheet scan of the widest tier that makes one reads no more in a tick than any narrower tier does. */
    @GameTest(maxTicks = 200)
    public void twoSheetsAreReadAPartATick(GameTestHelper helper) {
        bury(helper, BESIDE, Blocks.GOLD_ORE);
        List<ServerPlayer> pilots = new ArrayList<>();
        for (int i = 0; i < PODS; i++) {
            pilots.add(pilot(helper, "SheetPilot" + i, POD, 4));
        }
        int riders = helper.getLevel().getServer().getPlayerList().getPlayerCount();
        TestTicks.each(helper, () -> {
            int online = Math.max(
                    riders, helper.getLevel().getServer().getPlayerList().getPlayerCount());
            expect(
                    helper,
                    ExploredProbe.sheetCells() <= online * MOST_SHEET_CELLS,
                    "%d players' sheets took %d cells in a tick",
                    online,
                    ExploredProbe.sheetCells());
        });
        helper.startSequence()
                .thenWaitUntil(() -> pilots.forEach(pilot -> remembers(helper, pilot, BESIDE, Kind.ORE)))
                .thenSucceed();
    }
}
