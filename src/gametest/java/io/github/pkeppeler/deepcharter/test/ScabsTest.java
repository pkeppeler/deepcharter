package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.DRAW;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.FLOOR;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.OLD;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.drill;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.expectTold;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.gone;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.said;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.creature.scab.ScabWords;
import io.github.pkeppeler.deepcharter.creature.scab.Scabs;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScabDrills;
import io.github.pkeppeler.deepcharter.test.support.ScabDrills.Stage;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for what brings the Scabs (#931), how they shut a bore and how many a level holds, on the stage of
 * {@link ScabDrills}. {@link ScabWaysTest} has the ways they come by, {@link ScabAnswersTest} what a crew does about
 * them: together the three are too long for one CI shard.
 */
public class ScabsTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ScabsTest.class);
    /** The batch of these tests, with {@code spawn_mobs} on in it. */
    private static final String SPAWNS = "deepcharter-test:scabs_spawn";

    private static final String CROWD = "deepcharter-test:scabs_crowd";
    private static final String HOMEWARD = "deepcharter-test:scabs_homeward";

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

    /** With {@code spawn_mobs} off, as it is for a test with no environment, there are none. */
    @GameTest(maxTicks = MAX_TICKS)
    public void noneWithSpawningOff(GameTestHelper helper) {
        drill(helper, 5, true, (stage, ticks) -> {
            expect(helper, !stage.level().getGameRules().get(GameRules.SPAWN_MOBS), "mobs spawn here");
            expect(helper, stage.scabs().isEmpty(), "a pair came after %s ticks", ticks);
            return ticks > 600;
        });
    }

    /** One that is touched burns. */
    @GameTest(environment = SPAWNS, maxTicks = MAX_TICKS)
    public void aTouchBurns(GameTestHelper helper) {
        MockPlayer person = MockPlayers.join(helper, "scab-toucher");
        drill(helper, 6, true, (stage, ticks) -> {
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
            drill(helper, 7 + n, true, (stage, ticks) -> {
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
                    drawn.forEach(ScabDrills::gone);
                    stages.removeAll(drawn);
                    left[0] = true;
                }
                return false;
            });
        }
    }

    /** Those on their way home hold their place in the level until they are gone. */
    @GameTest(environment = HOMEWARD, maxTicks = MAX_TICKS)
    public void thoseGoingHomeStillCount(GameTestHelper helper) {
        List<Stage> stages = new ArrayList<>();
        boolean[] sent = {false};
        for (int n = 0; n < 4; n++) {
            int number = n;
            drill(helper, 11 + n, true, (stage, ticks) -> {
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
                    stages.stream().distinct().filter(one -> one != stage).forEach(ScabDrills::gone);
                    return true;
                }
                return false;
            });
        }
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
}
