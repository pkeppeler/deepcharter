package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.scanner.ScannerRegistry;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartFitting;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import io.github.pkeppeler.deepcharter.upgrade.UnitTier;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeEvents;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the units: a unit (of any track but the scanner, the passive listener and the return gauge; a
 * deep crate gives one, or a player holds one from before tier 1 was sold, #2195) is fitted by using it on the pod of
 * the player's own charter, as the scanner's is ({@link ScannerFittingTest}). A fit is stamped for the charter, moves
 * the pod's stats like a bought part, and a refused use changes nothing. The terminal's side (every tier is sold, in
 * order) is in {@link UpgradeTerminalTest}.
 */
public class PartFittingTest {
    private static final AtomicInteger PLAYERS = new AtomicInteger();

    /** Every track but the scanner, whose unit is {@link ScannerFittingTest}'s. */
    private static final List<ComponentTrack> TRACKS = List.of(
            ComponentTrack.DRILL,
            ComponentTrack.HULL,
            ComponentTrack.ENGINE,
            ComponentTrack.FUEL_TANK,
            ComponentTrack.RADIATOR,
            ComponentTrack.CARGO_BAY,
            ComponentTrack.LIGHTS,
            ComponentTrack.SPOIL_HOPPER,
            ComponentTrack.LINER,
            ComponentTrack.SOUNDER,
            ComponentTrack.BRACE,
            ComponentTrack.HEAT_SHIELD,
            ComponentTrack.COOLANT,
            ComponentTrack.CONSOLE,
            ComponentTrack.LOCATOR);

    /**
     * What a fit moves, by track: the pod's number for the track, which a tier 1 part must improve on the stock part's.
     */
    private static final Map<ComponentTrack, Function<PodEntity, Float>> STATS = Map.of(
            ComponentTrack.DRILL, pod -> PodStats.of(pod).ticksPerHardness(),
            ComponentTrack.HULL, pod -> PodStats.of(pod).maxHull(),
            ComponentTrack.ENGINE, pod -> PodStats.of(pod).enginePower(),
            ComponentTrack.FUEL_TANK, pod -> PodStats.of(pod).tankLitres(),
            ComponentTrack.RADIATOR, PodComponents::radiatorRatio,
            ComponentTrack.CARGO_BAY, pod -> (float) PodStats.of(pod).cargoSlots());

    /** The pod's number a fit moves, or 0 for a hazard answer, which moves no stat of PodStats. */
    private static float stat(ComponentTrack track, PodEntity pod) {
        return STATS.containsKey(track) ? STATS.get(track).apply(pod) : 0f;
    }

    /**
     * The pods a fit fired the event for, and the track and tier it named. The listener acts only on pods it was told
     * about, as a Fabric event cannot be unregistered.
     */
    private static final Map<UUID, List<String>> FITTED = new HashMap<>();

    static {
        UpgradeEvents.FITTED.register((server, player, pod, track, tier) -> {
            List<String> log = FITTED.get(pod.getUUID());
            if (log != null) {
                log.add(track.id() + ":" + tier);
            }
        });
    }

    /** A player who may be on a charter, with the pods they stand by. */
    private record Scene(MockPlayer mock, ServerPlayer player, List<PodEntity> pods) {
        void clean() {
            pods.forEach(pod -> {
                FITTED.remove(pod.getUUID());
                pod.discard();
            });
            mock.leave();
        }
    }

    private static Scene scene(GameTestHelper helper, boolean onCharter) {
        MockPlayer mock = MockPlayers.join(helper, "Unit" + PLAYERS.incrementAndGet());
        ServerPlayer player = mock.player();
        player.setGameMode(GameType.SURVIVAL);
        if (onCharter
                && Charters.found(
                                helper.getLevel().getServer(),
                                player.getUUID(),
                                "Unit " + UUID.randomUUID().toString().substring(0, 8))
                        .isPresent()) {
            throw failure(helper, "founding a charter should succeed");
        }
        return new Scene(mock, player, new ArrayList<>());
    }

    private static CharterId charterOf(GameTestHelper helper, ServerPlayer player) {
        return Charters.charterOfOrThrow(helper.getLevel().getServer(), player.getUUID())
                .orElseThrow()
                .id();
    }

    private static PodEntity pod(GameTestHelper helper, Scene scene, Optional<CharterId> owner) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        scene.pods().add(pod);
        FITTED.put(pod.getUUID(), new ArrayList<>());
        owner.ifPresent(charter -> PodComponents.register(pod, charter));
        return pod;
    }

    private static CharterId otherCharter(GameTestHelper helper) {
        UUID founder = UUID.randomUUID();
        if (Charters.found(
                        helper.getLevel().getServer(),
                        founder,
                        "Other " + UUID.randomUUID().toString().substring(0, 8))
                .isPresent()) {
            throw failure(helper, "founding the other charter should succeed");
        }
        return Charters.charterOfOrThrow(helper.getLevel().getServer(), founder)
                .orElseThrow()
                .id();
    }

    /** The unit of a track, found by the id that packs and chests name. */
    private static Item unit(ComponentTrack track) {
        return BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("deepcharter", track.id() + "_unit"));
    }

    /**
     * Holds one unit in the main hand and uses it on the pod through the game's own entity-use event, as a click does.
     */
    private static InteractionResult useUnit(Scene scene, PodEntity pod, ComponentTrack track) {
        scene.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(unit(track)));
        return UseEntity.on(scene.player(), pod.level(), InteractionHand.MAIN_HAND, pod);
    }

    /**
     * #1653: a deep crate's tier 2 or 3 unit fits over the tier below it, as the terminal sells it, and trades that
     * part in; it is refused over nothing, over a part of its own tier or better, and above the chassis's cap, keeping
     * the unit.
     */
    @GameTest
    public void aTieredUnitFitsOverTheTierBelowWithinTheChassisCap(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        try {
            CharterId charter = charterOf(helper, scene.player());
            PodEntity pod = pod(helper, scene, Optional.of(charter));
            ComponentTrack track = ComponentTrack.DRILL;
            expectTieredRefusal(helper, scene, pod, track, 2, PartFitting.Refusal.NEEDS_TIER_BELOW);
            if (!useUnit(scene, pod, track).consumesAction()) {
                throw failure(helper, "the tier 1 drill unit should fit");
            }
            InteractionResult result = useTieredUnit(scene, pod, track, 2);
            PartLabel part = PodComponents.partOf(pod, track)
                    .orElseThrow(() -> failure(helper, "the pod should hold a drill part"));
            if (!result.consumesAction() || part.tier() != 2 || !part.charter().equals(charter)) {
                throw failure(
                        helper,
                        "the tier 2 unit should fit a tier 2 drill of the charter, got %s and %s",
                        result,
                        part);
            }
            if (!scene.player().getMainHandItem().isEmpty()) {
                throw failure(helper, "the tier 2 unit should be used up");
            }
            expectTieredRefusal(helper, scene, pod, track, 2, PartFitting.Refusal.ALREADY_FITTED);
            // The Mole caps its parts at tier 2.
            expectTieredRefusal(helper, scene, pod, track, 3, PartFitting.Refusal.OVER_CHASSIS_CAP);
        } finally {
            scene.clean();
        }
        helper.succeed();
    }

    private static void expectTieredRefusal(
            GameTestHelper helper,
            Scene scene,
            PodEntity pod,
            ComponentTrack track,
            int tier,
            PartFitting.Refusal expected) {
        Optional<PartFitting.Refusal> refusal = PartFitting.check(scene.player(), pod, track, tier);
        if (!refusal.equals(Optional.of(expected))) {
            throw failure(helper, "a tier %d %s unit should be refused %s, got %s", tier, track, expected, refusal);
        }
        useTieredUnit(scene, pod, track, tier);
        if (scene.player().getMainHandItem().getCount() != 1) {
            throw failure(helper, "a refused tier %d unit should be kept", tier);
        }
    }

    private static InteractionResult useTieredUnit(Scene scene, PodEntity pod, ComponentTrack track, int tier) {
        ItemStack unit = new ItemStack(unit(track));
        unit.set(PartUnits.UNIT_TIER, new UnitTier(tier));
        scene.player().setItemInHand(InteractionHand.MAIN_HAND, unit);
        return UseEntity.on(scene.player(), pod.level(), InteractionHand.MAIN_HAND, pod);
    }

    /**
     * A world's inventories, chests and recipes name these ids (ADR 0053), so a rename is a decision: each is pinned by
     * its literal.
     */
    @GameTest
    public void theUnitIdsThatPacksAndChestsNameArePinned(GameTestHelper helper) {
        List<String> expected = List.of(
                "deepcharter:drill_unit",
                "deepcharter:hull_unit",
                "deepcharter:engine_unit",
                "deepcharter:fuel_tank_unit",
                "deepcharter:radiator_unit",
                "deepcharter:cargo_bay_unit",
                "deepcharter:lights_unit",
                "deepcharter:spoil_hopper_unit",
                "deepcharter:liner_unit",
                "deepcharter:sounder_unit",
                "deepcharter:brace_unit",
                "deepcharter:heat_shield_unit",
                "deepcharter:coolant_unit",
                "deepcharter:console_unit",
                "deepcharter:locator_unit");
        List<String> actual = TRACKS.stream()
                .map(track -> BuiltInRegistries.ITEM.getKey(unit(track)).toString())
                .toList();
        if (!actual.equals(expected) || TRACKS.stream().anyMatch(track -> unit(track) == Items.AIR)) {
            throw failure(helper, "the units' ids are permanent, got %s", actual);
        }
        helper.succeed();
    }

    /** No recipe makes a unit of any track (#2195): tier 1 is bought. */
    @GameTest
    public void noRecipeMakesAUnit(GameTestHelper helper) {
        List<Identifier> made = helper.getLevel().getServer().getRecipeManager().getRecipes().stream()
                .map(holder -> holder.id().identifier())
                .filter(id -> Arrays.stream(ComponentTrack.values())
                        .anyMatch(track -> id.getPath().equals(track.id() + "_unit")))
                .toList();
        if (!made.isEmpty()) {
            throw failure(helper, "no unit has a recipe, found %s", made);
        }
        helper.succeed();
    }

    @GameTest
    public void usingAUnitOnYourOwnPodFitsATierOneStampedForTheCharterAndMovesTheStats(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        try {
            CharterId charter = charterOf(helper, scene.player());
            for (ComponentTrack track : TRACKS) {
                PodEntity pod = pod(helper, scene, Optional.of(charter));
                float before = stat(track, pod);
                InteractionResult result = useUnit(scene, pod, track);
                if (!result.consumesAction()) {
                    throw failure(helper, "using the %s unit on the pod should be consumed, got %s", track, result);
                }
                PartLabel part = PodComponents.partOf(pod, track)
                        .orElseThrow(() -> failure(helper, "the pod should hold a %s part now", track));
                if (part.tier() != 1
                        || !part.charter().equals(charter)
                        || !part.serial().startsWith(track.id().toUpperCase(Locale.ROOT))) {
                    throw failure(
                            helper,
                            "the %s part should be tier 1 of the charter with its own serial, got %s",
                            track,
                            part);
                }
                float after = stat(track, pod);
                boolean better = !STATS.containsKey(track)
                        || ((track == ComponentTrack.DRILL || track == ComponentTrack.RADIATOR)
                                ? after < before
                                : after > before);
                if (!better) {
                    throw failure(
                            helper,
                            "a tier 1 %s should improve on the stock part: %s before, %s after",
                            track,
                            before,
                            after);
                }
                if (PodComponents.effectiveTier(pod, track) != 1) {
                    throw failure(helper, "the fitted %s should work as tier 1", track);
                }
                if (!scene.player().getMainHandItem().isEmpty()) {
                    throw failure(
                            helper,
                            "the %s unit should be used up, the hand holds %s",
                            track,
                            scene.player().getMainHandItem());
                }
                if (!Objects.requireNonNull(FITTED.get(pod.getUUID()), "FITTED.get(pod.getUUID()) is absent")
                        .equals(List.of(track.id() + ":1"))) {
                    throw failure(
                            helper,
                            "the fit should fire FITTED once for %s tier 1, got %s",
                            track,
                            FITTED.get(pod.getUUID()));
                }
            }
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /** The units go on one pod in any order: each takes its own track and leaves the others. */
    @GameTest
    public void allTheUnitsFitOneMoleAndEachLeavesTheOthersAlone(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        try {
            PodEntity pod = pod(helper, scene, Optional.of(charterOf(helper, scene.player())));
            List<ComponentTrack> order = new ArrayList<>(TRACKS);
            Collections.reverse(order);
            for (int i = 0; i < order.size(); i++) {
                useUnit(scene, pod, order.get(i));
                for (ComponentTrack track : ComponentTrack.values()) {
                    boolean fitted = order.subList(0, i + 1).contains(track);
                    if (PodComponents.partOf(pod, track).isPresent() != fitted) {
                        throw failure(
                                helper,
                                "after fitting %s the pod's %s part should be %s",
                                order.subList(0, i + 1),
                                track,
                                fitted ? "present" : "absent");
                    }
                }
            }
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    @GameTest
    public void aHullUnitRefillsTheHullAndATankUnitTheFuelAsAPurchaseDoes(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        try {
            CharterId charter = charterOf(helper, scene.player());
            PodEntity hull = pod(helper, scene, Optional.of(charter));
            hull.setHull(40f);
            hull.setFuel(30f);
            useUnit(scene, hull, ComponentTrack.HULL);
            if (hull.hull() != PodStats.of(hull).maxHull() || hull.fuel() != 30f) {
                throw failure(
                        helper,
                        "a hull unit should refill the hull (%s of %s) and not the tank (%s)",
                        hull.hull(),
                        PodStats.of(hull).maxHull(),
                        hull.fuel());
            }
            PodEntity wreck = pod(helper, scene, Optional.of(charter));
            wreck.setHull(0f);
            useUnit(scene, wreck, ComponentTrack.HULL);
            if (wreck.hull() != 0f) {
                throw failure(helper, "a hull unit must not repair a wreck, hull is %s", wreck.hull());
            }
            PodEntity tank = pod(helper, scene, Optional.of(charter));
            tank.setHull(50f);
            tank.setFuel(30f);
            useUnit(scene, tank, ComponentTrack.FUEL_TANK);
            if (tank.fuel() <= 30f || tank.hull() != 50f) {
                throw failure(
                        helper,
                        "a tank unit should refill the tank (%s) and not the hull (%s)",
                        tank.fuel(),
                        tank.hull());
            }
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    @GameTest
    public void aCreativePlayerKeepsTheUnit(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        try {
            PodEntity pod = pod(helper, scene, Optional.of(charterOf(helper, scene.player())));
            scene.player().setGameMode(GameType.CREATIVE);
            useUnit(scene, pod, ComponentTrack.DRILL);
            if (PodComponents.effectiveTier(pod, ComponentTrack.DRILL) != 1
                    || !scene.player().getMainHandItem().is(unit(ComponentTrack.DRILL))) {
                throw failure(
                        helper,
                        "a creative player fits the drill and keeps the unit, hand holds %s",
                        scene.player().getMainHandItem());
            }
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /** Each refusal leaves the pod without a new part and the unit in the hand. */
    @GameTest
    public void aRefusedUseChangesNothingAndKeepsTheUnit(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        Scene loner = scene(helper, false);
        try {
            CharterId charter = charterOf(helper, scene.player());
            for (ComponentTrack track : TRACKS) {
                expectKept(helper, scene, pod(helper, scene, Optional.empty()), track, "a pod nobody owns");
                expectKept(
                        helper,
                        scene,
                        pod(helper, scene, Optional.of(otherCharter(helper))),
                        track,
                        "a pod of another charter");
                expectKept(helper, loner, pod(helper, loner, Optional.of(charter)), track, "a player on no charter");
            }
            helper.succeed();
        } finally {
            scene.clean();
            loner.clean();
        }
    }

    /**
     * #1878: a fossil sensor unit on a Mole, which has no navigator seat, is refused for that cause (not the rescue
     * tug's tank-only line), and the unit is kept; the same unit fits a Prospector.
     */
    @GameTest
    public void aFossilSensorOnAPodWithNoNavigatorSeatIsRefusedForThatCause(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        try {
            CharterId charter = charterOf(helper, scene.player());
            PodEntity mole = pod(helper, scene, Optional.of(charter));
            expect(
                    helper,
                    PartFitting.check(scene.player(), mole, ComponentTrack.FOSSIL_SENSOR, 1)
                            .equals(Optional.of(PartFitting.Refusal.NO_NAVIGATOR_SEAT)),
                    "a sensor on a Mole is refused with %s",
                    PartFitting.check(scene.player(), mole, ComponentTrack.FOSSIL_SENSOR, 1));
            // The listener, the other navigator's part, is refused for the same cause, and the line names it.
            expect(
                    helper,
                    PartFitting.check(scene.player(), mole, ComponentTrack.LISTENER, 1)
                            .equals(Optional.of(PartFitting.Refusal.NO_NAVIGATOR_SEAT)),
                    "a listener on a Mole is refused with %s",
                    PartFitting.check(scene.player(), mole, ComponentTrack.LISTENER, 1));
            Component line = PartFitting.Refusal.NO_NAVIGATOR_SEAT.message(ComponentTrack.LISTENER, 1);
            expect(
                    helper,
                    line.getContents() instanceof TranslatableContents contents
                            && contents.getKey().equals("message.deepcharter.upgrade.fitting.refusal.no_navigator_seat")
                            && contents.getArgs()[0] instanceof Component name
                            && name.getContents() instanceof TranslatableContents part
                            && part.getKey().equals("item.deepcharter.part_listener"),
                    "the listener's refusal does not name the listener: %s",
                    line);
            useUnit(scene, mole, ComponentTrack.FOSSIL_SENSOR);
            expect(
                    helper,
                    scene.player().getMainHandItem().is(unit(ComponentTrack.FOSSIL_SENSOR)),
                    "the refused sensor unit was not kept");
            PodEntity prospector = helper.spawn(PodRegistry.PROSPECTOR, 4, 1, 4);
            scene.pods().add(prospector);
            PodComponents.register(prospector, charter);
            expect(
                    helper,
                    PartFitting.check(scene.player(), prospector, ComponentTrack.FOSSIL_SENSOR, 1)
                            .isEmpty(),
                    "a sensor on a Prospector is refused with %s",
                    PartFitting.check(scene.player(), prospector, ComponentTrack.FOSSIL_SENSOR, 1));
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /**
     * An old world: a pod already holds a tier 1 part that was bought (or a better one). It keeps the part, and a unit is refused and kept, so
     * nothing the pod holds is replaced, downgraded or lost. A bought part is the same item and label as a fitted one.
     */
    @GameTest
    public void aPodThatBoughtItsTierOnePartKeepsItAndRefusesTheUnit(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        try {
            CharterId charter = charterOf(helper, scene.player());
            for (ComponentTrack track : TRACKS) {
                for (int tier = 1; tier <= Math.min(2, track.maxTier()); tier++) {
                    PodEntity pod = pod(helper, scene, Optional.of(charter));
                    PodComponents.install(
                            pod, ComponentItems.mint(helper.getLevel().getServer(), track, tier, charter));
                    PartLabel bought = PodComponents.partOf(pod, track).orElseThrow();
                    float stat = stat(track, pod);
                    expectKept(helper, scene, pod, track, "a pod with its bought tier " + tier + " " + track);
                    if (!PodComponents.partOf(pod, track).equals(Optional.of(bought)) || stat(track, pod) != stat) {
                        throw failure(helper, "the bought tier %d %s must stay as it was", tier, track);
                    }
                }
            }
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    private static void expectKept(
            GameTestHelper helper, Scene scene, PodEntity pod, ComponentTrack track, String what) {
        Optional<PartLabel> before = PodComponents.partOf(pod, track);
        InteractionResult result = useUnit(scene, pod, track);
        if (result != InteractionResult.FAIL) {
            throw failure(helper, "%s should refuse the %s unit, got %s", what, track, result);
        }
        if (!scene.player().getMainHandItem().is(unit(track))) {
            throw failure(helper, "%s: the refused %s unit should stay in the hand", what, track);
        }
        if (!PodComponents.partOf(pod, track).equals(before)) {
            throw failure(helper, "%s: the pod's %s changed to %s", what, track, PodComponents.partOf(pod, track));
        }
        if (!Objects.requireNonNull(FITTED.get(pod.getUUID()), "FITTED.get(pod.getUUID()) is absent")
                .isEmpty()) {
            throw failure(helper, "%s: a refused fit fired FITTED, %s", what, FITTED.get(pod.getUUID()));
        }
    }

    /**
     * Anything else held on a pod is left to the other features (fuel, towing); only a unit fits a part, and a unit for
     * one track fits no other.
     */
    @GameTest
    public void aUnitFitsOnlyItsOwnTrackAndOnlyAUnitFits(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        try {
            PodEntity pod = pod(helper, scene, Optional.of(charterOf(helper, scene.player())));
            scene.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT));
            UseEntity.on(scene.player(), pod.level(), InteractionHand.MAIN_HAND, pod);
            if (!scene.player().getMainHandItem().is(Items.IRON_INGOT)) {
                throw failure(
                        helper,
                        "an iron ingot fits nothing, hand holds %s",
                        scene.player().getMainHandItem());
            }
            // A part that a scrapped wreck drops, of any track (#2311): it stays in the hand and goes on no pod. Issue
            // #2482 is to change this, and then this part of the test goes.
            for (ComponentTrack track : ComponentTrack.values()) {
                ItemStack part =
                        ComponentItems.mint(helper.getLevel().getServer(), track, 1, charterOf(helper, scene.player()));
                scene.player().setItemInHand(InteractionHand.MAIN_HAND, part.copy());
                UseEntity.on(scene.player(), pod.level(), InteractionHand.MAIN_HAND, pod);
                if (!ItemStack.matches(scene.player().getMainHandItem(), part)
                        || PodComponents.partOf(pod, track).isPresent()) {
                    throw failure(
                            helper,
                            "a loose %s part fits nothing today (issue 2482 is to change that), hand holds %s",
                            track,
                            scene.player().getMainHandItem());
                }
            }
            useUnit(scene, pod, ComponentTrack.CARGO_BAY);
            for (ComponentTrack track : ComponentTrack.values()) {
                if (track != ComponentTrack.CARGO_BAY
                        && PodComponents.partOf(pod, track).isPresent()) {
                    throw failure(helper, "the cargo bay unit fitted a %s part too", track);
                }
            }
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /**
     * A right click on the pod reaches the server as the one interact packet 26.3 sends, with the hit relative
     * to the pod. Handled by the real packet listener, it passes the range check and every entity-use listener
     * before {@code PartFitting}, and fits the part (#1404).
     */
    @GameTest
    public void aUnitFitsThroughTheInteractPacketARightClickSends(GameTestHelper helper) {
        Scene scene = scene(helper, true);
        try {
            CharterId charter = charterOf(helper, scene.player());
            for (Item unit : List.of(unit(ComponentTrack.FUEL_TANK), ScannerRegistry.SCANNER_UNIT)) {
                ComponentTrack track = PartUnits.trackOf(new ItemStack(unit)).orElseThrow();
                PodEntity pod = pod(helper, scene, Optional.of(charter));
                scene.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(unit));
                scene.player()
                        .connection
                        .handleInteract(new ServerboundInteractPacket(
                                pod.getId(), InteractionHand.MAIN_HAND, new Vec3(0, 1, 0), false));
                if (PodComponents.effectiveTier(pod, track) != 1
                        || !scene.player().getMainHandItem().isEmpty()) {
                    throw failure(
                            helper,
                            "the interact packet should fit the %s unit and use it up, tier %s, hand holds %s",
                            track,
                            PodComponents.effectiveTier(pod, track),
                            scene.player().getMainHandItem());
                }
            }
            helper.succeed();
        } finally {
            scene.clean();
        }
    }

    /**
     * Every tier 1 costs what it did before it was crafted (the scanner's: under one first haul), and tier 2 keeps its
     * price (#2195).
     */
    @GameTest
    public void theTierOneAndTwoPricesAreTheOnesTheTracksHad(GameTestHelper helper) {
        Map<ComponentTrack, Long> tierOne = Map.ofEntries(
                Map.entry(ComponentTrack.DRILL, 400L),
                Map.entry(ComponentTrack.HULL, 500L),
                Map.entry(ComponentTrack.ENGINE, 600L),
                Map.entry(ComponentTrack.FUEL_TANK, 500L),
                Map.entry(ComponentTrack.RADIATOR, 1000L),
                Map.entry(ComponentTrack.CARGO_BAY, 200L),
                Map.entry(ComponentTrack.SCANNER, 100L),
                Map.entry(ComponentTrack.LIGHTS, 125L),
                Map.entry(ComponentTrack.SPOIL_HOPPER, 100L),
                Map.entry(ComponentTrack.BRICK_RACK, 600L),
                Map.entry(ComponentTrack.LINER, 900L),
                Map.entry(ComponentTrack.SOUNDER, 800L),
                Map.entry(ComponentTrack.BRACE, 400L),
                Map.entry(ComponentTrack.HEAT_SHIELD, 1500L),
                Map.entry(ComponentTrack.COOLANT, 800L),
                Map.entry(ComponentTrack.CONSOLE, 500L),
                Map.entry(ComponentTrack.LOCATOR, 400L),
                Map.entry(ComponentTrack.LISTENER, 4500L),
                Map.entry(ComponentTrack.STRONGBOX, 0L),
                Map.entry(ComponentTrack.FOSSIL_SENSOR, 0L),
                Map.entry(ComponentTrack.RETURN_GAUGE, 700L),
                Map.entry(ComponentTrack.MAP_MEMORY, 250L),
                Map.entry(ComponentTrack.MAP_ABOVE, 750L),
                Map.entry(ComponentTrack.MAP_OUTLINES, 1000L),
                Map.entry(ComponentTrack.MAP_CREW, 2500L),
                Map.entry(ComponentTrack.MAP_XRAY, 50_000L));
        Map<ComponentTrack, Long> tierTwo = Map.ofEntries(
                Map.entry(ComponentTrack.DRILL, 1300L),
                Map.entry(ComponentTrack.HULL, 1000L),
                Map.entry(ComponentTrack.ENGINE, 1400L),
                Map.entry(ComponentTrack.FUEL_TANK, 1100L),
                Map.entry(ComponentTrack.RADIATOR, 2500L),
                Map.entry(ComponentTrack.CARGO_BAY, 1600L),
                Map.entry(ComponentTrack.LIGHTS, 700L),
                Map.entry(ComponentTrack.LINER, 2000L),
                Map.entry(ComponentTrack.SOUNDER, 2000L),
                Map.entry(ComponentTrack.HEAT_SHIELD, 3000L),
                Map.entry(ComponentTrack.COOLANT, 1600L),
                Map.entry(ComponentTrack.SCANNER, 500L),
                Map.entry(ComponentTrack.CONSOLE, 1200L),
                Map.entry(ComponentTrack.LOCATOR, 1500L),
                Map.entry(ComponentTrack.RETURN_GAUGE, 1700L));
        for (ComponentTrack track : ComponentTrack.values()) {
            long one = UpgradeTuning.DEFAULT.price(track, 1);
            if (one != Objects.requireNonNull(tierOne.get(track), "tierOne.get(track) is absent")) {
                throw failure(helper, "%s: tier 1 costs $%d, got $%d", track, tierOne.get(track), one);
            }
            if (track.maxTier() > 1
                    && UpgradeTuning.DEFAULT.price(track, 2)
                            != Objects.requireNonNull(tierTwo.get(track), "tierTwo.get(track) is absent")) {
                throw failure(
                        helper,
                        "%s: tier 2 costs $%d, got $%d",
                        track,
                        tierTwo.get(track),
                        UpgradeTuning.DEFAULT.price(track, 2));
            }
        }
        helper.succeed();
    }
}
