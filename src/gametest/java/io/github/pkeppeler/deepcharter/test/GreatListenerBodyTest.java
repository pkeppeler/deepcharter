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
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerRing;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerTuning;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSonarBurst;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.test.support.GreatListenerHall;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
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
            Optional<GreatListenerBody> shown = GreatListenerBodies.in(hall.lair);
            expect(helper, shown.isPresent(), "it has a body at %s", hall.ticks);
            GreatListenerBody body = shown.orElseThrow();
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

        /** The lids are off just those nodes that take a charge, or have one, and their feet are on the ground. */
        void lids(GameTestHelper helper, GreatListenerHall hall) {
            List<Vec3> open = hall.open();
            for (int i = 0; i < ankles.size(); i++) {
                GreatListenerPose.Leg leg = motion.pose().legs().get(i);
                boolean takes = open.contains(leg.stand().add(0, TUNING.legs().nodeUp(), 0));
                boolean isOff = motion.lid(i, 1f) > 0;
                double off = ankles.get(i).distanceTo(leg.stand().add(0, GreatListenerPose.ANKLE, 0));
                expect(
                        helper,
                        isOff == (takes || leg.node() == Node.BURNS) && (!isOff || off < 0.8),
                        "at %s leg %s, %s blocks from home, is drawn open: %s, and takes a charge: %s",
                        hall.ticks,
                        i,
                        off,
                        isOff,
                        takes);
            }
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
                    watched.lids(helper, hall);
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
                        expect(
                                helper,
                                pose.legs().stream()
                                        .flatMap(leg -> leg.strike().stream())
                                        .anyMatch(strike -> pose.left(strike, now) == 0
                                                && pose.closes(strike, now) == 0
                                                && pose.closes(strike, now - 1) > 0),
                                "the ring closes on the tick that it strikes: %s",
                                pose);
                    }
                    hung.clear();
                    hung.addAll(hangs);
                    if (struck[0] == 1
                            && blown[0] == 0
                            && hangs.isEmpty()
                            && hall.open().stream().anyMatch(node -> node.x < hall.middle.getX())) {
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
                        expect(
                                helper,
                                pose.legs().stream().anyMatch(leg -> leg.fold().isPresent()),
                                "a leg is folded: %s",
                                pose);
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
                    }
                    if (since > 1000 + WARNED && hall.soundingDecoy().isEmpty()) {
                        // It breaks one in four strikes.
                        hall.decoy(15, 3);
                    }
                    if (since > 1000 + WARNED + 200 && struck[0] >= 6) {
                        expect(helper, watched.sent < 100, "it is told of what begins, not %s times", watched.sent);
                        hall.succeed();
                    }
                });
    }

    /**
     * The ring on the ground is as wide as the strike hits: who stands on its outer edge is not hit, and who stands a
     * little within it is. It goes up a step, and is flat in the air round what flies.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void theRingIsWhereItHits(GameTestHelper helper) {
        GreatListenerHall.start(
                helper,
                HALL,
                hall -> {
                    hall.person("ListenerRing", 0, 17);
                    RoomCarver.carve(
                            hall.level,
                            hall.middle.offset(2, 0, 2),
                            hall.middle.offset(8, 1, 18),
                            Blocks.STONE.defaultBlockState());
                },
                hall -> {
                    double radius = GreatListenerRing.radius();
                    for (double up : new double[] {0, 4, 6}) {
                        Vec3 at = hall.at(0, 10).add(0, up, 0);
                        List<GreatListenerRing.Piece> ring =
                                GreatListenerRing.laid(hall.level, at, radius - 0.3, radius);
                        boolean stepped = false;
                        double widest = 0;
                        for (GreatListenerRing.Piece piece : ring) {
                            for (Vec3 corner : List.of(piece.a(), piece.b(), piece.c(), piece.d())) {
                                widest = Math.max(widest, Math.hypot(corner.x - at.x, corner.z - at.z));
                                double over = corner.y - at.y;
                                stepped |= over > 2;
                                expect(
                                        helper,
                                        over > 0 && over < (up == 0 && corner.x > at.x + 1 ? 2.1 : 0.1),
                                        "it lies on the ground, not %s over it at %s",
                                        over,
                                        corner);
                            }
                            Vec3 out = piece.b().subtract(at).multiply(1, 0, 1).normalize();
                            expect(
                                    helper,
                                    !hits(at, out.scale(radius)) && hits(at, out.scale(radius - 0.2)),
                                    "its edge is the edge of the strike, towards %s",
                                    out);
                        }
                        expect(helper, Math.abs(widest - radius) < 0.001, "it is %s wide", widest);
                        expect(helper, stepped == (up == 0), "it goes up the step, but not in the air: %s", stepped);
                    }
                    hall.succeed();
                });
    }

    private static boolean hits(Vec3 at, Vec3 off) {
        return GreatListenerRing.isUnder(at, EntityTypes.PLAYER.getDimensions().makeBoundingBox(at.add(off)));
    }

    /** The readout names a node just where a charge in the hand would go to it, set or refused. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void theReadoutNamesANodeThatAChargeGoesTo(GameTestHelper helper) {
        int[] set = {0};
        GreatListenerHall.start(
                helper,
                HALL,
                hall -> {
                    hall.found(hall.person("ListenerReads", 0, 17));
                    hall.parked(0, 14);
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    Vec3 near = hall.at(-9, 9).add(0, TUNING.legs().nodeUp(), 0);
                    if (hall.ticks == 5) {
                        hall.before(person, near);
                        expect(helper, !names(person), "no leg is down while it warns");
                    }
                    if (hall.ticks == WARNED) {
                        hall.decoy(15, -3);
                    }
                    if (set[0] == 0 && hall.open().contains(near)) {
                        hall.look(person, person.player().position(), near.add(0, 8, 0));
                        expect(helper, !names(person), "over the node is none");
                        hall.before(person, near);
                        expect(helper, names(person), "a lit node has its name");
                        // Sat down where they stand, a click is the pod's.
                        PodEntity pod = hall.pods.getFirst();
                        Vec3 parked = pod.position();
                        ServerPlayer player = person.player();
                        Vec3 stood = player.position();
                        float yaw = player.getYRot();
                        float pitch = player.getXRot();
                        expect(helper, player.startRiding(pod), "they sit down");
                        player.setPos(stood);
                        player.setYRot(yaw);
                        player.setXRot(pitch);
                        expect(helper, !names(person), "nobody sets one from a seat");
                        player.stopRiding();
                        pod.setPos(parked);
                        hall.before(person, near);
                        // With a pod in the crosshair a click sits them down in it.
                        expect(helper, !names(person, new EntityHitResult(pod)), "a pod takes the click");
                        expect(
                                helper,
                                pod.interact(player, InteractionHand.MAIN_HAND, pod.position())
                                        .consumesAction(),
                                "it does");
                        player.stopRiding();
                        // With a person in it the click goes on to what is in the hand.
                        MockPlayer between = hall.person("ListenerBetween", 0, 17);
                        hall.look(between, stood.lerp(near, 0.4).with(Direction.Axis.Y, stood.y), near);
                        hall.before(person, near);
                        expect(
                                helper,
                                !player.interactOn(between.player(), InteractionHand.MAIN_HAND, near)
                                        .consumesAction(),
                                "a person does not take it");
                        expect(
                                helper,
                                names(person, new EntityHitResult(between.player())),
                                "so the node has its name");
                        expect(helper, hall.plants(person), "and takes the charge");
                        set[0] = hall.ticks;
                    }
                    int since = hall.ticks - set[0];
                    if (set[0] > 0 && since == 10) {
                        expect(helper, names(person) && !hall.plants(person), "one that burns has it too");
                        // Another, which is shut meanwhile.
                        hall.before(person, hall.at(-9, -9).add(0, TUNING.legs().nodeUp(), 0));
                        expect(helper, names(person) && !hall.plants(person), "and one that is shut");
                        hall.before(person, near);
                    }
                    if (set[0] > 0 && since == TUNING.legs().fuseTicks() + 5) {
                        expect(helper, !names(person), "the leg is folded, and nothing is there");
                        hall.succeed();
                    }
                });
    }

    private static boolean names(MockPlayer person) {
        ServerPlayer player = person.player();
        return names(person, player.pick(player.blockInteractionRange(), 1f, false));
    }

    private static boolean names(MockPlayer person, HitResult hit) {
        return BlockReadouts.SHARED
                .resolve(person.player().level(), hit, person.player())
                .filter(readout -> readout.name().getContents() instanceof TranslatableContents name
                        && name.getKey().equals("readout.deepcharter.listener_node"))
                .isPresent();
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
