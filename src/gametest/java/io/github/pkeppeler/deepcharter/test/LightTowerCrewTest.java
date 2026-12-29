package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.CreatureTuning;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.LamplessFigure;
import io.github.pkeppeler.deepcharter.creature.LamplessFigures;
import io.github.pkeppeler.deepcharter.creature.Tallies;
import io.github.pkeppeler.deepcharter.creature.Tally;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerBlockEntity;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerTuning;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.suit.SuitLimpetTuning;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TowerRoom;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for what creatures and crews do about the light tower (#1614, #2736): it keeps Moloch's things (the
 * Retained and the Tallies) out of its light and frees what they hold there, and it warns the people near it before it
 * goes dark. The tower itself is {@link LightTowerTest}. Each test has its own dark room ({@link TowerRoom}), and no
 * room is one of that class's.
 */
public class LightTowerCrewTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(LightTowerCrewTest.class);

    private static final LightTowerTuning TUNING = LightTowerTuning.DEFAULT;

    private static final int LIT = CreatureTuning.DEFAULT.litBlockLight();

    /**
     * Ticks a figure has to walk out of the light from 10 blocks in: about 17 blocks at the slowest walk of 1 block a
     * second, with a margin.
     */
    private static final int WALK_OUT_TICKS = 30 * 20;

    /** Ticks a creature is watched after it has left the light: it must not come back in. */
    private static final int STAYS_OUT_TICKS = 200;

    /** Ticks a figure has to walk 4 blocks to a dark pod and grab it. */
    private static final int GRAB_TICKS = 10 * 20;

    /** How far east of tower A the overlapping tower B stands. */
    private static final int SECOND_TOWER_DX = 16;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 2_000;

    private static int blockLight(ServerLevel level, BlockPos pos) {
        return level.getBrightness(LightLayer.BLOCK, pos);
    }

    /**
     * A Retained inside a burning tower's light walks out of it, away from the lamp, and stays out: it comes no nearer
     * than the edge while it is watched. A dark pod with a pilot inside the light draws none, though the same pod
     * outside it would.
     */
    @GameTest(maxTicks = MAX_TICKS + WALK_OUT_TICKS + STAYS_OUT_TICKS)
    public void aRetainedInTheLightWalksOutAndADarkPodInItDrawsNone(GameTestHelper helper) {
        LamplessFigure[] figure = {null};
        PodEntity[] pod = {null};
        MockPlayer[] pilot = {null};
        int[] outAt = {-1};
        TowerRoom.start(
                helper,
                TowerRoom.roomX(3),
                room -> {
                    ServerLevel level = room.level();
                    pod[0] = TestEntities.create(PodRegistry.POD, level);
                    pod[0].setPos(Vec3.atBottomCenterOf(room.cell(6, 0, 0)));
                    level.addFreshEntity(pod[0]);
                    pilot[0] = MockPlayers.join(helper, "tower-pilot");
                    pilot[0].teleportTo(level, pod[0].position(), 0f, 0f);
                    if (!pilot[0].player().startRiding(pod[0])) {
                        throw failure(helper, "the pilot could not mount the pod");
                    }
                    expect(helper, LamplessFigure.draws(pod[0]), "a dark pod with a pilot draws a figure in the dark");
                    TowerRoom.placeAndLight(helper, room);
                    expect(
                            helper,
                            !LamplessFigure.draws(pod[0]),
                            "a dark pod in the tower's light still draws a figure");
                    figure[0] = TestEntities.mob(CreatureRegistry.LAMPLESS_FIGURE, level);
                    figure[0].setPos(Vec3.atBottomCenterOf(room.cell(0, 0, -10)));
                    figure[0].setHeading(Direction.SOUTH);
                    level.addFreshEntity(figure[0]);
                },
                room -> {
                    Vec3 lamp = Vec3.atCenterOf(room.lamp());
                    double radius = TUNING.radius();
                    double distance = horizontal(figure[0].position(), lamp);
                    expect(helper, !figure[0].isClinging(), "the figure took hold of the pod in the tower's light");
                    if (outAt[0] < 0) {
                        if (distance > radius) {
                            outAt[0] = room.ticks();
                            LOGGER.info("[light-tower] the figure walked out of the light in {} ticks", room.ticks());
                        } else if (room.ticks() > WALK_OUT_TICKS) {
                            throw failure(
                                    helper,
                                    "the figure was still in the light %d ticks after it was placed, %.1f blocks from the lamp",
                                    room.ticks(),
                                    distance);
                        }
                        return;
                    }
                    // It may brush the rim as it turns, but never walks back in.
                    expect(
                            helper,
                            distance > radius - 1.5,
                            "the figure came back into the light: %.1f blocks from the lamp",
                            distance);
                    if (room.ticks() - outAt[0] >= STAYS_OUT_TICKS) {
                        pilot[0].leave();
                        pod[0].discard();
                        figure[0].discard();
                        helper.succeed();
                    }
                });
    }

    /**
     * A figure that holds a dark pod when the tower is lit lets go, the pilot is told, and it backs out of the light.
     */
    @GameTest(maxTicks = MAX_TICKS + GRAB_TICKS + WALK_OUT_TICKS)
    public void aFigureHoldingAPodLetsGoWhenTheTowerIsLit(GameTestHelper helper) {
        LamplessFigure[] figure = {null};
        PodEntity[] pod = {null};
        MockPlayer[] pilot = {null};
        int[] litAt = {-1};
        TowerRoom.start(
                helper,
                TowerRoom.roomX(4),
                room -> {
                    ServerLevel level = room.level();
                    expect(helper, room.placeTower().consumesAction(), "the person could not place a tower");
                    pod[0] = TestEntities.create(PodRegistry.POD, level);
                    pod[0].setPos(Vec3.atBottomCenterOf(room.cell(8, 0, 0)));
                    level.addFreshEntity(pod[0]);
                    pilot[0] = MockPlayers.join(helper, "tower-held-pilot");
                    pilot[0].teleportTo(level, pod[0].position(), 0f, 0f);
                    if (!pilot[0].player().startRiding(pod[0])) {
                        throw failure(helper, "the pilot could not mount the pod");
                    }
                    figure[0] = TestEntities.mob(CreatureRegistry.LAMPLESS_FIGURE, level);
                    figure[0].setPos(Vec3.atBottomCenterOf(room.cell(12, 0, 0)));
                    figure[0].setHeading(Direction.WEST);
                    level.addFreshEntity(figure[0]);
                },
                room -> {
                    if (litAt[0] < 0) {
                        if (figure[0].isClinging()) {
                            expect(
                                    helper,
                                    room.useOnTower(new ItemStack(Items.COAL)).consumesAction(),
                                    "no coal went in");
                            litAt[0] = room.ticks();
                        } else if (room.ticks() > GRAB_TICKS) {
                            throw failure(helper, "the figure never took hold of the dark pod");
                        }
                        return;
                    }
                    if (figure[0].isClinging()) {
                        expect(helper, room.ticks() - litAt[0] <= 2, "the figure held on in the tower's light");
                        return;
                    }
                    double distance = horizontal(figure[0].position(), Vec3.atCenterOf(room.lamp()));
                    if (distance > TUNING.radius()) {
                        expect(
                                helper,
                                heard(pilot[0], "creature.deepcharter.tower_release"),
                                "the pilot was not told the figure let go");
                        pilot[0].leave();
                        pod[0].discard();
                        figure[0].discard();
                        helper.succeed();
                    } else if (room.ticks() - litAt[0] > WALK_OUT_TICKS) {
                        throw failure(
                                helper,
                                "the figure let go but stayed in the light, %.1f blocks from the lamp",
                                distance);
                    }
                });
    }

    /**
     * A Tally in the light trails nothing and leaves it; a dark pod holding ore inside the light draws none, though it
     * does in the dark. Nothing of Moloch's may appear in the light, even where the light has not spread yet: the
     * radius is the rule, as at the edge (a place at exactly the radius is inside, one block past it is not).
     */
    @GameTest(maxTicks = MAX_TICKS + WALK_OUT_TICKS)
    public void aTallyLeavesTheLightAndNothingOfMolochsAppearsInIt(GameTestHelper helper) {
        Tally[] tally = {null};
        PodEntity[] pod = {null};
        MockPlayer[] pilot = {null};
        TowerRoom.start(
                helper,
                TowerRoom.roomX(5),
                room -> {
                    ServerLevel level = room.level();
                    BlockPos far = room.cell(0, 0, 22);
                    expect(
                            // light-wait-ok: TowerRoom.start ran this step after the carve's light tasks,
                            // and nothing has lit a block of the room yet
                            helper,
                            LamplessFigures.canAppearAt(level, far),
                            "a figure may not appear in the dark room, so the test shows nothing");
                    // light-wait-ok: TowerRoom.start ran this step after the carve's light tasks,
                    // and nothing has lit a block of the room yet
                    expect(helper, Tallies.canAppearAt(level, far.above()), "a Tally may not appear in the dark room");
                    pod[0] = TestEntities.create(PodRegistry.POD, level);
                    pod[0].setPos(Vec3.atBottomCenterOf(room.cell(-6, 0, 0)));
                    level.addFreshEntity(pod[0]);
                    pilot[0] = MockPlayers.join(helper, "tower-tally-pilot");
                    pilot[0].player().setGameMode(GameType.SURVIVAL);
                    pilot[0].teleportTo(level, pod[0].position(), 0f, 0f);
                    if (!pilot[0].player().startRiding(pod[0])) {
                        throw failure(helper, "the pilot could not mount the pod");
                    }
                    pod[0].cargo().tryAdd(pod[0], HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
                    expect(helper, Tally.draws(pod[0]), "a dark pod holding ore draws a Tally in the dark");
                    TowerRoom.placeAndLight(helper, room);
                    expect(
                            helper,
                            !Tally.draws(pod[0]),
                            "a dark pod holding ore in the tower's light still draws a Tally");
                    expect(
                            // light-wait-ok: asserts the tower's light has not reached 22
                            // blocks out; a lagging engine only reads less
                            helper,
                            blockLight(level, far) < LIT,
                            "the light reached 22 blocks out at once, so this does not show the radius rule");
                    expect(
                            // light-wait-ok: the radius rule refuses the place with or without light, and the
                            // line above asserts the light has not arrived
                            helper,
                            !LamplessFigures.canAppearAt(level, far),
                            "a figure may appear in the tower's light");
                    // light-wait-ok: the radius rule refuses the place whether or not the tower's light has arrived
                    expect(helper, !Tallies.canAppearAt(level, far.above()), "a Tally may appear in the tower's light");
                    Vec3 lamp = Vec3.atCenterOf(room.lamp());
                    double radius = TUNING.radius();
                    expect(
                            helper,
                            DrawSources.inTowerLight(level, lamp.add(radius, 0, 0)),
                            "a place at exactly the radius is outside the light");
                    expect(
                            helper,
                            !DrawSources.inTowerLight(level, lamp.add(radius + 1, 0, 0)),
                            "a place a block past the radius is inside the light");
                    tally[0] = TestEntities.mob(CreatureRegistry.TALLY, level);
                    tally[0].setPos(Vec3.atCenterOf(room.cell(-4, 2, 2)));
                    level.addFreshEntity(tally[0]);
                },
                room -> {
                    expect(helper, !tally[0].isClamped(), "the Tally clamped on in the tower's light");
                    double distance = horizontal(tally[0].position(), Vec3.atCenterOf(room.lamp()));
                    if (tally[0].isRemoved() || distance > TUNING.radius()) {
                        pilot[0].leave();
                        pod[0].discard();
                        tally[0].discard();
                        helper.succeed();
                    } else if (room.ticks() > WALK_OUT_TICKS) {
                        throw failure(
                                helper, "the Tally stayed in the tower's light, %.1f blocks from the lamp", distance);
                    }
                });
    }

    /**
     * Two towers that run low and then dry on the same ticks: the person gets one line each time, with the count, and
     * one sound, not one a tower (#2736).
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void towersThatWarnOnOneTickTellOnceWithTheirNumber(GameTestHelper helper) {
        LightTowerTuning shortBurn = TowerRoom.withBurn(6f);
        TowerRoom.start(
                helper,
                TowerRoom.roomX(9),
                room -> {
                    LightTowerBlockEntity other = twoShortTowers(helper, room, shortBurn);
                    LightTowerBlockEntity first = Objects.requireNonNull(room.tower());
                    TowerRoom.reload(room.level(), other, saved -> saved.putFloat("litres", first.litres()));
                },
                room -> {
                    List<TranslatableContents> told = warnings(room.person());
                    if (told.stream().noneMatch(words -> words.getKey().endsWith(".out_many"))) {
                        return;
                    }
                    List<String> keys = kinds(told);
                    expect(
                            helper,
                            keys.equals(List.of("low_many", "out_many")),
                            "two towers should tell once low and once dark, the person was told %s",
                            keys);
                    expect(helper, Integer.valueOf(2).equals(told.getFirst().getArgs()[0]), "the low line counts 2");
                    expect(helper, Integer.valueOf(2).equals(told.getLast().getArgs()[0]), "the dark line counts 2");
                    for (DeepSound sound : List.of(DeepSound.LIGHT_LOW, DeepSound.LIGHT_OUT)) {
                        long times = room.person().soundsInTheWorld().stream()
                                .filter(sound.event().location()::equals)
                                .count();
                        expect(helper, times == 1, "%s sounded %s times, not once", sound, times);
                    }
                    helper.succeed();
                });
    }

    /**
     * Towers fed by hand run out seconds apart: the first warning is told at once, then nothing for 10 seconds, then
     * one line that counts both (#2736).
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aTowerThatWarnsSoonAfterAnotherIsToldWithItTenSecondsOn(GameTestHelper helper) {
        LightTowerTuning shortBurn = TowerRoom.withBurn(6f);
        @Nullable LightTowerBlockEntity[] second = {null};
        List<Integer> toldAt = new ArrayList<>();
        TowerRoom.start(
                helper, TowerRoom.roomX(10), room -> second[0] = twoShortTowers(helper, room, shortBurn), room -> {
                    if (room.ticks() == 40) {
                        TowerRoom.reload(
                                room.level(), Objects.requireNonNull(second[0]), saved -> saved.putFloat("litres", 1f));
                    }
                    List<TranslatableContents> told = warnings(room.person());
                    while (toldAt.size() < told.size()) {
                        toldAt.add(room.ticks());
                    }
                    if (told.size() < 2) {
                        return;
                    }
                    List<String> keys = kinds(told);
                    expect(
                            helper,
                            keys.equals(List.of("low", "out_and_low")),
                            "one low, then one line for both, the person was told %s",
                            keys);
                    // A tick of slack: the mock reads what it was sent on its own tick.
                    expect(
                            helper,
                            toldAt.get(1) - toldAt.get(0) >= 199,
                            "the second line came %s ticks after the first",
                            toldAt.get(1) - toldAt.get(0));
                    helper.succeed();
                });
    }

    /**
     * A dark tower too far off to hear does not take the sound from one running low close by, and the line counts both
     * (#2736).
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDarkTowerOutOfEarshotLeavesTheSoundToALowOneNearby(GameTestHelper helper) {
        TowerRoom.start(
                helper,
                TowerRoom.roomX(11),
                room -> {
                    expect(helper, room.placeTower().consumesAction(), "the person could not place tower A");
                    LightTowerBlockEntity near = room.tower();
                    if (near == null) {
                        throw failure(helper, "placing tower A left no tower");
                    }
                    // Both warn on the next tick: A is under its minute, B has less than a tick's fuel.
                    TowerRoom.reload(room.level(), near, saved -> saved.putFloat("litres", 0.1f));
                    TowerRoom.standWith(helper, room.level(), room.cell(30, 0, 0), 1.0E-6f);
                },
                room -> {
                    List<TranslatableContents> told = warnings(room.person());
                    if (told.isEmpty()) {
                        return;
                    }
                    expect(
                            helper,
                            told.getFirst().getKey().endsWith(".out_and_low"),
                            "one dark and one low, the person was told %s",
                            told.getFirst().getKey());
                    expect(
                            helper,
                            room.person()
                                    .soundsInTheWorld()
                                    .contains(DeepSound.LIGHT_LOW.event().location()),
                            "the low tower nearby made no sound: %s",
                            room.person().soundsInTheWorld());
                    helper.succeed();
                });
    }

    /** A person a creature holds is told of a tower only once they are free: how to get free comes first (#2736). */
    @GameTest(maxTicks = MAX_TICKS + GRAB_TICKS)
    public void aHeldPersonIsToldOfADarkTowerOnceFree(GameTestHelper helper) {
        LamplessFigure[] figure = {null};
        PodEntity[] pod = {null};
        MockPlayer[] pilot = {null};
        int[] warnedAt = {-1};
        int[] freedAt = {-1};
        TowerRoom.start(
                helper,
                TowerRoom.roomX(14),
                room -> {
                    ServerLevel level = room.level();
                    pod[0] = TestEntities.create(PodRegistry.POD, level);
                    pod[0].setPos(Vec3.atBottomCenterOf(room.cell(8, 0, 0)));
                    level.addFreshEntity(pod[0]);
                    pilot[0] = MockPlayers.join(helper, "tower-told-once-free");
                    pilot[0].teleportTo(level, pod[0].position(), 0f, 0f);
                    if (!pilot[0].player().startRiding(pod[0])) {
                        throw failure(helper, "the pilot could not mount the pod");
                    }
                    figure[0] = TestEntities.mob(CreatureRegistry.LAMPLESS_FIGURE, level);
                    figure[0].setPos(Vec3.atBottomCenterOf(room.cell(12, 0, 0)));
                    figure[0].setHeading(Direction.WEST);
                    level.addFreshEntity(figure[0]);
                },
                room -> {
                    boolean told = !warnings(pilot[0]).isEmpty();
                    if (warnedAt[0] < 0) {
                        if (figure[0].isClinging()) {
                            // Past the figure's light-free reach, within a tower's telling: it warns on the next tick.
                            TowerRoom.standWith(helper, room.level(), room.cell(-35, 0, 0), 0.1f);
                            warnedAt[0] = room.ticks();
                        } else if (room.ticks() > GRAB_TICKS) {
                            throw failure(helper, "the figure never took hold of the dark pod");
                        }
                    } else if (freedAt[0] < 0) {
                        expect(helper, !told, "a held person was told of the tower");
                        if (room.ticks() - warnedAt[0] >= 40) {
                            figure[0].discard();
                            freedAt[0] = room.ticks();
                        }
                    } else if (told) {
                        pilot[0].leave();
                        pod[0].discard();
                        helper.succeed();
                    }
                });
    }

    /**
     * A limpet on the suit is a hold too. A tower fed while its line waits for the person to be free has nothing left
     * to say (#2736).
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aTowerFedWhileItsLineWaitedSaysNothing(GameTestHelper helper) {
        @Nullable LightTowerBlockEntity[] tower = {null};
        TowerRoom.start(
                helper,
                TowerRoom.roomX(15),
                room -> {
                    SuitLimpet.settle(room.person().player());
                    tower[0] = TowerRoom.standWith(helper, room.level(), room.cell(0, 0, 0), 0.1f);
                },
                room -> {
                    expect(
                            helper,
                            warnings(room.person()).isEmpty(),
                            "nothing to tell, the person was told %s",
                            warnings(room.person()));
                    if (room.ticks() == 30) {
                        TowerRoom.reload(room.level(), Objects.requireNonNull(tower[0]), saved -> {
                            saved.putFloat("litres", TUNING.tankLitres());
                            saved.putBoolean("warned", false);
                        });
                        for (int pull = 0; pull < SuitLimpetTuning.DEFAULT.pulls(); pull++) {
                            SuitLimpet.pull(
                                    room.person().player(), room.person().player());
                        }
                        expect(helper, !SuitLimpet.on(room.person().player()), "the limpet should be off");
                    }
                    // Past the next look at a held person, which is a second after the last.
                    if (room.ticks() == 70) {
                        helper.succeed();
                    }
                });
    }

    /** Leaving ends the quiet: a person back within its 10 seconds is told of the next tower at once (#2736). */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPersonWhoLeftHasNoQuietWhenTheyReturn(GameTestHelper helper) {
        MockPlayer[] back = {null};
        UUID[] id = new UUID[1];
        int[] leftAt = {-1};
        TowerRoom.start(
                helper,
                TowerRoom.roomX(16),
                room -> {
                    back[0] = MockPlayers.join(helper, "tower-leaver");
                    back[0].teleportTo(room.level(), Vec3.atBottomCenterOf(room.cell(0, 0, 5)), 0f, 0f);
                    id[0] = back[0].player().getUUID();
                    TowerRoom.standWith(helper, room.level(), room.cell(0, 0, 0), 0.1f);
                },
                room -> {
                    if (leftAt[0] < 0) {
                        if (!warnings(back[0]).isEmpty()) {
                            back[0].leave();
                            back[0] = MockPlayers.join(helper, "tower-leaver", id[0]);
                            back[0].teleportTo(room.level(), Vec3.atBottomCenterOf(room.cell(0, 0, 5)), 0f, 0f);
                            TowerRoom.standWith(helper, room.level(), room.cell(4, 0, 0), 0.1f);
                            leftAt[0] = room.ticks();
                        }
                    } else if (!warnings(back[0]).isEmpty()) {
                        back[0].leave();
                        helper.succeed();
                    } else {
                        expect(
                                helper,
                                room.ticks() - leftAt[0] < 40,
                                "a person back again was not told of a tower for 2 seconds");
                    }
                });
    }

    /**
     * Places tower A, stands tower B {@link #SECOND_TOWER_DX} along, sets both to {@code tuning} and gives A a coal.
     * Returns B.
     */
    private static LightTowerBlockEntity twoShortTowers(
            GameTestHelper helper, TowerRoom room, LightTowerTuning tuning) {
        expect(helper, room.placeTower().consumesAction(), "the person could not place tower A");
        LightTowerBlockEntity first = room.tower();
        LightTowerBlockEntity second = TowerRoom.stand(room.level(), room.cell(SECOND_TOWER_DX, 0, 0));
        if (first == null || second == null) {
            throw failure(helper, "two towers should stand");
        }
        first.useTuning(tuning);
        second.useTuning(tuning);
        expect(helper, room.useOnTower(new ItemStack(Items.COAL)).consumesAction(), "A refused a coal");
        return second;
    }

    /** The end of each warning's key, after the tower's own prefix. */
    private static List<String> kinds(List<TranslatableContents> told) {
        return told.stream()
                .map(words -> words.getKey().replaceFirst(".*light_tower\\.", ""))
                .toList();
    }

    /** The warnings {@code person} has been sent, oldest first: not the reading a use of the tower gives. */
    private static List<TranslatableContents> warnings(MockPlayer person) {
        return person.actionBarMessages().stream()
                .map(Component::getContents)
                .filter(TranslatableContents.class::isInstance)
                .map(TranslatableContents.class::cast)
                .filter(words -> words.getKey().startsWith("message.deepcharter.light_tower.")
                        && !words.getKey().endsWith(".status"))
                .toList();
    }

    private static double horizontal(Vec3 a, Vec3 b) {
        double dx = a.x - b.x;
        double dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Whether {@code player} was sent the action-bar line {@code key}. */
    private static boolean heard(MockPlayer player, String key) {
        for (Component line : player.actionBarMessages()) {
            if (line.getContents() instanceof TranslatableContents contents
                    && contents.getKey().equals(key)) {
                return true;
            }
        }
        return false;
    }
}
