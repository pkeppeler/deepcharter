package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.clearFloor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.foundTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectRefused;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.ItemSpawns;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1681: at the hangar console a charter moves its parts from one of its parked pods to its
 * bigger one (SPEC section 7, "parts move over when you change chassis"). Each track's better part ends on the bigger
 * pod and the part it displaces goes back to the smaller one, so nothing drops, nothing is lost, and every part keeps
 * its charter and serial. A part above the bigger chassis' cap works capped there, and the console says so.
 */
public class MovePartsTest {
    private static final int MAX_TICKS = 200;
    /** Ticks after which the mock has recorded what the server told it. */
    private static final int MESSAGE_TICKS = 4;

    private static PodEntity podOf(
            GameTestHelper helper, EntityType<PodEntity> type, Vec3 relative, Optional<CharterId> owner) {
        PodEntity pod = helper.spawn(type, relative);
        owner.ifPresent(charter -> PodComponents.register(pod, charter));
        return pod;
    }

    private static PartLabel fit(GameTestHelper helper, PodEntity pod, ComponentTrack track, int tier, CharterId by) {
        PodComponents.install(pod, ComponentItems.mint(server(helper), track, tier, by));
        return PodComponents.partOf(pod, track).orElseThrow();
    }

    private static Map<ComponentTrack, PartLabel> partsOf(PodEntity pod) {
        Map<ComponentTrack, PartLabel> parts = new EnumMap<>(ComponentTrack.class);
        for (ComponentTrack track : ComponentTrack.values()) {
            PodComponents.partOf(pod, track).ifPresent(label -> parts.put(track, label));
        }
        return parts;
    }

    /** True when a line the player was told on the action bar carries {@code key} anywhere in it. */
    private static boolean told(MockPlayer mock, String key) {
        return mock.actionBarMessages().stream()
                .flatMap(MovePartsTest::flatten)
                .anyMatch(part -> part.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals(key));
    }

    /** The first argument of the part of a line the player was told that carries {@code key}, if any. */
    private static Optional<Object> firstArgument(MockPlayer mock, String key) {
        return mock.actionBarMessages().stream()
                .flatMap(MovePartsTest::flatten)
                .map(Component::getContents)
                .filter(contents -> contents instanceof TranslatableContents translatable
                        && translatable.getKey().equals(key))
                .map(contents -> ((TranslatableContents) contents).getArgs()[0])
                .findFirst();
    }

    private static Stream<Component> flatten(Component message) {
        return Stream.concat(Stream.of(message), message.getSiblings().stream().flatMap(MovePartsTest::flatten));
    }

    /** The litres in the pod's tank. */
    private static float litres(PodEntity pod) {
        return pod.fuel()
                / PodTuning.DEFAULT.shell().fullFuel()
                * PodStats.of(pod).tankLitres();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aFullSetMovesFromAMoleToAProspectorAndTheDisplacedPartsGoBack(GameTestHelper helper) {
        withFreshWorld(helper, () -> {
            foundTheHangar(helper);
            MockPlayer pilot = member(helper, "Mover");
            BlockPos console = console(helper, pilot);
            CharterId charter = charterOf(helper, pilot).id();
            MockPlayer outsider = member(helper, "Outsider");
            CharterId other = charterOf(helper, outsider).id();

            PodEntity mole = podOf(helper, PodRegistry.POD, new Vec3(3.5, 2, 6.5), Optional.of(charter));
            PodEntity prospector = podOf(helper, PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 6.5), Optional.of(charter));
            // A full set on the Mole: tier 2 on every track (its cap), an over-cap tier 3 engine bought for a
            // bigger chassis, and a tier 4 hull, which is over the Prospector's cap too.
            for (ComponentTrack track : ComponentTrack.values()) {
                int tier = switch (track) {
                    case ENGINE -> 3;
                    case HULL -> 4;
                    // enum-default: every other track takes the Mole's cap, or its best tier when that is lower
                    default -> Math.min(Chassis.MOLE.tierCap(), track.maxTier());
                };
                fit(helper, mole, track, tier, charter);
            }
            // The Prospector's own parts: a worse drill, which goes back to the Mole; a better radiator, which
            // stays; and another charter's void cargo bay, which goes back to the Mole and stays void.
            PartLabel ownDrill = fit(helper, prospector, ComponentTrack.DRILL, 1, charter);
            PartLabel ownRadiator = fit(helper, prospector, ComponentTrack.RADIATOR, 3, charter);
            PartLabel voidBay = fit(helper, prospector, ComponentTrack.CARGO_BAY, 1, other);
            Map<ComponentTrack, PartLabel> moleBefore = partsOf(mole);

            // Only what the move spawns inside this test counts: a neighbouring test's drop may lie nearby (#1980).
            ItemSpawns moveDrops = ItemSpawns.start(helper, helper.getBounds());
            expectDone(helper, act(pilot.player(), console, HangarTerminal.MOVE_PARTS), "moving the parts");
            Map<String, Integer> dropped = moveDrops.stop();

            Map<ComponentTrack, PartLabel> onProspector = partsOf(prospector);
            Map<ComponentTrack, PartLabel> onMole = partsOf(mole);
            for (ComponentTrack track : ComponentTrack.values()) {
                PartLabel expected = track == ComponentTrack.RADIATOR ? ownRadiator : moleBefore.get(track);
                expect(
                        helper,
                        Optional.ofNullable(expected).equals(Optional.ofNullable(onProspector.get(track))),
                        "the Prospector's %s should be %s (tier, charter and serial kept), it is %s",
                        track.id(),
                        expected,
                        onProspector.get(track));
            }
            Map<ComponentTrack, PartLabel> expectedOnMole = new EnumMap<>(ComponentTrack.class);
            expectedOnMole.put(ComponentTrack.DRILL, ownDrill);
            expectedOnMole.put(ComponentTrack.CARGO_BAY, voidBay);
            expectedOnMole.put(ComponentTrack.RADIATOR, moleBefore.get(ComponentTrack.RADIATOR));
            expect(
                    helper,
                    onMole.equals(expectedOnMole),
                    "the Mole should keep stock parts but for the displaced drill and cargo bay and its own radiator,"
                            + " %s; it holds %s",
                    expectedOnMole,
                    onMole);
            expect(
                    helper,
                    PodComponents.effectiveTier(prospector, ComponentTrack.ENGINE) == 3
                            && PodComponents.effectiveTier(prospector, ComponentTrack.HULL) == 3,
                    "the engine works at tier 3 on the Prospector and the tier 4 hull is capped at 3: engine %s, hull %s",
                    PodComponents.effectiveTier(prospector, ComponentTrack.ENGINE),
                    PodComponents.effectiveTier(prospector, ComponentTrack.HULL));
            expect(
                    helper,
                    PodComponents.effectiveTier(mole, ComponentTrack.CARGO_BAY) == 0
                            && PodComponents.effectiveTier(mole, ComponentTrack.DRILL) == 1,
                    "the void cargo bay stays void on the Mole and the old drill works: bay %s, drill %s",
                    PodComponents.effectiveTier(mole, ComponentTrack.CARGO_BAY),
                    PodComponents.effectiveTier(mole, ComponentTrack.DRILL));
            expect(helper, dropped.isEmpty(), "a move drops no part, it dropped %s", moveDrops.spawns());
            helper.runAfterDelay(MESSAGE_TICKS, () -> {
                expect(
                        helper,
                        told(pilot, "deepcharter.hangar.moved")
                                && told(pilot, "deepcharter.hangar.moved.back")
                                && firstArgument(pilot, "deepcharter.hangar.moved.capped")
                                        .equals(Optional.of(1L)),
                        "the console says what moved, what went back and that one part (the hull) is held to a cap;"
                                + " the pilot was told %s",
                        pilot.actionBarMessages());
                long confirms = pilot.soundsHeard().stream()
                        .filter(DeepSound.UI_CONFIRM.event().location()::equals)
                        .count();
                expect(helper, confirms == 1, "a move should sound once, the pilot heard %s", pilot.soundsHeard());
                mole.discard();
                prospector.discard();
                clearFloor(helper);
                helper.succeed();
            });
        });
    }

    /**
     * #2164: a Prospector's parts move up to a Badger, whose cap is 4. A tier 4 drill that worked at 3 on the
     * Prospector works at 4 on the Badger, a tier 5 hull is held to 4 there, and the Prospector flies on stock parts.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aProspectorsPartsMoveUpToABadgerWhereATierFourWorksInFull(GameTestHelper helper) {
        withFreshWorld(helper, () -> {
            foundTheHangar(helper);
            MockPlayer pilot = member(helper, "BadgerMover");
            BlockPos console = console(helper, pilot);
            CharterId charter = charterOf(helper, pilot).id();
            PodEntity prospector = podOf(helper, PodRegistry.PROSPECTOR, new Vec3(3.5, 2, 6.5), Optional.of(charter));
            PodEntity badger = podOf(helper, PodRegistry.BADGER, new Vec3(9, 2, 7), Optional.of(charter));
            PartLabel drill = fit(helper, prospector, ComponentTrack.DRILL, 4, charter);
            PartLabel hull = fit(helper, prospector, ComponentTrack.HULL, 5, charter);
            PartLabel engine = fit(helper, prospector, ComponentTrack.ENGINE, 3, charter);
            expect(
                    helper,
                    PodComponents.effectiveTier(prospector, ComponentTrack.DRILL) == 3,
                    "a tier 4 drill works at tier 3 on the Prospector, at %s",
                    PodComponents.effectiveTier(prospector, ComponentTrack.DRILL));

            expectDone(helper, act(pilot.player(), console, HangarTerminal.MOVE_PARTS), "moving the parts");

            Map<ComponentTrack, PartLabel> onBadger = partsOf(badger);
            expect(
                    helper,
                    drill.equals(onBadger.get(ComponentTrack.DRILL))
                            && hull.equals(onBadger.get(ComponentTrack.HULL))
                            && engine.equals(onBadger.get(ComponentTrack.ENGINE)),
                    "the drill, hull and engine move to the Badger with their charter and serials, it holds %s",
                    onBadger);
            expect(
                    helper,
                    PodComponents.effectiveTier(badger, ComponentTrack.DRILL) == 4
                            && PodComponents.effectiveTier(badger, ComponentTrack.HULL) == 4
                            && PodComponents.effectiveTier(badger, ComponentTrack.ENGINE) == 3,
                    "on the Badger the drill works at 4, the tier 5 hull at its cap of 4 and the engine at 3:"
                            + " drill %s, hull %s, engine %s",
                    PodComponents.effectiveTier(badger, ComponentTrack.DRILL),
                    PodComponents.effectiveTier(badger, ComponentTrack.HULL),
                    PodComponents.effectiveTier(badger, ComponentTrack.ENGINE));
            expect(
                    helper,
                    partsOf(prospector).isEmpty(),
                    "the Prospector keeps its stock parts, it holds %s",
                    partsOf(prospector));
            helper.runAfterDelay(MESSAGE_TICKS, () -> {
                expect(
                        helper,
                        told(pilot, "deepcharter.hangar.moved")
                                && firstArgument(pilot, "deepcharter.hangar.moved.capped")
                                        .equals(Optional.of(1L)),
                        "the console says the parts moved and one (the hull) is held to the cap; the pilot was told %s",
                        pilot.actionBarMessages());
                prospector.discard();
                badger.discard();
                clearFloor(helper);
                helper.succeed();
            });
        });
    }

    /**
     * #1878: the strongbox moves as a part, but what is in its slots stays in the pod it left, and the console says so
     * in chat, naming that pod.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aMovedStrongboxLeavesItsContentsAndTheConsoleSaysSo(GameTestHelper helper) {
        withFreshWorld(helper, () -> {
            foundTheHangar(helper);
            MockPlayer pilot = member(helper, "Boxer");
            BlockPos console = console(helper, pilot);
            CharterId charter = charterOf(helper, pilot).id();
            PodEntity mole = podOf(helper, PodRegistry.POD, new Vec3(3.5, 2, 6.5), Optional.of(charter));
            PodEntity prospector = podOf(helper, PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 6.5), Optional.of(charter));
            fit(helper, mole, ComponentTrack.STRONGBOX, 1, charter);
            mole.setAttached(
                    PodStrongbox.STATE, Versioned.of(PodStrongbox.EMPTY.with(0, new ItemStack(Items.EMERALD, 4))));

            expectDone(helper, act(pilot.player(), console, HangarTerminal.MOVE_PARTS), "moving the parts");

            expect(
                    helper,
                    PodComponents.partOf(prospector, ComponentTrack.STRONGBOX).isPresent()
                            && PodComponents.partOf(mole, ComponentTrack.STRONGBOX)
                                    .isEmpty()
                            && PodStrongbox.readable(mole).orElseThrow().held().size() == 1
                            && !PodStrongbox.readable(prospector).orElseThrow().holdsAnything(),
                    "the part moves and the contents stay in the Mole: Mole box %s, Prospector box %s",
                    PodStrongbox.readable(mole).orElseThrow().held(),
                    PodStrongbox.readable(prospector).orElseThrow().held());
            helper.runAfterDelay(MESSAGE_TICKS, () -> {
                expect(
                        helper,
                        pilot.chatMessages().stream()
                                .anyMatch(message -> message.getContents() instanceof TranslatableContents contents
                                        && contents.getKey().equals("deepcharter.hangar.moved.strongbox_kept")),
                        "the console does not say the strongbox's contents stayed: chat %s",
                        pilot.chatMessages());
                mole.discard();
                prospector.discard();
                clearFloor(helper);
                helper.succeed();
            });
        });
    }

    /**
     * #1028: a move never lands a part on a pod that cannot take it. A Prospector's passive listener, moved toward a
     * Mole (no navigator seat), stays on the Prospector, and the part beside it that the Mole can take moves.
     */
    @GameTest
    public void aMoveNeverLandsAListenerOnAPodWithNoNavigatorSeat(GameTestHelper helper) {
        CharterId charter = CharterId.random();
        PodEntity prospector = podOf(helper, PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 6.5), Optional.of(charter));
        PodEntity mole = podOf(helper, PodRegistry.POD, new Vec3(3.5, 2, 6.5), Optional.of(charter));
        PartLabel listener = fit(helper, prospector, ComponentTrack.LISTENER, 1, charter);
        fit(helper, prospector, ComponentTrack.LIGHTS, 2, charter);
        List<PodComponents.Moved> moved = PodComponents.moveBetterParts(prospector, mole, charter);
        expect(
                helper,
                moved.stream().noneMatch(move -> move.track() == ComponentTrack.LISTENER)
                        && PodComponents.partOf(mole, ComponentTrack.LISTENER).isEmpty()
                        && PodComponents.partOf(prospector, ComponentTrack.LISTENER)
                                .equals(Optional.of(listener)),
                "the listener must stay on the Prospector, moved %s, the Mole holds %s",
                moved,
                partsOf(mole));
        expect(
                helper,
                PodComponents.partOf(mole, ComponentTrack.LIGHTS).isPresent(),
                "the lights the Mole can take moved: %s",
                moved);
        prospector.discard();
        mole.discard();
        helper.succeed();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aMoveNeedsTwoWorkingPodsOfTheCharterAndSomethingToMove(GameTestHelper helper) {
        withFreshWorld(helper, () -> {
            foundTheHangar(helper);
            MockPlayer pilot = member(helper, "Lone");
            BlockPos console = console(helper, pilot);
            CharterId charter = charterOf(helper, pilot).id();
            MockPlayer outsider = member(helper, "Neighbour");
            CharterId other = charterOf(helper, outsider).id();
            List<PodEntity> made = new ArrayList<>();
            List<String> owed = new ArrayList<>();

            PodEntity mole = podOf(helper, PodRegistry.POD, new Vec3(3.5, 2, 6.5), Optional.of(charter));
            made.add(mole);
            fit(helper, mole, ComponentTrack.DRILL, 2, charter);
            // Another charter's Prospector and a wreck of the charter's own do not count as the second pod; the
            // refusal says the wreck is why.
            made.add(podOf(helper, PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 6.5), Optional.of(other)));
            PodEntity wreck = podOf(helper, PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 2.5), Optional.of(charter));
            wreck.damageHull(wreck.maxHull());
            made.add(wreck);
            // A rescue tug of the charter's takes a tank only and is used up at the dock (#1627): it is never the
            // second pod, and no part moves onto it.
            PodEntity tug = podOf(helper, PodRegistry.TUG, new Vec3(5.5, 2, 2.5), Optional.of(charter));
            made.add(tug);
            expectRefused(
                    helper, act(pilot.player(), console, HangarTerminal.MOVE_PARTS), "a move with one working pod");
            expect(helper, PodComponents.partOf(tug, ComponentTrack.DRILL).isEmpty(), "no drill moves onto a tug");
            owed.add("deepcharter.hangar.refusal.move_needs_two");
            owed.add("deepcharter.hangar.refusal.move_wrecked");

            // A pod with someone aboard is not parked.
            PodEntity prospector = podOf(helper, PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 4.5), Optional.of(charter));
            made.add(prospector);
            expect(helper, outsider.player().startRiding(prospector, true, false), "the rider boards the Prospector");
            expectRefused(
                    helper,
                    act(pilot.player(), console, HangarTerminal.MOVE_PARTS),
                    "a move to a Prospector with someone aboard");
            owed.add("deepcharter.hangar.refusal.move_aboard");
            outsider.player().stopRiding();

            PodEntity thirdPod = podOf(helper, PodRegistry.POD, new Vec3(3.5, 2, 2.5), Optional.of(charter));
            expectRefused(helper, act(pilot.player(), console, HangarTerminal.MOVE_PARTS), "a move with three pods");
            owed.add("deepcharter.hangar.refusal.move_too_many");
            thirdPod.discard();

            PartLabel better = fit(helper, prospector, ComponentTrack.DRILL, 3, charter);
            expectRefused(
                    helper,
                    act(pilot.player(), console, HangarTerminal.MOVE_PARTS),
                    "a move to a Prospector whose parts are as good already");
            owed.add("deepcharter.hangar.refusal.move_nothing");
            expect(
                    helper,
                    PodComponents.partOf(prospector, ComponentTrack.DRILL).equals(Optional.of(better))
                            && PodComponents.partOf(mole, ComponentTrack.DRILL)
                                    .map(PartLabel::tier)
                                    .equals(Optional.of(2)),
                    "a refused move changes nothing");

            prospector.discard();
            made.add(podOf(helper, PodRegistry.POD, new Vec3(3.5, 2, 2.5), Optional.of(charter)));
            expectRefused(helper, act(pilot.player(), console, HangarTerminal.MOVE_PARTS), "a move between two Moles");
            owed.add("deepcharter.hangar.refusal.move_same_cap");

            helper.runAfterDelay(MESSAGE_TICKS, () -> {
                for (String key : owed) {
                    expect(
                            helper,
                            told(pilot, key),
                            "the pilot should be told %s, was told %s",
                            key,
                            pilot.actionBarMessages());
                }
                made.forEach(PodEntity::discard);
                clearFloor(helper);
                helper.succeed();
            });
        });
    }

    /** The Mole's bay moves up from under a full hold (#2267): all of it stays, and the player is told of it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBayThatMovesFromUnderAFullHoldLosesNothingAndSaysSo(GameTestHelper helper) {
        withFreshWorld(helper, () -> {
            foundTheHangar(helper);
            MockPlayer pilot = member(helper, "Bay Mover");
            BlockPos console = console(helper, pilot);
            CharterId charter = charterOf(helper, pilot).id();
            PodEntity mole = podOf(helper, PodRegistry.POD, new Vec3(3.5, 2, 6.5), Optional.of(charter));
            PodEntity prospector = podOf(helper, PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 6.5), Optional.of(charter));
            fit(helper, mole, ComponentTrack.CARGO_BAY, 2, charter);
            int full = PodStats.of(mole).cargoSlots();
            for (int slot = 0; slot < full; slot++) {
                mole.cargo().setAt(mole, HoldReason.BY_HAND, slot, new ItemStack(Items.TORCH));
            }

            expectDone(helper, act(pilot.player(), console, HangarTerminal.MOVE_PARTS), "moving the bay");

            int stock = PodStats.of(mole).cargoSlots();
            expect(
                    helper,
                    stock < full && mole.cargo().occupied() == full,
                    "the Mole's bay fell from %s to %s slots and it holds %s stacks",
                    full,
                    stock,
                    mole.cargo().occupied());
            helper.runAfterDelay(MESSAGE_TICKS, () -> {
                boolean said = pilot.chatMessages().stream()
                        .flatMap(MovePartsTest::flatten)
                        .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                                && contents.getKey().equals("deepcharter.hangar.moved.hold_over")
                                && contents.getArgs()[1].equals(PodCargo.overLine(full, stock)));
                expect(helper, said, "the player is told of the smaller bay: %s", pilot.chatMessages());
                mole.discard();
                prospector.discard();
                clearFloor(helper);
                helper.succeed();
            });
        });
    }

    /** #2311: the Mole's larger rack moves up from under its bricks: all of them stay, and the player is told. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRackThatMovesFromUnderItsBricksLosesNoneAndSaysSo(GameTestHelper helper) {
        withFreshWorld(helper, () -> {
            foundTheHangar(helper);
            MockPlayer pilot = member(helper, "Rack Mover");
            BlockPos console = console(helper, pilot);
            CharterId charter = charterOf(helper, pilot).id();
            PodEntity mole = podOf(helper, PodRegistry.POD, new Vec3(3.5, 2, 6.5), Optional.of(charter));
            PodEntity prospector = podOf(helper, PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 6.5), Optional.of(charter));
            fit(helper, mole, ComponentTrack.BRICK_RACK, 1, charter);
            int full = PodLining.rackSize(mole);
            PodLining.modify(mole, state -> state.racking(full));

            expectDone(helper, act(pilot.player(), console, HangarTerminal.MOVE_PARTS), "moving the rack");

            int stock = PodLining.rackSize(mole);
            expect(
                    helper,
                    stock < full
                            && PodLining.rackSize(prospector) == full
                            && PodLining.of(mole).bricks() == full
                            && PodLining.of(prospector).bricks() == 0,
                    "the Mole's rack fell from %s to %s and it holds %s bricks",
                    full,
                    stock,
                    PodLining.of(mole).bricks());
            helper.runAfterDelay(MESSAGE_TICKS, () -> {
                boolean said = pilot.chatMessages().stream()
                        .flatMap(MovePartsTest::flatten)
                        .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                                && contents.getKey().equals("deepcharter.hangar.moved.rack_over")
                                && contents.getArgs()[1].equals(PodLining.rackOverLine(full, stock)));
                expect(helper, said, "the player is told of the smaller rack: %s", pilot.chatMessages());
                mole.discard();
                prospector.discard();
                clearFloor(helper);
                helper.succeed();
            });
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPartThatGoesBackOverTheSmallerCapIsCountedAndFuelAndHullCarryOver(GameTestHelper helper) {
        withFreshWorld(helper, () -> {
            foundTheHangar(helper);
            MockPlayer pilot = member(helper, "Swapper");
            BlockPos console = console(helper, pilot);
            CharterId charter = charterOf(helper, pilot).id();

            PodEntity mole = podOf(helper, PodRegistry.POD, new Vec3(3.5, 2, 6.5), Optional.of(charter));
            PodEntity prospector = podOf(helper, PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 6.5), Optional.of(charter));
            // The Mole's tier 4 engine moves up; the Prospector's tier 3 goes back to the Mole, over its cap of 2.
            fit(helper, mole, ComponentTrack.ENGINE, 4, charter);
            fit(helper, prospector, ComponentTrack.ENGINE, 3, charter);
            // A bigger tank and hull move up: the Prospector keeps its litres and its damage, and the Mole's fall to
            // fit its stock tank and hull.
            fit(helper, mole, ComponentTrack.FUEL_TANK, 2, charter);
            fit(helper, mole, ComponentTrack.HULL, 2, charter);
            mole.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            prospector.setFuel(PodTuning.DEFAULT.shell().fullFuel() / 2);
            prospector.damageHull(10f);
            float prospectorLitres = litres(prospector);
            float prospectorDamage = prospector.maxHull() - prospector.hull();

            expectDone(helper, act(pilot.player(), console, HangarTerminal.MOVE_PARTS), "moving the parts");

            expect(
                    helper,
                    PodComponents.partOf(mole, ComponentTrack.ENGINE)
                                    .map(PartLabel::tier)
                                    .equals(Optional.of(3))
                            && PodComponents.effectiveTier(mole, ComponentTrack.ENGINE) == 2,
                    "the Prospector's tier 3 engine is back on the Mole, working at its cap of 2: tier %s, works at %s",
                    PodComponents.partOf(mole, ComponentTrack.ENGINE),
                    PodComponents.effectiveTier(mole, ComponentTrack.ENGINE));
            expect(
                    helper,
                    Math.abs(litres(prospector) - prospectorLitres) < 0.01f,
                    "the Prospector keeps its %s litres in the bigger tank, it holds %s",
                    prospectorLitres,
                    litres(prospector));
            expect(
                    helper,
                    Math.abs(mole.fuel() - PodTuning.DEFAULT.shell().fullFuel()) < 0.01f
                            && Math.abs(litres(mole) - PodStats.of(mole).tankLitres()) < 0.01f,
                    "the Mole's fuel is held to its stock tank, full: %s litres of %s",
                    litres(mole),
                    PodStats.of(mole).tankLitres());
            expect(
                    helper,
                    Math.abs(prospector.maxHull() - prospector.hull() - prospectorDamage) < 0.01f,
                    "the Prospector keeps the damage it took, %s, in the bigger hull: %s of %s",
                    prospectorDamage,
                    prospector.hull(),
                    prospector.maxHull());
            expect(
                    helper,
                    mole.hull() <= mole.maxHull() && mole.hull() > 0f,
                    "the Mole's hull is held to its stock hull: %s of %s",
                    mole.hull(),
                    mole.maxHull());
            helper.runAfterDelay(MESSAGE_TICKS, () -> {
                expect(
                        helper,
                        firstArgument(pilot, "deepcharter.hangar.moved.capped").equals(Optional.of(2L)),
                        "the console counts the engine held to the cap on each pod, 2; the pilot was told %s",
                        pilot.actionBarMessages());
                mole.discard();
                prospector.discard();
                clearFloor(helper);
                helper.succeed();
            });
        });
    }
}
