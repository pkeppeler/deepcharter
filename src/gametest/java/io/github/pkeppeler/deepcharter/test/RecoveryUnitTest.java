package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.BACK;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD_SPRINT;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.LEFT;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import com.google.gson.JsonObject;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.HeldFlag;
import io.github.pkeppeler.deepcharter.creature.PlayerHolds;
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
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodHolds;
import io.github.pkeppeler.deepcharter.pod.PodLavaWatch;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodSprint;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTroubles;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalParts;
import io.github.pkeppeler.deepcharter.test.mixin.CheckpointSitesAccess;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.LauncherScene;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.PlayLogLines;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.util.Mth;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the Recovery units (#930): how one comes to a pod at the bottom of its own shaft, what its clamp
 * does and leaves alone, and what each of the crew can do about it. Each test has a block of stone with a shaft of its
 * own in a far chunk. Each test sends its own.
 */
public class RecoveryUnitTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(RecoveryUnitTest.class);
    private static final RecoveryTuning.Way WAY = RecoveryTuning.DEFAULT.way();
    private static final RecoveryTuning.Clamp CLAMP = RecoveryTuning.DEFAULT.clamp();

    /** The most ticks a test runs once its shaft stands: the way down, the hold and the way out, with a margin. */
    private static final int LONGEST = 2400;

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

    /** The pods that a grip of these tests' own has hold of. */
    private static final Set<PodEntity> GRABBED = Collections.newSetFromMap(new WeakHashMap<>());

    /** The pods that are in a trouble of these tests' own. */
    private static final Set<PodEntity> TROUBLED = Collections.newSetFromMap(new WeakHashMap<>());

    static {
        PodHolds.register("a test", GRABBED::contains);
        PodTroubles.register(TROUBLED::contains);
    }

    /** One test's shaft, its pod and who is there. */
    private static final class Shaft {
        private final GameTestHelper helper;
        private final ServerLevel level;
        private final BlockPos low;
        private final int width;
        private final long builtAt;
        private final List<PodEntity> others = new ArrayList<>();
        private final List<BlockPos> lamps = new ArrayList<>();
        private PodEntity pod;
        private MockPlayer pilot;
        private CharterId charter;
        private Optional<RecoveryUnit> unit = Optional.empty();
        private float fuel;
        private float hull;
        private Vec3 stood = Vec3.ZERO;
        private float faced;
        /** The tick of the shaft's life at which the unit was sent, clamped, and let go; -1 before. */
        private int sentAt = -1;

        private int clampedAt = -1;
        private int freeAt = -1;
        /** Ticks in a row in which the flag of a hold was not what holds. */
        private int flagBehind;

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

        /** The pilot joins again with the pod that was saved with them. */
        void comeBack() {
            var profile = pilot.player().getGameProfile();
            CompoundTag saved = level.getServer()
                    .getPlayerList()
                    .loadPlayerData(new NameAndId(profile))
                    .orElseThrow()
                    .getCompoundOrEmpty("RootVehicle")
                    .getCompoundOrEmpty("Entity");
            pod = (PodEntity) EntityType.create(
                            PodRegistry.POD,
                            TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved),
                            level,
                            EntitySpawnReason.LOAD)
                    .orElseThrow();
            level.addFreshEntity(pod);
            pilot = MockPlayers.join(helper, profile.name(), profile.id());
            expect(helper, pilot.player().startRiding(pod), "the pilot is back in the seat");
        }

        /** A pod of another crew, its feet {@code up} rows over this one's floor, in a hollow of its own there. */
        PodEntity otherCrew(int up) {
            for (BlockPos cell : BlockPos.betweenClosed(low.above(up), low.offset(width - 1, up + 2, width - 1))) {
                // room-carver: a hollow in this test's own block of stone
                level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            PodEntity other = TestEntities.create(PodRegistry.POD, level);
            other.setNoGravity(true);
            other.setPos(middle(up));
            level.addFreshEntity(other);
            MockPlayer second = person("RecoveryOther", low.above(ROWS + 4));
            expect(helper, second.player().startRiding(other), "the other pilot boards");
            others.add(other);
            return other;
        }

        /** A pod with nobody aboard, for the end of a cable. */
        PodEntity spare() {
            PodEntity spare = TestEntities.create(PodRegistry.POD, level);
            PodComponents.register(spare, charter);
            spare.setNoGravity(true);
            spare.setPos(middle(5));
            level.addFreshEntity(spare);
            others.add(spare);
            return spare;
        }

        /** A light tower's light round the place {@code up} rows over the floor. */
        void light(int up, double radius) {
            BlockPos at = low.above(up);
            lamps.add(at);
            DrawSources.lightTower(level, at, level.getBlockState(at).getBlock(), Vec3.atCenterOf(at), radius);
        }

        void dark() {
            lamps.forEach(at -> DrawSources.darkTower(level, at));
            lamps.clear();
        }

        void lid(int up) {
            for (BlockPos cell : BlockPos.betweenClosed(low.above(up), low.offset(width - 1, up, width - 1))) {
                // room-carver: a lid in this test's own shaft
                level.setBlock(cell, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }

        List<ItemEntity> fallen() {
            return level.getEntitiesOfClass(ItemEntity.class, new AABB(low).inflate(6, ROWS + 8, 6));
        }

        /** What a clamp never touches. */
        void expectUnharmed() {
            expect(helper, pod.hull() == hull, "the hull went from %s to %s", hull, pod.hull());
        }

        /**
         * The client is told of every hold and of its end, a tick or two behind: what waits there for the end of one
         * goes by that ({@code TransmissionWait}).
         */
        private void flagFollows(MockPlayer person) {
            ServerPlayer player = person.player();
            boolean online = level.getServer().getPlayerList().getPlayer(player.getUUID()) == player;
            boolean same = !online || HeldFlag.on(player) == PlayerHolds.any(player);
            flagBehind = same ? 0 : flagBehind + 1;
            expect(helper, flagBehind <= 2, "the flag of a hold is %s", HeldFlag.on(player));
        }

        private void tick() {
            flagFollows(pilot);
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
                faced = pod.getYRot();
            } else if (!holds && clampedAt >= 0 && freeAt < 0) {
                freeAt = age();
            }
            RecoveryUnit.Act act = unit.get().act();
            boolean onIt = act == RecoveryUnit.Act.GRIPS || act == RecoveryUnit.Act.DRINKS;
            if (!unit.get().isRemoved()) {
                expect(helper, onIt == holds, "it %s with a hold of %s", act, holds);
                expect(
                        helper,
                        !holds || unit.get().held() == pod,
                        "it holds %s",
                        unit.get().held());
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
                expect(helper, pod.getYRot() == faced, "a held pod faces %s, not %s", faced, pod.getYRot());
                expect(helper, RecoveryGrip.of(pod).isPresent(), "the clients are told of the clamp");
                if (pilot.player().getVehicle() == pod) {
                    expect(helper, PlayerHolds.any(pilot.player()), "the clamp holds its pilot");
                }
            } else if (clampedAt < 0) {
                // One on its way holds nobody: a message may open then.
                expect(helper, !PlayerHolds.any(pilot.player()), "one that comes holds the pilot already");
            } else if (pod.tickCount > 0) {
                // A pod sent to another level is a new one, which clears the grip in its first tick there.
                expect(helper, RecoveryGrip.of(pod).isEmpty(), "the clients are told that the pod is free");
            }
        }

        private void clear() {
            unit.ifPresent(RecoveryUnit::discard);
            dark();
            others.forEach(PodTowing::detach);
            others.forEach(Entity::ejectPassengers);
            others.forEach(Entity::discard);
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
                    expect(
                            helper,
                            unit.isAlive() == (shaft.age() < shaft.freeAt + WAY.leaveTicks()),
                            "it leaves with it and is away in ten seconds");
                    expect(helper, shaft.fallen().isEmpty(), "nothing falls out of it");
                    // The mock's lines reach it a tick after they are sent.
                    if (shaft.age() < shaft.freeAt + WAY.leaveTicks() + 3) {
                        return false;
                    }
                    expect(
                            helper,
                            shaft.told(shaft.pilot, "comes_pilot")
                                    && shaft.told(shaft.pilot, "first_pilot")
                                    && shaft.told(shaft.pilot, "takes")
                                    && shaft.told(shaft.pilot, "receipt_none"),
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

    /** Layer 6's hot rock, of which each slab costs hull: the cut is of the clamp and takes no slab. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theDrillBreaksItOverHotRock(GameTestHelper helper) {
        theDrillBreaksIt(helper, 86, SPRINT, LayerBlocks.SCORIA, shaft -> shaft.load(OreType.IRONIUM, 2));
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
                    shaft.pay(5000);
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
                    if (shaft.age() > shaft.freeAt) {
                        expect(helper, shaft.account() == 5000, "it took nothing and bills nothing");
                        return shaft.sent().isRemoved();
                    }
                    int took = shaft.freeAt - shaft.clampedAt - 10;
                    LOGGER.info("[recovery] the arm took it off after {} ticks", took);
                    expect(helper, took <= 40, "the arm takes %s ticks", took);
                    expect(helper, shaft.ore(OreType.IRONIUM) == 2, "all the ore is aboard");
                    expect(helper, shaft.sent().isAlive(), "the arm frees the pod, and it leaves whole");
                    expect(
                            helper,
                            shaft.told(operator[0], "comes_operator") && shaft.told(operator[0], "clamps_operator"),
                            "the operator is told");
                    return false;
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
                            && shaft.told(hand[0], "receipt_none");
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

    /**
     * The last of the crew takes the pod out of the game with them: when they come back nothing holds it, and the
     * ore is whole.
     */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aLogoutCostsNothing(GameTestHelper helper) {
        run(helper, 11, shaft -> shaft.load(OreType.IRONIUM, 3), shaft -> {
            if (shaft.held() == CLAMP.firstOreTicks() + 20) {
                expect(helper, RecoveryGrip.of(shaft.pod).orElseThrow().hose() == 1, "one ore is in the hose");
                shaft.pilot.leave();
            }
            if (shaft.freeAt < 0 || shaft.age() < shaft.freeAt + 5) {
                return false;
            }
            expect(helper, shaft.pod.isRemoved(), "the pod left with its pilot");
            shaft.comeBack();
            expect(helper, !RecoveryUnits.holds(shaft.pod), "nothing holds it");
            expect(helper, RecoveryGrip.of(shaft.pod).isEmpty(), "and no gauge says that something does");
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
            return shaft.told(shaft.pilot, "less") && shaft.told(shaft.pilot, "receipt_none");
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
        run(
                helper,
                16,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 3);
                    shaft.pay(5000);
                },
                shaft -> {
                    if (shaft.held() == CLAMP.firstOreTicks() + 20) {
                        blast(shaft, shaft.sent().position());
                        expect(helper, shaft.sent().isRemoved(), "the blast breaks it");
                    }
                    if (shaft.freeAt < 0) {
                        return false;
                    }
                    expect(helper, shaft.ore(OreType.IRONIUM) == 3, "what was in its hose is in the hold");
                    expect(helper, shaft.account() == 5000, "so nothing is billed");
                    RecoveryUnit next =
                            RecoveryUnits.send(shaft.level, shaft.pod).orElseThrow();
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
        run(
                helper,
                17,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 3);
                    shaft.pay(5000);
                },
                shaft -> {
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
                    // The pilot may pick it up from the seat, as anybody does what lies by them.
                    int carried = shaft.pilot
                            .player()
                            .getInventory()
                            .countItem(OreRegistry.stack(OreType.IRONIUM).getItem());
                    expect(
                            helper,
                            shaft.fallen().size() + carried == 1,
                            "the third falls, there are %s and the pilot has %s",
                            shaft.fallen(),
                            carried);
                    expect(helper, shaft.account() == 5000, "ore that is won back is not billed");
                    return shaft.told(shaft.pilot, "spilled") && shaft.age() > shaft.freeAt + WAY.leaveTicks() + 5;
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
        long[] logged = {0};
        String key = "creature.deepcharter.recovery_receipt"
                + (fee == 0 ? "_none" : fee < RecoveryTuning.DEFAULT.feeDollars() ? "_all" : "");
        run(
                helper,
                slot,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 1);
                    if (before > 0) {
                        shaft.pay(before);
                    }
                    logged[0] = PlayLogLines.end(shaft.level.getServer());
                },
                shaft -> {
                    if (shaft.freeAt < 0 || !shaft.sent().isRemoved()) {
                        expect(helper, shaft.account() == before, "nothing is billed before it has got away");
                        return false;
                    }
                    List<JsonObject> lines = PlayLogLines.after(shaft.level.getServer(), logged[0]).stream()
                            .filter(line -> line.toString().contains("\"entry\":\"recovery/fee\"")
                                    && line.get("account_change").getAsLong() == -fee
                                    && line.get("account").getAsLong() == before - fee)
                            .toList();
                    expect(helper, lines.size() == (fee > 0 ? 1 : 0), "the play log has it once: %s", lines);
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
                                    && receipt.getKey().equals(key)
                                    && receipt.getArgs()[2].equals(Money.format(fee)));
                });
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aVisitIsBilled(GameTestHelper helper) {
        long fee = RecoveryTuning.DEFAULT.feeDollars();
        theFeeIs(helper, 22, fee + 517, fee);
    }

    /** An account with less pays what it has, and the receipt names that. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aShortAccountPaysWhatItHas(GameTestHelper helper) {
        theFeeIs(helper, 23, 203, 203);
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
                        expect(helper, HeldFlag.on(shaft.pilot.player()), "messages do not wait for a clamp");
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
                shaft.lid(8);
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

    /** The keys that steer and drive a pod do nothing to one that is held: it faces and stands as it was clamped. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aHeldPodDoesNotSteer(GameTestHelper helper) {
        run(helper, 27, 6, PodRegistry.POD, Blocks.STONE, shaft -> shaft.load(OreType.IRONIUM, 1), shaft -> {
            int held = shaft.held();
            shaft.pilot.setInput(held < 0 ? Input.EMPTY : held < 40 ? LEFT : held < 80 ? BACK : FORWARD_SPRINT);
            expect(helper, !PodSprint.boosting(shaft.pod), "a held pod sprints");
            return held == 110;
        });
    }

    /** Each reason that keeps one away, read off a pod to which one may come but for that. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void eachRefusalKeepsOneAway(GameTestHelper helper) {
        run(helper, 28, shaft -> shaft.load(OreType.IRONIUM, 1), shaft -> {
            if (shaft.age() < SETTLED) {
                return false;
            }
            PodEntity pod = shaft.pod;
            refused(shaft, RecoveryUnits.Refusal.TAKEN);
            shaft.sent().discard();
            mayCome(shaft);

            shaft.pilot.player().setGameMode(GameType.CREATIVE);
            refused(shaft, RecoveryUnits.Refusal.NOBODY);
            shaft.pilot.player().setGameMode(GameType.SURVIVAL);
            shaft.pilot.player().stopRiding();
            refused(shaft, RecoveryUnits.Refusal.NOBODY);
            shaft.pilot.player().startRiding(pod, true, false);
            mayCome(shaft);

            pod.setStranded(true);
            refused(shaft, RecoveryUnits.Refusal.NO_POWER);
            pod.setStranded(false);
            mayCome(shaft);

            shaft.light(1, 4);
            refused(shaft, RecoveryUnits.Refusal.LIGHT);
            shaft.dark();
            mayCome(shaft);

            GRABBED.add(pod);
            refused(shaft, RecoveryUnits.Refusal.HELD);
            GRABBED.remove(pod);
            mayCome(shaft);

            pod.cargo().take(pod, HoldReason.DUMPED, OreType.IRONIUM, 1);
            refused(shaft, RecoveryUnits.Refusal.NO_ORE);
            shaft.load(OreType.IRONIUM, 1);
            mayCome(shaft);

            pod.setHull(0);
            refused(shaft, RecoveryUnits.Refusal.WRECK);
            return true;
        });
    }

    private static void refused(Shaft shaft, RecoveryUnits.Refusal why) {
        Optional<RecoveryUnits.Refusal> found = RecoveryUnits.refusal(shaft.level, shaft.pod);
        expect(shaft.helper, found.equals(Optional.of(why)), "it should be %s, it is %s", why, found);
        expect(shaft.helper, RecoveryUnits.send(shaft.level, shaft.pod).isEmpty(), "none is sent: %s", why);
    }

    private static void mayCome(Shaft shaft) {
        Optional<RecoveryUnits.Refusal> found = RecoveryUnits.refusal(shaft.level, shaft.pod);
        expect(shaft.helper, found.isEmpty(), "one may come, but %s", found);
    }

    /** What changes while one is on its way counts as it arrives: it never clamps, takes nothing and goes. */
    private static void neverClamps(GameTestHelper helper, int slot, Consumer<Shaft> change) {
        boolean[] near = {false};
        run(helper, slot, shaft -> shaft.load(OreType.IRONIUM, 3), shaft -> {
            if (shaft.sentAt < 0) {
                return false;
            }
            if (shaft.age() == shaft.sentAt + 60) {
                change.accept(shaft);
            }
            expect(helper, shaft.clampedAt < 0, "it clamps a pod that it may not hold");
            near[0] |= shaft.sent().distanceTo(shaft.pod) < 4;
            if (!shaft.sent().isRemoved()) {
                return false;
            }
            expect(helper, near[0], "it came as far as the pod");
            expect(helper, shaft.fallen().isEmpty(), "it carried nothing");
            return true;
        });
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void anEmptiedPodIsNotClamped(GameTestHelper helper) {
        neverClamps(helper, 29, shaft -> shaft.pilot.player().stopRiding());
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void anEmptiedHoldIsNotClamped(GameTestHelper helper) {
        neverClamps(helper, 30, shaft -> shaft.pod.cargo().take(shaft.pod, HoldReason.DUMPED, OreType.IRONIUM, 3));
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aCreativePilotIsNotClamped(GameTestHelper helper) {
        neverClamps(helper, 31, shaft -> shaft.pilot.player().setGameMode(GameType.CREATIVE));
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aPodOnACableIsNotClamped(GameTestHelper helper) {
        neverClamps(helper, 32, shaft -> PodTowing.attach(shaft.pod, shaft.spare()));
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aPodOverACrewIsNotClamped(GameTestHelper helper) {
        neverClamps(helper, 33, shaft -> shaft.otherCrew(-4));
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aPodInAnotherGripIsNotClamped(GameTestHelper helper) {
        neverClamps(helper, 34, shaft -> GRABBED.add(shaft.pod));
    }

    /**
     * What changes while one holds a pod, with an ore in its hose: it lets go within a second, and {@code takes} of the
     * three are gone.
     */
    private static void letsGo(
            GameTestHelper helper, int slot, int takes, Consumer<Shaft> change, Consumer<Shaft> after) {
        int at = CLAMP.firstOreTicks() + 20;
        run(helper, slot, shaft -> shaft.load(OreType.IRONIUM, 3), shaft -> {
            if (shaft.held() == at) {
                expect(helper, RecoveryGrip.of(shaft.pod).orElseThrow().hose() == 1, "one ore is in the hose");
                change.accept(shaft);
            }
            if (shaft.freeAt < 0) {
                expect(helper, shaft.held() <= at + 20 + SLACK, "it holds on");
                return false;
            }
            if (shaft.pod.tickCount == 0) {
                return false;
            }
            expect(helper, shaft.held() >= at, "it let go before anything changed, after %s ticks", shaft.held());
            expect(helper, RecoveryGrip.of(shaft.pod).isEmpty(), "the clients are told that the pod is free");
            expect(
                    helper,
                    shaft.ore(OreType.IRONIUM) == 3 - takes,
                    "it should leave with %s, the hold has %s",
                    takes,
                    shaft.ore(OreType.IRONIUM));
            after.accept(shaft);
            return true;
        });
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aCrewThatComesUnderAHeldPodFreesIt(GameTestHelper helper) {
        letsGo(helper, 35, 0, shaft -> shaft.otherCrew(-4), shaft -> {});
    }

    /** Also with nobody aboard the pod it holds. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aCrewUnderAnEmptyHeldPodFreesIt(GameTestHelper helper) {
        letsGo(
                helper,
                36,
                0,
                shaft -> {
                    shaft.pilot.player().stopRiding();
                    shaft.otherCrew(-4);
                },
                shaft -> {});
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aTowersLightFreesAHeldPod(GameTestHelper helper) {
        letsGo(helper, 37, 0, shaft -> shaft.light(1, 4), shaft -> {});
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aBiggerGripTakesItsPod(GameTestHelper helper) {
        letsGo(helper, 38, 0, shaft -> GRABBED.add(shaft.pod), shaft -> {});
    }

    /** A pod that is moved is not pulled back: a teleporter is a way out. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aTeleportFreesAHeldPod(GameTestHelper helper) {
        letsGo(
                helper,
                39,
                0,
                shaft -> {
                    shaft.pod.setNoGravity(true);
                    shaft.pod.setPos(shaft.middle(20));
                },
                shaft -> expect(
                        shaft.helper,
                        shaft.pod.position().distanceTo(shaft.middle(20)) < 1,
                        "it stays where it was sent, not at %s",
                        shaft.pod.position()));
    }

    /** A pod that goes to another layer is a new one there: the old one is let go, and the ore goes with the pod. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void anotherLayerFreesAHeldPod(GameTestHelper helper) {
        ServerLevel deep = TestLayers.level(helper, 1);
        BlockPos there = new BlockPos(SLOT_X + 40 * SLOT_STEP + 6, TestLayers.worldY(1, 40), SLOT_X + 6);
        FarChunks.awaitEntityTicking(helper, deep, there, () -> {});
        PodEntity[] old = {null};
        int at = CLAMP.firstOreTicks() + 20;
        run(helper, 40, shaft -> shaft.load(OreType.IRONIUM, 3), shaft -> {
            if (shaft.held() == at) {
                old[0] = shaft.pod;
                shaft.pod.setNoGravity(true);
                Entity moved = shaft.pod.teleport(new TeleportTransition(
                        deep, Vec3.atCenterOf(there), Vec3.ZERO, 0f, 0f, TeleportTransition.DO_NOTHING));
                if (!(moved instanceof PodEntity arrived)) {
                    throw new IllegalStateException("the pod should be moved, got " + moved);
                }
                shaft.pod = arrived;
            }
            if (shaft.held() < at + 5) {
                return false;
            }
            expect(helper, !RecoveryUnits.holds(old[0]), "the unit still holds a pod that is gone");
            if (shaft.held() == at + 5) {
                expect(helper, shaft.sent().isAlive(), "the unit is still there");
                blast(shaft, shaft.sent().position());
                return false;
            }
            expect(helper, shaft.fallen().isEmpty(), "it had no ore: %s", shaft.fallen());
            expect(helper, shaft.ore(OreType.IRONIUM) == 3, "all the ore went with the pod");
            return shaft.pod.tickCount > 0;
        });
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aWreckIsLetGo(GameTestHelper helper) {
        run(helper, 41, shaft -> shaft.load(OreType.IRONIUM, 3), shaft -> {
            if (shaft.held() == CLAMP.firstOreTicks() + 20) {
                shaft.pod.setHull(0);
            }
            if (shaft.freeAt < 0) {
                return false;
            }
            int left = shaft.ore(OreType.IRONIUM)
                    + shaft.fallen().stream()
                            .mapToInt(fallen -> fallen.getItem().getCount())
                            .sum();
            expect(helper, left == 3, "it took from a wreck, %s are left", left);
            return true;
        });
    }

    /** A friend's cable frees it as the arm does, at either end: what is in the hose is gone. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aCableFreesAHeldPod(GameTestHelper helper) {
        letsGo(helper, 42, 1, shaft -> PodTowing.attach(shaft.spare(), shaft.pod), shaft -> {});
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aCableFromAHeldPodFreesIt(GameTestHelper helper) {
        letsGo(helper, 43, 1, shaft -> PodTowing.attach(shaft.pod, shaft.spare()), shaft -> {});
    }

    /** A unit whose chunk unloads goes without a word; the pod takes the grip off itself. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aUnitThatUnloadsLeavesNoGrip(GameTestHelper helper) {
        run(helper, 44, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            if (shaft.clampedAt < 0) {
                return false;
            }
            if (shaft.sent().isRemoved()) {
                return RecoveryGrip.of(shaft.pod).isEmpty() && shaft.ore(OreType.IRONIUM) == 2;
            }
            if (shaft.held() == 30) {
                shaft.sent().setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            }
            return false;
        });
    }

    /** Three blows break one that is on no hull: on its way it carries nothing. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void blowsBreakOneOnItsWay(GameTestHelper helper) {
        MockPlayer[] hand = {null};
        run(helper, 45, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            if (shaft.sentAt < 0) {
                return false;
            }
            int since = shaft.age() - shaft.sentAt;
            if (since == 60) {
                hand[0] = shaft.person("RecoveryHand", shaft.low.above(ROWS + 4));
            }
            if (since > 60 && !shaft.sent().isRemoved()) {
                hand[0].teleportTo(shaft.level, shaft.sent().position().add(0, 1, 0), 0f, 0f);
                if (since % 5 == 0) {
                    hand[0].player().attack(shaft.sent());
                }
                return false;
            }
            if (since <= 60) {
                return false;
            }
            expect(helper, since <= 60 + 5 * (CLAMP.blows() + 1), "three blows break it, not %s ticks of them", since);
            expect(helper, shaft.clampedAt < 0 && shaft.ore(OreType.IRONIUM) == 2, "the pod was never held");
            expect(helper, shaft.fallen().isEmpty(), "it drops nothing");
            return shaft.told(hand[0], "broken") && shaft.told(hand[0], "blow_free");
        });
    }

    /** A pocket that is shut but long enough is room for one: it comes from the far end, not through the lid. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void oneComesInALongPocket(GameTestHelper helper) {
        int lid = WAY.minSteps() + 8;
        run(
                helper,
                46,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 1);
                    shaft.lid(lid);
                },
                shaft -> {
                    if (shaft.sentAt < 0) {
                        return false;
                    }
                    expect(helper, shaft.unit.isPresent(), "one comes");
                    expect(helper, shaft.sent().getY() < shaft.low.getY() + lid, "it is under the lid");
                    return shaft.clampedAt >= 0;
                });
    }

    /** A tower lit across its way stops it short of the light; once that is out it comes on. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aTowerLitMeanwhileStopsItUntilItIsOut(GameTestHelper helper) {
        run(helper, 47, shaft -> shaft.load(OreType.IRONIUM, 1), shaft -> {
            int since = shaft.sentAt < 0 ? -1 : shaft.age() - shaft.sentAt;
            if (since == 60) {
                shaft.light(12, 4);
            } else if (since > 60 && since < 400) {
                expect(
                        helper,
                        !DrawSources.inTowerLight(
                                        shaft.level,
                                        Vec3.atCenterOf(shaft.sent().blockPosition()))
                                && shaft.clampedAt < 0,
                        "it goes through the light at %s",
                        shaft.sent().position());
            } else if (since == 400) {
                shaft.dark();
            }
            return shaft.clampedAt >= 0;
        });
    }

    /** One that has waited by its pod goes after it when it moves far off, and does not give up on the way. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void itFollowsAPodThatMovesFar(GameTestHelper helper) {
        int up = ROWS - 10;
        int moved = WAY.noticeTicks() + WAY.patience() * 3 / 4;
        run(
                helper,
                48,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 1);
                    shaft.pod.setNoGravity(true);
                    shaft.pod.setPos(shaft.middle(1));
                },
                shaft -> {
                    int since = shaft.sentAt < 0 ? -1 : shaft.age() - shaft.sentAt;
                    if (since == moved) {
                        expect(helper, shaft.sent().distanceTo(shaft.pod) < 4, "it waits by the pod");
                        shaft.lid(up + 4);
                        shaft.pod.setPos(shaft.middle(up));
                    }
                    expect(helper, !shaft.told(shaft.pilot, "gives_up"), "it gives up on its way");
                    return since > moved && shaft.sent().distanceTo(shaft.pod) < 4;
                });
    }

    /** A blast that reaches the hull reaches what is on it, however far up the hull that is. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aBlastUnderTheHullBreaksIt(GameTestHelper helper) {
        run(helper, 49, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            if (shaft.held() < 20) {
                return false;
            }
            double reach = RepairTuning.DEFAULT.chargeReach();
            AABB far = AABB.ofSize(shaft.pod.position().subtract(0, reach + 1, 0), 1, 1, 1);
            PodCharge.BLASTED.invoker().onBlasted(shaft.level, far, false);
            expect(helper, RecoveryUnits.holds(shaft.pod), "a blast short of the hull does nothing");
            AABB near = far.move(0, 1, 0);
            expect(
                    helper,
                    PodCharge.reachShare(near, shaft.sent().getBoundingBox(), reach) <= 0,
                    "this one does not reach the unit itself");
            PodCharge.BLASTED.invoker().onBlasted(shaft.level, near, false);
            expect(helper, !RecoveryUnits.holds(shaft.pod) && shaft.sent().isRemoved(), "the blast breaks it");
            return shaft.ore(OreType.IRONIUM) == 2;
        });
    }

    /** The blasting charge that a held pod's pilot sets from the seat, on the Company rock under it. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aChargeFromTheSeatBreaksIt(GameTestHelper helper) {
        int fuse = RepairTuning.DEFAULT.chargeFuseTicks();
        run(
                helper,
                50,
                2,
                PodRegistry.POD,
                HazardBlocks.COMPANY_ROCK,
                shaft -> shaft.load(OreType.IRONIUM, 2),
                shaft -> {
                    if (shaft.held() == 10) {
                        expect(
                                helper,
                                ChargeUse.use(shaft.pilot.player(), Consumable.BLASTING_CHARGE)
                                        .consumesAction(),
                                "the pilot sets it, the bar says %s",
                                shaft.pilot.actionBarMessages());
                    }
                    if (shaft.freeAt < 0) {
                        return false;
                    }
                    int took = shaft.held() - 10;
                    expect(helper, Math.abs(took - fuse) <= SLACK, "it breaks at the blast, not after %s", took);
                    expect(helper, shaft.sent().isRemoved(), "the blast breaks it");
                    return shaft.ore(OreType.IRONIUM) == 2;
                });
    }

    /** A stick of dynamite that somebody on the roof sets on the wall of the shaft. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void dynamiteFromSomebodyOnFootBreaksIt(GameTestHelper helper) {
        run(helper, 51, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            if (shaft.held() == 10) {
                MockPlayer hand = shaft.onTheRoof("RecoveryDynamite");
                BlockPos wall = shaft.low.offset(-1, 3, 0);
                expect(
                        helper,
                        ChargeUse.useOn(hand.player(), Consumable.DYNAMITE, wall, Direction.EAST)
                                .consumesAction(),
                        "it is set, the bar says %s",
                        hand.actionBarMessages());
            }
            if (shaft.freeAt < 0) {
                return false;
            }
            expect(helper, shaft.held() < CLAMP.holdTicks() - SLACK, "the blast frees the pod, not the time");
            expect(helper, shaft.sent().isRemoved(), "the blast breaks it");
            return shaft.ore(OreType.IRONIUM) == 2;
        });
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aPilotWhoTurnsCreativeIsLetGo(GameTestHelper helper) {
        letsGo(helper, 52, 0, shaft -> shaft.pilot.player().setGameMode(GameType.CREATIVE), shaft -> {});
    }

    /** However a pod moves, one does not come after it for ever. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void itGivesUpInTheEnd(GameTestHelper helper) {
        run(
                helper,
                53,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 1);
                    shaft.pod.setNoGravity(true);
                },
                shaft -> {
                    int since = shaft.sentAt < 0 ? -1 : shaft.age() - shaft.sentAt;
                    if (since > WAY.noticeTicks() && since % 100 == 0) {
                        // Up and down the shaft, so that it always has somewhere to come nearer to.
                        shaft.pod.setPos(shaft.middle(since % 200 == 0 ? 2 : 40));
                    }
                    if (!shaft.told(shaft.pilot, "gives_up")) {
                        return false;
                    }
                    expect(
                            helper,
                            Math.abs(since - WAY.mostTicks()) <= SLACK,
                            "it gives up after %s ticks, not %s",
                            WAY.mostTicks(),
                            since);
                    return true;
                });
    }

    /** Two pods of one charter, a unit on each: the second is billed what the first left. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void twoUnitsBillOneCharter(GameTestHelper helper) {
        long fee = RecoveryTuning.DEFAULT.feeDollars();
        PodEntity[] other = {null};
        RecoveryUnit[] second = {null};
        run(
                helper,
                54,
                6,
                PodRegistry.POD,
                Blocks.STONE,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 1);
                    shaft.pay(fee + 211);
                    shaft.pod.setPos(shaft.middle(0).subtract(2, 0, 0));
                    other[0] = TestEntities.create(PodRegistry.POD, shaft.level);
                    other[0].setPos(shaft.middle(0).add(2, 0, 0));
                    shaft.level.addFreshEntity(other[0]);
                    shaft.others.add(other[0]);
                    PodComponents.register(other[0], shaft.charter);
                    other[0].cargo().tryAdd(other[0], HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
                    MockPlayer mate = shaft.person("RecoveryMate", shaft.low.above(ROWS + 4));
                    TestCharters.join(
                            helper, shaft.level.getServer(), shaft.charter, shaft.pilot.player(), mate.player());
                    expect(helper, mate.player().startRiding(other[0]), "the second pilot boards");
                },
                shaft -> {
                    if (shaft.age() == SETTLED) {
                        second[0] = RecoveryUnits.send(shaft.level, other[0]).orElseThrow();
                    }
                    if (shaft.freeAt < 0 || !shaft.sent().isRemoved() || !second[0].isRemoved()) {
                        return false;
                    }
                    expect(helper, other[0].cargo().count(OreType.IRONIUM) == 0, "the second took its ore too");
                    expect(helper, shaft.account() == 0, "both are paid, $%s are left", shaft.account());
                    return shaft.pilot.chatMessages().stream()
                            .anyMatch(line -> line.getString().contains(Money.format(fee))
                                    || line.getString().contains(Money.format(211)));
                });
    }

    /** The pod's own charter pays, whoever rides in it. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void thePodsCharterPays(GameTestHelper helper) {
        CharterId[] guests = {null};
        run(
                helper,
                55,
                4,
                PodRegistry.BADGER,
                Blocks.STONE,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 1);
                    shaft.pay(5000);
                    MockPlayer guest = shaft.person("RecoveryGuest", shaft.low.above(ROWS + 4));
                    guests[0] = TestCharters.found(helper, shaft.level.getServer(), guest.player());
                    TestMoney.deposit(shaft.level.getServer(), guests[0], 5000);
                    // The guest at the controls: neither the pilot's charter nor the first rider's is asked.
                    shaft.pilot.player().stopRiding();
                    expect(helper, guest.player().startRiding(shaft.pod, true, false), "the guest boards");
                    expect(helper, shaft.pilot.player().startRiding(shaft.pod, true, false), "the owner rides along");
                    expect(
                            helper,
                            shaft.pod.getControllingPassenger() == guest.player(),
                            "the guest is at the controls");
                },
                shaft -> {
                    if (shaft.freeAt < 0 || !shaft.sent().isRemoved()) {
                        return false;
                    }
                    long left = Charters.readableFind(shaft.level.getServer(), guests[0])
                            .orElseThrow()
                            .account();
                    expect(helper, left == 5000, "the guest's charter has $%s", left);
                    expect(
                            helper,
                            shaft.account() == 5000 - RecoveryTuning.DEFAULT.feeDollars(),
                            "the pod's charter has $%s",
                            shaft.account());
                    return true;
                });
    }

    /** Each search that finds nothing makes the wait for the next one longer: up to there it stands still. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void itSearchesLessOftenWhereNoWayIs(GameTestHelper helper) {
        int[] stopped = {-1};
        double[] at = {0};
        run(helper, 56, shaft -> shaft.load(OreType.IRONIUM, 1), shaft -> {
            if (shaft.sentAt < 0) {
                return false;
            }
            int since = shaft.age() - shaft.sentAt;
            if (since == 60) {
                shaft.lid(12);
            }
            if (since > 60 && stopped[0] < 0 && shaft.sent().getY() == at[0]) {
                stopped[0] = since;
            }
            if (stopped[0] < 0) {
                at[0] = shaft.sent().getY();
                return false;
            }
            int waited = since - stopped[0];
            // It searches as it stops and 40, 120 and 280 ticks on. The way is open again from 200.
            if (waited == 200) {
                for (BlockPos cell : BlockPos.betweenClosed(shaft.low.above(12), shaft.low.offset(1, 12, 1))) {
                    // room-carver: the lid comes off this test's own shaft
                    shaft.level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            if (waited < 270) {
                expect(helper, shaft.sent().getY() == at[0], "it searched again after %s ticks", waited);
            }
            return shaft.clampedAt >= 0;
        });
    }

    /** A pod in the open, with more room round it than a search looks at: one still comes, from far enough off. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void oneComesInAWideHall(GameTestHelper helper) {
        run(
                helper,
                57,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 1);
                    shaft.lid(ROWS - 1);
                    shaft.pod.setPos(shaft.middle(ROWS));
                },
                shaft -> {
                    if (shaft.sentAt < 0) {
                        return false;
                    }
                    expect(helper, shaft.unit.isPresent(), "one comes");
                    if (shaft.age() == shaft.sentAt) {
                        double far = shaft.sent().distanceTo(shaft.pod);
                        expect(helper, far >= WAY.minSteps() / Math.sqrt(3) - 2, "it starts %s blocks off", far);
                    }
                    return shaft.clampedAt >= 0;
                });
    }

    /** A shut room with many cells and no long way in it is a pocket still. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void noneComesInAShutRoom(GameTestHelper helper) {
        run(
                helper,
                58,
                8,
                PodRegistry.POD,
                Blocks.STONE,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 1);
                    shaft.lid(8);
                },
                shaft -> {
                    if (shaft.sentAt < 0) {
                        return false;
                    }
                    expect(
                            helper,
                            RecoveryUnits.refusal(shaft.level, shaft.pod).isEmpty(),
                            "nothing but the room keeps it");
                    expect(helper, shaft.unit.isEmpty(), "one starts in a shut room");
                    return true;
                });
    }

    /** Seats {@code who} at the launcher of {@code badger}, at rest. */
    private static void atTheLauncher(Shaft shaft, MockPlayer who, PodEntity badger) {
        PodSeats.Swap swap = PodSeats.swap(badger, who.player());
        expect(
                shaft.helper,
                swap == PodSeats.Swap.TO_LAUNCHER,
                "they take the operator's seat, not %s of %s at %s",
                swap,
                who.player().getVehicle(),
                badger.position());
    }

    private static void fires(Shaft shaft, MockPlayer operator, Vec3 target) {
        float[] look = LauncherScene.look(operator.player().getEyePosition(), target);
        operator.player().setYRot(look[0]);
        operator.player().setXRot(look[1]);
        expect(
                shaft.helper,
                ChargeUse.use(operator.player(), Consumable.DYNAMITE).consumesAction(),
                "the launcher fires, the bar says %s",
                operator.actionBarMessages());
    }

    /** What an operator alone can do before it arrives: a charge on the wall of the shaft, as it comes by there. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theLauncherBreaksOneOnItsWay(GameTestHelper helper) {
        int row = 14;
        boolean[] fired = {false};
        run(helper, 59, 4, PodRegistry.BADGER, Blocks.STONE, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            if (shaft.sentAt < 0) {
                return false;
            }
            if (shaft.age() == shaft.sentAt) {
                atTheLauncher(shaft, shaft.pilot, shaft.pod);
            }
            // The fuse and the flight from there on, at the unit's own speed.
            double ahead = WAY.speed() * (RepairTuning.DEFAULT.dropFuseTicks() + 6);
            if (!fired[0] && shaft.sent().getY() < shaft.low.getY() + row + ahead) {
                fired[0] = true;
                fires(shaft, shaft.pilot, Vec3.atLowerCornerOf(shaft.low).add(4, row + 0.5, 2));
            }
            expect(helper, shaft.clampedAt < 0, "it clamps all the same");
            if (!shaft.sent().isRemoved()) {
                return false;
            }
            shaft.expectUnharmed();
            return shaft.ore(OreType.IRONIUM) == 2 && shaft.told(shaft.pilot, "broken");
        });
    }

    /** A friend's shot at the floor beside a held pod: the blast spares the hull and breaks the unit. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aFriendsLauncherBreaksOneOnAHull(GameTestHelper helper) {
        MockPlayer[] friend = {null};
        PodEntity[] badger = {null};
        // The friend's pod stands in the next chunk, which has to tick too.
        BlockPos next = new BlockPos(SLOT_X + 60 * SLOT_STEP + 20, BED, SLOT_X + 6);
        FarChunks.awaitEntityTicking(helper, helper.getLevel(), next, () -> {});
        run(
                helper,
                60,
                14,
                PodRegistry.POD,
                Blocks.STONE,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 2);
                    shaft.pod.setPos(Vec3.atLowerCornerOf(shaft.low).add(1, 0, 7));
                    badger[0] = TestEntities.create(PodRegistry.BADGER, shaft.level);
                    badger[0].setPos(Vec3.atLowerCornerOf(shaft.low).add(12, 0, 7));
                    shaft.level.addFreshEntity(badger[0]);
                    shaft.others.add(badger[0]);
                    friend[0] = shaft.person("RecoveryFriend", shaft.low.above(ROWS + 4));
                    expect(helper, friend[0].player().startRiding(badger[0]), "the friend boards");
                },
                shaft -> {
                    if (shaft.held() == 5) {
                        atTheLauncher(shaft, friend[0], badger[0]);
                    }
                    if (shaft.held() == 10) {
                        fires(shaft, friend[0], Vec3.atLowerCornerOf(shaft.low).add(4, 0, 7));
                    }
                    if (shaft.freeAt < 0) {
                        expect(helper, shaft.held() < CLAMP.firstOreTicks(), "the blast should have freed it");
                        return false;
                    }
                    expect(helper, shaft.sent().isRemoved(), "the blast breaks it");
                    return shaft.ore(OreType.IRONIUM) == 2;
                });
    }

    /** A person on foot at the bottom of a shaft, by their parked pod, and the unit that comes for them. */
    private static final class Walker {
        private final Shaft shaft;
        private final MockPlayer person;
        private Optional<RecoveryUnit> unit = Optional.empty();
        private @Nullable Vec3 last;
        private int sentAt = -1;
        private int heldAt = -1;
        private int freeAt = -1;

        private Walker(Shaft shaft) {
            this.shaft = shaft;
            person = shaft.pilot;
            person.player().stopRiding();
            shaft.pod.setPos(Vec3.atLowerCornerOf(shaft.low).add(1, 0, 1));
            person.teleportTo(shaft.level, Vec3.atLowerCornerOf(shaft.low).add(3.5, 0, 3.5), 0f, 0f);
        }

        void carry(OreType ore, int count) {
            ItemStack stack = OreRegistry.stack(ore);
            stack.setCount(count);
            person.player().getInventory().add(stack);
        }

        int ore(OreType ore) {
            return person.player()
                    .getInventory()
                    .countItem(OreRegistry.stack(ore).getItem());
        }

        int held() {
            return heldAt < 0 ? -1 : shaft.age() - heldAt;
        }

        RecoveryUnit sent() {
            return unit.orElseThrow();
        }

        boolean walks() {
            return person.player().getAttributeValue(Attributes.MOVEMENT_SPEED) > 0
                    && person.player().getAttributeValue(Attributes.JUMP_STRENGTH) > 0;
        }

        /** The whole way it goes in a tick keeps out of their eyes, and it is never in rock beside them. */
        private void keepsOutOfThem(RecoveryUnit unit) {
            Vec3 at = unit.position();
            Vec3 before = last;
            last = at;
            Vec3 eyes = person.player().getEyePosition();
            for (int part = 0; before != null && part <= 8; part++) {
                AABB body = unit.getDimensions(Pose.STANDING).makeBoundingBox(before.lerp(at, part / 8.0));
                expect(shaft.helper, !body.contains(eyes), "it goes through their eyes, from %s to %s", before, at);
            }
            BlockPos cell = BlockPos.containing(at);
            expect(
                    shaft.helper,
                    shaft.level
                            .getBlockState(cell)
                            .getCollisionShape(shaft.level, cell)
                            .isEmpty(),
                    "it is in rock at %s",
                    at);
        }

        private void tick() {
            expect(
                    shaft.helper,
                    sentAt < 0 || shaft.age() > sentAt + 60 || !shaft.told(person, "first_foot"),
                    "the chat covers the line of the chime while that is up");
            unit.filter(RecoveryUnit::isAlive).ifPresent(this::keepsOutOfThem);
            // The mock sends no moves, which is how the server knows that somebody stands.
            person.player().setOnGround(true);
            if (shaft.age() == SETTLED) {
                unit = RecoveryUnits.send(shaft.level, person.player());
                sentAt = shaft.age();
                expect(shaft.helper, unit.isPresent(), "one is sent");
            }
            boolean holds = RecoveryUnits.shackles(person.player());
            if (holds && heldAt < 0) {
                heldAt = shaft.age();
            } else if (!holds && heldAt >= 0 && freeAt < 0) {
                freeAt = shaft.age();
            }
            expect(shaft.helper, !holds || !walks(), "a shackled person can walk or jump");
            expect(
                    shaft.helper,
                    PlayerHolds.any(person.player()) == holds,
                    "what can wait should %s",
                    holds ? "wait" : "not wait");
            shaft.flagFollows(person);
            // A hold that lapses with its unit is taken off at the end of that tick.
            expect(shaft.helper, holds || walks() || shaft.age() == freeAt, "a free person cannot walk or jump");
        }
    }

    private static void onFoot(GameTestHelper helper, int slot, Consumer<Walker> setUp, Predicate<Walker> step) {
        Walker[] made = {null};
        run(
                helper,
                slot,
                5,
                PodRegistry.POD,
                Blocks.STONE,
                shaft -> {
                    made[0] = new Walker(shaft);
                    setUp.accept(made[0]);
                },
                shaft -> {
                    made[0].tick();
                    boolean over = step.test(made[0]);
                    if (over) {
                        made[0].unit.ifPresent(RecoveryUnit::discard);
                    }
                    return over;
                });
    }

    /** Left alone it takes a person's two cheapest ores within eight seconds, and their own charter gets the bill. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aShackleTakesTwoAndLetsGo(GameTestHelper helper) {
        RecoveryTuning.Siphon foot = RecoveryTuning.DEFAULT.foot().siphon();
        onFoot(
                helper,
                61,
                walker -> {
                    // The cheapest is neither the first in the pack nor the last.
                    walker.carry(OreType.BRONZIUM, 1);
                    walker.carry(OreType.IRONIUM, 5);
                    walker.carry(OreType.GOLDIUM, 1);
                    walker.shaft.pay(5000);
                },
                walker -> {
                    if (walker.freeAt < 0) {
                        expect(helper, walker.held() <= foot.holdTicks() + SLACK, "it holds on");
                        expect(helper, walker.ore(OreType.IRONIUM) == 5, "ore goes only as it lets go");
                        return false;
                    }
                    int notice = walker.heldAt - walker.sentAt;
                    int heldFor = walker.freeAt - walker.heldAt;
                    expect(helper, notice >= WAY.noticeTicks(), "it comes %s ticks after the chime", notice);
                    expect(helper, heldFor <= foot.holdTicks() + SLACK, "it holds for %s ticks", heldFor);
                    expect(
                            helper,
                            walker.ore(OreType.IRONIUM) == 5 - foot.mostOres()
                                    && walker.ore(OreType.BRONZIUM) == 1
                                    && walker.ore(OreType.GOLDIUM) == 1,
                            "it takes the cheapest two");
                    if (!walker.sent().isRemoved()) {
                        return false;
                    }
                    LOGGER.info("[recovery] on foot: notice {} ticks, held {}", notice, heldFor);
                    expect(
                            helper,
                            walker.shaft.account() == 5000 - RecoveryTuning.DEFAULT.feeDollars(),
                            "their charter has $%s",
                            walker.shaft.account());
                    expect(
                            helper,
                            walker.person.player().getHealth()
                                    == walker.person.player().getMaxHealth(),
                            "it harms nobody");
                    return List.of("comes_foot", "first_foot", "shackled", "foot_ore", "foot_takes", "receipt").stream()
                            .allMatch(line -> walker.shaft.told(walker.person, line));
                });
    }

    /** Three blows by the person themselves, before the first ore is in the hose: they keep it all. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void ownBlowsFreeFromAShackle(GameTestHelper helper) {
        onFoot(
                helper,
                62,
                walker -> {
                    walker.carry(OreType.IRONIUM, 3);
                    walker.shaft.pay(5000);
                },
                walker -> {
                    if (walker.freeAt < 0) {
                        if (walker.held() > 0 && walker.held() % 15 == 0) {
                            walker.person.player().attack(walker.sent());
                        }
                        return false;
                    }
                    int took = walker.freeAt - walker.heldAt;
                    expect(helper, took <= 15 * CLAMP.blows() + SLACK, "three blows free them, not %s ticks", took);
                    expect(helper, walker.ore(OreType.IRONIUM) == 3, "all the ore is in the pack");
                    if (!walker.sent().isRemoved()) {
                        return false;
                    }
                    expect(helper, walker.shaft.account() == 5000, "nothing is billed");
                    return walker.shaft.told(walker.person, "blow_shackle")
                            && walker.shaft.told(walker.person, "foot_off");
                });
    }

    /** A crewmate's late blows free them without the ore in the hose; broken as it leaves, the unit gives it back. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aCrewmateFreesFromAShackle(GameTestHelper helper) {
        MockPlayer[] mate = {null};
        int late = RecoveryTuning.DEFAULT.foot().siphon().firstOreTicks() + 5;
        onFoot(helper, 63, walker -> walker.carry(OreType.IRONIUM, 3), walker -> {
            Shaft shaft = walker.shaft;
            if (walker.held() == 1) {
                mate[0] = shaft.person("RecoveryMate", shaft.low);
                mate[0].teleportTo(shaft.level, Vec3.atLowerCornerOf(shaft.low).add(2.5, 0, 4.5), 0f, 0f);
            }
            if (walker.freeAt < 0) {
                if (walker.held() > late && walker.held() % 10 == 0) {
                    mate[0].player().attack(walker.sent());
                }
                return false;
            }
            if (shaft.age() == walker.freeAt) {
                expect(helper, walker.ore(OreType.IRONIUM) == 2, "one was in the hose");
                blast(shaft, walker.sent().position());
            }
            expect(helper, walker.ore(OreType.IRONIUM) == 3, "it is back in the pack");
            return shaft.told(mate[0], "freed") && shaft.told(walker.person, "won_back");
        });
    }

    /** It keeps off one with little of the suit or their breath left, as it comes and while it holds. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void noShackleOnOneShortOfAir(GameTestHelper helper) {
        onFoot(helper, 64, walker -> walker.carry(OreType.IRONIUM, 3), walker -> {
            if (walker.sentAt < 0) {
                return false;
            }
            ServerPlayer person = walker.person.player();
            int most = person.getMaxAirSupply();
            if (walker.shaft.age() == walker.sentAt) {
                suit(person, 0.4f);
                refusedOnFoot(walker, RecoveryUnits.Refusal.SHORT_OF_AIR);
                suit(person, 1);
            }
            int since = walker.shaft.age() - walker.sentAt;
            if (since < WAY.noticeTicks() + 100) {
                person.setAirSupply(most * 4 / 10);
                expect(helper, walker.heldAt < 0, "it shackles one who is short of breath");
                return false;
            }
            if (walker.held() < 0) {
                person.setAirSupply(most);
                return false;
            }
            if (walker.held() == 100) {
                suit(person, 0.4f);
            }
            if (walker.freeAt < 0) {
                expect(helper, walker.held() <= 100 + SLACK, "it holds on");
                return false;
            }
            expect(helper, walker.held() >= 100, "it let go before the suit ran low");
            expect(helper, walker.ore(OreType.IRONIUM) == 3, "it takes nothing then");
            return true;
        });
    }

    private static void suit(ServerPlayer person, float share) {
        float most = Versioned.orThrow(person, SuitRegistry.TRACKS).capacity(SuitTuning.DEFAULT);
        person.setAttached(
                SuitRegistry.SUIT, Versioned.of(new SuitState(most * share, true, SuitState.Mode.INERT, 0, 0)));
    }

    private static void refusedOnFoot(Walker walker, RecoveryUnits.Refusal why) {
        Optional<RecoveryUnits.Refusal> found = RecoveryUnits.refusal(walker.shaft.level, walker.person.player());
        expect(walker.shaft.helper, found.equals(Optional.of(why)), "it should be %s, it is %s", why, found);
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void whoIsNotShackled(GameTestHelper helper) {
        onFoot(helper, 65, walker -> walker.carry(OreType.IRONIUM, 3), walker -> {
            if (walker.sentAt < 0) {
                return false;
            }
            ServerPlayer person = walker.person.player();
            refusedOnFoot(walker, RecoveryUnits.Refusal.TAKEN);
            walker.sent().discard();
            expect(helper, RecoveryUnits.refusal(walker.shaft.level, person).isEmpty(), "one may come to them");
            person.setGameMode(GameType.CREATIVE);
            refusedOnFoot(walker, RecoveryUnits.Refusal.NOBODY);
            person.setGameMode(GameType.SURVIVAL);
            person.startRiding(walker.shaft.pod, true, false);
            refusedOnFoot(walker, RecoveryUnits.Refusal.NOBODY);
            person.stopRiding();
            BlockPos at = person.blockPosition();
            DrawSources.lightTower(
                    walker.shaft.level, at, walker.shaft.level.getBlockState(at).getBlock(), Vec3.atCenterOf(at), 4);
            walker.shaft.lamps.add(at);
            refusedOnFoot(walker, RecoveryUnits.Refusal.LIGHT);
            walker.shaft.dark();
            person.getInventory().clearContent();
            refusedOnFoot(walker, RecoveryUnits.Refusal.NO_ORE);
            MockPlayer stranger = walker.shaft.person("RecoveryStranger", at);
            stranger.player().getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            expect(
                    helper,
                    RecoveryUnits.refusal(walker.shaft.level, stranger.player())
                            .equals(Optional.of(RecoveryUnits.Refusal.NO_CHARTER)),
                    "none comes to somebody on no charter");
            return true;
        });
    }

    /** What ends a shackle at once, with nothing taken, though an ore is in the hose. */
    private static void aShackleEnds(
            GameTestHelper helper, int slot, Consumer<Walker> change, Predicate<Walker> after) {
        int at = RecoveryTuning.DEFAULT.foot().siphon().firstOreTicks() + 5;
        onFoot(helper, slot, walker -> walker.carry(OreType.IRONIUM, 3), walker -> {
            if (walker.held() == at) {
                change.accept(walker);
            }
            if (walker.freeAt < 0) {
                expect(helper, walker.held() <= at + SLACK, "it holds on");
                return false;
            }
            expect(helper, walker.held() >= at, "it let go before anything changed");
            expect(helper, walker.ore(OreType.IRONIUM) == 3, "it took %s", 3 - walker.ore(OreType.IRONIUM));
            return after.test(walker);
        });
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aShackleEndsWithAHurt(GameTestHelper helper) {
        aShackleEnds(
                helper,
                66,
                walker -> walker.person
                        .player()
                        .hurtServer(
                                walker.shaft.level,
                                walker.shaft.level.damageSources().generic(),
                                1),
                walker -> true);
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aShackleEndsWithATeleport(GameTestHelper helper) {
        aShackleEnds(
                helper,
                67,
                walker -> walker.person.teleportTo(walker.shaft.level, walker.shaft.middle(20), 0f, 0f),
                walker -> walker.person.player().getY() > walker.shaft.low.getY() + 10);
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aShackleEndsWithItsUnit(GameTestHelper helper) {
        aShackleEnds(
                helper, 68, walker -> walker.sent().setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK), walker -> true);
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aShackleEndsWithALogout(GameTestHelper helper) {
        aShackleEnds(helper, 69, walker -> walker.person.leave(), walker -> true);
    }

    /** Nobody gets into a pod with the shackle on, and is told why; free of it they may. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aShackledPersonCannotBoard(GameTestHelper helper) {
        onFoot(helper, 70, walker -> walker.carry(OreType.IRONIUM, 3), walker -> {
            ServerPlayer person = walker.person.player();
            if (walker.held() == 5) {
                expect(helper, !person.startRiding(walker.shaft.pod), "they board with the shackle on");
            }
            if (walker.held() == 10) {
                long told = walker.shaft
                        .lines(walker.person)
                        .filter("shackled"::equals)
                        .count();
                expect(helper, told == 2, "they are told what holds them, once more: %s", told);
            }
            return walker.freeAt >= 0 && person.startRiding(walker.shaft.pod);
        });
    }

    /** Whoever was robbed learns what it cost, also from a seat they have taken since. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theReceiptFollowsTheRobbed(GameTestHelper helper) {
        onFoot(
                helper,
                71,
                walker -> {
                    walker.carry(OreType.IRONIUM, 3);
                    walker.shaft.pay(5000);
                },
                walker -> {
                    if (walker.freeAt < 0) {
                        return false;
                    }
                    if (walker.shaft.age() == walker.freeAt + 5) {
                        expect(helper, walker.person.player().startRiding(walker.shaft.pod), "they board");
                        walker.shaft.pod.setNoGravity(true);
                        walker.shaft.pod.setPos(walker.shaft.middle(ROWS - 10));
                    }
                    if (!walker.sent().isRemoved()) {
                        return false;
                    }
                    expect(helper, walker.shaft.account() < 5000, "the fee is paid");
                    expect(
                            helper,
                            walker.shaft.age() < walker.freeAt + WAY.leaveTicks() + 20,
                            "they never learn of it: %s",
                            walker.shaft.lines(walker.person).toList());
                    return walker.shaft.told(walker.person, "receipt");
                });
    }

    /** A shackle that no unit holds comes off by itself, and is never saved with the person. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aShackleWithoutAUnitComesOff(GameTestHelper helper) {
        MockPlayer person = MockPlayers.join(helper, "RecoveryLeft");
        AttributeInstance speed = Objects.requireNonNull(person.player().getAttribute(Attributes.MOVEMENT_SPEED));
        Identifier shackle = Identifier.fromNamespaceAndPath("deepcharter", "recovery_shackle");
        speed.addOrUpdateTransientModifier(
                new AttributeModifier(shackle, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        expect(helper, speed.getValue() == 0, "it holds them");
        expect(
                helper,
                speed.pack().modifiers().stream().noneMatch(saved -> saved.is(shackle)),
                "it is saved with them: %s",
                speed.pack());
        helper.runAfterDelay(3, () -> {
            expect(helper, !speed.hasModifier(shackle) && speed.getValue() > 0, "it is still on");
            helper.succeed();
        });
    }

    /** Ore thrown away ends no hold: the hose finds nothing when its time comes, and it goes with nothing. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void oreThrownAwayEndsNoShackle(GameTestHelper helper) {
        int first = RecoveryTuning.DEFAULT.foot().siphon().firstOreTicks();
        onFoot(
                helper,
                72,
                walker -> {
                    walker.carry(OreType.IRONIUM, 1);
                    walker.shaft.pay(5000);
                },
                walker -> {
                    ServerPlayer person = walker.person.player();
                    if (walker.held() == 20) {
                        int slot = person.getInventory().findSlotMatchingItem(OreRegistry.stack(OreType.IRONIUM));
                        person.getInventory().removeItemNoUpdate(slot);
                        expect(helper, walker.ore(OreType.IRONIUM) == 0, "it is gone");
                    }
                    if (walker.freeAt < 0) {
                        return false;
                    }
                    int heldFor = walker.freeAt - walker.heldAt;
                    expect(helper, Math.abs(heldFor - first) <= SLACK, "it lets go after %s ticks", heldFor);
                    if (!walker.sent().isRemoved()) {
                        return false;
                    }
                    expect(helper, walker.shaft.account() == 5000, "nothing is billed");
                    expect(
                            helper,
                            !walker.shaft.told(walker.person, "foot_off"),
                            "it does not say all the ore is there");
                    return walker.shaft.told(walker.person, "foot_let_go");
                });
    }

    /** Ore picked up with the cursor is still theirs, and it is taken like the rest. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void oreOnTheCursorIsTakenToo(GameTestHelper helper) {
        onFoot(helper, 78, walker -> walker.carry(OreType.IRONIUM, 1), walker -> {
            ServerPlayer person = walker.person.player();
            if (walker.held() == 20) {
                int slot = person.getInventory().findSlotMatchingItem(OreRegistry.stack(OreType.IRONIUM));
                person.containerMenu.setCarried(person.getInventory().removeItemNoUpdate(slot));
            }
            if (walker.freeAt < 0) {
                return false;
            }
            expect(helper, person.containerMenu.getCarried().isEmpty(), "the ore is on the cursor still");
            return walker.shaft.told(walker.person, "foot_takes");
        });
    }

    /** A unit in a chunk that does not tick holds nobody, and takes nobody again as it wakes. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aUnitThatStandsStillHoldsNobody(GameTestHelper helper) {
        int gone = 20;
        int back = 60;
        Vec3[] seat = {Vec3.ZERO};
        onFoot(helper, 79, walker -> walker.carry(OreType.IRONIUM, 3), walker -> {
            if (walker.held() == gone) {
                seat[0] = walker.sent().position();
                walker.sent().setPos(seat[0].add(0, 0, 4_000));
                expect(
                        helper,
                        !walker.shaft.level.isPositionEntityTicking(
                                walker.sent().blockPosition()),
                        "nothing ticks there");
            }
            if (walker.held() < gone + 5) {
                return false;
            }
            expect(helper, !RecoveryUnits.shackles(walker.person.player()), "it holds them from where nothing ticks");
            expect(helper, walker.ore(OreType.IRONIUM) == 3, "it took from them");
            if (walker.held() == back) {
                walker.sent().setPos(seat[0]);
            }
            return walker.held() > back + 40;
        });
    }

    /** The same of a pod's hold that is emptied. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void anEmptiedHoldEndsNoClamp(GameTestHelper helper) {
        run(helper, 73, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            if (shaft.held() == 50) {
                shaft.pod.cargo().take(shaft.pod, HoldReason.DUMPED, OreType.IRONIUM, 2);
            }
            if (shaft.freeAt < 0) {
                return false;
            }
            int heldFor = shaft.freeAt - shaft.clampedAt;
            expect(helper, Math.abs(heldFor - CLAMP.firstOreTicks()) <= SLACK, "it lets go after %s ticks", heldFor);
            expect(helper, !shaft.told(shaft.pilot, "off"), "it does not say all the ore is there");
            return shaft.told(shaft.pilot, "let_go");
        });
    }

    /** The dead are let go of, and told nothing of their ore. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theDeadAreToldNothing(GameTestHelper helper) {
        onFoot(helper, 74, walker -> walker.carry(OreType.IRONIUM, 3), walker -> {
            if (walker.held() == 20) {
                walker.person.player().setHealth(0);
            }
            if (walker.freeAt < 0 || walker.shaft.age() < walker.freeAt + 5) {
                return false;
            }
            expect(
                    helper,
                    !walker.shaft.told(walker.person, "foot_off") && !walker.shaft.told(walker.person, "foot_let_go"),
                    "the dead are told: %s",
                    walker.shaft.lines(walker.person).toList());
            return true;
        });
    }

    /** One that is killed or cleared away as it leaves drops what it carried, and nothing is billed. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void oneThatIsKilledDropsTheOre(GameTestHelper helper) {
        run(
                helper,
                75,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 1);
                    shaft.pay(5000);
                },
                shaft -> {
                    if (shaft.freeAt < 0 || shaft.sent().distanceTo(shaft.pod) < 12) {
                        return false;
                    }
                    expect(
                            helper,
                            shaft.ore(OreType.IRONIUM) == 0 && shaft.fallen().isEmpty(),
                            "it carries the ore");
                    shaft.sent().kill(shaft.level);
                    expect(helper, shaft.sent().isRemoved(), "it is gone");
                    expect(helper, shaft.fallen().size() == 1, "the ore lies there: %s", shaft.fallen());
                    expect(helper, shaft.account() == 5000, "nothing is billed");
                    return true;
                });
    }

    /**
     * A big room with a winding passage behind it, all of it nearer than a unit may start: it takes many more than 36
     * steps to its end, and still none comes.
     */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void noneStartsAtTheEndOfAWindingPassage(GameTestHelper helper) {
        int width = 14;
        int roof = 21;
        run(
                helper,
                76,
                width,
                PodRegistry.POD,
                Blocks.STONE,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 1);
                    for (int up = roof; up <= roof + 2; up++) {
                        shaft.lid(up);
                    }
                    for (int z = 0; z < width; z++) {
                        boolean lane = z % 2 == 0;
                        for (int x = 0; x < width; x++) {
                            if (lane || x == (z % 4 == 1 ? width - 1 : 0)) {
                                // room-carver: a passage in this test's own block of stone
                                shaft.level.setBlock(
                                        shaft.low.offset(x, roof + 1, z),
                                        Blocks.AIR.defaultBlockState(),
                                        Block.UPDATE_CLIENTS);
                            }
                        }
                    }
                    // room-carver: the way into it
                    shaft.level.setBlock(shaft.low.above(roof), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    expect(helper, width * width * roof > WAY.mostCells(), "the room is more than a search looks at");
                },
                shaft -> {
                    if (shaft.sentAt < 0) {
                        return false;
                    }
                    expect(
                            helper,
                            RecoveryUnits.refusal(shaft.level, shaft.pod).isEmpty(),
                            "nothing but the way keeps it");
                    expect(helper, shaft.unit.isEmpty(), "one starts at %s", shaft.unit.map(RecoveryUnit::position));
                    return true;
                });
    }

    /** A trouble that asks for the crew of a held pod ends the hold at once, with nothing taken. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void anotherTroubleFreesAHeldPod(GameTestHelper helper) {
        PodEntity[] troubled = {null};
        run(
                helper,
                77,
                shaft -> {
                    shaft.load(OreType.IRONIUM, 3);
                    troubled[0] = shaft.pod;
                },
                shaft -> {
                    int at = CLAMP.firstOreTicks() + 20;
                    if (shaft.held() == at) {
                        TROUBLED.add(troubled[0]);
                    }
                    if (shaft.freeAt < 0) {
                        expect(helper, shaft.held() <= at + 20 + SLACK, "it holds on");
                        return false;
                    }
                    expect(helper, shaft.held() >= at, "it let go before");
                    return shaft.ore(OreType.IRONIUM) == 3;
                });
    }

    /** It sits on a pod's back, where nobody aboard would see it, only where nothing else has room. */
    @GameTest
    public void itSitsWhereTheCrewSeesIt(GameTestHelper helper) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, helper.getLevel());
        pod.setPos(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 60, 1))));
        Vec3 behind = pod.position().add(HullSpot.BACK.outward(pod.getYRot()).scale(6));
        Vec3 left = pod.position().add(HullSpot.LEFT.outward(pod.getYRot()).scale(6));
        expect(helper, HullSpot.nearestOpen(pod, behind) != HullSpot.BACK, "it sits on the back");
        expect(helper, HullSpot.nearestOpen(pod, left) == HullSpot.LEFT, "from the left it sits on the left");
        helper.succeed();
    }

    /** In a sideways bore no wider and no higher than the pod it sits behind it, and never in the rock. */
    @GameTest
    public void inABoreOfItsOwnWidthItSitsBehind(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos low = helper.absolutePos(new BlockPos(0, 60, 0));
        for (EntityType<PodEntity> type :
                List.of(PodRegistry.POD, PodRegistry.PROSPECTOR, PodRegistry.BADGER, PodRegistry.HAULER)) {
            PodEntity pod = TestEntities.create(type, level);
            int width = Mth.ceil(pod.getBbWidth());
            int height = Mth.ceil(pod.getBbHeight());
            pod.setPos(new Vec3(low.getX() + width / 2.0, low.getY(), low.getZ() + width / 2.0));
            for (BlockPos cell : BlockPos.betweenClosed(low.offset(-1, -1, -3), low.offset(width, height, width))) {
                boolean open = cell.getX() >= low.getX()
                        && cell.getX() < low.getX() + width
                        && cell.getY() >= low.getY()
                        && cell.getY() < low.getY() + height
                        && cell.getZ() < low.getZ() + width;
                // room-carver: a bore of its own in the test's own air
                level.setBlock(cell, (open ? Blocks.AIR : Blocks.STONE).defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            HullSpot spot = HullSpot.nearestOpen(pod, pod.position().add(0, 9, 0));
            BlockPos at = BlockPos.containing(RecoveryUnits.seatOn(pod, spot).add(0, 0.35, 0));
            expect(helper, spot == HullSpot.BACK, "on a %s it sits at %s", pod.chassis(), spot);
            expect(helper, level.getBlockState(at).isAir(), "on a %s it sits in rock", pod.chassis());
            for (BlockPos cell : BlockPos.betweenClosed(low.offset(-1, -1, -3), low.offset(width, height, width))) {
                // room-carver: the bore goes again
                level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        helper.succeed();
    }

    /** Ore that lies in the crafting grid is no better hidden than on the cursor. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void oreInTheCraftingGridIsTakenToo(GameTestHelper helper) {
        onFoot(helper, 80, walker -> walker.carry(OreType.IRONIUM, 1), walker -> {
            ServerPlayer person = walker.person.player();
            Slot grid = person.inventoryMenu.getInputGridSlots().getFirst();
            if (walker.held() == 20) {
                int slot = person.getInventory().findSlotMatchingItem(OreRegistry.stack(OreType.IRONIUM));
                grid.set(person.getInventory().removeItemNoUpdate(slot));
            }
            if (walker.freeAt < 0) {
                return false;
            }
            expect(helper, grid.getItem().isEmpty(), "the ore lies in the grid still");
            return walker.shaft.told(walker.person, "foot_takes");
        });
    }

    /** Ore taken out of a crafting table's grid takes the thing it was laid out for with it. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void oreTakenFromACraftingTableLeavesNoResult(GameTestHelper helper) {
        CraftingMenu[] open = {null};
        onFoot(helper, 83, walker -> walker.carry(OreType.IRONIUM, 2), walker -> {
            ServerPlayer person = walker.person.player();
            if (walker.held() == 20) {
                BlockPos table = person.blockPosition().west();
                // room-carver: a crafting table in this test's own shaft
                walker.shaft.level.setBlock(table, Blocks.CRAFTING_TABLE.defaultBlockState(), Block.UPDATE_CLIENTS);
                // Its ironium is out of their own pack, which holds no other ore.
                person.getInventory().clearContent();
                person.openMenu(new SimpleMenuProvider(
                        (id, pack, who) ->
                                new CraftingMenu(id, pack, ContainerLevelAccess.create(walker.shaft.level, table)),
                        Component.empty()));
                open[0] = (CraftingMenu) person.containerMenu;
                List<ItemStack> kit = List.of(
                        OreRegistry.stack(OreType.BRONZIUM),
                        OreRegistry.stack(OreType.IRONIUM),
                        OreRegistry.stack(OreType.BRONZIUM),
                        new ItemStack(TerminalParts.PUMP_MOTOR),
                        new ItemStack(Items.REDSTONE),
                        new ItemStack(TerminalParts.ORE_FEEDER),
                        OreRegistry.stack(OreType.BRONZIUM),
                        OreRegistry.stack(OreType.IRONIUM),
                        OreRegistry.stack(OreType.BRONZIUM));
                for (int cell = 0; cell < kit.size(); cell++) {
                    open[0].getInputGridSlots().get(cell).set(kit.get(cell));
                }
                expect(helper, open[0].getResultSlot().hasItem(), "the outpost kit is laid out");
            }
            if (walker.freeAt < 0) {
                return false;
            }
            expect(helper, person.containerMenu == open[0], "the table is open still");
            expect(helper, !open[0].getInputGridSlots().get(1).hasItem(), "the ore is taken");
            expect(helper, !open[0].getResultSlot().hasItem(), "the kit can be had without its ore");
            return true;
        });
    }

    /**
     * A fall of lava that has long stood by a held pod is no way out: the watch starts afresh as the crew gets out and
     * in again, and the hold goes on.
     */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void hoppingOutBesideStandingLavaFreesNobody(GameTestHelper helper) {
        hopOutBesideLava(helper, 81, 4, false);
    }

    /** Nor is one so far off that the watch has long gone quiet about it. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void hoppingOutNearFarLavaFreesNobody(GameTestHelper helper) {
        hopOutBesideLava(helper, 82, 11, true);
    }

    /** The lava falls {@code east} of the shaft's low corner, at the end of a passage from the floor. */
    private static void hopOutBesideLava(GameTestHelper helper, int slot, int east, boolean quiet) {
        int out = 40;
        run(helper, slot, 4, PodRegistry.POD, Blocks.STONE, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            if (shaft.age() == 1) {
                for (BlockPos cell :
                        BlockPos.betweenClosed(shaft.low.offset(4, -3, 0), shaft.low.offset(east + 1, 5, 2))) {
                    int x = cell.getX() - shaft.low.getX();
                    int up = cell.getY() - shaft.low.getY();
                    boolean middle = cell.getZ() == shaft.low.getZ() + 1;
                    // It falls past the end of the passage into a pit, from which it does not spread.
                    boolean fall = middle && x == east && up >= -2 && up <= 4;
                    boolean passage = middle && x < east && up == 0;
                    Block block = fall && up == 4 ? Blocks.LAVA : fall || passage ? Blocks.AIR : Blocks.STONE;
                    // room-carver: a passage in this test's own block of stone
                    shaft.level.setBlock(cell, block.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
            if (shaft.held() == out) {
                PodLavaWatch.State seen =
                        Versioned.readable(shaft.pod, PodLavaWatch.STATE).orElseThrow();
                expect(helper, seen.nearest() > 0 && seen.isQuiet() == quiet, "the watch sees %s", seen);
                shaft.pilot.player().stopRiding();
            }
            if (shaft.held() == out + 40) {
                expect(helper, PodLavaWatch.reading(shaft.pod).isEmpty(), "with nobody aboard it reads none");
                expect(helper, shaft.pilot.player().startRiding(shaft.pod), "the pilot is back");
            }
            if (shaft.freeAt < 0) {
                return shaft.held() > out + 140;
            }
            expect(helper, false, "it let go after %s ticks", shaft.freeAt - shaft.clampedAt);
            return true;
        });
    }

    /** None comes in Checkpoint's hall, and one that holds there lets go with nothing. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void checkpointsHallKeepsItOut(GameTestHelper helper) {
        Map<ResourceKey<Level>, BlockPos> middles = CheckpointSitesAccess.deepcharter$middles();
        ResourceKey<Level> here = helper.getLevel().dimension();
        BlockPos settled = middles.get(here);
        TestCleanups.onFinish(helper, () -> {
            if (settled == null) {
                middles.remove(here);
            } else {
                middles.put(here, settled);
            }
        });
        run(helper, 84, shaft -> shaft.load(OreType.IRONIUM, 2), shaft -> {
            if (shaft.held() == 20) {
                middles.put(here, shaft.pod.blockPosition());
                expect(
                        helper,
                        RecoveryUnits.refusal(shaft.level, shaft.pod)
                                .equals(Optional.of(RecoveryUnits.Refusal.CHECKPOINT)),
                        "a pod in the hall draws none");
            }
            if (shaft.freeAt < 0) {
                expect(helper, shaft.held() <= 20 + 20 + SLACK, "it holds on in the hall");
                return false;
            }
            return shaft.ore(OreType.IRONIUM) == 2;
        });
    }

    /** It leaves past the person it held, and not through their eyes. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void itLeavesAPersonOnTheSide(GameTestHelper helper) {
        onFoot(helper, 85, walker -> walker.carry(OreType.IRONIUM, 1), walker -> {
            if (walker.freeAt < 0) {
                return false;
            }
            RecoveryUnit unit = walker.sent();
            Vec3 eyes = walker.person.player().getEyePosition();
            Vec3 off = unit.position().subtract(eyes);
            boolean level = off.y > -1.5 && off.y < 1;
            double across = Math.max(Math.abs(off.x), Math.abs(off.z));
            // It begins at the person, so it has a second to get clear.
            if (level && walker.shaft.age() > walker.freeAt + 20) {
                expect(helper, across > 1.3, "it passes %s beside their eyes", across);
            }
            return off.y > 6;
        });
    }

    /** Once it has let go it stays before the person, and three blows of a bare hand win it all back. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aBareHandWinsTheOreBack(GameTestHelper helper) {
        int stows = RecoveryTuning.DEFAULT.foot().stowTicks();
        onFoot(helper, 87, walker -> walker.carry(OreType.IRONIUM, 3), walker -> {
            if (walker.freeAt < 0) {
                return false;
            }
            ServerPlayer person = walker.person.player();
            int since = walker.shaft.age() - walker.freeAt;
            if (walker.sent().isRemoved()) {
                expect(helper, walker.ore(OreType.IRONIUM) == 3, "all the ore is back in the pack");
                expect(helper, since < stows, "that takes %s ticks", since);
                return walker.shaft.told(walker.person, "foot_takes") && walker.shaft.told(walker.person, "won_back");
            }
            expect(helper, walker.ore(OreType.IRONIUM) < 3, "it has let go with ore");
            double off = walker.sent().position().distanceTo(person.position());
            expect(helper, off < 1, "it does not wait before them: %s blocks off after %s ticks", off, since);
            expect(
                    helper,
                    person.isWithinEntityInteractionRange(walker.sent().getBoundingBox(), 0),
                    "it is out of reach after %s ticks",
                    since);
            // Not before two thirds of that time are over: somebody has to read what they are told first.
            if (since >= stows * 2 / 3 && since % 5 == 0) {
                person.attack(walker.sent());
            }
            return false;
        });
    }

    /** Over somebody in a hole of their own width it comes no nearer than the top of their head, and can be struck. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void inATightHoleItSitsOverThem(GameTestHelper helper) {
        onFoot(
                helper,
                88,
                walker -> {
                    walker.carry(OreType.IRONIUM, 1);
                    BlockPos feet = walker.person.player().blockPosition();
                    for (BlockPos cell : BlockPos.betweenClosed(feet.offset(-1, 0, -1), feet.offset(1, 3, 1))) {
                        if (cell.getX() != feet.getX() || cell.getZ() != feet.getZ()) {
                            // room-carver: a hole in this test's own shaft
                            walker.shaft.level.setBlock(cell, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                        }
                    }
                },
                walker -> {
                    ServerPlayer person = walker.person.player();
                    if (walker.heldAt >= 0 && walker.freeAt < 0) {
                        RecoveryUnit unit = walker.sent();
                        expect(helper, unit.getY() >= person.getBoundingBox().maxY - 0.01, "it is over their head");
                        expect(
                                helper,
                                person.isWithinEntityInteractionRange(unit.getBoundingBox(), 0),
                                "it is out of reach");
                    }
                    return walker.freeAt >= 0 && walker.sent().getY() > person.getY() + 6;
                });
    }

    /** Before somebody who looks at a wall from close by it stays beside the wall, and is not in it. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void beforeAWallItStaysOutOfTheRock(GameTestHelper helper) {
        onFoot(
                helper,
                89,
                walker -> {
                    walker.carry(OreType.IRONIUM, 1);
                    Vec3 wall = Vec3.atLowerCornerOf(walker.shaft.low).add(4.5, 0, 3.5);
                    walker.person.teleportTo(walker.shaft.level, wall, -90f, 0f);
                },
                walker -> walker.freeAt >= 0);
    }
}
