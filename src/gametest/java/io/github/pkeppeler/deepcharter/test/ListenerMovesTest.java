package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.ListenerTest.BED;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.BODY;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.COMING_TICKS;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.FLOOR;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.HALF;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.RINGING;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.Room;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.SAMPLE;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.Z;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.end;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.fit;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.room;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.told;
import static io.github.pkeppeler.deepcharter.test.ListenerTest.until;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.DrifterAlarm;
import io.github.pkeppeler.deepcharter.creature.Drifters;
import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import io.github.pkeppeler.deepcharter.creature.listener.Listener.Phase;
import io.github.pkeppeler.deepcharter.creature.listener.Listeners;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.GasHazard;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.DampedHead;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSonar;
import io.github.pkeppeler.deepcharter.pod.PodSonarBurst;
import io.github.pkeppeler.deepcharter.pod.SonarBurstTuning;
import io.github.pkeppeler.deepcharter.pod.SonarEcho;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * More server GameTests for Listeners (#929), in {@link ListenerTest}'s rooms and through its helpers: a pod that comes
 * back, how one walks and gives way, and what the alarm, a burst, a damped head and an echo do.
 */
public class ListenerMovesTest {
    /** A pod that has left the layer and come back cuts its first crystal unheard again. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aPodThatComesBackIsUnheardAtFirst(GameTestHelper helper) {
        Room[] into = {null};
        GameTestSequence sequence = room(helper, 17, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> into[0].pilot.setInput(SPRINT))
                .thenIdle(30)
                .thenExecute(() -> into[0].pilot.setInput(Input.EMPTY))
                .thenIdle(RINGING.graceGapTicks() + 5)
                .thenExecute(() -> {
                    Room room = into[0];
                    room.pilot.setInput(SPRINT);
                    room.stand(9, 0, 9);
                });
        until(sequence, into, Phase.WAKE, 60)
                .thenExecute(() -> {
                    Room room = into[0];
                    room.pilot.setInput(Input.EMPTY);
                    room.listener().discard();
                    room.listeners.clear();
                    BlockPos pocket = new BlockPos(room.x, TestLayers.worldY(4, 100), Z);
                    RoomCarver.carve(
                            room.level,
                            pocket.offset(-4, -2, -4),
                            pocket.offset(4, 6, 4),
                            LayerBlocks.HORNFELS.defaultBlockState());
                    RoomCarver.carve(
                            room.level,
                            pocket.offset(-3, 0, -3),
                            pocket.offset(3, 5, 3),
                            Blocks.AIR.defaultBlockState());
                    room.pod.setPos(Vec3.atBottomCenterOf(pocket));
                })
                .thenIdle(45)
                .thenExecute(() -> into[0].pod.setPos(into[0].at(6, 0, -6)))
                .thenIdle(BODY.wakeEvery())
                .thenExecute(() -> {
                    Room room = into[0];
                    room.pod.setFuel(100f);
                    room.stand(9, 0, 9);
                    room.pilot.setInput(SPRINT);
                })
                .thenIdle(50)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(helper, room.pod.drilling(), "the pod should be drilling");
                    expect(
                            helper,
                            room.listener().phase() == Phase.STAND,
                            "the first crystal after it came back is unheard, it is %s",
                            room.listener().phase());
                })
                .thenExecute(end(into));
    }

    /** One that a burst holds counts as what it was: one that walked is one of those awake, one that stood is not. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aStunnedOneCountsAsWhatItWas(GameTestHelper helper) {
        Room[] into = {null};
        Vec3[] decoy = {null};
        boolean[] alarm = {false};
        int held = 2000;
        room(helper, 14, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    for (int z : new int[] {-10, -5, 5, 10}) {
                        room.stand(11, 0, z);
                    }
                    // Two that stand are held as they stand: the other two are all that may wake.
                    for (Listener asleep : room.listeners.subList(0, 2)) {
                        Listeners.stun(room.level, asleep.position(), 0.5, held);
                    }
                    decoy[0] = room.at(-10, 0, 0);
                    DrawSources.addDecoy(room.level, decoy[0], 40, room.level.getGameTime() + held);
                })
                .thenWaitUntil(() -> {
                    for (Listener free : into[0].listeners.subList(2, 4)) {
                        expect(
                                helper,
                                free.phase() == Phase.WALK || free.phase() == Phase.CUT,
                                "those that are held as they stand keep nobody asleep, it is %s",
                                free.phase());
                    }
                })
                .thenExecute(() -> {
                    Room room = into[0];
                    for (Listener walker : room.listeners.subList(2, 4)) {
                        Listeners.stun(room.level, walker.position(), 0.5, held);
                    }
                    room.stand(11, 0, 0);
                    room.stand(11, 0, 2);
                    alarm[0] = DrifterAlarm.isRinging(room.level, FLOOR);
                })
                .thenIdle(4 * BODY.wakeEvery() + 40)
                .thenExecute(() -> {
                    Room room = into[0];
                    // Another test's alarm may ring in this zone, and leaves room for more.
                    boolean rings = alarm[0] || DrifterAlarm.isRinging(room.level, FLOOR);
                    long more = room.listeners.subList(4, 6).stream()
                            .filter(listener -> listener.phase() != Phase.STAND)
                            .count();
                    expect(
                            helper,
                            more <= (rings ? BODY.awakeAlarm() : 0),
                            "two that are held as they walk are two of those awake, %s more woke, alarm %s",
                            more,
                            rings);
                    DrawSources.removeDecoy(room.level, decoy[0]);
                })
                .thenExecute(end(into));
    }

    /** A pod with nobody aboard in its way stops it: it stands against the hull, never in it, and leaves it whole. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itStopsAtAnEmptyPodInItsWay(GameTestHelper helper) {
        Room[] into = {null};
        Vec3[] decoy = {null};
        double[] near = {Double.MAX_VALUE};
        boolean[] inside = {false};
        GameTestSequence sequence = room(helper, 15, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    room.pilot.player().stopRiding();
                    room.pilot.teleportTo(room.level, room.at(HALF - 1, 0, HALF - 1), 0f, 0f);
                    room.hull = room.pod.hull();
                    room.stand(9, 0, 0);
                    decoy[0] = room.at(-9, 0, 0);
                    DrawSources.addDecoy(room.level, decoy[0], 40, room.level.getGameTime() + 1000);
                });
        until(sequence, into, Phase.WALK, 120)
                .thenExecute(() -> into[0].mark = helper.getTick())
                .thenWaitUntil(() -> {
                    Room room = into[0];
                    AABB hull = room.pod.getBoundingBox();
                    AABB body = room.listener().getBoundingBox();
                    near[0] =
                            Math.min(near[0], hull.distanceToSqr(room.listener().position()));
                    inside[0] |= hull.intersects(body.deflate(0.01));
                    expect(helper, room.waited() > COMING_TICKS / 2, "it is still on its way");
                })
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(helper, !inside[0], "it never walks into the hull");
                    expect(helper, near[0] < 1, "it came up to the hull, %s blocks off", Math.sqrt(near[0]));
                    expect(helper, room.pod.hull() == room.hull, "and leaves an empty pod whole");
                    DrawSources.removeDecoy(room.level, decoy[0]);
                })
                .thenExecute(end(into));
    }

    /** With no way back it falls to dust; with one it walks home and stands again. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itWalksHomeWhereItCan(GameTestHelper helper) {
        Room[] into = {null};
        Vec3[] stood = {null};
        GameTestSequence sequence = room(helper, 7, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    stood[0] = room.stand(10, 0, 8).position();
                    // Long enough for a walk of 12 blocks and more, which it then has to go back.
                    DrawSources.addDecoy(room.level, room.at(-9, 0, 8), 40, room.level.getGameTime() + 160);
                });
        sequence = until(sequence, into, Phase.WALK, 120);
        sequence = until(sequence, into, Phase.FREEZE, 160);
        sequence = until(sequence, into, Phase.HOME, BODY.giveUpTicks() + 5)
                .thenIdle(5)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            told(room.pilot.actionBarMessages(), "listener_leaves"),
                            "the crew near the decoy is told that it is over: %s",
                            room.pilot.actionBarMessages());
                    // A burst on the way holds it, and then it goes on as deaf as it was.
                    Listeners.stun(room.level, room.listener().position(), 5, 40);
                    expect(helper, room.listener().phase() == Phase.STUNNED, "the burst holds it");
                });
        sequence = until(sequence, into, Phase.HOME, 45)
                .thenExecute(() ->
                        DrawSources.addDecoy(into[0].level, into[0].at(0, 0, 4), 40, into[0].level.getGameTime() + 20));
        until(sequence, into, Phase.STAND, COMING_TICKS)
                .thenExecute(() -> expect(
                        helper,
                        into[0].listener().position().distanceTo(stood[0]) < 0.1,
                        "it stands %s from where it stood",
                        into[0].listener().position().distanceTo(stood[0])))
                .thenExecute(() -> into[0].ping())
                .thenIdle(RINGING.echoTicks())
                .thenExecute(() -> expect(
                        helper,
                        into[0].listener().phase() == Phase.STAND,
                        "who waited it out is rid of it for a while, it is %s",
                        into[0].listener().phase()))
                .thenExecute(end(into));
    }

    /**
     * The way home goes down six steps: it asks for no way while it falls from one to the next, and comes down to
     * where it stood.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itWalksHomeDownSteps(GameTestHelper helper) {
        Room[] into = {null};
        Vec3[] stood = {null};
        int steps = 6;
        GameTestSequence sequence = room(helper, 11, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    for (int step = 1; step <= steps; step++) {
                        room.fill(-HALF, step - 1, 5, 5 - step, step - 1, 9, LayerBlocks.HORNFELS);
                    }
                    stood[0] = room.stand(10, 0, 7).position();
                    DrawSources.addDecoy(
                            room.level, room.at(-8, steps, 7), 40, room.level.getGameTime() + COMING_TICKS);
                })
                .thenWaitUntil(() -> expect(
                        helper,
                        into[0].listener().getY() > FLOOR + steps - 0.1,
                        "it should climb the steps, it is at %s",
                        into[0].listener().position().subtract(into[0].at(0, 0, 0))))
                .thenExecute(() -> DrawSources.removeDecoy(into[0].level, into[0].at(-8, steps, 7)));
        sequence = until(sequence, into, Phase.HOME, BODY.giveUpTicks() + 30);
        until(sequence, into, Phase.STAND, COMING_TICKS)
                .thenExecute(() -> expect(
                        helper,
                        into[0].listener().position().distanceTo(stood[0]) < 0.1,
                        "it stands %s from where it stood",
                        into[0].listener().position().distanceTo(stood[0])))
                .thenExecute(end(into));
    }

    /** One that a pod stands on gives way to a free side; with none, at the bottom of a shaft, it is dust. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itGivesWayToAPodAndIsDustUnderOneInAShaft(GameTestHelper helper) {
        Room[] into = {null};
        room(helper, 12, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> into[0].stand(0.8, 0, 0))
                .thenIdle(80)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            room.listener().phase() == Phase.STAND
                                    && !room.listener()
                                            .getBoundingBox()
                                            .deflate(0.11)
                                            .intersects(room.pod.getBoundingBox()),
                            "it stands whole beside the hull, it is %s at %s",
                            room.listener().phase(),
                            room.listener().position().subtract(room.at(0, 0, 0)));
                    room.listener().discard();
                    room.listeners.clear();
                    room.fill(-1, -6, -1, 1, -1, 1, Blocks.AIR);
                    room.pod.setPos(room.at(0, -6, 0));
                    room.pod.setOnGround(true);
                    room.stand(0, -6, 0);
                })
                .thenWaitUntil(() -> expect(
                        helper,
                        into[0].listener().phase() == Phase.DUST,
                        "with no side free it is dust, it is %s",
                        into[0].listener().phase()))
                .thenExecute(end(into));
    }

    /**
     * Crystal broken by hand is heard 16 blocks off, and half as far again under the alarm; a pocket of gas that goes
     * off rings nothing, and a charge in its place does.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theAlarmCarriesAHandFartherAndGasRingsNothing(GameTestHelper helper) {
        Room[] into = {null};
        boolean[] quiet = {false};
        BlockPos[] pocket = {null};
        GameTestSequence sequence = room(helper, 13, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    // 19.7 blocks from the crystal that is broken.
                    room.stand(8, 0, -2);
                    quiet[0] = !DrifterAlarm.isRinging(room.level, FLOOR);
                    breakCrystal(room, -10, -10);
                })
                .thenIdle(RINGING.handTicks())
                .thenExecute(() -> {
                    Room room = into[0];
                    // Another test's alarm may ring in this zone.
                    if (quiet[0] && !DrifterAlarm.isRinging(room.level, FLOOR)) {
                        expect(
                                helper,
                                room.listener().phase() == Phase.STAND,
                                "19.7 blocks off it hears no hand, it is %s",
                                room.listener().phase());
                    }
                    room.listener().discard();
                    room.listeners.clear();
                    room.stand(8, 0, -2);
                    DrifterAlarm.raise(room.level, FLOOR);
                })
                .thenIdle(BODY.wakeEvery())
                .thenExecute(() -> breakCrystal(into[0], -11, -10));
        sequence = until(sequence, into, Phase.WAKE, RINGING.handTicks())
                .thenIdle(2)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            told(room.walker.chatMessages(), "listener_woke_hand"),
                            "who broke it is told so: %s",
                            room.walker.chatMessages());
                    room.listener().discard();
                    room.listeners.clear();
                    room.stand(8, 0, 6);
                    pocket[0] = BlockPos.containing(room.at(9, -1, -9));
                    room.level.setBlock(pocket[0], HazardBlocks.GAS_POCKET.defaultBlockState(), Block.UPDATE_CLIENTS);
                })
                .thenIdle(BODY.wakeEvery())
                .thenExecute(() -> GasHazard.vent(into[0].level, pocket[0]))
                .thenIdle(RINGING.echoTicks())
                .thenExecute(() -> {
                    expect(
                            helper,
                            into[0].listener().phase() == Phase.STAND,
                            "gas rings nothing, it is %s",
                            into[0].listener().phase());
                    PodCharge.BLASTED.invoker().onBlasted(into[0].level, new AABB(pocket[0]), false);
                });
        until(sequence, into, Phase.WAKE, RINGING.echoTicks()).thenExecute(end(into));
    }

    private static void breakCrystal(Room room, int dx, int dz) {
        BlockPos crystal = BlockPos.containing(room.at(dx, -1, dz));
        room.walker.teleportTo(room.level, room.at(dx - 1, 0, dz - 1), 0f, 0f);
        expect(
                room.helper,
                room.walker.player().gameMode.destroyBlock(crystal),
                "the hand should break the crystal at %s",
                crystal);
    }

    /**
     * A burst holds the one near for five seconds, noise or not, and is a ring to the one out of its reach. It is
     * refused without the part, and again until it has charged.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aBurstStunsTheNearAndCallsTheFar(GameTestHelper helper) {
        Room[] into = {null};
        SonarBurstTuning burst = SonarBurstTuning.DEFAULT;
        room(helper, 8, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    room.pod.setPos(room.at(-10, 0, -10));
                    room.stand(-4, 0, -10);
                    room.stand(11, 0, 11);
                    expect(
                            helper,
                            PodSonarBurst.burst(room.pod).refusal().equals(Optional.of(PodSonarBurst.Refusal.NO_PART)),
                            "no part, no burst");
                    fit(room, ComponentTrack.SONAR_BURST);
                    float before = room.pod.fuel();
                    PodSonarBurst.Outcome out = PodSonarBurst.burst(room.pod);
                    expect(helper, out.refusal().isEmpty() && out.stunned() == 1, "with the part it bursts, %s", out);
                    expect(helper, room.pod.fuel() < before, "and pays for it");
                    expect(
                            helper,
                            PodSonarBurst.burst(room.pod).refusal().equals(Optional.of(PodSonarBurst.Refusal.CHARGING)),
                            "and then it charges");
                    expect(
                            helper,
                            room.listeners.getFirst().phase() == Phase.STUNNED
                                    && room.listeners.getLast().phase() == Phase.STAND,
                            "the near one is stunned and the far one is not: %s, %s",
                            room.listeners.getFirst().phase(),
                            room.listeners.getLast().phase());
                    // It would go to this, if it could.
                    DrawSources.addDecoy(room.level, room.at(-9, 0, -6), 12, room.level.getGameTime() + 400);
                })
                .thenIdle(RINGING.echoTicks())
                .thenExecute(() -> {
                    Room room = into[0];
                    Vec3 far = room.pod.position().add(0, burst.noiseBlocks() - 4, 0);
                    expect(
                            helper,
                            Drifters.heardBy(room.level, far, 1)
                                    .filter(noise -> noise.kind() == Drifters.Kind.BURST)
                                    .isPresent(),
                            "drifters %s blocks off hear it, they hear %s",
                            burst.noiseBlocks() - 4,
                            Drifters.heardBy(room.level, far, 1));
                    expect(
                            helper,
                            room.listeners.getLast().phase().awake(),
                            "the one out of its reach comes to it, it is %s",
                            room.listeners.getLast().phase());
                    expect(
                            helper,
                            room.listeners.getFirst().phase() == Phase.STUNNED,
                            "the near one is still held, whatever rings, it is %s",
                            room.listeners.getFirst().phase());
                })
                .thenIdle(burst.stunTicks() - RINGING.echoTicks() + 5)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            room.listeners.getFirst().phase() != Phase.STUNNED,
                            "and is let go after %s ticks",
                            burst.stunTicks());
                    DrawSources.removeDecoy(room.level, room.at(-9, 0, -6));
                })
                .thenExecute(end(into));
    }

    /**
     * Under a damped head crystal rings 12 blocks and no farther, and takes half as long again; rock is cut as fast as
     * ever.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aDampedHeadIsQuietAndSlowInCrystalAlone(GameTestHelper helper) {
        Room[] into = {null};
        double[] rows = new double[4];
        GameTestSequence sequence = room(helper, 9, PodRegistry.PROSPECTOR, into)
                // Farther off than a damped head is heard under the alarm that another room may have raised.
                .thenExecute(() -> into[0].stand(13, 0, 13))
                .thenIdle(5);
        // Crystal, then rock, each without the head and with it.
        for (int n = 0; n < 4; n++) {
            int run = n;
            sequence = sequence.thenExecute(() -> {
                        Room room = into[0];
                        room.fill(
                                -1,
                                -BED,
                                -1,
                                1,
                                -1,
                                1,
                                run % 2 == 0 ? LayerBlocks.LATTICE_CRYSTAL : LayerBlocks.SILTSTONE);
                        room.pod.setPos(room.at(0, 0, 0));
                        room.pod.setFuel(100f);
                        if (run == 2) {
                            fit(room, ComponentTrack.DAMPED_HEAD);
                        }
                        room.height = room.pod.getY();
                        room.pilot.setInput(SPRINT);
                    })
                    // Crystal is slow: a row takes seconds, and the ratio needs a few rows.
                    .thenIdle(run % 2 == 0 ? 900 : 300)
                    .thenExecute(() -> {
                        Room room = into[0];
                        rows[run] = room.height - room.pod.getY();
                        room.pilot.setInput(Input.EMPTY);
                        if (run == 2) {
                            expect(
                                    helper,
                                    room.listener().phase() == Phase.STAND,
                                    "18 blocks off it hears no crystal under a damped head, it is %s",
                                    room.listener().phase());
                        }
                    })
                    .thenIdle(RINGING.graceGapTicks() + 5);
        }
        sequence.thenExecute(() -> {
                    double rock = rows[1] / rows[3];
                    expect(
                            helper,
                            Math.abs(rows[0] / DampedHead.SLOWER - rows[2]) < 1,
                            "crystal takes half as long again, %s rows became %s",
                            rows[0],
                            rows[2]);
                    expect(
                            helper,
                            Math.abs(rock - 1) < 0.2,
                            "rock takes as long as before, %s rows became %s",
                            rows[1],
                            rows[3]);
                })
                .thenExecute(end(into));
    }

    /**
     * An Echo is in one ping's picture and gone from the next: contacts that moved where nothing is, which the
     * listener's part never hears; and the navigator is told once what to do about them.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void anEchoIsGoneFromTheNextPing(GameTestHelper helper) {
        Room[] into = {null};
        List<SonarEcho> first = new ArrayList<>();
        room(helper, 10, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    TestCharters.join(
                            helper,
                            room.level.getServer(),
                            Charters.charterOfOrThrow(
                                            room.level.getServer(),
                                            room.pilot.player().getUUID())
                                    .orElseThrow()
                                    .id(),
                            room.pilot.player(),
                            room.walker.player());
                    expect(helper, room.walker.player().startRiding(room.pod), "the navigator could not board");
                    fit(room, ComponentTrack.LISTENER);
                    long seed = 0;
                    while (RandomSource.create(seed).nextDouble() >= 0.2) {
                        seed++;
                    }
                    Listeners.seedEchoes(room.pod, RandomSource.create(seed));
                    room.ping();
                    first.addAll(moved(room));
                    expect(helper, !first.isEmpty(), "the ping has an Echo");
                    for (SonarEcho echo : first) {
                        double away = Math.sqrt(echo.pos().distToCenterSqr(room.pod.position()));
                        expect(
                                helper,
                                away > 8 && away <= SonarTuning.DEFAULT.rangeBlocks() + 1,
                                "it lies in the ping's reach and off the hull, %s away",
                                away);
                    }
                })
                .thenIdle(SonarTuning.DEFAULT.cooldownTicks() + 5)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(helper, PodListening.heard(room.pod).isEmpty(), "the geophone hears nothing");
                    room.ping();
                    expect(helper, moved(room).isEmpty(), "the next ping has none: %s", moved(room));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            told(room.walker.chatMessages(), "echo_gone"),
                            "the navigator is told what to do: %s",
                            room.walker.chatMessages());
                    expect(helper, !told(room.pilot.chatMessages(), "echo_gone"), "and nobody else");
                })
                .thenExecute(end(into));
    }

    private static List<SonarEcho> moved(Room room) {
        return PodSonar.reading(room.pod).orElseThrow().echoes().stream()
                .filter(echo -> echo.kind() == SonarKind.MOVED)
                .toList();
    }
}
