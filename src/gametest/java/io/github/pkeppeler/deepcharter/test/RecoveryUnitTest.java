package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryGrip;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryTuning;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.HullArm;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the Recovery units (#930): how one comes to a pod at the bottom of its own shaft, what its clamp
 * does and leaves alone, and what each of the crew can do about it. Each test has a block of stone with a shaft of its
 * own in a far chunk. What brings one is not built yet, so each test sends its own.
 */
public class RecoveryUnitTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(RecoveryUnitTest.class);
    private static final RecoveryTuning.Way WAY = RecoveryTuning.DEFAULT.way();
    private static final RecoveryTuning.Clamp CLAMP = RecoveryTuning.DEFAULT.clamp();

    /** The most ticks a test runs once its shaft stands: the way down, the hold and the way out, with a margin. */
    private static final int LONGEST = 1500;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + LONGEST + 100;
    private static final int SLOT_X = 61008;
    private static final int SLOT_STEP = 64;
    private static final int BED = TestLayers.worldY(TestLayers.SURFACE, 100);
    /** Rows of the shaft over the pod's floor. */
    private static final int ROWS = 56;
    /** Rows over the floor of a lid that leaves a long pocket under it, too short for a unit to have come by. */
    private static final int LID = 30;
    /** Ticks a pod takes to stand still on its floor before a unit is sent. */
    private static final int SETTLED = 20;
    /** Ticks a thing may come later than its tuning says: one for each side that ticks after the other. */
    private static final int SLACK = 5;

    /** One test's shaft, its pod and who is there. */
    private static final class Shaft {
        private final GameTestHelper helper;
        private final ServerLevel level;
        private final BlockPos low;
        private final int width;
        private final long builtAt;
        private PodEntity pod;
        private MockPlayer pilot;
        private CharterId charter;
        private Optional<RecoveryUnit> unit = Optional.empty();
        private float fuel;
        private float hull;
        private Vec3 stood = Vec3.ZERO;
        /** The tick of the shaft's life at which the unit was sent, clamped, and let go; -1 before. */
        private int sentAt = -1;

        private int clampedAt = -1;
        private int freeAt = -1;

        private Shaft(GameTestHelper helper, int slot, int width, EntityType<PodEntity> chassis, Block floor) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.width = width;
            this.low = new BlockPos(SLOT_X + slot * SLOT_STEP + 6, BED, SLOT_X + 6);
            this.builtAt = helper.getTick();
            for (BlockPos cell :
                    BlockPos.betweenClosed(low.offset(-2, -4, -2), low.offset(width + 1, ROWS - 1, width + 1))) {
                boolean open = cell.getY() >= low.getY() && inShaft(cell);
                BlockState state = open
                        ? Blocks.AIR.defaultBlockState()
                        : (cell.getY() == low.getY() - 1 ? floor : Blocks.STONE).defaultBlockState();
                // room-carver: a block of stone of its own in the overworld's air, not layer rock
                level.setBlock(cell, state, Block.UPDATE_CLIENTS);
            }
            pilot = person("RecoveryPilot" + slot, low.above(ROWS + 4));
            pod = TestEntities.create(chassis, level);
            pod.setPos(middle(0));
            level.addFreshEntity(pod);
            charter = TestCharters.found(helper, level.getServer(), pilot.player());
            PodComponents.register(pod, charter);
            expect(helper, pilot.player().startRiding(pod), "the pilot boards");
        }

        long account() {
            return Charters.readableFind(level.getServer(), charter)
                    .orElseThrow()
                    .account();
        }

        void pay(long dollars) {
            TestMoney.deposit(level.getServer(), charter, dollars);
        }

        private boolean inShaft(BlockPos cell) {
            int x = cell.getX() - low.getX();
            int z = cell.getZ() - low.getZ();
            return x >= 0 && x < width && z >= 0 && z < width;
        }

        Vec3 middle(int up) {
            return new Vec3(low.getX() + width / 2.0, low.getY() + up, low.getZ() + width / 2.0);
        }

        MockPlayer person(String name, BlockPos at) {
            MockPlayer person = MockPlayers.join(helper, name);
            person.player().setGameMode(GameType.SURVIVAL);
            person.teleportTo(level, Vec3.atBottomCenterOf(at), 0f, 0f);
            return person;
        }

        /** Someone on foot on the roof of the pod, within reach of what holds it. */
        MockPlayer onTheRoof(String name) {
            MockPlayer hand = person(name, low);
            hand.teleportTo(level, middle(0).add(0.5, pod.getBbHeight() + 0.1, 0.5), 0f, 0f);
            return hand;
        }

        void load(OreType ore, int count) {
            for (int i = 0; i < count; i++) {
                expect(helper, HoldLoads.add(pod, OreRegistry.stack(ore)), "the hold takes %s number %s", ore, i + 1);
            }
        }

        int ore(OreType ore) {
            return pod.cargo().count(ore);
        }

        int age() {
            return (int) (helper.getTick() - builtAt);
        }

        int held() {
            return clampedAt < 0 ? -1 : age() - clampedAt;
        }

        RecoveryUnit sent() {
            return unit.orElseThrow();
        }

        boolean told(MockPlayer person, String key) {
            return lines(person).anyMatch(key::equals);
        }

        private java.util.stream.Stream<String> lines(MockPlayer person) {
            return java.util.stream.Stream.concat(person.actionBarMessages().stream(), person.chatMessages().stream())
                    .map(Component::getContents)
                    .filter(TranslatableContents.class::isInstance)
                    .map(contents -> ((TranslatableContents) contents).getKey())
                    .map(key -> key.replace("creature.deepcharter.recovery_", ""));
        }

        List<ItemEntity> fallen() {
            return level.getEntitiesOfClass(ItemEntity.class, new AABB(low).inflate(6, ROWS + 8, 6));
        }

        /** What a clamp never touches. */
        void expectUnharmed() {
            expect(helper, pod.hull() == hull, "the hull went from %s to %s", hull, pod.hull());
        }

        private void tick() {
            if (age() == SETTLED) {
                stood = pod.position();
                hull = pod.hull();
                unit = RecoveryUnits.send(level, pod);
                sentAt = age();
            }
            if (unit.isEmpty()) {
                return;
            }
            boolean holds = RecoveryUnits.holds(pod);
            if (holds && clampedAt < 0) {
                clampedAt = age();
                fuel = pod.fuel();
                stood = pod.position();
            } else if (!holds && clampedAt >= 0 && freeAt < 0) {
                freeAt = age();
            }
            if (holds) {
                expect(
                        helper,
                        pod.position().distanceTo(stood) < 1e-6 && pod.fuel() == fuel,
                        "a held pod stands at %s with %s of fuel, not at %s with %s",
                        stood,
                        fuel,
                        pod.position(),
                        pod.fuel());
                expect(helper, RecoveryGrip.of(pod).isPresent(), "the clients are told of the clamp");
            } else {
                expect(helper, RecoveryGrip.of(pod).isEmpty(), "the clients are told that the pod is free");
            }
        }

        private void clear() {
            unit.ifPresent(RecoveryUnit::discard);
            fallen().forEach(ItemEntity::discard);
            if (pilot.isOnline()) {
                pilot.player().stopRiding();
            }
            pod.discard();
        }
    }

    /** Runs {@code step} every tick once the shaft stands, until it says that the test is over. */
    private static void run(
            GameTestHelper helper,
            int slot,
            int width,
            EntityType<PodEntity> chassis,
            Block floor,
            Consumer<Shaft> setUp,
            Predicate<Shaft> step) {
        Shaft[] made = {null};
        boolean[] over = {false};
        TestTicks.each(helper, () -> {
            Shaft shaft = made[0];
            if (shaft == null || over[0]) {
                return;
            }
            shaft.tick();
            if (step.test(shaft)) {
                over[0] = true;
                shaft.clear();
                helper.succeed();
                return;
            }
            expect(
                    helper,
                    shaft.age() < LONGEST,
                    "over by now: sent at %s, clamped at %s, free at %s",
                    shaft.sentAt,
                    shaft.clampedAt,
                    shaft.freeAt);
        });
        BlockPos chunk = new BlockPos(SLOT_X + slot * SLOT_STEP + 6, BED, SLOT_X + 6);
        FarChunks.awaitEntityTicking(helper, helper.getLevel(), chunk, () -> {
            made[0] = new Shaft(helper, slot, width, chassis, floor);
            setUp.accept(made[0]);
        });
    }

    private static void run(GameTestHelper helper, int slot, Consumer<Shaft> setUp, Predicate<Shaft> step) {
        run(helper, slot, 2, PodRegistry.POD, Blocks.STONE, setUp, step);
    }

    /**
     * Left alone, it is heard for twelve seconds before it clamps, comes down the shaft and not through the rock, has
     * its first ore ten seconds on, takes the cheapest six and leaves the dear one. Nothing goes from the hold until it
     * lets go, and the hull, the tank and the pod's place are as they were.
     */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void leftAloneItTakesTheCheapestSix(GameTestHelper helper) {
        int[] firstAt = {-1};
        run(
                helper,
                0,
                shaft -> {
                    shaft.load(OreType.GOLDIUM, 1);
                    shaft.load(OreType.IRONIUM, 5);
                    shaft.load(OreType.BRONZIUM, 1);
                },
                shaft -> {
                    if (shaft.sentAt < 0) {
                        return false;
                    }
                    RecoveryUnit unit = shaft.unit.orElseThrow(() -> new IllegalStateException("none was sent"));
                    if (!unit.isRemoved() && shaft.clampedAt < 0) {
                        expect(
                                helper,
                                shaft.inShaft(unit.blockPosition()) || unit.getY() >= shaft.low.getY() + ROWS,
                                "it comes through the rock at %s",
                                unit.position());
                    }
                    if (shaft.clampedAt >= 0 && shaft.freeAt < 0) {
                        int hose = RecoveryGrip.of(shaft.pod).orElseThrow().hose();
                        if (hose > 0 && firstAt[0] < 0) {
                            firstAt[0] = shaft.held();
                        }
                        expect(helper, shaft.pod.cargo().entries().size() == 7, "ore went before it let go");
                    }
                    if (shaft.freeAt < 0) {
                        return false;
                    }
                    int notice = shaft.clampedAt - shaft.sentAt;
                    int heldFor = shaft.freeAt - shaft.clampedAt;
                    LOGGER.info("[recovery] notice {} ticks, first ore after {}, held {}", notice, firstAt[0], heldFor);
                    expect(
                            helper,
                            notice >= WAY.noticeTicks() && notice <= WAY.noticeTicks() + 60,
                            "it clamps %s ticks after the chime",
                            notice);
                    expect(
                            helper,
                            Math.abs(firstAt[0] - CLAMP.firstOreTicks()) <= SLACK,
                            "the first ore goes after %s ticks",
                            firstAt[0]);
                    expect(helper, Math.abs(heldFor - CLAMP.holdTicks()) <= SLACK, "it holds for %s ticks", heldFor);
                    expect(
                            helper,
                            shaft.ore(OreType.GOLDIUM) == 1
                                    && shaft.pod.cargo().entries().size() == 1,
                            "it leaves the dearest and takes six, the hold has %s",
                            shaft.pod.cargo().entries());
                    shaft.expectUnharmed();
                    expect(helper, unit.isAlive(), "it leaves with it");
                    expect(helper, shaft.fallen().isEmpty(), "nothing falls out of it");
                    // The mock's lines reach it a tick after they are sent.
                    if (shaft.age() < shaft.freeAt + 3) {
                        return false;
                    }
                    expect(
                            helper,
                            shaft.told(shaft.pilot, "comes_pilot")
                                    && shaft.told(shaft.pilot, "first_pilot")
                                    && shaft.told(shaft.pilot, "receipt"),
                            "the pilot is told of it, how to answer it, and what it took: %s",
                            shaft.lines(shaft.pilot).toList());
                    return true;
                });
    }

    /**
     * A pilot alone who holds the drill key breaks it in six seconds, wherever the pod stands: no ore, no fuel and no
     * rock goes.
     */
    private static void theDrillBreaksIt(
            GameTestHelper helper, int slot, Input key, Block floor, Consumer<Shaft> setUp) {
        int[] ores = {0};
        run(
                helper,
                slot,
                2,
                PodRegistry.POD,
                floor,
                shaft -> {
                    setUp.accept(shaft);
                    ores[0] = shaft.pod.cargo().entries().size();
                },
                shaft -> {
                    if (shaft.clampedAt >= 0 && shaft.freeAt < 0) {
                        shaft.pilot.setInput(key);
                        expect(helper, !shaft.pod.drilling(), "the drill turns on the clamp, not on rock");
                        return false;
                    }
                    if (shaft.freeAt < 0) {
                        return false;
                    }
                    shaft.pilot.releaseInput();
                    int took = shaft.freeAt - shaft.clampedAt;
                    expect(helper, Math.abs(took - CLAMP.cutTicks()) <= SLACK, "cut after %s ticks", took);
                    expect(helper, shaft.sent().isRemoved(), "the drill breaks it");
                    expect(
                            helper,
                            shaft.pod.cargo().entries().size() == ores[0],
                            "all the ore is aboard, not %s of %s",
                            shaft.pod.cargo().entries().size(),
                            ores[0]);
                    expect(
                            helper,
                            shaft.level.getBlockState(shaft.low.below()).is(floor),
                            "the floor under the pod is as it was");
                    shaft.expectUnharmed();
                    return true;
                });
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theDrillBreaksItOverRock(GameTestHelper helper) {
        theDrillBreaksIt(helper, 1, SPRINT, Blocks.STONE, shaft -> shaft.load(OreType.IRONIUM, 2));
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theDrillBreaksItWithAFullHold(GameTestHelper helper) {
        theDrillBreaksIt(
                helper,
                2,
                SPRINT,
                Blocks.STONE,
                shaft -> shaft.load(OreType.IRONIUM, PodStats.of(shaft.pod).cargoSlots()));
    }

    /** Densestone, which no drill cuts: the pod could bore nothing here. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theDrillBreaksItOverRockItCannotCut(GameTestHelper helper) {
        theDrillBreaksIt(helper, 3, SPRINT, HazardBlocks.COMPANY_ROCK, shaft -> shaft.load(OreType.IRONIUM, 2));
    }

    /** Rock that asks for a better drill than the pod's. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theDrillBreaksItOverRockBeyondItsGrade(GameTestHelper helper) {
        theDrillBreaksIt(helper, 4, SPRINT, LayerBlocks.HORNFELS, shaft -> shaft.load(OreType.IRONIUM, 2));
    }

    /** The key that drills ahead, in a hollow with nothing ahead. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theDrillBreaksItWithNoRockAhead(GameTestHelper helper) {
        theDrillBreaksIt(helper, 5, FORWARD, Blocks.STONE, shaft -> {
            shaft.load(OreType.IRONIUM, 2);
            for (BlockPos cell : BlockPos.betweenClosed(shaft.low.offset(-1, 0, -1), shaft.low.offset(2, 3, 2))) {
                // room-carver: a hollow in this test's own block of stone
                shaft.level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        });
    }

    /** A hopper with no room for more spoil. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theDrillBreaksItWithAFullHopper(GameTestHelper helper) {
        theDrillBreaksIt(helper, 20, SPRINT, Blocks.STONE, shaft -> {
            shaft.load(OreType.IRONIUM, 2);
            shaft.pod.setAttached(
                    PodLining.STATE,
                    Versioned.of(LiningStocks.state(
                            PodLining.HOPPER_SLOTS * Item.DEFAULT_MAX_STACK_SIZE, 0, 0, false, false)));
        });
    }

    /** Letting go of the key keeps what is cut: two halves break it as one whole does. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theCutAddsUp(GameTestHelper helper) {
        int half = CLAMP.cutTicks() / 2;
        int pause = 40;
        run(helper, 6, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            int held = shaft.held();
            if (shaft.freeAt < 0) {
                boolean presses = held >= 0 && (held < half || held >= half + pause);
                shaft.pilot.setInput(presses ? SPRINT : Input.EMPTY);
                return false;
            }
            int took = shaft.freeAt - shaft.clampedAt;
            expect(helper, Math.abs(took - CLAMP.cutTicks() - pause) <= SLACK, "broken after %s ticks", took);
            return true;
        });
    }

    /** An operator's arm takes it off in a second, before any ore is in the hose; it is told which key. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theArmTakesItOff(GameTestHelper helper) {
        MockPlayer[] operator = {null};
        run(
                helper,
                7,
                4,
                PodRegistry.BADGER,
                Blocks.STONE,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 2);
                    operator[0] = shaft.person("RecoveryArm", shaft.low.above(ROWS + 4));
                    TestCharters.join(
                            helper, shaft.level.getServer(), shaft.charter, shaft.pilot.player(), operator[0].player());
                    expect(helper, operator[0].player().startRiding(shaft.pod), "the operator boards");
                    expect(
                            helper,
                            PodSeats.swap(shaft.pod, operator[0].player()) == PodSeats.Swap.TO_LAUNCHER,
                            "they take the operator's seat");
                },
                shaft -> {
                    if (shaft.held() == 10) {
                        expect(helper, HullArm.next(shaft.pod).isPresent(), "the arm has something to take");
                        HullArm.press(shaft.pod);
                    }
                    if (shaft.freeAt < 0) {
                        return false;
                    }
                    int took = shaft.freeAt - shaft.clampedAt - 10;
                    LOGGER.info("[recovery] the arm took it off after {} ticks", took);
                    expect(helper, took <= 40, "the arm takes %s ticks", took);
                    expect(helper, shaft.ore(OreType.IRONIUM) == 2, "all the ore is aboard");
                    expect(helper, shaft.sent().isAlive(), "the arm frees the pod, and it leaves whole");
                    return shaft.told(operator[0], "comes_operator") && shaft.told(operator[0], "clamps_operator");
                });
    }

    /** Off by the arm or by hand once an ore is in the hose, it leaves with that one. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aLateBlowLosesWhatIsInTheHose(GameTestHelper helper) {
        MockPlayer[] hand = {null};
        run(
                helper,
                8,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 2);
                    shaft.load(OreType.GOLDIUM, 1);
                },
                shaft -> {
                    if (shaft.held() == 1) {
                        hand[0] = shaft.onTheRoof("RecoveryHand");
                    }
                    if (shaft.freeAt < 0) {
                        if (shaft.held() > CLAMP.firstOreTicks() + 5 && shaft.held() % 5 == 0) {
                            hand[0].player().attack(shaft.sent());
                        }
                        return false;
                    }
                    expect(
                            helper,
                            shaft.ore(OreType.IRONIUM) == 1 && shaft.ore(OreType.GOLDIUM) == 1,
                            "it leaves with one of the cheap ores, the hold has %s",
                            shaft.pod.cargo().entries());
                    return shaft.told(hand[0], "blow")
                            && shaft.told(hand[0], "freed")
                            && shaft.told(hand[0], "receipt");
                });
    }

    /** A rider cannot strike it from the seat: only someone who got out can. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aRiderCannotStrikeIt(GameTestHelper helper) {
        run(helper, 9, shaft -> shaft.load(OreType.IRONIUM, 1), shaft -> {
            if (shaft.held() > 0 && shaft.held() < 40) {
                shaft.pilot.player().attack(shaft.sent());
                expect(helper, shaft.freeAt < 0, "a blow from the seat does nothing");
            }
            return shaft.held() >= 40;
        });
    }

    /**
     * Hopping out is no way out: with nobody aboard the siphon stands still, but it holds on for its whole time, and
     * then has nothing. Whoever gets back in finds it where it was.
     */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void hoppingOutOnlyStopsTheSiphon(GameTestHelper helper) {
        run(helper, 10, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            if (shaft.held() == 100) {
                shaft.pilot.player().stopRiding();
            }
            if (shaft.freeAt < 0) {
                if (shaft.held() > 101) {
                    RecoveryGrip grip = RecoveryGrip.of(shaft.pod).orElseThrow();
                    expect(helper, grip.hose() == 0 && grip.next() == 0, "the siphon stands still: %s", grip);
                }
                return false;
            }
            int heldFor = shaft.freeAt - shaft.clampedAt;
            expect(helper, Math.abs(heldFor - CLAMP.holdTicks()) <= SLACK, "it holds on for %s ticks", heldFor);
            expect(helper, shaft.ore(OreType.IRONIUM) == 2, "it had nothing in its hose");
            return true;
        });
    }

    /** When the last of the crew leaves the game it lets go, and takes nothing of what is in its hose. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aLogoutCostsNothing(GameTestHelper helper) {
        run(helper, 11, shaft -> shaft.load(OreType.IRONIUM, 3), shaft -> {
            if (shaft.held() == CLAMP.firstOreTicks() + 20) {
                expect(helper, RecoveryGrip.of(shaft.pod).orElseThrow().hose() == 1, "one ore is in the hose");
                shaft.pilot.leave();
            }
            if (shaft.freeAt < 0) {
                return false;
            }
            expect(helper, shaft.ore(OreType.IRONIUM) == 3, "all the ore is in the hold");
            return true;
        });
    }

    /** What is thrown out meanwhile it does not take: only what is left, and it says so. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void itTakesNoMoreThanIsLeft(GameTestHelper helper) {
        run(helper, 12, shaft -> shaft.load(OreType.IRONIUM, 5), shaft -> {
            if (shaft.held() == CLAMP.firstOreTicks() + 2 * CLAMP.oreTicks() + 20) {
                expect(helper, RecoveryGrip.of(shaft.pod).orElseThrow().hose() == 3, "three are in the hose");
                shaft.pod.cargo().take(shaft.pod, HoldReason.DUMPED, OreType.IRONIUM, 4);
            }
            if (shaft.freeAt < 0) {
                return false;
            }
            expect(helper, shaft.ore(OreType.IRONIUM) == 0, "it took the one that was left");
            return shaft.told(shaft.pilot, "less") && shaft.told(shaft.pilot, "receipt");
        });
    }

    /** No unit comes where no open way leads: a lid of rock, or a light tower's light over the shaft. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void noneComesToAPodThatIsShutIn(GameTestHelper helper) {
        run(helper, 13, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            if (shaft.age() < SETTLED) {
                return false;
            }
            shaft.sent().discard();
            for (int x = 0; x < 2; x++) {
                for (int z = 0; z < 2; z++) {
                    // room-carver: a lid in this test's own shaft
                    shaft.level.setBlock(
                            shaft.low.offset(x, LID, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            expect(helper, RecoveryUnits.refusal(shaft.level, shaft.pod).isEmpty(), "nothing but the lid keeps it");
            expect(helper, RecoveryUnits.send(shaft.level, shaft.pod).isEmpty(), "none comes through a lid");
            // room-carver: the lid comes off this test's own shaft
            shaft.level.setBlock(shaft.low.above(LID), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            BlockPos lamp = shaft.low.above(24);
            DrawSources.lightTower(
                    shaft.level, lamp, shaft.level.getBlockState(lamp).getBlock(), Vec3.atCenterOf(lamp), 10);
            boolean lit = RecoveryUnits.send(shaft.level, shaft.pod).isEmpty();
            DrawSources.darkTower(shaft.level, lamp);
            expect(helper, lit, "none comes through a tower's light");
            Optional<RecoveryUnit> open = RecoveryUnits.send(shaft.level, shaft.pod);
            expect(helper, open.isPresent(), "with a hole in the lid and no light one comes");
            open.ifPresent(RecoveryUnit::discard);
            return true;
        });
    }

    /** None comes to a pod that tows, is towed, or has another crew's pod under it: it would hold them too. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void noneComesWhereItWouldHoldOthers(GameTestHelper helper) {
        run(helper, 14, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            if (shaft.age() < SETTLED) {
                return false;
            }
            shaft.sent().discard();
            expect(helper, RecoveryUnits.refusal(shaft.level, shaft.pod).isEmpty(), "one may come to it alone");
            PodEntity other = TestEntities.create(PodRegistry.POD, shaft.level);
            PodComponents.register(other, shaft.charter);
            other.setPos(shaft.middle(WAY.crewBelow() - 2));
            shaft.level.addFreshEntity(other);
            other.cargo().tryAdd(other, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            MockPlayer second = shaft.person("RecoverySecond", shaft.low.above(ROWS + 4));
            TestCharters.join(helper, shaft.level.getServer(), shaft.charter, shaft.pilot.player(), second.player());
            expect(helper, second.player().startRiding(other), "a second pilot boards");
            expect(
                    helper,
                    RecoveryUnits.refusal(shaft.level, other).equals(Optional.of(RecoveryUnits.Refusal.OVER_A_CREW)),
                    "none comes to the upper of two crews in a shaft");
            expect(helper, RecoveryUnits.refusal(shaft.level, shaft.pod).isEmpty(), "one may come to the lower");
            other.setPos(shaft.middle(WAY.crewBelow() + 4));
            expect(helper, RecoveryUnits.refusal(shaft.level, other).isEmpty(), "farther up one may come to both");
            other.setPos(shaft.middle(5));
            PodTowing.attach(shaft.pod, other);
            boolean tows = RecoveryUnits.refusal(shaft.level, shaft.pod).equals(Optional.of(RecoveryUnits.Refusal.TOW));
            boolean towed = RecoveryUnits.refusal(shaft.level, other).equals(Optional.of(RecoveryUnits.Refusal.TOW));
            PodTowing.detach(other);
            second.player().stopRiding();
            other.discard();
            expect(helper, tows && towed, "none comes to a pod on a cable, at either end");
            return true;
        });
    }

    /** A pod that takes off is trailed and never clamped; the unit does not stop it on its way up, and gives up. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aPodThatFliesIsNeverClamped(GameTestHelper helper) {
        double[] highest = {0};
        run(helper, 15, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            int since = shaft.sentAt < 0 ? 0 : shaft.age() - shaft.sentAt;
            if (since > WAY.noticeTicks() / 2) {
                // Up the shaft, past the unit, and there it hovers.
                shaft.pilot.setInput(shaft.pod.getY() < shaft.low.getY() + ROWS + 6 ? JUMP : Input.EMPTY);
                highest[0] = Math.max(highest[0], shaft.pod.getY());
            }
            expect(helper, shaft.clampedAt < 0, "it clamps a pod in the air");
            if (!shaft.told(shaft.pilot, "gives_up")) {
                return false;
            }
            expect(helper, highest[0] > shaft.low.getY() + ROWS, "the pod flew out past it, to %s", highest[0]);
            expect(helper, shaft.ore(OreType.IRONIUM) == 2, "all the ore is aboard");
            return true;
        });
    }

    /** One that hangs still in the air is reached and not clamped, however long it waits by it; once it lands it is. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aPodInTheAirIsNotClampedUntilItLands(GameTestHelper helper) {
        int up = 6;
        boolean[] reached = {false};
        run(
                helper,
                21,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 2);
                    shaft.pod.setNoGravity(true);
                    shaft.pod.setPos(shaft.middle(up));
                },
                shaft -> {
                    if (shaft.sentAt < 0) {
                        return false;
                    }
                    int since = shaft.age() - shaft.sentAt;
                    if (since < WAY.noticeTicks() + 100) {
                        reached[0] |= shaft.sent().distanceTo(shaft.pod) < 4;
                        expect(helper, shaft.clampedAt < 0, "it clamps a pod that hangs in the air");
                        return false;
                    }
                    expect(helper, reached[0], "it came to the pod");
                    shaft.pod.setNoGravity(false);
                    return shaft.clampedAt >= 0 && shaft.pod.onGround();
                });
    }

    /** A blast by it breaks it on the hull and on its way, and all the ore stays aboard. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aBlastBreaksIt(GameTestHelper helper) {
        run(helper, 16, shaft -> shaft.load(OreType.IRONIUM, 3), shaft -> {
            if (shaft.held() == CLAMP.firstOreTicks() + 20) {
                blast(shaft, shaft.sent().position());
                expect(helper, shaft.sent().isRemoved(), "the blast breaks it");
            }
            if (shaft.freeAt < 0) {
                return false;
            }
            expect(helper, shaft.ore(OreType.IRONIUM) == 3, "what was in its hose is in the hold");
            RecoveryUnit next = RecoveryUnits.send(shaft.level, shaft.pod).orElseThrow();
            blast(shaft, next.position().add(5, 0, 5));
            expect(helper, !next.isRemoved(), "a blast five blocks off misses it");
            blast(shaft, next.position());
            expect(helper, next.isRemoved(), "a blast breaks one on its way");
            return true;
        });
    }

    private static void blast(Shaft shaft, Vec3 at) {
        PodCharge.BLASTED.invoker().onBlasted(shaft.level, AABB.ofSize(at, 1, 1, 1), false);
    }

    /** Broken on its way out near the pod, it gives back what it took: into the hold while that has room. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void brokenNearThePodItGivesTheOreBack(GameTestHelper helper) {
        run(helper, 17, shaft -> shaft.load(OreType.IRONIUM, 3), shaft -> {
            if (shaft.freeAt < 0) {
                return false;
            }
            if (shaft.age() == shaft.freeAt) {
                expect(helper, shaft.ore(OreType.IRONIUM) == 0, "it left with all three");
                // Two slots are free: the third ore has no room.
                shaft.load(OreType.GOLDIUM, PodStats.of(shaft.pod).cargoSlots() - 2);
                blast(shaft, shaft.sent().position());
            }
            expect(helper, shaft.ore(OreType.IRONIUM) == 2, "two are back in the hold");
            expect(helper, shaft.fallen().size() == 1, "the third falls, there are %s", shaft.fallen());
            return shaft.told(shaft.pilot, "spilled");
        });
    }

    /** Farther off than that the ore falls where it breaks. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void brokenFarOffTheOreFalls(GameTestHelper helper) {
        run(helper, 18, shaft -> shaft.load(OreType.IRONIUM, 1), shaft -> {
            if (shaft.freeAt < 0) {
                return false;
            }
            RecoveryUnit unit = shaft.sent();
            if (unit.isRemoved()) {
                expect(helper, shaft.ore(OreType.IRONIUM) == 0, "none is in the hold");
                expect(helper, shaft.fallen().size() == 1, "it lies on the ground: %s", shaft.fallen());
                return true;
            }
            if (unit.distanceTo(shaft.pod) > CLAMP.wonBackBlocks() + 1) {
                blast(shaft, unit.position());
            }
            return false;
        });
    }

    /** What a visit costs a charter with {@code before} dollars, and what its receipt says. */
    private static void theFeeIs(GameTestHelper helper, int slot, long before, long fee) {
        run(
                helper,
                slot,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 1);
                    if (before > 0) {
                        shaft.pay(before);
                    }
                },
                shaft -> {
                    if (shaft.freeAt < 0) {
                        expect(helper, shaft.account() == before, "nothing is billed before it lets go");
                        return false;
                    }
                    expect(helper, shaft.account() == before - fee, "the account has $%s", shaft.account());
                    expect(
                            helper,
                            Charters.readableFind(shaft.level.getServer(), shaft.charter)
                                            .orElseThrow()
                                            .debt()
                                    == 0,
                            "a fee is never owed");
                    return shaft.pilot.chatMessages().stream()
                            .map(Component::getContents)
                            .anyMatch(line -> line instanceof TranslatableContents receipt
                                    && receipt.getKey().equals("creature.deepcharter.recovery_receipt")
                                    && receipt.getArgs()[2].equals(Money.format(fee)));
                });
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aVisitIsBilled(GameTestHelper helper) {
        long fee = RecoveryTuning.DEFAULT.feeDollars();
        theFeeIs(helper, 22, fee + 500, fee);
    }

    /** An account with less pays what it has, and the receipt names that. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aShortAccountPaysWhatItHas(GameTestHelper helper) {
        theFeeIs(helper, 23, 200, 200);
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void anEmptyAccountPaysNothing(GameTestHelper helper) {
        theFeeIs(helper, 24, 0, 0);
    }

    /** What is broken off a hull has recovered nothing, so nothing is billed; and none comes to a pod on no charter. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aVisitThatTookNothingIsFree(GameTestHelper helper) {
        run(
                helper,
                25,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 1);
                    shaft.pay(5000);
                },
                shaft -> {
                    if (shaft.held() == 20) {
                        blast(shaft, shaft.sent().position());
                    }
                    if (shaft.freeAt < 0) {
                        return false;
                    }
                    expect(helper, shaft.account() == 5000, "the account has $%s", shaft.account());
                    shaft.pod.removeAttached(PodComponents.STATE);
                    expect(
                            helper,
                            RecoveryUnits.refusal(shaft.level, shaft.pod)
                                    .equals(Optional.of(RecoveryUnits.Refusal.NO_CHARTER)),
                            "none comes to a pod on no charter");
                    return true;
                });
    }

    /** A lid laid over the pod while one is on its way stops it: it goes through nothing, and gives up. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aLidLaidMeanwhileStopsIt(GameTestHelper helper) {
        run(helper, 26, shaft -> shaft.load(OreType.IRONIUM, 1), shaft -> {
            if (shaft.sentAt >= 0 && shaft.age() == shaft.sentAt + 60) {
                for (BlockPos cell : BlockPos.betweenClosed(shaft.low.above(8), shaft.low.offset(1, 8, 1))) {
                    // room-carver: a lid in this test's own shaft
                    shaft.level.setBlock(cell, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            expect(helper, shaft.clampedAt < 0, "it came through the lid");
            if (shaft.sentAt >= 0) {
                expect(helper, shaft.sent().getY() >= shaft.low.getY() + 9, "it is under the lid");
            }
            return shaft.told(shaft.pilot, "gives_up") && shaft.ore(OreType.IRONIUM) == 1;
        });
    }

    /** One that is gone for any reason leaves its pod free, and one that got away leaves nothing behind. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aPodIsFreeOnceItsUnitIsGone(GameTestHelper helper) {
        run(helper, 19, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            if (shaft.held() == 30) {
                shaft.sent().discard();
                expect(helper, !RecoveryUnits.holds(shaft.pod), "the pod is free at once");
                expect(helper, RecoveryGrip.of(shaft.pod).isEmpty(), "and its crew's gauges say so");
                expect(helper, shaft.ore(OreType.IRONIUM) == 2, "with all its ore");
                expect(
                        helper,
                        shaft.level
                                .getEntities(
                                        CreatureRegistry.RECOVERY_UNIT,
                                        new AABB(shaft.low).inflate(8, 80, 8),
                                        u -> true)
                                .isEmpty(),
                        "no other is there");
                return true;
            }
            return false;
        });
    }
}
