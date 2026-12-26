package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.pod.HeardContact;
import io.github.pkeppeler.deepcharter.pod.ListeningTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.SonarEcho;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.pod.SonarTags;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import io.github.pkeppeler.deepcharter.test.support.DrifterArenas;
import io.github.pkeppeler.deepcharter.test.support.DrifterArenas.Arena;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the navigator's passive listening (#1028, CREATURES.md section 8), in the Drifter arenas ({@link
 * DrifterArenas}) with a Prospector at the east end. The test mod's sonar tags make an armor stand a real creature and
 * a pig a hollow one ({@code src/gametest/resources}), so a scene places what moves and what does not exactly, and
 * moves it by setting its velocity each tick.
 *
 * <p>The pacing numbers of the design log ({@code docs/design/mechanics.md}, "Passive listening") are asserted here in
 * player units: how far it hears, what it hears, how long a contact holds, and how long before the hull a real Drifter
 * drawn by the drill is heard.
 */
public class PodListeningTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(PodListeningTest.class);
    private static final ListeningTuning TUNING = ListeningTuning.DEFAULT;
    /** The arenas this class uses; DrifterTest has the first ones. */
    private static final int FIRST_SLOT = 16;
    /** Ticks a scene waits after it is built before it reads the listener: two listens. */
    private static final int LISTENS = 2 * TUNING.intervalTicks() + 1;
    /**
     * Blocks a tick a mover is set to: four times the moved threshold, so friction in its own tick cannot bring it
     * under.
     */
    private static final double MOVING = SonarTuning.DEFAULT.movingSpeed() * 4;
    /**
     * Ticks a scene is given past the chunk wait: several listens, the two-second hold and a margin, at any tuning a
     * test pins.
     */
    private static final int SCENE_TICKS = 300;
    /** Ticks a real Drifter is given to be heard and reach the pod. */
    private static final int DRIFTER_TICKS = 900;

    /** Blocks of stone the Drifter scene adds under the arena's bore, so the Prospector drills the whole time. */
    private static final int DEEP_BORE = 60;

    /**
     * Pods the test has marked as without power; a Fabric listener cannot be unregistered, so it acts only on these.
     */
    private static final Set<UUID> UNPOWERED = ConcurrentHashMap.newKeySet();
    /** Pings each pod made, by its UUID: the listener must make none. */
    private static final Map<UUID, Integer> PINGS = new ConcurrentHashMap<>();

    private static final AtomicInteger CHARTERS = new AtomicInteger();

    static {
        PodEvents.IS_POWERED.register(pod -> !UNPOWERED.contains(pod.getUUID()));
        SonarEvents.PINGED.register(ping -> PINGS.merge(ping.pod().getUUID(), 1, Integer::sum));
    }

    /** A body the scene holds in place, moving or still. */
    private record Body(Entity entity, Vec3 feet, boolean moving) {
        void hold() {
            entity.setPos(feet);
            entity.setDeltaMovement(moving ? MOVING : 0, 0, 0);
        }
    }

    private static Body body(Arena arena, EntityType<?> type, double dx, double up, double dz, boolean moving) {
        Entity entity = type == EntityTypes.PIG
                ? TestEntities.mob(EntityTypes.PIG, arena.level())
                : TestEntities.create(type, arena.level());
        if (entity instanceof Mob mob) {
            mob.removeFreeWill();
        }
        entity.setNoGravity(true);
        Vec3 feet = arena.at(dx, up, dz);
        entity.setPos(feet);
        arena.level().addFreshEntity(entity);
        return new Body(entity, feet, moving);
    }

    private static Arena prospector(GameTestHelper helper, ServerLevel level, int slot, boolean fitted) {
        Arena arena = Arena.build(helper, level, DrifterArenas.slot(FIRST_SLOT + slot), PodRegistry.PROSPECTOR);
        if (fitted) {
            fit(helper, arena);
        }
        return arena;
    }

    private static void fit(GameTestHelper helper, Arena arena) {
        // Every arena's pilot has one name, so ScannerPods' charter name would clash between tests: found one first.
        MinecraftServer server = helper.getLevel().getServer();
        UUID pilot = arena.pilot().player().getUUID();
        if (Charters.charterOfOrThrow(server, pilot).isEmpty()
                && Charters.found(server, pilot, "Listening " + CHARTERS.incrementAndGet())
                        .isPresent()) {
            throw failure(helper, "the pilot could not found a charter");
        }
        ScannerPods.fit(server, arena.pilot().player(), arena.pod(), ComponentTrack.LISTENER, 1);
    }

    private static List<UUID> heardIds(PodEntity pod) {
        return PodListening.heard(pod).stream().map(HeardContact::id).toList();
    }

    private static void clear(Arena arena, List<Body> bodies) {
        bodies.forEach(body -> body.entity().discard());
        arena.clear();
    }

    /**
     * What it hears: a creature that moves within 12 blocks, at 10 and at 11.7 blocks, and not one 12.2 blocks out, one
     * that stands still, or a hollow one that moves. It costs no power and makes no ping.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + SCENE_TICKS)
    public void pacingItHearsWhatMovesWithinTwelveBlocksAndNothingStillHollowOrFarther(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Arena[] made = {null};
        List<Body> bodies = new ArrayList<>();
        float[] fuel = {0};
        long[] builtAt = {-1};
        TestTicks.each(helper, () -> {
            if (made[0] == null) {
                return;
            }
            bodies.forEach(Body::hold);
            if (helper.getTick() - builtAt[0] < LISTENS) {
                return;
            }
            PodEntity pod = made[0].pod();
            try {
                List<HeardContact> heard = PodListening.heard(pod);
                for (HeardContact contact : heard) {
                    LOGGER.info(
                            "[listening] heard a {} {} blocks out",
                            contact.kind(),
                            String.format("%.2f", contact.distanceBlocks()));
                }
                List<UUID> expected = List.of(
                        bodies.get(0).entity().getUUID(), bodies.get(1).entity().getUUID());
                expect(
                        helper,
                        heardIds(pod).equals(expected),
                        "it should hear the movers at 10 and 11.7 blocks, nearest first, and nothing else; heard %s",
                        heard);
                expect(
                        helper,
                        heard.stream()
                                .allMatch(contact -> contact.kind().equals(EntityType.getKey(EntityTypes.ARMOR_STAND))
                                        && contact.distanceBlocks() <= TUNING.rangeBlocks()),
                        "a contact names its kind and lies within the range: %s",
                        heard);
                expect(helper, pod.fuel() == fuel[0], "listening took power: %s to %s", fuel[0], pod.fuel());
                expect(helper, !PINGS.containsKey(pod.getUUID()), "listening made a ping");
                expect(
                        helper,
                        TUNING.rangeBlocks() < SonarTuning.DEFAULT.rangeBlocks(),
                        "the listener hears less far than a ping sees");
                helper.succeed();
            } finally {
                clear(made[0], bodies);
            }
        });
        FarChunks.awaitEntityTicking(helper, level, DrifterArenas.slot(FIRST_SLOT), () -> {
            Arena arena = prospector(helper, level, 0, true);
            made[0] = arena;
            // The pod's feet are 5.5 blocks east of the middle; these are 10, 11.66 and 12.21 blocks from them.
            bodies.add(body(arena, EntityTypes.ARMOR_STAND, -5, 0, 0, true));
            bodies.add(body(arena, EntityTypes.ARMOR_STAND, -5, 6, 0, true));
            bodies.add(body(arena, EntityTypes.ARMOR_STAND, -5, 7, 0, true));
            bodies.add(body(arena, EntityTypes.ARMOR_STAND, 0, 0, 3, false));
            bodies.add(body(arena, EntityTypes.PIG, -2, 0, -3, true));
            // The pilot gets out: a crewed pod idles on its tank, and the test reads what the listener takes, none.
            arena.pilot().player().stopRiding();
            fuel[0] = arena.pod().fuel();
            builtAt[0] = helper.getTick();
        });
    }

    /**
     * A creature that stops is held on the scope at the place it was last heard for two seconds, then dropped, so a
     * creature that pauses between steps does not blink out.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + SCENE_TICKS)
    public void pacingAContactIsHeldTwoSecondsAfterItStopsAndThenDropped(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Arena[] made = {null};
        List<Body> bodies = new ArrayList<>();
        long[] stoppedAt = {-1};
        TestTicks.each(helper, () -> {
            if (made[0] == null) {
                return;
            }
            PodEntity pod = made[0].pod();
            Body mover = bodies.getFirst();
            if (stoppedAt[0] < 0) {
                mover.hold();
                if (heardIds(pod).contains(mover.entity().getUUID())) {
                    stoppedAt[0] = helper.getTick();
                    bodies.set(0, new Body(mover.entity(), mover.feet(), false));
                }
                return;
            }
            mover.hold();
            long since = helper.getTick() - stoppedAt[0];
            boolean held = heardIds(pod).contains(mover.entity().getUUID());
            try {
                if (since < TUNING.holdTicks() - TUNING.intervalTicks()) {
                    expect(helper, held, "the contact was dropped %s ticks after it stopped", since);
                } else if (held) {
                    expect(
                            helper,
                            since <= TUNING.holdTicks() + TUNING.intervalTicks(),
                            "the contact was still held %s ticks after it stopped",
                            since);
                } else {
                    LOGGER.info("[listening] a contact that stopped was dropped {} seconds later", since / 20.0);
                    clear(made[0], bodies);
                    helper.succeed();
                }
            } catch (RuntimeException | Error e) {
                clear(made[0], bodies);
                throw e;
            }
        });
        FarChunks.awaitEntityTicking(helper, level, DrifterArenas.slot(FIRST_SLOT + 1), () -> {
            Arena arena = prospector(helper, level, 1, true);
            made[0] = arena;
            bodies.add(body(arena, EntityTypes.ARMOR_STAND, -5, 0, 0, true));
        });
    }

    /**
     * No part, no hearing; a part on a pod without power hears nothing either; power back, and it hears within one
     * listen.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + SCENE_TICKS)
    public void withoutThePartOrWithoutPowerItHearsNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Arena[] made = {null};
        List<Body> bodies = new ArrayList<>();
        long[] builtAt = {-1};
        TestTicks.each(helper, () -> {
            if (made[0] == null) {
                return;
            }
            bodies.forEach(Body::hold);
            PodEntity pod = made[0].pod();
            long since = helper.getTick() - builtAt[0];
            try {
                if (since == LISTENS) {
                    expect(helper, PodListening.heard(pod).isEmpty(), "a pod with no listener heard %s", heardIds(pod));
                    fit(helper, made[0]);
                    UNPOWERED.add(pod.getUUID());
                } else if (since == 2L * LISTENS) {
                    expect(helper, PodListening.heard(pod).isEmpty(), "a pod without power heard %s", heardIds(pod));
                    UNPOWERED.remove(pod.getUUID());
                } else if (since > 2L * LISTENS && !PodListening.heard(pod).isEmpty()) {
                    expect(
                            helper,
                            since <= 2L * LISTENS + TUNING.intervalTicks(),
                            "with power back it took %s ticks to hear",
                            since - 2L * LISTENS);
                    clear(made[0], bodies);
                    helper.succeed();
                } else if (since > 3L * LISTENS) {
                    throw failure(helper, "with power back the listener heard nothing");
                }
            } catch (RuntimeException | Error e) {
                UNPOWERED.remove(pod.getUUID());
                clear(made[0], bodies);
                throw e;
            }
        });
        FarChunks.awaitEntityTicking(helper, level, DrifterArenas.slot(FIRST_SLOT + 2), () -> {
            Arena arena = prospector(helper, level, 2, false);
            made[0] = arena;
            bodies.add(body(arena, EntityTypes.ARMOR_STAND, -5, 0, 0, true));
            builtAt[0] = helper.getTick();
        });
    }

    /**
     * The fossil sensor (#1878): a Drifter moving about 16 blocks out is not heard by the listener alone, which hears
     * 12 blocks (a mover at 10 is), and is heard once a fossil sensor is fitted beside it, which makes the range 20.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + SCENE_TICKS)
    public void aFossilSensorBesideTheListenerHearsADrifterSixteenBlocksOut(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Arena[] made = {null};
        List<Body> bodies = new ArrayList<>();
        long[] builtAt = {-1};
        TestTicks.each(helper, () -> {
            if (made[0] == null) {
                return;
            }
            bodies.forEach(Body::hold);
            PodEntity pod = made[0].pod();
            long since = helper.getTick() - builtAt[0];
            try {
                UUID near = bodies.get(0).entity().getUUID();
                UUID drifter = bodies.get(1).entity().getUUID();
                if (since == LISTENS) {
                    expect(
                            helper,
                            PodListening.range(pod) == 12,
                            "the listener alone hears %s",
                            PodListening.range(pod));
                    expect(
                            helper,
                            heardIds(pod).equals(List.of(near)),
                            "the listener alone should hear the mover at 10 and not the Drifter at 16; heard %s",
                            PodListening.heard(pod));
                    MinecraftServer server = level.getServer();
                    PodComponents.install(
                            pod,
                            ComponentItems.mint(
                                    server,
                                    ComponentTrack.FOSSIL_SENSOR,
                                    1,
                                    Charters.charterOfOrThrow(
                                                    server,
                                                    made[0].pilot().player().getUUID())
                                            .orElseThrow()
                                            .id()));
                } else if (since == 2L * LISTENS) {
                    expect(
                            helper,
                            PodListening.range(pod) == 20,
                            "with the sensor it hears %s",
                            PodListening.range(pod));
                    expect(
                            helper,
                            heardIds(pod).equals(List.of(near, drifter)),
                            "with the sensor it should hear the mover at 10 and the Drifter at 16; heard %s",
                            PodListening.heard(pod));
                    clear(made[0], bodies);
                    helper.succeed();
                }
            } catch (RuntimeException | Error e) {
                clear(made[0], bodies);
                throw e;
            }
        });
        FarChunks.awaitEntityTicking(helper, level, DrifterArenas.slot(FIRST_SLOT + 4), () -> {
            Arena arena = prospector(helper, level, 4, true);
            made[0] = arena;
            // 10 blocks from the pod's feet, and 16.3 (11 across, 12 up): past the listener's 12, within the sensor's
            // 20.
            bodies.add(body(arena, EntityTypes.ARMOR_STAND, -5, 0, 0, true));
            bodies.add(body(arena, CreatureRegistry.DRIFTER, -6, 12, 0, true));
            arena.pilot().player().stopRiding();
            builtAt[0] = helper.getTick();
        });
    }

    /**
     * The counter it is for (CREATURES.md section 5): a real Drifter, drawn from the far corner of the room by the
     * pod's drill, which a ping reads as an empty cave, is heard as it comes within 12 blocks, by its kind, and that is
     * seconds before it reaches the hull.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DRIFTER_TICKS)
    public void pacingADrawnDrifterIsHeardTwelveBlocksOutSecondsBeforeItReachesTheHull(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Arena[] made = {null};
        Drifter[] drifter = {null};
        long[] heardAt = {-1};
        long[] startedAt = {-1};
        float[] heardFrom = {0};
        double[] podYWhenHeard = {0};
        TestTicks.each(helper, () -> {
            if (made[0] == null) {
                return;
            }
            PodEntity pod = made[0].pod();
            Drifter bladder = drifter[0];
            try {
                if (heardAt[0] < 0) {
                    Optional<HeardContact> contact = PodListening.heard(pod).stream()
                            .filter(heard -> heard.id().equals(bladder.getUUID()))
                            .findFirst();
                    if (contact.isPresent()) {
                        heardAt[0] = helper.getTick();
                        heardFrom[0] = contact.get().distanceBlocks();
                        podYWhenHeard[0] = pod.getY();
                        // What a ping makes of the same Drifter: an empty cave at its block, never a mover. The
                        // collection is the ping's own, read before its cap so the room's caves cannot crowd it out.
                        List<SonarEcho> pinged = new ArrayList<>();
                        SonarEvents.COLLECT
                                .invoker()
                                .collect(
                                        new SonarPing(
                                                pod,
                                                level,
                                                pod.position(),
                                                SonarTuning.DEFAULT.rangeBlocks(),
                                                SonarTuning.DEFAULT.noiseBlocks()),
                                        (kind, pos) -> pinged.add(new SonarEcho(kind, pos)));
                        expect(
                                helper,
                                pinged.contains(new SonarEcho(SonarKind.CAVE, bladder.blockPosition()))
                                        && !pinged.contains(new SonarEcho(SonarKind.MOVED, bladder.blockPosition())),
                                "a ping should read the drifting Drifter as an empty cave at %s, it read %s",
                                bladder.blockPosition(),
                                pinged.stream()
                                        .filter(echo -> echo.pos().equals(bladder.blockPosition()))
                                        .toList());
                        expect(
                                helper,
                                contact.get().kind().equals(EntityType.getKey(CreatureRegistry.DRIFTER)),
                                "the contact should name a Drifter, named %s",
                                contact.get().kind());
                        expect(
                                helper,
                                heardFrom[0] <= TUNING.rangeBlocks()
                                        && heardFrom[0]
                                                >= TUNING.rangeBlocks()
                                                        - DrifterTuning.DEFAULT.driftSpeed() * TUNING.intervalTicks()
                                                        - 0.5,
                                "a Drifter drifting in should be heard as it crosses %s blocks, it was heard at %s",
                                TUNING.rangeBlocks(),
                                heardFrom[0]);
                    } else if (helper.getTick() - startedAt[0] > DRIFTER_TICKS - 100) {
                        throw failure(
                                helper,
                                "the Drifter was never heard; it is %s blocks away",
                                bladder.position().distanceTo(pod.position()));
                    }
                    return;
                }
                if (bladder.isRemoved()
                        || bladder.getBoundingBox()
                                .intersects(pod.getBoundingBox().inflate(0.5))) {
                    double seconds = (helper.getTick() - heardAt[0]) / 20.0;
                    LOGGER.info(
                            "[listening] a drawn Drifter was heard {} blocks out, {} seconds before it reached the hull of a pod"
                                    + " that drilled {} blocks down in that time",
                            String.format("%.2f", heardFrom[0]),
                            String.format("%.1f", seconds),
                            String.format("%.0f", podYWhenHeard[0] - pod.getY()));
                    expect(helper, seconds >= 4.0, "a drawn Drifter was heard only %s s before the hull", seconds);
                    bladder.discard();
                    made[0].clear();
                    helper.succeed();
                }
            } catch (RuntimeException | Error e) {
                bladder.discard();
                made[0].clear();
                throw e;
            }
        });
        FarChunks.awaitEntityTicking(helper, level, DrifterArenas.slot(FIRST_SLOT + 3), () -> {
            Arena arena = prospector(helper, level, 3, true);
            made[0] = arena;
            // The arena's bore is 12 blocks, a Mole's few seconds; a Prospector drilling for as long as a Drifter takes
            // to cross the room needs more stone under it, or it bores through and falls.
            BlockPos origin = DrifterArenas.slot(FIRST_SLOT + 3);
            RoomCarver.carve(
                    level,
                    origin.offset(DrifterArenas.HALF - 3, DrifterArenas.BORE_DEPTH - DEEP_BORE, -2),
                    origin.offset(DrifterArenas.HALF + 1, DrifterArenas.BORE_DEPTH, 2),
                    Blocks.STONE.defaultBlockState());
            arena.pilot().setInput(SPRINT);
            drifter[0] = arena.drifter(arena.at(-5.5, 10, -5.5));
            startedAt[0] = helper.getTick();
        });
    }

    /**
     * What the listener hears is the shipped sonar tags' (CREATURES.md section 2): the Drifter (an empty cave to a
     * ping) and the Tally (a Company machine) are heard when they move, and the Retained, hollow, never is. Listeners
     * and the Hush have no entity yet, so they are not here.
     */
    @GameTest
    public void theShippedCreaturesAreHeardAndTheHollowIsNot(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Entity drifter = TestEntities.create(CreatureRegistry.DRIFTER, level);
        Entity tally = TestEntities.create(CreatureRegistry.TALLY, level);
        Entity retained = TestEntities.create(CreatureRegistry.LAMPLESS_FIGURE, level);
        expect(helper, SonarTags.isHeard(drifter), "a Drifter is heard when it moves");
        expect(helper, SonarTags.isHeard(tally), "a Tally is heard when it moves");
        expect(helper, !SonarTags.isHeard(retained), "a Retained is hollow: the listener never hears it");
        helper.succeed();
    }

    /** A pod whose listening state is of another version hears nothing and never throws, on the read or on the tick. */
    @GameTest
    public void aListeningStateOfAnotherVersionHearsNothingAndNeverThrows(GameTestHelper helper) {
        PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, helper.getLevel());
        UnreadableChecks.makeUnreadable(pod, PodListening.STATE);
        UnreadableChecks.assertNoThrow(
                helper,
                "passive listening",
                Map.of(
                        "the read", () -> PodListening.heard(pod),
                        "the tick", () -> PodEvents.AFTER_TICK.invoker().afterTick(pod)));
        expect(helper, PodListening.heard(pod).isEmpty(), "an unreadable listener heard something");
        expect(
                helper,
                pod.getAttached(PodListening.STATE) instanceof Versioned.Unreadable<PodListening.State>,
                "an unreadable listening state is left as it was read");
        pod.discard();
        helper.succeed();
    }
}
