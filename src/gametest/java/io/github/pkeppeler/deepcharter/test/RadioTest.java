package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.handbook.Directives;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.rampup.RampUpData;
import io.github.pkeppeler.deepcharter.rampup.RampUpMark;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.transmission.Radio;
import io.github.pkeppeler.deepcharter.transmission.RadioLine;
import io.github.pkeppeler.deepcharter.transmission.RadioState;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

/** Server GameTests of Hal on the pod radio (#2203): who hears which line, and that none comes twice or late. */
public class RadioTest {
    /** Whatever pod they drive, and each line once; a passenger hears nothing. */
    @GameTest
    public void halTalksToTheDriverInAnyPod(GameTestHelper helper) {
        MockPlayer pilot = survivor(helper, "RadioPilot");
        MockPlayer passenger = survivor(helper, "RadioRider");
        PodEntity first = helper.spawn(PodRegistry.PROSPECTOR, 2, 1, 2);
        PodEntity second = helper.spawn(PodRegistry.POD, 6, 1, 2);
        board(helper, pilot, first);
        board(helper, passenger, first);
        TestTicks.each(helper, () -> {
            if (first.tickCount == 3) {
                expect(helper, pilot, Set.of(RadioLine.BOARD));
                expect(helper, passenger, Set.of());
                PodEvents.BORED.invoker().onBored(first);
                expect(helper, passenger, Set.of());
                passenger.leave();
                pilot.player().stopRiding();
                board(helper, pilot, second);
            } else if (first.tickCount == 6) {
                expect(helper, pilot, Set.of(RadioLine.BOARD, RadioLine.DRIVE, RadioLine.DRILL));
                PodEvents.ORE_KEPT.invoker().onOreKept(second);
                expect(helper, pilot, Set.of(RadioLine.BOARD, RadioLine.DRIVE, RadioLine.DRILL, RadioLine.FIRST_ORE));
                done(helper, pilot, first, second);
            }
        });
    }

    /** A real landing, through the pod's own fall: it counts after the first dig, and not when it wrecks the pod. */
    @GameTest
    public void aRealHardLandingEarnsItsLineOnce(GameTestHelper helper) {
        MockPlayer mock = survivor(helper, "RadioLander");
        MockPlayer wrecker = survivor(helper, "RadioWrecker");
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        PodEntity doomed = helper.spawn(PodRegistry.POD, 6, 1, 2);
        board(helper, mock, pod);
        board(helper, wrecker, doomed);
        TestTicks.each(helper, () -> {
            if (pod.tickCount != 3) {
                return;
            }
            PodEvents.BORED.invoker().onBored(pod);
            PodEvents.BORED.invoker().onBored(doomed);
            land(pod);
            doomed.damageHull(doomed.hull() - 1f);
            land(doomed);
            expect(helper, mock, Set.of(RadioLine.BOARD, RadioLine.DRIVE, RadioLine.DRILL, RadioLine.HARD_LANDING));
            expect(helper, wrecker, Set.of(RadioLine.BOARD, RadioLine.DRIVE, RadioLine.DRILL));
            wrecker.leave();
            done(helper, mock, pod, doomed);
        });
    }

    /** A moment met passes over the earlier ones; before the first dig a hard landing is not one of Hal's. */
    @GameTest
    public void aLaterMomentPassesTheEarlierOnes(GameTestHelper helper) {
        MockPlayer mock = survivor(helper, "RadioDriller");
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        board(helper, mock, pod);
        TestTicks.each(helper, () -> {
            if (pod.tickCount != 3) {
                return;
            }
            PodEvents.HARD_LANDED.invoker().onHardLanded(pod);
            expect(helper, mock, Set.of(RadioLine.BOARD));
            PodEvents.BORED.invoker().onBored(pod);
            expect(helper, mock, Set.of(RadioLine.BOARD, RadioLine.DRIVE, RadioLine.DRILL));
            done(helper, mock, pod);
        });
    }

    /** A player who dug before Hal had a voice is no new hand: only the lights are left for them. */
    @GameTest
    public void aVeteranHasOnlyTheLightsLeft(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer timed = survivor(helper, "RadioTimed");
        MockPlayer older = survivor(helper, "RadioOlder");
        ramp(server, timed, true, Map.of(RampUpMark.DIG, 0L));
        // From before the ramp-up timed anything: the charter's handbook says they have dug.
        if (Charters.found(server, older.player().getUUID(), "Radio Veterans").isPresent()) {
            throw failure(helper, "founding the charter should succeed");
        }
        Directives.fire(older.player(), HandbookTriggers.DRILL_DOWN);
        ramp(server, older, false, Map.of());
        PodEntity first = helper.spawn(PodRegistry.POD, 2, 1, 2);
        PodEntity second = helper.spawn(PodRegistry.POD, 6, 1, 2);
        board(helper, timed, first);
        board(helper, older, second);
        TestTicks.each(helper, () -> {
            if (first.tickCount != 3) {
                return;
            }
            Set<RadioLine> spent = EnumSet.complementOf(EnumSet.of(RadioLine.LIGHTS_ON));
            expect(helper, timed, spent);
            expect(helper, older, spent);
            older.leave();
            done(helper, timed, first, second);
        });
    }

    private static void ramp(MinecraftServer server, MockPlayer mock, boolean measured, Map<RampUpMark, Long> marks) {
        RampUpData.get(server)
                .put(new RampUpData.Entry(
                        mock.player().getUUID(), mock.player().getScoreboardName(), measured, 0L, marks));
    }

    private static void land(PodEntity pod) {
        pod.setDeltaMovement(0, -1.5, 0);
        pod.causeFallDamage(10, 1f, pod.damageSources().fall());
    }

    /** A crew in one place: each has a Hal of their own, at their own moment. */
    @GameTest
    public void eachPlayerHasTheirOwnHal(GameTestHelper helper) {
        MockPlayer early = survivor(helper, "RadioEarly");
        MockPlayer late = survivor(helper, "RadioLate");
        PodEntity first = helper.spawn(PodRegistry.POD, 2, 1, 2);
        PodEntity second = helper.spawn(PodRegistry.POD, 5, 1, 2);
        board(helper, early, first);
        TestTicks.each(helper, () -> {
            if (first.tickCount == 3) {
                PodEvents.BORED.invoker().onBored(first);
                board(helper, late, second);
            } else if (first.tickCount == 6) {
                expect(helper, early, Set.of(RadioLine.BOARD, RadioLine.DRIVE, RadioLine.DRILL));
                expect(helper, late, Set.of(RadioLine.BOARD));
                late.leave();
                done(helper, early, first, second);
            }
        });
    }

    /** The lights are heard on foot too, beside the pod last driven and nowhere else. */
    @GameTest
    public void theLightsAreHeardBesideTheLastDrivenPodOnly(GameTestHelper helper) {
        MockPlayer beside = survivor(helper, "RadioBeside");
        MockPlayer away = survivor(helper, "RadioAway");
        PodEntity first = helper.spawn(PodRegistry.POD, 2, 1, 2);
        PodEntity second = helper.spawn(PodRegistry.POD, 5, 1, 2);
        board(helper, beside, first);
        board(helper, away, second);
        TestTicks.each(helper, () -> {
            if (first.tickCount != 3) {
                return;
            }
            beside.player().stopRiding();
            away.player().stopRiding();
            away.teleportTo(helper.getLevel(), away.player().position().add(0, 100, 0), 0f, 0f);
            Radio.lightsOn(beside.player());
            Radio.lightsOn(away.player());
            expect(helper, beside, Set.of(RadioLine.BOARD, RadioLine.LIGHTS_ON));
            expect(helper, away, Set.of(RadioLine.BOARD));
            away.leave();
            done(helper, beside, first, second);
        });
    }

    /** Creative and spectator play neither hears nor spends a line. */
    @GameTest
    public void creativeAndSpectatorPlaySpendsNothing(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "RadioGhost");
        mock.player().setGameMode(GameType.CREATIVE);
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        board(helper, mock, pod);
        TestTicks.each(helper, () -> {
            if (pod.tickCount == 3) {
                expectNothing(helper, mock);
                mock.player().setGameMode(GameType.SPECTATOR);
                mock.player().startRiding(pod);
                PodEvents.BORED.invoker().onBored(pod);
            } else if (pod.tickCount == 6) {
                expectNothing(helper, mock);
                mock.player().setGameMode(GameType.SURVIVAL);
                mock.player().startRiding(pod);
            } else if (pod.tickCount == 9) {
                expect(helper, mock, Set.of(RadioLine.BOARD));
                done(helper, mock, pod);
            }
        });
    }

    private static void expectNothing(GameTestHelper helper, MockPlayer mock) {
        if (mock.player().hasAttached(Radio.STATE)) {
            throw failure(
                    helper, "nothing should be spent, got %s", mock.player().getAttached(Radio.STATE));
        }
    }

    /** What is over is saved with the player, and a death does not give a line back. */
    @GameTest
    public void theStateIsSavedAndKeptOnDeath(GameTestHelper helper) {
        RadioState said = RadioState.NONE.said(RadioLine.DRILL);
        MockPlayer mock = survivor(helper, "RadioDead");
        ServerPlayer player = mock.player();
        player.setAttached(Radio.STATE, Versioned.of(said));

        TagValueOutput output = TagValueOutput.createWithContext(
                ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
        player.saveWithoutId(output);
        player.removeAttached(Radio.STATE);
        player.load(TagValueInput.create(
                ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), output.buildResult()));
        expect(helper, player, said.over());

        player.kill(helper.getLevel());
        player.connection.handleClientCommand(
                new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        ServerPlayer respawned = player.connection.getPlayer();
        if (respawned == player) {
            throw failure(helper, "the player did not respawn");
        }
        expect(helper, respawned, said.over());
        mock.leave();
        helper.succeed();
    }

    /** A line no build has, off the wire, throws: it never becomes another line. */
    @GameTest
    public void anUnknownLineOnTheWireThrows(GameTestHelper helper) {
        ByteBuf buffer = Unpooled.buffer();
        ByteBufCodecs.VAR_INT.encode(buffer, RadioLine.values().length);
        try {
            RadioLine read = RadioLine.STREAM_CODEC.decode(buffer);
            throw failure(helper, "an unknown line was read as %s", read);
        } catch (ArrayIndexOutOfBoundsException expected) {
            helper.succeed();
        }
    }

    @GameTest
    public void anUnreadableStateIsLeftAlone(GameTestHelper helper) {
        MockPlayer mock = survivor(helper, "RadioNewer");
        UnreadableChecks.makeUnreadable(mock.player(), Radio.STATE);
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        board(helper, mock, pod);
        TestTicks.each(helper, () -> {
            if (pod.tickCount != 3) {
                return;
            }
            UnreadableChecks.assertNoThrow(
                    helper,
                    "radio",
                    Map.of(
                            "drill", () -> PodEvents.BORED.invoker().onBored(pod),
                            "landing", () -> PodEvents.HARD_LANDED.invoker().onHardLanded(pod),
                            "lights", () -> Radio.lightsOn(mock.player())));
            if (!(mock.player().getAttached(Radio.STATE) instanceof Versioned.Unreadable<RadioState>)) {
                throw failure(helper, "the unreadable state was replaced");
            }
            done(helper, mock, pod);
        });
    }

    private static MockPlayer survivor(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.SURVIVAL);
        return mock;
    }

    private static void board(GameTestHelper helper, MockPlayer mock, PodEntity pod) {
        if (!mock.player().startRiding(pod)) {
            throw failure(helper, "%s could not mount the pod", mock.player().getScoreboardName());
        }
    }

    private static void expect(GameTestHelper helper, MockPlayer mock, Set<RadioLine> over) {
        expect(helper, mock.player(), over);
    }

    private static void expect(GameTestHelper helper, ServerPlayer player, Set<RadioLine> over) {
        RadioState expected = new RadioState(over);
        RadioState state = Versioned.readable(player, Radio.STATE)
                .orElseThrow(() -> failure(helper, "the radio state is unreadable"));
        if (!state.equals(expected)) {
            throw failure(helper, "%s: expected %s, got %s", player.getScoreboardName(), expected, state);
        }
    }

    private static void done(GameTestHelper helper, MockPlayer mock, PodEntity... pods) {
        for (PodEntity pod : pods) {
            pod.discard();
        }
        mock.leave();
        helper.succeed();
    }
}
