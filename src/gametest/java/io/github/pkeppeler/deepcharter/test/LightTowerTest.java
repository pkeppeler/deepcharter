package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.common.util.concurrent.Uninterruptibles;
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
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerRegistry;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerTuning;
import io.github.pkeppeler.deepcharter.outpost.tower.TowerLattice;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.suit.SuitLimpetTuning;
import io.github.pkeppeler.deepcharter.test.support.BlockLightOracle;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ProcessorTime;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TowerRoom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the light tower (#1614): placed and fed by a person's hand, it burns pod fuel, lights the dark
 * for its radius (24 blocks) and no farther, keeps Moloch's things (the Retained and the Tallies) out of that light,
 * frees what they hold there, and goes dark when its tank runs dry, taking its light with it. Each test has its own
 * dark room ({@link TowerRoom}), 160 blocks from the next.
 */
public class LightTowerTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(LightTowerTest.class);
    private static final LightTowerTuning TUNING = LightTowerTuning.DEFAULT;
    private static final int LIT = CreatureTuning.DEFAULT.litBlockLight();

    /** Ticks a burning tower takes to look at every lattice point once, with a margin for the first tick. */
    private static final int SURVEY_TICKS = TowerLattice.of(TUNING).size() / TUNING.surveyPointsPerTick() + 10;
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

    /** Ticks a tower's chunk is away in the catch-up case: five minutes, a litre. */
    private static final int MISSED_TICKS = 6_000;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 2_000;

    /** The chunk of the tower that sits by unloaded chunks: clear of the rooms, and of every other test's claim. */
    private static final int EDGE_CHUNK_X = 9500;

    private static final int EDGE_CHUNK_Z = 9375;
    /** The ring of chunks round a forced chunk that a forced ticket does not load. */
    private static final int OUTER_RING = 3;

    private static final int FIRST_X = 150064;
    private static final int STEP_X = 160;

    private static int roomX(int index) {
        return FIRST_X + index * STEP_X;
    }

    /** Places the tower and feeds it one coal by the person's hand; fails the test if either is refused. */
    private static LightTowerBlockEntity placeAndLight(GameTestHelper helper, TowerRoom room) {
        expect(helper, room.placeTower().consumesAction(), "the person could not place a tower on the floor");
        LightTowerBlockEntity tower = room.tower();
        if (tower == null) {
            throw failure(helper, "placing the tower left no tower at the middle of the room");
        }
        expect(
                helper,
                room.level().getBlockState(room.lamp()).is(LightTowerRegistry.LIGHT_TOWER),
                "the tower stands two blocks high: its lamp is over the footing");
        expect(helper, !tower.burning(), "a new tower is dry");
        expect(helper, room.useOnTower(new ItemStack(Items.COAL)).consumesAction(), "the tower refused a coal");
        expect(helper, tower.burning(), "a tower fed a coal burns");
        return tower;
    }

    private static int blockLight(ServerLevel level, BlockPos pos) {
        return level.getBrightness(LightLayer.BLOCK, pos);
    }

    /**
     * A burning tower lights every open floor cell within its radius to the level at which a place counts as lit, and
     * leaves the floor dark past the light it spills. The light is judged against {@link BlockLightOracle}, the light
     * the blocks give, not against the engine itself. While it spreads, it changes no more glows in a tick than its
     * tuning allows.
     */
    @GameTest(maxTicks = MAX_TICKS + FarChunks.AWAIT_BUDGET_TICKS)
    public void aBurningTowerLightsItsRadiusAndNoFarther(GameTestHelper helper) {
        int[] phase = {0};
        int[] lastCount = {0};
        int[] lightAt = {0};
        BlockLightOracle.Field[] field = {null};
        FarChunks.Deadline deadline = FarChunks.deadline();
        TowerRoom.start(
                helper,
                roomX(0),
                room -> {
                    expect(helper, blockLight(room.level(), room.cell(0, 0, 10)) == 0, "the room is dark before");
                    placeAndLight(helper, room);
                    lightAt[0] = room.ticks();
                },
                room -> {
                    ServerLevel level = room.level();
                    LightTowerBlockEntity tower = room.tower();
                    if (tower == null) {
                        throw failure(helper, "the tower is gone");
                    }
                    switch (phase[0]) {
                        case 0 -> {
                            int count = tower.glows().size();
                            expect(
                                    helper,
                                    count - lastCount[0] <= TUNING.surveyPointsPerTick(),
                                    "the tower set %d glows in one tick, more than its %d a tick",
                                    count - lastCount[0],
                                    TUNING.surveyPointsPerTick());
                            lastCount[0] = count;
                            if (room.ticks() - lightAt[0] >= SURVEY_TICKS) {
                                expect(helper, count > 0, "the tower set no glow in a whole pass");
                                LOGGER.info("[light-tower] one pass set {} glows round the lamp", count);
                                field[0] = BlockLightOracle.expected(
                                        level,
                                        new BoundingBox(
                                                room.cell(-TowerRoom.HALF, 0, -TowerRoom.HALF)
                                                        .getX(),
                                                room.cell(0, 0, 0).getY(),
                                                room.cell(0, 0, -TowerRoom.HALF).getZ(),
                                                room.cell(TowerRoom.HALF, 0, 0).getX(),
                                                room.cell(0, 0, 0).getY(),
                                                room.cell(0, 0, TowerRoom.HALF).getZ()));
                                phase[0] = 1;
                            }
                        }
                        case 1 -> {
                            List<BlockLightOracle.Mismatch> mismatches = BlockLightOracle.mismatches(level, field[0]);
                            deadline.await(
                                    helper,
                                    level,
                                    mismatches.isEmpty(),
                                    () -> "the stored light never matched the light the glows give: "
                                            + mismatches.size() + " cells differ, first " + mismatches.getFirst());
                            if (!mismatches.isEmpty()) {
                                return;
                            }
                            judge(helper, room, field[0]);
                            // A save and a load keep every glow the tower holds, so a tower loaded again can put
                            // them out.
                            List<BlockPos> held = tower.glows();
                            TowerRoom.reload(level, tower, saved -> {});
                            expect(
                                    helper,
                                    tower.glows().equals(held),
                                    "a save and load kept %d of the tower's %d glows",
                                    tower.glows().size(),
                                    held.size());
                            helper.succeed();
                        }
                        default -> throw failure(helper, "no phase %d", phase[0]);
                    }
                });
    }

    /** Every open floor cell within the radius is lit; the floor past the spill (the radius and 15 blocks) is dark. */
    private static void judge(GameTestHelper helper, TowerRoom room, BlockLightOracle.Field field) {
        BlockPos lamp = room.lamp();
        int radius = TUNING.radius();
        int darkest = 15;
        BlockPos darkestAt = lamp;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                BlockPos cell = room.cell(dx, 0, dz);
                BlockState state = room.level().getBlockState(cell);
                boolean open = state.isAir() || state.is(LightTowerRegistry.TOWER_GLOW);
                if (cell.distSqr(lamp) > (double) radius * radius || !open) {
                    continue;
                }
                int light = field.at(cell);
                if (light < darkest) {
                    darkest = light;
                    darkestAt = cell;
                }
            }
        }
        LOGGER.info(
                "[light-tower] the darkest open floor cell in the radius has block light {} at {}", darkest, darkestAt);
        expect(
                helper,
                darkest >= LIT,
                "an open floor cell in the tower's radius is dark: block light %d at %s, %.1f blocks from the lamp",
                darkest,
                darkestAt.toShortString(),
                Math.sqrt(darkestAt.distSqr(lamp)));
        int past = radius + 15;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos far = room.cell(side.getStepX() * past, 0, side.getStepZ() * past);
            expect(
                    helper,
                    field.at(far) == 0,
                    "the floor %d blocks %s of the tower, past its light, has block light %d",
                    past,
                    side,
                    field.at(far));
        }
    }

    /**
     * A tower whose tank runs dry tells the person in its light, goes dark, puts every glow out and leaves the room
     * dark: its light holds nothing off after.
     */
    @GameTest(maxTicks = MAX_TICKS + FarChunks.AWAIT_BUDGET_TICKS)
    public void aTowerThatRunsDryGoesDarkAndPutsItsLightOut(GameTestHelper helper) {
        // A coal is 2 litres: at 6 seconds a litre it burns 240 ticks, long enough to spread, short enough to wait out.
        LightTowerTuning shortBurn = TowerRoom.withBurn(6f);
        boolean[] sawGlows = {false};
        FarChunks.Deadline deadline = FarChunks.deadline();
        TowerRoom.start(
                helper,
                roomX(1),
                room -> {
                    expect(helper, room.placeTower().consumesAction(), "the person could not place a tower");
                    LightTowerBlockEntity tower = room.tower();
                    if (tower == null) {
                        throw failure(helper, "placing the tower left no tower");
                    }
                    tower.useTuning(shortBurn);
                    expect(
                            helper,
                            room.useOnTower(new ItemStack(Items.COAL)).consumesAction(),
                            "the tower refused a coal");
                },
                room -> {
                    ServerLevel level = room.level();
                    LightTowerBlockEntity tower = room.tower();
                    if (tower == null) {
                        throw failure(helper, "the tower is gone");
                    }
                    Vec3 lamp = Vec3.atCenterOf(room.lamp());
                    if (tower.burning()) {
                        sawGlows[0] |= !tower.glows().isEmpty();
                        expect(helper, DrawSources.inTowerLight(level, lamp), "a burning tower's light holds its lamp");
                        expect(
                                helper,
                                level.getBlockState(room.lamp()).getValue(BlockStateProperties.LIT),
                                "a burning tower's lamp shows lit");
                        return;
                    }
                    expect(helper, sawGlows[0], "the tower burned out before it set a glow");
                    expect(helper, !DrawSources.inTowerLight(level, lamp), "a dry tower's light holds nothing off");
                    expect(
                            helper,
                            !level.getBlockState(room.lamp()).getValue(BlockStateProperties.LIT),
                            "a dry tower's lamp shows dark");
                    boolean dark = tower.glows().isEmpty()
                            && room.glowsInRoom() == 0
                            && blockLight(level, room.cell(10, 0, 0)) == 0
                            && blockLight(level, room.cell(0, 0, 0)) == 0;
                    // The dark line waits out the quiet after the low one, which a coal gives on the first tick.
                    boolean told = heard(room.person(), "message.deepcharter.light_tower.out");
                    deadline.await(
                            helper,
                            level,
                            dark && told,
                            () -> "the dry tower's light never went, or nobody was told: " + room.glowsInRoom()
                                    + " glows left, light " + blockLight(level, room.cell(10, 0, 0))
                                    + " 10 blocks off");
                    if (dark && told) {
                        // A coal is under the warning's minute from the first tick: the lamp said so, in its own voice.
                        expect(
                                helper,
                                room.person().soundsHeardAtPlaces().stream()
                                        .anyMatch(sound -> sound.id()
                                                        .equals(DeepSound.LIGHT_LOW
                                                                .event()
                                                                .location())
                                                && sound.at().closerThan(lamp, 1)),
                                "the person in the light did not hear the tower's low warning at its lamp");
                        helper.succeed();
                    }
                });
    }

    /**
     * The tank takes pod fuel item by item (a coal is 2 litres) up to its size, and refuses the one that would overflow
     * it, which stays in the hand; anything that is not pod fuel goes in no tank. A litre burns {@code secondsPerLitre}
     * seconds, measured over 200 ticks, so a full tank is the 30 minutes the readout promises. It burns by game time:
     * loaded after five minutes away, it burns the litre it missed.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void itsTankTakesPodFuelToItsSizeAndBurnsAsItsTuningSays(GameTestHelper helper) {
        int measuredTicks = 200;
        float[] before = {0f};
        int[] since = {0};
        float[] missed = {-1f};
        TowerRoom.start(
                helper,
                roomX(2),
                room -> {
                    LightTowerBlockEntity tower = placeAndLight(helper, room);
                    expect(helper, Math.abs(tower.litres() - 2f) < 0.01f, "a coal put %.2f litres in", tower.litres());
                    ItemStack stone = new ItemStack(Items.STONE, 4);
                    room.useOnTower(stone);
                    expect(helper, stone.getCount() == 4, "the tower took a block of stone as fuel");
                    ItemStack coal = new ItemStack(Items.COAL, 5);
                    room.useOnTower(coal);
                    room.useOnTower(coal);
                    expect(helper, coal.getCount() == 3, "two more coals did not go in: %d of 5 left", coal.getCount());
                    float full = tower.litres();
                    room.useOnTower(coal);
                    expect(helper, coal.getCount() == 3, "a coal went into a full tank");
                    expect(helper, tower.litres() == full, "a refused coal changed the tank");
                    before[0] = tower.litres();
                    since[0] = room.ticks();
                },
                room -> {
                    LightTowerBlockEntity tower = room.tower();
                    if (tower == null) {
                        throw failure(helper, "the tower is gone");
                    }
                    int ticks = room.ticks() - since[0];
                    if (missed[0] >= 0) {
                        float caughtUp = missed[0] - tower.litres();
                        float expected = MISSED_TICKS * TUNING.litresPerTick();
                        expect(
                                helper,
                                Math.abs(caughtUp - expected) < 0.01f,
                                "a tower loaded after %d ticks away burned %.3f litres, not the %.3f it missed",
                                MISSED_TICKS,
                                caughtUp,
                                expected);
                        helper.succeed();
                        return;
                    }
                    if (ticks < measuredTicks) {
                        return;
                    }
                    // The mock reads what it was sent on its own tick, so the lines of the feeding are read here.
                    expect(
                            helper,
                            heard(room.person(), "message.deepcharter.light_tower.full"),
                            "the person was not told the tank is full");
                    expect(
                            helper,
                            heard(room.person(), "message.deepcharter.light_tower.status"),
                            "feeding the tower did not say how long it burns");
                    float burned = before[0] - tower.litres();
                    float secondsPerLitre = ticks / 20f / burned;
                    LOGGER.info(
                            "[light-tower] {} litres burned in {} ticks: {} s a litre, a full tank lasts {} min",
                            burned,
                            ticks,
                            secondsPerLitre,
                            TUNING.tankLitres() * secondsPerLitre / 60f);
                    expect(
                            helper,
                            Math.abs(secondsPerLitre - TUNING.secondsPerLitre()) / TUNING.secondsPerLitre() < 0.02,
                            "a litre burns %.1f s, the tuning says %.1f",
                            secondsPerLitre,
                            TUNING.secondsPerLitre());
                    expect(
                            helper,
                            TUNING.minutesOf(TUNING.tankLitres()) == 30,
                            "a full tank burns %d minutes, not the user's 30",
                            TUNING.minutesOf(TUNING.tankLitres()));
                    // The chunk unloads for five minutes: the tower, loaded again, burns the litre it missed.
                    ServerLevel level = room.level();
                    TowerRoom.reload(
                            level, tower, saved -> saved.putLong("burned_to", level.getGameTime() - MISSED_TICKS));
                    missed[0] = tower.litres();
                });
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
                roomX(3),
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
                    placeAndLight(helper, room);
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
                roomX(4),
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
                roomX(5),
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
                    placeAndLight(helper, room);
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
     * A dry tower owes nothing for the time its chunk was unloaded: fed before its first tick, it burns the new fuel
     * from now, not the missed time out of it.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDryTowerFedAfterAnAbsenceBurnsItsNewFuelFromNow(GameTestHelper helper) {
        TowerRoom.start(
                helper,
                roomX(7),
                room -> {
                    expect(helper, room.placeTower().consumesAction(), "the person could not place a tower");
                    LightTowerBlockEntity tower = room.tower();
                    if (tower == null) {
                        throw failure(helper, "placing the tower left no tower");
                    }
                    ServerLevel level = room.level();
                    TowerRoom.reload(
                            level, tower, saved -> saved.putLong("burned_to", level.getGameTime() - 10 * MISSED_TICKS));
                    expect(helper, room.useOnTower(new ItemStack(Items.COAL)).consumesAction(), "no coal went in");
                },
                room -> {
                    LightTowerBlockEntity tower = room.tower();
                    if (tower == null) {
                        throw failure(helper, "the tower is gone");
                    }
                    if (room.ticks() < 3) {
                        return;
                    }
                    expect(
                            helper,
                            tower.litres() > 1.99f,
                            "a coal fed to a dry tower after an absence left %.3f litres three ticks later",
                            tower.litres());
                    helper.succeed();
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
                roomX(9),
                room -> {
                    expect(helper, room.placeTower().consumesAction(), "the person could not place tower A");
                    LightTowerBlockEntity first = room.tower();
                    LightTowerBlockEntity other = TowerRoom.stand(room.level(), room.cell(SECOND_TOWER_DX, 0, 0));
                    if (first == null || other == null) {
                        throw failure(helper, "two towers should stand");
                    }
                    first.useTuning(shortBurn);
                    other.useTuning(shortBurn);
                    expect(helper, room.useOnTower(new ItemStack(Items.COAL)).consumesAction(), "A refused a coal");
                    TowerRoom.reload(room.level(), other, saved -> saved.putFloat("litres", first.litres()));
                },
                room -> {
                    List<TranslatableContents> told = warnings(room.person());
                    if (told.stream().noneMatch(words -> words.getKey().endsWith(".out_many"))) {
                        return;
                    }
                    List<String> keys = told.stream()
                            .map(words -> words.getKey().replaceFirst(".*light_tower\\.", ""))
                            .toList();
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
                helper,
                roomX(10),
                room -> {
                    expect(helper, room.placeTower().consumesAction(), "the person could not place tower A");
                    LightTowerBlockEntity first = room.tower();
                    second[0] = TowerRoom.stand(room.level(), room.cell(SECOND_TOWER_DX, 0, 0));
                    if (first == null || second[0] == null) {
                        throw failure(helper, "two towers should stand");
                    }
                    first.useTuning(shortBurn);
                    Objects.requireNonNull(second[0]).useTuning(shortBurn);
                    expect(helper, room.useOnTower(new ItemStack(Items.COAL)).consumesAction(), "A refused a coal");
                },
                room -> {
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
                    List<String> keys = told.stream()
                            .map(words -> words.getKey().replaceFirst(".*light_tower\\.", ""))
                            .toList();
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
                roomX(11),
                room -> {
                    expect(helper, room.placeTower().consumesAction(), "the person could not place tower A");
                    LightTowerBlockEntity near = room.tower();
                    LightTowerBlockEntity far = TowerRoom.stand(room.level(), room.cell(30, 0, 0));
                    if (near == null || far == null) {
                        throw failure(helper, "two towers should stand");
                    }
                    // Both warn on the next tick: A is under its minute, B has less than a tick's fuel.
                    TowerRoom.reload(room.level(), near, saved -> saved.putFloat("litres", 0.1f));
                    TowerRoom.reload(room.level(), far, saved -> saved.putFloat("litres", 1.0E-6f));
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
                roomX(13),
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
                            LightTowerBlockEntity far = TowerRoom.stand(room.level(), room.cell(-35, 0, 0));
                            if (far == null) {
                                throw failure(helper, "no tower stood");
                            }
                            TowerRoom.reload(room.level(), far, saved -> saved.putFloat("litres", 0.1f));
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
                roomX(14),
                room -> {
                    SuitLimpet.settle(room.person().player());
                    tower[0] = TowerRoom.stand(room.level(), room.cell(0, 0, 0));
                    TowerRoom.reload(
                            room.level(), Objects.requireNonNull(tower[0]), saved -> saved.putFloat("litres", 0.1f));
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
                roomX(15),
                room -> {
                    back[0] = MockPlayers.join(helper, "tower-leaver");
                    back[0].teleportTo(room.level(), Vec3.atBottomCenterOf(room.cell(0, 0, 5)), 0f, 0f);
                    id[0] = back[0].player().getUUID();
                    LightTowerBlockEntity first = TowerRoom.stand(room.level(), room.cell(0, 0, 0));
                    TowerRoom.reload(
                            room.level(), Objects.requireNonNull(first), saved -> saved.putFloat("litres", 0.1f));
                },
                room -> {
                    if (leftAt[0] < 0) {
                        if (!warnings(back[0]).isEmpty()) {
                            back[0].leave();
                            back[0] = MockPlayers.join(helper, "tower-leaver", id[0]);
                            back[0].teleportTo(room.level(), Vec3.atBottomCenterOf(room.cell(0, 0, 5)), 0f, 0f);
                            LightTowerBlockEntity next = TowerRoom.stand(room.level(), room.cell(4, 0, 0));
                            TowerRoom.reload(
                                    room.level(),
                                    Objects.requireNonNull(next),
                                    saved -> saved.putFloat("litres", 0.1f));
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

    /**
     * Two towers whose lights overlap: when one goes dark, the glows the other's light covers stay, so the light that
     * still burns has no gap while its own pass comes round.
     */
    @GameTest(maxTicks = MAX_TICKS + FarChunks.AWAIT_BUDGET_TICKS)
    public void aTowerGoingDarkLeavesTheGlowsAnotherTowerCovers(GameTestHelper helper) {
        LightTowerTuning shortBurn = TowerRoom.withBurn(6f);
        List<BlockPos> covered = new ArrayList<>();
        int[] phase = {0};
        TowerRoom.start(
                helper,
                roomX(8),
                room -> {
                    expect(helper, room.placeTower().consumesAction(), "the person could not place tower A");
                    LightTowerBlockEntity first = room.tower();
                    if (first == null) {
                        throw failure(helper, "placing tower A left no tower");
                    }
                    first.useTuning(shortBurn);
                    expect(helper, room.useOnTower(new ItemStack(Items.COAL)).consumesAction(), "A refused a coal");
                    ServerLevel level = room.level();
                    BlockPos second = room.cell(SECOND_TOWER_DX, 0, 0);
                    LightTowerBlockEntity other = TowerRoom.stand(level, second);
                    if (other == null) {
                        throw failure(helper, "no tower B stood at %s", second.toShortString());
                    }
                    TowerRoom.reload(level, other, saved -> saved.putFloat("litres", TUNING.tankLitres()));
                },
                room -> {
                    LightTowerBlockEntity first = room.tower();
                    if (first == null) {
                        throw failure(helper, "tower A is gone");
                    }
                    ServerLevel level = room.level();
                    Vec3 secondLamp = Vec3.atCenterOf(room.cell(SECOND_TOWER_DX, 1, 0));
                    switch (phase[0]) {
                        case 0 -> {
                            if (!first.burning()) {
                                throw failure(helper, "tower A went dark before both had spread their light");
                            }
                            if (room.ticks() >= SURVEY_TICKS) {
                                for (BlockPos glow : first.glows()) {
                                    if (Vec3.atCenterOf(glow).distanceTo(secondLamp) <= TUNING.radius()) {
                                        covered.add(glow);
                                    }
                                }
                                expect(helper, !covered.isEmpty(), "none of A's glows lies in B's light");
                                phase[0] = 1;
                            }
                        }
                        case 1 -> {
                            if (first.burning() || !first.glows().isEmpty()) {
                                return;
                            }
                            for (BlockPos glow : covered) {
                                expect(
                                        helper,
                                        level.getBlockState(glow).is(LightTowerRegistry.TOWER_GLOW),
                                        "A going dark put out its glow at %s, which B's light covers",
                                        glow.toShortString());
                            }
                            level.removeBlock(room.cell(SECOND_TOWER_DX, 1, 0), false);
                            level.removeBlock(room.cell(SECOND_TOWER_DX, 0, 0), false);
                            helper.succeed();
                        }
                        default -> throw failure(helper, "no phase %d", phase[0]);
                    }
                });
    }

    /**
     * A tower never loads a chunk. One chunk is forced, which keeps two rings round it loaded and the third not. The
     * tower stands at the far edge of the first ring, where its blocks tick, and a tunnel runs east to the edge of the
     * second, where a lattice point's cube reaches into the third. After a whole pass, no chunk of the third ring has
     * been loaded.
     */
    @GameTest(maxTicks = MAX_TICKS + 400)
    public void aTowerNeverLoadsAChunkPastTheOnesThatAre(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos forced = new BlockPos(EDGE_CHUNK_X * 16 + 8, TowerRoom.FLOOR, EDGE_CHUNK_Z * 16 + 8);
        BlockPos footing = new BlockPos(EDGE_CHUNK_X * 16 + 31, TowerRoom.FLOOR, EDGE_CHUNK_Z * 16 + 8);
        int floor = footing.getY();
        RoomCarver.carve(
                level,
                footing.getX() - 3,
                EDGE_CHUNK_X * 16 + 45,
                floor - 3,
                floor - 1,
                footing.getZ() - 2,
                footing.getZ() + 2,
                Blocks.STONE);
        RoomCarver.carve(
                level,
                footing.getX() - 3,
                EDGE_CHUNK_X * 16 + 45,
                floor,
                floor + 4,
                footing.getZ() - 2,
                footing.getZ() + 2,
                Blocks.AIR);
        long[] lit = {-1};
        boolean[] ready = {false};
        FarChunks.Deadline unloaded = FarChunks.deadline();
        FarChunks.awaitEntityTicking(helper, level, forced, () -> ready[0] = true);
        TestTicks.each(helper, () -> {
            if (!ready[0]) {
                return;
            }
            if (lit[0] < 0) {
                // The carve loaded chunks of the third ring for a moment: wait until they have gone again.
                String early = outerRingUnloaded(level);
                unloaded.await(
                        helper,
                        level,
                        early == null,
                        () -> "chunk " + early + " of the third ring stayed loaded before the tower");
                if (early == null) {
                    lit[0] = light(helper, level, footing);
                }
                return;
            }
            String loaded = outerRingUnloaded(level);
            expect(helper, loaded == null, "the tower's pass loaded chunk %s, past the loaded rings", loaded);
            if (helper.getTick() - lit[0] >= SURVEY_TICKS) {
                LightTowerBlockEntity tower = (LightTowerBlockEntity) level.getBlockEntity(footing);
                expect(helper, tower != null && !tower.glows().isEmpty(), "the tower set no glow in the tunnel");
                level.removeBlock(footing.above(), false);
                level.removeBlock(footing, false);
                helper.succeed();
            }
        });
    }

    /** Stands a tower at {@code footing} with a full tank, by the blocks alone, and returns the tick it was lit. */
    private static long light(GameTestHelper helper, ServerLevel level, BlockPos footing) {
        LightTowerBlockEntity tower = TowerRoom.stand(level, footing);
        if (tower == null) {
            throw failure(helper, "no tower stood at %s", footing.toShortString());
        }
        TowerRoom.reload(level, tower, saved -> saved.putFloat("litres", TUNING.tankLitres()));
        return helper.getTick();
    }

    /** The first chunk three rings from the forced chunk that is loaded, as text, or null when none is. */
    private static @Nullable String outerRingUnloaded(ServerLevel level) {
        for (int dx = -OUTER_RING; dx <= OUTER_RING; dx++) {
            for (int dz = -OUTER_RING; dz <= OUTER_RING; dz++) {
                if ((Math.abs(dx) == OUTER_RING || Math.abs(dz) == OUTER_RING)
                        && level.getChunkSource().hasChunk(EDGE_CHUNK_X + dx, EDGE_CHUNK_Z + dz)) {
                    return (EDGE_CHUNK_X + dx) + ", " + (EDGE_CHUNK_Z + dz);
                }
            }
        }
        return null;
    }

    /**
     * What a tower costs the server: one full pass over its lattice, run in one call, and a pass where every glow is
     * already set.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aTowerCostsTheTickLittle(GameTestHelper helper) {
        TowerRoom.start(
                helper,
                roomX(6),
                room -> {
                    LightTowerBlockEntity tower = placeAndLight(helper, room);
                    int size = TowerLattice.of(TUNING).size();
                    LightTowerTuning wholePass = new LightTowerTuning(
                            TUNING.radius(),
                            TUNING.latticeSpacing(),
                            TUNING.glowLevel(),
                            size,
                            TUNING.glowRemovalsPerTick(),
                            TUNING.tankLitres(),
                            TUNING.secondsPerLitre(),
                            TUNING.lowWarningSeconds(),
                            TUNING.tellBlocks());
                    tower.useTuning(wholePass);
                    BlockPos pos = room.cell(0, 0, 0);
                    BlockState state = room.level().getBlockState(pos);
                    BlockEntityTicker<LightTowerBlockEntity> ticker =
                            state.getTicker(room.level(), LightTowerRegistry.LIGHT_TOWER_ENTITY);
                    if (ticker == null) {
                        throw failure(helper, "the tower has no ticker");
                    }
                    PassCost cost = PassCost.of(
                            () -> ticker.tick(room.level(), pos, state, tower),
                            () -> ticker.tick(room.level(), pos, room.level().getBlockState(pos), tower));
                    LOGGER.info(
                            "[light-tower] a pass over {} lattice points set {} glows in {} us of processor time; a pass"
                                    + " holding them took {} us; the shipped {} points a tick cost about {} us",
                            size,
                            tower.glows().size(),
                            cost.setting() / 1_000,
                            cost.holding() / 1_000,
                            TUNING.surveyPointsPerTick(),
                            String.format(Locale.ROOT, "%.1f", cost.perTickMicros()));
                    expect(helper, !tower.glows().isEmpty(), "the pass set no glow");
                    expect(
                            helper,
                            cost.cheap(),
                            "a shipped tick of the tower costs %.1f us, a fiftieth of a tick or more",
                            cost.perTickMicros());
                },
                room -> helper.succeed());
    }

    /** The limit above goes red for a pass that computes too long, and not for one that only waits as long. */
    @GameTest
    public void theCostLimitCountsWhatAPassComputes(GameTestHelper helper) {
        // Twice what a full pass may compute before the shipped points cost a millisecond.
        long tooLong = 2_000_000L * TowerLattice.of(TUNING).size() / TUNING.surveyPointsPerTick();
        PassCost computed = PassCost.of(() -> {}, () -> {
            long spent = 0;
            while (spent < tooLong) {
                spent += ProcessorTime.nanos(() -> {
                    for (int i = 0; i < 1_000; i++) {
                        Thread.onSpinWait();
                    }
                });
            }
        });
        expect(helper, !computed.cheap(), "a slow holding pass was judged cheap: %s", computed);
        // The same figure as the setting pass, with no second spin.
        expect(helper, !new PassCost(computed.holding(), 0).cheap(), "a slow setting pass was judged cheap");
        // A sleep keeps the thread off the processor, as a busy runner does.
        PassCost waited =
                PassCost.of(() -> Uninterruptibles.sleepUninterruptibly(tooLong, TimeUnit.NANOSECONDS), () -> {});
        expect(helper, waited.cheap(), "a pass that only waits was judged costly: %s", waited);
        helper.succeed();
    }

    /** The processor nanoseconds of the two passes, each over the whole lattice. */
    private record PassCost(long setting, long holding) {
        static PassCost of(Runnable settingPass, Runnable holdingPass) {
            return new PassCost(ProcessorTime.nanos(settingPass), ProcessorTime.nanos(holdingPass));
        }

        /** The slower pass, divided into the shipped points a tick. */
        double perTickMicros() {
            return (double) Math.max(setting, holding)
                    / TowerLattice.of(TUNING).size()
                    * TUNING.surveyPointsPerTick()
                    / 1_000;
        }

        /** A shipped tick of the tower must cost under a millisecond (a tick has 50). */
        boolean cheap() {
            return perTickMicros() < 1_000;
        }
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
