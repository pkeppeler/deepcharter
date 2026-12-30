package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.LEFT;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.RIGHT;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.BossFightFlag;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.hush.Hush;
import io.github.pkeppeler.deepcharter.creature.hush.HushData;
import io.github.pkeppeler.deepcharter.creature.hush.HushRipplePayload;
import io.github.pkeppeler.deepcharter.creature.hush.HushTuning;
import io.github.pkeppeler.deepcharter.ore.GasHazard;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCues;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodSonar;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.SonarBurstPayload;
import io.github.pkeppeler.deepcharter.repair.ChargeLauncher;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.ThrownKit;
import io.github.pkeppeler.deepcharter.repair.ThrownKitEntity;
import io.github.pkeppeler.deepcharter.repair.ThrownKitTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HushArena;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.ProcessorTime;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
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

    /** The ticks each of its sounds lasts at its own pitch, as its file does. */
    private static final Map<String, Integer> SOUND_TICKS = Map.of(
            "creature.hush_ripple",
            56,
            "creature.hush_lower",
            96,
            "creature.hush_hold",
            34,
            "creature.hush_tighten",
            34,
            "creature.hush_let_go",
            30,
            "creature.hush_recoil",
            88,
            "creature.hush_strand",
            26);

    private static final int COST_HALL = 10;
    private static final int COST_ROUNDS = 2000;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 2 * HushArena.MOST_TURNS * DOWN_TICKS;

    private static boolean told(MockPlayer person, String key) {
        String line = Component.translatable("creature.deepcharter." + key).getString();
        return onActionBar(person, line)
                || person.chatMessages().stream().anyMatch(m -> m.getString().equals(line));
    }

    private static boolean onActionBar(MockPlayer person, String line) {
        return timesRead(person, line) > 0;
    }

    private static CharterId found(MockPlayer person) {
        MinecraftServer server = person.player().level().getServer();
        Charters.found(
                server, person.player().getUUID(), person.player().getName().getString() + " and Co");
        return Charters.charterOfOrThrow(server, person.player().getUUID())
                .orElseThrow()
                .id();
    }

    /** Ticks after it takes hold of one who stands still: time to let go of them, and to come back if it hears them. */
    private static final int STILL_TICKS = 200;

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
                    // One more under it would ask for more than this one charge; one in the zone above does not.
                    arena.personAbove("HushOver", -8, 0);
                    decoy[0] = arena.decoy(-10, 0, DOWN_TICKS);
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
                        String recoils = Component.translatable(
                                        "creature.deepcharter.hush_recoils",
                                        TUNING.nerve().recoilTicks() / 20)
                                .getString();
                        expect(
                                helper,
                                onActionBar(walker[0], recoils),
                                "the crew is told that it recoils, they read %s",
                                walker[0].actionBarMessages());
                        DrawSources.removeDecoy(arena.level(), decoy[0]);
                        arena.succeed();
                    }
                });
    }

    /**
     * A pod it holds is pinned and loses hull; a pilot who takes their hands off is let go, and a wreck is left be.
     * What a sonar burst has to say meanwhile (#928) goes to the chat, clear of the line that says how to get free.
     */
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
                    arena.board(pilot[0], pod[0]);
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
                        if (since == 40) {
                            pilot[0].send(new SonarBurstPayload());
                        }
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
                        String refused = translated("deepcharter.pod.sonar.not_navigator");
                        expect(
                                helper,
                                !onActionBar(pilot[0], refused)
                                        && pilot[0].chatMessages().stream()
                                                .anyMatch(
                                                        line -> line.getString().equals(refused)),
                                "the burst's answer goes to the chat while the pod is held, not over that line");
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
        MockPlayer[] above = {null};
        MockPlayer[] far = {null};
        CharterId[] charter = {null, null, null};
        HushArena.start(
                helper,
                6,
                arena -> {
                    person[0] = arena.person("HushVictor", 0, 6);
                    charter[0] = found(person[0]);
                    second[0] = arena.person("HushSecond", 0, -6);
                    charter[1] = found(second[0]);
                    above[0] = arena.personAbove("HushOther", 6, 0);
                    charter[2] = found(above[0]);
                    // In survival: one in creative is in no fight wherever they stand.
                    above[0].player().setGameMode(GameType.SURVIVAL);
                    above[0].player().setNoGravity(true);
                    above[0].player().setPermanentlyInvulnerable(true);
                    // In the Quiet, past its hearing.
                    far[0] = arena.person("HushFar", 100, 0);
                    far[0].player().setNoGravity(true);
                    far[0].player().setPermanentlyInvulnerable(true);
                    arena.wake();
                },
                arena -> {
                    MinecraftServer server = arena.level().getServer();
                    switch (arena.ticks()) {
                        case 5 -> {
                            expect(helper, !HushData.hasBeaten(server, charter[0]), "nobody has beaten it yet");
                            expect(
                                    helper,
                                    BossFightFlag.on(person[0].player()) && BossFightFlag.on(second[0].player()),
                                    "everyone in its hearing is in the fight (#2804)");
                            expect(helper, !BossFightFlag.on(far[0].player()), "who is out of its hearing is not");
                            expect(helper, !BossFightFlag.on(above[0].player()), "nor who is over its zone");
                            // Up through the roof, into the Spore Fields: a towed pod passes through blocks.
                            arena.badger().setPos(arena.above(0, 0));
                        }
                        case 10 -> {
                            expect(helper, HushData.hasBeaten(server, charter[0]), "the charter is done with it");
                            expect(
                                    helper,
                                    HushData.hasBeaten(server, charter[1]),
                                    "so is the other charter that was in the fight");
                            expect(helper, !PodGrowth.of(arena.badger()).awake(), "it sleeps again");
                            expect(
                                    helper,
                                    !BossFightFlag.on(person[0].player()) && !BossFightFlag.on(second[0].player()),
                                    "nobody is in a fight that is over");
                            expect(helper, told(person[0], "hush_over"), "the crew is told");
                            expect(
                                    helper,
                                    !HushData.hasBeaten(server, charter[2]) && !told(above[0], "hush_over"),
                                    "a crew up in the Spore Fields was in no fight");
                            expectSavedAsBeaten(helper, server, charter);
                            arena.badger().setPos(arena.at(0, 0));
                            PodGrowth.set(arena.badger(), new PodGrowth.State(3, false));
                        }
                        case 15 -> person[0].player().attack(arena.badger());
                        case 20 -> {
                            PodGrowth.State growth = PodGrowth.of(arena.badger());
                            expect(helper, growth.equals(new PodGrowth.State(2, false)), "it woke again: %s", growth);
                            expectNoThrowOnUnreadableData(helper, arena, person[0]);
                            arena.succeed();
                        }
                        default -> {}
                    }
                });
    }

    /** The record as it is written holds the first two charters and not the third once it is read again. */
    private static void expectSavedAsBeaten(GameTestHelper helper, MinecraftServer server, CharterId[] charter) {
        var written = HushData.CODEC
                .encodeStart(NbtOps.INSTANCE, server.getDataStorage().computeIfAbsent(HushData.TYPE))
                .getOrThrow();
        HushData read = HushData.CODEC.parse(NbtOps.INSTANCE, written).getOrThrow();
        WorldData.with(
                server,
                HushData.TYPE,
                read,
                () -> expect(
                        helper,
                        HushData.hasBeaten(server, charter[0])
                                && HushData.hasBeaten(server, charter[1])
                                && !HushData.hasBeaten(server, charter[2]),
                        "who has beaten it is lost by a save and a load: %s",
                        written));
    }

    /** A record this build cannot read stops neither the first cut nor the end of the fight. */
    private static void expectNoThrowOnUnreadableData(GameTestHelper helper, HushArena arena, MockPlayer cutter) {
        MinecraftServer server = arena.level().getServer();
        CharterId charter = Charters.charterOfOrThrow(server, cutter.player().getUUID())
                .orElseThrow()
                .id();
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put(
                "first cut",
                () -> expect(helper, !HushData.hasBeaten(server, charter), "a record nobody can read says no"));
        paths.put("the Badger leaves", () -> {
            arena.wake();
            arena.badger().setPos(arena.above(0, 0));
            PodEvents.AFTER_TICK.invoker().afterTick(arena.badger());
            expect(helper, !PodGrowth.of(arena.badger()).awake(), "the fight ends all the same");
            arena.badger().setPos(arena.at(0, 0));
        });
        UnreadableChecks.assertSavedDataNoThrow(helper, "the Hush", server, HushData.TYPE, paths);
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

    /** Where the operator's pod stands in the hall, clear of the Badger in its middle, and where its round goes. */
    private static final double GUNNER_DX = 9;

    private static final double ROUND_DX = -9;
    private static final double LANE_DZ = 10;

    /**
     * Seats {@code gunner} alone at the launcher of a Badger in {@code arena} and, once it rests, fires {@code round}
     * down the lane. Returns where the panel said it lands on the tick it fires, else empty.
     */
    private static Optional<Vec3> fireAcross(
            GameTestHelper helper, HushArena arena, MockPlayer gunner, PodEntity pod, Consumable round) {
        ServerPlayer operator = gunner.player();
        if (arena.ticks() == 10) {
            expect(
                    helper,
                    PodSeats.swap(pod, operator, PodSeat.OPERATOR) == PodSeats.Swap.TO_LAUNCHER,
                    "it takes the launcher");
        } else if (arena.ticks() == 12) {
            operator.lookAt(EntityAnchorArgument.Anchor.EYES, arena.at(ROUND_DX, LANE_DZ));
            ChargeLauncher.Aim aim = ChargeLauncher.aim(pod, operator, round);
            expect(helper, aim.refusal().isEmpty(), "the shot should be allowed: %s", aim);
            expect(helper, ChargeUse.use(operator, round).consumesAction(), "the %s should fire", round);
            return Optional.of(aim.at());
        }
        return Optional.empty();
    }

    /** A decoy fired from a pod draws the awake Hush to where it lands, off the pod whose shot it heard first. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFiredDecoyDrawsItAwayFromThePod(GameTestHelper helper) {
        MockPlayer[] gunner = {null};
        PodEntity[] pod = {null};
        Vec3[] mark = {null};
        HushArena.start(
                helper,
                HushArena.EXTRA_HALL,
                arena -> {
                    pod[0] = arena.pod(PodRegistry.BADGER, GUNNER_DX, LANE_DZ);
                    gunner[0] = arena.person("HushGunner", GUNNER_DX, LANE_DZ);
                    arena.board(gunner[0], pod[0]);
                    arena.wake();
                },
                arena -> {
                    fireAcross(helper, arena, gunner[0], pod[0], Consumable.THROWN_DECOY)
                            .ifPresent(at -> mark[0] = at);
                    if (mark[0] != null && arena.isOver(mark[0], 1.5) && arena.tipOverFloor() < 3) {
                        DrawSources.removeDecoy(arena.level(), mark[0]);
                        arena.succeed();
                    }
                    expect(
                            helper,
                            arena.ticks() < DOWN_TICKS,
                            "it should come to the decoy, it is at %s",
                            arena.lobe());
                });
    }

    /** A shot from the launcher is a report: the skin over the muzzle ripples, whatever was fired. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aShotFromTheLauncherRipplesTheSkin(GameTestHelper helper) {
        MockPlayer[] gunner = {null};
        PodEntity[] pod = {null};
        HushArena.start(
                helper,
                HushArena.EXTRA_HALL,
                arena -> {
                    pod[0] = arena.pod(PodRegistry.BADGER, GUNNER_DX, LANE_DZ);
                    gunner[0] = arena.person("HushShot", GUNNER_DX, LANE_DZ);
                    gunner[0].announceChannel(HushRipplePayload.TYPE);
                    arena.board(gunner[0], pod[0]);
                },
                arena -> {
                    fireAcross(helper, arena, gunner[0], pod[0], Consumable.THROWN_FLARE);
                    Vec3 at = arena.at(GUNNER_DX, LANE_DZ);
                    boolean rippled = gunner[0].payloadsOf(HushRipplePayload.class).stream()
                            .anyMatch(ripple -> Math.hypot(ripple.x() - at.x, ripple.z() - at.z) < 4);
                    if (rippled) {
                        expect(helper, arena.ticks() >= 12, "nothing ripples it before the shot");
                        arena.succeed();
                    }
                    expect(helper, arena.ticks() < 100, "the shot should ripple the skin");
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
                        arena.board(four.get(i), pod);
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

    /** The mean processor microseconds of the listeners of the wreck's tick, over enough of them to be steady. */
    private static double microsATick(HushArena arena) {
        for (int i = 0; i < COST_ROUNDS; i++) {
            PodEvents.AFTER_TICK.invoker().afterTick(arena.badger());
        }
        long spent = ProcessorTime.nanos(() -> {
            for (int i = 0; i < COST_ROUNDS; i++) {
                PodEvents.AFTER_TICK.invoker().afterTick(arena.badger());
            }
        });
        return spent / 1000.0 / COST_ROUNDS;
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
                    arena.board(pilot[0], pod[0]);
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

    /**
     * The person's own client moves them, with the velocity the server sends it. A crush must send no shove: the slide
     * counts as footsteps, so the Hush hears one who presses no key, and can take them again (#2693).
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void itDoesNotPushTheHeldAboutOnTheirOwnClient(GameTestHelper helper) {
        int[] read = {-1};
        Vec3[] velocity = {Vec3.ZERO};
        Vec3[] place = {Vec3.ZERO};
        boolean[] free = {false};
        whenHeld(helper, HushArena.EXTRA_HALL, "HushStander", (arena, walker, since) -> {
            ServerPlayer person = walker.player();
            List<Object> sent = walker.sequence();
            if (since == 1) {
                // Under the middle of the tip, where one shove does not throw them out of its reach.
                person.setPos(arena.lobe().x(), person.getY(), arena.lobe().z());
                place[0] = person.position();
                read[0] = sent.size();
            }
            for (Object packet : sent.subList(read[0], sent.size())) {
                if (packet instanceof ClientboundSetEntityMotionPacket motion && motion.id() == person.getId()) {
                    velocity[0] = motion.movement();
                }
            }
            read[0] = sent.size();
            // What the client of one who presses no key does with a velocity: move, then drag and gravity. The server's
            // own velocity is put back, as a move would clear its rise and the client would get no hop.
            boolean stood = person.onGround();
            Vec3 servers = person.getDeltaMovement();
            person.move(MoverType.SELF, velocity[0]);
            person.setDeltaMovement(servers);
            double drag = stood ? 0.546 : 0.91;
            double rise = person.onGround() ? 0 : velocity[0].y;
            velocity[0] = new Vec3(velocity[0].x * drag, (rise - 0.08) * 0.98, velocity[0].z * drag);
            expect(
                    helper,
                    person.position().distanceTo(place[0]) < 0.05,
                    "a crush should not move them from %s, they are at %s",
                    place[0],
                    person.position());
            boolean held = Hush.isHeld(person);
            expect(helper, !(free[0] && held), "it took them again, though they pressed nothing");
            free[0] |= !held;
            if (since == STILL_TICKS) {
                expect(helper, free[0], "one who stands still should be let go");
                expect(
                        helper,
                        person.getHealth() > person.getMaxHealth() * 0.6f,
                        "standing still costs little, %.1f of health is left",
                        person.getHealth());
                arena.succeed();
            }
        });
    }

    /** Ticks each long hold of {@link #everyCrushBringsTheLineBack} is counted over: over a dozen crushes. */
    private static final int LONG_HOLD_TICKS = 300;

    /**
     * Over one long hold of a person and one of a pod, each crush says again how to get free, with its creak, and from
     * a grip to its release the action bar is never empty (#2701). For a person in a breached suit it is one line with
     * the breach. It waits for the suit's last warning and the decoy's line. A strand's line is read by who is not
     * held. These share a hall with one turn left.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void everyCrushBringsTheLineBack(GameTestHelper helper) {
        LongHolds holds = new LongHolds(helper);
        whenHeld(helper, HushArena.EXTRA_HALL, "HushCounted", holds::tick);
    }

    /** The parts of {@link #everyCrushBringsTheLineBack}, in order. */
    private enum Step {
        HOLD,
        BREACHED,
        LOW,
        DECOY,
        STRAND_BEFORE_GRIP,
        RED_BEFORE_GRIP,
        STRAND_AT_GRIP,
        STRAND_AFTER_GRIP,
        POD
    }

    /** The run of {@link #everyCrushBringsTheLineBack}: the part it is in, and what that part has seen. */
    private static final class LongHolds {
        private final GameTestHelper helper;
        private final Held onFoot = new Held("hush_holds");
        private final Held inPod = new Held("hush_holds_pod");
        private Step step = Step.HOLD;
        /** The tick of the hold at which this part began; in the pod's, at which it was taken once it has been. */
        private int began;

        private int lastCrush;
        private int linesBeforeBreach;
        private int breachedRead;
        /** What the suit drains a second here. */
        private float drain;
        /** The line of this part that a crush must not cover, once it is up. */
        private @Nullable Covering covering;

        private @Nullable PodEntity pod;
        private @Nullable MockPlayer pilot;
        /** One in the fight whom it never holds: a creative player who stands still. */
        private @Nullable MockPlayer onlooker;

        /** How many action bar lines the one held has read, and the tick the last of them came. */
        private int barRead;

        private int barAt;
        /** The strand lines the held and the onlooker had read before the cut that is being looked at. */
        private int strandsRead;

        private int onlookerStrands;

        private LongHolds(GameTestHelper helper) {
            this.helper = helper;
        }

        private void tick(HushArena arena, MockPlayer person, int since) {
            if (onlooker == null) {
                onlooker = arena.person("HushOnlooker", -10, 0);
                onlooker.player().setGameMode(GameType.CREATIVE);
            }
            onlooker.readSent();
            switch (step) {
                case HOLD -> longHold(person, since, strain(arena, person, since));
                case BREACHED -> {
                    // Crushed or not, the person is walked on and healed.
                    strain(arena, person, since);
                    breachedSuit(person, since);
                }
                case LOW -> redWarning(arena, person, since, strain(arena, person, since));
                case DECOY -> decoyLine(arena, person, since, strain(arena, person, since));
                case STRAND_BEFORE_GRIP, RED_BEFORE_GRIP, STRAND_AT_GRIP, STRAND_AFTER_GRIP ->
                    saidAroundGrip(arena, person, since);
                case POD -> podHold(arena, since);
            }
            if (step != Step.POD) {
                neverEmpty(person, since);
            } else if (inPod.hasBegun()) {
                neverEmpty(Objects.requireNonNull(pilot, "it is held with them in it"), since);
            }
        }

        /** From a grip to its release, whatever covers the hold's line: a line stays on the bar for 60 ticks. */
        private void neverEmpty(MockPlayer held, int since) {
            int read = held.actionBarMessages().size();
            if (read != barRead) {
                barRead = read;
                barAt = since;
            }
            expect(helper, since - barAt < 60, "%s: the bar is empty, its last line came at %d", step, barAt);
        }

        /** Walks the held person on, who is never silent: whether a crush has hurt them since the last tick. */
        private boolean strain(HushArena arena, MockPlayer person, int since) {
            person.readSent();
            ServerPlayer body = person.player();
            arena.pace(body, 8, 0);
            boolean crushed = body.getHealth() < body.getMaxHealth();
            body.setHealth(body.getMaxHealth());
            expect(helper, Hush.isHeld(body), "the hold lasts, %d ticks in, at %s", since, step);
            // A part that is not about the suit keeps it full, so none of its warnings covers the hold's line.
            if (step != Step.BREACHED && step != Step.LOW) {
                breathe(body, SuitTuning.DEFAULT.capacities().getFirst(), 0f, SuitState.Mode.EXPOSED);
            }
            return crushed;
        }

        private void next(Step following, int since) {
            step = following;
            began = since;
            covering = null;
        }

        private void longHold(MockPlayer person, int since, boolean crushed) {
            onFoot.expectLineWith(helper, step, person, crushed, since);
            if (crushed) {
                lastCrush = since;
            }
            if (since == LONG_HOLD_TICKS) {
                expect(helper, onFoot.crushes >= 12, "%d crushes in a long hold", onFoot.crushes);
                breathe(person.player(), 0f, 0f, SuitState.Mode.BREACHED);
                linesBeforeBreach = onFoot.lines(person);
                next(Step.BREACHED, since);
            }
        }

        private void breachedSuit(MockPlayer person, int since) {
            int both = timesRead(person, translated("creature.deepcharter.hush_holds_breached"));
            // Crushes keep their beat from the grip, so the ticks they fall on are known.
            if ((since - lastCrush) % HushTuning.DEFAULT.hold().crushTicks() == 0) {
                expect(helper, both > breachedRead, "a crush in a breached suit says how to get free");
            }
            breachedRead = both;
            expect(helper, onFoot.lines(person) == linesBeforeBreach, "the breach is not dropped from the line");
            if (since == began + 100) {
                breathe(person.player(), 100f, 0f, SuitState.Mode.EXPOSED);
                next(Step.LOW, since);
            }
        }

        private void redWarning(HushArena arena, MockPlayer person, int since, boolean crushed) {
            String critical = translated("message.deepcharter.suit.critical", (int) SuitTuning.DEFAULT.urgentSeconds());
            if (since == began + 40) {
                // Half a second over the red mark, at the rate this hall drains it.
                drain = Versioned.orThrow(person.player(), SuitRegistry.SUIT).rate();
                expect(helper, drain > 0f, "the suit drains here");
                float left = SuitTuning.DEFAULT.urgentSeconds() + 0.5f;
                breathe(person.player(), drain * left, drain, SuitState.Mode.EXPOSED);
            } else if (since > began + 40 && covering == null) {
                if (onActionBar(person, critical)) {
                    covering = new Covering(critical, since, 40, 90, 1);
                }
                expect(helper, since < began + 80, "the red line comes");
            } else if (covering != null && covering.isOver(helper, step, person, since, crushed, onFoot.line)) {
                // One who is not held cuts a strand and reads the count; the held cutter then parts the last.
                cutStrand(arena, watcher());
                PodGrowth.set(arena.badger(), new PodGrowth.State(1, true));
                person.player().attack(arena.badger());
                arena.decoy(8, 0, DOWN_TICKS);
                next(Step.DECOY, since);
            }
        }

        /** Cuts the last blow of the last strand but one. */
        private static void cutStrand(HushArena arena, MockPlayer cutter) {
            int cuts = HushTuning.DEFAULT.growth().cutsEach() + 1;
            PodGrowth.set(arena.badger(), new PodGrowth.State(cuts, true));
            cutter.player().attack(arena.badger());
        }

        private static String oneStrandLeft() {
            return translated("creature.deepcharter.hush_strand", 1);
        }

        private void decoyLine(HushArena arena, MockPlayer person, int since, boolean crushed) {
            if (since == began + 2) {
                String free = translated("creature.deepcharter.hush_free");
                expect(
                        helper,
                        person.chatMessages().stream()
                                .anyMatch(m -> m.getString().equals(free)),
                        "the last strand's line is in chat, the held cutter reads %s",
                        person.chatMessages());
                expect(helper, !onActionBar(person, free), "and not on the action bar, which keeps the way out");
                expect(
                        helper,
                        watcher().chatMessages().stream()
                                .anyMatch(m -> m.getString().equals(free)),
                        "one who is not held has it in chat too, they read %s",
                        watcher().chatMessages());
                expect(
                        helper,
                        lastRead(watcher()).equals(free),
                        "and on the action bar, over the strand count: %s",
                        lastRead(watcher()));
            }
            if (covering == null) {
                if (told(person, "hush_smothers")) {
                    covering = new Covering(translated("creature.deepcharter.hush_smothers"), since, 40, 100, 1);
                }
                expect(helper, since < began + 400, "it should smother the decoy");
            } else if (covering.isOver(helper, step, person, since, crushed, onFoot.line)) {
                stepOut(arena, person);
                next(Step.STRAND_BEFORE_GRIP, since);
            }
        }

        /** Out of its reach for one tick, so that it takes hold again. */
        private static void stepOut(HushArena arena, MockPlayer person) {
            Vec3 at = person.player().position();
            person.player().setPos(arena.lobe().x() - 5, at.y, arena.lobe().z());
        }

        /**
         * A new grip, with a strand that parts in the tick before it, in its tick or after it, or with the red line
         * said just before it: for its first 40 ticks the held read the way out.
         */
        private void saidAroundGrip(HushArena arena, MockPlayer person, int since) {
            person.readSent();
            ServerPlayer body = person.player();
            arena.pace(body, 8, 0);
            boolean crushed = body.getHealth() < body.getMaxHealth();
            body.setHealth(body.getMaxHealth());
            float full = SuitTuning.DEFAULT.capacities().getFirst();
            if (since == began + 1) {
                expect(helper, !Hush.isHeld(body), "a step out of its reach frees them");
                onFoot.rejoin(person);
                breathe(body, full, 0f, SuitState.Mode.EXPOSED);
                if (step == Step.STRAND_BEFORE_GRIP) {
                    cutStrand(arena, person);
                } else if (step == Step.RED_BEFORE_GRIP) {
                    // As the suit leaves it once the red line has been said.
                    float left = SuitTuning.DEFAULT.urgentSeconds() - 0.5f;
                    breathe(body, drain * left, drain, SuitState.Mode.EXPOSED);
                }
                return;
            }
            expect(helper, Hush.isHeld(body), "the hold lasts, %d ticks in, at %s", since, step);
            if (since == began + 2) {
                onFoot.expectGripLine(helper, step, person, since);
                strandsRead = timesRead(person, oneStrandLeft());
            } else {
                onFoot.expectLineWith(helper, step, person, crushed, since);
            }
            if (since <= began + 42) {
                expect(helper, lastRead(person).equals(onFoot.line), "%s: read over it: %s", step, lastRead(person));
            }
            if ((step == Step.STRAND_AT_GRIP && since == began + 2)
                    || (step == Step.STRAND_AFTER_GRIP && since == began + 10)) {
                onlookerStrands = timesRead(watcher(), oneStrandLeft());
                cutStrand(arena, person);
            }
            if (since == began + 45) {
                if (step == Step.STRAND_AT_GRIP || step == Step.STRAND_AFTER_GRIP) {
                    expectStrandReadByTheFreeOnly(person);
                }
                breathe(body, full, 0f, SuitState.Mode.EXPOSED);
                if (step != Step.STRAND_AFTER_GRIP) {
                    stepOut(arena, person);
                    next(Step.values()[step.ordinal() + 1], since);
                    return;
                }
                person.leave();
                barRead = 0;
                pod = arena.pod(PodRegistry.POD, 9, 0);
                pilot = arena.person("HushCrew", 9, 3);
                arena.board(pilot, pod);
                next(Step.POD, since);
            }
        }

        private MockPlayer watcher() {
            return Objects.requireNonNull(onlooker, "joins on the first tick");
        }

        private void expectStrandReadByTheFreeOnly(MockPlayer held) {
            expect(
                    helper,
                    timesRead(held, oneStrandLeft()) == strandsRead,
                    "%s: the held are not sent the strand's line",
                    step);
            expect(
                    helper,
                    timesRead(watcher(), oneStrandLeft()) == onlookerStrands + 1,
                    "%s: one who is not held reads it",
                    step);
        }

        private void podHold(HushArena arena, int since) {
            PodEntity held = Objects.requireNonNull(pod, "put there as the decoy's part ends");
            MockPlayer crew = Objects.requireNonNull(pilot, "put there as the decoy's part ends");
            crew.readSent();
            // It turns on the spot, so it is heard and stays where the tip is.
            crew.setInput(since / 40 % 2 == 0 ? LEFT : RIGHT);
            boolean crushed = held.hull() < held.maxHull();
            held.setHull(held.maxHull());
            if (!inPod.hasBegun()) {
                if (Hush.isHeld(held)) {
                    inPod.expectGripLine(helper, step, crew, since);
                    began = since;
                }
                expect(helper, since < began + DOWN_TICKS, "it should hold the pod, it is at %s", arena.lobe());
                return;
            }
            if (since == began + LONG_HOLD_TICKS + 2) {
                // A strand that another cut as the crew was held.
                expectStrandReadByTheFreeOnly(crew);
                arena.succeed();
                return;
            }
            if (since > began + LONG_HOLD_TICKS) {
                return;
            }
            expect(helper, Hush.isHeld(held), "a pod that strains stays held");
            inPod.expectLineWith(helper, step, crew, crushed, since);
            if (since == began + LONG_HOLD_TICKS) {
                expect(helper, inPod.crushes >= 12, "%d crushes in a long hold", inPod.crushes);
                strandsRead = 0;
                onlookerStrands = timesRead(watcher(), oneStrandLeft());
                cutStrand(arena, watcher());
            }
        }
    }

    /** What one who is held has been told and has heard of one hold. */
    private static final class Held {
        private final String line;
        private int seen;
        private int crushes;
        private int lastLineAt;

        private Held(String key) {
            line = translated("creature.deepcharter." + key);
        }

        private boolean hasBegun() {
            return seen > 0;
        }

        private int lines(MockPlayer person) {
            return timesRead(person, line);
        }

        /** Counts no line said before now. */
        private void rejoin(MockPlayer person) {
            seen = lines(person);
        }

        /** The tick a grip closes, which says how to get free. */
        private void expectGripLine(GameTestHelper helper, Step step, MockPlayer person, int since) {
            int lines = lines(person);
            expect(helper, lines - seen == 1, "%s: the grip says how to get free: %d new lines", step, lines - seen);
            seen = lines;
            lastLineAt = since;
        }

        /**
         * A tick of a grip in which nothing else is said: a line and a creak come with each crush only, and the next
         * line comes before the last one starts to fade. The first call of all is the grip's.
         */
        private void expectLineWith(GameTestHelper helper, Step step, MockPlayer person, boolean crushed, int since) {
            if (seen == 0) {
                expectGripLine(helper, step, person, since);
            } else {
                int lines = lines(person);
                expect(
                        helper,
                        lines - seen == (crushed ? 1 : 0),
                        "%s: crushed %s: %d new lines",
                        step,
                        crushed,
                        lines - seen);
                if (lines > seen) {
                    lastLineAt = since;
                }
                seen = lines;
                expect(helper, since - lastLineAt <= 40, "%s: %d ticks with no new line", step, since - lastLineAt);
            }
            crushes += crushed ? 1 : 0;
            long creaks = person.soundsInTheWorld().stream()
                    .filter(id -> id.equals(DeepSound.CREATURE_HUSH_HOLD.event().location())
                            || id.equals(DeepSound.CREATURE_HUSH_TIGHTEN.event().location()))
                    .count();
            // The grip's creak counts for the first crush, which falls within it.
            expect(helper, creaks >= crushes, "%s: %d creaks for %d crushes", step, creaks, crushes);
        }
    }

    /**
     * A line that a crush must not cover, up from tick {@code upAt}: it is read for {@code readFor} ticks, and the way
     * out is back {@code backAt} ticks after it went up, after {@code fewestCrushes} crushes or more.
     */
    private static final class Covering {
        private final String line;
        private final int upAt;
        private final int readFor;
        private final int backAt;
        private final int fewestCrushes;
        private int crushes;

        private Covering(String line, int upAt, int readFor, int backAt, int fewestCrushes) {
            this.line = line;
            this.upAt = upAt;
            this.readFor = readFor;
            this.backAt = backAt;
            this.fewestCrushes = fewestCrushes;
        }

        /** Checks this tick, and says whether the way out is back and the part is over. */
        private boolean isOver(
                GameTestHelper helper, Step step, MockPlayer person, int since, boolean crushed, String wayOut) {
            int up = since - upAt;
            if (up > 0 && up < readFor) {
                crushes += crushed ? 1 : 0;
                expect(helper, lastRead(person).equals(line), "%s: read over it: %s", step, lastRead(person));
            } else if (up == backAt) {
                expect(helper, crushes >= fewestCrushes, "%s: %d crushes while %s was up", step, crushes, line);
                expect(helper, lastRead(person).equals(wayOut), "%s: then the way out: %s", step, lastRead(person));
                return true;
            }
            return false;
        }
    }

    private static String translated(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    private static int timesRead(MockPlayer person, String line) {
        return (int) person.actionBarMessages().stream()
                .filter(message -> message.getString().equals(line))
                .count();
    }

    private static String lastRead(MockPlayer person) {
        return person.actionBarMessages().getLast().getString();
    }

    private static void breathe(ServerPlayer person, float reserve, float rate, SuitState.Mode mode) {
        person.setAttached(SuitRegistry.SUIT, Versioned.of(new SuitState(reserve, true, mode, rate, 0)));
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
                arena.decoy(-10, 0, DOWN_TICKS);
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
                    arena.decoy(-9, 1, DOWN_TICKS);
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

    /** A decoy it has lain on for its time goes silent, those under it are told, and it goes up again. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itSmothersTheDecoyItLiesOn(GameTestHelper helper) {
        MockPlayer[] watcher = {null};
        int[] onAt = {-1};
        HushArena.start(
                helper,
                18,
                arena -> {
                    watcher[0] = arena.person("HushWatcher", 10, 0);
                    arena.decoy(-9, 0, 3 * DOWN_TICKS);
                    arena.wake();
                },
                arena -> {
                    boolean sounds = DrawSources.isSounding(arena.level(), arena.at(-9, 0));
                    if (onAt[0] < 0) {
                        expect(helper, sounds, "a decoy it does not lie on sounds on");
                        if (arena.isOver(arena.at(-9, 0), 1) && arena.tipOverFloor() < 0.5) {
                            onAt[0] = arena.ticks();
                        }
                        expect(helper, arena.ticks() < DOWN_TICKS, "it should reach the decoy: %s", arena.lobe());
                        return;
                    }
                    int since = arena.ticks() - onAt[0];
                    if (since < TUNING.smotherTicks() - 30) {
                        expect(helper, sounds, "it was silent after %d ticks", since);
                    } else if (since == TUNING.smotherTicks() + 5) {
                        expect(helper, !sounds, "it should be silent after %d ticks", since);
                        expect(helper, told(watcher[0], "hush_smothers"), "the crew is told");
                    } else if (since > TUNING.smotherTicks() + TUNING.patienceTicks() + 60) {
                        expect(helper, arena.tipOverFloor() > 3, "it goes up, its tip is at %s", arena.tipOverFloor());
                        arena.succeed();
                    }
                });
    }

    /** A charge far from its body does not strike it: it calls it there, before a decoy. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aChargeFarOffCallsIt(GameTestHelper helper) {
        MockPlayer[] watcher = {null};
        HushArena.start(
                helper,
                19,
                arena -> {
                    watcher[0] = arena.person("HushCaller", 0, 6);
                    arena.decoy(-9, 0, DOWN_TICKS);
                    arena.wake();
                },
                arena -> {
                    if (arena.ticks() == 5) {
                        blast(arena, arena.at(10, 0));
                    } else if (arena.ticks() == 60) {
                        expect(helper, arena.lobe().depth() > 0, "it should come down: %s", arena.lobe());
                        expect(
                                helper,
                                arena.lobe().x() > arena.at(3, 0).x,
                                "it should go to the blast, not the decoy: %s from %s",
                                arena.lobe(),
                                arena.at(0, 0));
                        expect(helper, !told(watcher[0], "hush_recoils"), "a blast that far off does not hurt it");
                        arena.succeed();
                    }
                });
    }

    /** A charge that goes off at {@code at}, without the rock it would break. */
    private static void blast(HushArena arena, Vec3 at) {
        PodCharge.BLASTED.invoker().onBlasted(arena.level(), new AABB(at, at).inflate(1), false);
    }

    /** The charter whose pod tows the Badger out is done with it, though the tower was out of the Quiet first. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theTowersCharterHasBeatenIt(GameTestHelper helper) {
        PodEntity[] tower = {null};
        MockPlayer[] pilot = {null};
        CharterId[] charter = {null};
        HushArena.start(
                helper,
                20,
                arena -> {
                    MockPlayer founder = arena.personAbove("HushFounder", 9, 0);
                    charter[0] = found(founder);
                    tower[0] = arena.pod(PodRegistry.POD, 0, 4);
                    // Someone of no charter at the keys: it is the pod's owner who is marked, wherever they are.
                    pilot[0] = arena.person("HushTower", 4, 4);
                    arena.board(pilot[0], tower[0]);
                    PodComponents.register(tower[0], charter[0]);
                    arena.wake();
                    PodTowing.attach(tower[0], arena.badger());
                },
                arena -> {
                    if (arena.ticks() == 5) {
                        tower[0].setPos(arena.above(0, 0).add(0, 6, 0));
                        arena.badger().setPos(arena.above(0, 0));
                    } else if (arena.ticks() == 10) {
                        expect(
                                helper,
                                HushData.hasBeaten(arena.level().getServer(), charter[0]),
                                "the tower's charter is done with it");
                        expect(helper, told(pilot[0], "hush_over"), "the tower's pilot is told");
                        arena.succeed();
                    }
                });
    }

    /** With three pods and two on foot one charge only makes it flinch, and it says how many more it takes. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itFlinchesFromOneChargeUnderACrew(GameTestHelper helper) {
        List<MockPlayer> crew = new ArrayList<>();
        int[] struckAt = {-1};
        HushArena.start(
                helper,
                21,
                arena -> {
                    for (int i = 0; i < 5; i++) {
                        crew.add(arena.person("HushCrew" + i, 10, -6 + 3 * i));
                    }
                    for (int i = 0; i < 3; i++) {
                        PodEntity pod = arena.pod(PodRegistry.POD, -2 + 6 * i, 10);
                        arena.board(crew.get(i), pod);
                    }
                    arena.decoy(-9, 0, DOWN_TICKS);
                    arena.wake();
                },
                arena -> {
                    if (struckAt[0] < 0) {
                        if (arena.isOver(arena.at(-9, 0), 1) && arena.tipOverFloor() < 1) {
                            blast(arena, arena.at(-9, 0));
                            struckAt[0] = arena.ticks();
                        }
                        expect(helper, arena.ticks() < DOWN_TICKS, "it should be on the decoy: %s", arena.lobe());
                        return;
                    }
                    // Of a nerve of 2.25 for three pods and two on foot, 1.25 is left.
                    if (arena.ticks() - struckAt[0] == 5) {
                        String flinches = Component.translatable("creature.deepcharter.hush_flinches", 2)
                                .getString();
                        for (MockPlayer person : crew) {
                            expect(
                                    helper,
                                    person.actionBarMessages().stream()
                                            .anyMatch(m -> m.getString().equals(flinches)),
                                    "everyone is told that it flinches and how many more, one read %s",
                                    person.actionBarMessages());
                        }
                        expect(
                                helper,
                                arena.tipOverFloor() > 3,
                                "it pulls back, its tip is at %s",
                                arena.tipOverFloor());
                        arena.succeed();
                    }
                });
    }

    /** A sonar ping and a block broken by hand are noises like any other: it comes down on who made them. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itHearsAPingAndABlockBrokenByHand(GameTestHelper helper) {
        MockPlayer[] digger = {null};
        PodEntity[] pod = {null};
        double[] depth = {0};
        HushArena.start(
                helper,
                22,
                arena -> {
                    digger[0] = arena.person("HushDigger", 9, 0);
                    pod[0] = arena.pod(PodRegistry.PROSPECTOR, -9, 0);
                    arena.level().setBlockAndUpdate(arena.floor().offset(10, 0, 0), Blocks.DIRT.defaultBlockState());
                    arena.wake();
                },
                arena -> {
                    switch (arena.ticks()) {
                        case 100 -> {
                            expect(helper, arena.lobe().depth() == 0, "nothing sounds yet: %s", arena.lobe());
                            BlockPos block = arena.floor().offset(10, 0, 0);
                            // Dirt: no hand breaks rock down here.
                            boolean broken = digger[0].player().gameMode.destroyBlock(block);
                            expect(helper, broken, "the digger breaks the dirt");
                        }
                        case 130 -> {
                            depth[0] = arena.lobe().depth();
                            expect(
                                    helper,
                                    depth[0] > 0 && arena.lobe().x() > arena.at(1, 0).x,
                                    "it should come for the digger: %s from %s",
                                    arena.lobe(),
                                    arena.at(0, 0));
                            PodSonar.Result result = PodSonar.ping(pod[0]);
                            expect(helper, result == PodSonar.Result.PINGED, "the pod should ping: %s", result);
                        }
                        case 170 -> {
                            expect(
                                    helper,
                                    arena.lobe().depth() > depth[0]
                                            && arena.lobe().x() < arena.at(-3, 0).x,
                                    "it should go to the ping: %s from %s",
                                    arena.lobe(),
                                    arena.at(0, 0));
                            arena.succeed();
                        }
                        default -> {}
                    }
                });
    }

    /** A step out of its reach and back buys no new grace: who does so again and again is crushed all the same. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aSlippedGripGoesOnFromWhereItWas(GameTestHelper helper) {
        int stretch = TUNING.hold().graceTicks() * 2 / 3;
        int[] slips = {0};
        int[] heldFor = {0};
        int[] freeFor = {0};
        boolean[] out = {false};
        whenHeld(helper, 23, "HushSlipper", (arena, walker, since) -> {
            var person = walker.player();
            boolean held = Hush.isHeld(person);
            slips[0] += heldFor[0] > 0 && !held ? 1 : 0;
            heldFor[0] = held ? heldFor[0] + 1 : 0;
            freeFor[0] = held ? 0 : freeFor[0] + 1;
            // Out of its reach before the grace is over, and back as soon as it has slipped.
            out[0] = held ? heldFor[0] >= stretch : out[0] && freeFor[0] < 3;
            arena.pace(person, 8, out[0] ? 6 : 0);
            expect(
                    helper,
                    heldFor[0] < TUNING.hold().graceTicks(),
                    "no single hold may last the grace, this one is %d ticks",
                    heldFor[0]);
            if (heldFor[0] >= 3) {
                expect(
                        helper,
                        person.getAttributeValue(Attributes.MOVEMENT_SPEED) < 0.05f
                                && !person.hasEffect(OreRegistry.OVERBURDENED),
                        "the held are slow, %s, and are not told that it is a load",
                        person.getAttributeValue(Attributes.MOVEMENT_SPEED));
            }
            if (person.getHealth() < person.getMaxHealth()) {
                expect(helper, slips[0] > 0, "it should have slipped off them before it hurt");
                arena.succeed();
            }
            expect(helper, since < 300, "after %d slips they are still unhurt", slips[0]);
        });
    }

    /** One who has left the level is not held there, from that moment: the Badger may never tick again. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itHoldsNobodyInAnotherLevel(GameTestHelper helper) {
        whenHeld(helper, 24, "HushTraveller", (arena, walker, since) -> {
            if (since == 1) {
                expect(helper, Hush.isHeld(walker.player()), "they are held until they go");
                walker.teleportTo(helper.getLevel(), Vec3.atCenterOf(helper.absolutePos(BlockPos.ZERO)), 0f, 0f);
                expect(helper, !Hush.isHeld(walker.player()), "it holds them still, from another level");
                arena.succeed();
            }
        });
    }

    /** With two who cut, two who walk and are held, no sound of it is played over itself. */
    @GameTest(maxTicks = MAX_TICKS)
    public void noSoundOfItIsPlayedOverItself(GameTestHelper helper) {
        List<MockPlayer> crew = new ArrayList<>();
        int[] read = {0};
        Map<Identifier, Integer> times = new HashMap<>();
        Map<Identifier, Integer> over = new HashMap<>();
        Map<Identifier, Float> volume = new HashMap<>();
        HushArena.start(
                helper,
                25,
                arena -> {
                    crew.add(arena.person("HushEarOne", 0, 4));
                    crew.add(arena.person("HushEarTwo", 0, -4));
                    crew.add(arena.person("HushEarThree", 7, 0));
                    crew.add(arena.person("HushEarFour", 7, 0));
                },
                arena -> {
                    crew.get(0).player().attack(arena.badger());
                    if (arena.ticks() > 7) {
                        crew.get(1).player().attack(arena.badger());
                    }
                    arena.pace(crew.get(2).player(), 7, 0);
                    arena.pace(crew.get(3).player(), 7, 0);
                    crew.forEach(person -> person.player().setHealth(20));
                    List<MockPlayer.PlacedSound> heard = crew.getFirst().soundsHeardAtPlaces();
                    for (; read[0] < heard.size(); read[0]++) {
                        MockPlayer.PlacedSound sound = heard.get(read[0]);
                        Integer lasts = SOUND_TICKS.get(sound.id().getPath());
                        // The next hall's skin is not this one's.
                        if (lasts == null || Math.abs(sound.at().z - arena.at(0, 0).z) > HushArena.APART / 2.0) {
                            continue;
                        }
                        expect(
                                helper,
                                arena.ticks() >= over.getOrDefault(sound.id(), 0)
                                        || sound.volume() > volume.getOrDefault(sound.id(), 0f),
                                "%s plays over itself at tick %d, the last is over at %s",
                                sound.id(),
                                arena.ticks(),
                                over.get(sound.id()));
                        times.merge(sound.id(), 1, Integer::sum);
                        // A tick less: the packet may be read a tick later than the last one was.
                        over.put(sound.id(), arena.ticks() + (int) Math.ceil(lasts / sound.pitch()) - 1);
                        volume.put(sound.id(), sound.volume());
                    }
                    if (arena.ticks() == 600) {
                        for (String name : List.of("strand", "ripple", "lower", "hold")) {
                            expect(
                                    helper,
                                    times.keySet().stream()
                                            .anyMatch(id -> id.getPath().equals("creature.hush_" + name)),
                                    "the fight should have played hush_%s, it played %s",
                                    name,
                                    times);
                        }
                        arena.succeed();
                    }
                });
    }

    /** A thrown decoy that the Hush has silenced is gone: it rings no more. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aSilencedDecoyRingsNoMore(GameTestHelper helper) {
        MockPlayer[] thrower = {null};
        int[] silencedAt = {-1};
        HushArena.start(helper, 26, arena -> thrower[0] = arena.person("HushThrower", 0, 8), arena -> {
            // The player's own throw, that lands and sounds.
            if (arena.ticks() == 2) {
                var refused =
                        ThrownKit.throwFrom(thrower[0].player(), Consumable.THROWN_DECOY, ThrownKitTuning.DEFAULT);
                expect(helper, refused.isEmpty(), "the decoy was not thrown: %s", refused);
            }
            AABB hall = new AABB(arena.at(0, 0), arena.at(0, 0)).inflate(HushArena.HALF);
            List<ThrownKitEntity> decoys = arena.level().getEntitiesOfClass(ThrownKitEntity.class, hall);
            if (silencedAt[0] < 0) {
                for (Vec3 sounding : DrawSources.sounding(arena.level())) {
                    if (hall.contains(sounding)) {
                        expect(helper, decoys.size() == 1, "one decoy sounds, %s are there", decoys.size());
                        DrawSources.removeDecoy(arena.level(), sounding);
                        silencedAt[0] = arena.ticks();
                    }
                }
                expect(helper, arena.ticks() < 200, "the decoy should land and sound");
            } else if (arena.ticks() - silencedAt[0] == 3) {
                expect(helper, decoys.isEmpty(), "a silenced decoy is still there: %s", decoys);
                arena.succeed();
            }
        });
    }

    /** What is loud and over at once ripples the skin: a bolt, a crash, a gas pocket, a stick set off from the seat. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itHearsBoltsCrashesGasAndDynamiteFromTheSeat(GameTestHelper helper) {
        MockPlayer[] shooter = {null};
        MockPlayer[] pilot = {null};
        PodEntity[] pod = {null};
        PodEntity[] launcher = {null};
        MockPlayer[] operator = {null};
        HushArena.start(
                helper,
                27,
                arena -> {
                    shooter[0] = arena.person("HushShooter", 9, 0);
                    shooter[0].announceChannel(HushRipplePayload.TYPE);
                    pod[0] = arena.pod(PodRegistry.POD, -9, 0);
                    pilot[0] = arena.person("HushBlaster", -9, 4);
                    expect(helper, pilot[0].player().startRiding(pod[0]), "the pilot boards");
                    launcher[0] = arena.pod(PodRegistry.BADGER, 9, -10);
                    operator[0] = arena.person("HushOperator", 4, -10);
                    expect(helper, operator[0].player().startRiding(launcher[0]), "the operator boards");
                    launcher[0].setOnGround(true);
                    PodSeats.Swap swap = PodSeats.swap(launcher[0], operator[0].player(), PodSeat.OPERATOR);
                    expect(helper, swap == PodSeats.Swap.TO_LAUNCHER, "they take the operator's seat: %s", swap);
                },
                arena -> {
                    double bang = TUNING.noise().bang();
                    double blast = TUNING.noise().blast();
                    switch (arena.ticks()) {
                        case 20 -> {
                            ServerPlayer player = shooter[0].player();
                            player.getInventory().add(new ItemStack(RepairRegistry.item(Consumable.BOLT), 4));
                            use(player, Consumable.BOLT_DRIVER);
                        }
                        case 25 -> expectRipples(helper, arena, shooter[0], bang, 1, "a bolt");
                        case 30 ->
                            PodCues.hurtHull(
                                    pod[0],
                                    HullCause.HARD_LANDING,
                                    5f,
                                    shown -> Component.empty(),
                                    PodCues.HitSound.CRASH,
                                    ParticleTypes.SMOKE,
                                    1);
                        case 35 -> expectRipples(helper, arena, shooter[0], bang, 2, "a crash");
                        case 40 -> GasHazard.vent(arena.level(), arena.floor().offset(0, 6, 9));
                        case 45 -> {
                            expectRipples(helper, arena, shooter[0], blast, 1, "a gas pocket");
                            ServerPlayer player = operator[0].player();
                            Vec3 far = arena.at(1, 10);
                            player.lookAt(EntityAnchorArgument.Anchor.EYES, far);
                            expect(
                                    helper,
                                    ChargeUse.use(player, Consumable.BLASTING_CHARGE)
                                            .consumesAction(),
                                    "the launcher should fire: %s",
                                    ChargeLauncher.aim(launcher[0], player, Consumable.BLASTING_CHARGE));
                        }
                        case 49 -> expectRipples(helper, arena, shooter[0], bang, 3, "a launched charge");
                        case 50 -> {
                            expect(helper, pod[0].onGround(), "the pod is parked");
                            use(pilot[0].player(), Consumable.DYNAMITE);
                        }
                        case 55 -> {
                            expectRipples(helper, arena, shooter[0], blast, 2, "dynamite from the seat");
                            arena.succeed();
                        }
                        default -> {}
                    }
                });
    }

    private static void use(ServerPlayer player, Consumable item) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RepairRegistry.item(item)));
        player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
    }

    /** That {@code witness} has seen {@code count} ripples as loud as {@code loud} over this hall so far. */
    private static void expectRipples(
            GameTestHelper helper, HushArena arena, MockPlayer witness, double loud, int count, String what) {
        long seen = witness.payloadsOf(HushRipplePayload.class).stream()
                .filter(ripple -> ripple.loud() == (float) loud)
                .filter(ripple -> Math.abs(ripple.z() - arena.at(0, 0).z) < HushArena.HALF)
                .count();
        expect(helper, seen == count, "%s should ripple the skin: %s ripples of %s, not %s", what, seen, loud, count);
    }

    /** A pilot who drills beside the grown-in wreck is told what cuts it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPilotWhoDrillsAtTheWreckIsToldToGetOut(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        HushArena.start(
                helper,
                28,
                arena -> {
                    PodEntity pod = arena.pod(PodRegistry.POD, 5, 0);
                    pod.setYRot(90f);
                    pilot[0] = arena.person("HushDriller", 4, 4);
                    expect(helper, pilot[0].player().startRiding(pod), "the pilot boards");
                },
                arena -> {
                    pilot[0].setInput(FORWARD);
                    pilot[0].player().setYRot(90f);
                    if (told(pilot[0], "hush_get_out")) {
                        arena.succeed();
                    }
                    expect(helper, arena.ticks() < 300, "the driller should be told");
                });
    }

    /** A pilot who is held as they push into the wreck reads how to get free, not to get out. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aHeldPilotIsNotToldToGetOut(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        PodEntity[] pod = {null};
        int[] heldAt = {-1};
        long[] toldBefore = {0};
        HushArena.start(
                helper,
                9,
                arena -> {
                    pod[0] = arena.pod(PodRegistry.POD, 3, 0);
                    pilot[0] = arena.person("HushPusher", 4, 4);
                    expect(helper, pilot[0].player().startRiding(pod[0]), "the pilot boards");
                    PodGrowth.set(arena.badger(), new PodGrowth.State(20, true));
                },
                arena -> {
                    pilot[0].setInput(FORWARD);
                    String line = Component.translatable("creature.deepcharter.hush_get_out")
                            .getString();
                    long told = pilot[0].actionBarMessages().stream()
                            .filter(m -> m.getString().equals(line))
                            .count();
                    if (heldAt[0] < 0) {
                        pod[0].setPos(arena.at(3, 0));
                        if (Hush.isHeld(pod[0])) {
                            heldAt[0] = arena.ticks();
                        }
                        expect(helper, arena.ticks() < DOWN_TICKS, "it should take the pod, it is at %s", arena.lobe());
                    } else if (arena.ticks() - heldAt[0] == 3) {
                        toldBefore[0] = told;
                        expect(helper, told > 0, "before that they are told to get out");
                    } else if (arena.ticks() - heldAt[0] == 220) {
                        expect(helper, Hush.isHeld(pod[0]), "a pod that strains stays held");
                        expect(helper, told == toldBefore[0], "the held are told to get out %s times", told);
                        arena.succeed();
                    }
                });
    }

    /**
     * A pod held in the air goes with its lone pilot as they log off, and comes back with them: it is set down then as
     * it would have been, for no hull.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aHeldPodWhosePilotLogsOffIsSetDownAsItComesBack(GameTestHelper helper) {
        podLeavesAndComesBack(helper, 29, "HushLeaver", false);
    }

    /** So does one whose pilot logs off while it is being set down, at its full speed. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodThatIsBeingSetDownGoesOnSinkingAsItComesBack(GameTestHelper helper) {
        podLeavesAndComesBack(helper, 30, "HushSinker", true);
    }

    /** The Hush takes a flying pod; its pilot logs off in the hold, or {@code sinking}, and it loads again. */
    private static void podLeavesAndComesBack(GameTestHelper helper, int hall, String name, boolean sinking) {
        MockPlayer[] pilot = {null};
        PodEntity[] pod = {null};
        CompoundTag[] saved = {null};
        float[] hull = {0};
        int[] freedAt = {-1};
        int[] backAt = {-1};
        HushArena.start(
                helper,
                hall,
                arena -> {
                    pod[0] = arena.pod(PodRegistry.PROSPECTOR, 8, 0);
                    pilot[0] = arena.person(name, 8, 4);
                    expect(helper, pilot[0].player().startRiding(pod[0]), "the pilot boards");
                    arena.wake();
                },
                arena -> {
                    if (saved[0] == null) {
                        boolean held = Hush.isHeld(pod[0]);
                        if (!held && freedAt[0] < 0) {
                            pilot[0].setInput(JUMP);
                            pod[0].setPos(arena.at(8, 0).add(0, FLYING_BLOCKS, 0));
                            pod[0].setDeltaMovement(Vec3.ZERO);
                        } else if (held && sinking) {
                            pilot[0].releaseInput();
                            freedAt[0] = arena.ticks();
                        } else if (held || arena.ticks() - freedAt[0] == 20) {
                            double speed = pod[0].getDeltaMovement().y;
                            expect(helper, !sinking || speed < -0.17, "it sinks at its full speed, at %s", speed);
                            TagValueOutput output = TagValueOutput.createWithContext(
                                    ProblemReporter.DISCARDING, arena.level().registryAccess());
                            pod[0].saveWithoutId(output);
                            saved[0] = output.buildResult();
                            hull[0] = pod[0].hull();
                            pilot[0].leave();
                            expect(helper, pod[0].isRemoved(), "the game takes the pod of a lone pilot along");
                        }
                        expect(helper, arena.ticks() < DOWN_TICKS, "it should take the pod, it is at %s", arena.lobe());
                    } else if (backAt[0] < 0) {
                        Entity back = EntityType.create(
                                        PodRegistry.PROSPECTOR,
                                        TagValueInput.create(
                                                ProblemReporter.DISCARDING,
                                                arena.level().registryAccess(),
                                                saved[0]),
                                        arena.level(),
                                        EntitySpawnReason.LOAD)
                                .orElseThrow(() -> failure(helper, "the saved pod did not load"));
                        pod[0] = (PodEntity) back;
                        arena.level().addFreshEntity(back);
                        backAt[0] = arena.ticks();
                    } else if (pod[0].onGround()) {
                        float left = pod[0].hull();
                        pod[0].discard();
                        int took = arena.ticks() - backAt[0];
                        // Twenty ticks of the way down are behind the one that sank.
                        expect(helper, took > 45, "it fell in %d ticks", took);
                        expect(helper, left == hull[0], "the way down cost hull: %s of %s", left, hull[0]);
                        arena.succeed();
                    }
                    expect(helper, backAt[0] < 0 || arena.ticks() - backAt[0] < 400, "it should be down by now");
                });
    }

    /**
     * Limpets on a pod that the Hush holds: neither keeps the other on. Silence frees the pod with them on it, under
     * water; and out of the water they let go of a pod that is still held.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void limpetsAndTheHushLetGoEachOnItsOwn(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        PodEntity[] pod = {null};
        int[] step = {0};
        HushArena.start(
                helper,
                31,
                arena -> {
                    flood(arena, Blocks.WATER);
                    pod[0] = arena.pod(PodRegistry.PROSPECTOR, 9, 0);
                    pilot[0] = arena.person("HushEncrusted", 9, 4);
                    expect(helper, pilot[0].player().startRiding(pod[0]), "the pilot boards");
                    pod[0].setAttached(
                            PodLimpets.STATE,
                            Versioned.of(new PodLimpets.State(
                                    List.of(new PodLimpets.Grip(HullSpot.LEFT, 0, 10_000)), 0, 0, 0)));
                    arena.wake();
                },
                arena -> {
                    boolean held = Hush.isHeld(pod[0]);
                    boolean on = !PodLimpets.of(pod[0]).grips().isEmpty();
                    // The crush is another test's.
                    pod[0].setHull(pod[0].maxHull());
                    switch (step[0]) {
                        case 0 -> {
                            pilot[0].setInput(LEFT);
                            if (held) {
                                pilot[0].releaseInput();
                                step[0] = 1;
                            }
                        }
                        case 1 -> {
                            expect(helper, on, "under water the limpet stays on");
                            if (!held) {
                                step[0] = 2;
                            }
                        }
                        case 2 -> {
                            pilot[0].setInput(LEFT);
                            if (held) {
                                expect(helper, on, "the limpet is on as it is held again");
                                flood(arena, Blocks.AIR);
                                step[0] = 3;
                            }
                        }
                        case 3 -> {
                            pilot[0].setInput(RIGHT);
                            expect(helper, held, "a pod that strains stays held");
                            if (!on) {
                                pilot[0].releaseInput();
                                step[0] = 4;
                            }
                        }
                        default -> {
                            if (!held) {
                                arena.succeed();
                            }
                        }
                    }
                    expect(helper, arena.ticks() < 2 * DOWN_TICKS, "it hangs at step %d: %s", step[0], arena.lobe());
                });
    }

    /** Fills the hall five blocks deep, from wall to wall. */
    private static void flood(HushArena arena, Block fill) {
        BlockPos floor = arena.floor();
        RoomCarver.carve(
                arena.level(),
                floor.getX() - HushArena.HALF,
                floor.getX() + HushArena.HALF,
                floor.getY(),
                floor.getY() + 4,
                floor.getZ() - HushArena.HALF,
                floor.getZ() + HushArena.HALF,
                fill);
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
