package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectDone;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectRefused;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.stand;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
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
    public void theConsolePaintsAndOffersAMoleOnEveryPlace(GameTestHelper helper) {
        inTheHangar(helper, (level, anchor, console) -> {
            List<Vec3> places = places(level, anchor, Chassis.MOLE);
            expect(
                    helper,
                    places.stream().anyMatch(place -> place.x - anchor.getX() > BEFORE_BAY - 6),
                    "no place before the door is among %s",
                    places);
            MockPlayer pilot = member(helper, "BayPainter");
            CharterId charter = charterOf(helper, pilot).id();
            stand(helper, pilot, console);
            List<String> problems = new ArrayList<>();
            for (Vec3 place : places) {
                PodEntity mole = pod(level, PodRegistry.POD, place, charter);
                HullPaint paint = other(mole);
                Optional<TerminalRefusal> switched = select(pilot, console, mole);
                Optional<TerminalRefusal> refused = paint(pilot, console, paint);
                if (switched.isPresent()
                        || refused.isPresent()
                        || !PodCoat.paintOf(mole).equals(Optional.of(paint))) {
                    problems.add(place.subtract(Vec3.atBottomCenterOf(anchor)) + " from the anchor: switch " + switched
                            + ", paint " + refused);
                }
                mole.discard();
            }
            pilot.leave();
            expect(helper, problems.isEmpty(), "%s", String.join("\n", problems));
        });
    }

    @GameTest(environment = "deepcharter-test:hangar_pod_reach", maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theConsoleTakesNoPodPastTheFarthestPlace(GameTestHelper helper) {
        inTheHangar(helper, (level, anchor, console) -> {
            Vec3 middle = Vec3.atCenterOf(console);
            Vec3 farthest = Chassis.drawn().stream()
                    .flatMap(chassis -> places(level, anchor, chassis).stream())
                    .max(Comparator.comparingDouble(middle::distanceTo))
                    .orElseThrow(() -> failure(helper, "the hangar has no free place"));
            Vec3 past = middle.add(farthest.subtract(middle).scale(1 + 1 / middle.distanceTo(farthest)));
            MockPlayer pilot = member(helper, "FarPainter");
            CharterId charter = charterOf(helper, pilot).id();
            stand(helper, pilot, console);
            PodEntity mole = pod(level, PodRegistry.POD, past, charter);
            HullPaint paint = other(mole);
            expectRefused(helper, select(pilot, console, mole), "a switch to a pod past the farthest place");
            expectRefused(helper, paint(pilot, console, paint), "painting a pod past the farthest place");
            expect(
                    helper,
                    !PodCoat.paintOf(mole).equals(Optional.of(paint)),
                    "a pod past the farthest place took paint");
            PodEntity prospector = pod(level, PodRegistry.PROSPECTOR, Vec3.atBottomCenterOf(anchor), charter);
            expectRefused(
                    helper,
                    Terminals.act(pilot.player(), console, HangarTerminal.MOVE_PARTS, new CompoundTag()),
                    "a move from a pod past the farthest place");
            mole.setPos(farthest);
            expectDone(helper, select(pilot, console, mole), "a switch to a pod on the farthest place");
            mole.discard();
            prospector.discard();
            pilot.leave();
        });
    }

    /** ADR 0213: the derelict stays in the bay for as long as no town issue takes it, and is nobody's pod (#2439). */
    @GameTest(environment = "deepcharter-test:hangar_pod_reach", maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theConsoleOffersOnlyTheChartersOwnPods(GameTestHelper helper) {
        inTheHangar(helper, (level, anchor, console) -> {
            List<Vec3> places = places(level, anchor, Chassis.MOLE);
            PodEntity derelict = TestEntities.create(PodRegistry.POD, level);
            derelict.setPos(places.getFirst());
            derelict.setHull(0f);
            level.addFreshEntity(derelict);
            MockPlayer pilot = member(helper, "OwnPods");
            CharterId charter = charterOf(helper, pilot).id();
            stand(helper, pilot, console);
            expect(
                    helper,
                    served(helper, pilot, console).isEmpty(),
                    "with no pod of the charter the console serves %s",
                    served(helper, pilot, console));
            expectRefused(helper, select(pilot, console, derelict), "a switch to the derelict");
            expectRefused(helper, paint(pilot, console, HullPaint.RUST), "painting with only the derelict in the bay");
            PodEntity mole = pod(level, PodRegistry.POD, places.getLast(), charter);
            expect(
                    helper,
                    served(helper, pilot, console).equals(Optional.of(mole)),
                    "beside the derelict the console serves %s, not the pilot's Mole",
                    served(helper, pilot, console));
            expectRefused(helper, select(pilot, console, derelict), "a switch to the derelict beside an own Mole");
            mole.discard();
            derelict.discard();
            pilot.leave();
        });
    }

    private static Optional<PodEntity> served(GameTestHelper helper, MockPlayer pilot, BlockPos console) {
        return PodPick.served(
                pilot.player(),
                console,
                Charters.readableCharterOf(server(helper), pilot.player().getUUID()));
    }

    private interface Body {
        void run(ServerLevel level, BlockPos anchor, BlockPos console);
    }

    /** Runs {@code body} in one tick in the colony's powered hangar, once every place's chunk ticks. */
    private static void inTheHangar(GameTestHelper helper, Body body) {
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
            WorldData.swap(server(helper))
                    .with(TownPower.TYPE, TownPowers.on())
                    .run(() -> body.run(level, anchor, console));
            helper.succeed();
        });
    }

    /** The free places for {@code chassis}, in the bay and before its door. */
    private static List<Vec3> places(ServerLevel level, BlockPos anchor, Chassis chassis) {
        List<Vec3> found = new ArrayList<>();
        for (BlockPos middle : List.of(anchor, anchor.east(BEFORE_BAY))) {
            Hangar.freeSlot(level, middle, chassis, place -> {
                found.add(place);
                return false;
            });
        }
        return found;
    }

    private static PodEntity pod(ServerLevel level, EntityType<PodEntity> type, Vec3 at, CharterId charter) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        PodComponents.register(pod, charter);
        return pod;
    }

    /** A paint the pod does not wear. */
    private static HullPaint other(PodEntity pod) {
        return Arrays.stream(HullPaint.values())
                .filter(paint -> !PodCoat.paintOf(pod).equals(Optional.of(paint)))
                .findFirst()
                .orElseThrow();
    }

    private static Optional<TerminalRefusal> select(MockPlayer pilot, BlockPos console, PodEntity pod) {
        CompoundTag args = new CompoundTag();
        args.putString(PodPick.POD_KEY, pod.getUUID().toString());
        return Terminals.act(pilot.player(), console, PodPick.SELECT, args);
    }

    private static Optional<TerminalRefusal> paint(MockPlayer pilot, BlockPos console, HullPaint paint) {
        CompoundTag args = new CompoundTag();
        args.putString(HangarTerminal.PAINT_KEY, paint.id());
        return Terminals.act(pilot.player(), console, HangarTerminal.PAINT_POD, args);
    }
}
