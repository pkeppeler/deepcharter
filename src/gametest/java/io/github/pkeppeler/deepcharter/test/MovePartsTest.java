package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.clearFloor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectDone;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectRefused;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.repairTheConsole;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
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

    private static boolean told(MockPlayer mock, String key) {
        for (Component message : mock.actionBarMessages()) {
            if (message.getContents() instanceof TranslatableContents contents
                    && contents.getKey().equals(key)) {
                return true;
            }
        }
        return false;
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aFullSetMovesFromAMoleToAProspectorAndTheDisplacedPartsGoBack(GameTestHelper helper) {
        withFreshWorld(helper, () -> {
            repairTheConsole(helper);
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

            expectDone(helper, act(pilot.player(), console, HangarTerminal.MOVE_PARTS), "moving the parts");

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
            List<ItemEntity> dropped = helper.getLevel()
                    .getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(BlockPos.ZERO)).inflate(16));
            expect(helper, dropped.isEmpty(), "a move drops no part, %s lie around", dropped);
            helper.runAfterDelay(MESSAGE_TICKS, () -> {
                expect(
                        helper,
                        told(pilot, "deepcharter.hangar.moved_capped"),
                        "the console says some parts work capped on the Prospector, the pilot was told %s",
                        pilot.actionBarMessages());
                mole.discard();
                prospector.discard();
                clearFloor(helper);
                helper.succeed();
            });
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aMoveNeedsTwoWorkingPodsOfTheCharterAndSomethingToMove(GameTestHelper helper) {
        withFreshWorld(helper, () -> {
            repairTheConsole(helper);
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
            // Another charter's Prospector and a wreck of the charter's own do not count as the second pod.
            made.add(podOf(helper, PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 6.5), Optional.of(other)));
            PodEntity wreck = podOf(helper, PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 2.5), Optional.of(charter));
            wreck.damageHull(wreck.maxHull());
            made.add(wreck);
            expectRefused(
                    helper, act(pilot.player(), console, HangarTerminal.MOVE_PARTS), "a move with one working pod");
            owed.add("deepcharter.hangar.refusal.move_needs_two");

            PodEntity secondMole = podOf(helper, PodRegistry.POD, new Vec3(3.5, 2, 2.5), Optional.of(charter));
            made.add(secondMole);
            expectRefused(helper, act(pilot.player(), console, HangarTerminal.MOVE_PARTS), "a move between two Moles");
            owed.add("deepcharter.hangar.refusal.move_same_chassis");
            secondMole.discard();

            PodEntity prospector = podOf(helper, PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 4.5), Optional.of(charter));
            made.add(prospector);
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
}
