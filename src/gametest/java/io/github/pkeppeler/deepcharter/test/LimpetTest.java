package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.Limpet;
import io.github.pkeppeler.deepcharter.creature.LimpetTuning;
import io.github.pkeppeler.deepcharter.creature.Limpets;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.ArmPayload;
import io.github.pkeppeler.deepcharter.pod.HullArm;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpetTuning;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodLimpets.Grip;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeals;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.suit.SuitLimpetTuning;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.IsolatedBatches;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for limpets (#921), in flooded rooms cut in layer 4's siltstone: a working drill draws one, which
 * seals on and knocks before it costs anything; its crack leaks through the cab's own seals, and then the water takes
 * hull, more with each; and every way off works: the operator's arm, leaving the water, a hot hull, a hand on foot.
 * Then the same on a suit, and what a parked, wrecked, reloaded or unreadable pod does.
 */
public class LimpetTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(LimpetTest.class);
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int LAYER = 4;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 900;
    private static final PodLimpetTuning TUNING = PodLimpetTuning.DEFAULT;
    /** The first room's middle; each test's is 64 on from the one before, as {@code TestSiteTable} claims them. */
    private static final int X = 26432;

    private static final int Z = 30432;
    private static final int STEP = 64;
    private static final int HALF = 12;
    private static final int HEIGHT = 12;
    /** Rows of rock under the floor: more than a drill bores while a limpet comes. */
    private static final int BED = 24;

    private static final int FLOOR = TestLayers.worldY(LAYER, 150);
    private static final int CHUNK = 16;
    /** Still water, waking no neighbour. */
    private static final int STILL = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** Three at once, each where the open water of a room is. */
    private static final HullSpot[] SIDES = {HullSpot.LEFT, HullSpot.RIGHT, HullSpot.BACK};

    /** One step of the limpets' clock, and a tick to spare. */
    private static final int SECOND = 21;

    /** Ticks one may take from the rock to the hull: its stirring, and the room's width at its pace. */
    private static final int COMING_TICKS = 400;

    private static final Input SPRINT_ROUND = new Input(true, false, true, false, false, false, true);

    /** A flooded room, its crew and their pod. */
    private static final class Dive {
        final GameTestHelper helper;
        final ServerLevel level;
        final int x;
        final List<MockPlayer> crew = new ArrayList<>();
        PodEntity pod;
        boolean ready;

        Dive(GameTestHelper helper, int x, EntityType<PodEntity> type) {
            this.helper = helper;
            this.level = TestLayers.level(helper, LAYER);
            this.x = x;
            this.pod = TestEntities.create(type, level);
        }

        void fill(Block fill) {
            for (BlockPos cell :
                    BlockPos.betweenClosed(x - HALF, FLOOR, Z - HALF, x + HALF, FLOOR + HEIGHT, Z + HALF)) {
                level.setBlock(cell, fill.defaultBlockState(), STILL);
            }
        }

        /** Fills the room to over the pod's roof with {@code fill}, but for a bore 3 wide round the pod. */
        void bore(Block fill) {
            for (BlockPos cell : BlockPos.betweenClosed(x - HALF, FLOOR, Z - HALF, x + HALF, FLOOR + 6, Z + HALF)) {
                if (Math.abs(cell.getX() - x) > 1 || Math.abs(cell.getZ() - Z) > 1) {
                    level.setBlock(cell, fill.defaultBlockState(), STILL);
                }
            }
        }

        MockPlayer pilot() {
            return crew.getFirst();
        }

        List<Limpet> limpets() {
            return List.copyOf(
                    level.getEntities(CreatureRegistry.LIMPET, limpet -> Math.abs(limpet.getX() - x) <= STEP / 2.0));
        }

        /**
         * Puts the pod's limpets in the state given, each {@code pastCrack} seconds past its crack (or short of it),
         * the cab leaking for as long.
         */
        void grips(int pastCrack, HullSpot... spots) {
            List<Grip> grips = Arrays.stream(spots)
                    .map(spot -> new Grip(spot, TUNING.crackSeconds() + pastCrack, TUNING.crackSeconds()))
                    .toList();
            pod.setAttached(PodLimpets.STATE, Versioned.of(new PodLimpets.State(grips, 0, 0, Math.max(0, pastCrack))));
        }

        /** Whether one comes when {@code source} is sent one. */
        boolean sends(PodEntity source) {
            int before = limpets().size();
            Limpets.send(level, source, level.getRandom());
            return limpets().size() > before;
        }

        /** Puts a second pod, with fuel and nobody aboard, {@code east} blocks east of the middle. */
        PodEntity another(double east) {
            PodEntity other = TestEntities.create(PodRegistry.POD, level);
            other.setPos(x + east, FLOOR, Z + 0.5);
            other.setFuel(100f);
            level.addFreshEntity(other);
            return other;
        }

        int on() {
            return PodLimpets.of(pod).grips().size();
        }

        void clearUp() {
            limpets().forEach(limpet -> limpet.discard());
            pod.discard();
            crew.forEach(MockPlayer::leave);
        }
    }

    /**
     * A pod of {@code type} with {@code parts} on the floor of room {@code index}, {@code crew} aboard. The sequence
     * returned goes on once all of it stands.
     */
    private static GameTestSequence dive(
            GameTestHelper helper,
            int index,
            EntityType<PodEntity> type,
            Map<ComponentTrack, Integer> parts,
            int crew,
            Dive[] into) {
        Dive dive = new Dive(helper, X + index * STEP, type);
        into[0] = dive;
        for (int n = 0; n < crew; n++) {
            MockPlayer mock = MockPlayers.join(helper, "limpet-" + index + "-" + n);
            // Safe from the rock they wait in until the room is cut.
            mock.player().setGameMode(GameType.CREATIVE);
            mock.teleportTo(dive.level, new Vec3(dive.x + 0.5, FLOOR, Z + 0.5), 0f, 0f);
            dive.crew.add(mock);
        }
        CharterId charter =
                TestCharters.found(helper, dive.level.getServer(), dive.pilot().player());
        for (MockPlayer mock : dive.crew.subList(1, crew)) {
            TestCharters.join(
                    helper, dive.level.getServer(), charter, dive.pilot().player(), mock.player());
        }
        List<BlockPos> chunks = new ArrayList<>();
        for (int dx = -CHUNK; dx <= CHUNK; dx += CHUNK) {
            for (int dz = -CHUNK; dz <= CHUNK; dz += CHUNK) {
                chunks.add(new BlockPos(dive.x + dx, FLOOR, Z + dz));
            }
        }
        FarChunks.awaitAllEntityTicking(helper, dive.level, chunks, () -> {
            RoomCarver.carve(
                    dive.level,
                    dive.x - HALF - 1,
                    dive.x + HALF + 1,
                    FLOOR - BED,
                    FLOOR + HEIGHT + 1,
                    Z - HALF - 1,
                    Z + HALF + 1,
                    LayerBlocks.SILTSTONE);
            dive.fill(Blocks.WATER);
            PodEntity pod = dive.pod;
            pod.setPos(dive.x + 0.5, FLOOR, Z + 0.5);
            pod.setFuel(100f);
            dive.level.addFreshEntity(pod);
            PodComponents.register(pod, charter);
            parts.forEach((track, tier) ->
                    PodComponents.install(pod, ComponentItems.mint(dive.level.getServer(), track, tier, charter)));
            pod.setHull(pod.maxHull());
            pod.setOnGround(true);
            for (int n = 0; n < crew; n++) {
                MockPlayer mock = dive.crew.get(n);
                mock.player().setGameMode(GameType.SURVIVAL);
                if (n < pod.chassis().seats()) {
                    expect(
                            helper,
                            mock.player().startRiding(pod),
                            "%s could not board",
                            mock.player().getScoreboardName());
                } else {
                    mock.teleportTo(dive.level, new Vec3(dive.x + 5.5, FLOOR, Z - 4.5), 0f, 0f);
                }
            }
            dive.ready = true;
        });
        return helper.startSequence()
                .thenWaitUntil(() -> expect(helper, dive.ready, "the room is not ready"))
                .thenIdle(5);
    }

    /** The pilot holds the drill's key until the drill has started. */
    private static GameTestSequence drilling(GameTestSequence sequence, Dive[] into) {
        return sequence.thenExecute(() -> into[0].pilot().setInput(SPRINT)).thenIdle(10);
    }

    /** The pilot's gauges say {@code key}, so the action bar, which would lie over them, must not. */
    private static void expectLeftToGauges(GameTestHelper helper, Dive dive, String key) {
        expect(
                helper,
                !told(dive.pilot().actionBarMessages(), key),
                "the pilot's gauges say %s, and the action bar would lie over them",
                key);
    }

    /** Whether a press sends the arm out. */
    private static boolean swings(PodEntity pod) {
        Optional<HullArm.Swing> before = HullArm.swing(pod);
        HullArm.press(pod);
        return !HullArm.swing(pod).equals(before);
    }

    private static Runnable end(Dive[] dive) {
        return () -> {
            dive[0].clearUp();
            dive[0].helper.succeed();
        };
    }

    private static boolean told(List<Component> lines, String key) {
        return lines.stream()
                .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("creature.deepcharter." + key));
    }

    private static void expectTold(GameTestHelper helper, MockPlayer who, String key) {
        expect(
                helper,
                told(who.actionBarMessages(), key),
                "%s should be told %s, was told %s",
                who.player().getScoreboardName(),
                key,
                who.actionBarMessages());
    }

    private static Limpet body(Dive dive) {
        List<Limpet> bodies = dive.limpets().stream()
                .filter(limpet -> limpet.phase().sealed())
                .toList();
        if (bodies.isEmpty()) {
            throw failure(dive.helper, "nothing sits on the pod or the suit, there are %s", dive.limpets());
        }
        return bodies.getFirst();
    }

    /**
     * The first of all: it stirs on the rock before it comes, both crew hear it knock and are told in full what it is,
     * and it has cracked nothing for as long as a first one gives.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aWorkingDrillDrawsOneThatSealsOnAndKnocksBeforeItCosts(GameTestHelper helper) {
        Dive[] into = {null};
        long[] sent = {0};
        drilling(dive(helper, 0, PodRegistry.BADGER, Map.of(ComponentTrack.HULL, 3), 2, into), into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.pod.drilling(), "the pod should be drilling");
                    expect(helper, dive.sends(dive.pod), "one should come from the room's rock");
                    expect(helper, !dive.sends(dive.pod), "only one comes to a pod at a time");
                    sent[0] = helper.getTick();
                    Limpet limpet = dive.limpets().getFirst();
                    expect(helper, limpet.phase() == Limpet.Phase.ROCK, "it starts on the rock, %s", limpet.phase());
                    expect(
                            helper,
                            limpet.distanceTo(dive.pod) >= LimpetTuning.DEFAULT.minBlocks() - 2,
                            "it starts off the pod, %s away",
                            limpet.distanceTo(dive.pod));
                })
                .thenWaitUntil(() -> {
                    expect(
                            helper,
                            helper.getTick() - sent[0] < COMING_TICKS,
                            "it never got there: %s",
                            into[0].limpets());
                    expect(helper, into[0].on() == 1, "nothing on the hull yet");
                })
                .thenExecute(() -> {
                    Dive dive = into[0];
                    long took = helper.getTick() - sent[0];
                    expect(
                            helper,
                            took > LimpetTuning.DEFAULT.stirTicks() + 20,
                            "there are seconds of warning, it took %s ticks",
                            took);
                    Grip grip = PodLimpets.of(dive.pod).grips().getFirst();
                    expect(
                            helper,
                            grip.cracksAt() == TUNING.firstCrackSeconds() && !grip.cracked(),
                            "a crew's first gives them longer, and costs nothing yet: %s",
                            grip);
                    expect(helper, PodSeals.leak(dive.pod) == PodSeals.Leak.SEALED, "the seals still hold");
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    for (MockPlayer mock : dive.crew) {
                        expectTold(helper, mock, "limpet_comes");
                        expect(
                                helper,
                                !told(mock.actionBarMessages(), "limpet_settles"),
                                "the chat line says it: no second one lies over it");
                        expect(
                                helper,
                                told(mock.chatMessages(), "limpet_first"),
                                "the first is explained in chat, got %s",
                                mock.chatMessages());
                        expect(
                                helper,
                                mock.soundsHeard()
                                        .contains(DeepSound.CREATURE_LIMPET_KNOCK
                                                .event()
                                                .location()),
                                "the knock is heard aboard, heard %s",
                                mock.soundsHeard());
                    }
                    Limpet body = body(dive);
                    Vec3 spot = body.spot().hold(dive.pod);
                    expect(
                            helper,
                            body.position().distanceTo(spot) < 0.5,
                            "it sits on its spot %s, it is at %s",
                            spot,
                            body.position());
                    // The next is no longer the first.
                    HullSpot next = PodLimpets.free(dive.pod).getFirst();
                    PodLimpets.settle(dive.pod, next);
                    expect(
                            helper,
                            PodLimpets.of(dive.pod).grips().getLast().cracksAt() == TUNING.crackSeconds(),
                            "a crew that knows them gets the usual time");
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    expectTold(helper, into[0].crew.get(1), "limpet_settles");
                    expectLeftToGauges(helper, into[0], "limpet_settles");
                    end(into).run();
                });
    }

    /**
     * A limpet is drawn by a drill's heat, not by the dark or by noise (#2469): a flare burning on the pod and a decoy
     * sounding off to one side leave it coming for the hull.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void neitherAFlareNorADecoyTurnsOneAside(GameTestHelper helper) {
        Dive[] into = {null};
        long[] sent = {0};
        drilling(dive(helper, 27, PodRegistry.BADGER, Map.of(ComponentTrack.HULL, 3), 2, into), into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.sends(dive.pod), "one should come from the room's rock");
                    sent[0] = helper.getTick();
                    long until = dive.level.getGameTime() + MAX_TICKS;
                    BlockPos flare = dive.pod.blockPosition().offset(3, 0, 0);
                    dive.level.setBlock(flare, RepairRegistry.FLARE_LIGHT.defaultBlockState(), STILL);
                    DrawSources.addFlare(dive.level, flare, RepairRegistry.FLARE_LIGHT, 10, until);
                    DrawSources.addDecoy(dive.level, dive.pod.position().add(6, 1, 6), 40, until);
                })
                .thenWaitUntil(() -> {
                    expect(
                            helper,
                            helper.getTick() - sent[0] < COMING_TICKS,
                            "it never got there: %s",
                            into[0].limpets());
                    expect(helper, into[0].on() == 1, "nothing on the hull yet");
                })
                .thenExecute(() -> {
                    DrawSources.removeDecoy(
                            into[0].level, into[0].pod.position().add(6, 1, 6));
                    end(into).run();
                });
    }

    /**
     * The drilling itself brings them, through the pod's own tick: none in the first {@link LimpetTuning#warmTicks()}
     * of it, however the chance falls, and then one at the first roll that comes up; none at all with {@code
     * spawn_mobs} off. The rule is the server's, so this runs in a batch of its own.
     */
    @GameTest(environment = IsolatedBatches.LIMPET_CADENCE, maxTicks = MAX_TICKS)
    public void drillingUnderWaterBringsOneOnlyAfterItsWarmth(GameTestHelper helper) {
        Dive[] into = {null};
        long[] began = {0};
        int warm = LimpetTuning.DEFAULT.warmTicks();
        TestCleanups.onFinish(helper, () -> spawnMobs(helper, false));
        dive(helper, 14, PodRegistry.POD, Map.of(ComponentTrack.FUEL_TANK, 2), 1, into)
                .thenExecute(() -> {
                    spawnMobs(helper, true);
                    Limpets.seed(into[0].pod, RandomSource.create(luckySeed()));
                    into[0].pilot().setInput(SPRINT);
                    began[0] = helper.getTick();
                })
                .thenIdle(10)
                .thenExecute(() -> expect(helper, into[0].pod.drilling(), "the pod should drill"))
                .thenWaitUntil(() -> expect(helper, !into[0].limpets().isEmpty(), "none has come yet"))
                .thenExecute(() -> {
                    Dive dive = into[0];
                    long took = helper.getTick() - began[0];
                    expect(helper, took > warm, "none comes in the first %s ticks, one came at %s", warm, took);
                    spawnMobs(helper, false);
                    dive.limpets().forEach(limpet -> limpet.discard());
                    Limpets.seed(dive.pod, RandomSource.create(luckySeed()));
                    dive.pod.setPos(dive.x + 0.5, FLOOR, Z + 0.5);
                })
                .thenIdle(2 * LimpetTuning.DEFAULT.checkTicks())
                .thenExecute(() -> {
                    expect(helper, into[0].pod.drilling(), "the pod should still drill");
                    expect(helper, into[0].limpets().isEmpty(), "spawn_mobs is off, so none may come");
                    end(into).run();
                });
    }

    /** A seed whose first roll sends one, whatever the zone. */
    private static long luckySeed() {
        for (long seed = 0; seed < 10_000; seed++) {
            if (RandomSource.create(seed).nextDouble() < LimpetTuning.DEFAULT.chance(0)) {
                return seed;
            }
        }
        throw new IllegalStateException("no seed rolls under " + LimpetTuning.DEFAULT.chance(0));
    }

    private static void spawnMobs(GameTestHelper helper, boolean on) {
        MinecraftServer server = helper.getLevel().getServer();
        server.getGameRules().set(GameRules.SPAWN_MOBS, on, server);
    }

    /**
     * None starts from rock with no way through the water to the drill: a pod walled in draws none from the water
     * behind the wall, and one through a gap in it.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noneComesFromWaterThatDoesNotReachThePod(GameTestHelper helper) {
        Dive[] into = {null};
        dive(helper, 15, PodRegistry.POD, Map.of(), 1, into).thenExecute(() -> {
            Dive dive = into[0];
            for (BlockPos cell : BlockPos.betweenClosed(dive.x - 5, FLOOR, Z - 5, dive.x + 5, FLOOR + 5, Z + 5)) {
                if (Math.abs(cell.getX() - dive.x) == 5 || Math.abs(cell.getZ() - Z) == 5 || cell.getY() == FLOOR + 5) {
                    dive.level.setBlock(cell, LayerBlocks.SILTSTONE.defaultBlockState(), STILL);
                }
            }
            for (int n = 0; n < 5; n++) {
                expect(helper, !dive.sends(dive.pod), "it can swim to no pod behind a wall");
            }
            for (BlockPos cell : BlockPos.betweenClosed(dive.x + 5, FLOOR + 1, Z - 1, dive.x + 5, FLOOR + 3, Z + 1)) {
                dive.level.setBlock(cell, Blocks.WATER.defaultBlockState(), STILL);
            }
            boolean came = false;
            for (int n = 0; n < 5 && !came; n++) {
                came = dive.sends(dive.pod);
            }
            expect(helper, came, "one should come through the gap");
            end(into).run();
        });
    }

    /** One on its way stops where it is when the drill does, and after a while of quiet gives up. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aPodThatStopsDrillingIsLeftAlone(GameTestHelper helper) {
        Dive[] into = {null};
        drilling(dive(helper, 1, PodRegistry.BADGER, Map.of(), 1, into), into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.sends(dive.pod), "one should come");
                })
                .thenIdle(LimpetTuning.DEFAULT.stirTicks() + 10)
                .thenExecute(() -> {
                    expect(
                            helper,
                            into[0].limpets().getFirst().phase() == Limpet.Phase.SWIM,
                            "it should be on its way: %s",
                            into[0].limpets().getFirst().phase());
                    into[0].pilot().releaseInput();
                })
                .thenIdle(LimpetTuning.DEFAULT.calmTicks() + 60)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.on() == 0, "it should have lost the drill");
                    expect(
                            helper,
                            dive.limpets().stream().allMatch(limpet -> limpet.phase() == Limpet.Phase.SHUT),
                            "it should be shut: %s",
                            dive.limpets().stream().map(Limpet::phase).toList());
                    end(into).run();
                });
    }

    /**
     * On a hull that seals this depth: a limpet that has worked its time cracks the seal, so the cab leaks and the
     * crew's air runs down, with the hull still whole; then the water takes hull, three times as fast at three.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aCrackLeaksThroughTheCabsOwnSealsAndThenTheWaterTakesHull(GameTestHelper helper) {
        Dive[] into = {null};
        float[] hull = {0, 0};
        int seconds = 4;
        dive(helper, 2, PodRegistry.BADGER, Map.of(ComponentTrack.HULL, 3), 1, into)
                .thenExecute(() -> into[0].grips(-1, HullSpot.LEFT))
                .thenIdle(SECOND)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(
                            helper,
                            PodSeals.leak(dive.pod) == PodSeals.Leak.LIMPETS && PodLimpets.leaks(dive.pod),
                            "a tier 3 hull seals this depth with nothing to spare, so one crack leaks: %s",
                            PodSeals.leak(dive.pod));
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expectLeftToGauges(helper, dive, "limpet_cracks");
                    int air = dive.pilot().player().getAirSupply();
                    expect(
                            helper,
                            air < dive.pilot().player().getMaxAirSupply() - 10,
                            "the pilot's air runs down, it is %s",
                            air);
                    expect(helper, dive.pod.hull() == dive.pod.maxHull(), "a leak costs no hull yet");
                    dive.grips(TUNING.pressSeconds(), HullSpot.LEFT);
                    hull[0] = dive.pod.hull();
                })
                .thenIdle(seconds * 20)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    hull[0] -= dive.pod.hull();
                    dive.grips(TUNING.pressSeconds(), SIDES);
                    hull[1] = dive.pod.hull();
                })
                .thenIdle(seconds * 20)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    hull[1] -= dive.pod.hull();
                    float one = seconds * TUNING.hullPerSecond();
                    expect(
                            helper,
                            Math.abs(hull[0] - one) < 0.01 && Math.abs(hull[1] - 3 * one) < 0.01,
                            "one takes %s hull in %s s and three take three times it, they took %s and %s",
                            one,
                            seconds,
                            hull[0],
                            hull[1]);
                    end(into).run();
                });
    }

    /**
     * A hull with a seal to spare holds one crack for as long as it likes, and from the second it has the whole time
     * too before the water eats it, with a knock and a line as that starts. The last one off mends it, and says so. No
     * chassis yet takes a hull with one to spare in layer 4, so this is a flooded room of layer 3, over the usual one.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theWaterEatsTheHullOnlyAWhileAfterTheSealsFallShort(GameTestHelper helper) {
        Dive[] into = {null};
        float[] hull = {0};
        dive(helper, 20, PodRegistry.BADGER, Map.of(ComponentTrack.HULL, 4), 2, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    int floor = TestLayers.worldY(3, 100);
                    RoomCarver.carve(
                            dive.level, dive.x - 5, dive.x + 5, floor - 1, floor - 1, Z - 5, Z + 5, Blocks.STONE);
                    RoomCarver.carve(dive.level, dive.x - 5, dive.x + 5, floor, floor + 6, Z - 5, Z + 5, Blocks.WATER);
                    dive.pod.setPos(dive.x + 0.5, floor, Z + 0.5);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    long old = TUNING.pressSeconds() * 3L;
                    dive.pod.setAttached(
                            PodLimpets.STATE,
                            Versioned.of(new PodLimpets.State(
                                    List.of(
                                            new Grip(
                                                    HullSpot.LEFT,
                                                    (int) (TUNING.crackSeconds() + old),
                                                    TUNING.crackSeconds()),
                                            new Grip(HullSpot.RIGHT, TUNING.crackSeconds() - 1, TUNING.crackSeconds())),
                                    0,
                                    0,
                                    0)));
                    expect(helper, !PodLimpets.leaks(dive.pod), "a tier 4 hull has a seal to spare in layer 3");
                    hull[0] = dive.pod.hull();
                })
                .thenIdle(3 * SECOND)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, PodLimpets.leaks(dive.pod), "the second crack leaks");
                    expect(helper, dive.pod.hull() == hull[0], "and costs no hull yet, it took %s", hull[0]);
                    expect(helper, PodLimpets.of(dive.pod).leaked() < 5, "its time starts at the leak");
                    PodLimpets.State state = PodLimpets.of(dive.pod);
                    dive.pod.setAttached(
                            PodLimpets.STATE,
                            Versioned.of(new PodLimpets.State(state.grips(), 0, 0, TUNING.pressSeconds() - 1)));
                })
                .thenIdle(2 * SECOND)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.pod.hull() < hull[0], "now the water eats it");
                    expectTold(helper, dive.crew.get(1), "limpet_presses");
                    expectLeftToGauges(helper, dive, "limpet_presses");
                    PodLimpets.pry(dive.pod, HullSpot.LEFT);
                    PodLimpets.pry(dive.pod, HullSpot.RIGHT);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    expectTold(helper, into[0].pilot(), "limpets_none_mends");
                    end(into).run();
                });
    }

    /**
     * One that settled on a side in the open is beyond a hand once the pod has bored into rock, whose walls close on
     * it, and within reach again when the pod is back out. It keeps its spot all along.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aBoreShutsOneOnTheSideInBeyondAHand(GameTestHelper helper) {
        Dive[] into = {null};
        dive(helper, 26, PodRegistry.PROSPECTOR, Map.of(), 1, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    dive.pod.setYRot(0f);
                    PodLimpets.settle(dive.pod, HullSpot.LEFT);
                    expect(helper, PodLimpets.inReach(dive.pod), "in the open a hand can get at it");
                    dive.bore(LayerBlocks.SILTSTONE);
                    expect(helper, !PodLimpets.inReach(dive.pod), "between the hull and the rock no hand can");
                    PodLimpets.settle(dive.pod, HullSpot.TOP);
                    expect(helper, PodLimpets.inReach(dive.pod), "one on the roof is in reach, whatever the other is");
                    PodLimpets.pry(dive.pod, HullSpot.TOP);
                })
                .thenIdle(SECOND)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.on() == 1, "it holds on: %s", PodLimpets.of(dive.pod));
                    dive.bore(Blocks.WATER);
                    expect(helper, PodLimpets.inReach(dive.pod), "and out of the bore a hand can again");
                    end(into).run();
                });
    }

    /**
     * In a flooded bore as wide as the pod, where a driller sits, every way that the gauges name works: one can sit on
     * the roof alone; the sprint keys heat it off with the drill off and the pod held, for a sprint's fuel; and a pilot
     * who gets out stands within reach of it and gets back in.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void inABoreAHotHullAndAHandStillTakeItOff(GameTestHelper helper) {
        Dive[] into = {null};
        float[] fuel = {0, 0};
        Vec3[] at = {Vec3.ZERO};
        int tier = 1;
        int hot = TUNING.heatSeconds().get(tier);
        dive(helper, 19, PodRegistry.PROSPECTOR, Map.of(ComponentTrack.RADIATOR, tier), 1, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    dive.bore(LayerBlocks.SILTSTONE);
                    expect(
                            helper,
                            PodLimpets.free(dive.pod).equals(List.of(HullSpot.TOP)),
                            "only the roof has water beside it: %s",
                            PodLimpets.free(dive.pod));
                    dive.pod.setYRot(0f);
                    PodLimpets.settle(dive.pod, HullSpot.TOP);
                    fuel[0] = dive.pod.fuel();
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    fuel[0] -= dive.pod.fuel();
                    at[0] = dive.pod.position();
                    dive.pilot().setInput(Inputs.FORWARD_SPRINT);
                })
                .thenIdle(5)
                .thenExecute(() -> fuel[1] = into[0].pod.fuel())
                .thenIdle(40)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    fuel[1] -= dive.pod.fuel();
                    expect(helper, !dive.pod.drilling(), "the drill stays off");
                    expect(
                            helper,
                            dive.pod.position().distanceTo(at[0]) < 0.6,
                            "the pod stays where it is, it moved from %s to %s",
                            at[0],
                            dive.pod.position());
                    expect(
                            helper,
                            fuel[1] > 2 * fuel[0],
                            "it burns as a sprint does, %s against %s at rest",
                            fuel[1],
                            fuel[0]);
                    expect(helper, PodLimpets.of(dive.pod).heat() > 0, "the hull heats: %s", PodLimpets.of(dive.pod));
                })
                .thenIdle(hot * 20)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.on() == 0, "the hot hull sheds it: %s", PodLimpets.of(dive.pod));
                    dive.pilot().releaseInput();
                    dive.pod.setPos(at[0]);
                    PodLimpets.settle(dive.pod, HullSpot.TOP);
                })
                .thenIdle(SECOND)
                .thenExecute(() -> into[0].pilot().player().stopRiding())
                .thenIdle(5)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    Limpet limpet = body(dive);
                    double away = limpet.getBoundingBox()
                            .getCenter()
                            .distanceTo(dive.pilot().player().getEyePosition());
                    expect(helper, away < 3, "the roof limpet is within a hand's reach, %s blocks away", away);
                    dive.pilot().player().attack(limpet);
                    expect(helper, dive.on() == 0, "a pull has it off");
                })
                .thenIdle(SECOND)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(
                            helper,
                            !dive.limpets().isEmpty() && dive.limpets().stream().noneMatch(Limpet::isPickable),
                            "it sinks onto the roof and is not in the way of the hatch: %s",
                            dive.limpets());
                    SuitState suit = suit(dive.pilot());
                    LOGGER.info(
                            "[limpets] out in a flooded bore a stock suit has {} suit-seconds and spends {} a second",
                            suit.reserve(),
                            suit.rate());
                    expect(helper, suit.reserve() / suit.rate() > 20, "a stock suit has the time for it: %s", suit);
                    expect(helper, dive.pilot().player().startRiding(dive.pod), "they get back in");
                    end(into).run();
                });
    }

    /** A stock Mole leaks here before any limpet: the depth stays the cause named, and a limpet still costs hull. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aHullTooWeakForTheDepthStillPaysForEachCrack(GameTestHelper helper) {
        Dive[] into = {null};
        float[] hull = {0};
        dive(helper, 3, PodRegistry.POD, Map.of(), 1, into)
                .thenExecute(() -> {
                    into[0].grips(TUNING.pressSeconds(), HullSpot.BACK);
                    hull[0] = into[0].pod.hull();
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, PodSeals.leak(dive.pod) == PodSeals.Leak.DEPTH, "the depth is the first cause");
                    expect(
                            helper,
                            Math.abs(hull[0] - dive.pod.hull() - 2 * TUNING.hullPerSecond()) < 0.01,
                            "one crack costs what it costs any hull, it took %s",
                            hull[0] - dive.pod.hull());
                    end(into).run();
                });
    }

    /** Out of the water, all of them let go after the tuned seconds and not before, on a pod with no radiator. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void outOfTheWaterTheyAllLetGo(GameTestHelper helper) {
        Dive[] into = {null};
        dive(helper, 4, PodRegistry.POD, Map.of(), 1, into)
                .thenExecute(() -> into[0].grips(5, SIDES))
                .thenIdle(SECOND)
                .thenExecute(() -> {
                    expect(helper, into[0].limpets().size() == 3, "each has its body: %s", into[0].limpets());
                    Dive dive = into[0];
                    expect(
                            helper,
                            PodLimpets.airAbove(dive.pod).isEmpty(),
                            "under a roof of rock there is no air to fly to: %s",
                            PodLimpets.airAbove(dive.pod));
                    dive.level.setBlock(
                            BlockPos.containing(dive.x + 0.5, FLOOR + HEIGHT, Z + 0.5),
                            Blocks.AIR.defaultBlockState(),
                            STILL);
                    expect(
                            helper,
                            PodLimpets.airAbove(dive.pod).orElse(0) == HEIGHT,
                            "the air is %s rows over the pod: %s",
                            HEIGHT,
                            PodLimpets.airAbove(dive.pod));
                    dive.fill(Blocks.AIR);
                })
                .thenIdle((TUNING.drySeconds() - 1) * 20 - 5)
                .thenExecute(() -> expect(helper, into[0].on() == 3, "they hold on for a moment, %s do", into[0].on()))
                .thenIdle(50)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.on() == 0, "they should be off, %s are on", dive.on());
                    expectTold(helper, dive.pilot(), "limpets_dry");
                    expect(
                            helper,
                            dive.limpets().stream().allMatch(limpet -> limpet.phase() == Limpet.Phase.SHUT),
                            "their bodies drop");
                    end(into).run();
                });
    }

    /** A sprint heats a hull with a radiator until they let go. With no radiator the same sprint does nothing. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aSprintMakesAHullWithARadiatorTooHotForThem(GameTestHelper helper) {
        Dive[] into = {null};
        int tier = 3;
        int hot = TUNING.heatSeconds().get(tier);
        dive(helper, 5, PodRegistry.PROSPECTOR, Map.of(ComponentTrack.RADIATOR, tier), 1, into)
                .thenExecute(() -> {
                    into[0].grips(0, HullSpot.LEFT, HullSpot.BACK);
                    into[0].pilot().setInput(SPRINT_ROUND);
                })
                .thenIdle((hot - 2) * 20)
                .thenExecute(() -> expect(
                        helper,
                        into[0].on() == 2 && PodLimpets.of(into[0].pod).heat() > 0,
                        "the hull is still heating: %s",
                        PodLimpets.of(into[0].pod)))
                .thenIdle(80)
                .thenExecute(() -> {
                    expect(helper, into[0].on() == 0, "the hot hull sheds them: %s", PodLimpets.of(into[0].pod));
                    expectTold(helper, into[0].pilot(), "limpets_hot");
                    end(into).run();
                });
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void withNoRadiatorASprintShedsNone(GameTestHelper helper) {
        Dive[] into = {null};
        dive(helper, 6, PodRegistry.PROSPECTOR, Map.of(), 1, into)
                .thenExecute(() -> {
                    into[0].grips(-20, HullSpot.LEFT);
                    into[0].pilot().setInput(SPRINT_ROUND);
                })
                .thenIdle(TUNING.heatSeconds().get(1) * 20 + 40)
                .thenExecute(() -> {
                    expect(helper, into[0].on() == 1, "it should hold on");
                    end(into).run();
                });
    }

    /**
     * The operator's button sends the arm: a second later the one longest on the hull is off, one at a time and at no
     * cost. The pilot's does nothing.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theOperatorsArmPriesThemOffOneAtATime(GameTestHelper helper) {
        Dive[] into = {null};
        float[] fuel = {0};
        dive(helper, 7, PodRegistry.BADGER, Map.of(ComponentTrack.HULL, 3), 2, into)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    PodSeats.Swap swap =
                            PodSeats.swap(dive.pod, dive.crew.get(1).player(), PodSeat.OPERATOR);
                    expect(helper, swap == PodSeats.Swap.TO_LAUNCHER, "the second takes the arm's seat, %s", swap);
                    dive.grips(-20, HullSpot.RIGHT, HullSpot.BACK);
                    dive.pilot().send(new ArmPayload());
                })
                .thenIdle(TUNING.armTicks() + 5)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.on() == 2, "the pilot has no arm");
                    fuel[0] = dive.pod.fuel();
                    dive.crew.get(1).send(new ArmPayload());
                    dive.crew.get(1).send(new ArmPayload());
                })
                .thenIdle(TUNING.armTicks() - 5)
                .thenExecute(() -> expect(
                        helper, into[0].on() == 2 && HullArm.swing(into[0].pod).isPresent(), "the arm is on its way"))
                .thenIdle(12)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(
                            helper,
                            PodLimpets.of(dive.pod).grips().stream()
                                    .map(Grip::spot)
                                    .toList()
                                    .equals(List.of(HullSpot.BACK)),
                            "the first on is the first off, and only it: %s",
                            PodLimpets.of(dive.pod));
                    expect(helper, !swings(dive.pod), "the arm has to come back first");
                })
                .thenIdle(TUNING.armReloadTicks() - TUNING.armTicks())
                .thenExecute(() -> into[0].crew.get(1).send(new ArmPayload()))
                .thenIdle(TUNING.armTicks() + 5)
                .thenExecute(() -> {
                    Dive dive = into[0];
                    expect(helper, dive.on() == 0, "both are off");
                    dive.crew.forEach(mock -> expectTold(helper, mock, "limpets_none"));
                    expect(helper, !swings(dive.pod), "with nothing on the hull the arm stays");
                    end(into).run();
                });
    }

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

    private static SuitState suit(MockPlayer mock) {
        return Versioned.orThrow(mock.player(), SuitRegistry.SUIT);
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
