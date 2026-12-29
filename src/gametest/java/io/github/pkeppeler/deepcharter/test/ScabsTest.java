package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.DrifterAlarm;
import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.creature.scab.FreshBores;
import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrustBlock;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.creature.scab.ScabWords;
import io.github.pkeppeler.deepcharter.creature.scab.Scabs;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.ore.SlagBrickBlock;
import io.github.pkeppeler.deepcharter.pod.CrackProbe;
import io.github.pkeppeler.deepcharter.pod.LiningStrainTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for what brings the Scabs (#931) and what they do: a real drill in a hall of layer 6 cut to a plan,
 * with a pool of lava across the floor from the shaft.
 */
public class ScabsTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ScabsTest.class);
    /** The batch of these tests, with {@code spawn_mobs} on in it. */
    private static final String SPAWNS = "deepcharter-test:scabs_spawn";
    /** A second one: a level has room for three pairs, and a fourth test in a batch would wait for one. */
    private static final String WALKS = "deepcharter-test:scabs_walk";

    private static final String CROWD = "deepcharter-test:scabs_crowd";

    private static final String HOME = "deepcharter-test:scabs_home";
    private static final String HOMEWARD = "deepcharter-test:scabs_homeward";

    private static final String MOUTHS = "deepcharter-test:scabs_mouths";

    private static final String ALARM = "deepcharter-test:scabs_alarm";

    private static final String LEAKS = "deepcharter-test:scabs_leak";

    private static final int X = 36194;
    private static final int Z = 36270;
    private static final int STEP = 96;
    /** The hall's floor: a pod stands on it. */
    private static final int FLOOR = CampaignBands.LAYER_6.maxY() - 100;

    private static final int DEEP = 48;
    /** Rows of an old shaft. */
    private static final int OLD = 12;

    /** Where the lava starts, in blocks from the shaft's low corner. */
    private static final int POOL = 18;

    private static final ScabTuning.Draw DRAW = ScabTuning.DEFAULT.draw();
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 3000;

    private interface Watch {
        /** True once the test is done. */
        boolean tick(Stage stage, int ticks);
    }

    private record Stage(ServerLevel level, BlockPos shaft, PodEntity pod, MockPlayer pilot) {
        /** What the draw hangs on, for a failure's message. */
        String state() {
            return "pod %.1f blocks down, drilling %s, %s rows bored, mode %s, spawn_mobs %s, difficulty %s, lava ticks %s"
                    .formatted(
                            shaft.getY() - pod.getY(),
                            pod.drilling(),
                            FreshBores.of(level, pod.getUUID()).size(),
                            pilot.player().gameMode(),
                            level.getGameRules().get(GameRules.SPAWN_MOBS),
                            level.getDifficulty(),
                            level.isPositionEntityTicking(shaft.offset(POOL - 1, 0, 0)));
        }

        List<Scab> scabs() {
            return level.getEntities(
                    Scab.TYPE,
                    AABB.encapsulatingFullBlocks(shaft.offset(-1, -DEEP, -2), shaft.offset(23, 5, 5)),
                    scab -> true);
        }

        int crust() {
            int cells = 0;
            for (BlockPos cell : BlockPos.betweenClosed(shaft.offset(0, -DEEP, 0), shaft.offset(3, 0, 3))) {
                cells += level.getBlockState(cell).is(ScabCrust.BLOCK) ? 1 : 0;
            }
            return cells;
        }
    }

    /** Runs {@code watch} each tick on a Hauler with the best drill at the lip of what it will bore. */
    private static void drill(GameTestHelper helper, int column, boolean lava, Watch watch) {
        drill(helper, column, FLOOR, lava, watch);
    }

    private static void drill(GameTestHelper helper, int column, int floor, boolean lava, Watch watch) {
        ServerLevel level = TestLayers.level(helper, 6);
        MinecraftServer server = level.getServer();
        BlockPos shaft = new BlockPos(X + STEP * column, floor, Z);
        MockPlayer pilot = MockPlayers.join(helper, "scab-pilot-" + column);
        Stage[] stage = {null};
        int[] ticks = {0};
        // The hall lies across four chunks, and a pair comes only out of one that ticks.
        List<BlockPos> corners = List.of(
                shaft.offset(-2, 0, -3), shaft.offset(-2, 0, 6), shaft.offset(24, 0, -3), shaft.offset(24, 0, 6));
        FarChunks.awaitAllEntityTicking(helper, level, corners, () -> {
            RoomCarver.carve(
                    level, shaft.offset(-2, -DEEP, -3), shaft.offset(24, 7, 6), LayerBlocks.SCORIA.defaultBlockState());
            RoomCarver.carve(level, shaft.offset(-1, 0, -2), shaft.offset(23, 5, 5), Blocks.AIR.defaultBlockState());
            if (lava) {
                RoomCarver.carve(
                        level,
                        shaft.offset(POOL, -1, 0),
                        shaft.offset(POOL + 3, -1, 3),
                        Blocks.LAVA.defaultBlockState());
            }
            PodEntity pod = TestEntities.create(PodRegistry.HAULER, level);
            pod.setPos(shaft.getX() + 2, shaft.getY(), shaft.getZ() + 2);
            level.addFreshEntity(pod);
            ScannerPods.fit(server, pilot.player(), pod, ComponentTrack.DRILL, 5);
            pod.setFuel(100f);
            pilot.teleportTo(level, pod.position(), 0f, 0f);
            expect(helper, pilot.player().startRiding(pod), "the pilot could not board");
            // A creative pilot draws nothing.
            pilot.player().setGameMode(GameType.SURVIVAL);
            pilot.setInput(Inputs.SPRINT);
            stage[0] = new Stage(level, shaft, pod, pilot);
        });
        TestTicks.each(helper, () -> {
            if (stage[0] == null) {
                return;
            }
            // What the hot rock takes off a hull is another test's.
            stage[0].pod().setHull(stage[0].pod().maxHull());
            if (watch.tick(stage[0], ticks[0]++)) {
                stage[0].scabs().forEach(Scab::discard);
                pilot.leave();
                stage[0].pod().discard();
                helper.succeed();
            }
        });
    }

    /**
     * Drilling flat out brings a pair, which closes the shaft over the pod. Its crew, that of a second pod in the shaft
     * and somebody on foot at the mouth are told what that is, and somebody else in the hall is not.
     */
    @GameTest(environment = SPAWNS, maxTicks = MAX_TICKS)
    public void aHotDrillBringsAPairThatClosesTheShaft(GameTestHelper helper) {
        int[] at = {0, 0, 0};
        MockPlayer second = MockPlayers.join(helper, "scab-second");
        MockPlayer onFoot = MockPlayers.join(helper, "scab-on-foot");
        MockPlayer aside = MockPlayers.join(helper, "scab-aside");
        PodEntity mole = TestEntities.create(PodRegistry.POD, TestLayers.level(helper, 6));
        drill(helper, 0, true, (stage, ticks) -> {
            if (at[0] == 0 && !stage.scabs().isEmpty()) {
                at[0] = ticks;
                expect(
                        helper,
                        stage.scabs().size() == DRAW.pair(),
                        "%s came",
                        stage.scabs().size());
                expectTold(helper, stage, "creature.deepcharter.scabs_come");
                expect(
                        helper,
                        stage.pilot()
                                .soundsHeard()
                                .contains(DeepSound.CREATURE_SCAB_STIR.event().location()),
                        "the crew did not hear them come");
                // A drill stops for a moment between two rows, so the heat takes a little longer than its ticks, and
                // they look again every so often until the pod is far enough under the mouth.
                expect(
                        helper,
                        ticks >= DRAW.warmTicks() && ticks < 2 * (DRAW.warmTicks() + DRAW.checkTicks()),
                        "they came after %s ticks",
                        ticks);
            }
            int crust = stage.crust();
            if (at[1] == 0 && crust > 0) {
                at[1] = ticks;
                onFoot.teleportTo(
                        stage.level(), Vec3.atBottomCenterOf(stage.shaft().offset(1, 3, 1)), 0f, 0f);
                aside.teleportTo(
                        stage.level(), Vec3.atBottomCenterOf(stage.shaft().offset(9, 3, 1)), 0f, 0f);
                // The first pod goes farther down, to make room for the second between it and the crust.
                Vec3 lower = stage.pod().position().subtract(0, OLD, 0);
                BlockPos foot = stage.shaft().atY((int) Math.floor(lower.y));
                RoomCarver.carve(stage.level(), foot, foot.offset(3, OLD, 3), Blocks.AIR.defaultBlockState());
                stage.pod().setPos(lower);
                mole.setNoGravity(true);
                mole.setFuel(100f);
                mole.setPos(stage.pod().position().add(0, 5, 0));
                expect(helper, mole.getY() < FLOOR - DRAW.rows() - 8, "no room for a second pod: %s", stage.state());
                stage.level().addFreshEntity(mole);
                second.teleportTo(stage.level(), mole.position(), 0f, 0f);
                expect(helper, second.player().startRiding(mole), "the second pilot could not board");
            }
            at[2] = at[2] == 0 && crust >= 16 ? ticks : at[2];
            if (crust < 16 * DRAW.rows()) {
                expect(
                        helper,
                        ticks < 2400,
                        "%s cells of crust, %s Scabs",
                        crust,
                        stage.scabs().size());
                return false;
            }
            LOGGER.info(
                    "[scabs] out after {} ticks, first crust {}, first row {}, {} rows {}, the pod {} blocks down",
                    at[0],
                    at[1],
                    at[2],
                    DRAW.rows(),
                    ticks,
                    FLOOR - stage.pod().getY());
            expect(
                    helper,
                    at[1] - at[0] >= ScabTuning.NOTICE_TICKS + DRAW.quietTicks(),
                    "the first crust lay %s ticks after they showed",
                    at[1] - at[0]);
            theLidIsTaught(helper, stage);
            long lines = said(stage.pilot().actionBarMessages(), "creature.deepcharter.scabs_come");
            expect(helper, lines == 2, "a crew that drills on was told %s times to stop", lines);
            onFoot.readSent();
            expect(
                    helper,
                    onFoot.soundsInTheWorld()
                            .contains(DeepSound.CREATURE_SCAB_LAY.event().location()),
                    "who stands at the mouth did not hear a row shut");
            for (MockPlayer other : List.of(second, onFoot, aside)) {
                other.readSent();
                long told = said(other.chatMessages(), "creature.deepcharter.scabs_first");
                expect(
                        helper,
                        told == (other == aside ? 0 : 1),
                        "%s was told %s times",
                        other.player().getPlainTextName(),
                        told);
                long shut = said(other.actionBarMessages(), "creature.deepcharter.scabs_shut");
                expect(helper, shut == (other == onFoot ? 1 : 0), "told %s times that the bore is shut", shut);
                other.leave();
            }
            mole.discard();
            return true;
        });
    }

    /**
     * A pilot who keeps the drill on for 4 more seconds at the sight of them and then lets go gets no crust at all: the
     * 5 seconds of quiet send them home first.
     */
    @GameTest(environment = SPAWNS, maxTicks = MAX_TICKS)
    public void quietSendsThemHome(GameTestHelper helper) {
        int[] came = {0};
        drill(helper, 1, true, (stage, ticks) -> {
            if (came[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                came[0] = stage.scabs().isEmpty() ? 0 : ticks;
                return false;
            }
            int since = ticks - came[0];
            if (since == ScabTuning.NOTICE_TICKS) {
                stage.pilot().setInput(Input.EMPTY);
            }
            expect(helper, stage.crust() == 0, "%s cells were laid after %s ticks", stage.crust(), since);
            expect(helper, since < 900, "%s are still about", stage.scabs().size());
            if (since > ScabTuning.NOTICE_TICKS + DRAW.quietTicks() + 5) {
                expect(helper, !Scabs.outFor(stage.pod()), "the pair is still out for a quiet pod");
            }
            if (stage.scabs().isEmpty()) {
                expectTold(helper, stage, "creature.deepcharter.scabs_go");
                long lines = said(stage.pilot().actionBarMessages(), "creature.deepcharter.scabs_come");
                expect(helper, lines == 1, "a crew that let go was told %s times to stop", lines);
                return true;
            }
            return false;
        });
    }

    private static void expectTold(GameTestHelper helper, Stage stage, String key) {
        stage.pilot().readSent();
        expect(helper, said(stage.pilot().actionBarMessages(), key) > 0, "the crew was not told %s", key);
    }

    private static long said(List<Component> messages, String key) {
        return messages.stream()
                .filter(message -> message.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals(key))
                .count();
    }

    /** Five rows are one lid, told once in chat; what to press under one is told for the first three. */
    private static void theLidIsTaught(GameTestHelper helper, Stage stage) {
        ServerPlayer player = stage.pilot().player();
        stage.pilot().readSent();
        long lessons = said(stage.pilot().chatMessages(), "creature.deepcharter.scabs_first");
        expect(helper, lessons == 1, "the first lid was explained %s times", lessons);
        expect(helper, ReadMarks.isRead(player, ScabWords.FIRST_MARK), "the handbook's page is not open");
        for (int lid = 1; lid <= 4; lid++) {
            Identifier mark = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/scab_lid_" + lid);
            expect(helper, ReadMarks.isRead(player, mark) == (lid == 1), "lid %s is counted wrong", lid);
            if (lid > 1) {
                expect(helper, ScabWords.isLearning(player), "lid %s is told without what to press", lid - 1);
                ReadMarks.mark(player, mark);
            }
        }
        expect(helper, !ScabWords.isLearning(player), "a fourth lid still says what to press");
    }

    /** A crew that drills for a while, and does something else for as long, draws none. */
    @GameTest(environment = SPAWNS, maxTicks = MAX_TICKS)
    public void drillingInTurnsDrawsNone(GameTestHelper helper) {
        int turn = 100;
        drill(helper, 2, true, (stage, ticks) -> {
            stage.pilot().setInput(ticks / turn % 3 == 0 ? Inputs.SPRINT : Input.EMPTY);
            expect(helper, stage.scabs().isEmpty(), "a pair came after %s ticks", ticks);
            return ticks > 2400;
        });
    }

    /** Slag brick at the mouth keeps them off, */
    @GameTest(environment = SPAWNS, maxTicks = MAX_TICKS)
    public void brickAtTheMouthKeepsThemOff(GameTestHelper helper) {
        drill(helper, 3, true, (stage, ticks) -> {
            if (ticks == 0) {
                stage.level().setBlockAndUpdate(stage.shaft().west(), SlagBrick.BLOCK.defaultBlockState());
            }
            expect(helper, stage.scabs().isEmpty(), "a pair came to a lined mouth after %s ticks", ticks);
            return ticks > 1000;
        });
    }

    /** and with no open lava to come out of there are none. */
    @GameTest(environment = SPAWNS, maxTicks = MAX_TICKS)
    public void noOpenLavaNoScabs(GameTestHelper helper) {
        drill(helper, 4, false, (stage, ticks) -> {
            expect(helper, stage.scabs().isEmpty(), "a pair came with no lava after %s ticks", ticks);
            return ticks > 1000;
        });
    }

    /** They climb: down an old shaft to where a pod bores on from its foot. */
    @GameTest(environment = WALKS, maxTicks = MAX_TICKS)
    public void theyClimbDownAnOldShaft(GameTestHelper helper) {
        drill(helper, 5, true, (stage, ticks) -> {
            if (ticks == 0) {
                oldShaft(stage);
            }
            expect(helper, ticks < 2000, "no crust under an old shaft: %s", stage.state());
            return stage.crust() >= 16;
        });
    }

    /** A ring of slag brick round that shaft stops them. */
    @GameTest(environment = WALKS, maxTicks = MAX_TICKS)
    public void aRingOfBrickStopsThem(GameTestHelper helper) {
        drill(helper, 6, true, (stage, ticks) -> {
            if (ticks == 0) {
                oldShaft(stage);
                BlockPos low = stage.shaft().offset(-1, -OLD / 2, -1);
                for (BlockPos cell : BlockPos.betweenClosed(low, low.offset(5, 0, 5))) {
                    if (!stage.level().getBlockState(cell).isAir()) {
                        stage.level().setBlockAndUpdate(cell, SlagBrick.BLOCK.defaultBlockState());
                    }
                }
            }
            expect(helper, stage.scabs().isEmpty(), "a pair passed a ring of brick after %s ticks", ticks);
            return ticks > 1000;
        });
    }

    /** The wall of an artery lets them out as open lava does. */
    @GameTest(environment = WALKS, maxTicks = MAX_TICKS)
    public void theyComeOutOfAnArtery(GameTestHelper helper) {
        drill(helper, 7, false, (stage, ticks) -> {
            if (ticks == 0) {
                stage.level()
                        .setBlockAndUpdate(stage.shaft().offset(POOL, -1, 0), LayerBlocks.ARTERY.defaultBlockState());
            }
            expect(helper, ticks < 1000, "none came: %s", stage.state());
            return !stage.scabs().isEmpty();
        });
    }

    /** With their pod gone, they go home. */
    @GameTest(environment = WALKS, maxTicks = MAX_TICKS)
    public void withoutThePodTheyGoHome(GameTestHelper helper) {
        int[] came = {0};
        drill(helper, 8, true, (stage, ticks) -> {
            if (came[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                if (!stage.scabs().isEmpty()) {
                    came[0] = ticks;
                    stage.pod().discard();
                }
                return false;
            }
            expect(helper, ticks - came[0] < 400, "%s stayed", stage.scabs().size());
            return stage.scabs().isEmpty();
        });
    }

    /** Lava that runs into the shaft they stop first, in the wall beside it, and then they close the shaft. */
    @GameTest(environment = LEAKS, maxTicks = MAX_TICKS)
    public void runningLavaIsStoppedFirst(GameTestHelper helper) {
        boolean[] seen = {false, false};
        drill(helper, 9, true, (stage, ticks) -> {
            BlockPos source = stage.shaft().offset(-1, -2, 1);
            if (ticks == 200) {
                // By now the pod has bored past it.
                stage.level().setBlockAndUpdate(source, Blocks.LAVA.defaultBlockState());
            }
            if (ticks <= 200) {
                return false;
            }
            stage.pilot().player().clearFire();
            stage.pod().setHull(stage.pod().maxHull());
            BlockPos inside = source.east();
            boolean runs = stage.level().getFluidState(inside).is(FluidTags.LAVA);
            seen[0] |= runs;
            if (!seen[1] && stage.level().getBlockState(source).is(ScabCrust.BLOCK)) {
                seen[1] = true;
                expect(helper, stage.crust() == 0, "%s cells were laid before the leak was stopped", stage.crust());
            }
            expect(helper, ticks < 2400, "leak stopped %s, lava runs %s: %s", seen[1], runs, stage.state());
            if (stage.crust() < 16) {
                return false;
            }
            expect(helper, seen[0] && seen[1] && !runs, "ran %s, stopped %s, runs still %s", seen[0], seen[1], runs);
            return true;
        });
    }

    /** None comes out of a wall beside a person on foot. */
    @GameTest(environment = LEAKS, maxTicks = MAX_TICKS)
    public void noneComesOutBesideAPerson(GameTestHelper helper) {
        MockPlayer person = MockPlayers.join(helper, "scab-bystander");
        drill(helper, 10, false, (stage, ticks) -> {
            if (ticks == 0) {
                BlockPos artery = stage.shaft().offset(POOL, -1, 0);
                stage.level().setBlockAndUpdate(artery, LayerBlocks.ARTERY.defaultBlockState());
                person.teleportTo(stage.level(), Vec3.atBottomCenterOf(artery.offset(2, 1, 0)), 0f, 0f);
            }
            expect(helper, stage.scabs().isEmpty(), "a pair came out beside a person after %s ticks", ticks);
            if (ticks > 1000) {
                person.leave();
                return true;
            }
            return false;
        });
    }

    /** A pod that is off in a tunnel with next to nothing in its tank keeps its shaft open. */
    @GameTest(environment = LEAKS, maxTicks = MAX_TICKS)
    public void aTunnelDoesNotHideAnEmptyTank(GameTestHelper helper) {
        int[] came = {0};
        drill(helper, 11, true, (stage, ticks) -> {
            if (came[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                if (!stage.scabs().isEmpty()) {
                    came[0] = ticks;
                    stage.pilot().setInput(Inputs.FORWARD);
                }
                return false;
            }
            stage.pod().setFuel(1f);
            expect(helper, stage.crust() == 0, "%s cells were laid over 1%% of a tank", stage.crust());
            return ticks - came[0] > 600;
        });
    }

    /** With {@code spawn_mobs} off, as it is for a test with no environment, there are none. */
    @GameTest(maxTicks = MAX_TICKS)
    public void noneWithSpawningOff(GameTestHelper helper) {
        drill(helper, 12, true, (stage, ticks) -> {
            expect(helper, !stage.level().getGameRules().get(GameRules.SPAWN_MOBS), "mobs spawn here");
            expect(helper, stage.scabs().isEmpty(), "a pair came after %s ticks", ticks);
            return ticks > 600;
        });
    }

    /** Behind a radiator of tier 5 the rock takes more than twice as long to heat. */
    @GameTest(environment = WALKS, maxTicks = MAX_TICKS)
    public void aRadiatorKeepsThemOffForLonger(GameTestHelper helper) {
        drill(helper, 13, true, (stage, ticks) -> {
            if (ticks == 0) {
                ScannerPods.fit(
                        stage.level().getServer(), stage.pilot().player(), stage.pod(), ComponentTrack.RADIATOR, 5);
            }
            expect(helper, stage.scabs().isEmpty(), "a pair came after %s ticks", ticks);
            return ticks > 2 * DRAW.warmTicks() + 60;
        });
    }

    /** One that is touched burns. */
    @GameTest(environment = SPAWNS, maxTicks = MAX_TICKS)
    public void aTouchBurns(GameTestHelper helper) {
        MockPlayer person = MockPlayers.join(helper, "scab-toucher");
        drill(helper, 14, true, (stage, ticks) -> {
            expect(helper, ticks < 1000, "none came: %s", stage.state());
            if (stage.scabs().isEmpty()) {
                return false;
            }
            ServerPlayer player = person.player();
            player.setGameMode(GameType.SURVIVAL);
            float before = player.getHealth();
            stage.scabs().getFirst().playerTouch(player);
            expect(helper, player.getHealth() < before, "a touch took nothing of %s", before);
            person.leave();
            return true;
        });
    }

    /**
     * A level has room for three pairs: a fourth pod gets none. Once the three pods and their pairs are gone at one
     * stroke, as with a logout, it does.
     */
    @GameTest(environment = CROWD, maxTicks = MAX_TICKS)
    public void aFourthPodWaitsForRoom(GameTestHelper helper) {
        List<Stage> stages = new ArrayList<>();
        boolean[] left = {false};
        for (int n = 0; n < 4; n++) {
            int number = n;
            drill(helper, 15 + n, true, (stage, ticks) -> {
                if (ticks == 0) {
                    stages.add(stage);
                }
                if (number < 3 || (!left[0] && stages.size() < 4)) {
                    return false;
                }
                expect(helper, ticks < 900, "the fourth pod drew none");
                if (left[0]) {
                    boolean came = !stages.getFirst().scabs().isEmpty();
                    if (came) {
                        gone(stages.getFirst());
                    }
                    return came;
                }
                List<Stage> drawn =
                        stages.stream().filter(one -> !one.scabs().isEmpty()).toList();
                expect(helper, drawn.size() <= 3, "%s pods drew a pair", drawn.size());
                if (ticks > 420) {
                    expect(helper, drawn.size() == 3, "only %s pods drew a pair", drawn.size());
                    drawn.forEach(ScabsTest::gone);
                    stages.removeAll(drawn);
                    left[0] = true;
                }
                return false;
            });
        }
    }

    /** A pair that can lay nothing for 45 s goes home, however long the drill works. */
    @GameTest(environment = WALKS, maxTicks = MAX_TICKS)
    public void aPairDoesNotWaitForEver(GameTestHelper helper) {
        int[] came = {0};
        drill(helper, 19, true, (stage, ticks) -> {
            if (came[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                if (!stage.scabs().isEmpty()) {
                    came[0] = ticks;
                    // Something lies in each of the rows by the mouth.
                    for (int down = 1; down <= DRAW.rows(); down++) {
                        Vec3 in = Vec3.atCenterOf(stage.shaft().offset(1, -down, 1));
                        ItemEntity item = new ItemEntity(
                                stage.level(), in.x, in.y, in.z, new ItemStack(Items.NETHERITE_INGOT), 0, 0, 0);
                        item.setNoGravity(true);
                        stage.level().addFreshEntity(item);
                    }
                }
                return false;
            }
            int since = ticks - came[0];
            int most = (int) (DRAW.minSteps() / DRAW.speed()) + DRAW.stayTicks();
            expect(helper, stage.crust() == 0, "%s cells were laid on an item", stage.crust());
            if (since < DRAW.stayTicks()) {
                expect(helper, Scabs.outFor(stage.pod()), "it left after %s ticks", since);
            }
            expect(helper, since < most + 60, "it is still there: %s", stage.state());
            return since >= DRAW.stayTicks() && !Scabs.outFor(stage.pod());
        });
    }

    /** What a pair tends does not cool, however long it stands there, and does once it is gone. */
    @GameTest(environment = HOME, maxTicks = MAX_TICKS)
    public void crustStaysHotWhileTheyTendIt(GameTestHelper helper) {
        int cool = ScabTuning.DEFAULT.crust().coolTicks();
        int[] at = {0, 0};
        drill(helper, 20, true, (stage, ticks) -> {
            BlockPos first = stage.shaft().below(DRAW.rows());
            if (at[0] == 0) {
                expect(helper, ticks < 1500, "no crust: %s", stage.state());
                if (stage.level().getBlockState(first).is(ScabCrust.BLOCK)) {
                    at[0] = ticks;
                    // The row at the mouth has to wait, and the pair with it.
                    Vec3 in = Vec3.atCenterOf(stage.shaft().offset(1, -1, 1));
                    ItemEntity item = new ItemEntity(
                            stage.level(), in.x, in.y, in.z, new ItemStack(Items.NETHERITE_INGOT), 0, 0, 0);
                    item.setNoGravity(true);
                    stage.level().addFreshEntity(item);
                }
                return false;
            }
            BlockState crust = stage.level().getBlockState(first);
            expect(helper, crust.is(ScabCrust.BLOCK), "the crust is gone");
            if (Scabs.outFor(stage.pod())) {
                expect(helper, crust.getValue(ScabCrustBlock.FRESH), "it is cold after %s ticks", ticks - at[0]);
                at[1] = ticks;
                return false;
            }
            expect(helper, at[1] - at[0] > cool + 100, "they left after %s ticks", at[1] - at[0]);
            expect(helper, ticks - at[1] <= cool + 5, "it is still hot %s ticks after they left", ticks - at[1]);
            return !crust.getValue(ScabCrustBlock.FRESH);
        });
    }

    /** Those on their way home hold their place in the level until they are gone. */
    @GameTest(environment = HOMEWARD, maxTicks = MAX_TICKS)
    public void thoseGoingHomeStillCount(GameTestHelper helper) {
        List<Stage> stages = new ArrayList<>();
        boolean[] sent = {false};
        for (int n = 0; n < 4; n++) {
            int number = n;
            drill(helper, 21 + n, true, (stage, ticks) -> {
                if (ticks == 0) {
                    stages.add(stage);
                }
                if (number < 3 || stages.size() < 4) {
                    return false;
                }
                long about = stages.stream()
                        .distinct()
                        .mapToLong(one -> one.scabs().size())
                        .sum();
                expect(helper, about <= DRAW.most(), "%s Scabs are about", about);
                List<Stage> waiting =
                        stages.stream().filter(one -> !Scabs.outFor(one.pod())).toList();
                if (!sent[0] && ticks > 420) {
                    expect(helper, waiting.size() == 1, "%s pods wait", waiting.size());
                    stages.stream()
                            .filter(one -> !waiting.contains(one))
                            .forEach(one -> one.pilot().setInput(Input.EMPTY));
                    stages.addFirst(waiting.getFirst());
                    sent[0] = true;
                    return false;
                }
                expect(helper, ticks < 1500, "the fourth pod drew none");
                if (sent[0] && Scabs.outFor(stages.getFirst().pod())) {
                    stages.stream().distinct().filter(one -> one != stage).forEach(ScabsTest::gone);
                    return true;
                }
                return false;
            });
        }
    }

    /** One press of the lining key where a bore is to go lays four bricks, one a side, and nobody comes to it. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void theLiningKeyLinesTheMouth(GameTestHelper helper) {
        int[] began = {0};
        drill(helper, 25, true, (stage, ticks) -> {
            PodEntity pod = stage.pod();
            if (began[0] == 0) {
                stage.pilot().setInput(Input.EMPTY);
                if (ticks == 0) {
                    PodLining.modify(pod, state -> LiningStocks.state(0, 10, 0, false, false));
                }
                if (ticks == 20) {
                    expect(helper, PodLining.mouth(pod).cells().size() == 4, "%s are due", PodLining.mouth(pod));
                    PodLining.toggle(stage.pilot().player());
                    expect(helper, PodLining.working(pod), "the press started nothing");
                }
                if (ticks > 20 && !PodLining.working(pod)) {
                    expectMouthLined(helper, stage, 6);
                    expectTold(helper, stage, "deepcharter.pod.lining.mouth");
                    stage.pilot().setInput(Inputs.SPRINT);
                    began[0] = ticks;
                }
                expect(helper, ticks < 200, "the lining did not end");
                return false;
            }
            expect(helper, stage.scabs().isEmpty(), "a pair came to a lined mouth");
            return ticks - began[0] > 900;
        });
    }

    /** One trouble at a time (#2732): while a brick beside the pod cracks none sets out, but not for good. */
    @GameTest(environment = ALARM, maxTicks = MAX_TICKS)
    public void aCrackHoldsThemOffForAWhile(GameTestHelper helper) {
        BlockPos[] brick = {null};
        int alone = 2 * DRAW.warmTicks() + DRAW.checkTicks();
        drill(helper, 33, true, (stage, ticks) -> {
            // The crack keeps up with the pod, which would leave a real one behind.
            ServerLevel level = stage.level();
            if (brick[0] != null) {
                level.setBlock(brick[0], LayerBlocks.SCORIA.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(brick[0].west(), LayerBlocks.SCORIA.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            brick[0] = BlockPos.containing(
                    stage.shaft().getX() - 1,
                    stage.pod().getY() + 1,
                    stage.shaft().getZ() + 1);
            BlockState cracked =
                    SlagBrick.BLOCK.defaultBlockState().setValue(SlagBrickBlock.CRACK, SlagBrickBlock.HAIRLINE);
            level.setBlock(brick[0], cracked, Block.UPDATE_CLIENTS);
            level.setBlock(brick[0].west(), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
            boolean old = ticks > alone;
            CrackProbe.crack(stage.pod(), brick[0], old ? LiningStrainTuning.DEFAULT.aloneTicks() : 0);
            if (!old) {
                expect(helper, stage.scabs().isEmpty(), "a pair came to a crew with a crack after %s ticks", ticks);
            }
            expect(helper, ticks < alone + 3 * DRAW.checkTicks(), "an old crack holds them off: %s", stage.state());
            return old && Scabs.outFor(stage.pod());
        });
    }

    /**
     * The key leaves off the brick that would lie over a crew below, and says so: the other three are laid, a second
     * press lays no more, and the crew flies out.
     */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aMouthLeavesACrewItsWayOut(GameTestHelper helper) {
        MockPlayer below = MockPlayers.join(helper, "scab-below");
        PodEntity deep = TestEntities.create(PodRegistry.HAULER, TestLayers.level(helper, 6));
        drill(helper, 32, false, (stage, ticks) -> {
            BlockPos shaft = stage.shaft().offset(4, 0, 0);
            if (ticks == 0) {
                stage.pilot().setInput(Input.EMPTY);
                PodLining.modify(stage.pod(), state -> LiningStocks.state(0, 10, 0, false, false));
                RoomCarver.carve(
                        stage.level(),
                        shaft.offset(0, -OLD, 0),
                        shaft.offset(3, -1, 3),
                        Blocks.AIR.defaultBlockState());
                deep.setPos(shaft.getX() + 2, shaft.getY() - OLD, shaft.getZ() + 2);
                deep.setFuel(100f);
                stage.level().addFreshEntity(deep);
                below.teleportTo(stage.level(), deep.position(), 0f, 0f);
                expect(helper, below.player().startRiding(deep), "the crew below could not board");
            }
            if (ticks == 20 || ticks == 80) {
                PodLining.toggle(stage.pilot().player());
            }
            if (ticks == 100) {
                int bricks = 0;
                for (BlockPos cell : BlockPos.betweenClosed(
                        stage.shaft().offset(-1, 0, -1), stage.shaft().offset(8, 3, 4))) {
                    boolean brick = stage.level().getBlockState(cell).is(SlagBrick.BLOCK);
                    bricks += brick ? 1 : 0;
                    expect(helper, !brick || cell.getX() < shaft.getX(), "a brick lies over the crew at %s", cell);
                }
                expect(helper, bricks == 3, "%s bricks were laid", bricks);
                stage.pilot().readSent();
                long told = said(stage.pilot().actionBarMessages(), "deepcharter.pod.lining.mouth_left");
                expect(helper, told == 2, "the pilot was told %s times for two presses", told);
                below.setInput(Inputs.JUMP);
            }
            expect(helper, ticks < 400, "the crew below is still at %s", deep.position());
            if (deep.getY() < stage.shaft().getY() + 1) {
                return false;
            }
            below.leave();
            deep.discard();
            return true;
        });
    }

    /** With every side over a crew nothing is laid, and the key says why. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void noBrickOverCrewsAllRound(GameTestHelper helper) {
        List<MockPlayer> crew = List.of(
                MockPlayers.join(helper, "scab-below-east"),
                MockPlayers.join(helper, "scab-below-west"),
                MockPlayers.join(helper, "scab-below-south"),
                MockPlayers.join(helper, "scab-below-north"));
        List<BlockPos> asides =
                List.of(new BlockPos(4, 0, 0), new BlockPos(-4, 0, 0), new BlockPos(0, 0, 4), new BlockPos(0, 0, -4));
        List<PodEntity> pods = new ArrayList<>();
        drill(helper, 34, false, (stage, ticks) -> {
            if (ticks == 0) {
                stage.pilot().setInput(Input.EMPTY);
                PodLining.modify(stage.pod(), state -> LiningStocks.state(0, 10, 0, false, false));
                for (int n = 0; n < crew.size(); n++) {
                    BlockPos low = stage.shaft().offset(asides.get(n)).below(OLD);
                    PodEntity pod = TestEntities.create(PodRegistry.HAULER, stage.level());
                    pod.setNoGravity(true);
                    pod.noPhysics = true;
                    pod.setPos(low.getX() + 2, low.getY(), low.getZ() + 2);
                    stage.level().addFreshEntity(pod);
                    crew.get(n).teleportTo(stage.level(), pod.position(), 0f, 0f);
                    expect(helper, crew.get(n).player().startRiding(pod), "a crew could not board");
                    pods.add(pod);
                }
            }
            if (ticks == 20) {
                PodLining.toggle(stage.pilot().player());
            }
            expect(helper, !PodLining.working(stage.pod()), "a brick is on its way over a crew");
            if (ticks < 40) {
                return false;
            }
            expect(helper, PodLining.of(stage.pod()).bricks() == 10, "a brick was laid over a crew");
            expectTold(helper, stage, "deepcharter.pod.lining.mouth_left");
            crew.forEach(MockPlayer::leave);
            pods.forEach(PodEntity::discard);
            return true;
        });
    }

    /** A liner lays no mouth: a brick never crumbles, and would shut the shaft of a pod that dives beside this one. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aLinerLeavesTheNextShaftOpen(GameTestHelper helper) {
        drill(helper, 26, false, (stage, ticks) -> {
            if (ticks == 0) {
                fitLiner(stage);
                RoomCarver.carve(
                        stage.level(),
                        stage.shaft().offset(4, -DEEP + 8, 0),
                        stage.shaft().offset(7, -1, 3),
                        Blocks.AIR.defaultBlockState());
            }
            for (BlockPos cell : BlockPos.betweenClosed(
                    stage.shaft().offset(4, -DEEP + 8, 0), stage.shaft().offset(7, 0, 3))) {
                expect(
                        helper,
                        stage.level().getBlockState(cell).isAir(),
                        "%s lies in the next shaft at %s",
                        stage.level().getBlockState(cell),
                        cell);
            }
            return stage.shaft().getY() - stage.pod().getY() > 12;
        });
    }

    /** A pod with a liner that drills down in a tunnel of its own height, and comes up again, drives on along it. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aLinerLeavesTheTunnelOpen(GameTestHelper helper) {
        boolean[] back = {false};
        drill(helper, 30, false, (stage, ticks) -> {
            PodEntity pod = stage.pod();
            if (ticks == 0) {
                fitLiner(stage);
                RoomCarver.carve(
                        stage.level(),
                        stage.shaft().offset(-1, 0, -2),
                        stage.shaft().offset(23, 5, 5),
                        LayerBlocks.SCORIA.defaultBlockState());
                RoomCarver.carve(
                        stage.level(), stage.shaft(), stage.shaft().offset(20, 3, 3), Blocks.AIR.defaultBlockState());
                pod.setYRot(Direction.EAST.toYRot());
            }
            back[0] |= stage.shaft().getY() - pod.getY() >= 4;
            if (!back[0]) {
                return false;
            }
            boolean up = pod.getY() >= stage.shaft().getY() - 0.01;
            stage.pilot().setInput(up ? Inputs.FORWARD_JUMP : Inputs.JUMP);
            expect(helper, ticks < 1200, "it stopped at %s", pod.position());
            return pod.getX() > stage.shaft().getX() + 9;
        });
    }

    private static void fitLiner(Stage stage) {
        ScannerPods.fit(stage.level().getServer(), stage.pilot().player(), stage.pod(), ComponentTrack.LINER, 1);
        PodLining.modify(stage.pod(), state -> LiningStocks.state(0, 10, 0, false, false));
    }

    private static void expectMouthLined(GameTestHelper helper, Stage stage, int left) {
        int bricks = 0;
        for (BlockPos cell : BlockPos.betweenClosed(
                stage.shaft().offset(-1, 0, -1), stage.shaft().offset(4, 3, 4))) {
            bricks += stage.level().getBlockState(cell).is(SlagBrick.BLOCK) ? 1 : 0;
        }
        int rack = PodLining.of(stage.pod()).bricks();
        expect(helper, bricks == 4 && rack == left, "%s bricks laid, %s left of 10", bricks, rack);
    }

    /** Four bricks round the mouth of an old shaft keep them out of it, corners and all. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void fourBricksCloseAnOldShaft(GameTestHelper helper) {
        drill(helper, 27, true, (stage, ticks) -> {
            if (ticks < 20) {
                stage.pilot().setInput(Input.EMPTY);
                return false;
            }
            if (ticks == 20) {
                List<PodLining.Cell> mouth = PodLining.mouth(stage.pod()).cells();
                expect(helper, mouth.size() == 4, "%s bricks are due", mouth);
                mouth.forEach(cell -> stage.level().setBlockAndUpdate(cell.pos(), SlagBrick.BLOCK.defaultBlockState()));
                oldShaft(stage);
                stage.pilot().setInput(Inputs.SPRINT);
            }
            expect(helper, stage.scabs().isEmpty(), "a pair passed four bricks after %s ticks", ticks);
            return ticks > 1000;
        });
    }

    /** A flare by the mouth turns them back on their way, and none sets out while it burns; then they come again. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aFlareTurnsThemBack(GameTestHelper helper) {
        int[] came = {0};
        drill(helper, 28, true, (stage, ticks) -> {
            BlockPos flare = stage.shaft().offset(-1, 1, 6);
            if (came[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                if (!stage.scabs().isEmpty()) {
                    came[0] = ticks;
                    burn(stage, flare);
                }
                return false;
            }
            int since = ticks - came[0];
            // As long as it takes the next pair to be drawn, and some.
            int burns = 2 * (DRAW.restTicks() + DRAW.warmTicks());
            if (since < burns) {
                expect(
                        helper,
                        since < 2 || !Scabs.outFor(stage.pod()),
                        "a pair is out by a flare after %s ticks",
                        since);
                expect(helper, stage.crust() == 0, "%s cells were laid by a flare", stage.crust());
            } else if (since == burns) {
                expectTold(helper, stage, "creature.deepcharter.scabs_lured");
                long lines = said(stage.pilot().actionBarMessages(), "creature.deepcharter.scabs_come");
                expect(helper, lines == 1, "they were announced %s times by a flare", lines);
                stage.level().removeBlock(flare, false);
            }
            expect(helper, since < burns + 300, "none came once the flare was out: %s", stage.state());
            return since > burns && Scabs.outFor(stage.pod());
        });
    }

    /** One by the pod does too, however far the mouth is. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aFlareByThePodTurnsThemBack(GameTestHelper helper) {
        int[] came = {0};
        drill(helper, 31, true, (stage, ticks) -> {
            if (came[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                // Far enough down that the mouth is not near the flare as well.
                double down = stage.shaft().getY() - stage.pod().getY();
                if (!stage.scabs().isEmpty() && down > DRAW.flareReach() + 4) {
                    expect(helper, Scabs.outFor(stage.pod()), "the pair left by itself");
                    came[0] = ticks;
                    BlockPos flare = BlockPos.containing(
                            stage.shaft().getX() - 1,
                            stage.pod().getY(),
                            stage.shaft().getZ() + 1);
                    burn(stage, flare);
                }
                return false;
            }
            expect(helper, ticks - came[0] < 2 || !Scabs.outFor(stage.pod()), "a pair is out by a flare");
            return ticks - came[0] > 5;
        });
    }

    private static void burn(Stage stage, BlockPos at) {
        stage.level().setBlockAndUpdate(at, RepairRegistry.FLARE_LIGHT.defaultBlockState());
        DrawSources.addFlare(
                stage.level(), at, RepairRegistry.FLARE_LIGHT, 1, stage.level().getGameTime() + MAX_TICKS);
    }

    /**
     * Killing a pair rings the alarm of its zone, and three come next, in little more than half the time. The hall is
     * in the lowest third of the layer, where the alarm rings for no other test.
     */
    @GameTest(environment = ALARM, maxTicks = MAX_TICKS)
    public void aKillBringsThreeAndSooner(GameTestHelper helper) {
        Zones.Span lowest = Zones.span(TestLayers.band(TestLayers.level(helper, 6), 6), 2);
        MockPlayer onFoot = MockPlayers.join(helper, "scab-alarmed");
        int[] killed = {0};
        drill(helper, 29, lowest.high() - 10, true, (stage, ticks) -> {
            ServerLevel level = stage.level();
            int y = stage.shaft().getY();
            if (killed[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                if (stage.scabs().isEmpty()) {
                    return false;
                }
                expect(
                        helper,
                        stage.scabs().size() == DRAW.pair(),
                        "%s came first",
                        stage.scabs().size());
                expect(helper, !DrifterAlarm.isRinging(level, y), "the alarm rings before a kill");
                expect(helper, DrifterAlarm.isOfScabs(level, y), "the alarm of layer 6 names something else");
                onFoot.teleportTo(level, Vec3.atBottomCenterOf(stage.shaft().offset(9, 0, 1)), 0f, 0f);
                stage.scabs()
                        .forEach(scab ->
                                scab.hurtServer(level, level.damageSources().generic(), DRAW.health()));
                expect(helper, stage.scabs().stream().noneMatch(Scab::isAlive), "a blow of 8 left one");
                killed[0] = ticks;
                long left = DrifterAlarm.ticksLeft(level, y);
                expect(helper, left == DrifterTuning.DEFAULT.alarm().ticks(), "the alarm rings for %s ticks", left);
                onFoot.readSent();
                expect(
                        helper,
                        said(onFoot.actionBarMessages(), "creature.deepcharter.alarm_foot_scabs") == 1,
                        "who is on foot was not told of the alarm");
                return false;
            }
            int since = ticks - killed[0];
            List<Scab> next = stage.scabs().stream().filter(Scab::isAlive).toList();
            // What a pod gets free and the heat that draws them both pass at the alarm's pace.
            int drilled = (DRAW.restTicks() + DRAW.warmTicks()) / DRAW.alarmTimes();
            if (next.isEmpty()) {
                expect(helper, since < 2 * drilled, "none came by %s ticks: %s", since, stage.state());
                return false;
            }
            expect(helper, since >= drilled, "they came after %s ticks", since);
            expect(helper, next.size() == DRAW.alarmPair(), "%s came under the alarm", next.size());
            expect(helper, DrifterAlarm.warning(stage.pod()).isPresent(), "the pilot does not read of the alarm");
            onFoot.leave();
            return true;
        });
    }

    /** Takes a pod, its pilot and its pair away in one tick. */
    private static void gone(Stage stage) {
        stage.scabs().forEach(Scab::discard);
        stage.pilot().leave();
        stage.pod().discard();
    }

    /** Opens the shaft {@link #OLD} rows deep, as a dive before this one left it, with the pod at its foot. */
    private static void oldShaft(Stage stage) {
        RoomCarver.carve(
                stage.level(),
                stage.shaft().offset(0, -OLD, 0),
                stage.shaft().offset(3, -1, 3),
                Blocks.AIR.defaultBlockState());
        stage.pod().setPos(stage.pod().position().subtract(0, OLD, 0));
    }
}
