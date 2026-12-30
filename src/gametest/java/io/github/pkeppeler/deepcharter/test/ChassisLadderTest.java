package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.OddPods;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #713: a chassis' place on the ladder is its own and not its part cap, and a chassis may take
 * less on one track than on the rest. {@link OddPods#HELD} takes tier 4 parts and tier 2 drills.
 */
public class ChassisLadderTest {
    private static void expect(GameTestHelper helper, Object expected, Object got, String what) {
        if (!expected.equals(got)) {
            throw failure(helper, "%s: expected %s, got %s", what, expected, got);
        }
    }

    /** SPEC section 7's order, and nothing off the ladder has a place on it. */
    @GameTest
    public void theLadderIsTheSpecsOrderAndTheTugIsNotOnIt(GameTestHelper helper) {
        expect(
                helper,
                List.of(1, 2, 3, 4, 5),
                Stream.of(Chassis.MOLE, Chassis.PROSPECTOR, Chassis.BADGER, Chassis.HAULER, Chassis.CRAWLER)
                        .map(Chassis::rank)
                        .toList(),
                "the places of the chassis");
        expect(helper, 0, Chassis.TUG.rank(), "the rescue tug's place");
        expect(helper, 0, OddPods.HELD.rank(), "a test chassis' place");
        helper.succeed();
    }

    /**
     * Each track's cap is the chassis' own or the track's best; only the Crawler is held to less of what the game sells
     * today, on its drill (#713).
     */
    @GameTest
    public void everyShippedChassisTakesItsCapOnEveryTrack(GameTestHelper helper) {
        for (Chassis chassis : Chassis.drawn()) {
            for (ComponentTrack track : ComponentTrack.values()) {
                expect(
                        helper,
                        chassis.equals(Chassis.CRAWLER) && track == ComponentTrack.DRILL
                                ? 4
                                : Math.min(chassis.tierCap(), track.maxTier()),
                        chassis.cap(track),
                        chassis.id() + "'s cap on " + track.id());
            }
        }
        helper.succeed();
    }

    /**
     * Whatever the track's best tier comes to be (#714), a chassis before the Crawler takes a heat shield of tier 3 at
     * most, and the Crawler as good a one as its cap lets it.
     */
    @GameTest
    public void aHeatShieldOverTierThreeIsForTheCrawlerAndLaterPods(GameTestHelper helper) {
        for (Chassis chassis : Chassis.all()) {
            int most = chassis.heldTo().getOrDefault(ComponentTrack.HEAT_SHIELD, chassis.tierCap());
            boolean before = chassis.rank() < Chassis.CRAWLER.rank();
            expect(helper, before, most <= 3, chassis.id() + ", up to tier " + most + ", is kept from a better shield");
        }
        expect(
                helper,
                false,
                Chassis.CRAWLER.heldTo().containsKey(ComponentTrack.HEAT_SHIELD),
                "the Crawler is held on the heat shield");
        helper.succeed();
    }

    /** One track held under the cap leaves the others; a cap over the chassis' own, or of no tier, is refused. */
    @GameTest
    public void aChassisIsHeldOnOneTrackOnlyAndOnlyToLess(GameTestHelper helper) {
        expect(helper, 2, OddPods.HELD.cap(ComponentTrack.DRILL), "its cap on the drill");
        expect(helper, 4, OddPods.HELD.cap(ComponentTrack.HULL), "its cap on the hull");
        expect(helper, 1, OddPods.HELD.cap(ComponentTrack.SPOIL_HOPPER), "its cap on a track of one tier");
        for (int tier : new int[] {0, 4, 5}) {
            boolean refused = false;
            try {
                OddPods.HELD.holding(ComponentTrack.HULL, tier);
            } catch (IllegalArgumentException expected) {
                refused = true;
            }
            expect(helper, true, refused, "a chassis of cap 4 held to tier " + tier + " is refused");
        }
        helper.succeed();
    }

    /**
     * A part works at its track's cap. Moving parts to a chassis held on a track leaves behind the part that only the
     * other pod works in full, and still moves one that neither does.
     */
    @GameTest
    public void aPartStaysWithThePodThatWorksItInFull(GameTestHelper helper) {
        CharterId charter = CharterId.random();
        PodEntity prospector = pod(helper, PodRegistry.PROSPECTOR, 2, charter);
        PodEntity held = pod(helper, OddPods.HELD_TYPE, 6, charter);
        fit(helper, prospector, charter, Map.of(ComponentTrack.DRILL, 3, ComponentTrack.HULL, 3));
        PodComponents.moveBetterParts(prospector, held, charter);
        expect(helper, Optional.of(3), tierOn(prospector, ComponentTrack.DRILL), "the drill left on the Prospector");
        expect(helper, Optional.empty(), tierOn(held, ComponentTrack.DRILL), "the drill on the held chassis");
        expect(helper, Optional.of(3), tierOn(held, ComponentTrack.HULL), "the hull on the held chassis");

        PodEntity mole = pod(helper, PodRegistry.POD, 4, charter);
        fit(helper, mole, charter, Map.of(ComponentTrack.DRILL, 3));
        PodComponents.moveBetterParts(mole, held, charter);
        expect(helper, Optional.of(3), tierOn(held, ComponentTrack.DRILL), "a Mole's tier 3 drill, moved");
        expect(helper, 2, PodComponents.effectiveTier(held, ComponentTrack.DRILL), "the tier it works at there");
        expect(helper, 3, PodComponents.effectiveTier(held, ComponentTrack.HULL), "the tier its hull works at");
        helper.succeed();
    }

    private static PodEntity pod(GameTestHelper helper, EntityType<PodEntity> type, int z, CharterId charter) {
        PodEntity pod = helper.spawn(type, new Vec3(4, 2, z));
        PodComponents.register(pod, charter);
        return pod;
    }

    private static void fit(
            GameTestHelper helper, PodEntity pod, CharterId charter, Map<ComponentTrack, Integer> parts) {
        parts.forEach((track, tier) ->
                PodComponents.install(pod, ComponentItems.mint(helper.getLevel().getServer(), track, tier, charter)));
    }

    private static Optional<Integer> tierOn(PodEntity pod, ComponentTrack track) {
        return PodComponents.partOf(pod, track).map(part -> part.tier());
    }
}
