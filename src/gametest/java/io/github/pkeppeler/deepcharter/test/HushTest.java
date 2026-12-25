package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.LEFT;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.RIGHT;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.hush.Hush;
import io.github.pkeppeler.deepcharter.creature.hush.HushData;
import io.github.pkeppeler.deepcharter.creature.hush.HushRipplePayload;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.creature.hush.HushTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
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
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the Hush (#920): what wakes it, what it goes to, what it does to what it reaches, what makes it
 * let go, and what ends it. Each runs in a hall of its own ({@link HushArena}), under the real skin's height.
 */
public class HushTest {
    private static final HushTuning TUNING = HushTuning.DEFAULT;
    /** Ticks the skin may take to come down on a noise and more. */
    private static final int DOWN_TICKS = 900;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 2 * DOWN_TICKS;

    private static boolean told(MockPlayer person, String key) {
        String line = Component.translatable("creature.deepcharter." + key).getString();
        return person.actionBarMessages().stream().anyMatch(m -> m.getString().equals(line))
                || person.chatMessages().stream().anyMatch(m -> m.getString().equals(line));
    }

    private static CharterId found(MockPlayer person) {
        MinecraftServer server = person.player().level().getServer();
        Charters.found(server, person.player().getUUID(), "Hush Crew");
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

    /** The growth holds the wreck against a tow; blows cut it, the first wakes the Hush, and the last frees the wreck. */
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

    /** The Badger out of the Quiet ends it, for good: the charter there has beaten it, and it wakes for them no more. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theBadgerOutOfTheQuietEndsItOnceForTheCharter(GameTestHelper helper) {
        MockPlayer[] person = {null};
        CharterId[] charter = {null};
        HushArena.start(
                helper,
                6,
                arena -> {
                    person[0] = arena.person("HushVictor", 0, 6);
                    charter[0] = found(person[0]);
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
                        arena.badger().getAttached(PodGrowth.STATE)
                                instanceof io.github.pkeppeler.deepcharter.attachment.Versioned.Unreadable<?>,
                        "what cannot be read is kept as it is");
                arena.succeed();
            }
        });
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
