package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartFitting;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;

/**
 * Server GameTests for a loose part item (#2482): what a scrapped wreck drops fits a pod of the charter it is stamped
 * for, by the rules of a unit ({@link PartFittingTest}). It keeps its label, goes over any lower tier within the
 * chassis's cap, drops the part it replaces, and a refused use changes nothing.
 */
public class LoosePartFittingTest {
    private static final AtomicInteger PLAYERS = new AtomicInteger();

    /** A player on a charter of their own, and the pods they stand by. */
    private record Scene(GameTestHelper helper, MockPlayer mock, CharterId charter, List<PodEntity> pods) {
        static Scene of(GameTestHelper helper) {
            MockPlayer mock = MockPlayers.join(helper, "Loose" + PLAYERS.incrementAndGet());
            mock.player().setGameMode(GameType.SURVIVAL);
            return new Scene(helper, mock, found(helper, mock.player().getUUID()), new ArrayList<>());
        }

        PodEntity pod(EntityType<PodEntity> type, CharterId owner) {
            PodEntity pod = helper.spawn(type, 2, 1, 2);
            pods.add(pod);
            PodComponents.register(pod, owner);
            return pod;
        }

        PodEntity mole() {
            return pod(PodRegistry.POD, charter);
        }

        ItemStack part(ComponentTrack track, int tier, CharterId stamp) {
            return ComponentItems.mint(helper.getLevel().getServer(), track, tier, stamp);
        }

        /** Uses {@code stack} on the pod through the game's own entity-use event, as a click does. */
        InteractionResult use(PodEntity pod, ItemStack stack) {
            mock.player().setItemInHand(InteractionHand.MAIN_HAND, stack);
            return UseEntity.on(mock.player(), pod.level(), InteractionHand.MAIN_HAND, pod);
        }

        ItemStack held() {
            return mock.player().getMainHandItem();
        }

        /** The labels of the parts of {@code track} lying by the pod. */
        List<PartLabel> lying(PodEntity pod, ComponentTrack track) {
            return items(pod).stream()
                    .map(ItemEntity::getItem)
                    .filter(stack -> ComponentItems.trackOf(stack).equals(Optional.of(track)))
                    .map(stack -> ComponentItems.labelOf(stack).orElseThrow())
                    .toList();
        }

        private List<ItemEntity> items(PodEntity pod) {
            return helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pod.blockPosition()).inflate(3));
        }

        void clean() {
            pods.forEach(pod -> {
                items(pod).forEach(ItemEntity::discard);
                pod.discard();
            });
            mock.leave();
        }
    }

    private static CharterId found(GameTestHelper helper, UUID founder) {
        if (Charters.found(
                        helper.getLevel().getServer(),
                        founder,
                        "Loose " + UUID.randomUUID().toString().substring(0, 8))
                .isPresent()) {
            throw failure(helper, "founding a charter should succeed");
        }
        return Charters.charterOfOrThrow(helper.getLevel().getServer(), founder)
                .orElseThrow()
                .id();
    }

    /** Every track's part, the ones with no unit included, with the label it dropped with. */
    @GameTest
    public void aLoosePartOfEveryTrackFitsItsChartersPodAndKeepsItsLabel(GameTestHelper helper) {
        Scene scene = Scene.of(helper);
        try {
            // The Prospector has the navigator's seat. A track that needs another comes after it in the enum.
            PodEntity pod = scene.pod(PodRegistry.PROSPECTOR, scene.charter());
            for (ComponentTrack track : ComponentTrack.values()) {
                ItemStack part = scene.part(track, 1, scene.charter());
                PartLabel label = ComponentItems.labelOf(part).orElseThrow();
                InteractionResult result = scene.use(pod, part);
                expect(helper, result.consumesAction(), "the %s part should fit, got %s", track, result);
                expect(
                        helper,
                        PodComponents.partOf(pod, track).equals(Optional.of(label)),
                        "the pod should hold the very %s part, got %s",
                        track,
                        PodComponents.partOf(pod, track));
                expect(helper, scene.held().isEmpty(), "the %s part should be used up", track);
                expect(helper, scene.lying(pod, track).isEmpty(), "nothing should drop for %s", track);
            }
        } finally {
            scene.clean();
        }
        helper.succeed();
    }

    /** The charter climbed the ladder when it bought the part, so it goes on a stock pod, up to the chassis's cap. */
    @GameTest
    public void aLoosePartSkipsTiersUpToTheChassisCap(GameTestHelper helper) {
        Scene scene = Scene.of(helper);
        try {
            PodEntity mole = scene.mole();
            expect(
                    helper,
                    scene.use(mole, scene.part(ComponentTrack.DRILL, 2, scene.charter()))
                            .consumesAction(),
                    "a tier 2 drill goes on a stock Mole");
            refused(
                    helper,
                    scene,
                    mole,
                    scene.part(ComponentTrack.HULL, 3, scene.charter()),
                    "a tier 3 part on a Mole",
                    PartFitting.Refusal.OVER_CHASSIS_CAP);
            PodEntity prospector = scene.pod(PodRegistry.PROSPECTOR, scene.charter());
            expect(
                    helper,
                    scene.use(prospector, scene.part(ComponentTrack.HULL, 3, scene.charter()))
                            .consumesAction(),
                    "the same tier 3 part goes on a Prospector");
        } finally {
            scene.clean();
        }
        helper.succeed();
    }

    /**
     * #2311: a larger slag rack off a scrapped wreck takes in the bricks that lie over a stock rack's size, and no part
     * makes a rack smaller: a second one is refused.
     */
    @GameTest
    public void aLooseSlagRackKeepsEveryBrickAndIsNeverMadeSmaller(GameTestHelper helper) {
        Scene scene = Scene.of(helper);
        try {
            PodEntity mole = scene.mole();
            PodLining.modify(mole, state -> LiningStocks.state(0, 48, 0, false, false));
            expect(helper, PodLining.rackSize(mole) == 24, "a stock rack takes %s", PodLining.rackSize(mole));
            expect(
                    helper,
                    scene.use(mole, scene.part(ComponentTrack.BRICK_RACK, 1, scene.charter()))
                            .consumesAction(),
                    "the larger rack goes on a stock Mole");
            refused(
                    helper,
                    scene,
                    mole,
                    scene.part(ComponentTrack.BRICK_RACK, 1, scene.charter()),
                    "a second rack of the same tier",
                    PartFitting.Refusal.NOT_BETTER);
            int bricks = PodLining.readable(mole).orElseThrow().bricks();
            expect(
                    helper,
                    bricks == 48 && PodLining.rackSize(mole) == 48,
                    "the rack should hold its 48 bricks of 48, got %s of %s",
                    bricks,
                    PodLining.rackSize(mole));
        } finally {
            scene.clean();
        }
        helper.succeed();
    }

    /** The better part takes the worse one's place, and the worse one goes into the pilot's pack. */
    @GameTest
    public void aBetterPartPacksTheWorseOneAndAWorseOrEqualOneIsRefused(GameTestHelper helper) {
        Scene scene = Scene.of(helper);
        try {
            PodEntity pod = scene.mole();
            ItemStack first = scene.part(ComponentTrack.DRILL, 1, scene.charter());
            PartLabel worse = ComponentItems.labelOf(first).orElseThrow();
            scene.use(pod, first);
            scene.use(pod, scene.part(ComponentTrack.DRILL, 2, scene.charter()));
            PartLabel better = PodComponents.partOf(pod, ComponentTrack.DRILL).orElseThrow();
            expect(helper, better.tier() == 2, "the tier 2 drill should be fitted, got %s", better);
            boolean packed = scene.mock()
                    .player()
                    .getInventory()
                    .contains(stack -> ComponentItems.labelOf(stack).equals(Optional.of(worse)));
            expect(helper, packed, "the tier 1 drill should be in the pack");
            expect(helper, scene.lying(pod, ComponentTrack.DRILL).isEmpty(), "nothing should lie at the pod");
            scene.mock().player().getInventory().clearContent();
            for (int tier = 1; tier <= 2; tier++) {
                refused(
                        helper,
                        scene,
                        pod,
                        scene.part(ComponentTrack.DRILL, tier, scene.charter()),
                        "a tier " + tier + " drill over a tier 2",
                        PartFitting.Refusal.NOT_BETTER);
            }
            expect(
                    helper,
                    PodComponents.partOf(pod, ComponentTrack.DRILL).equals(Optional.of(better)),
                    "a refused part changes nothing");
        } finally {
            scene.clean();
        }
        helper.succeed();
    }

    /** Another charter's part fits nothing, a pod of another charter takes none, and a map part waits for its base. */
    @GameTest
    public void aPartThatDoesNotBelongOrHasNoBaseIsRefusedAndKept(GameTestHelper helper) {
        Scene scene = Scene.of(helper);
        try {
            CharterId other = found(helper, UUID.randomUUID());
            PodEntity pod = scene.mole();
            refused(
                    helper,
                    scene,
                    pod,
                    scene.part(ComponentTrack.DRILL, 1, other),
                    "another charter's part",
                    PartFitting.Refusal.FOREIGN_PART);
            refused(
                    helper,
                    scene,
                    pod,
                    scene.part(ComponentTrack.DRILL, 1, new CharterId(UUID.randomUUID())),
                    "a part whose charter is gone",
                    PartFitting.Refusal.FOREIGN_PART);
            refused(
                    helper,
                    scene,
                    scene.pod(PodRegistry.POD, other),
                    scene.part(ComponentTrack.DRILL, 1, scene.charter()),
                    "a pod of another charter",
                    PartFitting.Refusal.NOT_YOUR_POD);
            refused(
                    helper,
                    scene,
                    pod,
                    scene.part(ComponentTrack.MAP_ABOVE, 1, scene.charter()),
                    "a map part over nothing",
                    PartFitting.Refusal.NEEDS_PART);
        } finally {
            scene.clean();
        }
        helper.succeed();
    }

    /** Two crew members each click the same pod with a part of one track: one fits, the other keeps theirs. */
    @GameTest
    public void twoPlayersOnOnePodFitOnePartAndTheOtherKeepsTheirs(GameTestHelper helper) {
        Scene scene = Scene.of(helper);
        MockPlayer second = MockPlayers.join(helper, "Loose" + PLAYERS.incrementAndGet());
        try {
            second.player().setGameMode(GameType.SURVIVAL);
            TestCharters.join(
                    helper,
                    helper.getLevel().getServer(),
                    scene.charter(),
                    scene.mock().player(),
                    second.player());
            PodEntity pod = scene.mole();
            ItemStack theirs = scene.part(ComponentTrack.LIGHTS, 1, scene.charter());
            second.player().setItemInHand(InteractionHand.MAIN_HAND, theirs);
            scene.use(pod, scene.part(ComponentTrack.LIGHTS, 1, scene.charter()));
            InteractionResult result = UseEntity.on(second.player(), pod.level(), InteractionHand.MAIN_HAND, pod);
            expect(helper, result == InteractionResult.FAIL, "the second click is refused, got %s", result);
            expect(helper, second.player().getMainHandItem().getCount() == 1, "the second part is kept");
            // Any member of the charter the pod is registered to fits it, whoever's pod it is, as with a unit.
            second.player()
                    .setItemInHand(InteractionHand.MAIN_HAND, scene.part(ComponentTrack.DRILL, 1, scene.charter()));
            UseEntity.on(second.player(), pod.level(), InteractionHand.MAIN_HAND, pod);
            expect(
                    helper,
                    PodComponents.partOf(pod, ComponentTrack.DRILL).isPresent(),
                    "a crewmate should fit the pod");
        } finally {
            second.leave();
            scene.clean();
        }
        helper.succeed();
    }

    /**
     * A loose part carries nothing in: the tank keeps its litres and the hull its damage, on a first fit, over a worse
     * part, and on a pod that Move Parts has taken back to stock. A part that came and went fills nothing.
     */
    @GameTest
    public void aLoosePartCarriesNoFuelOrRepairIn(GameTestHelper helper) {
        Scene scene = Scene.of(helper);
        try {
            PodEntity mole = scene.mole();
            PodEntity prospector = scene.pod(PodRegistry.PROSPECTOR, scene.charter());
            for (ComponentTrack track : List.of(ComponentTrack.FUEL_TANK, ComponentTrack.HULL)) {
                drain(mole);
                ItemStack first = scene.part(track, 1, scene.charter());
                PartLabel worse = ComponentItems.labelOf(first).orElseThrow();
                kept(helper, scene, mole, first, "the tier 1 " + track.id());
                drain(mole);
                kept(helper, scene, mole, scene.part(track, 2, scene.charter()), "the tier 2 " + track.id());
                PodComponents.moveBetterParts(mole, prospector, scene.charter());
                expect(
                        helper,
                        PodComponents.partOf(mole, track).isEmpty(),
                        "Move Parts should leave the Mole with its stock %s",
                        track);
                drain(mole);
                kept(helper, scene, mole, ComponentItems.stackOf(track, worse), "the refitted tier 1 " + track.id());
            }
        } finally {
            scene.clean();
        }
        helper.succeed();
    }

    private static void drain(PodEntity pod) {
        pod.setFuel(20f);
        pod.setHull(pod.maxHull() - 6f);
    }

    /** Fits {@code part} and checks that the pod holds the same litres and has the same damage as before. */
    private static void kept(GameTestHelper helper, Scene scene, PodEntity pod, ItemStack part, String what) {
        float litres = pod.fuel() * PodStats.of(pod).tankLitres();
        float damage = pod.maxHull() - pod.hull();
        expect(helper, scene.use(pod, part).consumesAction(), "%s should fit", what);
        float litresAfter = pod.fuel() * PodStats.of(pod).tankLitres();
        float damageAfter = pod.maxHull() - pod.hull();
        expect(
                helper,
                Math.abs(litresAfter - litres) < 0.01f && Math.abs(damageAfter - damage) < 0.01f,
                "%s should carry nothing in: litres %s to %s, damage %s to %s",
                what,
                litres,
                litresAfter,
                damage,
                damageAfter);
    }

    /** A tug leaves the world by two doors, and its fitted tank drops at both. */
    @GameTest
    public void aTugTakenBackDropsItsTank(GameTestHelper helper) {
        aTugLeaving(helper, PodTug::takeBack);
    }

    @GameTest
    public void aTugThatDocksOrIsLostDropsItsTank(GameTestHelper helper) {
        aTugLeaving(helper, tug -> PodTug.retire(tug, PodReason.LOST));
    }

    /** Its hull can give out on the tick it docks: the second retirement drops nothing more. */
    @GameTest
    public void aTugRetiredTwiceInOneTickDropsItsTankOnce(GameTestHelper helper) {
        aTugLeaving(helper, tug -> {
            PodTug.retire(tug, PodReason.TAKEN_BACK);
            PodTug.retire(tug, PodReason.LOST);
        });
    }

    private static void aTugLeaving(GameTestHelper helper, Consumer<PodEntity> leave) {
        Scene scene = Scene.of(helper);
        try {
            PodEntity tug = scene.pod(PodRegistry.TUG, scene.charter());
            ItemStack tank = scene.part(ComponentTrack.FUEL_TANK, 1, scene.charter());
            PartLabel label = ComponentItems.labelOf(tank).orElseThrow();
            expect(helper, scene.use(tug, tank).consumesAction(), "a tank part goes on a tug");
            leave.accept(tug);
            expect(
                    helper,
                    scene.lying(tug, ComponentTrack.FUEL_TANK).equals(List.of(label)),
                    "the tank should lie where the tug was, got %s",
                    scene.lying(tug, ComponentTrack.FUEL_TANK));
        } finally {
            scene.clean();
        }
        helper.succeed();
    }

    /** A dead player's click fits nothing. */
    @GameTest
    public void aDeadPlayerFitsNothing(GameTestHelper helper) {
        Scene scene = Scene.of(helper);
        try {
            PodEntity pod = scene.mole();
            scene.mock().player().setHealth(0f);
            scene.use(pod, scene.part(ComponentTrack.DRILL, 1, scene.charter()));
            expect(helper, PodComponents.partOf(pod, ComponentTrack.DRILL).isEmpty(), "nothing is fitted");
            expect(helper, scene.held().getCount() == 1, "the part is kept");
        } finally {
            scene.clean();
        }
        helper.succeed();
    }

    private static void refused(
            GameTestHelper helper, Scene scene, PodEntity pod, ItemStack part, String what, PartFitting.Refusal why) {
        ComponentTrack track = ComponentItems.trackOf(part).orElseThrow();
        Optional<PartLabel> before = PodComponents.partOf(pod, track);
        PartFitting.Fittable fittable = PartFitting.Fittable.of(part).orElseThrow();
        Optional<PartFitting.Refusal> got = PartFitting.check(scene.mock().player(), pod, fittable);
        expect(helper, got.equals(Optional.of(why)), "%s should be refused %s, got %s", what, why, got);
        InteractionResult result = scene.use(pod, part);
        if (result != InteractionResult.FAIL) {
            throw failure(helper, "%s should fail the use, got %s", what, result);
        }
        expect(helper, scene.held().getCount() == 1, "%s: the part should stay in the hand", what);
        expect(helper, PodComponents.partOf(pod, track).equals(before), "%s: the pod changed", what);
    }
}
