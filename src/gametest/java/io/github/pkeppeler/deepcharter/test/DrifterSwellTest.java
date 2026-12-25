package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import io.github.pkeppeler.deepcharter.creature.SporeClouds;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.support.DrifterArenas;
import io.github.pkeppeler.deepcharter.test.support.DrifterArenas.Arena;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;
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

    private static final int HOVER_TICKS = 60;
    private static final int DRIVE_TICKS = 80;

    /** Where gas was let out, in order: a Fabric event cannot be unregistered, so it keeps places only. */
    private static final List<Vec3> RELEASED = new CopyOnWriteArrayList<>();

    static {
        SporeClouds.RELEASED.register((_, centre, _) -> RELEASED.add(centre));
    }

    /**
     * A drifter beside a pod that drills swells a tick at a time, and a blow that does not kill it changes nothing. The
     * drill stops: the swell holds while the drifter is still drawn, then goes back, and it bursts at nothing. The
     * drill starts again as it sinks: it goes all the way back first, and then takes the whole tell again.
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
                        timesTold(arena.pilot(), "creature.deepcharter.swell_pod") == 1,
                        "the pilot is told once what the swell of a drifter means, not at each: %s",
                        arena.pilot().actionBarMessages());
                arena.clear();
                helper.succeed();
                return;
            }
            expect(helper, swell - was <= 1, "it swelled from %s to %s in a tick", was, swell);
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
        TestTicks.each(helper, () -> {
            Arena arena = made[0];
            if (arena == null) {
                return;
            }
            double gap = Math.sqrt(arena.pod().getBoundingBox().distanceToSqr(drifter[0].getBoundingBox()));
            if (drifter[0].hasBurst()) {
                expect(helper, cameAtRest[0], "it was swelling from the first tick it was drawn");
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
                    timesTold(inside[0], "creature.deepcharter.spores_foot") == 1
                            && timesTold(outside[0], "creature.deepcharter.spores_foot") == 0,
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

    /** Whether {@code person} was sent the action-bar line {@code key}, and how often. */
    private static long timesTold(MockPlayer person, String key) {
        return person.actionBarMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents told
                        && told.getKey().equals(key))
                .count();
    }

    /**
     * A pilot who sits in the gas is told so again and again, for as long as the hull falls, and what they see of the
     * gas is nothing a biome of ours scatters: the haze of the Spore Fields could not be told from it (#1212).
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 240)
    public void theGasSaysSoForAsLongAsItEatsAndLooksLikeNoBiomesAir(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = DrifterArenas.slot(FIRST_SLOT + 10);
        Arena[] made = {null};
        long[] since = {0};
        int hangs = TUNING.cloud().ticks();
        TestTicks.each(helper, () -> {
            if (made[0] == null || helper.getTick() - since[0] < hangs + 5) {
                return;
            }
            MockPlayer pilot = made[0].pilot();
            long told = timesTold(pilot, "creature.deepcharter.spores");
            // The action bar shows a line for 60 ticks, so one every 60 or sooner never leaves it.
            expect(helper, told >= hangs / 60 + 1, "the pilot was told %s times in %s ticks of gas", told, hangs);
            expect(
                    helper,
                    pilot.particlesSeen().contains(CreatureRegistry.SPORE_GAS),
                    "the edge of the gas was not shown: %s",
                    pilot.particlesSeen());
            Set<ParticleType<?>> gas = new HashSet<>(pilot.particlesSeen());
            gas.add(CreatureRegistry.SPORE_MOTE);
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
            SporeClouds.release(level, made[0].pod().position().add(0, 1, 0), 4.5);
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
