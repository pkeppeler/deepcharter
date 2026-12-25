package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.creature.DrifterAssets;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import io.github.pkeppeler.deepcharter.creature.SporeClouds;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.CueLines;
import io.github.pkeppeler.deepcharter.test.support.DrifterArenas;
import io.github.pkeppeler.deepcharter.test.support.DrifterArenas.Arena;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LoudPods;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for a Drifter's swell, its burst and the size of each form (#1212): the swell is the tell, holds
 * when the noise stops, goes back and starts over from nothing; a burst lets the gas out once and leaves a husk that is
 * nothing to anyone and soon gone, with nobody near too; the box and the gas follow the form; and a drifter carries its
 * body over the ground. The rooms are {@link DrifterArenas}; the client's side is {@link DrifterClientTest}'s.
 */
public class DrifterSwellTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(DrifterSwellTest.class);
    private static final DrifterTuning TUNING = DrifterTuning.DEFAULT;
    /** The arenas this class uses; {@link DrifterTest} has the first ones and {@link PodListeningTest} the next. */
    private static final int FIRST_SLOT = 24;
    /** Ticks a drifter gets to swell, sink back, and swell again to its burst, with margin for a loaded runner. */
    private static final int TWO_SWELLS_TICKS = 500;
    /** The swell at which a blow lands, and the one at which the drill stops. */
    private static final int STRUCK_AT = 10;

    private static final int QUIET_AT = 30;
    /** Ticks between the pod's last drilling and a look that no longer hears it, one tick of order included. */
    private static final int LOOK_LAG = TUNING.noise().lookTicks() + 1;

    /** How near to full a swell is as the drifter arrives: the pod sinks as it drills, and the drifter eases in. */
    private static final int ALMOST_FULL_TICKS = 10;

    private static final int HOVER_TICKS = 60;
    private static final int JOIN_TICKS = 40;
    /** Ticks a drifter wanders under a low roof, and the least of its wander's length it must cover. */
    private static final int WANDER_TICKS = 200;

    private static final double WANDER_SHARE = 0.6;
    /** Ticks for a swell and a newcomer's second after it, with margin. */
    private static final int NEWCOMER_TICKS = 200;

    private static final int DRIVE_TICKS = 80;

    /** Where gas was let out, in order: a Fabric event cannot be unregistered, so it keeps places only. */
    private static final List<Vec3> RELEASED = new CopyOnWriteArrayList<>();

    static {
        SporeClouds.RELEASED.register((_, centre, _) -> RELEASED.add(centre));
    }

    /**
     * A drifter beside a pod that drills swells a tick at a time, and a blow that does not kill it changes nothing. The
     * drill stops: the swell holds while the drifter is still drawn, then goes back, and it bursts at nothing. The
     * drill starts again as it sinks: it goes all the way back first, held to the eye and the ear, and then takes the
     * whole tell again.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TWO_SWELLS_TICKS)
    public void theSwellHoldsGoesBackAndStartsOverFromNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = DrifterArenas.slot(FIRST_SLOT);
        Arena[] made = {null};
        Drifter[] drifter = {null};
        int[] before = {0};
        long[] quietAt = {-1};
        long[] backAt = {-1};
        boolean[] restarted = {false};
        List<List<MockPlayer.PlacedSound>> hisses = List.of(new ArrayList<>(), new ArrayList<>());
        int[] heard = {0};
        TestTicks.each(helper, () -> {
            Arena arena = made[0];
            if (arena == null) {
                return;
            }
            long now = helper.getTick();
            int swell = drifter[0].swellTicks();
            int was = before[0];
            before[0] = swell;
            if (drifter[0].hasBurst()) {
                expect(helper, backAt[0] >= 0, "it burst at a swell of %s, before it had gone back", was);
                expect(
                        helper,
                        now - backAt[0] >= TUNING.armTicks(),
                        "it burst %s ticks after it was back at rest, and the tell is %s",
                        now - backAt[0],
                        TUNING.armTicks());
                expect(
                        helper,
                        CueLines.told(arena.pilot().actionBarMessages(), "creature.deepcharter.swell_pod") == 1,
                        "the pilot is told once what the swell of a drifter means, not at each: %s",
                        arena.pilot().actionBarMessages());
                arena.clear();
                helper.succeed();
                return;
            }
            expect(helper, swell - was <= 1, "it swelled from %s to %s in a tick", was, swell);
            List<MockPlayer.PlacedSound> sounds = arena.pilot().soundsHeardAtPlaces();
            if (backAt[0] < 0 && (quietAt[0] < 0 || now - quietAt[0] > LOOK_LAG)) {
                sounds.subList(heard[0], sounds.size()).stream()
                        .filter(sound -> sound.id()
                                .equals(DeepSound.CREATURE_DRIFTER_HISS.event().location()))
                        .forEach(hisses.get(quietAt[0] < 0 ? 0 : 1)::add);
            }
            heard[0] = sounds.size();
            if (quietAt[0] < 0) {
                expect(helper, swell >= was, "it sank from %s to %s while the pod drilled", was, swell);
                if (swell == STRUCK_AT && was < STRUCK_AT) {
                    boolean hurt = drifter[0].hurtServer(
                            level,
                            level.damageSources().playerAttack(arena.pilot().player()),
                            1f);
                    expect(helper, hurt, "a blow did not hurt it");
                }
                if (swell == QUIET_AT) {
                    arena.pilot().releaseInput();
                    quietAt[0] = now;
                }
            } else if (backAt[0] < 0) {
                expect(
                        helper,
                        swell <= QUIET_AT + LOOK_LAG,
                        "it swelled on to %s with the drill stopped at %s",
                        swell,
                        QUIET_AT);
                if (now - quietAt[0] > LOOK_LAG && swell > 0) {
                    expect(
                            helper,
                            drifter[0].isHeld(),
                            "a swell of %s that does not grow is shown as a live one",
                            swell);
                }
                if (now - quietAt[0] < TUNING.calmTicks()) {
                    expect(helper, swell >= was, "it sank from %s to %s while it was still drawn", was, swell);
                }
                if (restarted[0]) {
                    expect(helper, swell <= was, "it swelled from %s to %s before it was back at rest", was, swell);
                }
                if (swell < was && !restarted[0]) {
                    LOGGER.info("[drifter] a swell goes back {} ticks after the drill stops", now - quietAt[0]);
                    arena.pilot().setInput(SPRINT);
                    restarted[0] = true;
                }
                if (swell == 0) {
                    backAt[0] = now;
                    MockPlayer.PlacedSound live = hisses.getFirst().getLast();
                    expect(helper, !hisses.getLast().isEmpty(), "a held swell does not hiss: the test proves nothing");
                    expect(
                            helper,
                            hisses.getLast().stream()
                                    .allMatch(hiss -> hiss.pitch() < live.pitch() && hiss.volume() < live.volume()),
                            "a held swell hisses %s, and the last of the live one was %s",
                            hisses.getLast(),
                            live);
                }
            }
        });
        FarChunks.awaitEntityTicking(helper, level, origin, () -> {
            made[0] = Arena.build(helper, level, origin);
            made[0].pilot().setInput(SPRINT);
            drifter[0] = made[0].drifter(made[0].at(1.2, 0.5, 0));
        });
    }

    /** It does not swell at a noise far off: it comes at rest, and is full as it arrives. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 300)
    public void itSwellsOnlyAsItComesNear(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = DrifterArenas.slot(FIRST_SLOT + 1);
        Arena[] made = {null};
        Drifter[] drifter = {null};
        boolean[] cameAtRest = {false};
        int[] swellAtContact = {-1};
        TestTicks.each(helper, () -> {
            Arena arena = made[0];
            if (arena == null) {
                return;
            }
            double gap = Math.sqrt(arena.pod().getBoundingBox().distanceToSqr(drifter[0].getBoundingBox()));
            if (swellAtContact[0] < 0
                    && arena.pod()
                            .getBoundingBox()
                            .intersects(drifter[0].getBoundingBox().inflate(TUNING.drilledBeside()))) {
                swellAtContact[0] = drifter[0].swellTicks();
            }
            if (drifter[0].hasBurst()) {
                expect(helper, cameAtRest[0], "it was swelling from the first tick it was drawn");
                expect(
                        helper,
                        swellAtContact[0] >= TUNING.armTicks() - ALMOST_FULL_TICKS,
                        "it was %s ticks swollen as it arrived, not about full",
                        swellAtContact[0]);
                LOGGER.info("[drifter] it bursts {} blocks from the hull it came to", String.format("%.2f", gap));
                arena.clear();
                helper.succeed();
            } else if (gap > TUNING.drilledBeside() + TUNING.swellBlocks() + 0.2) {
                expect(helper, drifter[0].swellTicks() == 0, "it swells %s blocks from the hull", gap);
                cameAtRest[0] |= drifter[0].isDrawn();
            }
        });
        FarChunks.awaitEntityTicking(helper, level, origin, () -> {
            made[0] = Arena.build(helper, level, origin);
            made[0].pilot().setInput(SPRINT);
            drifter[0] = made[0].drifter(made[0].at(-5, 4, 0));
        });
    }

    /** Someone who walks into a drifter that is nearly full for another has their second before it bursts on them. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + NEWCOMER_TICKS)
    public void aNewcomerToASwellHasASecond(GameTestHelper helper) {
        newcomer(helper, FIRST_SLOT + 11, TUNING.armTicks() - 10);
    }

    /** So does someone who touches one that has been held full for a while. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + NEWCOMER_TICKS)
    public void aNewcomerToAFullDrifterHasASecond(GameTestHelper helper) {
        newcomer(helper, FIRST_SLOT + 12, TUNING.armTicks() + 20);
    }

    /**
     * One person stands near a drifter that hears a pod far off, so that it swells and has nothing to burst on; {@code
     * after} ticks into the swell another is set down against it.
     */
    private static void newcomer(GameTestHelper helper, int slot, int after) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = DrifterArenas.slot(slot);
        Swelling[] scene = {null};
        MockPlayer[] second = {null};
        long[] swellingSince = {-1};
        long[] cameAt = {-1};
        TestTicks.each(helper, () -> {
            if (scene[0] == null) {
                return;
            }
            Drifter drifter = scene[0].drifter();
            long now = helper.getTick();
            if (swellingSince[0] < 0 && drifter.swellTicks() > 0) {
                swellingSince[0] = now;
            }
            if (cameAt[0] < 0) {
                expect(helper, !drifter.hasBurst(), "it burst with nobody at it");
                if (swellingSince[0] >= 0 && now - swellingSince[0] >= after) {
                    cameAt[0] = now;
                    second[0].teleportTo(level, scene[0].arena().at(-4, 0, 1), 0f, 0f);
                }
            } else if (drifter.hasBurst()) {
                long had = now - cameAt[0];
                LOGGER.info("[drifter] one who came {} ticks into a swell had {} ticks", after, had);
                expect(
                        helper,
                        had >= TUNING.noticeTicks() && had <= TUNING.noticeTicks() + 5,
                        "the newcomer had %s ticks, and is due %s",
                        had,
                        TUNING.noticeTicks());
                second[0].leave();
                scene[0].clear();
                helper.succeed();
            }
        });
        FarChunks.awaitEntityTicking(helper, level, origin, () -> {
            second[0] = MockPlayers.join(helper, "drifter-second-" + after);
            second[0].teleportTo(level, Vec3.atBottomCenterOf(origin).add(4, 0, 5), 0f, 0f);
            scene[0] = Swelling.build(helper, level, origin);
        });
    }

    /** The one it swells at gets away while the noise goes on: it goes on swelling, to the full. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + NEWCOMER_TICKS)
    public void aSwellGoesOnWithoutTheOneItBeganAt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = DrifterArenas.slot(FIRST_SLOT + 13);
        Swelling[] scene = {null};
        long[] leftAt = {-1};
        TestTicks.each(helper, () -> {
            if (scene[0] == null) {
                return;
            }
            Drifter drifter = scene[0].drifter();
            expect(helper, !drifter.hasBurst(), "it burst with nobody at it");
            if (leftAt[0] >= 0) {
                int due = TUNING.armTicks() - QUIET_AT + LOOK_LAG;
                expect(
                        helper,
                        helper.getTick() - leftAt[0] <= due,
                        "left alone at a swell of %s it is at %s after %s ticks",
                        QUIET_AT,
                        drifter.swellTicks(),
                        due);
            } else if (drifter.swellTicks() == QUIET_AT) {
                leftAt[0] = helper.getTick();
                scene[0].person().teleportTo(level, scene[0].arena().at(4, 0, 5), 0f, 0f);
            }
            if (drifter.swellTicks() == TUNING.armTicks()) {
                scene[0].clear();
                helper.succeed();
            }
        });
        FarChunks.awaitEntityTicking(helper, level, origin, () -> scene[0] = Swelling.build(helper, level, origin));
    }

    /**
     * A drifter that swells and stays where it is: a pod at the far end of the room makes the noise, too far to be
     * swelled at, a decoy in the middle of the drifter is where it heads, and a person who stands still near it, out of
     * its touch, is who it swells at.
     */
    private record Swelling(Arena arena, Drifter drifter, MockPlayer person) {
        static Swelling build(GameTestHelper helper, ServerLevel level, BlockPos origin) {
            Arena arena = Arena.build(helper, level, origin);
            LoudPods.make(arena.pod());
            TestCleanups.onFinish(helper, () -> LoudPods.quiet(arena.pod()));
            Vec3 feet = arena.at(-5, TUNING.body(DrifterVariant.JELLYFISH).hang(), 0);
            Vec3 middle = feet.add(0, TUNING.body(DrifterVariant.JELLYFISH).height() / 2, 0);
            DrawSources.addDecoy(level, middle, 3, level.getGameTime() + 2L * NEWCOMER_TICKS);
            TestCleanups.onFinish(helper, () -> DrawSources.removeDecoy(level, middle));
            MockPlayer person = MockPlayers.join(helper, "drifter-first");
            person.teleportTo(level, arena.at(-5, 0, 4), 0f, 0f);
            return new Swelling(arena, arena.drifter(feet), person);
        }

        void clear() {
            drifter.discard();
            person.leave();
            arena.clear();
        }
    }

    /**
     * Under a roof too low to hang over the ground as it likes, a drifter still wanders, and does not turn in place.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + WANDER_TICKS + 60)
    public void aDrifterWandersUnderALowRoof(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = DrifterArenas.slot(FIRST_SLOT + 14);
        Drifter[] drifter = {null};
        MockPlayer[] near = {null};
        Vec3[] last = {null};
        double[] path = {0};
        long[] since = {0};
        TestTicks.each(helper, () -> {
            if (drifter[0] == null) {
                return;
            }
            path[0] += drifter[0].position().subtract(last[0]).horizontalDistance();
            last[0] = drifter[0].position();
            if (helper.getTick() - since[0] >= WANDER_TICKS) {
                double most = TUNING.wanderSpeed() * WANDER_TICKS;
                LOGGER.info("[drifter] under a low roof it wandered {} blocks of {}", path[0], most);
                expect(helper, path[0] >= WANDER_SHARE * most, "it wandered %s blocks, of %s", path[0], most);
                drifter[0].discard();
                near[0].leave();
                helper.succeed();
            }
        });
        FarChunks.awaitEntityTicking(helper, level, origin, () -> {
            DrifterArenas.hollow(level, origin);
            RoomCarver.carve(
                    level,
                    origin.offset(-DrifterArenas.HALF, 2, -DrifterArenas.HALF),
                    origin.offset(DrifterArenas.HALF, 2, DrifterArenas.HALF),
                    Blocks.STONE.defaultBlockState());
            // Someone in the level's view keeps it from being discarded as an idle monster; they stand still.
            near[0] = MockPlayers.join(helper, "drifter-low-roof");
            near[0].teleportTo(level, Vec3.atBottomCenterOf(origin).add(5, 0, 5), 0f, 0f);
            drifter[0] =
                    DrifterArenas.drifter(level, Vec3.atBottomCenterOf(origin).add(0, 0.2, 0));
            last[0] = drifter[0].position();
            since[0] = helper.getTick();
        });
    }

    /**
     * What is left of a drifter once it has burst: nothing can hit it, aim at it or be stopped by it, no cap counts it,
     * its gas came out once, and it is gone after its ticks, with nobody in 128 blocks, where the game would discard a
     * live one at once.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 60)
    public void aBurstLeavesAHuskThatIsNothingToAnyoneAndSoonGone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = DrifterArenas.slot(FIRST_SLOT + 2);
        Drifter[] husk = {null};
        long[] since = {0};
        Vec3 middle = Vec3.atBottomCenterOf(origin).add(0, 2, 0);
        TestTicks.each(helper, () -> {
            if (husk[0] == null) {
                return;
            }
            long age = helper.getTick() - since[0];
            if (age < TUNING.huskTicks()) {
                expect(helper, !husk[0].isRemoved(), "the husk went after %s ticks", age);
                expect(helper, husk[0].position().equals(middle), "the husk moved to %s", husk[0].position());
            } else if (age > TUNING.huskTicks()) {
                expect(helper, husk[0].isRemoved(), "the husk is still there after %s ticks", age);
                long puffs = RELEASED.stream()
                        .filter(at -> at.distanceTo(middle) < 4)
                        .count();
                expect(helper, puffs == 1, "its gas came out %s times", puffs);
                helper.succeed();
            }
        });
        FarChunks.awaitEntityTicking(helper, level, origin, () -> {
            DrifterArenas.hollow(level, origin);
            Drifter drifter = DrifterArenas.drifter(level, middle);
            expect(helper, blocks(level, drifter), "a live drifter does not keep a block out of its place");
            expect(
                    helper,
                    drifter.hurtServer(level, level.damageSources().genericKill(), Float.MAX_VALUE),
                    "the kill did not reach it");
            expect(helper, drifter.hasBurst(), "a kill did not burst it");
            expect(helper, !drifter.isAlive(), "the husk is alive to a ping, a cap and an arrow");
            expect(helper, !drifter.isPickable(), "a hand still finds the husk");
            expect(helper, !blocks(level, drifter), "the husk keeps a block out of its place");
            expect(helper, drifter.requiresCustomPersistence(), "the husk counts in the game's cap on monsters");
            expect(
                    helper,
                    !drifter.hurtServer(level, level.damageSources().genericKill(), Float.MAX_VALUE),
                    "the husk was hurt");
            husk[0] = drifter;
            since[0] = helper.getTick();
        });
    }

    /** A ping reads a live drifter as an empty cave at its block, and its husk as nothing. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 60)
    public void aPingReadsNothingOfAHusk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = DrifterArenas.slot(FIRST_SLOT + 15);
        FarChunks.awaitEntityTicking(helper, level, origin, () -> {
            Arena arena = Arena.build(helper, level, origin);
            Drifter drifter = arena.drifter(arena.at(-4, 2, 0));
            // The open air of the room may echo at that block too, so what counts is the echo that goes.
            long live = cavesAt(arena, drifter.blockPosition());
            drifter.hurtServer(level, level.damageSources().genericKill(), Float.MAX_VALUE);
            long husk = cavesAt(arena, drifter.blockPosition());
            expect(helper, live >= 1, "a live drifter echoed nothing: the test proves nothing");
            expect(helper, husk == live - 1, "%s echoes at the block of a live drifter, %s at its husk's", live, husk);
            arena.clear();
            helper.succeed();
        });
    }

    /** The empty caves a ping of the arena's pod reads at {@code block}, before its cap. */
    private static long cavesAt(Arena arena, BlockPos block) {
        List<BlockPos> caves = new ArrayList<>();
        SonarTuning tuning = SonarTuning.DEFAULT;
        SonarEvents.COLLECT
                .invoker()
                .collect(
                        new SonarPing(
                                arena.pod(),
                                arena.level(),
                                arena.pod().position(),
                                tuning.rangeBlocks(),
                                tuning.noiseBlocks()),
                        (kind, at) -> {
                            if (kind == SonarKind.CAVE) {
                                caves.add(at);
                            }
                        });
        return caves.stream().filter(block::equals).count();
    }

    /** Whether {@code drifter} stops a full block being set where it is. */
    private static boolean blocks(ServerLevel level, Drifter drifter) {
        AABB box = drifter.getBoundingBox();
        return !level.isUnobstructed(null, Shapes.create(box));
    }

    /** The jellyfish: its box, and how far its gas reaches a person on foot. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 60)
    public void theJellyfishHasItsOwnBoxAndGas(GameTestHelper helper) {
        sizes(helper, FIRST_SLOT + 3, DrifterVariant.JELLYFISH, 1.6, 1.4, 4.5);
    }

    /** The sac, as above. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 60)
    public void theSacHasItsOwnBoxAndGas(GameTestHelper helper) {
        sizes(helper, FIRST_SLOT + 4, DrifterVariant.SAC, 1.8, 1.8, 5.5);
    }

    /** The chain, as above. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 60)
    public void theChainHasItsOwnBoxAndGas(GameTestHelper helper) {
        sizes(helper, FIRST_SLOT + 5, DrifterVariant.CHAIN, 1.2, 1.2, 3.5);
    }

    private static void sizes(
            GameTestHelper helper, int slot, DrifterVariant variant, double width, double height, double gas) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = DrifterArenas.slot(slot);
        MockPlayer[] inside = {null};
        MockPlayer[] outside = {null};
        long[] since = {-1};
        TestTicks.each(helper, () -> {
            if (since[0] < 0
                    || helper.getTick() - since[0] < 2L * TUNING.cloud().lookTicks()) {
                return;
            }
            expect(
                    helper,
                    inside[0].player().hasEffect(MobEffects.POISON),
                    "the gas of a %s did not reach %s blocks",
                    variant,
                    gas - 0.4);
            expect(
                    helper,
                    !outside[0].player().hasEffect(MobEffects.POISON),
                    "the gas of a %s reached %s blocks",
                    variant,
                    gas + 0.4);
            expect(
                    helper,
                    CueLines.told(inside[0].actionBarMessages(), "creature.deepcharter.spores_foot") == 1
                            && CueLines.told(outside[0].actionBarMessages(), "creature.deepcharter.spores_foot") == 0,
                    "the one in the gas is told once what hurts them, and nobody else: %s and %s",
                    inside[0].actionBarMessages(),
                    outside[0].actionBarMessages());
            inside[0].leave();
            outside[0].leave();
            helper.succeed();
        });
        FarChunks.awaitEntityTicking(helper, level, origin, () -> {
            DrifterArenas.hollow(level, origin);
            Vec3 feet = Vec3.atBottomCenterOf(origin).add(-5.5, 0.2, 0);
            Drifter drifter = DrifterArenas.drifter(level, feet);
            drifter.setVariant(variant);
            AABB box = drifter.getBoundingBox();
            expect(
                    helper,
                    Math.abs(box.getXsize() - width) < 1.0e-3
                            && Math.abs(box.getYsize() - height) < 1.0e-3
                            && Math.abs(box.minY - feet.y) < 1.0e-3,
                    "the box of a %s is %s",
                    variant,
                    box);
            // The near side of a person is 0.3 blocks from their middle.
            inside[0] = MockPlayers.join(helper, "drifter-in-" + variant.id());
            inside[0].player().setGameMode(GameType.SURVIVAL);
            inside[0].teleportTo(level, new Vec3(feet.x + gas - 0.1, origin.getY(), feet.z), 0f, 0f);
            outside[0] = MockPlayers.join(helper, "drifter-out-" + variant.id());
            outside[0].player().setGameMode(GameType.SURVIVAL);
            outside[0].teleportTo(level, new Vec3(feet.x + gas + 0.7, origin.getY(), feet.z), 0f, 0f);
            drifter.hurtServer(level, level.damageSources().genericKill(), Float.MAX_VALUE);
            since[0] = helper.getTick();
        });
    }

    /** A pilot who drives off as a jellyfish bursts on the hull loses a few points of it. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DRIVE_TICKS + 60)
    public void drivingOutOfTheGasOfAJellyfishCostsAFewPoints(GameTestHelper helper) {
        leaving(helper, FIRST_SLOT + 6, DrifterVariant.JELLYFISH);
    }

    /** The same from a sac, whose gas is the widest. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DRIVE_TICKS + 60)
    public void drivingOutOfTheGasOfASacCostsAFewPoints(GameTestHelper helper) {
        leaving(helper, FIRST_SLOT + 7, DrifterVariant.SAC);
    }

    /** The same from a chain, whose gas is the smallest. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DRIVE_TICKS + 60)
    public void drivingOutOfTheGasOfAChainCostsAFewPoints(GameTestHelper helper) {
        leaving(helper, FIRST_SLOT + 8, DrifterVariant.CHAIN);
    }

    /**
     * A pilot who sits in the gas is told so again and again, for as long as the hull falls, and what they see of the
     * gas is nothing a biome of ours scatters: the haze of the Spore Fields could not be told from it (#1212).
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + JOIN_TICKS + 240)
    public void theGasSaysSoForAsLongAsItEatsAndLooksLikeNoBiomesAir(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = DrifterArenas.slot(FIRST_SLOT + 10);
        Arena[] made = {null};
        long[] since = {0};
        int hangs = TUNING.cloud().ticks();
        TestTicks.each(helper, () -> {
            if (made[0] == null) {
                return;
            }
            long tick = helper.getTick() - since[0];
            if (tick == JOIN_TICKS) {
                // The mock has caught up with what a join sends it, so it reads each packet in the tick it is sent.
                SporeClouds.release(level, made[0].pod().position().add(0, 1, 0), 4.5);
            }
            if (tick < JOIN_TICKS + hangs + 5) {
                return;
            }
            MockPlayer pilot = made[0].pilot();
            long told = CueLines.told(pilot.actionBarMessages(), "creature.deepcharter.spores");
            // The action bar shows a line for 60 ticks, so one every 60 or sooner never leaves it.
            expect(helper, told >= hangs / 60 + 1, "the pilot was told %s times in %s ticks of gas", told, hangs);
            expect(
                    helper,
                    pilot.particlesSeen().containsKey(CreatureRegistry.SPORE_GAS)
                            && pilot.particlesSeen().containsKey(ParticleTypes.DUST),
                    "the gas was not shown: %s",
                    pilot.particlesSeen());
            long dustAfter = pilot.particlesSeen().getOrDefault(ParticleTypes.DUST, -1L)
                    - pilot.particlesSeen().getOrDefault(CreatureRegistry.SPORE_GAS, -1L);
            expect(
                    helper,
                    dustAfter == TUNING.huskTicks(),
                    "the dust, which hides the torn body, came %s ticks after the gas and its edge, and the body tears"
                            + " for %s",
                    dustAfter,
                    TUNING.huskTicks());
            Set<ParticleType<?>> gas = new HashSet<>(pilot.particlesSeen().keySet());
            gas.add(DrifterAssets.GAS_EDGE);
            Set<ParticleType<?>> scattered = new HashSet<>();
            level.registryAccess()
                    .lookupOrThrow(Registries.BIOME)
                    .listElements()
                    .filter(biome -> biome.key().identifier().getNamespace().equals(DeepCharter.MOD_ID))
                    .forEach(biome -> biome.value()
                            .getAttributes()
                            .applyModifier(EnvironmentAttributes.AMBIENT_PARTICLES, List.of())
                            .forEach(mote -> scattered.add(mote.particle().getType())));
            expect(helper, !scattered.isEmpty(), "no biome of ours scatters anything: the test proves nothing");
            expect(
                    helper,
                    Collections.disjoint(gas, scattered),
                    "the gas is drawn with %s, and our biomes scatter %s",
                    gas,
                    scattered);
            made[0].clear();
            helper.succeed();
        });
        FarChunks.awaitEntityTicking(helper, level, origin, () -> {
            made[0] = Arena.build(helper, level, origin);
            since[0] = helper.getTick();
        });
    }

    private static void leaving(GameTestHelper helper, int slot, DrifterVariant variant) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = DrifterArenas.slot(slot);
        DrifterTuning.Body body = TUNING.body(variant);
        Arena[] made = {null};
        Vec3[] cloud = {null};
        long[] since = {0};
        TestTicks.each(helper, () -> {
            if (cloud[0] == null) {
                return;
            }
            PodEntity pod = made[0].pod();
            long tick = helper.getTick() - since[0];
            if (pod.getBoundingBox().distanceToSqr(cloud[0]) > body.gasRadius() * body.gasRadius()) {
                float lost = pod.maxHull() - pod.hull();
                LOGGER.info(
                        "[drifter] a Mole that drives off from a {} on its hull is out of the gas after {} ticks, {} hull down",
                        variant,
                        tick,
                        String.format("%.2f", lost));
                expect(helper, lost > 0 && lost <= 4, "driving off cost %s hull", lost);
                made[0].clear();
                helper.succeed();
            } else if (tick > DRIVE_TICKS) {
                throw failure(helper, "the pod did not get out of the gas; it is at %s", pod.position());
            }
        });
        FarChunks.awaitEntityTicking(helper, level, origin, () -> {
            made[0] = Arena.build(helper, level, origin);
            made[0].pilot().setInput(FORWARD);
            PodEntity pod = made[0].pod();
            // Behind it: it faces south, and the room is long enough that way to be clear of the widest gas.
            double reach = pod.getBbWidth() / 2 + TUNING.touchBlocks() + body.width() / 2;
            Vec3 centre = pod.position().add(0, body.height() / 2, -reach);
            SporeClouds.release(level, centre, body.gasRadius());
            cloud[0] = centre;
            since[0] = helper.getTick();
        });
    }

    /** A jellyfish that comes at a noise on the ground carries its bell over it, at a person's height. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + HOVER_TICKS + 60)
    public void aDrifterCarriesItsBodyOverTheGround(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = DrifterArenas.slot(FIRST_SLOT + 9);
        double hang = TUNING.body(DrifterVariant.JELLYFISH).hang();
        Arena[] made = {null};
        Drifter[] drifter = {null};
        long[] since = {0};
        TestTicks.each(helper, () -> {
            if (made[0] == null || helper.getTick() - since[0] < HOVER_TICKS) {
                return;
            }
            double over = drifter[0].getY() - origin.getY();
            expect(helper, drifter[0].isDrawn(), "it was not drawn");
            expect(helper, over > hang - 0.3 && over < hang + 0.3, "it comes %s over the floor, not %s", over, hang);
            drifter[0].discard();
            made[0].clear();
            helper.succeed();
        });
        FarChunks.awaitEntityTicking(helper, level, origin, () -> {
            made[0] = Arena.build(helper, level, origin);
            made[0].pilot().setInput(SPRINT);
            drifter[0] = made[0].drifter(made[0].at(-5, 0.1, 0));
            since[0] = helper.getTick();
        });
    }
}
