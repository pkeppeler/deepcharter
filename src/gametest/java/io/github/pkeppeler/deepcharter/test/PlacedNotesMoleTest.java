package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.HALL;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.HIGH;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.air;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.fillUnder;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.hoveringPod;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.inHall;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.lookUntil;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.neverSet;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.neverSetBy;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.neverWhereSomebodyStands;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.stand;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.waiting;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.water;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.writeOffline;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Limpet;
import io.github.pkeppeler.deepcharter.creature.Limpets;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.handbook.placed.MoleRadioPayload;
import io.github.pkeppeler.deepcharter.handbook.placed.NotePlacer;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesData;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesTuning;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.NoteHall.Scene;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for MOLE-0117, the wreck of Hal's that the server sets as a crew comes (#2760, ADR 0326): where it
 * may stand, its log and its radio, and who is led to it.
 */
public class PlacedNotesMoleTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 2_000;
    /** Past the halls of {@link PlacedNotesTest}. */
    private static final int FIRST = 40;

    private static final Identifier T27 = Identifier.fromNamespaceAndPath("deepcharter", "t27");

    /** MOLE-0117 whole on the floor, one lamp lit; its log opens from any side. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void halsMoleLiesInTheDarkWithItsLogInIt(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, FIRST, PlacedNote.MOLE, water(), made -> scene[0] = made);
        lookUntil(helper, scene, PlacedNote.MOLE, there -> {
            BlockPos corner = there.at(PlacedNote.MOLE);
            List<BlockPos> cells = BlockPos.betweenClosedStream(
                            there.middle().offset(-HALL, 0, -HALL),
                            there.middle().offset(HALL, HIGH, HALL))
                    .filter(at -> there.level().getBlockState(at).is(LayerBlocks.MOLE_0117))
                    .map(BlockPos::immutable)
                    .toList();
            expect(helper, cells.size() == 12 && cells.contains(corner), "twelve cells, not %s", cells);
            for (BlockPos at : cells) {
                BlockState state = there.level().getBlockState(at);
                expect(helper, state.getFluidState().isSource(), "water stands in it: %s", state);
                expect(helper, state.getDestroySpeed(there.level(), at) < 0, "nothing breaks it: %s", state);
            }
            List<Integer> lit = cells.stream()
                    .map(at -> there.level().getBlockState(at).getLightEmission())
                    .filter(light -> light > 0)
                    .toList();
            expect(helper, lit.size() == 1 && lit.getFirst() < 10, "one small lamp burns on it, not %s", lit);
            // A way round it on every side, for a pod too.
            for (BlockPos at : BlockPos.betweenClosed(corner.offset(-2, 1, -2), corner.offset(3, 3, 3))) {
                expect(
                        helper,
                        cells.contains(at) || there.level().getBlockState(at).is(Blocks.WATER),
                        "nobody is shut in beside it: %s at %s",
                        there.level().getBlockState(at),
                        at);
            }
            // Dug away from the side and from below, it hangs there and closes nothing.
            BlockPos.betweenClosed(corner.offset(-4, -4, -1), corner.offset(4, -1, 2))
                    .forEach(at -> there.level().setBlock(at, air(), Block.UPDATE_CLIENTS));
            for (BlockPos at : cells) {
                expect(helper, there.level().getBlockState(at).is(LayerBlocks.MOLE_0117), "%s has come down", at);
            }
            MockPlayer mock = there.mock();
            // arrived-ok: as in inHall
            mock.teleportTo(there.level(), Vec3.atBottomCenterOf(corner.offset(-3, 0, 0)), 0f, 0f);
            BlockPos last = cells.getLast();
            mock.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
            InteractionResult towed = there.level()
                    .getBlockState(last)
                    .useItemOn(
                            mock.player().getMainHandItem(),
                            there.level(),
                            mock.player(),
                            InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(last), Direction.UP, last, false));
            expect(helper, towed.consumesAction(), "a tow cable takes no hold: %s", towed);
            expect(
                    helper,
                    Notes.foundFor(there.level().getServer(), mock.player().getUUID())
                            .isEmpty(),
                    "and does not open the log");
            openLog(helper, there, last);
            helper.succeed();
        });
    }

    /** Nothing can break its cells, so it never comes over a pod, or a creature. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void halsMoleIsNeverSetOverSomebody(GameTestHelper helper) {
        neverWhereSomebodyStands(helper, FIRST + 6, PlacedNote.MOLE, 13, 5, 4);
    }

    /**
     * In a hall with room for one Mole, and somebody two blocks past its far side: it is not set, for a body goes round
     * it there.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void halsMoleKeepsTwoBlocksFromWhoeverIsThere(GameTestHelper helper) {
        Scene[] room = {null};
        BlockPos corner = new BlockPos(6, 0, -1);
        inHall(helper, FIRST + 7, PlacedNote.MOLE, water(), made -> {
            ServerLevel level = made.level();
            BlockPos middle = made.middle();
            RoomCarver.carve(
                    level, middle.offset(-HALL, 0, -HALL), middle.offset(HALL, HIGH - 1, HALL), fillUnder(made));
            // The Mole's two by two with two blocks round it; then the way down with a look in from there, block by
            // block, for a second room would be sealed off from the first.
            BlockPos at = middle.offset(corner);
            RoomCarver.carve(level, at.offset(-2, 0, -2), at.offset(3, HIGH - 1, 3), water());
            BlockPos.betweenClosed(middle, middle.offset(3, HIGH - 1, 0))
                    .forEach(cell -> level.setBlock(cell, water(), Block.UPDATE_CLIENTS));
            room[0] = made;
        });
        neverSetBy(
                helper,
                room,
                PlacedNote.MOLE,
                made -> List.of(
                        stand(helper, made.level(), made.middle().offset(corner).offset(3, 0, 3))));
    }

    /** Shafts four blocks apart under the whole hall, each deeper than the rock that is asked for: nowhere is left. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void halsMoleIsNeverSetOverAShaft(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, FIRST + 1, PlacedNote.MOLE, water(), made -> {
            fillUnder(made);
            for (int dx = -HALL; dx <= HALL; dx += 4) {
                for (int dz = -HALL; dz <= HALL; dz += 4) {
                    // Closed over by a block, as a drift is that nobody sees from the hall.
                    BlockPos.betweenClosed(
                                    made.middle().offset(dx, -5, dz),
                                    made.middle().offset(dx, -3, dz))
                            .forEach(at -> made.level().setBlock(at, water(), Block.UPDATE_CLIENTS));
                }
            }
            scene[0] = made;
        });
        neverSet(helper, scene, PlacedNote.MOLE, "it would close a shaft");
    }

    /** Deeper down than the ground is read, by the map of whoever was there. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void halsMoleIsNeverSetOverADriftFarBelow(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(
                helper,
                FIRST + 2,
                PlacedNote.MOLE,
                water(),
                made -> helper.runAfterDelay(20, () -> {
                    fillUnder(made);
                    ExploredProbe.dug(
                            made.mock().player(),
                            BlockPos.betweenClosedStream(
                                            made.middle().offset(-HALL, -12, -HALL),
                                            made.middle().offset(HALL, -12, HALL))
                                    .map(BlockPos::immutable)
                                    .toList());
                    scene[0] = made;
                }));
        neverSet(helper, scene, PlacedNote.MOLE, "somebody has been under it");
    }

    /**
     * By the maps of two who are offline, and dug far below the hall: one a few shafts under its west half, a map that
     * is gone through; one a cave under the rest, of more cells than the ground under a Mole, which is gone through
     * then.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void halsMoleIsNeverSetOverWhatSomebodyOfflineDug(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, FIRST + 8, PlacedNote.MOLE, water(), made -> {
            fillUnder(made);
            BlockPos deep = made.middle().below(40);
            int floor = TestLayers.band(made.level(), PlacedNote.MOLE.layer()).minY();
            expect(helper, deep.getY() > floor, "%s is in the layer, over %s", deep, floor);
            ExploredProbe shafts = ExploredProbe.empty(made.level());
            for (int dx = -HALL; dx <= 0; dx += 4) {
                for (int dz = -HALL; dz <= HALL; dz += 4) {
                    shafts.stoodIn(deep.offset(dx, 0, dz), 0);
                }
            }
            writeOffline(helper, shafts);
            ExploredProbe cave = ExploredProbe.empty(made.level());
            BlockPos.betweenClosed(deep.offset(0, 0, -HALL), deep.offset(HALL, HIGH, HALL))
                    .forEach(at -> cave.stoodIn(at, 0));
            writeOffline(helper, cave);
            scene[0] = made;
        });
        neverSet(helper, scene, PlacedNote.MOLE, "somebody has been under it");
    }

    /** Nothing hunts by MOLE-0117: limpets come for a pod there only when it is gone. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void limpetsKeepOffHalsMole(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, FIRST + 5, PlacedNote.MOLE, water(), made -> scene[0] = made);
        lookUntil(helper, scene, PlacedNote.MOLE, there -> {
            ServerLevel level = there.level();
            PodEntity pod = locating(helper, there, there.mock(), there.middle().above(2), 1);
            AABB hall = new AABB(there.middle()).inflate(HALL + 2);
            Runnable send = () -> {
                for (int each = 0; each < 20; each++) {
                    Limpets.send(level, pod, RandomSource.create(each));
                }
            };
            TestCleanups.onFinish(
                    helper,
                    () -> level.getEntities(CreatureRegistry.LIMPET, hall, limpet -> true)
                            .forEach(Limpet::discard));
            // The entities of the hall's chunks are there from the tick on in which they tick.
            helper.startSequence()
                    .thenIdle(5)
                    .thenExecute(send)
                    .thenIdle(2)
                    .thenExecute(() -> expect(
                            helper,
                            level.getEntities(CreatureRegistry.LIMPET, hall, limpet -> true)
                                    .isEmpty(),
                            "one comes by the Mole"))
                    .thenExecute(
                            () -> WorldData.with(level.getServer(), PlacedNotesData.TYPE, new PlacedNotesData(), send))
                    .thenIdle(2)
                    .thenExecute(() -> expect(
                            helper,
                            !level.getEntities(CreatureRegistry.LIMPET, hall, limpet -> true)
                                    .isEmpty(),
                            "and without it, one does"))
                    .thenSucceed();
        });
    }

    /**
     * The Mole's radio, by a clock of the test's own: three rounds a minute apart while somebody is near, silence for
     * five minutes, whoever leaves and comes back, then again; and none once its log is filed.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void halsRadioComesInRoundsUntilHisLogIsFiled(GameTestHelper helper) {
        PlacedNotesTuning tuning = PlacedNotesTuning.DEFAULT;
        Scene[] scene = {null};
        inHall(helper, FIRST + 3, PlacedNote.MOLE, water(), made -> scene[0] = made);
        lookUntil(helper, scene, PlacedNote.MOLE, there -> {
            MockPlayer mock = there.mock();
            BlockPos corner = there.at(PlacedNote.MOLE);
            Vec3 by = Vec3.atBottomCenterOf(corner.offset(-3, 0, 0));
            Vec3 aStepOut = by.add(0, tuning.hearBlocks() + 4, 0);
            Vec3 away = by.add(0, tuning.hearLeaves() + 8, 0);
            // The look in which they meet the Mole does nothing else.
            mock.player().snapTo(by);
            there.look();
            // A placer that has heard of nobody yet: who came down here was near already.
            NotePlacer placer = new NotePlacer(there.level());
            mock.announceChannel(MoleRadioPayload.TYPE);
            GameTestSequence steps = helper.startSequence();
            Rounds rounds = new Rounds(helper, there, placer, steps);
            int minute = tuning.hearRound();
            int silence = tuning.hearAgain();

            rounds.at(away, 0, 0, "out of its reach");
            rounds.at(by, 100, 1, "as they come near");
            rounds.at(by, 100 + minute - 1, 1, "within the minute");
            rounds.at(by, 100 + minute, 2, "after a minute");
            rounds.at(by, 100 + 2L * minute, 3, "after another");
            long last = 100 + 2L * minute;
            rounds.at(by, last + minute, 3, "three are all of one visit");
            rounds.at(by, last + silence - 1, 3, "in the five minutes");
            rounds.at(by, last + silence, 4, "after them");

            long cut = last + silence;
            rounds.at(aStepOut, cut + 10, 4, "a step out of its reach");
            rounds.at(by, cut + minute, 5, "costs them no round");

            cut += minute;
            rounds.at(away, cut + 20, 5, "they leave");
            rounds.at(by, cut + 40, 5, "and are back at once");
            rounds.at(by, cut + minute, 5, "the visit was over");
            rounds.at(by, cut + silence, 6, "a new one after the five minutes");

            steps.thenExecute(() -> openLog(helper, there, corner));
            rounds.at(by, cut + silence + 60, 6, "filed in the middle of a round");
            rounds.at(by, cut + silence + minute, 6, "no second round after that");
            rounds.at(by, cut + 2L * silence, 6, "nor another visit");
            steps.thenSucceed();
        });
    }

    /** One look at a time of the test's own, and how many rounds the crew has heard by then. */
    private record Rounds(GameTestHelper helper, Scene scene, NotePlacer placer, GameTestSequence steps) {
        void at(Vec3 place, long now, int heard, String when) {
            steps.thenExecute(() -> {
                        scene.mock().player().snapTo(place);
                        placer.look(List.of(scene.mock().player()), now);
                    })
                    .thenIdle(3) // tick-wait: the mock reads what it was sent on its own tick
                    .thenExecute(() -> {
                        int rounds = crackles(scene.mock());
                        expect(helper, rounds == heard, "%s: %s rounds, not %s", when, rounds, heard);
                    });
        }
    }

    private static int crackles(MockPlayer mock) {
        return mock.payloadsOf(MoleRadioPayload.class).size();
    }

    /**
     * The wreck locator names MOLE-0117 from Hal's last message until his log is filed, each crew for itself, also one
     * that is served by the Mole of another. It is called neither unowned nor anybody's, and a nearer wreck comes
     * first.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aWreckLocatorNamesHalsMoleWhileItsCrewLooksForIt(GameTestHelper helper) {
        Scene[] scene = {null};
        MockPlayer[] second = {null};
        CharterId[] other = {null};
        inHall(helper, FIRST + 4, PlacedNote.MOLE, water(), made -> scene[0] = made);
        lookUntil(helper, scene, PlacedNote.MOLE, there -> {
            ServerLevel level = there.level();
            MinecraftServer server = level.getServer();
            BlockPos mole = there.at(PlacedNote.MOLE);
            Vec3 by = Vec3.atBottomCenterOf(mole.offset(-3, 1, 0));
            second[0] = waiting(helper, level, "Second", by);
            other[0] = TestCharters.found(helper, server, second[0].player());
        });
        TestTicks.each(helper, () -> {
            // The second crew's maps have to be read too: until then the placer looks for nothing.
            if (second[0] == null || !Scene.isReady(scene)) {
                return;
            }
            theSecondCrewIsServedAndBothAreLed(helper, scene[0], second[0], other[0]);
            helper.succeed();
        });
    }

    private static void theSecondCrewIsServedAndBothAreLed(
            GameTestHelper helper, Scene there, MockPlayer second, CharterId other) {
        ServerLevel level = there.level();
        MinecraftServer server = level.getServer();
        BlockPos mole = there.at(PlacedNote.MOLE);
        for (int look = 0; look < 4; look++) {
            there.placer().look(List.of(second.player()), level.getGameTime());
        }
        expect(
                helper,
                PlacedNotesData.placeOf(server, other, PlacedNote.MOLE)
                        .map(place -> place.sheet().at().pos())
                        .equals(Optional.of(mole)),
                "one Mole serves both crews");

        // A crew in Black Water has had the message: here nobody has yet.
        WorldData.with(server, TransmissionData.TYPE, new TransmissionData(), () -> {
            PodEntity ours = locating(helper, there, there.mock(), mole.offset(-6, 2, 0), 1);
            PodEntity theirs = locating(helper, there, second, mole.offset(0, 2, -6), 2);
            expectNoMole(helper, ours, "before Hal's last message");
            Transmissions.fire(server, there.charter(), T27);
            expectMole(helper, ours, mole);
            expectNoMole(helper, theirs, "the other crew has not had the message");
            Transmissions.fire(server, other, T27);
            expectMole(helper, theirs, mole);

            wreck(helper, there, mole.offset(-14, 2, 0));
            expectMole(helper, ours, mole);
            wreck(helper, there, mole.offset(-9, 2, 0));
            WreckLocator.Reading nearer = WreckLocator.locate(level, ours);
            expect(
                    helper,
                    nearer.whose() == WreckLocator.Whose.OWN && nearer.dx() == -3,
                    "their own wreck, nearer, comes first: %s",
                    nearer);

            Notes.fileFor(server, there.charter(), Notes.id(18));
            WreckLocator.Reading after = WreckLocator.locate(level, ours);
            expect(
                    helper,
                    after.whose() == WreckLocator.Whose.OWN,
                    "with his log filed only the wreck is left: %s",
                    after);
            expectMole(helper, theirs, mole);
        });
    }

    private static void openLog(GameTestHelper helper, Scene scene, BlockPos side) {
        scene.level()
                .getBlockState(side)
                .useWithoutItem(
                        scene.level(),
                        scene.mock().player(),
                        new BlockHitResult(Vec3.atCenterOf(side), Direction.UP, side, false));
        expect(
                helper,
                Notes.foundFor(scene.level().getServer(), scene.mock().player().getUUID())
                        .equals(List.of(Notes.id(18))),
                "its log is filed");
    }

    private static PodEntity locating(GameTestHelper helper, Scene scene, MockPlayer owner, BlockPos at, int tier) {
        PodEntity pod = hoveringPod(helper, scene.level(), at);
        scene.level().addFreshEntity(pod);
        ScannerPods.fit(scene.level().getServer(), owner.player(), pod, ComponentTrack.LOCATOR, tier);
        return pod;
    }

    /** A wreck of the first crew's. */
    private static void wreck(GameTestHelper helper, Scene scene, BlockPos at) {
        PodEntity pod = hoveringPod(helper, scene.level(), at);
        PodComponents.register(pod, scene.charter());
        pod.setHull(0f);
        scene.level().addFreshEntity(pod);
    }

    private static void expectMole(GameTestHelper helper, PodEntity pod, BlockPos mole) {
        WreckLocator.Reading reading = WreckLocator.locate((ServerLevel) pod.level(), pod);
        BlockPos to = mole.subtract(pod.blockPosition());
        expect(
                helper,
                reading.whose() == WreckLocator.Whose.MOLE_0117
                        && new BlockPos(reading.dx(), reading.dy(), reading.dz()).equals(to),
                "it names MOLE-0117 at %s: %s",
                to,
                reading);
        expect(helper, reading.chassis().isEmpty() && reading.hold().isEmpty(), "and says no more of it: %s", reading);
    }

    private static void expectNoMole(GameTestHelper helper, PodEntity pod, String when) {
        WreckLocator.Reading reading = WreckLocator.locate((ServerLevel) pod.level(), pod);
        expect(helper, reading.whose() != WreckLocator.Whose.MOLE_0117, "%s: %s", when, reading);
    }
}
