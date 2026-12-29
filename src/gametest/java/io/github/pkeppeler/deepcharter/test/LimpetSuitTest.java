package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.LimpetTest.Dive;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.FLOOR;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.LOGGER;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.SAMPLE;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.SECOND;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.SIDES;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.STILL;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.TUNING;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.Z;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.body;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.dive;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.drilling;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.end;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.expectTold;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.luckySeed;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.spawnMobs;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.suit;
import static io.github.pkeppeler.deepcharter.test.LimpetTest.told;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Limpet;
import io.github.pkeppeler.deepcharter.creature.LimpetTuning;
import io.github.pkeppeler.deepcharter.creature.Limpets;
import io.github.pkeppeler.deepcharter.pod.HullArm;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodLimpets.Grip;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeals;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.suit.SuitLimpetTuning;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.IsolatedBatches;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * More server GameTests for limpets (#921), in {@link LimpetTest}'s rooms and through its helpers: a hand on foot and
 * on a suit, a blast and a hit, Peaceful, and what a parked, wrecked, reloaded or unreadable pod does.
 */
public class LimpetSuitTest {
    /** A person on foot has one off the hull with one blow; one in a seat cannot reach it. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aHandOnFootTakesOneOffTheHullAndASeatedOneCannot(GameTestHelper helper) {
        Dive[] into = {null};
        dive(helper, 8, PodRegistry.PROSPECTOR, Map.of(), 2, into)
                .thenExecute(() -> into[0].grips(-20, HullSpot.LEFT))
                .thenIdle(SECOND)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    dive.pilot().player().attack(body(dive));
                    expect(helper, dive.on() == 1, "a blow from the seat does not reach it");
                    InteractionResult use =
                            dive.pilot().player().interactOn(body(dive), InteractionHand.MAIN_HAND, Vec3.ZERO);
                    expect(
                            helper,
                            use == InteractionResult.PASS && dive.on() == 1,
                            "a seated person's use passes on to what they hold: %s",
                            use);
                    dive.crew.get(1).player().stopRiding();
                    dive.crew.get(1).player().attack(body(dive));
                    expect(helper, dive.on() == 0, "a blow on foot has it off");
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    expectTold(helper, into[0].crew.get(1), "limpet_pried");
                    end(into).run();
                });
    }

    /**
     * On the way to a pod one turns to a person in the water nearer to it. On the suit it doubles the drain once the
     * seal cracks; their own hand takes three pulls, a crewmate's one.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void oneOnASuitDoublesTheDrainUntilAHandHasItOff(GameTestHelper helper) {
        Dive[] into = {null};
        float[] rate = {0};
        long[] sent = {0};
        dive(helper, 9, PodRegistry.BADGER, Map.of(), 3, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    for (int n = 1; n <= 2; n++) {
                        dive.crew.get(n).player().stopRiding();
                    }
                    dive.pilot().setInput(SPRINT);
                })
                .thenIdle(45)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    rate[0] = suit(dive.crew.get(1)).rate();
                    expect(helper, rate[0] > 0, "the suit drains here");
                    expect(helper, dive.sends(dive.pod), "one should come");
                    sent[0] = helper.getTick();
                })
                .thenWaitUntil(() -> {
                    Dive dive = into[0];
                    // It passes within reach of the person it is put beside.
                    dive.limpets().stream()
                            .filter(limpet -> limpet.phase() == Limpet.Phase.SWIM)
                            .forEach(limpet -> limpet.setPos(
                                    dive.crew.get(1).player().position().add(0, 2, 0)));
                    expect(helper, SuitLimpet.on(dive.crew.get(1).player()), "not on the suit yet");
                })
                .thenExecute(() -> {
                    expect(helper, into[0].on() == 0, "it went for the person and not the pod");
                    expect(helper, !SuitLimpet.cracked(into[0].crew.get(1).player()), "it gives a moment first");
                })
                .thenIdle((SuitLimpetTuning.DEFAULT.crackSeconds() + 2) * 20)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    MockPlayer held = dive.crew.get(1);
                    expectTold(helper, held, "limpet_suit");
                    expectTold(helper, held, "limpet_suit_cracks");
                    expect(
                            helper,
                            Math.abs(suit(held).rate() - rate[0] * SuitLimpetTuning.DEFAULT.drain()) < 0.01,
                            "the suit drains twice as fast: %s against %s",
                            suit(held).rate(),
                            rate[0]);
                    for (int pull = 1; pull <= SuitLimpetTuning.DEFAULT.pulls(); pull++) {
                        expect(helper, SuitLimpet.on(held.player()), "it is still on before pull %s", pull);
                        held.player().attack(body(dive));
                    }
                    expect(helper, !SuitLimpet.on(held.player()), "the last pull has it off");
                    SuitLimpet.settle(held.player());
                })
                .thenIdle(SECOND)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    dive.crew.get(2).player().attack(body(dive));
                    expect(helper, !SuitLimpet.on(dive.crew.get(1).player()), "a crewmate has it off in one");
                    SuitLimpet.settle(dive.crew.get(1).player());
                    dive.pilot().releaseInput();
                    dive.pod.setPos(dive.x + 0.5, FLOOR, Z + 0.5);
                    expect(helper, dive.crew.get(1).player().startRiding(dive.pod), "they get back in");
                })
                .thenIdle(SECOND)
                .thenExecute(() -> {
                    expect(helper, !SuitLimpet.on(into[0].crew.get(1).player()), "it lets go at the hatch");
                    end(into).run();
                });
    }

    /** What is on a suit survives a save, so a relog is no way out, and goes with the life that had it. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aSuitsLimpetOutlastsARelogAndNotADeath(GameTestHelper helper) {
        Dive[] into = {null};
        dive(helper, 24, PodRegistry.POD, Map.of(), 1, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    dive.pilot().player().stopRiding();
                    SuitLimpet.settle(dive.pilot().player());
                })
                .thenIdle(SECOND)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    ServerPlayer player = dive.pilot().player();
                    TagValueOutput saved =
                            TagValueOutput.createWithContext(ProblemReporter.DISCARDING, dive.level.registryAccess());
                    player.saveWithoutId(saved);
                    player.setAttached(SuitLimpet.STATE, null);
                    expect(helper, !SuitLimpet.on(player), "cleared, so that the load has to bring it");
                    player.load(TagValueInput.create(
                            ProblemReporter.DISCARDING, dive.level.registryAccess(), saved.buildResult()));
                    expect(helper, SuitLimpet.on(player), "it is still on after the relog");
                    // The use button pulls as the attack button does.
                    for (int pull = 1; pull <= SuitLimpetTuning.DEFAULT.pulls(); pull++) {
                        expect(helper, SuitLimpet.on(player), "it is still on before pull %s", pull);
                        player.interactOn(body(dive), InteractionHand.MAIN_HAND, Vec3.ZERO);
                    }
                    expect(helper, !SuitLimpet.on(player), "the use button has it off too");
                    SuitLimpet.settle(player);
                    player.kill(dive.level);
                    ServerPlayer again =
                            dive.level.getServer().getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
                    expect(helper, !SuitLimpet.on(again), "the next life starts with a clean suit");
                    end(into).run();
                });
    }

    /** A blast shuts one that is on its way, and does nothing to one that is sealed on, nor through it to the hull. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aBlastShutsOneOnItsWayAndMovesNoneThatIsSealedOn(GameTestHelper helper) {
        Dive[] into = {null};
        drilling(dive(helper, 25, PodRegistry.BADGER, Map.of(), 1, into), into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.sends(dive.pod), "one should come");
                    PodLimpets.settle(dive.pod, HullSpot.LEFT);
                })
                .thenIdle(LimpetTuning.DEFAULT.stirTicks() + 5)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    Limpet coming = dive.limpets().stream()
                            .filter(limpet -> limpet.phase() == Limpet.Phase.SWIM)
                            .findFirst()
                            .orElseThrow(() -> failure(helper, "one should be on its way: %s", dive.limpets()));
                    float hull = dive.pod.hull();
                    PodCharge.hurtCreatures(
                            dive.level, dive.pod.getBoundingBox().inflate(8), 8);
                    expect(
                            helper,
                            coming.phase() == Limpet.Phase.SHUT,
                            "a blast shuts the one on its way: %s",
                            coming.phase());
                    expect(helper, dive.on() == 1 && body(dive).isAlive(), "the sealed one stays");
                    expect(helper, dive.pod.hull() == hull, "and the hull pays nothing for it");
                    end(into).run();
                });
    }

    /** A hit on one that is on its way shuts it: it sinks, drops nothing and leaves no kill. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aHitOnItsWayShutsIt(GameTestHelper helper) {
        Dive[] into = {null};
        drilling(dive(helper, 21, PodRegistry.BADGER, Map.of(), 1, into), into)
                .thenExecute(() -> expect(helper, into[0].sends(into[0].pod), "one should come"))
                .thenIdle(LimpetTuning.DEFAULT.stirTicks() + 5)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    Limpet limpet = dive.limpets().getFirst();
                    expect(helper, limpet.phase() == Limpet.Phase.SWIM, "it is on its way: %s", limpet.phase());
                    limpet.hurtServer(
                            dive.level,
                            dive.level.damageSources().playerAttack(dive.pilot().player()),
                            50f);
                    expect(
                            helper,
                            limpet.isAlive() && limpet.phase() == Limpet.Phase.SHUT,
                            "a hit shuts it and no more: %s",
                            limpet.phase());
                })
                .thenIdle(60)
                .thenExecute(() -> {
                    expect(helper, into[0].on() == 0, "it never gets there");
                    end(into).run();
                });
    }

    /** Digging by hand under water draws one to the person; what a dead person had dug is not the next life's. */
    @GameTest(environment = IsolatedBatches.LIMPET_DIGGING, maxTicks = MAX_TICKS)
    public void diggingByHandDrawsOneToThePerson(GameTestHelper helper) {
        Dive[] into = {null};
        LimpetTuning tuning = LimpetTuning.DEFAULT;
        TestCleanups.onFinish(helper, () -> spawnMobs(helper, false));
        dive(helper, 22, PodRegistry.POD, Map.of(), 2, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    spawnMobs(helper, true);
                    ServerPlayer player = dive.pilot().player();
                    player.stopRiding();
                    dive.pilot().teleportTo(dive.level, new Vec3(dive.x + 6.5, FLOOR, Z + 0.5), 0f, 0f);
                    player.getInventory().setItem(0, new ItemStack(Items.NETHERITE_PICKAXE));
                    player.getInventory().setSelectedSlot(0);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    ServerPlayer player = dive.pilot().player();
                    int before = tuning.warmTicks() / tuning.digTicks();
                    for (int n = 0; n < before; n++) {
                        // Lucky each time: only the warmth it has not reached keeps one away.
                        Limpets.seed(player, RandomSource.create(luckySeed()));
                        dig(helper, dive, player, n);
                    }
                    expect(helper, dive.limpets().isEmpty(), "none comes in the first %s ticks", tuning.warmTicks());
                    for (int n = before; n < 3 * before && dive.limpets().isEmpty(); n++) {
                        Limpets.seed(player, RandomSource.create(luckySeed()));
                        dig(helper, dive, player, n);
                    }
                    expect(
                            helper,
                            dive.limpets().size() == 1 && !told(dive.pilot().actionBarMessages(), "limpet_settles"),
                            "one comes for the person: %s",
                            dive.limpets());
                    dive.limpets().forEach(limpet -> limpet.discard());
                    // A respawned player has the id of the one who died: a second person, for this moment.
                    ServerPlayer next = dive.crew.get(1).player();
                    int own = next.getId();
                    next.setId(player.getId());
                    int dug = 0;
                    try {
                        while (dug < 3 * before && dive.limpets().isEmpty()) {
                            Limpets.seed(next, RandomSource.create(luckySeed()));
                            dig(helper, dive, next, dug++);
                        }
                    } finally {
                        next.setId(own);
                    }
                    expect(
                            helper,
                            !dive.limpets().isEmpty() && dug > before,
                            "a new life starts cold: one came after %s blocks, %s are warm: %s",
                            dug,
                            before,
                            dive.limpets());
                    end(into).run();
                });
    }

    /** Has {@code player} dig the {@code n}th block of the floor's bed, put back first. */
    private static void dig(GameTestHelper helper, Dive dive, ServerPlayer player, int n) {
        BlockPos cell = new BlockPos(dive.x + 5 + n % 3, FLOOR - 1, Z - 1 + n / 3 % 3);
        dive.level.setBlock(cell, Blocks.DIRT.defaultBlockState(), STILL);
        expect(helper, player.gameMode.destroyBlock(cell), "the block at %s should break", cell);
    }

    /** On Peaceful none comes, one on its way is gone, and hull and suit are shed of theirs. */
    @GameTest(environment = IsolatedBatches.LIMPET_PEACEFUL, maxTicks = MAX_TICKS)
    public void onPeacefulThereAreNone(GameTestHelper helper) {
        Dive[] into = {null};
        MinecraftServer server = helper.getLevel().getServer();
        Difficulty before = server.getWorldData().getDifficulty();
        TestCleanups.onFinish(helper, () -> {
            server.setDifficulty(before, true);
            spawnMobs(helper, false);
        });
        dive(helper, 23, PodRegistry.PROSPECTOR, Map.of(ComponentTrack.FUEL_TANK, 2), 2, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    dive.crew.get(1).player().stopRiding();
                    dive.pilot().setInput(SPRINT);
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.sends(dive.pod), "one should come");
                    PodLimpets.settle(dive.pod, HullSpot.TOP);
                    SuitLimpet.settle(dive.crew.get(1).player());
                    server.setDifficulty(Difficulty.PEACEFUL, true);
                    spawnMobs(helper, true);
                    Limpets.seed(dive.pod, RandomSource.create(luckySeed()));
                })
                .thenIdle(2 * SECOND)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.on() == 0, "the hull has none");
                    expect(helper, !SuitLimpet.on(dive.crew.get(1).player()), "the suit has none");
                    expect(helper, dive.limpets().isEmpty(), "none is about: %s", dive.limpets());
                })
                .thenIdle(LimpetTuning.DEFAULT.warmTicks() + LimpetTuning.DEFAULT.checkTicks())
                .thenExecute(() -> {
                    expect(helper, into[0].pod.drilling(), "the pod should still drill");
                    expect(helper, into[0].limpets().isEmpty(), "none comes: %s", into[0].limpets());
                    end(into).run();
                });
    }

    /** With nobody aboard their time stands still, and a wreck has none. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aParkedPodIsAsItWasLeftAndAWreckIsShedOfThem(GameTestHelper helper) {
        Dive[] into = {null};
        List<Grip> left = new ArrayList<>();
        dive(helper, 10, PodRegistry.POD, Map.of(), 1, into)
                .thenExecute(() -> {
                    into[0].grips(TUNING.pressSeconds(), HullSpot.LEFT, HullSpot.RIGHT);
                    into[0].pilot().player().stopRiding();
                    left.addAll(PodLimpets.of(into[0].pod).grips());
                })
                .thenIdle(80)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(
                            helper,
                            PodLimpets.of(dive.pod).grips().equals(left) && dive.pod.hull() == dive.pod.maxHull(),
                            "a parked pod loses nothing: %s, hull %s",
                            PodLimpets.of(dive.pod),
                            dive.pod.hull());
                    expect(
                            helper,
                            dive.limpets().size() == 2,
                            "two bodies, not %s",
                            dive.limpets().size());
                    dive.pod.damageHull(dive.pod.maxHull());
                    expect(helper, dive.on() == 0, "a wreck has none");
                    expect(helper, PodLimpets.free(dive.pod).isEmpty(), "and none can settle on it");
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(
                            helper,
                            dive.limpets().stream().allMatch(limpet -> limpet.phase() == Limpet.Phase.SHUT),
                            "the bodies fall off a wreck");
                    end(into).run();
                });
    }

    /** Two crews side by side: each pod draws its own, and what is at large in one place is capped for them all. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void twoCrewsNearEachOtherEachDrawTheirOwn(GameTestHelper helper) {
        Dive[] into = {null};
        PodEntity[] other = {null};
        dive(helper, 11, PodRegistry.POD, Map.of(), 2, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    PodEntity pod = dive.another(8.5);
                    expect(helper, dive.crew.get(1).player().startRiding(pod), "the second crew boards its own");
                    other[0] = pod;
                    dive.crew.forEach(mock -> mock.setInput(SPRINT));
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.sends(dive.pod), "one for the first");
                    expect(helper, dive.sends(other[0]), "one for the second");
                    expect(
                            helper,
                            dive.limpets().size() == 2,
                            "two in all, not %s",
                            dive.limpets().size());
                })
                .thenWaitUntil(() -> expect(
                        helper,
                        into[0].on() == 1 && PodLimpets.of(other[0]).grips().size() == 1,
                        "each has one, the first %s and the second %s",
                        into[0].on(),
                        PodLimpets.of(other[0]).grips().size()))
                .thenExecute(() -> {
                    Dive dive = into[0];
                    // The place is full of others' on their way: none is sent to either.
                    for (int n = 0; n < LimpetTuning.DEFAULT.areaCap(); n++) {
                        Limpet limpet = TestEntities.mob(CreatureRegistry.LIMPET, dive.level);
                        limpet.setNoAi(true);
                        limpet.setPos(dive.x - 8.0 + n, FLOOR + 6, Z + 6);
                        dive.level.addFreshEntity(limpet);
                    }
                    expect(helper, !dive.sends(dive.pod) && !dive.sends(other[0]), "a full place sends no more");
                    other[0].discard();
                    end(into).run();
                });
    }

    /** It is the pod whose drill drew it that gets it, though an empty pod stands nearer to where it swims by. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void anEmptyPodBesideTheDrillGetsNone(GameTestHelper helper) {
        Dive[] into = {null};
        PodEntity[] empty = {null};
        dive(helper, 18, PodRegistry.POD, Map.of(), 1, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    empty[0] = dive.another(4.5);
                    dive.pilot().setInput(SPRINT);
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.sends(dive.pod), "one should come to the drill");
                    // Put so that the empty pod is the nearer of the two.
                    dive.limpets().getFirst().setPos(dive.x + 8.5, FLOOR + 1, Z + 0.5);
                })
                .thenWaitUntil(() -> expect(helper, into[0].on() == 1, "nothing on the working pod yet"))
                .thenExecute(() -> {
                    expect(helper, PodLimpets.of(empty[0]).grips().isEmpty(), "the empty pod has none");
                    empty[0].discard();
                    end(into).run();
                });
    }

    /** The weakest pod there is, a stock Mole, whose crew does nothing: over 90 s from the knock with one limpet. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS + 2000)
    public void oneLeftOnAStockMoleLeavesAMinuteAndAHalf(GameTestHelper helper) {
        leftOn(helper, 16, 90, HullSpot.LEFT);
    }

    /** Three that knock at once, which takes three that nobody answered. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS + 2000)
    public void threeLeftOnAStockMoleLeaveOverAMinute(GameTestHelper helper) {
        leftOn(helper, 17, 60, SIDES);
    }

    private static void leftOn(GameTestHelper helper, int index, int atLeast, HullSpot... spots) {
        Dive[] into = {null};
        long[] knocked = {0};
        dive(helper, index, PodRegistry.POD, Map.of(), 1, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    // The cab leaks for the depth alone, and this is about the pod.
                    dive.pilot().player().setPermanentlyInvulnerable(true);
                    // The first ever gives longer: this crew has had it.
                    PodLimpets.settle(dive.pod, HullSpot.LEFT);
                    PodLimpets.pry(dive.pod, HullSpot.LEFT);
                    for (HullSpot spot : spots) {
                        PodLimpets.settle(dive.pod, spot);
                    }
                    knocked[0] = helper.getTick();
                })
                .thenWaitUntil(() -> expect(helper, Wrecks.isWreck(into[0].pod), "the pod still works"))
                .thenExecute(() -> {
                    long seconds = (helper.getTick() - knocked[0]) / 20;
                    LOGGER.info(
                            "[limpets] {} left on a stock Mole: a wreck {} s after the knock", spots.length, seconds);
                    expect(helper, seconds >= atLeast, "%s s from the knock to the wreck is too few", seconds);
                    end(into).run();
                });
    }

    /** What is on a hull is kept by a save and a load, and grows its bodies again; and they go when the pod does. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aHullsLimpetsSurviveASaveAndALoad(GameTestHelper helper) {
        Dive[] into = {null};
        dive(helper, 12, PodRegistry.PROSPECTOR, Map.of(), 1, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    dive.grips(3, HullSpot.LEFT, HullSpot.BACK);
                    dive.pilot().player().stopRiding();
                    PodLimpets.State before = PodLimpets.of(dive.pod);
                    dive.pod = reload(dive);
                    expect(
                            helper,
                            PodLimpets.of(dive.pod).equals(before),
                            "the pod loads with %s, it had %s",
                            PodLimpets.of(dive.pod),
                            before);
                })
                .thenIdle(SECOND + 2)
                .thenExecute(() -> {
                    long bodies = into[0].limpets().stream()
                            .filter(limpet -> limpet.phase() == Limpet.Phase.HULL)
                            .count();
                    expect(helper, bodies == 2, "each has a body again, there are %s", bodies);
                    into[0].pod.discard();
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    expect(
                            helper,
                            into[0].limpets().stream().noneMatch(limpet -> limpet.phase() == Limpet.Phase.HULL),
                            "a pod that is gone leaves none hanging");
                    end(into).run();
                });
    }

    /** Saves the pod, removes it and loads it again where it was, as its chunk's going and coming does. */
    private static PodEntity reload(Dive dive) {
        TagValueOutput output =
                TagValueOutput.createWithContext(ProblemReporter.DISCARDING, dive.level.registryAccess());
        dive.pod.saveWithoutId(output);
        dive.pod.discard();
        PodEntity loaded = (PodEntity) EntityType.create(
                        PodRegistry.PROSPECTOR,
                        TagValueInput.create(
                                ProblemReporter.DISCARDING, dive.level.registryAccess(), output.buildResult()),
                        dive.level,
                        EntitySpawnReason.LOAD)
                .orElseThrow(() -> failure(dive.helper, "the saved pod did not load"));
        dive.level.addFreshEntity(loaded);
        return loaded;
    }

    /** Data of a newer build: nothing throws, nothing cracks, none settles and nothing is written over it. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void unreadableLimpetsAreNoneAndAreKept(GameTestHelper helper) {
        Dive[] into = {null};
        dive(helper, 13, PodRegistry.POD, Map.of(), 2, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    UnreadableChecks.makeUnreadable(dive.pod, PodLimpets.STATE);
                    UnreadableChecks.makeUnreadable(dive.crew.get(1).player(), SuitLimpet.STATE);
                    UnreadableChecks.assertNoThrow(
                            helper,
                            "limpets",
                            Map.of(
                                    "pod tick", () -> dive.pod.tick(),
                                    "press", () -> HullArm.press(dive.pod),
                                    "seal", () -> PodSeals.leak(dive.pod)));
                })
                .thenIdle(45)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(
                            helper,
                            PodLimpets.free(dive.pod).isEmpty()
                                    && !SuitLimpet.canSettle(dive.crew.get(1).player()),
                            "none can settle on what cannot be read");
                    expect(
                            helper,
                            dive.pod.getAttached(PodLimpets.STATE) instanceof Versioned.Unreadable
                                    && dive.crew.get(1).player().getAttached(SuitLimpet.STATE)
                                            instanceof Versioned.Unreadable,
                            "the data is still as it was read");
                    end(into).run();
                });
    }
}
