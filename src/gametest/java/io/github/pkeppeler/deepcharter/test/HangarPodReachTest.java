package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.stand;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectRefused;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.PodPick;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #2439: the hangar console's pod actions (paint, the pod switch, Move Parts) reach every place of
 * the bay and before its door, and nothing further.
 */
public class HangarPodReachTest {
    /** Blocks east of the anchor the places before the bay's door are laid out round. A copy, so a move fails here. */
    private static final int BEFORE_BAY = 13;
    /** Blocks from the anchor that hold every place: the chunks a case waits for. */
    private static final int EDGE = 20;

    @GameTest(environment = "deepcharter-test:hangar_pod_reach", maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theConsolePaintsAndOffersEveryChassisOnEveryPlaceAndInTheMiddleOfTheBay(GameTestHelper helper) {
        inTheHangar(helper, scene -> {
            List<Vec3> molePlaces = places(scene.level(), scene.anchor(), Chassis.MOLE);
            expect(
                    helper,
                    molePlaces.stream()
                            .anyMatch(place -> place.x - scene.anchor().getX() > BEFORE_BAY - 6),
                    "no place before the door is among %s",
                    molePlaces);
            List<String> problems = new ArrayList<>();
            for (Chassis chassis : Chassis.drawn()) {
                List<Vec3> spots = new ArrayList<>(places(scene.level(), scene.anchor(), chassis));
                // Under the hatch: no place, and where a tow sets a pod down.
                spots.add(Vec3.atBottomCenterOf(scene.anchor()));
                for (Vec3 place : spots) {
                    PodEntity pod = scene.pod(PodRegistry.typeOf(chassis), place);
                    HullPaint paint = other(pod);
                    Optional<TerminalRefusal> switched = select(scene, pod);
                    Optional<TerminalRefusal> refused = paint(scene, paint);
                    if (switched.isPresent()
                            || refused.isPresent()
                            || !PodCoat.paintOf(pod).equals(Optional.of(paint))) {
                        problems.add(chassis.id() + " at " + place.subtract(Vec3.atBottomCenterOf(scene.anchor()))
                                + " from the anchor: switch " + switched + ", paint " + refused);
                    }
                    pod.discard();
                }
            }
            expect(helper, problems.isEmpty(), "%s", String.join("\n", problems));
        });
    }

    @GameTest(environment = "deepcharter-test:hangar_pod_reach", maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theConsoleTakesNoPodThatStandsBehindBelowOrAboveTheBay(GameTestHelper helper) {
        inTheHangar(helper, scene -> {
            Vec3 middle = Vec3.atBottomCenterOf(scene.anchor());
            Map<String, Vec3> off = Map.of(
                    "behind the hangar", Vec3.atBottomCenterOf(scene.console().north(11)),
                    "in the rock below", middle.add(0, -11, 0),
                    "at roof level", middle.add(0, 10, 0));
            List<String> problems = new ArrayList<>();
            off.forEach((where, at) -> {
                PodEntity mole = scene.pod(PodRegistry.POD, at);
                PartLabel drill = fit(helper, scene, mole);
                HullPaint paint = other(mole);
                boolean switched = select(scene, mole).isEmpty();
                boolean painted = paint(scene, paint).isEmpty();
                PodEntity prospector = scene.pod(PodRegistry.PROSPECTOR, middle);
                boolean moved = move(scene).isEmpty();
                if (switched
                        || moved
                        || painted
                        || PodCoat.paintOf(mole).equals(Optional.of(paint))
                        || !PodComponents.partOf(mole, ComponentTrack.DRILL).equals(Optional.of(drill))) {
                    problems.add("the console takes a pod " + where);
                }
                mole.discard();
                prospector.discard();
            });
            expect(helper, problems.isEmpty(), "%s", String.join("\n", problems));
        });
    }

    @GameTest(environment = "deepcharter-test:hangar_pod_reach", maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theConsoleTakesNoPodPastTheFarthestPlaceAndMovesPartsFromOneOnIt(GameTestHelper helper) {
        inTheHangar(helper, scene -> {
            Vec3 middle = Vec3.atCenterOf(scene.console());
            Vec3 farthest = places(scene.level(), scene.anchor(), Chassis.MOLE).stream()
                    .max(Comparator.comparingDouble(middle::distanceTo))
                    .orElseThrow(() -> failure(helper, "the hangar has no free place"));
            // Past every chassis's place and still within the 24 blocks Move Parts once had.
            PodEntity mole = scene.pod(PodRegistry.POD, farthest.add(3, 0, 0));
            PartLabel drill = fit(helper, scene, mole);
            HullPaint paint = other(mole);
            expectRefused(helper, select(scene, mole), "a switch to a pod past the farthest place");
            expectRefused(helper, paint(scene, paint), "painting a pod past the farthest place");
            expect(
                    helper,
                    !PodCoat.paintOf(mole).equals(Optional.of(paint)),
                    "a pod past the farthest place took paint");
            PodEntity prospector = scene.pod(PodRegistry.PROSPECTOR, Vec3.atBottomCenterOf(scene.anchor()));
            expectRefused(helper, move(scene), "a move from a pod past the farthest place");
            expect(
                    helper,
                    PodComponents.partOf(mole, ComponentTrack.DRILL).equals(Optional.of(drill))
                            && PodComponents.partOf(prospector, ComponentTrack.DRILL)
                                    .isEmpty(),
                    "a part moved from past the farthest place");
            // The farthest place is before the door.
            mole.setPos(farthest);
            expectDone(helper, move(scene), "a move from a pod before the door");
            expect(
                    helper,
                    PodComponents.partOf(prospector, ComponentTrack.DRILL).equals(Optional.of(drill)),
                    "the part did not move from the pod before the door");
        });
    }

    /** ADR 0213: the derelict stays in the bay for as long as no town issue takes it, and is nobody's pod (#2439). */
    @GameTest(environment = "deepcharter-test:hangar_pod_reach", maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theConsoleOffersOnlyTheChartersOwnPods(GameTestHelper helper) {
        inTheHangar(helper, scene -> {
            List<Vec3> places = places(scene.level(), scene.anchor(), Chassis.MOLE);
            PodEntity derelict = scene.add(PodRegistry.POD, places.getFirst());
            derelict.setHull(0f);
            expect(helper, served(scene).isEmpty(), "with no pod of the charter the console serves %s", served(scene));
            expectRefused(helper, select(scene, derelict), "a switch to the derelict");
            PodEntity mole = scene.pod(PodRegistry.POD, places.getLast());
            expect(
                    helper,
                    served(scene).equals(Optional.of(mole)),
                    "beside the derelict the console serves %s, not the pilot's Mole",
                    served(scene));
            expectRefused(helper, select(scene, derelict), "a switch to the derelict beside an own Mole");
        });
    }

    /** #2518: a repaint names the pod the page showed; a crew mate has flown it out of the bay since. */
    @GameTest(environment = "deepcharter-test:hangar_pod_reach", maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void aRepaintThatNamedAPodNoLongerInTheBayPaintsNeitherAndChargesNothing(GameTestHelper helper) {
        inTheHangar(helper, scene -> {
            List<Vec3> places = places(scene.level(), scene.anchor(), Chassis.MOLE);
            PodEntity first = scene.pod(PodRegistry.POD, places.getFirst());
            PodEntity second = scene.pod(PodRegistry.POD, places.getLast());
            expect(
                    helper,
                    TestMoney.deposit(server(helper), scene.charter(), 500).isEmpty(),
                    "the deposit should succeed");
            PodEntity shown = served(scene).orElseThrow();
            PodEntity other = shown == first ? second : first;
            // Past the first pick, so that a repaint costs money.
            expectDone(helper, paint(scene, other(shown)), "the first coat");
            Optional<HullPaint> shownPaint = PodCoat.paintOf(shown);
            Optional<HullPaint> otherPaint = PodCoat.paintOf(other);
            long account = charterOf(helper, scene.pilot()).account();
            CompoundTag args = new CompoundTag();
            args.putString(HangarTerminal.PAINT_KEY, other(shown).id());
            shown.setPos(Vec3.atBottomCenterOf(scene.console().north(11)));

            Optional<TerminalRefusal> refused = Terminals.press(
                    scene.pilot().player(),
                    scene.console(),
                    Optional.of(shown.getUUID()),
                    HangarTerminal.PAINT_POD,
                    args);
            expect(helper, refused.equals(Optional.of(TerminalRefusal.POD_CHANGED)), "got %s", refused);
            expect(
                    helper,
                    PodCoat.paintOf(shown).equals(shownPaint)
                            && PodCoat.paintOf(other).equals(otherPaint),
                    "a pod was painted");
            expect(helper, charterOf(helper, scene.pilot()).account() == account, "the refused repaint was charged");
        });
    }

    private static Optional<PodEntity> served(Scene scene) {
        return PodPick.served(
                scene.pilot().player(),
                scene.console(),
                Charters.readableCharterOf(
                        scene.level().getServer(), scene.pilot().player().getUUID()));
    }

    /** A drill part on {@code pod}, which a move to a Prospector would take. */
    private static PartLabel fit(GameTestHelper helper, Scene scene, PodEntity pod) {
        PodComponents.install(pod, ComponentItems.mint(server(helper), ComponentTrack.DRILL, 2, scene.charter()));
        return PodComponents.partOf(pod, ComponentTrack.DRILL).orElseThrow();
    }

    /** A pilot at the powered console, and the pods of one case: all leave however the case ends. */
    private record Scene(
            ServerLevel level,
            BlockPos anchor,
            BlockPos console,
            MockPlayer pilot,
            CharterId charter,
            List<PodEntity> made) {
        PodEntity pod(EntityType<PodEntity> type, Vec3 at) {
            PodEntity pod = add(type, at);
            PodComponents.register(pod, charter);
            return pod;
        }

        /** A pod nobody owns. */
        PodEntity add(EntityType<PodEntity> type, Vec3 at) {
            PodEntity pod = TestEntities.create(type, level);
            pod.setPos(at);
            level.addFreshEntity(pod);
            made.add(pod);
            return pod;
        }
    }

    /** Runs {@code body} in one tick in the colony's powered hangar, once every place's chunk ticks. */
    private static void inTheHangar(GameTestHelper helper, Consumer<Scene> body) {
        ServerLevel level = server(helper).overworld();
        BlockPos anchor = hangarAnchor(helper);
        List<BlockPos> corners = Arrays.asList(
                anchor,
                anchor.offset(-EDGE, 0, -EDGE),
                anchor.offset(EDGE, 0, -EDGE),
                anchor.offset(-EDGE, 0, EDGE),
                anchor.offset(EDGE, 0, EDGE));
        FarChunks.awaitAllEntityTicking(helper, level, corners, () -> {
            BlockPos console =
                    HangarConsole.find(server(helper)).orElseThrow(() -> failure(helper, "the hangar has no console"));
            MockPlayer pilot = member(helper, "BayPilot");
            Scene scene = new Scene(
                    level, anchor, console, pilot, charterOf(helper, pilot).id(), new ArrayList<>());
            stand(helper, pilot, console);
            try {
                WorldData.swap(server(helper))
                        .with(TownPower.TYPE, TownPowers.on())
                        .run(() -> body.accept(scene));
            } finally {
                scene.made().forEach(PodEntity::discard);
                pilot.leave();
            }
            helper.succeed();
        });
    }

    /** Every place for {@code chassis}, in the bay and before its door, the derelict's among them. */
    private static List<Vec3> places(ServerLevel level, BlockPos anchor, Chassis chassis) {
        return Stream.of(anchor, anchor.east(BEFORE_BAY))
                .flatMap(middle -> Hangar.places(level, middle, chassis).stream())
                .toList();
    }

    /** A paint the pod does not wear. */
    private static HullPaint other(PodEntity pod) {
        return Arrays.stream(HullPaint.values())
                .filter(paint -> !PodCoat.paintOf(pod).equals(Optional.of(paint)))
                .findFirst()
                .orElseThrow();
    }

    private static Optional<TerminalRefusal> select(Scene scene, PodEntity pod) {
        CompoundTag args = new CompoundTag();
        args.putString(PodPick.POD_KEY, pod.getUUID().toString());
        return Terminals.act(scene.pilot().player(), scene.console(), PodPick.SELECT, args);
    }

    private static Optional<TerminalRefusal> paint(Scene scene, HullPaint paint) {
        CompoundTag args = new CompoundTag();
        args.putString(HangarTerminal.PAINT_KEY, paint.id());
        return Terminals.act(scene.pilot().player(), scene.console(), HangarTerminal.PAINT_POD, args);
    }

    private static Optional<TerminalRefusal> move(Scene scene) {
        return Terminals.act(scene.pilot().player(), scene.console(), HangarTerminal.MOVE_PARTS, new CompoundTag());
    }
}
