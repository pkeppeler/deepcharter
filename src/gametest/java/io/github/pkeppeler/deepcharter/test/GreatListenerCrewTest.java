package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListener;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.test.support.GreatListenerHall;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;

/** The Great Listener's fight (#929) as crews that make no mistake play it: how long it takes, and what it costs. */
public class GreatListenerCrewTest {
    private static final GreatListenerTuning TUNING = GreatListenerTuning.DEFAULT;
    private static final int WARNED = TUNING.legs().warnTicks();
    private static final int CREW_TICKS = GreatListenerHall.MAX_TICKS + 4800;
    /** Blocks a tick that a person walks. */
    private static final double WALK = 0.21;
    /** The share of their air at which one alone goes back for more: a stock suit lasts a minute here. */
    private static final float LOW_SUIT = 0.63f;

    private static final float FULL_SUIT = SuitTuning.DEFAULT.capacities().getFirst();

    /**
     * Crews that make no mistake, by what they see: one throws the decoys, whoever is nearest sets the charge, and all
     * keep off what rings. The log says how long each takes. One alone needs a minute and 20 s at the least, a charge
     * for each blow and a decoy for each time its nodes open; and a leg is always left to strike.
     */
    @GameTest(maxTicks = CREW_TICKS)
    public void aCrewOfOneDrivesItOffWithDecoys(GameTestHelper helper) {
        crew(helper, 6, 1, 0, 4);
    }

    @GameTest(maxTicks = CREW_TICKS)
    public void twoOnFootDriveItOff(GameTestHelper helper) {
        crew(helper, 7, 2, 0, 5);
    }

    @GameTest(maxTicks = CREW_TICKS)
    public void fourOnFootDriveItOff(GameTestHelper helper) {
        crew(helper, 8, 4, 0, 7);
    }

    @GameTest(maxTicks = CREW_TICKS)
    public void fourInTwoPodsDriveItOff(GameTestHelper helper) {
        crew(helper, 9, 2, 2, 7);
    }

    /** Fights it with so many on foot and so many pods that idle, which takes {@code blows}. */
    private static void crew(GameTestHelper helper, int index, int walkers, int pods, int blows) {
        CharterId[] charter = {null};
        int[] charges = {0};
        long[] up = {0};
        int[] steady = {0};
        GreatListenerHall.start(
                helper,
                index,
                hall -> {
                    for (int i = 0; i < walkers; i++) {
                        hall.person("ListenerCrew" + index + "x" + i, 16, 3 * i);
                    }
                    MockPlayer first = hall.people.getFirst();
                    charter[0] = hall.found(first);
                    for (int i = 0; i < pods; i++) {
                        hall.pod(19, 8 - 16 * i, hall.person("ListenerSeat" + index + "x" + i, 19, 11 - 16 * i));
                    }
                    for (MockPlayer other : hall.people) {
                        if (other != first) {
                            TestCharters.join(
                                    helper, hall.level.getServer(), charter[0], first.player(), other.player());
                        }
                    }
                    if (walkers == 1) {
                        // Theirs, which idles by the edge with nobody in it: its seat fills their suit.
                        hall.parked(20, 0);
                    }
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    List<MockPlayer> onFoot = hall.people.subList(0, walkers);
                    expect(helper, GreatListener.folded(hall.level, hall.lair) < 4, "a leg is always left");
                    if (hall.driven(charter[0]) >= 1) {
                        int took = hall.ticks - WARNED;
                        DeepCharter.LOGGER.info(
                                "Great Listener, {} on foot and {} pods: {} s, {} charges, {} decoys",
                                walkers,
                                pods,
                                took / 20,
                                charges[0],
                                hall.decoys.size());
                        expect(helper, charges[0] == blows, "%s blows, not %s", blows, charges[0]);
                        expect(helper, took >= 80 * 20, "it is over in %s s", took / 20);
                        expect(helper, walkers > 1 || hall.decoys.size() <= 4, "%s decoys", hall.decoys.size());
                        PodEntity air = hall.pods.isEmpty() ? null : hall.pods.getFirst();
                        expect(
                                helper,
                                walkers > 1 || (air != null && air.hull() >= air.maxHull() - 0.01f),
                                "the pod they breathe in stands whole");
                        hall.succeed();
                        return;
                    }
                    for (MockPlayer one : onFoot) {
                        expect(helper, one.player().isAlive(), "one died after %s charges", charges[0]);
                    }
                    // A leg that comes up is heard: what they hear is on its way for a tick or two.
                    long now = blasts(onFoot.getFirst()) - GreatListener.folded(hall.level, hall.lair);
                    steady[0] = now == up[0] ? steady[0] + 1 : 0;
                    up[0] = now;
                    if (steady[0] > 5) {
                        long heard = rises(onFoot.getFirst());
                        expect(helper, heard == now, "%s legs are up again, %s were heard", now, heard);
                    }
                    if (hall.ticks < WARNED) {
                        return;
                    }
                    Optional<Vec3> decoy = hall.decoys.stream()
                            .filter(place -> DrawSources.isSounding(hall.level, place))
                            .findFirst();
                    if (decoy.isEmpty()) {
                        Vec3 off = onFoot.getFirst().player().position().subtract(hall.at(0, 0));
                        hall.decoy(off.x > 0 ? -14 : 14, off.z > 0 ? -4 : 4);
                        return;
                    }
                    for (MockPlayer one : onFoot) {
                        if (walkers > 1) {
                            // How several share the seats of their pods is not played here.
                            SuitScenes.setReserve(one.player(), FULL_SUIT, true);
                        } else if (breathes(hall, one)) {
                            continue;
                        }
                        if (walks(hall, one, decoy.get())) {
                            charges[0]++;
                        }
                    }
                });
    }

    /** One tick of a person who goes to their pod for air while the nodes are shut: whether they are at it. */
    private static boolean breathes(GreatListenerHall hall, MockPlayer one) {
        PodEntity pod = hall.pods.getFirst();
        float left = SuitScenes.state(one.player()).reserve() / FULL_SUIT;
        if (one.player().isPassenger()) {
            if (left >= 0.98f) {
                one.player().stopRiding();
                hall.look(one, hall.at(17, 0), hall.at(0, 0));
            }
            return true;
        }
        if (left > LOW_SUIT || !hall.open().isEmpty()) {
            return false;
        }
        Vec3 here = one.player().position();
        Vec3 step = pod.position().subtract(here).multiply(1, 0, 1);
        if (step.length() < 3) {
            expect(hall.helper, one.player().startRiding(pod), "they sit down in their pod");
        } else {
            hall.look(one, here.add(step.normalize().scale(WALK)), pod.position());
        }
        return true;
    }

    /** One tick of somebody on foot: off what is about to be struck, else to a node and a charge on it. */
    private static boolean walks(GreatListenerHall hall, MockPlayer one, Vec3 decoy) {
        Vec3 here = one.player().position();
        Optional<Vec3> under =
                hall.struckNext().stream().filter(at -> at.closerThan(here, 6)).findFirst();
        Optional<Vec3> node = hall.open().stream()
                .filter(at -> at.distanceTo(decoy) > 9)
                .min(Comparator.comparingDouble(at -> at.distanceToSqr(here)));
        Vec3 to = under.map(at -> here.add(here.subtract(at).multiply(1, 0, 1).normalize()))
                .orElseGet(() -> node.map(at -> new Vec3(at.x, here.y, at.z)).orElse(here));
        if (under.isEmpty() && node.isPresent() && to.distanceTo(here) <= 2.6) {
            hall.look(one, here, node.get());
            return hall.plants(one);
        }
        Vec3 step = to.subtract(here).multiply(1, 0, 1);
        if (step.length() > 0.01) {
            hall.look(one, here.add(step.normalize().scale(Math.min(WALK, step.length()))), to.add(0, 1, 0));
        }
        return false;
    }

    /** How often {@code person} has heard a folded leg come up again. */
    private static long rises(MockPlayer person) {
        return GreatListenerHall.heard(person, DeepSound.CREATURE_GREAT_LISTENER_RISE);
    }

    /** How often {@code person} has heard a leg fold. */
    private static long blasts(MockPlayer person) {
        return GreatListenerHall.heard(person, DeepSound.CREATURE_GREAT_LISTENER_FOLD);
    }
}
