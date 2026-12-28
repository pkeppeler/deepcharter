package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFitter;
import io.github.pkeppeler.deepcharter.pod.PodLavaWatch;
import io.github.pkeppeler.deepcharter.pod.PodLavaWatchTuning;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodPress;
import io.github.pkeppeler.deepcharter.pod.PodPressTuning;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodSeats.Swap;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OddPods;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for the fitter's seat (#713), on a four-seat chassis of the test mod: who sits where when riders
 * board, get off and change seats (the table in ADR 0260), and what the fitter does while the pod drives.
 */
public class FitterSeatTest {
    private static final AtomicInteger PLAYERS = new AtomicInteger();
    private static final int BATCH = PodPressTuning.DEFAULT.batch();
    private static final int EACH = PodPressTuning.DEFAULT.ticksPerBrick();
    private static final int LAY = PodLiningTuning.DEFAULT.ticksPerBrick();
    private static final int PRICE = PodLiningTuning.DEFAULT.spoilPerBrick();
    private static final int FULL_HOPPER = PodLiningTuning.DEFAULT.spoilCapacity();
    /** Ticks for the pod to stand on the rock before anything is asked of it. */
    private static final int SETTLE = 10;
    /** The rock is this wide and long, and the pod stands on the row over {@link #TOP}: its bore is 2 to 5 each way. */
    private static final int ROCK = 8;

    private static final int TOP = 4;
    private static final Vec3 POD_AT = new Vec3(4, TOP + 1, 4);

    private record Rig(GameTestHelper helper, PodEntity pod, CharterId charter, List<MockPlayer> crew) {
        ServerPlayer player(int index) {
            return crew.get(index).player();
        }

        int bricks() {
            return PodLining.of(pod).bricks();
        }

        int spoil() {
            return PodLining.of(pod).spoil();
        }

        /** One more of the charter boards. */
        void board() {
            MockPlayer mock = MockPlayers.join(helper, "Fitter" + PLAYERS.incrementAndGet());
            TestCleanups.onFinish(helper, mock::leave);
            mock.player().setGameMode(GameType.SURVIVAL);
            TestCharters.join(helper, helper.getLevel().getServer(), charter, player(0), mock.player());
            seat(mock);
        }

        private void seat(MockPlayer mock) {
            mock.teleportTo(helper.getLevel(), pod.position(), 0f, 0f);
            expect(helper, mock.player().startRiding(pod, true, false), "a crewmate could not board");
            if (!crew.contains(mock)) {
                crew.add(mock);
            }
        }

        /** The rider presses a button of the pod's screen, as its click reaches the server. */
        Optional<Component> click(int index, int button) {
            ServerPlayer rider = player(index);
            Optional<Component> refused = PodMenu.open(rider, pod);
            expect(helper, refused.isEmpty(), "the pod's screen should open: %s", refused);
            PodMenu menu = (PodMenu) rider.containerMenu;
            menu.clickMenuButton(rider, button);
            Optional<Component> refusal = menu.refusal();
            rider.closeContainer();
            return refusal;
        }

        void press(int index) {
            Optional<Component> refusal = click(index, PodMenu.PRESS_BRICK);
            expect(helper, refusal.isEmpty(), "the press refused: %s", refusal);
            expect(helper, PodPress.of(pod).working(), "a batch should be under way");
        }

        /** Each of the crew holds the seat listed for them; null for one who is not aboard. */
        void seats(String when, @Nullable PodSeat... seats) {
            List<Optional<PodSeat>> held =
                    crew.stream().map(mock -> PodSeat.find(pod, mock.player())).toList();
            List<Optional<PodSeat>> wanted =
                    Stream.of(seats).map(Optional::ofNullable).toList();
            expect(helper, held.equals(wanted), "%s: the seats should be %s, are %s", when, wanted, held);
            int pilot = wanted.indexOf(Optional.of(PodSeat.PILOT));
            expect(
                    helper,
                    pod.getControllingPassenger() == (pilot < 0 ? null : player(pilot)),
                    "%s: who holds the pilot's seat flies",
                    when);
        }

        void offers(int index, Swap launcher, Swap fitter) {
            Swap first = PodSeats.offer(pod, player(index), PodSeat.OPERATOR);
            Swap second = PodSeats.offer(pod, player(index), PodSeat.FITTER);
            expect(
                    helper,
                    first == launcher && second == fitter,
                    "rider %s should be offered %s and %s, is offered %s and %s",
                    index,
                    launcher,
                    fitter,
                    first,
                    second);
        }

        void said(int index, Component line) {
            List<String> said = crew.get(index).actionBarMessages().stream()
                    .map(Component::getString)
                    .toList();
            expect(helper, said.contains(line.getString()), "'%s' was not said, but %s", line.getString(), said);
        }
    }

    private static Component line(String key, Object... args) {
        return Component.translatable("deepcharter.pod." + key, args);
    }

    /**
     * The four-seat pod of a charter, at rest on a block of stone, with {@code crew} aboard, spoil, bricks and a press.
     */
    private static Rig rig(GameTestHelper helper, int crew, int spoil, int bricks) {
        return rig(helper, OddPods.CREWED_TYPE, crew, spoil, bricks);
    }

    private static Rig rig(GameTestHelper helper, EntityType<PodEntity> type, int crew, int spoil, int bricks) {
        for (int x = 0; x < ROCK; x++) {
            for (int y = 1; y <= TOP; y++) {
                for (int z = 0; z < ROCK; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
            }
        }
        MockPlayer founder = MockPlayers.join(helper, "Fitter" + PLAYERS.incrementAndGet());
        TestCleanups.onFinish(helper, founder::leave);
        founder.player().setGameMode(GameType.SURVIVAL);
        CharterId charter = TestCharters.found(helper, helper.getLevel().getServer(), founder.player());
        PodEntity pod = helper.spawn(type, POD_AT);
        TestCleanups.onFinish(helper, pod::discard);
        PodComponents.register(pod, charter);
        pod.setFuel(100f);
        ScannerPods.fit(helper.getLevel().getServer(), founder.player(), pod, ComponentTrack.SPOIL_HOPPER, 1);
        ScannerPods.fit(helper.getLevel().getServer(), founder.player(), pod, ComponentTrack.BRICK_PRESS, 1);
        PodLining.modify(pod, state -> LiningStocks.state(spoil, bricks, 0, false, false));
        Rig rig = new Rig(helper, pod, charter, new ArrayList<>());
        rig.seat(founder);
        while (rig.crew().size() < crew) {
            rig.board();
        }
        return rig;
    }

    /** Runs {@code test} once the pod stands. */
    private static void atRest(GameTestHelper helper, Rig rig, Runnable test) {
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    expect(helper, rig.pod().onGround(), "the pod should stand on the rock");
                    test.run();
                })
                .thenSucceed();
    }

    /** Lifts the pod off the rock, so that it is falling from its next tick. */
    private static void lift(Rig rig) {
        rig.pod().setPos(rig.pod().position().add(0, 2, 0));
        rig.pod().setOnGround(false);
    }

    @GameTest
    public void aCrewOfOneToFourBoardsAsPilotNavigatorOperatorAndFitter(GameTestHelper helper) {
        Rig rig = rig(helper, 1, 0, 0);
        atRest(helper, rig, () -> {
            rig.offers(0, Swap.TO_LAUNCHER, Swap.TO_FITTER);
            for (int crew = 1; crew <= 4; crew++) {
                if (crew > 1) {
                    rig.board();
                }
                rig.seats(
                        "a crew of " + crew,
                        List.of(PodSeat.values()).subList(0, crew).toArray(PodSeat[]::new));
            }
            Set<Vec3> places = new HashSet<>();
            rig.crew().forEach(mock -> places.add(rig.pod().getPassengerRidingPosition(mock.player())));
            expect(helper, places.size() == 4, "four riders sit in four places, not %s", places);
            rig.offers(0, Swap.TAKEN, Swap.FITTER_TAKEN);
            rig.offers(2, Swap.FULL, Swap.FITTER_TAKEN);
            rig.offers(3, Swap.TAKEN, Swap.FULL);
        });
    }

    /** The pilot goes, the navigator flies, and the third aboard, at the launcher by boarding order, stays there. */
    @GameTest
    public void aRiderWhoTakesAFreeWorkSeatMovesNobodyElse(GameTestHelper helper) {
        Rig rig = rig(helper, 3, 0, 0);
        atRest(helper, rig, () -> {
            rig.click(0, PodMenu.SWAP_FITTER);
            rig.seats("the pilot took the fitter's seat", PodSeat.FITTER, PodSeat.PILOT, PodSeat.OPERATOR);
            rig.board();
            rig.seats("a fourth boards", PodSeat.FITTER, PodSeat.PILOT, PodSeat.OPERATOR, PodSeat.NAVIGATOR);
            rig.offers(0, Swap.TAKEN, Swap.FULL);
        });
    }

    @GameTest
    public void aWorkSeatIsLeftForTheControlsThenTheNavigatorsSeatOrNotAtAll(GameTestHelper helper) {
        Rig rig = rig(helper, 1, 0, 0);
        atRest(helper, rig, () -> {
            rig.click(0, PodMenu.SWAP_FITTER);
            rig.seats("alone at the fitter's seat", PodSeat.FITTER);
            expect(helper, PodSeats.onWatch(rig.pod()) == rig.player(0), "alone aboard they mind the pod");
            rig.click(0, PodMenu.SWAP_FITTER);
            rig.seats("back at the controls", PodSeat.PILOT);

            rig.click(0, PodMenu.SWAP_FITTER);
            rig.board();
            rig.seats("the next aboard flies", PodSeat.FITTER, PodSeat.PILOT);
            rig.click(0, PodMenu.SWAP_FITTER);
            rig.seats("back beside a pilot", PodSeat.NAVIGATOR, PodSeat.PILOT);

            rig.click(0, PodMenu.SWAP_FITTER);
            rig.board();
            rig.seats("a third takes the navigator's", PodSeat.FITTER, PodSeat.PILOT, PodSeat.NAVIGATOR);
            rig.offers(0, Swap.TO_LAUNCHER, Swap.FRONT_TAKEN);
            rig.click(0, PodMenu.SWAP_FITTER);
            rig.seats("refused, they stay", PodSeat.FITTER, PodSeat.PILOT, PodSeat.NAVIGATOR);

            // From work seat to work seat, straight.
            rig.click(0, PodMenu.SWAP_SEAT);
            rig.seats("to the launcher", PodSeat.OPERATOR, PodSeat.PILOT, PodSeat.NAVIGATOR);
            rig.offers(1, Swap.TAKEN, Swap.TO_FITTER);
            rig.click(0, PodMenu.SWAP_FITTER);
            rig.seats("and back", PodSeat.FITTER, PodSeat.PILOT, PodSeat.NAVIGATOR);
        });
    }

    /** The rest fill the seats nobody chose: two who board after a rider took the launcher get two seats, not one. */
    @GameTest
    public void whoBoardsGetsTheSeatsThatNobodyChose(GameTestHelper helper) {
        Rig rig = rig(helper, 2, 0, 0);
        atRest(helper, rig, () -> {
            rig.click(0, PodMenu.SWAP_SEAT);
            rig.board();
            rig.board();
            rig.seats("two more board", PodSeat.OPERATOR, PodSeat.PILOT, PodSeat.NAVIGATOR, PodSeat.FITTER);
        });
    }

    /** One who came by the seat as fourth aboard pressed no button that says what it does, so they are told, once. */
    @GameTest(maxTicks = 100)
    public void aFitterByBoardingOrderIsToldWhatTheSeatDoesOnce(GameTestHelper helper) {
        Rig rig = rig(helper, 4, 0, 0);
        String does = line(
                        "seat.at_fitter",
                        Component.keybind("key.deepcharter.line_slab"),
                        Component.keybind("key.inventory"))
                .getString();
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> expect(
                        helper,
                        rig.crew().get(3).actionBarMessages().stream()
                                .noneMatch(text -> text.getString().equals(does)),
                        "the line would lie under vanilla's dismount hint this soon"))
                .thenIdle(20)
                .thenExecute(() -> {
                    rig.said(
                            3,
                            line(
                                    "seat.at_fitter",
                                    Component.keybind("key.deepcharter.line_slab"),
                                    Component.keybind("key.inventory")));
                    rig.player(3).stopRiding();
                })
                .thenIdle(3)
                .thenExecute(() -> rig.player(3).startRiding(rig.pod(), true, false))
                .thenIdle(25)
                .thenExecute(() -> {
                    expect(helper, PodSeat.isFitter(rig.pod(), rig.player(3)), "they are the fitter again");
                    long told = rig.crew().get(3).actionBarMessages().stream()
                            .filter(text -> text.getString().equals(does))
                            .count();
                    expect(helper, told == 1, "told %s times", told);
                })
                .thenSucceed();
    }

    /** Both presses, and a boarding, are in one server tick, in either order of the two. */
    @GameTest
    public void ofTwoWhoPressForOneSeatInATickTheFirstHasItAndTheSecondStays(GameTestHelper helper) {
        Rig rig = rig(helper, 3, 0, 0);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    rig.click(1, PodMenu.SWAP_FITTER);
                    rig.click(0, PodMenu.SWAP_FITTER);
                    rig.seats("the navigator was first", PodSeat.PILOT, PodSeat.FITTER, PodSeat.OPERATOR);
                    rig.board();
                    rig.seats(
                            "who boards in that tick gets the seat left",
                            PodSeat.PILOT,
                            PodSeat.FITTER,
                            PodSeat.OPERATOR,
                            PodSeat.NAVIGATOR);
                    rig.player(3).stopRiding();
                    rig.click(1, PodMenu.SWAP_FITTER);
                    rig.seats("free again", PodSeat.PILOT, PodSeat.NAVIGATOR, PodSeat.OPERATOR, null);
                    rig.click(0, PodMenu.SWAP_FITTER);
                    rig.click(1, PodMenu.SWAP_FITTER);
                    rig.seats("the pilot was first", PodSeat.FITTER, PodSeat.PILOT, PodSeat.OPERATOR, null);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    rig.seats("ticks later", PodSeat.FITTER, PodSeat.PILOT, PodSeat.OPERATOR, null);
                    rig.said(0, line("seat.fitter_taken"));
                    rig.said(1, line("seat.fitter_taken"));
                    rig.said(
                            1,
                            line(
                                    "seat.at_fitter",
                                    Component.keybind("key.deepcharter.line_slab"),
                                    Component.keybind("key.inventory")));
                })
                .thenSucceed();
    }

    /** Two at the work seats come back in one tick: the first has the controls, and the second the seat beside them. */
    @GameTest
    public void ofTwoWhoLeaveTheWorkSeatsInATickTheFirstFlies(GameTestHelper helper) {
        Rig rig = rig(helper, 2, 0, 0);
        atRest(helper, rig, () -> {
            rig.click(0, PodMenu.SWAP_FITTER);
            rig.click(1, PodMenu.SWAP_SEAT);
            rig.seats("nobody at the controls", PodSeat.FITTER, PodSeat.OPERATOR);
            rig.click(1, PodMenu.SWAP_SEAT);
            rig.click(0, PodMenu.SWAP_FITTER);
            rig.seats("both back", PodSeat.NAVIGATOR, PodSeat.PILOT);
        });
    }

    /** A rider at a work seat is no relief: they would have to be moved. */
    @GameTest
    public void aPilotInFlightLeavesTheControlsOnlyToOneWhoSitsInFront(GameTestHelper helper) {
        Rig rig = rig(helper, 2, 0, 0);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    rig.click(1, PodMenu.SWAP_SEAT);
                    lift(rig);
                    rig.click(0, PodMenu.SWAP_FITTER);
                    rig.seats("refused in flight", PodSeat.PILOT, PodSeat.OPERATOR);
                    rig.board();
                    rig.click(0, PodMenu.SWAP_FITTER);
                    rig.seats("with a navigator", PodSeat.FITTER, PodSeat.OPERATOR, PodSeat.PILOT);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    rig.said(0, line("seat.not_at_rest"));
                    rig.said(2, line("seat.yours"));
                    rig.said(0, line("seat.theirs", rig.player(2).getName()));
                    rig.said(1, line("seat.theirs", rig.player(2).getName()));
                })
                .thenSucceed();
    }

    @GameTest
    public void aPodThatFallsWithOnlyTheWorkSeatsMannedPutsTheFirstInOrderAtTheControls(GameTestHelper helper) {
        Rig rig = rig(helper, 2, 0, 0);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    rig.click(0, PodMenu.SWAP_FITTER);
                    rig.click(1, PodMenu.SWAP_SEAT);
                    expect(
                            helper,
                            PodSeats.onWatch(rig.pod()) == rig.player(0),
                            "the first at a work seat minds the pod");
                    lift(rig);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    rig.seats("falling", PodSeat.PILOT, PodSeat.OPERATOR);
                    rig.said(0, line("seat.back_at_controls"));
                })
                .thenSucceed();
    }

    /** By boarding order alone a rider moves up as one ahead gets off; a fitter at work, or by choice, does not. */
    @GameTest
    public void aFitterAtWorkKeepsTheirSeatWhenThePilotGetsOff(GameTestHelper helper) {
        Rig rig = rig(helper, 4, FULL_HOPPER, 8);
        atRest(helper, rig, () -> {
            rig.player(0).stopRiding();
            rig.seats("an idle fitter moves up", null, PodSeat.PILOT, PodSeat.NAVIGATOR, PodSeat.OPERATOR);
            rig.player(0).startRiding(rig.pod(), true, false);
            rig.seats("back aboard, last", PodSeat.FITTER, PodSeat.PILOT, PodSeat.NAVIGATOR, PodSeat.OPERATOR);
            rig.press(0);
            rig.player(1).stopRiding();
            rig.seats("a pressing fitter stays", PodSeat.FITTER, null, PodSeat.PILOT, PodSeat.NAVIGATOR);
            expect(helper, PodPress.of(rig.pod()).working(), "their batch goes on");
        });
    }

    /** Both left aboard are at work: they are told nobody flies, stay at it, and either has the controls by a press. */
    @GameTest
    public void aPodWhosePilotGetsOffAndLeavesOnlyTheWorkSeatsSaysThatNobodyFlies(GameTestHelper helper) {
        Rig rig = rig(helper, 3, FULL_HOPPER, 8);
        Component nobody = line("seat.nobody", Component.keybind("key.inventory"));
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    rig.click(1, PodMenu.SWAP_FITTER);
                    rig.click(2, PodMenu.SWAP_SEAT);
                    rig.seats("a third back in front", PodSeat.PILOT, PodSeat.FITTER, PodSeat.NAVIGATOR);
                    rig.click(2, PodMenu.SWAP_SEAT);
                    rig.press(1);
                    rig.player(0).stopRiding();
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    rig.seats("nobody flies", null, PodSeat.FITTER, PodSeat.OPERATOR);
                    rig.said(1, nobody);
                    rig.said(2, nobody);
                    expect(helper, PodPress.of(rig.pod()).working(), "the fitter's batch goes on");
                    rig.offers(1, Swap.TAKEN, Swap.TO_CONTROLS);
                    rig.offers(2, Swap.TO_CONTROLS, Swap.FITTER_TAKEN);
                    rig.click(2, PodMenu.SWAP_SEAT);
                    rig.seats("one press takes the controls", null, PodSeat.FITTER, PodSeat.PILOT);
                    rig.click(2, PodMenu.SWAP_SEAT);
                    rig.click(1, PodMenu.SWAP_FITTER);
                    rig.seats("and so does the fitter's", null, PodSeat.PILOT, PodSeat.OPERATOR);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    long told = rig.crew().get(2).actionBarMessages().stream()
                            .filter(text -> text.getString().equals(nobody.getString()))
                            .count();
                    expect(helper, told == 1, "told once, as the pilot got off, not at each press: %s", told);
                })
                .thenSucceed();
    }

    /** A Badger's pilot hops out at stop after stop: its operator reads the line three times, and not a fourth. */
    @GameTest(maxTicks = 100)
    public void aBadgersOperatorIsToldThreeTimesThatNobodyFliesAndNotAFourth(GameTestHelper helper) {
        Rig rig = rig(helper, PodRegistry.BADGER, 2, 0, 0);
        String nobody = line("seat.nobody", Component.keybind("key.inventory")).getString();
        GameTestSequence stops = helper.startSequence().thenIdle(SETTLE).thenExecute(() -> {
            rig.click(1, PodMenu.SWAP_SEAT);
            rig.seats("the second at the launcher", PodSeat.PILOT, PodSeat.OPERATOR);
        });
        for (int stop = 1; stop <= 4; stop++) {
            int due = Math.min(stop, 3);
            stops.thenIdle(3)
                    .thenExecute(() -> rig.player(0).stopRiding())
                    .thenIdle(3)
                    .thenExecute(() -> {
                        rig.seats("the pilot is out", null, PodSeat.OPERATOR);
                        long told = rig.crew().get(1).actionBarMessages().stream()
                                .filter(text -> text.getString().equals(nobody))
                                .count();
                        expect(helper, told == due, "told %s times, not %s", told, due);
                        rig.offers(1, Swap.TO_CONTROLS, Swap.NONE);
                        rig.player(0).startRiding(rig.pod(), true, false);
                    });
        }
        stops.thenSucceed();
    }

    @GameTest
    public void aFitterOnWatchKeepsTheirSeatWhenThePilotGetsOff(GameTestHelper helper) {
        Rig rig = rig(helper, 4, 0, 8);
        atRest(helper, rig, () -> {
            PodLining.toggle(rig.player(3));
            rig.player(0).stopRiding();
            rig.seats("on watch they stay", null, PodSeat.PILOT, PodSeat.NAVIGATOR, PodSeat.FITTER);
            expect(helper, PodFitter.of(rig.pod()).by().isPresent(), "their watch goes on");
        });
    }

    /** The pod drills down and the batch goes on; the control: from any other seat it ends. */
    @GameTest(maxTicks = 300)
    public void theFitterPressesAWholeBatchWhileThePilotDrills(GameTestHelper helper) {
        Rig rig = rig(helper, 4, FULL_HOPPER, 0);
        double top = rig.pod().getY();
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    rig.press(1);
                    rig.crew().getFirst().setInput(Inputs.SPRINT);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    expect(helper, !PodPress.of(rig.pod()).working(), "a navigator's batch ends as the pod drills");
                    rig.said(1, line("press.halted", 0, BATCH, PodPress.Halt.MOVING.line()));
                    rig.press(3);
                })
                .thenIdle(BATCH * EACH + 2)
                .thenExecute(() -> {
                    expect(helper, rig.bricks() == BATCH, "a whole batch, not %s bricks", rig.bricks());
                    expect(helper, rig.pod().getY() < top, "the pod drilled down meanwhile");
                })
                .thenSucceed();
    }

    @GameTest(maxTicks = 200)
    public void theFitterPressesOnATowCable(GameTestHelper helper) {
        Rig rig = rig(helper, 4, FULL_HOPPER, 0);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    PodEntity tower = helper.spawn(PodRegistry.POD, 1, TOP + 1, 0);
                    TestCleanups.onFinish(helper, tower::discard);
                    PodTowing.attach(tower, rig.pod());
                    expect(helper, PodTowing.isTowed(rig.pod()), "the pod should be on the cable");
                    expect(
                            helper,
                            rig.click(1, PodMenu.PRESS_BRICK).isPresent(),
                            "a navigator is still refused on the cable");
                    rig.press(3);
                })
                .thenIdle(2 * EACH + 1)
                .thenExecute(() -> expect(helper, rig.bricks() == 2, "%s bricks of 2", rig.bricks()))
                .thenSucceed();
    }

    /** Presses from the fitter's seat, runs {@code cut} at two bricks, and checks that none comes after. */
    private static void batchEnds(GameTestHelper helper, Consumer<Rig> cut) {
        Rig rig = rig(helper, 4, FULL_HOPPER, 0);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    rig.press(3);
                    rig.crew().getFirst().setInput(Inputs.SPRINT);
                })
                .thenWaitUntil(() -> expect(helper, rig.bricks() == 2, "%s bricks of 2", rig.bricks()))
                .thenExecute(() -> cut.accept(rig))
                .thenIdle(3 * EACH)
                .thenExecute(() -> {
                    expect(helper, !PodPress.of(rig.pod()).working(), "the batch still runs");
                    expect(helper, rig.bricks() == 2, "the bricks made stay, and no more: %s", rig.bricks());
                    // The drill adds spoil meanwhile, so only that what was not pressed is still there.
                    expect(helper, rig.spoil() >= FULL_HOPPER - 2 * PRICE, "the rest stays spoil: %s", rig.spoil());
                })
                .thenSucceed();
    }

    @GameTest(maxTicks = 200)
    public void aFitterWhoGetsOffEndsTheBatch(GameTestHelper helper) {
        batchEnds(helper, rig -> rig.player(3).stopRiding());
    }

    @GameTest(maxTicks = 200)
    public void aFitterWhoDiesEndsTheBatch(GameTestHelper helper) {
        batchEnds(helper, rig -> rig.player(3).setHealth(0));
    }

    @GameTest(maxTicks = 200)
    public void aFitterWhoLogsOutEndsTheBatch(GameTestHelper helper) {
        batchEnds(helper, rig -> rig.crew().get(3).leave());
    }

    /** Out of the seat they are a rider like any other, and the pod has moved since they began. */
    @GameTest(maxTicks = 200)
    public void aFitterWhoChangesSeatsInAMovingPodEndsTheBatch(GameTestHelper helper) {
        batchEnds(helper, rig -> {
            rig.player(2).stopRiding();
            rig.click(3, PodMenu.SWAP_SEAT);
            expect(helper, PodSeat.isOperator(rig.pod(), rig.player(3)), "they are at the launcher");
        });
    }

    /** Begun at rest from the navigator's seat, the batch goes on in the fitter's, and the pod may drive off. */
    @GameTest(maxTicks = 300)
    public void aBatchFollowsWhoeverPressesIntoTheFittersSeat(GameTestHelper helper) {
        Rig rig = rig(helper, 2, FULL_HOPPER, 0);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> rig.press(1))
                .thenIdle(EACH)
                .thenExecute(() -> {
                    rig.click(1, PodMenu.SWAP_FITTER);
                    rig.crew().getFirst().setInput(Inputs.SPRINT);
                })
                .thenIdle(BATCH * EACH)
                .thenExecute(() -> expect(helper, rig.bricks() == BATCH, "a whole batch, not %s", rig.bricks()))
                .thenSucceed();
    }

    /**
     * Lava in the rock beside the bore, two slabs down, and an open cell on the other side of it. The pilot only holds
     * the drill down; as the pod comes level with the lava the fitter covers it, and leaves the open cell alone.
     */
    @GameTest(maxTicks = 600)
    public void theFitterCoversLavaAsThePodMeetsItAndNoWholeRing(GameTestHelper helper) {
        Rig rig = rig(helper, 4, 0, 16);
        BlockPos lava = new BlockPos(6, TOP - 2, 3);
        BlockPos open = new BlockPos(1, TOP - 2, 4);
        helper.setBlock(lava, Blocks.LAVA);
        helper.setBlock(open, Blocks.AIR);
        boolean[] held = {false};
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    PodLining.toggle(rig.player(3));
                    rig.crew().getFirst().setInput(Inputs.SPRINT);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    rig.said(3, line("lining.watch", Component.keybind("key.deepcharter.line_slab")));
                    expect(helper, rig.bricks() == 16, "no brick is laid before there is lava");
                })
                .thenWaitUntil(() -> {
                    held[0] |= PodLining.working(rig.pod());
                    int feet = helper.relativePos(rig.pod().blockPosition()).getY();
                    expect(helper, feet <= TOP - 2, "the pod is at %s", feet);
                })
                .thenIdle(LAY)
                .thenExecute(() -> {
                    expect(helper, !held[0], "the watch never holds the pod still");
                    expect(helper, helper.getBlockState(lava).is(SlagBrick.BLOCK), "the lava should be covered");
                    expect(helper, helper.getBlockState(open).isAir(), "an open cell with no lava by it is left open");
                    expect(
                            helper,
                            rig.bricks() == 16 - PodFitter.of(rig.pod()).used(),
                            "each brick is out of the rack: %s left",
                            rig.bricks());
                    PodLining.toggle(rig.player(3));
                    expect(helper, PodFitter.of(rig.pod()).by().isEmpty(), "a second press ends the watch");
                })
                .thenSucceed();
    }

    /** The pilot's lining and the fitter's watch refuse each other, and lava at the pod stops the press. */
    @GameTest(maxTicks = 200)
    public void onePersonLinesAtATimeAndThePressWaitsForTheLava(GameTestHelper helper) {
        Rig rig = rig(helper, 4, FULL_HOPPER, 16);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    PodLining.toggle(rig.player(1));
                    PodLining.toggle(rig.player(2));
                    expect(
                            helper,
                            !PodLining.working(rig.pod())
                                    && PodFitter.of(rig.pod()).by().isEmpty(),
                            "the key does nothing for a navigator or an operator");
                    PodLining.toggle(rig.player(0));
                    PodLining.toggle(rig.player(3));
                    expect(
                            helper,
                            PodLining.working(rig.pod())
                                    && PodFitter.of(rig.pod()).by().isEmpty(),
                            "the pilot lines, so the fitter does not");
                    PodLining.toggle(rig.player(0));
                    PodLining.toggle(rig.player(3));
                    PodLining.toggle(rig.player(0));
                    expect(
                            helper,
                            !PodLining.working(rig.pod())
                                    && PodFitter.of(rig.pod()).by().isPresent(),
                            "the fitter is on watch, so the pilot does not line");
                    rig.press(3);
                })
                .thenIdle(EACH + 2)
                .thenExecute(() -> {
                    expect(helper, PodPress.of(rig.pod()).working(), "on watch with no lava the press is worked");
                    lavaUnder(helper, 3);
                })
                .thenIdle(LAY + 2)
                .thenExecute(() -> {
                    expect(helper, PodFitter.of(rig.pod()).laying(), "the fitter covers the lava");
                    expect(helper, !PodPress.of(rig.pod()).working(), "which ends the batch");
                    expect(
                            helper,
                            rig.click(3, PodMenu.PRESS_BRICK)
                                    .filter(PodPress.Halt.LINING.line()::equals)
                                    .isPresent(),
                            "and starts none");
                })
                .thenIdle(4 * LAY)
                .thenExecute(() -> {
                    rig.said(3, line("lining.pilot_works"));
                    rig.said(0, line("lining.fitter_works"));
                    expect(helper, !PodFitter.of(rig.pod()).laying(), "the lava is covered");
                    rig.press(3);
                })
                .thenSucceed();
    }

    /**
     * Lava comes down the shaft on a pod whose fitter is on watch, and the pilot climbs: nothing has been laid over the
     * roof, so the pod gets out. The test's sky is open, as its usual ceiling would stop the pod by itself.
     */
    @GameTest(maxTicks = 400, skyAccess = true)
    public void theWatchNeverShutsAClimbingPodIn(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        Rig rig = rig(helper, 4, 0, 24);
        int roof = shaft(helper, rig);
        double[] from = {0};
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    PodLining.toggle(rig.player(3));
                    setAbove(helper, new BlockPos(3, roof + 3, 3), Blocks.LAVA);
                })
                .thenWaitUntil(() -> expect(
                        helper,
                        PodLavaWatch.reading(rig.pod())
                                .filter(PodLavaWatch.State::above)
                                .isPresent(),
                        "the pod should read lava from above"))
                .thenIdle(3 * LAY)
                .thenExecute(() -> {
                    PodFitter.State watch = PodFitter.of(rig.pod());
                    expect(helper, watch.by().isPresent() && watch.above(), "it says what it leaves open: %s", watch);
                    from[0] = rig.pod().getY();
                    rig.crew().getFirst().setInput(Inputs.JUMP);
                })
                .thenIdle(80)
                .thenExecute(() -> {
                    double climbed = rig.pod().getY() - from[0];
                    expect(helper, climbed > 5, "the pod climbed %s blocks", climbed);
                })
                .thenSucceed();
    }

    /** Rock round the pod's bore, four blocks past its roof. Returns the row over the roof. */
    private static int shaft(GameTestHelper helper, Rig rig) {
        int roof = TOP + 1 + rig.pod().chassis().boreHeight();
        for (int y = TOP + 1; y <= roof + 4; y++) {
            for (int across = 1; across <= 6; across++) {
                for (BlockPos wall : List.of(
                        new BlockPos(across, y, 1),
                        new BlockPos(across, y, 6),
                        new BlockPos(1, y, across),
                        new BlockPos(6, y, across))) {
                    setAbove(helper, wall, Blocks.STONE);
                }
            }
        }
        return roof;
    }

    /** Lava over the pod is said for as long as it is there and two seconds more, though nothing is laid for it. */
    @GameTest(maxTicks = 400, skyAccess = true)
    public void lavaOverThePodIsSaidToBeLeftOpen(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        Rig rig = rig(helper, 4, 0, 24);
        int roof = shaft(helper, rig);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    PodLining.toggle(rig.player(3));
                    setAbove(helper, new BlockPos(3, roof + 3, 3), Blocks.LAVA);
                })
                .thenWaitUntil(() -> expect(helper, PodFitter.of(rig.pod()).above(), "%s", PodFitter.of(rig.pod())))
                .thenIdle(3 * LAY)
                .thenExecute(() -> {
                    PodFitter.State watch = PodFitter.of(rig.pod());
                    expect(helper, watch.above() && !watch.laying() && watch.used() == 0, "nothing is laid: %s", watch);
                    for (int y = roof; y <= roof + 4; y++) {
                        for (int x = 2; x <= 5; x++) {
                            for (int z = 2; z <= 5; z++) {
                                setAbove(helper, new BlockPos(x, y, z), Blocks.AIR);
                            }
                        }
                    }
                })
                .thenIdle(LAY + PodLavaWatchTuning.DEFAULT.scanEveryTicks())
                .thenExecute(() -> expect(helper, PodFitter.of(rig.pod()).above(), "gone, and still said"))
                .thenIdle(40 + 2 * LAY)
                .thenExecute(() -> expect(helper, !PodFitter.of(rig.pod()).above(), "then it is said no more"))
                .thenSucceed();
    }

    /** Lava in the floor of a pod over another's shaft: a brick there would shut the lower crew in. */
    @GameTest(maxTicks = 200, skyAccess = true)
    public void theWatchClosesNoFloorOverAnotherCrew(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        Rig rig = rig(helper, 4, 0, 24);
        hover(rig, 7);
        PodEntity lower = helper.spawn(PodRegistry.POD, POD_AT);
        TestCleanups.onFinish(helper, lower::discard);
        MockPlayer digger = MockPlayers.join(helper, "Below" + PLAYERS.incrementAndGet());
        TestCleanups.onFinish(helper, digger::leave);
        expect(helper, digger.player().startRiding(lower, true, false), "the digger could not board");
        BlockPos lava = new BlockPos(4, TOP + 1 + 7 - 1, 4);
        helper.startSequence()
                .thenIdle(3)
                .thenExecute(() -> {
                    PodLining.toggle(rig.player(3));
                    setAbove(helper, lava, Blocks.LAVA);
                })
                .thenIdle(3 * LAY)
                .thenExecute(() -> {
                    expect(helper, isLava(helper, lava), "over a crew the floor stays open");
                    digger.player().stopRiding();
                })
                .thenIdle(3 * LAY)
                .thenExecute(() -> expect(helper, !isLava(helper, lava), "over an empty pod it is covered"))
                .thenSucceed();
    }

    /** A pod in the air beside a passage of the bore's size, lava just inside it: the way in stays open. */
    @GameTest(maxTicks = 200, skyAccess = true)
    public void aFlyingPodIsNotWalledOffFromAPassage(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        Rig rig = rig(helper, 4, 0, 24);
        hover(rig, 6);
        BlockPos mouth = new BlockPos(6, TOP + 1 + 6, 3);
        helper.startSequence()
                .thenIdle(3)
                .thenExecute(() -> {
                    PodLining.toggle(rig.player(3));
                    setAbove(helper, mouth.east().below(), Blocks.STONE);
                    setAbove(helper, mouth.below(), Blocks.STONE);
                    setAbove(helper, mouth.east(), Blocks.LAVA);
                })
                .thenIdle(2 * LAY)
                .thenExecute(() -> {
                    expect(helper, isOpen(helper, mouth), "the passage's mouth should stay open");
                    // A pillar through it: too narrow for the pod now, so what stands by the lava is covered.
                    for (int y = -3; y <= 5; y++) {
                        setAbove(helper, mouth.south().above(y), Blocks.STONE);
                    }
                })
                .thenIdle(2 * LAY)
                .thenExecute(() -> expect(helper, !isOpen(helper, mouth), "beside a gap too small for it"))
                .thenSucceed();
    }

    /** Holds the pod in the air, {@code up} blocks over the rock. */
    private static void hover(Rig rig, int up) {
        rig.pod().setNoGravity(true);
        rig.pod().setPos(rig.pod().position().add(0, up, 0));
        rig.pod().setOnGround(false);
    }

    private static boolean isLava(GameTestHelper helper, BlockPos relative) {
        return helper.getLevel().getFluidState(helper.absolutePos(relative)).is(FluidTags.LAVA);
    }

    private static boolean isOpen(GameTestHelper helper, BlockPos relative) {
        return helper.getLevel().getBlockState(helper.absolutePos(relative)).isAir();
    }

    /** The shaft is taller than the test's structure, whose helper writes only inside it. */
    private static void setAbove(GameTestHelper helper, BlockPos relative, Block block) {
        helper.getLevel().setBlockAndUpdate(helper.absolutePos(relative), block.defaultBlockState());
    }

    /** With an empty rack each brick is out of the fitter's own pack. */
    @GameTest(maxTicks = 200)
    public void theWatchTakesBrickFromThePackOnceTheRackIsEmpty(GameTestHelper helper) {
        Rig rig = rig(helper, 4, 0, 1);
        rig.player(3).getInventory().add(new ItemStack(SlagBrick.item(), 5));
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    PodLining.toggle(rig.player(3));
                    lavaUnder(helper, 3);
                })
                .thenIdle(5 * LAY)
                .thenExecute(() -> {
                    int packed = rig.player(3).getInventory().countItem(SlagBrick.item());
                    int laid = PodFitter.of(rig.pod()).used();
                    expect(
                            helper,
                            laid >= 3 && rig.bricks() == 0 && packed == 5 - (laid - 1),
                            "%s laid, %s in the rack and %s in the pack",
                            laid,
                            rig.bricks(),
                            packed);
                })
                .thenSucceed();
    }

    /** The dead keep their seat until they respawn. */
    @GameTest(maxTicks = 200)
    public void aDeadFitterCoversNothing(GameTestHelper helper) {
        Rig rig = rig(helper, 4, 0, 16);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    PodLining.toggle(rig.player(3));
                    rig.player(3).setHealth(0);
                    lavaUnder(helper, 3);
                })
                .thenIdle(3 * LAY)
                .thenExecute(() -> {
                    expect(helper, rig.bricks() == 16, "%s bricks of 16 are left", rig.bricks());
                    expect(helper, PodFitter.of(rig.pod()).by().isEmpty(), "their watch is over");
                })
                .thenSucceed();
    }

    /** What ended the batch stays on the bar, and what the watch does stays on the readouts long enough to read. */
    @GameTest(maxTicks = 200)
    public void theReasonABatchEndedAndTheCoveringStayReadable(GameTestHelper helper) {
        Rig rig = rig(helper, 4, FULL_HOPPER, 16);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    PodLining.toggle(rig.player(3));
                    rig.press(3);
                })
                .thenIdle(EACH + 2)
                .thenExecute(() -> lavaUnder(helper, 1))
                .thenWaitUntil(() -> expect(helper, !PodPress.of(rig.pod()).working(), "the lava should end the batch"))
                .thenIdle(2 * LAY)
                .thenExecute(() -> {
                    PodFitter.State watch = PodFitter.of(rig.pod());
                    expect(helper, !watch.laying() && watch.shown(), "covered, and still said: %s", watch);
                    String last =
                            rig.crew().get(3).actionBarMessages().getLast().getString();
                    expect(
                            helper,
                            last.endsWith(PodPress.Halt.LINING.line().getString()),
                            "the bar should still say why the batch ended, not '%s'",
                            last);
                })
                .thenIdle(40)
                .thenExecute(() -> expect(helper, !PodFitter.of(rig.pod()).shown(), "then it is said no more"))
                .thenSucceed();
    }

    @GameTest(maxTicks = 100)
    public void storesThatCannotBeReadAreNamedAndNotCalledEmpty(GameTestHelper helper) {
        Rig rig = rig(helper, 4, 0, 16);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    UnreadableChecks.makeUnreadable(rig.pod(), PodLining.STATE);
                    PodLining.toggle(rig.player(3));
                    expect(helper, PodFitter.of(rig.pod()).by().isEmpty(), "no watch starts");
                })
                .thenIdle(3)
                .thenExecute(() -> rig.said(3, line("press.unreadable")))
                .thenSucceed();
    }

    /** {@code cells} of lava in the ring under the pod's feet, shut in by rock. */
    private static void lavaUnder(GameTestHelper helper, int cells) {
        for (int z = 2; z < 2 + cells; z++) {
            helper.setBlock(new BlockPos(6, TOP, z), Blocks.LAVA);
        }
    }

    /** With no brick, no power or no longer in the seat, the watch ends, and says why while they sit there. */
    @GameTest(maxTicks = 200)
    public void theWatchEndsWithTheBricksThePowerOrTheSeat(GameTestHelper helper) {
        Rig rig = rig(helper, 4, 0, 0);
        Component out = line("lining.out");
        Component shut = line("lining.out_shut");
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    PodLining.toggle(rig.player(3));
                    expect(helper, PodFitter.of(rig.pod()).by().isEmpty(), "with no brick no watch starts");
                    expect(helper, PodLining.of(rig.pod()).dry(), "and the readout says the pod is out of brick");
                    PodLining.modify(rig.pod(), state -> state.racking(1));
                    PodLining.toggle(rig.player(3));
                    expect(
                            helper,
                            PodFitter.of(rig.pod()).by().isPresent()
                                    && !PodLining.of(rig.pod()).dry(),
                            "with one it does");
                    helper.setBlock(new BlockPos(6, TOP, 2), Blocks.LAVA);
                    helper.setBlock(new BlockPos(6, TOP, 5), Blocks.LAVA);
                })
                .thenIdle(3 * LAY)
                .thenExecute(() -> {
                    expect(
                            helper,
                            PodFitter.of(rig.pod()).by().isEmpty()
                                    && PodLining.of(rig.pod()).dry(),
                            "out of brick at the second lava");
                    long said = rig.crew().get(3).actionBarMessages().stream()
                            .map(Component::getString)
                            .filter(text -> text.equals(out.getString()) || text.equals(shut.getString()))
                            .count();
                    expect(helper, said == 2, "told each time, %s", said);
                    PodLining.modify(rig.pod(), state -> state.racking(8));
                    PodLining.toggle(rig.player(3));
                    rig.player(3).stopRiding();
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    expect(helper, PodFitter.of(rig.pod()).by().isEmpty(), "off the pod nobody is on watch");
                    rig.player(3).startRiding(rig.pod(), true, false);
                    PodLining.toggle(rig.player(3));
                    expect(helper, PodFitter.of(rig.pod()).by().isPresent(), "aboard again they start it again");
                    rig.pod().setFuel(0f);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    expect(helper, PodFitter.of(rig.pod()).by().isEmpty(), "with no power it ends");
                    rig.said(3, line("lining.no_power"));
                })
                .thenSucceed();
    }

    /** What a lone pilot of a four-seat pod has is what a Mole's has: the whole ring, the press at rest, their R. */
    @GameTest(maxTicks = 200)
    public void aLonePilotLinesAndPressesAsInAnyPod(GameTestHelper helper) {
        Rig rig = rig(helper, 1, FULL_HOPPER, 16);
        helper.startSequence()
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    PodLining.toggle(rig.player(0));
                    expect(helper, PodLining.working(rig.pod()), "the pilot lines by hand");
                    PodLining.toggle(rig.player(0));
                    rig.press(0);
                })
                .thenIdle(BATCH * EACH + 2)
                .thenExecute(() -> expect(helper, !PodPress.of(rig.pod()).working(), "and presses a batch"))
                .thenSucceed();
    }
}
