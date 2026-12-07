package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.CueLines;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1660 (ADR 0174): two pods of one live charter that meet lose hull by their closing speed, on
 * the hard landing's curve, once per contact, and a hard enough hit wrecks them; pods of different charters, a pod
 * that is unowned or whose owner is dormant, a tug and the pod on its cable, a pod docking beside another at drive
 * speed, a pod placed across another inside a tick, and a pod leaving one it started inside lose nothing.
 *
 * <p>A drop sets one pod hovering high above the structure, where nothing else is, and a second just above it
 * sinking at a set speed with no gravity, so the two meet on the first tick at 0.98 of that speed (one tick of the
 * pod's drag) and the mover falls on through. Lanes are far enough apart that no two drops touch.
 */
public class PodCollisionTest {
    private static final double FULL_HULL = PodTuning.DEFAULT.shell().fullHull();
    /** Helper-relative height of the struck pod: high above the structure, so the mover falls clear before it lands. */
    private static final double DROP_Y = TestLayers.worldY(TestLayers.SURFACE, 40.0);
    /** The mover starts this far above the struck pod's top, so they meet on the first tick. */
    private static final double DROP_GAP = 0.05;
    /** Blocks between lanes: wider than two pods. */
    private static final double LANE = 5;
    /** The pod's drag on one tick (PodTuning.Movement.verticalDrag): the speed the two meet at. */
    private static final double FIRST_TICK = 0.98;
    /** A drop at this sink speed would wreck a stock pod of the struck's charter (free fall's terminal speed). */
    private static final double LETHAL = 3.9;

    private static final int DROP_TICKS = 60;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + DROP_TICKS;
    private static final int LANES = 4;

    private static final int FLOOR_Y = TestLayers.worldY(TestLayers.SURFACE, 1);
    private static final String HIT_LINE = "deepcharter.pod.collision";
    private static final String REPORT_LINE = "deepcharter.pod.collision.report";

    private static final AtomicInteger CHARTERS = new AtomicInteger();
    /**
     * Pods to set down once inside their own next tick, after their move, as a tow step, rock escape or slot does: the
     * function takes the pod's position and gives where it is put.
     */
    private static final Map<UUID, UnaryOperator<Vec3>> PLACE_IN_TICK = new ConcurrentHashMap<>();

    static {
        PodEvents.AFTER_TICK.register(pod -> {
            UnaryOperator<Vec3> place = PLACE_IN_TICK.remove(pod.getUUID());
            if (place != null) {
                pod.setPos(place.apply(pod.position()));
            }
        });
    }

    /** A drop set up by {@link #drop}: the pod sinking onto the hovering one. */
    private record Drop(PodEntity mover, PodEntity struck, double speed) {
        boolean passed() {
            return mover.getBoundingBox().maxY < struck.getBoundingBox().minY;
        }

        double moverLost() {
            return FULL_HULL - mover.hull();
        }

        double struckLost() {
            return FULL_HULL - struck.hull();
        }

        void discard() {
            mover.discard();
            struck.discard();
        }
    }

    private static Drop drop(
            GameTestHelper helper,
            int lane,
            Optional<CharterId> moverOwner,
            Optional<CharterId> struckOwner,
            double speed) {
        return drop(helper, lane, moverOwner, struckOwner, speed, DROP_GAP);
    }

    /**
     * As {@link #drop(GameTestHelper, int, Optional, Optional, double)}, with the mover's bottom {@code gap} over the
     * struck pod's top.
     */
    private static Drop drop(
            GameTestHelper helper,
            int lane,
            Optional<CharterId> moverOwner,
            Optional<CharterId> struckOwner,
            double speed,
            double gap) {
        if (lane >= LANES) {
            throw new IllegalArgumentException(
                    "lane " + lane + " is past the " + LANES + " lanes whose chunks inTickingLanes waits on");
        }
        double x = 2.5 + lane * LANE;
        PodEntity struck = hovering(helper, new Vec3(x, DROP_Y, 2.5), struckOwner);
        double top = DROP_Y + struck.getBbHeight() + gap;
        PodEntity mover = hovering(helper, new Vec3(x, top, 2.5), moverOwner);
        mover.setDeltaMovement(0, -speed, 0);
        return new Drop(mover, struck, speed);
    }

    /**
     * Runs {@code body}, which spawns the test's pods, once every chunk the lanes reach is entity-ticking. The runner
     * forces only the chunks its 8-block structure covers, and the far lanes start up to 18 blocks past its corner: a
     * pod in a chunk that is not entity-ticking never moves, so a drop there never passed and the test timed out unless
     * a neighbouring test happened to hold that chunk (#2042).
     */
    private static void inTickingLanes(GameTestHelper helper, Runnable body) {
        Set<ChunkPos> chunks = new LinkedHashSet<>();
        for (int x = 0; x <= 2.5 + (LANES - 1) * LANE; x++) {
            for (int z = 0; z < 8; z++) {
                chunks.add(ChunkPos.containing(helper.absolutePos(new BlockPos(x, (int) DROP_Y, z))));
            }
        }
        List<BlockPos> columns = chunks.stream()
                .map(chunk -> new BlockPos(chunk.getMinBlockX(), 0, chunk.getMinBlockZ()))
                .toList();
        boolean[] ticking = {false};
        FarChunks.awaitAllEntityTicking(helper, helper.getLevel(), columns, () -> ticking[0] = true);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    if (!ticking[0]) {
                        throw failure(helper, "waiting for the lanes' chunks to tick");
                    }
                })
                .thenExecute(body);
    }

    /**
     * As {@code succeedWhen}, called as the pods spawn, but fails {@link #DROP_TICKS} ticks later with the poll's last
     * message rather than waiting out the chunk budget in {@link #MAX_TICKS}: a drop settles in a few ticks.
     */
    private static void succeedWithin(GameTestHelper helper, Runnable poll) {
        String[] last = {"the poll never ran"};
        boolean[] passed = {false};
        helper.succeedWhen(() -> {
            try {
                poll.run();
                passed[0] = true;
            } catch (GameTestException e) {
                last[0] = e.getDescription().getString();
                throw e;
            }
        });
        // The poll's sequence was made first, so each tick runs it, and its succeed(), before this step. succeed()
        // ends the test, but the tick still runs this step and fail() sets the error all the same, so a poll that
        // passed on the deadline tick would read as failed. A pass is final: the deadline stands down after one.
        helper.startSequence().thenExecuteAfter(DROP_TICKS, () -> {
            if (!passed[0]) {
                throw failure(helper, "%s ticks after the pods spawned: %s", DROP_TICKS, last[0]);
            }
        });
    }

    private static PodEntity hovering(GameTestHelper helper, Vec3 at, Optional<CharterId> owner) {
        PodEntity pod = helper.spawn(PodRegistry.POD, at);
        pod.setNoGravity(true);
        pod.setDeltaMovement(Vec3.ZERO);
        owner.ifPresent(id -> PodComponents.register(pod, id));
        return pod;
    }

    /** Founds a live charter led by {@code founder}. */
    private static CharterId charter(GameTestHelper helper, UUID founder) {
        MinecraftServer server = helper.getLevel().getServer();
        if (Charters.found(server, founder, "Collision Test " + CHARTERS.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "founding the charter should succeed");
        }
        return Charters.charterOfOrThrow(server, founder).orElseThrow().id();
    }

    private static CharterId charter(GameTestHelper helper) {
        return charter(helper, UUID.randomUUID());
    }

    /** A charter whose only member, its director, has left: dormant, so its pods are anyone's. */
    private static CharterId dormantCharter(GameTestHelper helper) {
        UUID founder = UUID.randomUUID();
        CharterId id = charter(helper, founder);
        MinecraftServer server = helper.getLevel().getServer();
        if (Charters.leave(server, founder).isPresent()
                || !Charters.findOrThrow(server, id).orElseThrow().dormant()) {
            throw failure(helper, "the only director leaving should make the charter dormant");
        }
        return id;
    }

    /** The hull each pod of one charter loses meeting another at {@code closing} a tick: 70 a block a tick over 0.7. */
    private static double expected(double closing) {
        // Independent literals: the hard landing's threshold and slope (PodHardLandingTest pins the same).
        return Math.max(0, (closing - 0.7) * 70);
    }

    /** Fails until every drop has passed through, then hands them to {@code check} and discards them. */
    private static void whenPassed(GameTestHelper helper, List<Drop> drops, Runnable check) {
        succeedWithin(helper, () -> {
            for (Drop drop : drops) {
                if (!drop.passed()) {
                    throw failure(helper, "waiting for the drop at %s to pass through", drop.speed());
                }
            }
            try {
                check.run();
            } finally {
                drops.forEach(Drop::discard);
            }
        });
    }

    /**
     * Each pod loses the hard landing's hull for the closing speed. The seated pilot reads the line once; every hit
     * here strikes an empty pod, so the charter's online member is told of each in chat.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void podsOfOneCharterLoseHullThatGrowsWithClosingSpeed(GameTestHelper helper) {
        inTickingLanes(helper, () -> {
            MockPlayer pilot = MockPlayers.join(helper, "collision-pilot");
            CharterId crew = charter(helper, pilot.player().getUUID());
            double[] speeds = {1.0, 1.4, 1.8};
            List<Drop> drops = new ArrayList<>();
            for (int i = 0; i < speeds.length; i++) {
                drops.add(drop(helper, i, Optional.of(crew), Optional.of(crew), speeds[i]));
            }
            if (!pilot.player().startRiding(drops.get(1).mover(), true, false)) {
                throw failure(helper, "the pilot could not board the pod");
            }
            whenPassed(helper, drops, () -> {
                try {
                    double before = 0;
                    for (Drop drop : drops) {
                        double want = expected(drop.speed() * FIRST_TICK);
                        if (Math.abs(drop.moverLost() - want) > 0.01 || Math.abs(drop.struckLost() - want) > 0.01) {
                            throw failure(
                                    helper,
                                    "meeting at %s blocks a tick, each pod should lose %s hull; the mover lost %s, the"
                                            + " struck pod %s",
                                    drop.speed() * FIRST_TICK,
                                    want,
                                    drop.moverLost(),
                                    drop.struckLost());
                        }
                        if (drop.struckLost() <= before) {
                            throw failure(helper, "a faster meeting must cost more than a slower one");
                        }
                        before = drop.struckLost();
                    }
                    if (CueLines.told(pilot.actionBarMessages(), HIT_LINE) != 1) {
                        throw failure(
                                helper,
                                "the pilot should be told once why the hull dropped, heard %s",
                                pilot.actionBarMessages());
                    }
                    if (CueLines.told(pilot.chatMessages(), REPORT_LINE) != speeds.length) {
                        throw failure(
                                helper,
                                "the charter should hear of each hit on an empty pod, heard %s",
                                pilot.chatMessages());
                    }
                } finally {
                    pilot.leave();
                }
            });
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aSlowTouchBetweenPodsOfOneCharterCostsNothing(GameTestHelper helper) {
        inTickingLanes(helper, () -> {
            CharterId crew = charter(helper);
            // At the threshold (0.7 a tick after the first tick's drag) and well under it.
            List<Drop> drops = List.of(
                    drop(helper, 0, Optional.of(crew), Optional.of(crew), 0.7 / FIRST_TICK),
                    drop(helper, 1, Optional.of(crew), Optional.of(crew), 0.3));
            whenPassed(helper, drops, () -> unhurt(helper, drops, "a touch"));
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aHardEnoughHitWrecksBothPodsAndKillsTheCrew(GameTestHelper helper) {
        inTickingLanes(helper, () -> {
            MockPlayer pilot = MockPlayers.join(helper, "collision-wreck");
            CharterId crew = charter(helper, pilot.player().getUUID());
            Drop drop = drop(helper, 0, Optional.of(crew), Optional.of(crew), LETHAL);
            pilot.player().setGameMode(GameType.SURVIVAL);
            if (!pilot.player().startRiding(drop.struck(), true, false)) {
                throw failure(helper, "the pilot could not board the pod");
            }
            succeedWithin(helper, () -> {
                if (!Wrecks.isWreck(drop.mover()) || !Wrecks.isWreck(drop.struck())) {
                    throw failure(
                            helper,
                            "a hit at %s blocks a tick should wreck both pods; hulls %s and %s",
                            LETHAL * FIRST_TICK,
                            drop.mover().hull(),
                            drop.struck().hull());
                }
                if (!pilot.player().isDeadOrDying() || pilot.player().getVehicle() != null) {
                    throw failure(
                            helper,
                            "the wreck's crew should die through CrewFate, health %s, vehicle %s",
                            pilot.player().getHealth(),
                            pilot.player().getVehicle());
                }
                if (CueLines.told(pilot.chatMessages(), REPORT_LINE) != 1) {
                    throw failure(
                            helper,
                            "the charter should hear the collision wrecked them, heard %s",
                            pilot.chatMessages());
                }
                pilot.leave();
                drop.discard();
            });
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void podsOfDifferentChartersNeverHurtEachOther(GameTestHelper helper) {
        inTickingLanes(helper, () -> {
            List<Drop> drops = List.of(
                    drop(helper, 0, Optional.of(charter(helper)), Optional.of(charter(helper)), 1.8),
                    drop(helper, 1, Optional.of(charter(helper)), Optional.of(charter(helper)), LETHAL));
            whenPassed(helper, drops, () -> unhurt(helper, drops, "pods of different charters"));
        });
    }

    /**
     * A pod nobody owns, or whose owner is dormant, is anyone's: it belongs to no charter, so it neither hurts nor is
     * hurt by a charter's pod, another unowned one, or another pod of its dormant owner.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void anUnownedOrDormantOwnedPodNeverHurtsOrIsHurt(GameTestHelper helper) {
        inTickingLanes(helper, () -> {
            CharterId crew = charter(helper);
            CharterId dormant = dormantCharter(helper);
            List<Drop> drops = List.of(
                    drop(helper, 0, Optional.empty(), Optional.of(crew), LETHAL),
                    drop(helper, 1, Optional.of(crew), Optional.empty(), LETHAL),
                    drop(helper, 2, Optional.empty(), Optional.empty(), LETHAL),
                    drop(helper, 3, Optional.of(dormant), Optional.of(dormant), LETHAL));
            whenPassed(helper, drops, () -> unhurt(helper, drops, "an unowned or dormant-owned pod"));
        });
    }

    private static void unhurt(GameTestHelper helper, List<Drop> drops, String which) {
        for (Drop drop : drops) {
            if (drop.moverLost() != 0 || drop.struckLost() != 0) {
                throw failure(
                        helper,
                        "%s at %s blocks a tick should lose nothing; lost %s and %s",
                        which,
                        drop.speed() * FIRST_TICK,
                        drop.moverLost(),
                        drop.struckLost());
            }
        }
    }

    /** The cable drags a towed pod into its tug and back: a tug and the pod it tows never hurt each other. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aTugAndThePodOnItsCableNeverHurtEachOther(GameTestHelper helper) {
        inTickingLanes(helper, () -> {
            CharterId crew = charter(helper);
            Drop drop = drop(helper, 0, Optional.of(crew), Optional.of(crew), 1.8);
            PodTowing.attach(drop.mover(), drop.struck());
            long start = helper.getTick();
            boolean[] met = {false};
            succeedWithin(helper, () -> {
                met[0] |= drop.mover().getBoundingBox().intersects(drop.struck().getBoundingBox());
                if (!met[0] || helper.getTick() - start < 10) {
                    throw failure(helper, "waiting for the tug to run into its tow");
                }
                if (drop.moverLost() != 0 || drop.struckLost() != 0) {
                    throw failure(
                            helper,
                            "a tug and its tow should lose nothing meeting; lost %s and %s",
                            drop.moverLost(),
                            drop.struckLost());
                }
                PodTowing.detach(drop.struck());
                drop.discard();
            });
        });
    }

    /**
     * A third crew pod that drops onto a towed pod is charged its own speed alone: the cable places the towed pod, so
     * it has no velocity of its own (mechanics.md, Velocity, not distance). Both lose the hull for that speed, the tug
     * nothing, and the charter's report states that speed.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aCrewPodMeetingATowedPodIsChargedItsOwnSpeed(GameTestHelper helper) {
        inTickingLanes(helper, () -> {
            MockPlayer member = MockPlayers.join(helper, "collision-towed");
            CharterId crew = charter(helper, member.player().getUUID());
            Drop drop = drop(helper, 0, Optional.of(crew), Optional.of(crew), 1.8);
            // Beside the towed pod, clear of the mover's fall, and within the cable's length so the tow holds it still.
            PodEntity tug = hovering(helper, new Vec3(2.5, DROP_Y, 5.5), Optional.of(crew));
            PodTowing.attach(tug, drop.struck());
            double closing = drop.speed() * FIRST_TICK;
            whenPassed(helper, List.of(drop), () -> {
                try {
                    double want = expected(closing);
                    if (Math.abs(drop.moverLost() - want) > 0.01 || Math.abs(drop.struckLost() - want) > 0.01) {
                        throw failure(
                                helper,
                                "a crew pod meeting a towed pod at %s blocks a tick should cost each %s hull; the mover"
                                        + " lost %s, the towed pod %s",
                                closing,
                                want,
                                drop.moverLost(),
                                drop.struckLost());
                    }
                    if (tug.hull() != FULL_HULL) {
                        throw failure(helper, "the tug was not met and should lose nothing; hull %s", tug.hull());
                    }
                    List<Component> reports = member.chatMessages().stream()
                            .filter(line -> CueLines.keyOf(line).equals(REPORT_LINE))
                            .toList();
                    Object stated = reports.size() == 1
                            ? ((TranslatableContents) reports.get(0).getContents()).getArgs()[0]
                            : null;
                    if (!Integer.valueOf((int) Math.round(closing * 20)).equals(stated)) {
                        throw failure(
                                helper,
                                "the charter should hear one report at the mover's own %s m/s, heard %s",
                                Math.round(closing * 20),
                                member.chatMessages());
                    }
                } finally {
                    PodTowing.detach(drop.struck());
                    tug.discard();
                    member.leave();
                }
            });
        });
    }

    /**
     * A pod set 6 blocks across another inside its own tick, as a tow step, a rock escape or a hangar slot moves one
     * with {@code setPos}, has no velocity of its own: no meeting. Counting the placement as a move would read it as
     * 120 blocks a second and wreck both.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodPlacedAcrossAnotherInsideATickCostsNothing(GameTestHelper helper) {
        inTickingLanes(helper, () -> {
            CharterId crew = charter(helper);
            PodEntity parked = hovering(helper, new Vec3(5.5, DROP_Y, 2.5), Optional.of(crew));
            PodEntity placed = hovering(helper, new Vec3(8.5, DROP_Y, 2.5), Optional.of(crew));
            PLACE_IN_TICK.put(placed.getUUID(), at -> at.add(-6, 0, 0));
            succeedWithin(helper, () -> {
                if (PLACE_IN_TICK.containsKey(placed.getUUID()) || placed.getX() > parked.getX()) {
                    throw failure(helper, "waiting for the placed pod to cross the parked one");
                }
                if (parked.hull() != FULL_HULL || placed.hull() != FULL_HULL) {
                    throw failure(
                            helper,
                            "a pod placed across another should cost nothing; hulls %s and %s",
                            parked.hull(),
                            placed.hull());
                }
                parked.discard();
                placed.discard();
            });
        });
    }

    /**
     * A pod falling near its terminal sink and set down inside its tick, after its own move, sunk half a block into a
     * crew pod's top, as a rock escape can put one (#2011): it starts the tick where it ends, so neither loses hull.
     * Swept from its end less its velocity, a place it never was, the two would meet at about 3.8 blocks a tick and
     * both be wrecked.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFallingPodSetDownOnACrewPodInsideItsTickCostsNothing(GameTestHelper helper) {
        inTickingLanes(helper, () -> {
            CharterId crew = charter(helper);
            PodEntity struck = hovering(helper, new Vec3(2.5, DROP_Y, 2.5), Optional.of(crew));
            // A lane over, so its own fall on the first tick meets nothing before it is set down.
            PodEntity falling = hovering(helper, new Vec3(2.5 + LANE, DROP_Y, 2.5), Optional.of(crew));
            falling.setDeltaMovement(0, -LETHAL, 0);
            Vec3 setDown = struck.position().add(0, struck.getBbHeight() - 0.5, 0);
            PLACE_IN_TICK.put(falling.getUUID(), at -> setDown);
            succeedWithin(helper, () -> {
                if (PLACE_IN_TICK.containsKey(falling.getUUID())) {
                    throw failure(helper, "waiting for the falling pod to be set down on the crew pod");
                }
                try {
                    // One or two ticks of drag off LETHAL: well past the 0.7 a tick that costs hull.
                    if (falling.getDeltaMovement().y > -3.5) {
                        throw failure(
                                helper,
                                "the set-down pod should still be falling fast, at %s",
                                falling.getDeltaMovement().y);
                    }
                    if (struck.hull() != FULL_HULL || falling.hull() != FULL_HULL) {
                        throw failure(
                                helper,
                                "a falling pod set down on a crew pod inside its tick should cost nothing;"
                                        + " hulls %s and %s",
                                struck.hull(),
                                falling.hull());
                    }
                } finally {
                    struck.discard();
                    falling.discard();
                }
            });
        });
    }

    /**
     * A pod that starts a tick inside another and leaves it fast never met it during the tick: the boxes did not start
     * apart. Without that rule this drop would cost both pods about 74 hull.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodLeavingOneItStartedInsideCostsNothing(GameTestHelper helper) {
        inTickingLanes(helper, () -> {
            CharterId crew = charter(helper);
            // The mover's bottom a block under the struck pod's top: overlapping from the start.
            List<Drop> drops = List.of(drop(helper, 0, Optional.of(crew), Optional.of(crew), 1.8, -1.0));
            whenPassed(helper, drops, () -> unhurt(helper, drops, "a pod leaving one it started inside"));
        });
    }

    /** A pod driven at stock speed into a parked pod of its charter, as into a hangar bay beside it, costs nothing. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodDockingBesideAParkedOneCostsNothing(GameTestHelper helper) {
        inTickingLanes(helper, () -> {
            CharterId crew = charter(helper);
            for (int x = 0; x < 8; x++) {
                for (int z = 0; z < 8; z++) {
                    helper.setBlock(new BlockPos(x, FLOOR_Y, z), Blocks.STONE);
                }
            }
            double ground = FLOOR_Y + 1;
            PodEntity parked = owned(helper, new Vec3(2.5, ground, 5.5), crew);
            // Yaw 0 drives toward +z, into the parked pod a block ahead.
            PodEntity docking = owned(helper, new Vec3(2.5, ground, 2.5), crew);
            MockPlayer pilot = MockPlayers.join(helper, "collision-docking");
            if (!pilot.player().startRiding(docking, true, false)) {
                throw failure(helper, "the pilot could not board the pod");
            }
            pilot.setInput(FORWARD);
            long start = helper.getTick();
            boolean[] met = {false};
            succeedWithin(helper, () -> {
                met[0] |= docking.getBoundingBox().intersects(parked.getBoundingBox());
                if (!met[0] || helper.getTick() - start < 20) {
                    throw failure(helper, "waiting for the docking pod to reach the parked one");
                }
                if (parked.hull() != FULL_HULL || docking.hull() != FULL_HULL) {
                    throw failure(
                            helper,
                            "docking beside a parked pod should cost nothing; hulls %s and %s",
                            parked.hull(),
                            docking.hull());
                }
                pilot.releaseInput();
                pilot.leave();
                parked.discard();
                docking.discard();
            });
        });
    }

    private static PodEntity owned(GameTestHelper helper, Vec3 at, CharterId owner) {
        PodEntity pod = helper.spawn(PodRegistry.POD, at);
        PodComponents.register(pod, owner);
        return pod;
    }
}
