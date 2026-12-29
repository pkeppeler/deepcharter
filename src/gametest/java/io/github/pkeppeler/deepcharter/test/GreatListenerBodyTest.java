package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListener;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerBodies;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerBody;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerMotion;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose.Node;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose.Phase;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerTuning;
import io.github.pkeppeler.deepcharter.pod.PodSonarBurst;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.test.support.GreatListenerHall;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** What the Great Listener's body (#929) shows: that it is the fight's, that nothing snaps, and that it comes back. */
public class GreatListenerBodyTest {
    private static final GreatListenerTuning TUNING = GreatListenerTuning.DEFAULT;
    /** Its own, after those of the fight and the crews. */
    private static final int HALL = 10;

    private static final int WARNED = TUNING.legs().warnTicks();
    /** Blocks that an ankle may move in a tick but in a strike: a burst has it down from the roof, 18 blocks, in 8. */
    private static final double SWIFT = 4;

    /** Follows one body tick by tick, as a client does. */
    private static final class Watched {
        private final GreatListenerMotion motion = new GreatListenerMotion();
        private @Nullable GreatListenerPose last;
        private List<Vec3> ankles = List.of();
        int sent;

        GreatListenerPose look(GameTestHelper helper, GreatListenerHall hall) {
            GreatListenerBody body = GreatListenerBodies.in(hall.lair).orElseThrow();
            GreatListenerPose pose = body.pose();
            sent += pose.equals(last) ? 0 : 1;
            last = pose;
            double now = (double) hall.level.getGameTime();
            motion.tick(pose, body.middle(), body.roof(), now);
            List<Vec3> found = new ArrayList<>();
            for (int i = 0; i < pose.legs().size(); i++) {
                GreatListenerPose.Leg leg = pose.legs().get(i);
                Vec3 ankle = motion.ankle(i, body.middle(), now);
                found.add(ankle);
                boolean falls = leg.strike()
                        .filter(strike -> Math.abs(strike.falls() - now) <= 2)
                        .isPresent();
                if (!ankles.isEmpty() && !falls) {
                    double moved = ankle.distanceTo(ankles.get(i));
                    expect(helper, moved < SWIFT, "at %s leg %s goes %s blocks in a tick", hall.ticks, i, moved);
                }
            }
            ankles = found;
            return pose;
        }

        Vec3 ankle(int leg) {
            return ankles.get(leg);
        }
    }

    /**
     * Through a strike, a charge and a burst: a leg comes down on the place just as the strike does, the nodes that are
     * lit are those that take a charge, nothing snaps, and it is told only of what begins.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void itsBodyShowsWhatTheFightDoes(GameTestHelper helper) {
        Watched watched = new Watched();
        List<Vec3> hung = new ArrayList<>();
        int[] struck = {0};
        int[] blown = {0};
        GreatListenerHall.start(
                helper,
                HALL,
                hall -> {
                    hall.found(hall.person("ListenerBody", 0, 17));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    if (hall.ticks < 2) {
                        return;
                    }
                    GreatListenerPose pose = watched.look(helper, hall);
                    double now = (double) hall.level.getGameTime();
                    if (hall.ticks < WARNED - 5) {
                        expect(helper, pose.phase() == Phase.WARNS, "it warns: %s", pose.phase());
                        return;
                    }
                    if (hall.ticks == WARNED) {
                        hall.parked(15, 3);
                        hall.decoy(15, 3);
                    }
                    List<Vec3> lit = pose.legs().stream()
                            .filter(leg -> leg.node() == Node.LIT)
                            .map(leg -> leg.stand().add(0, TUNING.legs().nodeUp(), 0))
                            .toList();
                    expect(helper, lit.equals(hall.open()), "lit are %s, open %s", lit, hall.open());
                    List<Vec3> hangs = hall.struckNext();
                    if (hangs.isEmpty() && !hung.isEmpty()) {
                        struck[0]++;
                        // On the roof of the pod that is parked there.
                        double roof = hall.pods.getFirst().getBoundingBox().getYsize();
                        Vec3 ankle = hung.getFirst().add(0, roof + GreatListenerPose.ANKLE, 0);
                        expect(
                                helper,
                                watched.ankles.stream().anyMatch(at -> at.closerThan(ankle, 0.3)),
                                "a leg is down on %s, or %s over it, as it strikes: %s, %s",
                                hung,
                                roof,
                                pose.legs(),
                                watched.ankles);
                    }
                    hung.clear();
                    hung.addAll(hangs);
                    if (struck[0] == 1
                            && blown[0] == 0
                            && hangs.isEmpty()
                            && !hall.open().isEmpty()) {
                        Vec3 far = hall.open().stream()
                                .filter(node -> node.x < hall.middle.getX())
                                .findFirst()
                                .orElseThrow();
                        hall.before(hall.people.getFirst(), far);
                        expect(helper, hall.plants(hall.people.getFirst()), "it is set");
                        blown[0] = hall.ticks;
                    }
                    if (blown[0] == 0) {
                        return;
                    }
                    int since = hall.ticks - blown[0];
                    if (since == TUNING.legs().fuseTicks() / 2) {
                        expect(
                                helper,
                                pose.legs().stream()
                                                .filter(leg -> leg.node() == Node.BURNS)
                                                .count()
                                        == 1,
                                "one burns: %s",
                                pose);
                    }
                    if (since == TUNING.legs().fuseTicks() + 40) {
                        GreatListenerPose.Leg folded = pose.legs().stream()
                                .filter(leg -> leg.fold().isPresent())
                                .findFirst()
                                .orElseThrow();
                        double high = watched.ankle(pose.legs().indexOf(folded)).y - hall.middle.getY();
                        expect(helper, pose.folded(folded, now) == 1 && high > 15, "it is drawn up: %s", high);
                        // As one who comes back: a blow would shut it to a burst.
                        GreatListener.forget(hall.level, hall.lair);
                        GreatListener.rouse(hall.level, hall.lair);
                        hung.clear();
                        blown[0] = hall.ticks - 1000;
                    }
                    if (since == 1000 + WARNED + 30) {
                        PodSonarBurst.BURST
                                .invoker()
                                .onBurst(new SonarPing(hall.parked(0, 18), hall.level, hall.at(0, 18), 32, 32));
                    }
                    if (since == 1000 + WARNED + 60) {
                        expect(helper, pose.isHeld(now) && lit.size() == 4, "it is held with its nodes lit: %s", pose);
                    }
                    if (since == 1000 + WARNED + 200) {
                        expect(helper, !pose.isHeld(now), "the burst has let go: %s", pose);
                        expect(helper, watched.sent < 60, "it is told of what begins, not %s times", watched.sent);
                        hall.succeed();
                    }
                });
    }

    /** One that is gone comes back and shows the same; nothing hurts it, and where nobody woke it there is none. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aBodyThatIsGoneComesBack(GameTestHelper helper) {
        GreatListenerBody[] first = {null};
        GreatListenerHall.start(
                helper,
                HALL,
                hall -> {
                    hall.person("ListenerGone", 0, 17);
                    expect(helper, GreatListenerBodies.in(hall.lair).isEmpty(), "none is there");
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    Optional<GreatListenerBody> body = GreatListenerBodies.in(hall.lair);
                    if (hall.ticks == 5) {
                        first[0] = body.orElseThrow();
                        expect(
                                helper,
                                first[0].middle().equals(hall.at(0, 0)) && first[0].roof() > hall.middle.getY(),
                                "it is over the middle: %s, %s",
                                first[0].middle(),
                                first[0].roof());
                        expect(helper, !CreatureRegistry.GREAT_LISTENER.canSerialize(), "it is never saved");
                        expect(
                                helper,
                                !first[0].hurtServer(
                                        hall.level, hall.level.damageSources().fellOutOfWorld(), 1000),
                                "nothing hurts it");
                        first[0].discard();
                    }
                    if (hall.ticks == 7) {
                        expect(
                                helper,
                                body.isPresent()
                                        && body.get() != first[0]
                                        && body.get().pose().phase() == Phase.WARNS,
                                "another shows the same: %s",
                                body);
                        first[0] = body.get();
                        GreatListener.forget(hall.level, hall.lair);
                    }
                    if (hall.ticks == 30) {
                        expect(
                                helper,
                                body.isEmpty() && first[0].isRemoved(),
                                "a lair that is not the world's keeps none asleep");
                        hall.succeed();
                    }
                });
    }
}
