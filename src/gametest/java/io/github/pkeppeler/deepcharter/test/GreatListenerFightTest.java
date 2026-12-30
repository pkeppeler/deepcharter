package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.BossFightFlag;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.HeldFlag;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListener;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerTuning;
import io.github.pkeppeler.deepcharter.creature.greatlistener.LairData;
import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import io.github.pkeppeler.deepcharter.creature.listener.Listeners;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.GasHazard;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSonar;
import io.github.pkeppeler.deepcharter.pod.PodSonarBurst;
import io.github.pkeppeler.deepcharter.pod.SonarBurstPayload;
import io.github.pkeppeler.deepcharter.pod.SonarEcho;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.LooseCharges;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.ThrownKitEntity;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitTicker;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.GreatListenerHall;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OreBlocks;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The Great Listener's fight (#929), in halls of its own size: noise brings its legs down on the place that rang. */
public class GreatListenerFightTest {
    private static final GreatListenerTuning TUNING = GreatListenerTuning.DEFAULT;
    private static final int WARNED = TUNING.legs().warnTicks();
    private static final int DOWN = TUNING.legs().downTicks();

    private static boolean told(MockPlayer person, String line) {
        return person.actionBarMessages().stream()
                .anyMatch(message -> message.toString().contains("great_listener_" + line));
    }

    private static boolean read(MockPlayer person, String line) {
        return person.chatMessages().stream()
                .anyMatch(message -> message.toString().contains("great_listener_" + line));
    }

    /** The key of what {@code person} was last sent on the action bar. */
    private static String last(MockPlayer person) {
        return person.actionBarMessages().getLast().getContents() instanceof TranslatableContents said
                ? said.getKey()
                : "";
    }

    /**
     * It warns, and does nothing while all is quiet: an idle pod does not ring, nor does a person who walks. A decoy
     * brings its legs down with a lit node on each. A charge set on one by hand goes off, folds that leg and counts for
     * the charter, and then a leg strikes where it rang.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aChargeSetByHandOnALitNodeIsABlow(GameTestHelper helper) {
        CharterId[] charter = {null};
        List<Vec3> node = new ArrayList<>();
        int[] blown = {0};
        GreatListenerHall.start(
                helper,
                0,
                hall -> {
                    MockPlayer walker = hall.person("ListenerPlants", 0, 0);
                    charter[0] = hall.found(walker);
                    hall.pod(15, 0, hall.person("ListenerIdles", 15, 3));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer walker = hall.people.getFirst();
                    int since = hall.ticks - WARNED;
                    if (since == 100) {
                        expect(
                                helper,
                                hall.open().isEmpty(),
                                "nothing rings, and no leg is down: ground %s, moves %s",
                                hall.pods.getFirst().onGround(),
                                hall.pods.getFirst().getDeltaMovement());
                        hall.look(walker, hall.at(-7, -7), hall.node(-9, -9));
                        expect(helper, !hall.plants(walker), "there is no node to set it on");
                        hall.decoy(15, 15);
                    }
                    if (since == 100 + DOWN + 5) {
                        expect(
                                helper,
                                hall.open().size() >= 3,
                                "a lit node on each leg that does not strike: %s",
                                hall.open());
                        node.add(hall.open().getFirst());
                        hall.before(walker, node.getFirst());
                        expect(helper, hall.plants(walker), "it is set: %s", walker.actionBarMessages());
                        expect(helper, held(walker) == 0, "and used up");
                        expect(helper, !hall.plants(walker), "a node takes one");
                        expect(helper, held(walker) == 1, "the second stays in the hand");
                        hall.look(walker, hall.at(0, 0), hall.at(1, 0));
                    }
                    if (!node.isEmpty() && blown[0] == 0 && hall.driven(charter[0]) > 0) {
                        blown[0] = hall.ticks;
                        // The pod and the two people there: one is aboard.
                        expect(helper, hall.driven(charter[0]) == 0.25f, "a quarter: %s", hall.driven(charter[0]));
                        expect(helper, !hall.open().contains(node.getFirst()), "that leg folds");
                        hall.decoys.forEach(place -> DrawSources.removeDecoy(hall.level, place));
                    }
                    if (blown[0] > 0
                            && hall.struckNext().stream()
                                    .anyMatch(
                                            at -> at.closerThan(node.getFirst().subtract(0, 2.5, 0), 1))) {
                        hall.succeed();
                    }
                });
    }

    private static int held(MockPlayer person) {
        return person.player().getInventory().countItem(RepairRegistry.item(Consumable.DYNAMITE));
    }

    /**
     * It strikes the place that rang when the leg went up. Who stands there is hurt and lives, a pod there loses a
     * tenth of its hull, and whoever is elsewhere is left alone. Neither is thrown over the edge.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void itStrikesThePlaceAndThrowsNobodyOverTheEdge(GameTestHelper helper) {
        float[] hull = {0};
        int[] struck = {0};
        GreatListenerHall.start(
                helper,
                1,
                hall -> {
                    MockPlayer there = hall.person("ListenerStruck", 16, 1);
                    hall.person("ListenerSpared", 0, 0);
                    PodEntity pod = hall.pod(17, -2, hall.person("ListenerPilot", 17, 4));
                    hull[0] = pod.hull();
                    GreatListener.wake(hall.level, hall.lair);
                    expect(helper, there.player().getHealth() == 20, "whole");
                },
                hall -> {
                    ServerPlayer there = hall.people.getFirst().player();
                    PodEntity pod = hall.pods.getFirst();
                    if (hall.ticks == WARNED) {
                        // Inward of both, so that straight away from it leads over the edge.
                        hall.decoy(15, 0);
                    }
                    for (Vec3 at : List.of(there.position(), pod.position())) {
                        double off = at.subtract(hall.at(0, 0)).horizontalDistance();
                        expect(helper, off < TUNING.lair().radius(), "%s blocks from the middle: over the edge", off);
                    }
                    if (struck[0] == 0 && there.getHealth() < 20) {
                        struck[0] = hall.ticks;
                        // A mock does not move by itself: this is what its client is told.
                        expect(
                                helper,
                                there.getDeltaMovement().x < -0.1,
                                "it is thrown towards the middle: %s",
                                there.getDeltaMovement());
                    }
                    if (struck[0] > 0 && hall.ticks == struck[0] + 40) {
                        expect(helper, there.getHealth() >= 12, "it takes four hearts: %s", there.getHealth());
                        float lost = hull[0] - pod.hull();
                        float share = pod.maxHull() * TUNING.strike().hullShare();
                        expect(helper, Math.abs(lost - share) < 0.01f, "a tenth of the hull, not %s", lost);
                        expect(helper, hall.people.get(1).player().getHealth() == 20, "nobody else is hurt");
                        expect(helper, pod.getX() < hall.at(16, 0).x, "the pod is thrown inward: %s", pod.position());
                        hall.succeed();
                    }
                });
    }

    /**
     * A shot shuts every node for a moment, and a refused charge stays in the hand and says why. A burst of the sonar
     * holds it with its nodes open.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aShotShutsTheNodesAndABurstOpensThem(GameTestHelper helper) {
        GreatListenerHall.start(
                helper,
                2,
                hall -> {
                    hall.person("ListenerShoots", 0, 0);
                    hall.pod(17, 0, hall.person("ListenerBursts", 17, 3));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer shooter = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == WARNED + DOWN + 5) {
                        Vec3 node = hall.open().getFirst();
                        DrawSources.BANG.invoker().onBang(hall.level, hall.at(0, 0));
                        expect(helper, hall.open().isEmpty(), "a shot shuts them all");
                        hall.before(shooter, node);
                        expect(helper, !hall.plants(shooter), "it takes no charge");
                        expect(helper, held(shooter) == 1, "which stays in the hand");
                    }
                    if (hall.ticks == WARNED + DOWN + 8) {
                        expect(helper, told(shooter, "node_shut"), "told why: %s", shooter.actionBarMessages());
                        expect(helper, burst(hall) == 1, "the burst holds it");
                        expect(helper, hall.open().size() >= 3, "with its nodes open: %s", hall.open());
                    }
                    if (hall.ticks == WARNED + DOWN + 60) {
                        hall.before(shooter, hall.open().getFirst());
                        expect(helper, hall.plants(shooter), "one can be set now");
                        hall.succeed();
                    }
                });
    }

    /** With nobody there it sleeps after a minute; after a restart it warns again, and what was done stays done. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS + 1400)
    public void aRestartWarnsAgainAndAnEmptyLairSleeps(GameTestHelper helper) {
        CharterId[] charter = {null};
        int[] left = {0};
        GreatListenerHall.start(
                helper,
                3,
                hall -> {
                    charter[0] = hall.found(hall.person("ListenerReturns", 0, 0));
                    GreatListenerData.update(
                            hall.level.getServer(), charter[0], was -> new BossData.Record(0.5f, true));
                    GreatListener.wake(hall.level, hall.lair);
                    hall.decoy(15, 15);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == WARNED + DOWN + 5) {
                        expect(helper, hall.open().size() >= 3, "its legs are down");
                        GreatListener.forget(hall.level, hall.lair);
                        expect(helper, hall.open().isEmpty(), "the server stops");
                        expect(helper, awake(hall), "and has it awake");
                        expect(helper, GreatListener.rouse(hall.level, hall.lair), "it is back");
                    }
                    if (hall.ticks == 2 * WARNED + DOWN) {
                        expect(
                                helper,
                                hall.open().isEmpty() && hall.struckNext().isEmpty(),
                                "it warns again");
                        expect(helper, hall.driven(charter[0]) == 0.5f, "half driven off, as before");
                        person.leave();
                        left[0] = hall.ticks;
                    }
                    if (left[0] > 0 && hall.ticks == left[0] + TUNING.will().sleepTicks() - 20) {
                        expect(helper, awake(hall), "for a minute it waits");
                    }
                    if (left[0] > 0 && hall.ticks == left[0] + TUNING.will().sleepTicks() + 20) {
                        expect(helper, !awake(hall), "then it sleeps");
                        hall.succeed();
                    }
                });
    }

    private static boolean awake(GreatListenerHall hall) {
        return hall.level
                .getServer()
                .getDataStorage()
                .computeIfAbsent(GreatListenerData.TYPE)
                .isAwakeAt(hall.lair.middle());
    }

    /** A charter's own noise near the lair wakes it once ever; after that only a hand on the Nervium does. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void itHearsACharterOnce(GameTestHelper helper) {
        GreatListenerHall.start(
                helper,
                4,
                hall -> {
                    MockPlayer person = hall.person("ListenerHeard", 0, 0);
                    hall.person("ListenerNobody", 3, 0);
                    CharterId charter = hall.found(person);
                    GreatListener.hears(hall.level, hall.lair, hall.at(5, 0));
                    expect(helper, awake(hall), "its noise wakes it");
                    expect(
                            helper,
                            GreatListenerData.of(hall.level.getServer(), charter)
                                    .heard(),
                            "and it has heard them");
                    hall.clear();
                },
                hall -> {
                    if (hall.ticks == 1) {
                        MockPlayer nobody = hall.person("ListenerStray", 0, 0);
                        GreatListener.hears(
                                hall.level, hall.lair, nobody.player().position());
                        expect(helper, hall.open().isEmpty(), "one of no charter does not wake it");
                        expect(
                                helper,
                                GreatListener.rouse(hall.level, hall.lair),
                                "it was not awake, or it could not be roused");
                        hall.succeed();
                    }
                });
    }

    /**
     * Whoever sets a charge is told to walk away, and may: it goes off with nobody there and is their charter's blow.
     * So it is where the server stops first. A step out of the lair and back changes nothing else.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aChargeCountsWhoeverIsThere(GameTestHelper helper) {
        CharterId[] charter = {null};
        int down = WARNED + DOWN + 5;
        GreatListenerHall.start(
                helper,
                5,
                hall -> {
                    charter[0] = hall.found(hall.person("ListenerLeaves", 0, 0));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == down) {
                        hall.look(person, hall.at(25.5, 0), hall.at(0, 0));
                    }
                    if (hall.ticks == down + 2) {
                        hall.look(person, hall.at(0, 0), hall.at(1, 0));
                    }
                    if (hall.ticks == down + 4) {
                        expect(helper, hall.open().size() >= 3, "a moment outside changes nothing: %s", hall.open());
                        hall.before(person, hall.open().getFirst());
                        expect(helper, hall.plants(person), "it is set: %s", person.actionBarMessages());
                        hall.look(person, hall.at(25.5, 0), hall.at(0, 0));
                    }
                    if (hall.ticks == down + 4 + TUNING.legs().fuseTicks() + 5) {
                        expect(helper, hall.driven(charter[0]) == 0.25f, "a blow: %s", hall.driven(charter[0]));
                        GreatListener.forget(hall.level, hall.lair);
                        GreatListener.rouse(hall.level, hall.lair);
                        hall.look(person, hall.at(0, 0), hall.at(1, 0));
                    }
                    if (hall.ticks == 2 * down + TUNING.legs().fuseTicks() + 20) {
                        hall.before(person, hall.open().getFirst());
                        expect(helper, hall.plants(person), "another: %s", person.actionBarMessages());
                        GreatListenerData.update(
                                hall.level.getServer(), charter[0], was -> new BossData.Record(0.75f, true));
                        GreatListener.settle(hall.level.getServer());
                        expect(helper, hall.driven(charter[0]) == 1f, "it counts as the server stops");
                        expect(helper, !awake(hall), "and it was the last: a restart finds it gone");
                        UUID who = person.player().getUUID();
                        person.leave();
                        hall.people.add(MockPlayers.join(helper, "ListenerLeaves", who));
                    }
                    if (hall.ticks == 2 * down + TUNING.legs().fuseTicks() + 25) {
                        expect(helper, read(hall.people.getLast(), "gone"), "they are told as they come back");
                        hall.succeed();
                    }
                });
    }

    /** A leg stays folded for 75 s, a blow shuts every node for its rounds, and says how many are left. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS + 1200)
    public void aBlowShutsItTightAndFoldsALeg(GameTestHelper helper) {
        int[] blown = {0};
        int[] rounds = {0};
        boolean[] over = {false};
        GreatListenerHall.start(
                helper,
                0,
                hall -> {
                    hall.found(hall.person("ListenerCounts", 0, 0));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks >= WARNED && hall.soundingDecoy().isEmpty()) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == WARNED + DOWN + 5) {
                        hall.before(person, hall.node(-9, -9));
                        expect(helper, hall.plants(person), "it is set: %s", person.actionBarMessages());
                        expect(helper, hall.open().isEmpty(), "and the others are shut meanwhile: %s", hall.open());
                    }
                    boolean lifted = !hall.struckNext().isEmpty();
                    if (blown[0] == 0 && GreatListener.folded(hall.level, hall.lair) == 1) {
                        blown[0] = hall.ticks;
                        over[0] = lifted;
                    }
                    if (blown[0] == 0) {
                        return;
                    }
                    if (over[0] && !lifted) {
                        rounds[0]++;
                        if (rounds[0] < 4) {
                            expect(helper, hall.open().isEmpty(), "open after %s rounds", rounds[0]);
                        } else if (rounds[0] == 4) {
                            expect(helper, hall.open().size() >= 2, "shut after four: %s", hall.open());
                        }
                    }
                    over[0] = lifted;
                    if (hall.ticks == blown[0] + 1400) {
                        expect(helper, GreatListener.folded(hall.level, hall.lair) == 1, "folded for 72 s");
                        expect(helper, GreatListenerHall.rises(person) == 0, "and still");
                    }
                    if (hall.ticks == blown[0] + 1480) {
                        expect(helper, GreatListenerHall.rises(person) == 1, "it is heard as it comes up");
                        expect(
                                helper,
                                hall.open().stream().noneMatch(node -> node.closerThan(hall.at(-9, -9), 4)),
                                "for three seconds it has no node: %s",
                                hall.open());
                    }
                    if (hall.ticks == blown[0] + 1550) {
                        expect(helper, GreatListener.folded(hall.level, hall.lair) == 0, "and stands again");
                        expect(helper, rounds[0] >= 4, "only %s rounds", rounds[0]);
                        expect(helper, told(person, "tight"), "it counted down: %s", person.actionBarMessages());
                        expect(helper, told(person, "opens"), "and said that they open");
                        hall.succeed();
                    }
                });
    }

    /**
     * A pod that works rings, and shuts the nodes near it for as long as it does, which whoever tries one is told. Two
     * side by side are one place: neither is struck twice.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aWorkingPodRingsAndShutsTheNodesNearIt(GameTestHelper helper) {
        float[] hull = {0, 0};
        int[] struck = {0, 0};
        GreatListenerHall.start(
                helper,
                1,
                hall -> {
                    hall.person("ListenerTries", 0, 0);
                    hall.pod(12, 12, hall.person("ListenerFlies", 12, 15));
                    hall.pod(15, 12, hall.person("ListenerBeside", 15, 15));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks >= WARNED && struck[0] == 0) {
                        for (int i = 0; i < 2; i++) {
                            PodEntity pod = hall.pods.get(i);
                            pod.setPos(hall.at(12 + 3 * i + 0.1 * (hall.ticks % 2), 12));
                            hull[i] = pod.hull();
                        }
                    }
                    if (hall.ticks == WARNED + DOWN + 5) {
                        expect(helper, hall.struckNext().size() == 1, "one leg: %s", hall.struckNext());
                        expect(helper, hall.struckNext().getFirst().closerThan(hall.at(13, 12), 4), "over the pods");
                        expect(
                                helper,
                                hall.open().stream().allMatch(node -> node.distanceTo(hall.at(12, 12)) > 12)
                                        && !hall.open().isEmpty(),
                                "only the far nodes are open: %s",
                                hall.open());
                        // The leg nearest the pods is the one that strikes: this one stands, 12 blocks from them.
                    }
                    if (struck[0] == 0
                            && hall.pods.getFirst().hull()
                                    < hall.pods.getFirst().maxHull() - 1) {
                        struck[0] = 1;
                        float lost = hull[0] - hall.pods.getFirst().hull();
                        float share =
                                hall.pods.getFirst().maxHull() * TUNING.strike().hullShare();
                        expect(helper, lost < share + 0.01f, "one strike, not %s", lost);
                        struck[1] = hall.ticks;
                    }
                    if (struck[1] > 0 && hall.ticks == struck[1] + 30) {
                        // Its foot is home, and the pods have only just stopped.
                        hall.look(person, hall.at(7, 7), hall.node(9, 9));
                        expect(helper, !hall.plants(person), "the node by the pods is shut");
                    }
                    // What a person reads is on its way for a tick.
                    if (struck[1] > 0 && hall.ticks == struck[1] + 33) {
                        expect(helper, told(person, "node_pod"), "and says why: %s", person.actionBarMessages());
                        hall.succeed();
                    }
                });
    }

    /** Crystal broken by hand rings all over the lair, though a decoy sounds down in a well under it. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void crystalBrokenByHandRings(GameTestHelper helper) {
        BlockPos[] crystal = {BlockPos.ZERO};
        GreatListenerHall.start(
                helper,
                2,
                hall -> {
                    MockPlayer person = hall.person("ListenerBreaks", 19, 0);
                    crystal[0] = hall.middle.offset(20, 0, 0);
                    hall.level.setBlock(crystal[0], LayerBlocks.LATTICE_CRYSTAL.defaultBlockState(), Block.UPDATE_ALL);
                    expect(helper, person.player().isAlive(), "there");
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    if (hall.ticks == WARNED) {
                        Vec3 well = hall.at(0, 0).subtract(0, 20, 0);
                        DrawSources.addDecoy(hall.level, well, 40, hall.level.getGameTime() + 400);
                        hall.decoys.add(well);
                        hall.people.getFirst().player().gameMode.destroyBlock(crystal[0]);
                    }
                    if (hall.ticks > WARNED
                            && hall.struckNext().stream()
                                    .anyMatch(at -> at.closerThan(Vec3.atCenterOf(crystal[0]), 2))) {
                        hall.succeed();
                    }
                    expect(helper, hall.ticks < WARNED + 200, "it has not heard the crystal");
                });
    }

    /**
     * A thrown charge that lands by a node shuts it, does nothing to it and opens no hole in the floor, and whoever
     * threw it is told how it is done. One set by hand beside a node stays in the hand.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void onlyAHandOnTheNodeHurtsIt(GameTestHelper helper) {
        CharterId[] charter = {null};
        int down = WARNED + DOWN + 5;
        GreatListenerHall.start(
                helper,
                3,
                hall -> {
                    charter[0] = hall.found(hall.person("ListenerThrows", 0, 0));
                    GreatListener.wake(hall.level, hall.lair);
                    BlockPos floor = hall.middle.below();
                    // A thrown charge clears rock only where there is Company rock in it.
                    BlockPos.betweenClosed(hall.middle.offset(-12, -1, -12), hall.middle.offset(-6, -1, -6))
                            .forEach(at -> hall.level.setBlock(
                                    at, HazardBlocks.COMPANY_ROCK.defaultBlockState(), Block.UPDATE_ALL));
                    MockPlayer person = hall.people.getFirst();
                    expect(
                            helper,
                            !ChargeUse.useOn(person.player(), Consumable.DYNAMITE, floor, Direction.UP)
                                    .consumesAction(),
                            "no charge on the floor while it warns");
                    expect(helper, held(person) == 1, "it stays in the hand");
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == 2) {
                        expect(helper, told(person, "not_yet"), "told why: %s", person.actionBarMessages());
                    }
                    if (hall.ticks == WARNED) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == down) {
                        hall.look(person, hall.at(0, 0), hall.at(3, 0));
                        expect(helper, inHand(person) == LooseCharges.InHand.Does.REFUSES, "none on the floor");
                        for (Vec3 off : List.of(
                                hall.at(0, 0).subtract(0, 8, 0),
                                hall.at(23, 0),
                                hall.at(0, 0).add(0, 20, 0))) {
                            hall.look(person, off, off.add(1, 0, 0));
                            expect(
                                    helper,
                                    inHand(person) == LooseCharges.InHand.Does.NOTHING,
                                    "its floor ends before %s",
                                    off);
                        }
                        expect(helper, spares(hall, 20, -1), "no blast opens its floor, to the edge");
                        expect(helper, !spares(hall, 23, -1) && !spares(hall, 20, -2), "nor is anything else spared");
                        ThrownKitEntity.LANDED.invoker().onLanded(hall.level, hall.at(-9, -9), person.player(), false);
                    }
                    if (hall.ticks == down + 1) {
                        PodCharge.BLASTED
                                .invoker()
                                .onBlasted(
                                        hall.level, AABB.ofSize(hall.at(-9, -9).add(0, 9, 0), 3, 3, 3), false);
                        PodCharge.BLASTED
                                .invoker()
                                .onBlasted(
                                        hall.level, AABB.ofSize(hall.at(-9, -9).add(0, 1, 0), 3, 3, 3), true);
                    }
                    if (hall.ticks == down + 3) {
                        expect(helper, told(person, "not_here"), "told why: %s", person.actionBarMessages());
                        expect(
                                helper,
                                !told(person, "by_hand"),
                                "no flare, no gas and no charge farther off is meant for a node");
                    }
                    if (hall.ticks == down + 6) {
                        hall.look(person, hall.at(-6, -6), hall.at(-9, -9));
                        expect(
                                helper,
                                ChargeUse.use(person.player(), Consumable.THROWN_CHARGE)
                                        .consumesAction(),
                                "it is thrown: %s",
                                person.actionBarMessages());
                    }
                    if (hall.ticks == down + 26) {
                        expect(
                                helper,
                                hall.open().stream().noneMatch(node -> node.closerThan(hall.at(-9, -9), 4)),
                                "its landing shuts the node: %s",
                                hall.open());
                        expect(helper, told(person, "by_hand"), "told how: %s", person.actionBarMessages());
                    }
                    if (hall.ticks == down + 120) {
                        expect(helper, hall.driven(charter[0]) == 0, "it is no blow");
                        expect(
                                helper,
                                BlockPos.betweenClosedStream(
                                                hall.middle.offset(-14, -1, -14), hall.middle.offset(-4, -1, -4))
                                        .noneMatch(at ->
                                                hall.level.getBlockState(at).isAir()),
                                "it opens no hole in the floor");
                        hall.succeed();
                    }
                });
    }

    private static LooseCharges.InHand.Does inHand(MockPlayer person) {
        return LooseCharges.IN_HAND.invoker().onUse(person.player());
    }

    private static boolean spares(GreatListenerHall hall, int east, int up) {
        return PodCharge.SPARES.invoker().spares(hall.level, hall.middle.offset(east, up, 0));
    }

    /** What rings within 48 blocks of the world's lair wakes it: a charge, and a drill in crystal. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aChargeOrADrillNearWakesIt(GameTestHelper helper) {
        GreatListenerHall.start(
                helper,
                4,
                hall -> {
                    MinecraftServer server = hall.level.getServer();
                    Vec3 far = hall.at(35, 0);
                    MockPlayer blaster = hall.person("ListenerBlasts", 35, 0);
                    MockPlayer driller = hall.person("ListenerDrills", 35, 3);
                    MockPlayer watcher = hall.person("ListenerWatches", 35, 6);
                    watcher.player().setGameMode(GameType.SPECTATOR);
                    CharterId done = hall.found(hall.person("ListenerVeteran", 35, 8));
                    GreatListenerData.update(server, done, was -> new BossData.Record(1, true));
                    hall.found(blaster);
                    CharterId drills = hall.found(driller);
                    PodEntity pod = hall.pod(35, 5, driller);
                    WorldData.with(server, LairData.TYPE, LairData.of(hall.lair), () -> {
                        PodDrill.CUTTING.invoker().onCutting(pod, hall.level, false);
                        expect(helper, !awake(hall), "a drill in plain rock does not wake it");
                        PodCharge.BLASTED.invoker().onBlasted(hall.level, AABB.ofSize(far, 3, 3, 3), false);
                        expect(helper, awake(hall), "a charge wakes it");
                    });
                    hall.clearFight();
                    // Both were near and are heard, the first by its waking; the second is not yet.
                    expect(
                            helper,
                            !GreatListenerData.of(server, drills).heard(),
                            "awake already, it has not come for this one's noise");
                    WorldData.with(server, LairData.TYPE, LairData.of(hall.lair), () -> {
                        PodDrill.CUTTING.invoker().onCutting(pod, hall.level, true);
                        expect(helper, awake(hall), "a drill in crystal wakes it");
                        hall.clearFight();
                        PodDrill.CUTTING.invoker().onCutting(pod, hall.level, true);
                        expect(helper, !awake(hall), "but only once for each charter");
                        // As the server that stops with it awake finds it.
                        GreatListener.wake(hall.level, hall.lair);
                        GreatListener.forget(hall.level, hall.lair);
                        GreatListener.wakeAgain(server);
                        expect(helper, !GreatListener.rouse(hall.level, hall.lair), "it is awake after a restart");
                    });
                },
                hall -> {
                    if (hall.ticks == 2) {
                        expect(
                                helper,
                                read(hall.people.getFirst(), "heard"),
                                "they are told that it has heard them: %s",
                                hall.people.getFirst().chatMessages());
                        expect(
                                helper,
                                hall.people.stream()
                                                .filter(one -> read(one, "heard"))
                                                .count()
                                        == 2,
                                "but not one who only watches, nor one whose charter has driven it off");
                        hall.succeed();
                    }
                });
    }

    /** Whoever was there in the last minute counts for what it takes; one of no charter does not keep it going. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void whoWasThereCountsAndAStrayKeepsNothingGoing(GameTestHelper helper) {
        CharterId[] charter = {null};
        int down = WARNED + DOWN + 5;
        int second = down + 600;
        int[] over = {0};
        GreatListenerHall.start(
                helper,
                5,
                hall -> {
                    charter[0] = hall.found(hall.person("ListenerStays", 0, 0));
                    hall.person("ListenerGoes", 0, 3);
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    MockPlayer stray = hall.people.getLast();
                    if (hall.ticks >= WARNED && hall.soundingDecoy().isEmpty()) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == WARNED + 5) {
                        expect(
                                helper,
                                BossFightFlag.on(person.player()) && BossFightFlag.on(stray.player()),
                                "both are in the fight");
                        // arrived-ok: out of the lair, in chunks the test holds
                        stray.teleportTo(hall.level, hall.at(25.5, 0), 0f, 0f);
                    }
                    if (hall.ticks == WARNED + 10) {
                        expect(helper, BossFightFlag.on(person.player()), "the one inside still is");
                        expect(helper, !BossFightFlag.on(stray.player()), "the one past the ring is not");
                    }
                    if (hall.ticks == down) {
                        hall.before(person, hall.node(-9, -9));
                        expect(helper, hall.plants(person), "it is set: %s", person.actionBarMessages());
                        hall.look(person, hall.at(0, 0), hall.at(1, 0));
                    }
                    if (hall.ticks == down + TUNING.legs().fuseTicks() + 5) {
                        expect(helper, hall.driven(charter[0]) == 0.2f, "one of five: %s", hall.driven(charter[0]));
                        GreatListenerData.update(
                                hall.level.getServer(), charter[0], was -> new BossData.Record(0.9f, true));
                        // arrived-ok: as above
                        stray.teleportTo(hall.level, hall.at(0, 3), 0f, 0f);
                    }
                    if (hall.ticks >= second
                            && hall.driven(charter[0]) < 1
                            && !hall.open().isEmpty()) {
                        hall.before(person, hall.open().getFirst());
                        hall.plants(person);
                        hall.look(person, hall.at(25.5, 0), hall.at(0, 0));
                    }
                    if (over[0] == 0 && hall.driven(charter[0]) >= 1) {
                        expect(helper, !awake(hall), "it goes, though one of no charter is there");
                        over[0] = hall.ticks;
                    }
                    if (over[0] > 0 && hall.ticks == over[0] + 3) {
                        expect(helper, read(stray, "over_no_charter"), "whoever has no charter is told to sign on");
                        expect(helper, read(person, "over"), "and whose blow it was, 25 blocks off");
                        expect(helper, !BossFightFlag.on(person.player()), "nobody is in a fight that is over");
                        hall.succeed();
                    }
                });
    }

    /**
     * The flag a story message waits by (#2804) is on from the waking for those in the lair, and goes off when they
     * leave the fight, change the level, die or log off. It is not the flag of a hold.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void theFightFlagGoesOffOnEveryWayOut(GameTestHelper helper) {
        ServerLevel nether =
                Objects.requireNonNull(helper.getLevel().getServer().getLevel(Level.NETHER), "a nether");
        MockPlayer[] logger = {null};
        GreatListenerHall.start(
                helper,
                2,
                hall -> {
                    hall.found(hall.person("ListenerFlag", 0, 0));
                    logger[0] = hall.person("ListenerLogsOff", 0, 3);
                    expect(helper, !BossFightFlag.on(logger[0].player()), "off before the waking");
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer walker = hall.people.getFirst();
                    switch (hall.ticks) {
                        case 5 -> {
                            expect(helper, BossFightFlag.on(walker.player()), "on once it has woken");
                            expect(helper, !HeldFlag.on(walker.player()), "nothing has hold of them");
                            // arrived-ok: out of the ring, in chunks the test holds
                            walker.teleportTo(hall.level, hall.at(27, 0), 0f, 0f);
                        }
                        case 10 -> {
                            expect(helper, !BossFightFlag.on(walker.player()), "off for one who left the fight");
                            // arrived-ok: as above
                            walker.teleportTo(hall.level, hall.at(0, 0), 0f, 0f);
                        }
                        case 15 -> {
                            expect(helper, BossFightFlag.on(walker.player()), "on again for one who is back");
                            walker.teleportTo(nether, new Vec3(0.5, 64, 0.5), 0, 0);
                            expect(helper, !BossFightFlag.on(walker.player()), "off at the change of level");
                        }
                        case 20 -> {
                            expect(helper, !BossFightFlag.on(walker.player()), "and stays off down there");
                            // arrived-ok: as above
                            walker.teleportTo(hall.level, hall.at(0, 0), 0f, 0f);
                        }
                        case 25 -> {
                            expect(helper, BossFightFlag.on(walker.player()), "on again");
                            walker.player()
                                    .hurtServer(
                                            hall.level,
                                            walker.player().damageSources().genericKill(),
                                            Float.MAX_VALUE);
                        }
                        case 30 -> {
                            expect(helper, !BossFightFlag.on(walker.player()), "off for the dead");
                            walker.respawn();
                        }
                        case 35 -> {
                            expect(helper, !BossFightFlag.on(walker.player()), "off for one who has come back to life");
                            expect(helper, BossFightFlag.on(logger[0].player()), "the other is still in it");
                            UUID id = logger[0].player().getUUID();
                            logger[0].leave();
                            logger[0] = MockPlayers.join(helper, "ListenerLogsOff", id);
                            expect(helper, !BossFightFlag.on(logger[0].player()), "off for one who logs in again");
                        }
                        case 40 -> {
                            expect(helper, !BossFightFlag.on(logger[0].player()), "and it stays off");
                            hall.succeed();
                        }
                        default -> {}
                    }
                });
    }

    /** A decoy lasts four strikes, and nobody past the edge of the floor is thrown at all. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aDecoyLastsFourStrikesAndWhoIsPastTheEdgeStays(GameTestHelper helper) {
        int[] rounds = {0};
        boolean[] over = {false};
        GreatListenerHall.start(
                helper,
                0,
                hall -> {
                    hall.pod(21.5, 0, hall.person("ListenerEdge", 21.5, 3));
                    hall.pods.getFirst().setHull(hall.pods.getFirst().maxHull());
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    PodEntity pod = hall.pods.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(19, 0);
                    }
                    boolean lifted = !hall.struckNext().isEmpty();
                    if (over[0] && !lifted) {
                        rounds[0]++;
                        expect(helper, pod.hull() < pod.maxHull(), "it strikes the pod");
                        boolean sounds = DrawSources.isSounding(hall.level, hall.decoys.getFirst());
                        expect(helper, sounds == (rounds[0] < 4), "after %s strikes it sounds: %s", rounds[0], sounds);
                    }
                    over[0] = lifted;
                    expect(helper, Math.abs(pod.getX() - hall.at(21.5, 0).x) < 0.3, "it stays: %s", pod.position());
                    if (rounds[0] == 4) {
                        hall.succeed();
                    }
                });
    }

    /** A burst while its legs are on their way brings them down whole, with their nodes open. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aBurstBringsHalfLoweredLegsDown(GameTestHelper helper) {
        GreatListenerHall.start(
                helper,
                1,
                hall -> {
                    hall.pod(17, 0, hall.person("ListenerHalf", 17, 3));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    if (hall.ticks == WARNED) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == WARNED + DOWN / 2 + 10) {
                        // Their feet are on the ground after 8 ticks: a node opens no sooner than that is seen.
                        expect(helper, hall.open().size() == 4, "four nodes: %s", hall.open());
                        hall.succeed();
                    }
                    if (hall.ticks == WARNED + DOWN / 2) {
                        expect(helper, hall.open().isEmpty(), "they are on their way");
                        burst(hall);
                    }
                });
    }

    /** A ping marks the nodes of the legs that stand, and nothing of it while none does. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aPingMarksTheNodesThatStand(GameTestHelper helper) {
        GreatListenerHall.start(
                helper,
                0,
                hall -> {
                    PodEntity pod = hall.parked(PodRegistry.PROSPECTOR, 0, 0);
                    expect(helper, hall.person("ListenerPings", 0, 3).player().startRiding(pod), "they board");
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    if (hall.ticks == WARNED + 5) {
                        // One ping in four has a false contact somewhere: what is there is in every one.
                        List<BlockPos> marks = new ArrayList<>(marks(hall));
                        for (int ping = 0; ping < 7; ping++) {
                            marks.retainAll(marks(hall));
                        }
                        expect(
                                helper,
                                hall.lair.feet().stream()
                                        .noneMatch(foot -> marks.stream().anyMatch(at -> at.closerThan(foot, 4))),
                                "no leg stands: %s",
                                marks);
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == WARNED + 5 + DOWN + 5) {
                        List<BlockPos> nodes =
                                hall.open().stream().map(BlockPos::containing).toList();
                        expect(helper, nodes.size() >= 3, "its legs are down: %s", nodes);
                        expect(helper, marks(hall).containsAll(nodes), "%s are marked, not %s", marks(hall), nodes);
                        // As much ore round the pod as in a real lair, all of it nearer than any node.
                        PodEntity pod = hall.pods.getFirst();
                        BlockPos.betweenClosedStream(
                                        pod.blockPosition().offset(-4, 1, -4),
                                        pod.blockPosition().offset(4, 5, 4))
                                .filter(at -> (at.getX() + at.getY() + at.getZ()) % 2 == 0)
                                .forEach(at -> hall.level.setBlock(
                                        at, OreBlocks.of(OreType.IRONIUM).defaultBlockState(), Block.UPDATE_CLIENTS));
                        PodSonar.Result result = PodSonar.ping(pod);
                        expect(helper, result == PodSonar.Result.PINGED, "it pings: %s", result);
                        List<SonarEcho> echoes =
                                PodSonar.reading(pod).orElseThrow().echoes();
                        expect(helper, echoes.size() == SonarTuning.DEFAULT.maxEchoes(), "%s echoes", echoes.size());
                        long found = echoes.stream()
                                .filter(echo -> echo.kind() == SonarKind.NODE)
                                .count();
                        expect(helper, found == marks(hall).size() && found >= 3, "%s nodes among the ore", found);
                        hall.succeed();
                    }
                });
    }

    /** The nodes that a ping of the hall's pod shows. */
    private static List<BlockPos> marks(GreatListenerHall hall) {
        PodEntity pod = hall.pods.getFirst();
        List<BlockPos> marks = new ArrayList<>();
        SonarEvents.COLLECT.invoker().collect(new SonarPing(pod, hall.level, pod.position(), 48, 0), (kind, at) -> {
            if (kind == SonarKind.NODE) {
                marks.add(at);
            }
        });
        return marks;
    }

    /** One danger at a time: no small Listener wakes in its lair while it is awake, and one does once it is gone. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void noSmallListenerWakesBesideIt(GameTestHelper helper) {
        List<Listener> small = new ArrayList<>();
        int asleep = WARNED + 200;
        GreatListenerHall.start(
                helper,
                1,
                hall -> {
                    hall.person("ListenerSmall", 0, 0);
                    small.add(Listeners.stage(hall.level, hall.at(5, 0)));
                    TestCleanups.onFinish(helper, () -> small.forEach(Listener::discard));
                    GreatListener.wake(hall.level, hall.lair);
                    hall.decoy(-12, 0);
                },
                hall -> {
                    Listener listener = small.getFirst();
                    if (hall.ticks <= asleep) {
                        expect(helper, listener.phase() == Listener.Phase.STAND, "it wakes beside the Great Listener");
                    }
                    if (hall.ticks == asleep) {
                        GreatListener.forget(hall.level, hall.lair);
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks > asleep && listener.phase() != Listener.Phase.STAND) {
                        hall.succeed();
                    }
                });
    }

    /** What it takes grows with who is there, and ends at a dozen. */
    @GameTest
    public void whatItTakesGrowsWithTheCrew(GameTestHelper helper) {
        GreatListenerTuning.Will will = TUNING.will();
        expect(helper, will.whole(1, 1) == 4, "a crew of one: %s", will.whole(1, 1));
        expect(helper, will.whole(0, 1) == 4, "one on foot: %s", will.whole(0, 1));
        expect(helper, will.whole(1, 3) == 6, "a pod and three on foot: %s", will.whole(1, 3));
        expect(helper, will.whole(2, 2) == 7, "two of each: %s", will.whole(2, 2));
        expect(helper, will.whole(8, 8) == 12, "a full server: %s", will.whole(8, 8));
        helper.succeed();
    }

    /**
     * While a blow has it shut a burst does nothing to it, and is not spent: the navigator is told why. Whom a leg hits
     * in such a round reads that it was not after them, which comes last.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aBurstDoesNothingWhileItIsShut(GameTestHelper helper) {
        int[] blown = {0};
        int[] hit = {0};
        int[] opened = {0};
        List<Listener> small = new ArrayList<>();
        TestCleanups.onFinish(helper, () -> small.forEach(Listener::discard));
        GreatListenerHall.start(
                helper,
                2,
                hall -> {
                    CharterId charter = hall.found(hall.person("ListenerHit", 0, 0));
                    PodEntity pod = hall.parked(PodRegistry.PROSPECTOR, 17, 0);
                    // The pilot, and the navigator, who bursts.
                    for (String name : List.of("ListenerDrives", "ListenerWastes")) {
                        expect(helper, hall.person(name, 17, 3).player().startRiding(pod), "they board");
                    }
                    PodComponents.register(pod, charter);
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    MockPlayer navigator = hall.people.getLast();
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks == WARNED + DOWN + 5) {
                        hall.before(person, hall.node(9, 9));
                        expect(helper, hall.plants(person), "it is set: %s", person.actionBarMessages());
                    }
                    if (blown[0] == 0 && GreatListener.folded(hall.level, hall.lair) == 1) {
                        blown[0] = hall.ticks;
                        expect(helper, burst(hall) == 0, "the burst holds nothing");
                        expect(helper, hall.open().isEmpty(), "and opens nothing: %s", hall.open());
                        navigator.send(new SonarBurstPayload());
                        hall.look(person, hall.at(-11, 0), hall.at(0, 0));
                    }
                    if (blown[0] > 0 && hall.ticks == blown[0] + 3) {
                        expect(
                                helper,
                                navigator.actionBarMessages().stream()
                                        .anyMatch(line -> line.toString().contains("burst_no_part")),
                                "a pod with no burst is told that: %s",
                                navigator.actionBarMessages());
                        ScannerPods.fit(
                                hall.level.getServer(),
                                person.player(),
                                hall.pods.getFirst(),
                                ComponentTrack.SONAR_BURST,
                                1);
                        hall.pods.getFirst().setFuel(100f);
                        navigator.send(new SonarBurstPayload());
                    }
                    if (blown[0] > 0 && hall.ticks == blown[0] + 6) {
                        expect(helper, told(navigator, "burst_tight"), "told why: %s", navigator.actionBarMessages());
                        expect(helper, hall.pods.getFirst().fuel() > 99.5f, "no fuel is spent");
                        expect(
                                helper,
                                PodSonarBurst.charged(hall.pods.getFirst(), hall.level.getGameTime()) == 1,
                                "nor its charge");
                        small.add(Listeners.stage(hall.level, hall.at(20, 0)));
                        navigator.send(new SonarBurstPayload());
                    }
                    if (blown[0] > 0 && hall.ticks == blown[0] + 9) {
                        expect(helper, read(navigator, "burst_tight"), "it goes out for the small one, and says so");
                        expect(helper, hall.pods.getFirst().fuel() < 99.5f, "which is not free");
                        small.forEach(Listener::discard);
                    }
                    if (hit[0] == 0 && person.player().getHealth() < 20) {
                        hit[0] = hall.ticks;
                        // They stay where it rings to the last of the shut rounds.
                        person.player().setPermanentlyInvulnerable(true);
                    }
                    if (hit[0] > 0 && hall.soundingDecoy().isEmpty()) {
                        hall.decoy(-12, 0);
                    }
                    if (hit[0] > 0 && hall.ticks == hit[0] + 3) {
                        expect(helper, told(person, "tight"), "it is one of the shut rounds");
                        expect(helper, last(person).endsWith("strikes_foot"), "the last they read: %s", last(person));
                    }
                    if (opened[0] == 0 && !hall.open().isEmpty()) {
                        opened[0] = blown[0] > 0 ? hall.ticks : 0;
                    }
                    if (opened[0] > 0 && hall.ticks == opened[0] + 3) {
                        expect(helper, last(person).endsWith("opens"), "that it opens is worth more: %s", last(person));
                        hall.succeed();
                    }
                });
    }

    private static int burst(GreatListenerHall hall) {
        PodEntity pod = hall.pods.getFirst();
        return PodSonarBurst.BURST.invoker().onBurst(new SonarPing(pod, hall.level, pod.position(), 32, 32));
    }

    /** A leg that hangs when a burst goes off does not fall while that holds it, and then does. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aBurstHoldsALegThatIsAboutToStrike(GameTestHelper helper) {
        int[] held = {0};
        GreatListenerHall.start(
                helper,
                3,
                hall -> {
                    hall.pod(17, 0, hall.person("ListenerHolds", 17, 3));
                    hall.person("ListenerDies", -11, 0);
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (held[0] == 0 && !hall.struckNext().isEmpty()) {
                        held[0] = hall.ticks;
                        expect(helper, burst(hall) == 1, "it is held");
                        hall.people.getLast().player().setHealth(1);
                    }
                    if (held[0] > 0 && hall.ticks == held[0] + 4) {
                        for (MockPlayer person : hall.people) {
                            expect(
                                    helper,
                                    told(person, "held"),
                                    "all of the crew is told: %s",
                                    person.actionBarMessages());
                        }
                    }
                    if (held[0] > 0 && hall.ticks <= held[0] + TUNING.will().stunTicks()) {
                        expect(helper, hall.struckNext().size() == 1, "it falls after %s ticks", hall.ticks - held[0]);
                    }
                    if (held[0] > 0
                            && hall.ticks
                                    == held[0]
                                            + TUNING.will().stunTicks()
                                            + TUNING.strike().liftTicks()
                                            + 5) {
                        expect(helper, hall.struckNext().isEmpty(), "it never falls");
                        MockPlayer dead = hall.people.getLast();
                        expect(helper, !dead.player().isAlive(), "it kills who is nearly dead");
                        expect(helper, !told(dead, "strikes_foot"), "and does not tell them to walk away");
                        hall.succeed();
                    }
                });
    }

    /** To it a burst is a noise: legs that were about to lift stay down for as long as after any other. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aBurstKeepsItsLegsDown(GameTestHelper helper) {
        int quiet = WARNED + DOWN + 10;
        int burst = quiet + TUNING.legs().quietTicks() - 40;
        GreatListenerHall.start(
                helper,
                4,
                hall -> {
                    hall.pod(17, 0, hall.person("ListenerKeeps", 17, 3));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks == quiet) {
                        hall.decoys.forEach(at -> DrawSources.removeDecoy(hall.level, at));
                    }
                    if (hall.ticks == burst) {
                        expect(helper, burst(hall) == 1, "it is held");
                    }
                    if (hall.ticks == burst + TUNING.legs().quietTicks() - 20) {
                        expect(helper, hall.open().size() >= 3, "its legs are down: %s", hall.open());
                    }
                    if (hall.ticks == burst + TUNING.legs().quietTicks() + 20) {
                        expect(helper, hall.open().isEmpty(), "and lift after ten seconds of quiet");
                        MockPlayer pilot = hall.people.getFirst();
                        expect(helper, last(pilot).endsWith("listener_quiet"), "which says why: %s", last(pilot));
                        expect(
                                helper,
                                GreatListenerHall.heard(pilot, DeepSound.CREATURE_GREAT_LISTENER_DRAW) == 1,
                                "and is heard, once");
                        hall.succeed();
                    }
                });
    }

    /** A charge of somebody of no charter who has gone is one blow of theirs: it does not end the fight. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aStrangersChargeWithNobodyThereEndsNothing(GameTestHelper helper) {
        int down = WARNED + DOWN + 5;
        GreatListenerHall.start(
                helper,
                5,
                hall -> {
                    hall.person("ListenerStranger", 0, 0);
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks == down) {
                        hall.before(person, hall.node(9, 9));
                        expect(helper, hall.plants(person), "it is set: %s", person.actionBarMessages());
                        hall.look(person, hall.at(25.5, 0), hall.at(0, 0));
                    }
                    if (hall.ticks == down + TUNING.legs().fuseTicks() + 5) {
                        expect(helper, GreatListener.folded(hall.level, hall.lair) == 1, "it has gone off");
                        expect(helper, awake(hall), "and it is still there");
                        expect(helper, hall.open().isEmpty(), "shut by it, as by any blow: %s", hall.open());
                        expect(helper, !read(person, "over"), "nobody is told that it is over");
                        hall.succeed();
                    }
                });
    }

    /** Whoever leaves after a blow and comes back finds it as shut as it was, though it warns again. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aNewWarningOpensNothing(GameTestHelper helper) {
        int down = WARNED + DOWN + 5;
        int back = down + TUNING.legs().fuseTicks() + TUNING.legs().emptyTicks() + 20;
        GreatListenerHall.start(
                helper,
                0,
                hall -> {
                    hall.found(hall.person("ListenerSneaks", 0, 0));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks == down) {
                        hall.before(person, hall.node(9, 9));
                        expect(helper, hall.plants(person), "it is set: %s", person.actionBarMessages());
                        hall.look(person, hall.at(25.5, 0), hall.at(0, 0));
                    }
                    if (hall.ticks == down + TUNING.legs().fuseTicks() + 5) {
                        hall.decoys.forEach(at -> DrawSources.removeDecoy(hall.level, at));
                    }
                    if (hall.ticks == back) {
                        hall.look(person, hall.at(0, 0), hall.at(1, 0));
                    }
                    if (hall.ticks == back + WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks == back + WARNED + DOWN + 5) {
                        expect(helper, hall.struckNext().size() == 1, "its legs are down");
                        expect(helper, hall.open().isEmpty(), "and as shut as before: %s", hall.open());
                        hall.succeed();
                    }
                });
    }

    /**
     * The fight at its loudest, under the very leg, with ten seconds of air left: the suit's line is the last on the
     * action bar, and what the fight has to say stands in the chat.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aSuitThatRunsOutIsReadOverTheFight(GameTestHelper helper) {
        int[] low = {0};
        GreatListenerHall.start(
                helper,
                1,
                hall -> {
                    hall.found(hall.person("ListenerGasps", -11, 0));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    float left = SuitTicker.secondsLeft(person.player());
                    if (low[0] == 0
                            && hall.ticks > WARNED + 5
                            && !hall.struckNext().isEmpty()) {
                        low[0] = hall.ticks;
                        float rate = SuitScenes.state(person.player()).reserve() / left;
                        SuitScenes.setReserve(
                                person.player(), rate * (SuitTuning.DEFAULT.urgentSeconds() + 0.5f), true);
                    }
                    if (low[0] > 0 && hall.ticks == low[0] + 90) {
                        expect(helper, person.player().getHealth() < 20, "the leg has hit them");
                        expect(helper, read(person, "strikes_foot"), "which they read in the chat");
                        expect(helper, last(person).endsWith("suit.critical"), "not over their air: %s", last(person));
                        hall.succeed();
                    }
                });
    }

    /** A blasting charge set from the seat of a pod at rest beside a node does nothing to it, as all there read. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aSeatedChargeBesideANodeIsSaidToDoNothing(GameTestHelper helper) {
        int[] set = {0};
        CharterId[] charter = {null};
        GreatListenerHall.start(
                helper,
                4,
                hall -> {
                    // A blasting charge is set only where there is Company rock to clear.
                    BlockPos.betweenClosed(hall.middle.offset(-9, -5, -9), hall.middle.offset(-5, -1, -5))
                            .forEach(at -> hall.level.setBlock(
                                    at, HazardBlocks.COMPANY_ROCK.defaultBlockState(), Block.UPDATE_ALL));
                    MockPlayer pilot = hall.person("ListenerSits", -7, 2);
                    charter[0] = hall.found(pilot);
                    hall.pod(-7, -7, pilot);
                    hall.person("ListenerWalks", 0, 3);
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer pilot = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == WARNED + DOWN + 5) {
                        pilot.player()
                                .setItemInHand(
                                        InteractionHand.MAIN_HAND,
                                        new ItemStack(RepairRegistry.item(Consumable.BLASTING_CHARGE)));
                        expect(
                                helper,
                                ChargeUse.use(pilot.player(), Consumable.BLASTING_CHARGE)
                                        .consumesAction(),
                                "it is set from the seat: %s",
                                pilot.actionBarMessages());
                        set[0] = hall.ticks;
                    }
                    if (set[0] > 0 && hall.people.stream().allMatch(one -> told(one, "by_hand"))) {
                        expect(helper, hall.driven(charter[0]) == 0, "it is no blow");
                        hall.succeed();
                    }
                });
    }

    /** Whatever rings after a decoy broke is what fell silent: then it is only too quiet. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aNoiseAfterABrokenDecoyIsWhatFellSilent(GameTestHelper helper) {
        int[] broke = {0};
        GreatListenerHall.start(
                helper,
                5,
                hall -> {
                    hall.pod(12, 0, hall.person("ListenerRevs", 12, 3));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer pilot = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (broke[0] == 0
                            && hall.ticks > WARNED
                            && !DrawSources.isSounding(hall.level, hall.decoys.getFirst())) {
                        broke[0] = hall.ticks;
                    }
                    if (broke[0] > 0 && hall.ticks > broke[0] + 5 && hall.ticks < broke[0] + 15) {
                        hall.pods.getFirst().setPos(hall.at(12 + 0.1 * (hall.ticks % 2), 0));
                    }
                    if (told(pilot, "quiet")) {
                        expect(helper, last(pilot).endsWith("listener_quiet"), "not the decoy: %s", last(pilot));
                        hall.succeed();
                    }
                });
    }

    /**
     * Strangers count their blows together. They may have landed all of theirs while a charter that came late has not:
     * none of them reads that a charter of theirs has done its part.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS + 3000)
    public void aStrangerIsNeverToldThatTheirCharterIsDone(GameTestHelper helper) {
        int[] blows = {0};
        CharterId[] late = {null};
        GreatListenerHall.start(
                helper,
                1,
                hall -> {
                    hall.person("ListenerNobodys", 0, 0);
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer stranger = hall.people.getFirst();
                    SuitScenes.setReserve(
                            stranger.player(), SuitTuning.DEFAULT.capacities().getFirst(), true);
                    if (hall.ticks < WARNED) {
                        return;
                    }
                    if (hall.soundingDecoy().isEmpty()) {
                        hall.decoy(-12, 0);
                    }
                    long struck = stranger.actionBarMessages().stream()
                            .filter(line -> line.toString().contains("great_listener_struck"))
                            .count();
                    if (struck == 3 && late[0] == null) {
                        MockPlayer other = hall.person("ListenerComesLate", 0, 3);
                        other.player().setPermanentlyInvulnerable(true);
                        late[0] = hall.found(other);
                    }
                    if (struck == 5) {
                        expect(helper, hall.driven(late[0]) < 1, "the charter's are not enough");
                        expect(
                                helper,
                                !read(stranger, "done"),
                                "a stranger has no charter: %s",
                                stranger.chatMessages());
                        hall.succeed();
                    }
                    if (!hall.open().isEmpty() && struck == blows[0]) {
                        hall.before(stranger, hall.open().getFirst());
                        blows[0] += hall.plants(stranger) ? 1 : 0;
                        hall.look(stranger, hall.at(0, 0), hall.at(1, 0));
                    }
                });
    }

    /** A pocket of gas that goes off under it opens no hole in its floor either. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void gasOpensNoHoleInItsFloor(GameTestHelper helper) {
        GreatListenerHall.start(helper, 0, hall -> {}, hall -> {
            BlockPos pocket = hall.middle.offset(12, -2, 0);
            hall.level.setBlock(pocket, HazardBlocks.GAS_POCKET.defaultBlockState(), Block.UPDATE_CLIENTS);
            WorldData.with(
                    hall.level.getServer(),
                    LairData.TYPE,
                    LairData.of(hall.lair),
                    () -> GasHazard.vent(hall.level, pocket));
            expect(
                    helper,
                    !hall.level.getBlockState(pocket.offset(1, 0, 0)).is(LayerBlocks.CHALCEDONY),
                    "it clears the rock under the floor");
            expect(
                    helper,
                    BlockPos.betweenClosedStream(pocket.offset(-3, 1, -3), pocket.offset(3, 1, 3))
                            .allMatch(at -> hall.level.getBlockState(at).is(LayerBlocks.CHALCEDONY)),
                    "and none of the floor");
            hall.succeed();
        });
    }

    /** A decoy that it has broken leaves a quiet, and its legs lift: whoever stands there reads what broke. */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aBrokenDecoyIsSaidToBeWhyItLifts(GameTestHelper helper) {
        GreatListenerHall.start(
                helper,
                2,
                hall -> {
                    hall.person("ListenerLoses", 0, 0);
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (told(person, "quiet_decoy")) {
                        expect(
                                helper,
                                !DrawSources.isSounding(hall.level, hall.decoys.getFirst()),
                                "it has broken the decoy");
                        expect(helper, hall.open().isEmpty(), "and its legs lift");
                        hall.succeed();
                    }
                    expect(helper, !told(person, "quiet'"), "not only that it is too quiet");
                });
    }

    /**
     * Two charters, one of them at its last blow: when that falls its people read that they are done and what the
     * others lack, and the fight goes on. News of it reaches each of them once for each charter.
     */
    @GameTest(maxTicks = GreatListenerHall.MAX_TICKS)
    public void aCharterThatIsDoneIsToldWhatTheOthersLack(GameTestHelper helper) {
        int down = WARNED + DOWN + 5;
        CharterId[] first = {null};
        GreatListenerHall.start(
                helper,
                3,
                hall -> {
                    first[0] = hall.found(hall.person("ListenerNearly", 0, 0));
                    hall.found(hall.person("ListenerFresh", 0, 3));
                    GreatListenerData.update(hall.level.getServer(), first[0], was -> new BossData.Record(0.9f, true));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer done = hall.people.getFirst();
                    MockPlayer fresh = hall.people.getLast();
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks == down) {
                        hall.before(done, hall.node(9, 9));
                        expect(helper, hall.plants(done), "it is set: %s", done.actionBarMessages());
                    }
                    if (hall.ticks == down + TUNING.legs().fuseTicks() + 5) {
                        expect(helper, awake(hall), "the others fight on");
                        expect(helper, read(done, "done"), "they are done: %s", done.chatMessages());
                        expect(helper, told(fresh, "struck") && !read(fresh, "done"), "the others are not");
                        // A later charter of theirs drives it off as well: that is news of its own.
                        driveOff(hall, done, first[0]);
                    }
                    if (hall.ticks == down + TUNING.legs().fuseTicks() + 10) {
                        long news = done.chatMessages().stream()
                                .filter(line -> line.toString().contains("great_listener_gone"))
                                .count();
                        expect(helper, news == 2, "once for each charter, not %s times", news);
                        hall.succeed();
                    }
                });
    }

    /** {@code person} logs in twice for {@code first}, and then for another charter that has driven it off too. */
    private static void driveOff(GreatListenerHall hall, MockPlayer person, CharterId first) {
        MinecraftServer server = hall.level.getServer();
        for (int again = 0; again < 2; again++) {
            GreatListener.tellOver(person.player());
        }
        Charters.leave(server, person.player().getUUID());
        CharterId next = hall.found(person);
        hall.helper.assertTrue(!next.equals(first), "another charter");
        GreatListenerData.update(server, next, was -> new BossData.Record(1, true));
        GreatListener.tellOver(person.player());
    }

    /** No blast opens the floor of the world's lair while it sleeps either: what looks like ground lies over a well. */
    @GameTest
    public void itsFloorIsSparedWhileItSleeps(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 5);
        BlockPos middle = new BlockPos(28000, TestLayers.worldY(5, 120), 33000);
        LairData.Lair lair = new LairData.Lair(GlobalPos.of(level.dimension(), middle), List.of(), middle);
        WorldData.with(level.getServer(), LairData.TYPE, LairData.of(lair), () -> {
            expect(helper, PodCharge.SPARES.invoker().spares(level, middle.offset(20, -1, 0)), "its floor");
            expect(helper, !PodCharge.SPARES.invoker().spares(level, middle.offset(23, -1, 0)), "and no more");
            expect(
                    helper,
                    !PodCharge.SPARES.invoker().spares(helper.getLevel(), middle.offset(20, -1, 0))
                            || helper.getLevel() == level,
                    "in its own level");
        });
        helper.succeed();
    }
}
