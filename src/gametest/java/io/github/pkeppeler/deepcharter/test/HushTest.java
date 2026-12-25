package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.LEFT;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.RIGHT;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.hush.Hush;
import io.github.pkeppeler.deepcharter.creature.hush.HushData;
import io.github.pkeppeler.deepcharter.creature.hush.HushRipplePayload;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.creature.hush.HushTuning;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.ThrownKit;
import io.github.pkeppeler.deepcharter.repair.ThrownKitTuning;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HushArena;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the Hush (#920): what wakes it, what it goes to, what it does to what it reaches, what makes it
 * let go, and what ends it. Each runs in a hall of its own ({@link HushArena}), under the real skin's height.
 */
public class HushTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(HushTest.class);
    private static final HushTuning TUNING = HushTuning.DEFAULT;
    /** Ticks the skin may take to come down on a noise and more. */
    private static final int DOWN_TICKS = 900;

    /** How high the pod of the set-down test flies: about where a tow passes under the skin. */
    private static final double FLYING_BLOCKS = 20;

    private static final int COST_HALL = 10;
    private static final int COST_ROUNDS = 2000;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 2 * DOWN_TICKS;

    private static boolean told(MockPlayer person, String key) {
        String line = Component.translatable("creature.deepcharter." + key).getString();
        return person.actionBarMessages().stream().anyMatch(m -> m.getString().equals(line))
                || person.chatMessages().stream().anyMatch(m -> m.getString().equals(line));
    }

    private static CharterId found(MockPlayer person) {
        MinecraftServer server = person.player().level().getServer();
        Charters.found(
                server, person.player().getUUID(), person.player().getName().getString() + " and Co");
        return Charters.charterOfOrThrow(server, person.player().getUUID())
                .orElseThrow()
                .id();
    }

    /** A person who walks is come down on, warned, held and crushed; one who then stands still is let go, alive. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itComesDownOnAWalkerWhoWinsFreeByStandingStill(GameTestHelper helper) {
        MockPlayer[] walker = {null};
        int[] heldAt = {-1};
        HushArena.start(
                helper,
                0,
                arena -> {
                    walker[0] = arena.person("HushWalker", 8, 0);
                    arena.wake();
                },
                arena -> {
                    var person = walker[0].player();
                    boolean held = Hush.isHeld(person);
                    if (heldAt[0] < 0) {
                        arena.pace(person, 8, 0);
                        expect(
                                helper,
                                arena.ticks() < DOWN_TICKS,
                                "the skin should be down on the walker, its tip is %.1f blocks up",
                                arena.tipOverFloor());
                        if (held) {
                            expect(helper, told(walker[0], "hush_over_you"), "the walker is warned before it is held");
                            expect(
                                    helper,
                                    person.getHealth() == person.getMaxHealth(),
                                    "nothing is lost before the crush");
                            heldAt[0] = arena.ticks();
                        }
                        return;
                    }
                    int since = arena.ticks() - heldAt[0];
                    if (since > TUNING.hold().graceTicks() + 2 && held) {
                        expect(helper, person.getHealth() < person.getMaxHealth(), "what is held is crushed");
                    }
                    if (since > 20 && !held) {
                        expect(
                                helper,
                                person.getHealth() > person.getMaxHealth() * 0.6f,
                                "standing still at once costs little, %.1f of health is left",
                                person.getHealth());
                        expect(helper, told(walker[0], "hush_holds"), "the held are told how to get free");
                        arena.succeed();
                    }
                    expect(helper, since < 300, "one who stands still should be let go");
                });
    }

    /** One who sneaks is not heard: the skin stays up. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itDoesNotHearOneWhoSneaks(GameTestHelper helper) {
        MockPlayer[] sneak = {null};
        HushArena.start(
                helper,
                1,
                arena -> {
                    sneak[0] = arena.person("HushSneak", 6, 0);
                    sneak[0].player().setShiftKeyDown(true);
                    arena.wake();
                },
                arena -> {
                    arena.pace(sneak[0].player(), 6, 0);
                    sneak[0].player().setShiftKeyDown(true);
                    // The jump into the hall is over by the second look.
                    if (arena.ticks() == 200) {
                        expect(helper, arena.lobe().depth() == 0, "it came down %s on a sneak", arena.lobe());
                        arena.succeed();
                    }
                });
    }

    /** A decoy draws it off a walker, and a charge into its lowered body sends it up, deaf for a while. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDecoyLuresItAndAChargeIntoItsBodyDrivesItUp(GameTestHelper helper) {
        MockPlayer[] walker = {null};
        int[] struckAt = {-1};
        Vec3[] decoy = {null};
        HushArena.start(
                helper,
                2,
                arena -> {
                    walker[0] = arena.person("HushLurer", 10, 0);
                    decoy[0] = arena.at(-10, 0);
                    DrawSources.addDecoy(
                            arena.level(), decoy[0], 40, arena.level().getGameTime() + DOWN_TICKS);
                    arena.wake();
                },
                arena -> {
                    arena.pace(walker[0].player(), 10, 0);
                    if (struckAt[0] < 0) {
                        if (arena.isOver(decoy[0], 1) && arena.tipOverFloor() < 1) {
                            // The crew's own throw, at the foot of what came down.
                            walker[0].teleportTo(arena.level(), arena.at(0, 0), 90f, 20f);
                            var refused = ThrownKit.throwFrom(
                                    walker[0].player(), Consumable.THROWN_CHARGE, ThrownKitTuning.DEFAULT);
                            expect(helper, refused.isEmpty(), "the charge was not thrown: %s", refused);
                            struckAt[0] = arena.ticks();
                        }
                        expect(
                                helper,
                                arena.ticks() < DOWN_TICKS,
                                "it should be on the decoy, it is at %s",
                                arena.lobe());
                        return;
                    }
                    int since = arena.ticks() - struckAt[0];
                    if (since == 200) {
                        expect(
                                helper,
                                arena.lobe().depth() == 0,
                                "the charge should have sent it up: %s",
                                arena.lobe());
                        expect(
                                helper,
                                walker[0].actionBarMessages().stream()
                                        .anyMatch(m -> m.getString()
                                                .equals(Component.translatable(
                                                                "creature.deepcharter.hush_recoils",
                                                                TUNING.nerve().recoilTicks() / 20)
                                                        .getString())),
                                "the crew is told that it recoils, they read %s",
                                walker[0].actionBarMessages());
                        DrawSources.removeDecoy(arena.level(), decoy[0]);
                        arena.succeed();
                    }
                });
    }

    /** A pod it holds is pinned and loses hull; a pilot who takes their hands off is let go, and a wreck is left be. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aHeldPodIsPinnedUntilItsPilotLetsGo(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        PodEntity[] pod = {null};
        Vec3[] at = {null};
        int[] heldAt = {-1};
        HushArena.start(
                helper,
                3,
                arena -> {
                    pod[0] = arena.pod(PodRegistry.POD, 9, 0);
                    pilot[0] = arena.person("HushPilot", 9, 3);
                    expect(helper, pilot[0].player().startRiding(pod[0]), "the pilot boards");
                    arena.wake();
                },
                arena -> {
                    if (heldAt[0] < 0) {
                        // It turns on the spot: at a wall it would bore into the rock, out of reach.
                        pilot[0].setInput(LEFT);
                        if (Hush.isHeld(pod[0])) {
                            heldAt[0] = arena.ticks();
                            at[0] = pod[0].position();
                        }
                        expect(helper, arena.ticks() < DOWN_TICKS, "it should hold the pod, it is at %s", arena.lobe());
                        return;
                    }
                    int since = arena.ticks() - heldAt[0];
                    if (since < 80) {
                        pilot[0].setInput(RIGHT);
                        expect(helper, Hush.isHeld(pod[0]), "a pod that strains stays held");
                    } else if (since == 80) {
                        expect(
                                helper,
                                pod[0].position().distanceTo(at[0]) < 0.3,
                                "a held pod does not get away: %s from %s",
                                pod[0].position(),
                                at[0]);
                        expect(
                                helper,
                                pod[0].hull() < pod[0].maxHull() && pod[0].hull() > pod[0].maxHull() * 0.8f,
                                "four seconds cost some hull, %s of %s is left",
                                pod[0].hull(),
                                pod[0].maxHull());
                        pilot[0].releaseInput();
                    } else if (!Hush.isHeld(pod[0])) {
                        expect(helper, told(pilot[0], "hush_holds_pod"), "the pilot is told how to get free");
                        arena.succeed();
                    }
                    expect(helper, since < 400, "a silent pod should be let go");
                });
    }

    /** Rock between it and a noise stops it: it comes down onto the rock and no further. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRoofOfRockKeepsItOff(GameTestHelper helper) {
        MockPlayer[] walker = {null};
        HushArena.start(
                helper,
                4,
                arena -> {
                    walker[0] = arena.person("HushHider", 9, 0);
                    BlockPos roof = arena.floor().offset(9, 4, 0);
                    for (BlockPos pos : BlockPos.betweenClosed(roof.offset(-4, 0, -4), roof.offset(4, 0, 4))) {
                        arena.level().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
                    }
                    arena.wake();
                },
                arena -> {
                    arena.pace(walker[0].player(), 9, 0);
                    expect(helper, !Hush.isHeld(walker[0].player()), "it cannot reach through rock");
                    if (arena.ticks() == DOWN_TICKS) {
                        double tip = arena.tipOverFloor();
                        expect(helper, tip > 4.5 && tip < 6, "it rests on the rock 5 blocks up, its tip is at %s", tip);
                        arena.succeed();
                    }
                });
    }

    /** The growth holds the wreck against a tow; blows cut it, the first wakes the Hush, the last frees it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theGrowthIsCutByHandAndTheFirstCutWakesIt(GameTestHelper helper) {
        MockPlayer[] cutter = {null};
        PodEntity[] tower = {null};
        HushArena.start(
                helper,
                5,
                arena -> {
                    tower[0] = arena.pod(PodRegistry.POD, 6, 0);
                    cutter[0] = arena.person("HushCutter", 0, 4);
                    expect(
                            helper,
                            PodTowing.refusal(tower[0], arena.badger()).equals(Optional.of(PodTowing.Refusal.GROWN_IN)),
                            "a grown-in wreck takes no line, the answer was %s",
                            PodTowing.refusal(tower[0], arena.badger()));
                },
                arena -> {
                    var person = cutter[0].player();
                    // A blow a tick, as a player who hammers the button: only one in cutTicks counts.
                    person.attack(arena.badger());
                    int cuts = TUNING.growth().cuts()
                            - PodGrowth.of(arena.badger()).cutsLeft();
                    expect(helper, !(cuts > 0) || PodGrowth.of(arena.badger()).awake(), "the first cut wakes it");
                    person.setHealth(person.getMaxHealth());
                    if (!PodGrowth.holds(arena.badger())) {
                        int least =
                                (TUNING.growth().cuts() - 1) * TUNING.growth().cutTicks();
                        expect(helper, arena.ticks() >= least, "%d cuts took %d ticks", cuts, arena.ticks());
                        expect(
                                helper,
                                PodTowing.refusal(tower[0], arena.badger()).isEmpty(),
                                "the free wreck takes a line, the answer was %s",
                                PodTowing.refusal(tower[0], arena.badger()));
                        expect(helper, told(cutter[0], "hush_wakes"), "the crew is told what it woke");
                        arena.succeed();
                    }
                    expect(helper, arena.ticks() < DOWN_TICKS, "the growth should be cut by now, %d cuts", cuts);
                });
    }

    /** The Badger out of the Quiet ends it, for good: the charter there has beaten it, and it never wakes for them. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theBadgerOutOfTheQuietEndsItOnceForTheCharter(GameTestHelper helper) {
        MockPlayer[] person = {null};
        MockPlayer[] second = {null};
        CharterId[] charter = {null, null};
        HushArena.start(
                helper,
                6,
                arena -> {
                    person[0] = arena.person("HushVictor", 0, 6);
                    charter[0] = found(person[0]);
                    second[0] = arena.person("HushSecond", 0, -6);
                    charter[1] = found(second[0]);
                    arena.wake();
                },
                arena -> {
                    MinecraftServer server = arena.level().getServer();
                    switch (arena.ticks()) {
                        case 5 -> {
                            expect(helper, !HushData.hasBeaten(server, charter[0]), "nobody has beaten it yet");
                            // Up through the roof, into the Spore Fields: a towed pod passes through blocks.
                            Vec3 up = arena.badger().position();
                            int top = TestLayers.band(arena.level(), HushShape.LAYER)
                                            .minY()
                                    + 90;
                            arena.badger().setPos(up.x, top, up.z);
                        }
                        case 10 -> {
                            expect(helper, HushData.hasBeaten(server, charter[0]), "the charter is done with it");
                            expect(
                                    helper,
                                    HushData.hasBeaten(server, charter[1]),
                                    "so is the other charter that was in the fight");
                            expect(helper, !PodGrowth.of(arena.badger()).awake(), "it sleeps again");
                            expect(helper, told(person[0], "hush_over"), "the crew is told");
                            arena.badger().setPos(arena.at(0, 0));
                            PodGrowth.set(arena.badger(), new PodGrowth.State(3, false));
                        }
                        case 15 -> person[0].player().attack(arena.badger());
                        case 20 -> {
                            PodGrowth.State growth = PodGrowth.of(arena.badger());
                            expect(helper, growth.equals(new PodGrowth.State(2, false)), "it woke again: %s", growth);
                            arena.succeed();
                        }
                        default -> {}
                    }
                });
    }

    /** A noise ripples the skin for who is there, before anything has woken. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aNoiseRipplesTheSkinWhileItSleeps(GameTestHelper helper) {
        MockPlayer[] walker = {null};
        HushArena.start(
                helper,
                7,
                arena -> {
                    walker[0] = arena.person("HushRippler", 7, 0);
                    walker[0].announceChannel(HushRipplePayload.TYPE);
                },
                arena -> {
                    arena.pace(walker[0].player(), 7, 0);
                    // The halls beside this one are near enough to send theirs.
                    List<HushRipplePayload> ripples = walker[0].payloadsOf(HushRipplePayload.class).stream()
                            .filter(ripple -> Math.abs(ripple.z() - arena.at(0, 0).z) < HushArena.HALF)
                            .toList();
                    if (!ripples.isEmpty()) {
                        HushRipplePayload ripple = ripples.getLast();
                        Vec3 at = arena.at(7, 0);
                        expect(
                                helper,
                                Math.hypot(ripple.x() - at.x, ripple.z() - at.z) < 2.5,
                                "the ripple is over the walker, it is at %s",
                                ripple);
                        expect(helper, arena.lobe().depth() == 0, "asleep, it stays up");
                        arena.succeed();
                    }
                    expect(helper, arena.ticks() < 200, "a walker's step should ripple the skin");
                });
    }

    /** A saved growth this build cannot read holds nothing down and throws nowhere, and neither does the record. */
    @GameTest(maxTicks = MAX_TICKS)
    public void anUnreadableGrowthHoldsNothingAndThrowsNowhere(GameTestHelper helper) {
        HushArena.start(helper, 8, arena -> UnreadableChecks.makeUnreadable(arena.badger(), PodGrowth.STATE), arena -> {
            if (arena.ticks() == 5) {
                expect(helper, !PodGrowth.holds(arena.badger()), "an unreadable growth must not lock the wreck");
                PodGrowth.set(arena.badger(), PodGrowth.State.NONE);
                expect(
                        helper,
                        arena.badger().getAttached(PodGrowth.STATE) instanceof Versioned.Unreadable<?>,
                        "what cannot be read is kept as it is");
                arena.succeed();
            }
        });
    }

    /**
     * What the Hush costs a server tick with four people under it, two of them in pods, while it is awake: the ticks of
     * every listener it hangs on, with it and without. Logged for the PR; the bound is far over it, to catch a scan.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void itCostsAServerTickLittleWithFourUnderIt(GameTestHelper helper) {
        List<MockPlayer> four = new ArrayList<>();
        HushArena.start(
                helper,
                COST_HALL,
                arena -> {
                    for (int i = 0; i < 4; i++) {
                        four.add(arena.person("HushCost" + i, 6 + i, 6 - 3 * i));
                    }
                    for (int i = 0; i < 2; i++) {
                        PodEntity pod = arena.pod(PodRegistry.POD, -9, 5 - 10 * i);
                        expect(helper, four.get(i).player().startRiding(pod), "the pilot boards");
                    }
                    arena.wake();
                },
                arena -> {
                    four.get(0).setInput(LEFT);
                    four.get(1).setInput(RIGHT);
                    arena.pace(four.get(2).player(), 6, 6);
                    arena.pace(four.get(3).player(), 9, -6);
                    if (arena.ticks() < 100) {
                        return;
                    }
                    double awake = microsATick(arena);
                    PodGrowth.set(arena.badger(), PodGrowth.State.NONE);
                    double asleep = microsATick(arena);
                    LOGGER.info(
                            "[hush] a server tick of the wreck's listeners with four people under it: {} us awake, {} us asleep",
                            String.format("%.1f", awake),
                            String.format("%.1f", asleep));
                    expect(helper, awake < 1000, "a tick of the fight took %.0f us", awake);
                    arena.succeed();
                });
    }

    /** The mean microseconds of the listeners of the wreck's tick, over enough of them to be steady. */
    private static double microsATick(HushArena arena) {
        for (int i = 0; i < COST_ROUNDS; i++) {
            PodEvents.AFTER_TICK.invoker().afterTick(arena.badger());
        }
        long start = System.nanoTime();
        for (int i = 0; i < COST_ROUNDS; i++) {
            PodEvents.AFTER_TICK.invoker().afterTick(arena.badger());
        }
        return (System.nanoTime() - start) / 1000.0 / COST_ROUNDS;
    }

    /**
     * A pod taken in the air, with a full hold and a wreck on the cable, is set down when its pilot does as they are
     * told: hands off costs what the grip took and nothing for the way down.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodTakenInTheAirIsSetDownWhenItsPilotLetsGo(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        PodEntity[] pod = {null};
        PodEntity[] wreck = {null};
        int[] heldAt = {-1};
        int[] freedAt = {-1};
        float[] hull = {0};
        double[] height = {0};
        HushArena.start(
                helper,
                16,
                arena -> {
                    pod[0] = arena.pod(PodRegistry.PROSPECTOR, 8, 0);
                    pod[0].setPos(arena.at(8, 0).add(0, FLYING_BLOCKS, 0));
                    for (int slot = 0; slot < pod[0].cargo().reach(); slot++) {
                        pod[0].cargo().setAt(pod[0], HoldReason.BY_HAND, slot, OreRegistry.stack(OreType.IRONIUM));
                    }
                    wreck[0] = arena.pod(PodRegistry.POD, 8, 0);
                    wreck[0].setPos(arena.at(8, 0).add(0, FLYING_BLOCKS - 5, 0));
                    wreck[0].setHull(0f);
                    PodTowing.attach(pod[0], wreck[0]);
                    pilot[0] = arena.person("HushFlyer", 8, 4);
                    expect(helper, pilot[0].player().startRiding(pod[0]), "the pilot boards");
                    arena.wake();
                },
                arena -> {
                    if (heldAt[0] < 0) {
                        // Hovering: the test sets it back each tick, whatever its load does to its climb.
                        pilot[0].setInput(JUMP);
                        pod[0].setPos(arena.at(8, 0).add(0, FLYING_BLOCKS, 0));
                        pod[0].setDeltaMovement(Vec3.ZERO);
                        if (Hush.isHeld(pod[0])) {
                            heldAt[0] = arena.ticks();
                            pilot[0].releaseInput();
                        }
                        expect(helper, arena.ticks() < DOWN_TICKS, "it should take the pod, it is at %s", arena.lobe());
                    } else if (freedAt[0] < 0) {
                        if (!Hush.isHeld(pod[0])) {
                            freedAt[0] = arena.ticks();
                            hull[0] = pod[0].hull();
                            height[0] = pod[0].getY() - arena.at(0, 0).y;
                            expect(helper, height[0] > FLYING_BLOCKS - 1, "it was held up there, at %s", height[0]);
                        }
                        expect(helper, arena.ticks() - heldAt[0] < 200, "a silent pod should be let go");
                    } else if (pod[0].onGround()) {
                        LOGGER.info(
                                "[hush] a full pod with a wreck was set down from {} blocks in {} ticks: hull {} to {};"
                                        + " a free fall would have cost {}",
                                String.format("%.1f", height[0]),
                                arena.ticks() - freedAt[0],
                                hull[0],
                                pod[0].hull(),
                                HardLanding.freeFallDamage(pod[0], height[0]));
                        expect(helper, pod[0].hull() == hull[0], "the way down cost hull: %s", pod[0].hull());
                        expect(helper, told(pilot[0], "hush_lets_go_pod"), "the pilot is told that it lets go");
                        arena.succeed();
                    }
                    expect(helper, freedAt[0] < 0 || arena.ticks() - freedAt[0] < 400, "it should be down by now");
                });
    }

    /** One it has let go of has three seconds to walk off before it hears again. */
    @GameTest(maxTicks = MAX_TICKS)
    public void oneItLetsGoOfHasTimeToGetAway(GameTestHelper helper) {
        int[] freedAt = {-1};
        double[] tip = {0};
        whenHeld(helper, 17, "HushFreed", (arena, walker, since) -> {
            if (freedAt[0] < 0) {
                if (!Hush.isHeld(walker.player())) {
                    freedAt[0] = since;
                    tip[0] = arena.tipOverFloor();
                }
                return;
            }
            arena.pace(walker.player(), 8, 0);
            expect(helper, !Hush.isHeld(walker.player()), "it took them again at once");
            if (since - freedAt[0] == TUNING.hold().reprieveTicks()) {
                expect(
                        helper,
                        arena.tipOverFloor() > tip[0] + 4,
                        "it goes on up, from %s to %s",
                        tip[0],
                        arena.tipOverFloor());
                expect(helper, told(walker, "hush_lets_go"), "the held are told when it lets go");
                arena.succeed();
            }
        });
    }

    /** Runs a hall where it holds a walker, and then {@code held} on each tick after, with the ticks since. */
    private static void whenHeld(
            GameTestHelper helper, int hall, String name, TriConsumer<HushArena, MockPlayer, Integer> held) {
        MockPlayer[] walker = {null};
        int[] heldAt = {-1};
        HushArena.start(
                helper,
                hall,
                arena -> {
                    walker[0] = arena.person(name, 8, 0);
                    arena.wake();
                },
                arena -> {
                    if (heldAt[0] >= 0) {
                        held.accept(arena, walker[0], arena.ticks() - heldAt[0]);
                        return;
                    }
                    arena.pace(walker[0].player(), 8, 0);
                    if (Hush.isHeld(walker[0].player())) {
                        heldAt[0] = arena.ticks();
                    }
                    expect(helper, arena.ticks() < DOWN_TICKS, "it should hold the walker, it is at %s", arena.lobe());
                });
    }

    /** One who dies in its hold is let go of, and so is one who logs out. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itLetsGoOfTheDead(GameTestHelper helper) {
        whenHeld(helper, 11, "HushDead", (arena, walker, since) -> {
            if (since == 1) {
                walker.player().setHealth(0);
            } else if (since == 3) {
                expect(helper, !Hush.isHeld(walker.player()), "the dead are not held");
                arena.succeed();
            }
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void itLetsGoOfOneWhoLogsOut(GameTestHelper helper) {
        whenHeld(helper, 12, "HushQuitter", (arena, walker, since) -> {
            if (since == 1) {
                walker.leave();
            } else if (since == 3) {
                expect(helper, !Hush.isHeld(walker.player()), "one who left is not held as they come back");
                arena.succeed();
            }
        });
    }

    /** A crewmate's decoy draws it off someone it holds, who may go on struggling. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDecoyDrawsItOffOneItHolds(GameTestHelper helper) {
        whenHeld(helper, 13, "HushSaved", (arena, walker, since) -> {
            arena.pace(walker.player(), 8, 0);
            walker.player().setHealth(walker.player().getMaxHealth());
            if (since == 5) {
                DrawSources.addDecoy(
                        arena.level(), arena.at(-10, 0), 40, arena.level().getGameTime() + DOWN_TICKS);
            } else if (since > 5 && !Hush.isHeld(walker.player())) {
                expect(helper, since < 60, "it took %d ticks to go", since);
                arena.succeed();
            }
            expect(helper, since < 200, "the decoy should draw it off");
        });
    }

    /** One who only falls or sinks makes no step: the held need not have ground under them to be silent. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itDoesNotHearAFall(GameTestHelper helper) {
        MockPlayer[] falling = {null};
        HushArena.start(
                helper,
                14,
                arena -> {
                    falling[0] = arena.person("HushFaller", 6, 0);
                    arena.wake();
                },
                arena -> {
                    Vec3 at = arena.at(6, 0);
                    falling[0].player().setPos(at.x, at.y + 20 - arena.ticks() % 100 * 0.2, at.z);
                    if (arena.ticks() == 200) {
                        expect(helper, arena.lobe().depth() == 0, "it came down %s on a fall", arena.lobe());
                        arena.succeed();
                    }
                });
    }

    /** It lies on a decoy beside an empty pod and leaves the pod whole; a listener hears the tip while it moves. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itLeavesAnEmptyPodBeAndAListenerHearsItMove(GameTestHelper helper) {
        PodEntity[] parked = {null};
        boolean[] voiced = {false};
        HushArena.start(
                helper,
                15,
                arena -> {
                    parked[0] = arena.pod(PodRegistry.POD, -9, 0);
                    arena.person("HushWitness", 10, 0);
                    DrawSources.addDecoy(
                            arena.level(), arena.at(-9, 1), 40, arena.level().getGameTime() + DOWN_TICKS);
                    arena.wake();
                },
                arena -> {
                    boolean voice = PodListening.VOICES.invoker().voices(arena.level()).stream()
                            .anyMatch(heard -> heard.id().equals(arena.badger().getUUID()));
                    voiced[0] |= voice;
                    if (arena.tipOverFloor() < 2) {
                        expect(helper, voiced[0], "what moves is heard");
                        expect(
                                helper,
                                !Hush.isHeld(parked[0]) && parked[0].hull() == parked[0].maxHull(),
                                "an empty pod is left be");
                        arena.succeed();
                    }
                    expect(helper, arena.ticks() < DOWN_TICKS, "it should reach the decoy, it is at %s", arena.lobe());
                });
    }

    @FunctionalInterface
    private interface TriConsumer<A, B, C> {
        void accept(A a, B b, C c);
    }

    /** It takes one charge to drive it off one person or one pod, and more for more of either, up to eight. */
    @GameTest
    public void itsNerveGrowsWithThePodsAndPeopleUnderIt(GameTestHelper helper) {
        HushTuning.Nerve nerve = TUNING.nerve();
        expect(helper, nerve.whole(0, 1) == 1 && nerve.whole(1, 1) == 1, "one charge is enough for a solo player");
        expect(helper, nerve.whole(1, 4) > 1 && nerve.whole(3, 1) > nerve.whole(2, 1), "a crew needs more");
        expect(helper, nerve.whole(1, 20) == nerve.whole(1, 8), "past eight people it is the same");
        if (nerve.whole(8, 8) > 8) {
            throw failure(helper, "a full server should not need %s charges", nerve.whole(8, 8));
        }
        helper.succeed();
    }
}
